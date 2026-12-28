"""Studio: record yourself and your screen on this PC, switch the layout while you talk, and get a wide (16:9) and a
vertical (9:16) video from the same take.

While recording, the camera, the screen and the microphone each go into a file of their own, written by their own ffmpeg,
so one that fails leaves the others alone. Every picture and sound is stamped with the PC's clock, counted from the
moment the take began; that is what keeps them together. Which layout showed when is kept in take.json. After the take
ffmpeg puts both videos together from those files, so the layout is never baked into what was filmed.

client -> studio_watch{on} while its Studio page shows
          studio{do: preview{on} | view{name} | record | stop | cancel | pause{on} | look | set{camera?, mic?, screen?,
                 formats?, background?, countdown?, face?} | rename{id, name} | delete{id} | open{id, what} | send{id, what} | again{id}}
agent  -> {"type":"studio", ...state()}, {"type":"studio_takes","items"}, {"type":"studio_pic","id","jpg"} (a take's picture),
          {"type":"studio_shot","src":"camera|screen","jpg"} and {"type":"studio_level","level":0..100} while the preview runs

The camera and microphone are only on between preview on (or record) and preview off (or stop).
"""
import base64
import ctypes
import ctypes.wintypes as wt
import json
import math
import os
import re
import shutil
import subprocess
import threading
import time
from array import array
from pathlib import Path

from . import screen

NO_WINDOW = 0x08000000
BELOW_NORMAL = 0x00004000
FPS = 30
SHAPES = {"wide": (1920, 1080), "tall": (1080, 1920)}
SHAPE_NAMES = {"wide": "wide", "tall": "vertical"}
VIEWS = ("camera", "present", "screen")
BACKGROUNDS = {"dark": ("#1B1E25", "#0C0D10"), "light": ("#FAFAF8", "#E4E5E1"), "blue": ("#2B4C9B", "#101F47"), "plum": ("#5C2E63", "#22102B")}
START = {"camera": None, "mic": None, "formats": ["wide", "tall"], "background": "dark", "countdown": 3, "face": 50}
NEED_FREE = 3 * 2**30       # don't begin a take with less than this free
STOP_FREE = 2**30           # and end one before the disk is full
NO_PREVIEW_AFTER = 20       # seconds without a phone on the page before the camera goes off


def folder() -> Path:
    """Videos, String Deck: wherever this PC keeps its Videos."""
    if os.environ.get("STRINGDECK_STUDIO"):
        return Path(os.environ["STRINGDECK_STUDIO"])
    videos = Path.home() / "Videos"
    try:
        import pythoncom  # noqa: F401  (loads the COM libraries shell needs)
        from win32com.shell import shell
        videos = Path(shell.SHGetKnownFolderPath("{18989B1D-99B5-455B-841C-AB7C74E4DDFC}"))
    except Exception:
        pass
    return videos / "String Deck"


# ---------- what can be recorded ----------

def devices(ffmpeg: str) -> tuple:
    """The cameras and microphones, as [{"name", "id"}]. Listing them doesn't switch any of them on."""
    r = subprocess.run([ffmpeg, "-hide_banner", "-list_devices", "true", "-f", "dshow", "-i", "dummy"], capture_output=True,
                       stdin=subprocess.DEVNULL, creationflags=NO_WINDOW, timeout=15)
    return parse_devices(r.stderr.decode("utf-8", "replace"))


def parse_devices(text: str) -> tuple:
    cams, mics, last = [], [], None
    for line in text.splitlines():
        m = re.search(r'"(.+)" \((video|audio|none|audio, video|video, audio)\)\s*$', line)
        if m:
            last = {"name": m[1], "id": m[1]}
            if "video" in m[2] or m[2] == "none":
                cams.append(last)
            if "audio" in m[2]:
                mics.append(last)
            continue
        m = re.search(r'Alternative name "(.+)"', line)
        if m and last:
            last["id"] = m[1]
    for group in (cams, mics):      # two of the same model: tell them apart
        seen = {}
        for d in group:
            seen[d["name"]] = n = seen.get(d["name"], 0) + 1
            if n > 1:
                d["name"] = f"{d['name']} ({n})"
    return cams, mics


def best_mode(text: str) -> dict:
    """The camera's sharpest picture up to 1080p that still moves smoothly, from ffmpeg's list of its modes."""
    best, score = {}, (-1,)
    for m in re.finditer(r"(vcodec|pixel_format)=(\S+).*?max s=(\d+)x(\d+) fps=([\d.]+)", text):
        w, h, fps = int(m[3]), int(m[4]), float(m[5])
        if h > 1080 or w > 1920:
            continue
        s = (fps >= 24, w * h, min(fps, FPS), m[2] == "mjpeg")
        if s > score:
            best, score = {m[1]: m[2], "size": f"{w}x{h}", "fps": min(fps, 60.0)}, s
    return best


def default_mic():
    try:
        from pycaw.pycaw import AudioUtilities
        return AudioUtilities.CreateDevice(AudioUtilities.GetMicrophone()).FriendlyName
    except Exception:
        return None


user32 = ctypes.windll.user32
_EnumProc = ctypes.WINFUNCTYPE(wt.BOOL, wt.HWND, wt.LPARAM)


def windows() -> list:
    """The open windows a person would call windows: [{"hwnd", "name", "w", "h"}]."""
    out = []

    def each(hwnd, _lp):
        if not user32.IsWindowVisible(hwnd) or user32.IsIconic(hwnd) or user32.GetWindow(hwnd, 4):
            return True
        n = user32.GetWindowTextLengthW(hwnd)
        if not n or user32.GetWindowLongW(hwnd, -20) & 0x80:   # tool windows
            return True
        cloaked = wt.DWORD()
        ctypes.windll.dwmapi.DwmGetWindowAttribute(wt.HWND(hwnd), 14, ctypes.byref(cloaked), 4)
        r = wt.RECT()
        user32.GetClientRect(wt.HWND(hwnd), ctypes.byref(r))
        cls = ctypes.create_unicode_buffer(64)
        user32.GetClassNameW(wt.HWND(hwnd), cls, 64)
        if cloaked.value or r.right < 200 or r.bottom < 150 or cls.value == "Progman":
            return True
        t = ctypes.create_unicode_buffer(n + 1)
        user32.GetWindowTextW(wt.HWND(hwnd), t, n + 1)
        out.append({"hwnd": int(hwnd), "name": t.value[:80], "w": r.right, "h": r.bottom})
        return True

    user32.EnumWindows(_EnumProc(each), 0)
    return out[:30]


# ---------- where things go in the picture ----------

def _even(x: float) -> int:
    return int(round(x / 2)) * 2


def layout(view: str, shape: str, aspect, camera: bool) -> list:
    """What shows in a view, back to front: [{"src", "x", "y", "w", "h", "r"}] in pixels of that shape. [aspect] is the
    screen's width / height, or None without a screen. Each picture fills its box; what sticks out is cut off."""
    w, h = SHAPES[shape]
    if view != "camera" and not aspect:
        view = "camera"
    if view != "screen" and not camera and aspect:
        view = "screen"
    whole = {"src": "camera", "x": 0, "y": 0, "w": w, "h": h, "r": 0}
    if view == "camera":
        return [whole] if camera else []

    def fit(x, y, bw, bh, r):
        sw, sh = (bw, bw / aspect) if bw / aspect <= bh else (bh * aspect, bh)
        sw, sh = _even(sw), _even(sh)
        return {"src": "screen", "x": _even(x + (bw - sw) / 2), "y": _even(y + (bh - sh) / 2), "w": sw, "h": sh, "r": r}

    if view == "screen":
        return [fit(0, 0, w, h, 0) if shape == "wide" else fit(36, 200, w - 72, h - 400, 20)]
    if shape == "wide":
        return [fit(48, 48, 1392, h - 96, 20), {"src": "camera", "x": 1472, "y": 274, "w": 400, "h": 532, "r": 24}]
    s = fit(36, 160, w - 72, 760, 20)
    s["y"] = 160
    top = s["y"] + s["h"] + 32
    return [s, {"src": "camera", "x": 36, "y": top, "w": w - 72, "h": _even(h - 160 - top), "r": 28}]


def layouts(aspect, camera: bool) -> dict:
    """The same for the phone's live picture, as parts of the whole, so both draw from one plan."""
    def part(i, shape):
        w, h = SHAPES[shape]
        return {"src": i["src"], "x": round(i["x"] / w, 4), "y": round(i["y"] / h, 4), "w": round(i["w"] / w, 4),
                "h": round(i["h"] / h, 4), "r": round(i["r"] / w, 4)}
    return {v: {s: [part(i, s) for i in layout(v, s, aspect, camera)] for s in SHAPES} for v in VIEWS}


def _cover(path: Path, shape: str, items: list, background: str):
    """The background with rounded windows for the pictures behind it: that is what rounds their corners."""
    from PIL import Image, ImageColor, ImageDraw
    w, h = SHAPES[shape]
    top, bottom = (ImageColor.getrgb(c) for c in BACKGROUNDS.get(background, BACKGROUNDS["dark"]))
    img = Image.new("RGB", (1, h))
    for y in range(h):
        img.putpixel((0, y), tuple(round(a + (b - a) * y / (h - 1)) for a, b in zip(top, bottom)))
    img = img.resize((w, h)).convert("RGBA")
    mask = Image.new("L", (w * 2, h * 2), 255)
    d = ImageDraw.Draw(mask)
    for i in items:
        d.rounded_rectangle((i["x"] * 2, i["y"] * 2, (i["x"] + i["w"]) * 2 - 1, (i["y"] + i["h"]) * 2 - 1), i["r"] * 2, fill=0)
    img.putalpha(mask.resize((w, h), Image.LANCZOS))
    img.save(path)


# ---------- recording ----------

def _quality(encoder: str, cq: int) -> list:
    if encoder == "nvenc":
        return ["-c:v", "h264_nvenc", "-preset", "p4", "-rc", "vbr", "-cq", str(cq), "-b:v", "0", "-g", "60"]
    if encoder == "mf":
        return ["-c:v", "h264_mf", "-hw_encoding", "1", "-rate_control", "quality", "-quality", str(max(1, 110 - 2 * cq)), "-g", "60"]
    return ["-c:v", "libx264", "-preset", "veryfast", "-crf", str(cq), "-g", "60"]


def find_encoder(ffmpeg: str) -> str:
    """The first encoder that really makes a picture on this PC: listing one doesn't mean the graphics card has it."""
    for name in screen.ENCODERS:
        r = subprocess.run([ffmpeg, "-v", "error", "-nostdin", "-f", "lavfi", "-i", "color=s=640x360:r=30:d=0.2", "-pix_fmt", "nv12" if name != "x264" else "yuv420p",
                            *_quality(name, 24), "-f", "null", "-"], capture_output=True, stdin=subprocess.DEVNULL, creationflags=NO_WINDOW)
        if r.returncode == 0:
            return name
    raise RuntimeError("This PC's ffmpeg can't make H.264 video")


def _leash():
    """A Windows job that ends every ffmpeg in it when this process ends, however it ends: the camera must never stay on alone."""
    import win32job
    job = win32job.CreateJobObject(None, "")
    info = win32job.QueryInformationJobObject(job, win32job.JobObjectExtendedLimitInformation)
    info["BasicLimitInformation"]["LimitFlags"] = win32job.JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
    win32job.SetInformationJobObject(job, win32job.JobObjectExtendedLimitInformation, info)
    return job


_job = None


def _tie(proc):
    global _job
    try:
        import win32job
        _job = _job or _leash()
        win32job.AssignProcessToJobObject(_job, int(proc._handle))
    except Exception as e:
        print(f"[studio] ffmpeg can't be tied to the agent: {e}")


class Track:
    """One ffmpeg that films one thing. Its small pictures (or the sound, for the meter) come out of its stdout;
    with [path] it also writes the real thing there. stop() lets it finish the file."""

    def __init__(self, ffmpeg: str, kind: str, source: dict, t0: float, encoder: str, path, on_shot, on_level, on_end):
        self.kind, self.path, self.size = kind, path, source.get("size")
        self.first = None           # when its first picture or sound arrived
        self.errors = []
        self._stopping = False
        self._on_shot, self._on_level, self._on_end = on_shot, on_level, on_end
        clock = f"(RTCTIME-{int(t0 * 1e6)})"
        cmd = [ffmpeg, "-hide_banner", "-loglevel", "error", "-y"]
        if kind == "mic":
            # The clock decides where the sound goes; aresample stretches it by a hair when the microphone's own clock drifts.
            graph = (f"[0:a]asetpts={clock}/1000000/TB,aresample=48000:async=1000:min_comp=0.02:min_hard_comp=0.3:first_pts=0,aformat=channel_layouts=mono"
                     + (",asplit[rec][low]" if path else "[low]") + ";[low]aresample=8000[out]")
            cmd += [*source["args"], "-filter_complex", graph]
            if path:
                cmd += ["-map", "[rec]", "-c:a", "flac", "-cluster_time_limit", "500", "-flush_packets", "1", "-f", "matroska", str(path)]
            cmd += ["-map", "[out]", "-f", "s16le", "-flush_packets", "1", "pipe:1"]
        else:
            pick = "select='isnan(prev_selected_t)+gte(t-prev_selected_t\\,0.12)'"
            graph = source["graph"] + f",settb=1/1000000,setpts={clock}" + (",split[rec][low]" if path else "[low]")
            graph += f";[low]{pick},scale=480:-2:flags=fast_bilinear,format=yuvj420p[out]"
            if path:
                graph += f";[rec]scale='trunc(min(2560,iw)/2)*2':-2,format={'yuv420p' if encoder == 'x264' else 'nv12'}[v]"
            cmd += [*source["args"], "-filter_complex", graph]
            if path:
                # A still screen sends no pictures, so each one is written out the moment it's there: nothing may wait for the next.
                cmd += ["-map", "[v]", "-fps_mode", "passthrough", "-enc_time_base", "1:90000", *_quality(encoder, 20 if kind == "camera" else 22),
                        *(["-delay", "0", "-zerolatency", "1", "-bf", "0"] if encoder == "nvenc" else ["-tune", "zerolatency"] if encoder == "x264" else []),
                        "-muxdelay", "0", "-muxpreload", "0", "-flush_packets", "1", "-f", "mpegts", str(path)]
            cmd += ["-map", "[out]", "-fps_mode", "passthrough", "-c:v", "mjpeg", "-threads", "1", "-q:v", "6", "-f", "mjpeg", "-flush_packets", "1", "pipe:1"]
        self.proc = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, creationflags=NO_WINDOW)
        _tie(self.proc)
        threading.Thread(target=self._read_errors, daemon=True, name=f"studio-{kind}-err").start()
        threading.Thread(target=self._read, daemon=True, name=f"studio-{kind}").start()

    def _read_errors(self):
        for raw in iter(self.proc.stderr.readline, b""):
            line = raw.decode("utf-8", "replace").strip()
            if line:
                self.errors = (self.errors + [line])[-12:]

    def _read(self):
        out, buf = self.proc.stdout, b""
        try:
            while True:
                chunk = out.read1(1 << 16)
                if not chunk:
                    break
                if self.first is None:
                    self.first = time.time()
                if self.kind == "mic":
                    buf += chunk
                    n = len(buf) // 1600 * 1600         # tenths of a second at 8 kHz
                    for i in range(0, n, 1600):
                        self._on_level(loudness(buf[i:i + 1600]))
                    buf = buf[n:]
                    continue
                buf += chunk
                while True:
                    end = buf.find(b"\xff\xd9")
                    if end < 0:
                        break
                    jpg, buf = buf[:end + 2], buf[end + 2:]
                    self._on_shot(self.kind, jpg)
        except (OSError, ValueError):
            pass
        self.proc.wait()
        time.sleep(0.05)
        if not self._stopping:
            print(f"[studio] {self.kind} stopped: {' | '.join(self.errors[-3:])[:400]}")
            self._on_end(self)

    def ask_stop(self):
        self._stopping = True
        try:
            self.proc.stdin.write(b"q")
            self.proc.stdin.flush()
        except (OSError, ValueError):
            pass

    def stop(self):
        """Ends it; the file is whole when this returns. The screen's ffmpeg hears "q" only at its next picture, which on a
        still screen may never come; its file misses nothing when it is ended by force."""
        wait = 0.7 if self.kind == "screen" else 6
        self.ask_stop()
        try:
            self.proc.wait(wait)
        except subprocess.TimeoutExpired:
            self.proc.kill()
            self.proc.wait()
        try:
            self.proc.stdin.close()
        except OSError:
            pass

    def why(self) -> str:
        text = " ".join(self.errors).lower()
        what = {"camera": "The camera", "mic": "The microphone", "screen": "The screen"}[self.kind]
        if self.kind != "screen" and ("could not run graph" in text or "in use" in text or "i/o error" in text):
            return f"{what} is busy in another app, or Windows doesn't let apps use it. Close the other app and try again."
        if "could not find" in text:
            return f"{what} isn't connected any more. Pick another one."
        return f"{what} stopped working"


def loudness(pcm: bytes) -> int:
    """0..100 for a stretch of 16-bit sound: -60 dB is nothing, 0 dB is as loud as it goes."""
    a = array("h", pcm[:len(pcm) // 2 * 2])
    if not a:
        return 0
    rms = math.sqrt(sum(x * x for x in a) / len(a)) / 32768
    return max(0, min(100, round(100 + 100 * math.log10(max(rms, 1e-6)) * 20 / 60)))


# ---------- making the videos ----------

def kept(take: dict) -> list:
    """The stretches of the take that go into the video: from go to stop, without the pauses."""
    out, at = [], take["start"]
    for a, b in take.get("pauses") or []:
        if a > at:
            out.append((at, a))
        at = max(at, b)
    if take["end"] > at:
        out.append((at, take["end"]))
    return out


def shown(take: dict) -> list:
    """Which view shows when, on the finished video's own clock: [(from, to, view)]."""
    keep, events = kept(take), sorted(take["views"])
    out, done = [], 0.0
    for a, b in keep:
        view = [v for t, v in events if t <= a + 1e-3][-1:] or [events[0][1]]
        marks = [(a, view[0])] + [(t, v) for t, v in events if a + 1e-3 < t < b] + [(b, None)]
        for (t, v), (u, _) in zip(marks, marks[1:]):
            s, e = done + t - a, done + u - a
            if out and out[-1][2] == v and abs(out[-1][1] - s) < 1e-6:
                out[-1] = (out[-1][0], e, v)
            else:
                out.append((s, e, v))
        done += b - a
    return out


def graph(take: dict, formats: list, inputs: dict) -> tuple:
    """ffmpeg's plan for a take: (the filter graph, the label of the sound or None). [inputs] says which input is what:
    "screen", "camera", "mic", and "cover:<shape>:<view>"."""
    when = "+".join(f"between(t,{a:.3f},{b:.3f})" for a, b in kept(take))
    parts, show = [], shown(take)
    size = take.get("screen")
    aspect, camera = (size[0] / size[1] if size and "screen" in inputs else None), "camera" in inputs
    used = {"screen": [], "camera": []}
    plan = {}
    for shape in formats:
        plan[shape] = []
        for v in dict.fromkeys(v for _, _, v in show):
            items = layout(v, shape, aspect, camera)
            on = "+".join(f"gte(t,{a:.3f})*lt(t,{b:.3f})" for a, b, x in show if x == v)
            named = []
            for i in items:
                label = f"{i['src']}{len(used[i['src']])}"
                used[i["src"]].append(label)
                named.append((i, label))
            plan[shape].append((v, on, named))
    for src, labels in used.items():
        if labels:
            parts.append(f"[{inputs[src]}:v]fps={FPS}:start_time=0,select='{when}',setpts=N/{FPS}/TB,split={len(labels)}"
                         + "".join(f"[{x}]" for x in labels))
    face = max(0, min(100, take.get("face", 50))) / 100
    for shape in formats:
        w, h = SHAPES[shape]
        parts.append(f"color=black:s={w}x{h}:r={FPS},format=yuv420p[{shape}0]")
        n = 0
        for v, on, named in plan[shape]:
            for i, label in named:
                x = f"(iw-ow)*{face:.2f}" if i["src"] == "camera" else "(iw-ow)/2"
                parts.append(f"[{label}]scale={i['w']}:{i['h']}:force_original_aspect_ratio=increase:force_divisible_by=2:flags=bicubic,"
                             f"crop={i['w']}:{i['h']}:{x}:(ih-oh)/2,setsar=1[{shape}_{label}]")
                parts.append(f"[{shape}{n}][{shape}_{label}]overlay={i['x']}:{i['y']}:enable='{on}'[{shape}{n + 1}]")
                n += 1
            cover = inputs.get(f"cover:{shape}:{v}")
            if cover is not None:
                parts.append(f"[{shape}{n}][{cover}:v]overlay=0:0:enable='{on}'[{shape}{n + 1}]")
                n += 1
        parts.append(f"[{shape}{n}]format=yuv420p[{shape}]")
    sound = None
    if "mic" in inputs:
        sound = "sound"
        # A voice at the loudness YouTube and Instagram expect, without the rumble of a desk. Every format needs its own copy.
        parts.append(f"[{inputs['mic']}:a]asetnsamples=480,aselect='{when}',asetpts=N/SR/TB,highpass=f=70,loudnorm=I=-15:TP=-1.5:LRA=9,"
                     f"aresample=48000,asplit={len(formats)}" + "".join(f"[sound_{s}]" for s in formats))
    return ";\n".join(parts), sound


def length(take: dict) -> float:
    return sum(b - a for a, b in kept(take))


def filmed(ffmpeg: str, parts: Path) -> float:
    """How far the files of a take reach, on the take's own clock."""
    ends = [0.0]
    for f in parts.glob("*.*"):
        if f.suffix in (".ts", ".mka"):
            # One line for each frame: stream, dts, pts, length, size, checksum.
            r = subprocess.run([ffmpeg, "-v", "error", "-nostdin", "-copyts", "-i", str(f), "-map", "0:0", "-c", "copy", "-f", "framecrc", "-"],
                               capture_output=True, stdin=subprocess.DEVNULL, creationflags=NO_WINDOW)
            tb = re.search(rb"#tb 0: (\d+)/(\d+)", r.stdout)
            last = r.stdout.strip().rsplit(b"\n", 1)[-1].split(b",")
            if tb and len(last) >= 4 and last[2].strip().isdigit():
                ends.append((int(last[2]) + int(last[3])) * int(tb[1]) / int(tb[2]))
    return max(ends)


def file_name(name: str) -> str:
    return " ".join(re.sub(r'[<>:"/\\|?*\x00-\x1f]', " ", name).split()).strip(" .")[:80] or "Take"


def make(ffmpeg: str, encoder: str, place: Path, take: dict, progress, running) -> dict:
    """Puts the videos of a take together. Returns {shape: file name}. progress(0..1); running(process) so it can be ended."""
    parts, inputs, args = place / "parts", {}, []

    def add(key, *a):
        inputs[key] = sum(1 for x in args if x == "-i")
        args.extend(a)

    for src, f in (("screen", "screen.ts"), ("camera", "camera.ts"), ("mic", "mic.mka")):
        if (parts / f).is_file() and (parts / f).stat().st_size > 1000:
            add(src, "-i", str(parts / f))
    if "screen" not in inputs and "camera" not in inputs:
        raise RuntimeError("Nothing was filmed in this take")
    formats = [s for s in SHAPES if s in take["formats"]] or ["wide"]
    size = take.get("screen")
    aspect = size[0] / size[1] if size and "screen" in inputs else None
    for shape in formats:
        for v in {v for _, _, v in shown(take)}:
            items = layout(v, shape, aspect, "camera" in inputs)
            w, h = SHAPES[shape]
            if not (len(items) == 1 and items[0]["w"] >= w and items[0]["h"] >= h):
                cover = parts / f"cover-{shape}-{v}.png"
                _cover(cover, shape, items, take.get("background", "dark"))
                add(f"cover:{shape}:{v}", "-i", str(cover))
    text, sound = graph(take, formats, inputs)
    plan = parts / "plan.txt"
    plan.write_text(text, encoding="utf-8")
    total = length(take)
    cmd = [ffmpeg, "-hide_banner", "-loglevel", "error", "-nostdin", "-y", "-copyts", *args, "-/filter_complex", str(plan)]
    made = {}
    for shape in formats:
        made[shape] = f"{file_name(take['name'])} {SHAPE_NAMES[shape]}.mp4"
        cmd += ["-map", f"[{shape}]"] + (["-map", f"[sound_{shape}]", "-c:a", "aac", "-b:a", "192k"] if sound else [])
        cmd += [*_quality(encoder, 21), "-t", f"{total:.3f}", "-r", str(FPS), "-movflags", "+faststart", "-f", "mp4", str(place / f"{shape}.tmp")]
    cmd += ["-progress", "pipe:1"]
    p = subprocess.Popen(cmd, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.PIPE, creationflags=NO_WINDOW | BELOW_NORMAL)
    _tie(p)
    running(p)
    err = []
    t = threading.Thread(target=lambda: err.extend(p.stderr.read().decode("utf-8", "replace").strip().splitlines()[-6:]), daemon=True)
    t.start()
    for raw in iter(p.stdout.readline, b""):
        m = re.match(rb"out_time_us=(\d+)", raw)
        if m:
            progress(min(0.99, int(m[1]) / 1e6 / max(total, 0.1)))
    code = p.wait()
    t.join(2)
    if code:
        for shape in formats:
            (place / f"{shape}.tmp").unlink(missing_ok=True)
        print(f"[studio] making the videos failed: {' | '.join(err)[:600]}")
        raise RuntimeError(err[-1][:160] if err else "ffmpeg stopped")
    for shape, name in made.items():
        os.replace(place / f"{shape}.tmp", place / name)
    for f in parts.glob("cover-*.png"):
        f.unlink(missing_ok=True)
    plan.unlink(missing_ok=True)
    first = next(iter(made.values()))
    subprocess.run([ffmpeg, "-v", "error", "-nostdin", "-y", "-ss", f"{min(1.0, total / 2):.2f}", "-i", str(place / first), "-frames:v", "1", "-vf", "scale=-2:180",
                    "-q:v", "5", str(parts / "picture.jpg")], stdin=subprocess.DEVNULL, creationflags=NO_WINDOW)
    return made


def _recycle(path: Path) -> bool:
    """To the Recycle Bin, so a take deleted by mistake can come back."""
    class OP(ctypes.Structure):
        _fields_ = [("hwnd", wt.HWND), ("wFunc", wt.UINT), ("pFrom", wt.LPCWSTR), ("pTo", wt.LPCWSTR), ("fFlags", ctypes.c_ushort),
                    ("fAnyOperationsAborted", wt.BOOL), ("hNameMappings", ctypes.c_void_p), ("lpszProgressTitle", wt.LPCWSTR)]
    op = OP(None, 3, str(path) + "\0", None, 0x0040 | 0x0010 | 0x0400 | 0x0004, False, None, None)
    return ctypes.windll.shell32.SHFileOperationW(ctypes.byref(op)) == 0 and not path.exists()


class Studio:
    """The recorder. Its commands block, so they run off the agent's loop; [changed](), [takes_changed](), [shot](src, jpg)
    and [level](0..100) are called from its threads."""

    def __init__(self, settings: dict, save, changed, takes_changed, shot, level):
        s = settings if isinstance(settings, dict) else {}
        self.set = {**START, **{k: s[k] for k in START if k in s}}
        self._save, self._changed, self._takes_changed, self._shot, self._level = save, changed, takes_changed, shot, level
        self.root = folder()
        self.ffmpeg, self.encoder = screen.find_ffmpeg(), None
        self.what = "idle"          # idle, preview, countdown, recording, paused
        self.view, self.screen_id = "camera", "m0"
        self.cams, self.mics, self.screens = [], [], []
        self.problem = None
        self.tracks = {}
        self.take = None
        self.watched = 0            # phones on the page
        self._left_at = time.time()
        self._t0 = self._go = 0.0
        self._modes = {}
        self._lock = threading.RLock()
        self._cancel = threading.Event()
        self._takes = {}            # id -> {"place", "take", "progress"}
        self._queue, self._have = [], threading.Event()
        self._making = None         # (id, process)
        self._loaded = False
        self._quitting = False
        self._aspects = {}

    # ----- telling the phones

    def state(self) -> dict:
        s, aspect = self.set, self._aspect()
        return {"state": self.what if self.ffmpeg else "none", "view": self.view, "seconds": round(self.seconds(), 1),
                "cameras": [c["name"] for c in self.cams], "mics": [m["name"] for m in self.mics],
                "screens": [{"id": x["id"], "name": x["name"]} for x in self.screens],
                "camera": s["camera"], "mic": s["mic"], "screen": self.screen_id, "formats": s["formats"], "background": s["background"],
                "colors": BACKGROUNDS.get(s["background"], BACKGROUNDS["dark"]), "backgrounds": {k: v[0] for k, v in BACKGROUNDS.items()},
                "countdown": s["countdown"], "face": s["face"], "layouts": layouts(aspect, bool(s["camera"])), "problem": self.problem,
                "free": self._free(), "folder": self.root.parent.name + ", " + self.root.name}

    def seconds(self) -> float:
        if self.what == "countdown":
            return max(0.0, self._go - time.time()) if self._go else 0.0
        if self.what not in ("recording", "paused") or not self.take:
            return 0.0
        return length({**self.take, "end": time.time() - self._t0, "pauses": self._pauses(time.time() - self._t0)})

    def _pauses(self, now: float) -> list:
        return [(a, now if b is None else b) for a, b in self.take["pauses"]]

    def _free(self) -> int:
        p = self.root
        while not p.exists() and p != p.parent:
            p = p.parent
        return shutil.disk_usage(p).free

    def _aspect(self):
        x = self._screen()
        return x["w"] / x["h"] if x else None

    def _screen(self):
        return next((x for x in self.screens if x["id"] == self.screen_id), None)

    # ----- what there is to film

    def look(self):
        """Finds the cameras, microphones, screens and windows again."""
        if not self.ffmpeg:
            self.ffmpeg = screen.find_ffmpeg()
            if not self.ffmpeg:
                return
        if os.environ.get("STRINGDECK_STUDIO_FAKE"):    # tests: a drawn camera, a drawn screen and a tone
            self.cams, self.mics, self.screens = [{"name": "Test camera", "id": "fake"}], [{"name": "Test mic", "id": "fake"}], \
                [{"id": "m0", "name": "Test screen", "w": 1920, "h": 1080}]
        else:
            self.cams, self.mics = devices(self.ffmpeg)
            self.screens = [{"id": f"m{m['index']}", "name": m["name"], "w": m["w"], "h": m["h"], "handle": m["handle"]} for m in screen.monitors()] \
                + [{"id": f"w{w['hwnd']}", "name": w["name"], "w": w["w"], "h": w["h"], "hwnd": w["hwnd"]} for w in windows()]
        s = self.set
        if s["camera"] not in [c["name"] for c in self.cams] and s["camera"] != "":
            s["camera"] = self.cams[0]["name"] if self.cams else None
        if s["mic"] not in [m["name"] for m in self.mics] and s["mic"] != "":
            usual = default_mic()
            s["mic"] = next((m["name"] for m in self.mics if m["name"] == usual), self.mics[0]["name"] if self.mics else None)
        if self.screen_id and not self._screen():
            self.screen_id = "m0"
        self._changed()

    def _source(self, kind: str):
        """How ffmpeg opens the chosen camera, microphone or screen; None when there is none."""
        fake = os.environ.get("STRINGDECK_STUDIO_FAKE")
        if kind == "screen":
            x = self._screen()
            if not x:
                return None
            if fake:
                return {"args": ["-re", "-f", "lavfi", "-i", "testsrc2=s=1920x1080:r=30"], "graph": "[0:v]null", "size": (1920, 1080)}
            grab = f"hmonitor={x['handle']}" if "handle" in x else f"hwnd={x['hwnd']}:resize_mode=scale_aspect"
            return {"args": [], "graph": f"gfxcapture={grab}:max_framerate={FPS}:capture_cursor=1,hwdownload,format=bgra", "size": (x["w"], x["h"])}
        d = next((d for d in (self.cams if kind == "camera" else self.mics) if d["name"] == self.set[kind]), None)
        if not d:
            return None
        if fake:
            return {"args": ["-re", "-f", "lavfi", "-i", "smptehdbars=s=1280x720:r=30" if kind == "camera" else "sine=f=440:r=48000"], "graph": "[0:v]null"}
        if kind == "mic":
            return {"args": ["-f", "dshow", "-rtbufsize", "64M", "-audio_buffer_size", "40", "-i", f"audio={d['id']}"]}
        if d["id"] not in self._modes:
            r = subprocess.run([self.ffmpeg, "-hide_banner", "-f", "dshow", "-list_options", "true", "-i", f"video={d['id']}"], capture_output=True,
                               stdin=subprocess.DEVNULL, creationflags=NO_WINDOW, timeout=15)
            self._modes[d["id"]] = best_mode(r.stderr.decode("utf-8", "replace"))
        m = self._modes[d["id"]]
        how = [x for k in ("vcodec", "pixel_format") if k in m for x in (f"-{k}", m[k])]
        if m:
            how += ["-video_size", m["size"], "-framerate", f"{m['fps']:g}"]
        return {"args": ["-f", "dshow", "-rtbufsize", "256M", *how, "-i", f"video={d['id']}"], "graph": "[0:v]null"}

    # ----- filming

    def _open(self, parts):
        self._t0 = time.time()
        if parts and not self.encoder:
            self.encoder = find_encoder(self.ffmpeg)
            self._t0 = time.time()
        for kind, name in (("screen", "screen.ts"), ("camera", "camera.ts"), ("mic", "mic.mka")):
            src = self._source(kind)
            if src:
                self.tracks[kind] = Track(self.ffmpeg, kind, src, self._t0, self.encoder, parts / name if parts else None,
                                          self._shot, self._level, self._lost)
        if not self.tracks.keys() & {"screen", "camera"}:
            self._close()
            raise ValueError("Pick a camera or a screen first")

    def _close(self):
        tracks, self.tracks = list(self.tracks.values()), {}
        for t in tracks:
            t.ask_stop()
        for t in tracks:
            t.stop()

    def _lost(self, track: Track):
        """A camera was unplugged, or never opened. The rest films on."""
        if self.tracks.get(track.kind) is not track:
            return
        self.problem = track.why()
        if self.what == "preview":
            del self.tracks[track.kind]
        self._changed()

    def preview(self, on: bool):
        with self._lock:
            if self.what in ("countdown", "recording", "paused"):
                return
            if not on:
                self._close()
                self.what = "idle"
            elif self.what == "idle" or not self.tracks:
                self._need_ffmpeg()
                if not self.screens:
                    self.look()
                self.problem = None
                self._open(None)
                self.what = "preview"
                self._left_at = time.time()
                if not self.encoder:        # found now, so the first take starts at once
                    threading.Thread(target=self._try_encoders, daemon=True, name="studio-encoder").start()
                threading.Thread(target=self._mind, daemon=True, name="studio-mind").start()
        self._changed()

    def _try_encoders(self):
        try:
            self.encoder = find_encoder(self.ffmpeg)
        except (OSError, RuntimeError) as e:
            print(f"[studio] {e}")

    def _mind(self):
        """Switches the camera off when nobody looks at the preview any more, and watches the disk during a take."""
        while self.what != "idle":
            time.sleep(1)
            if self.watched:
                self._left_at = time.time()
            if self.what == "preview" and time.time() - self._left_at > NO_PREVIEW_AFTER:
                self.preview(False)
            elif self.what in ("recording", "paused") and self._free() < STOP_FREE:
                self.stop()
                self.problem = "The take was ended because this PC's disk is nearly full. It is saved."
                self._changed()

    def _need_ffmpeg(self):
        if not self.ffmpeg:
            raise RuntimeError("Recording needs ffmpeg on the PC. Install it with: winget install Gyan.FFmpeg")

    def record(self) -> None:
        with self._lock:
            if self.what in ("countdown", "recording", "paused"):
                raise ValueError("Already recording")
            self._need_ffmpeg()
            if self._free() < NEED_FREE:
                raise RuntimeError("Less than 3 GB is free on the disk with your Videos. Make some room first.")
            if not self.screens:
                self.look()
            was, self.what, self._go = self.what, "countdown", 0.0
            self.problem = None
            self._cancel.clear()
            self._changed()
            self._close()
            now = time.localtime()
            tid = time.strftime("%Y-%m-%d %H.%M.%S", now)
            place = self.root / tid
            try:
                (place / "parts").mkdir(parents=True, exist_ok=True)
                self._open(place / "parts")
            except Exception:
                self._drop(place, was)
                raise
            x = self._screen()
            self.take = {"id": tid, "name": time.strftime("Take %d %b %H.%M", now), "at": int(time.time()), "views": [], "pauses": [],
                         "screen": [x["w"], x["h"]] if x else None, "formats": list(self.set["formats"]), "background": self.set["background"],
                         "face": self.set["face"], "start": 0.0, "end": 0.0}
            self._place, mine, tracks = place, self.take, list(self.tracks.values())
            if was == "idle":
                threading.Thread(target=self._mind, daemon=True, name="studio-mind").start()
        # The count begins when everything films, so nothing of the take is missing.
        until = time.time() + 10
        while time.time() < until and not self._cancel.is_set() and any(t.first is None and t.proc.poll() is None for t in tracks):
            time.sleep(0.05)
        bad = [t for t in tracks if t.first is None]
        if bad and not self._cancel.is_set():
            with self._lock:
                if self.take is not mine:
                    return
                why = bad[0].why() if bad[0].proc.poll() is not None else \
                    {"camera": "The camera", "mic": "The microphone", "screen": "The screen"}[bad[0].kind] + " doesn't answer. Pick another one, or try again."
                self._drop(place, was)
            raise RuntimeError(why)
        with self._lock:
            if self.take is not mine:       # cancelled meanwhile
                return
            self._go = time.time() + self.set["countdown"]
        self._changed()
        if self._cancel.wait(max(0.0, self._go - time.time())):
            return
        with self._lock:
            if self.take is not mine or self.what != "countdown":
                return
            at = time.time() - self._t0
            self.take["start"], self.take["views"] = at, [(at, self.view)]
            self.what = "recording"
            self._write(self._place, self.take)
        self._changed()

    def _drop(self, place: Path, back: str):
        """Ends a take that didn't begin and leaves nothing behind."""
        self._close()
        self.take, self.what = None, "idle"
        shutil.rmtree(place, ignore_errors=True)
        try:
            self.root.rmdir()       # only when it's empty
        except OSError:
            pass
        self._changed()
        if back == "preview":
            try:
                self.preview(True)
            except (ValueError, RuntimeError):
                pass

    def cancel(self):
        """Stops the count, or throws away the take that is running."""
        self._cancel.set()
        with self._lock:
            if self.what in ("countdown", "recording", "paused"):
                self._drop(self._place, "preview")

    def show(self, view: str):
        if view not in VIEWS:
            raise ValueError("Unknown view")
        self.view = view
        if self.what in ("recording", "paused") and self.take:
            self.take["views"].append((time.time() - self._t0, view))
            self._note_down()
        self._changed()

    def pause(self, on: bool):
        with self._lock:
            now = time.time() - self._t0
            if on and self.what == "recording":
                self.take["pauses"].append((now, None))
                self.what = "paused"
            elif not on and self.what == "paused":
                self.take["pauses"][-1] = (self.take["pauses"][-1][0], now)
                self.what = "recording"
            self._note_down()
        self._changed()

    def _note_down(self):
        """The take so far, so it can still be made into videos when the PC goes off in the middle of it."""
        if self.take:
            try:
                self._write(self._place, {**self.take, "pauses": [p for p in self.take["pauses"] if p[1] is not None]})
            except OSError:
                pass

    def stop(self) -> str:
        if self.what == "countdown":
            self.cancel()
            return "Nothing was recorded"
        with self._lock:
            if self.what not in ("recording", "paused"):
                raise ValueError("Not recording")
            t, place = self.take, self._place
            t["end"] = time.time() - self._t0
            t["pauses"] = self._pauses(t["end"])
            self._close()
            self.take, self.what = None, "idle"
            self._write(place, t)
            self._takes[t["id"]] = {"place": place, "take": t, "progress": 0.0}
            self._line_up(t["id"])
        self._changed()
        self._takes_changed()
        return "Saved. Making your videos now."

    # ----- the library

    def _write(self, place: Path, take: dict):
        f = place / "take.json"
        f.with_suffix(".tmp").write_text(json.dumps(take, indent=1), encoding="utf-8")
        os.replace(f.with_suffix(".tmp"), f)

    def _load(self):
        self._loaded = True
        for f in self.root.glob("*/take.json") if self.root.is_dir() else []:
            try:
                t = json.loads(f.read_text(encoding="utf-8"))
                kept(t), t["name"], t["formats"]
                if self.take and t["id"] == self.take["id"]:
                    continue
                if not t["end"]:        # it was still filming when the PC or the agent went off
                    t["end"] = max(filmed(self.ffmpeg, f.parent / "parts"), t["start"] + 0.1)
                if t["id"] == f.parent.name:
                    self._takes.setdefault(t["id"], {"place": f.parent, "take": t, "progress": None})
            except (OSError, ValueError, KeyError, TypeError):
                continue
        for tid, x in self._takes.items():      # a video that was still being made when the PC went off
            if not x["take"].get("files") and not x["take"].get("failed"):
                self._line_up(tid)

    def takes(self) -> list:
        if not self._loaded:
            self._load()
        out = []
        for tid, x in list(self._takes.items()):
            t = x["take"]
            if not x["place"].is_dir():
                del self._takes[tid]
                continue
            files = {s: (x["place"] / n).stat().st_size for s, n in (t.get("files") or {}).items() if (x["place"] / n).is_file()}
            whole = sum(f.stat().st_size for f in x["place"].rglob("*") if f.is_file())
            out.append({"id": tid, "name": t["name"], "at": t["at"], "seconds": round(length(t)), "files": files, "size": whole,
                        "progress": x["progress"], "failed": t.get("failed")})
        return sorted(out, key=lambda x: -x["at"])

    def picture(self, tid: str):
        x = self._takes.get(tid)
        try:
            return (x["place"] / "parts" / "picture.jpg").read_bytes() if x else None
        except OSError:
            return None

    def _of(self, tid) -> dict:
        x = self._takes.get(str(tid))
        if not x:
            raise ValueError("That take isn't on the PC any more")
        return x

    def file(self, tid: str, what: str) -> Path:
        x = self._of(tid)
        name = (x["take"].get("files") or {}).get(what)
        if not name or not (x["place"] / name).is_file():
            raise ValueError("That video isn't there")
        return x["place"] / name

    def open(self, tid: str, what: str):
        os.startfile(self._of(tid)["place"] if what == "folder" else self.file(tid, what))

    def rename(self, tid: str, name: str):
        x, name = self._of(tid), " ".join(str(name).split())[:80]
        if not name:
            raise ValueError("Give it a name")
        if x["progress"] is not None:
            raise ValueError("Its videos are still being made. Rename it in a moment.")
        t, files = x["take"], {}
        for shape, old in (t.get("files") or {}).items():
            new = f"{file_name(name)} {SHAPE_NAMES[shape]}.mp4"
            if new != old and (x["place"] / old).is_file():
                try:
                    os.replace(x["place"] / old, x["place"] / new)
                except OSError:
                    raise RuntimeError("The video is open in another app. Close it and try again.") from None
            files[shape] = new
            t["files"] = {**t["files"], shape: new}
        t["name"] = name
        self._write(x["place"], t)
        self._takes_changed()

    def delete(self, tid: str) -> str:
        x = self._of(tid)
        if self._making and self._making[0] == tid:
            self._making[1].kill()
            for _ in range(60):
                if not self._making or self._making[0] != tid:
                    break
                time.sleep(0.05)
        if tid in self._queue:
            self._queue.remove(tid)
        if not _recycle(x["place"]):
            raise RuntimeError("A file of this take is open in another app. Close it and try again.")
        self._takes.pop(tid, None)
        self._takes_changed()
        return "Moved to the Recycle Bin"

    def again(self, tid: str):
        """Makes the videos once more: after a failure, or with today's background and place of the face."""
        x = self._of(tid)
        if x["progress"] is not None:
            return
        x["take"].pop("failed", None)
        x["take"].update(background=self.set["background"], face=self.set["face"], formats=list(self.set["formats"]))
        self._line_up(tid)
        self._takes_changed()

    def _line_up(self, tid: str):
        self._takes[tid]["progress"] = 0.0
        if tid not in self._queue:
            self._queue.append(tid)
        if not getattr(self, "_worker", None):
            self._worker = threading.Thread(target=self._work, daemon=True, name="studio-make")
            self._worker.start()
        self._have.set()

    def _work(self):
        while True:
            self._have.wait()
            self._have.clear()
            while self._queue and not self._quitting:
                if self.what in ("countdown", "recording", "paused"):   # the take being filmed comes first
                    time.sleep(1)
                    continue
                tid = self._queue.pop(0)
                x = self._takes.get(tid)
                if x:
                    self._make(tid, x)

    def _make(self, tid: str, x: dict):
        t, told = x["take"], [0.0]

        def progress(p):
            x["progress"] = p
            if time.time() - told[0] > 0.7:
                told[0] = time.time()
                self._takes_changed()

        def running(p):
            self._making = (tid, p)

        try:
            self.encoder = self.encoder or find_encoder(self.ffmpeg)
            old = set((t.get("files") or {}).values())
            t["files"] = make(self.ffmpeg, self.encoder, x["place"], t, progress, running)
            for name in old - set(t["files"].values()):
                (x["place"] / name).unlink(missing_ok=True)
            t.pop("failed", None)
        except Exception as e:
            if self._quitting:
                return
            t["failed"] = f"{e}"[:200]
        self._making, x["progress"] = None, None
        if x["place"].is_dir() and tid in self._takes:
            try:
                self._write(x["place"], t)
            except OSError:
                pass
        self._takes_changed()

    # ----- settings

    def change(self, a: dict):
        with self._lock:
            busy = self.what in ("countdown", "recording", "paused")
            devices_before = (self.set["camera"], self.set["mic"], self.screen_id)
            if busy and a.keys() & {"camera", "mic", "screen", "formats"}:
                raise ValueError("Change that after the take")
            for k, names in (("camera", self.cams), ("mic", self.mics)):
                if k in a and (a[k] == "" or a[k] in [d["name"] for d in names]):
                    self.set[k] = a[k]
            if "screen" in a and (a["screen"] == "" or a["screen"] in [x["id"] for x in self.screens]):
                self.screen_id = a["screen"]
            if "formats" in a:
                self.set["formats"] = [s for s in SHAPES if s in (a["formats"] or [])] or self.set["formats"]
            if a.get("background") in BACKGROUNDS:
                self.set["background"] = a["background"]
            if "countdown" in a:
                self.set["countdown"] = max(0, min(10, int(a["countdown"])))
            if "face" in a:
                self.set["face"] = max(0, min(100, int(a["face"])))
            if busy and self.take:
                self.take.update(background=self.set["background"], face=self.set["face"])
            if self.what == "preview" and devices_before != (self.set["camera"], self.set["mic"], self.screen_id):
                self._close()
                self.what = "idle"
                try:
                    self.preview(True)
                except ValueError as e:
                    self.problem = str(e)
        self._save(self.set)
        self._changed()

    def quit(self):
        """The agent is closing: end a running take properly, so it can be made into videos next time."""
        self._quitting = True       # videos not made yet are made the next time
        self._cancel.set()
        if self.what in ("recording", "paused"):
            self.stop()
        else:
            self._close()
        if self._making:
            self._making[1].kill()


def shot_text(src: str, jpg: bytes) -> str:
    return json.dumps({"type": "studio_shot", "src": src, "jpg": base64.b64encode(jpg).decode()})
