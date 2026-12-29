"""Voice typing: the phone's String Deck keyboard sends what its microphone hears, this PC writes it down and sends clean text back. The
sound stays between the two: Whisper runs here (whisper_worker.py) and nothing is kept.

The keyboard has a connection of its own: hello{role: "voice"}, then
agent -> {"type":"voice","state":"loading"|"ready"|"missing","problem"}
phone -> {"type":"start","langs":["en","hi"],"english","clean","words":[],"snippets":[{"say","write"}],"field","auto"}, then binary: 16 kHz
         mono 16-bit sound, then {"type":"stop"} or {"type":"cancel"}
agent -> {"type":"heard","text"} after each pause, {"type":"done","text","said","lang"}, or {"type":"failed","message"}
"""
import array
import asyncio
import json
import os
import subprocess
import sys
import threading
import time
from pathlib import Path

from websockets.exceptions import ConnectionClosed

from .studio import _tie
from .tidy import tidy

RATE = 16000
STEP = RATE // 10 * 2           # a tenth of a second, in bytes
LANGS = ("en", "hi", "pa", "ur", "bn", "gu", "mr", "ta", "te", "es", "fr", "de", "pt", "it", "ar", "ru", "ja", "zh")
MODELS = ("large-v3-turbo", "small", "base")      # what a PC without a big graphics card can still do while you wait
LONGEST = 600                   # seconds in one go
REST = 600                      # the helper leaves the memory after so long without work
SETUP = "Voice typing needs faster-whisper on the PC. The String Deck page on GitHub says how to add it (Voice typing)."


def find_python() -> str | None:
    """A Python on this PC that has faster-whisper."""
    own = os.environ.get("STRINGDECK_SPEECH_PYTHON")
    if own:
        return own if Path(own).exists() else None
    import winreg
    seen = [Path(sys.executable).with_name("python.exe")]
    for root in (winreg.HKEY_CURRENT_USER, winreg.HKEY_LOCAL_MACHINE):
        try:
            with winreg.OpenKey(root, r"Software\Python\PythonCore") as k:
                for i in range(winreg.QueryInfoKey(k)[0]):
                    try:
                        seen.append(Path(winreg.QueryValue(k, winreg.EnumKey(k, i) + r"\InstallPath")) / "python.exe")
                    except OSError:
                        pass
        except OSError:
            pass
    for p in seen:
        user = Path(os.environ.get("APPDATA", "")) / "Python" / p.parent.name / "site-packages"
        if p.exists() and any((d / "faster_whisper").is_dir() for d in (p.parent / "Lib" / "site-packages", p.parent.parent / "Lib" / "site-packages", user)):
            return str(p)
    return None


def find_models() -> dict:
    """The Whisper models already on this PC: name -> folder."""
    hub = Path(os.environ.get("HF_HOME") or Path.home() / ".cache" / "huggingface") / "hub"
    out = {}
    for name in MODELS + tuple(m + ".en" for m in MODELS[1:]):
        for d in hub.glob(f"models--*--faster-whisper-{name}"):
            for f in d.glob("snapshots/*/model.bin"):
                out[name] = str(f.parent)
    return out


def pick(models: dict, langs: list, english: bool) -> str | None:
    if langs == ["en"] and "large-v3-turbo" not in models and "small.en" in models:
        return models["small.en"]
    order = [m for m in MODELS if not (english and m == "large-v3-turbo")]     # turbo never learned to translate
    order += ["base.en"] if langs == ["en"] else []
    return next((models[m] for m in order if m in models), None)


class Helper:
    """The Whisper process: started when the keyboard opens, gone after ten quiet minutes. One question at a time."""

    def __init__(self):
        self._lock, self._proc, self._n, self._used = threading.Lock(), None, 0, 0.0

    def ask(self, q: dict, pcm: bytes = b"") -> dict:
        with self._lock:
            if not self._proc or self._proc.poll() is not None:
                py = find_python()
                if not py:
                    raise RuntimeError(SETUP)
                self._proc = subprocess.Popen([py, str(Path(__file__).with_name("whisper_worker.py"))], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                              stderr=subprocess.DEVNULL, creationflags=subprocess.CREATE_NO_WINDOW,
                                              cwd=str(Path(py).parent))
                _tie(self._proc)
                threading.Thread(target=self._rest, args=(self._proc,), daemon=True, name="voice-rest").start()
            self._n += 1
            self._used = time.monotonic()
            try:
                self._proc.stdin.write(json.dumps({**q, "id": self._n, "n": len(pcm)}).encode() + b"\n" + pcm)
                self._proc.stdin.flush()
                line = self._proc.stdout.readline()
            except OSError:
                line = b""
            self._used = time.monotonic()
            if not line:
                self._proc = None
                raise RuntimeError("The speech helper on the PC stopped")
            a = json.loads(line)
            if a.get("error"):
                print(f"[voice] {a['error']}")
                raise RuntimeError("The PC couldn't write that down")
            return a

    def _rest(self, proc):
        while proc.poll() is None:
            time.sleep(15)
            with self._lock:
                if time.monotonic() - self._used > REST:
                    proc.kill()

    def quit(self):
        p = self._proc
        if p:
            p.kill()


def loud(pcm: bytes) -> float:
    a = array.array("h", pcm)
    return (sum(x * x for x in a[::4]) / max(1, len(a[::4]))) ** 0.5


class Ear:
    """Follows the sound as it comes in: where someone speaks, and where they pause."""

    def __init__(self):
        self.pcm = bytearray()      # not written down for good yet
        self.floor = 200.0          # how loud the room is by itself
        self.done = 0               # how far [pcm] was looked at
        self.last = 0               # where speech was last heard
        self.any = False
        self.total = 0

    def feed(self, data: bytes):
        self.pcm += data
        self.total += len(data)
        while len(self.pcm) - self.done >= STEP:
            v = loud(bytes(self.pcm[self.done:self.done + STEP]))
            self.done += STEP
            self.floor = min(self.floor * 1.02, max(v, 30.0))
            if v > max(self.floor * 2.5, 110):
                self.last, self.any = self.done, True

    @property
    def quiet(self) -> float:
        return (self.done - self.last) / 2 / RATE

    @property
    def seconds(self) -> float:
        return len(self.pcm) / 2 / RATE

    def take(self) -> bytes:
        out, self.pcm = bytes(self.pcm), bytearray()
        self.done = self.last = 0
        return out


def _wish(m: dict) -> dict:
    langs = [l for l in dict.fromkeys(m.get("langs") or []) if l in LANGS][:6] or ["en"]
    snippets = [{"say": str(s["say"]).strip()[:80], "write": str(s["write"])[:2000]} for s in (m.get("snippets") or [])[:60]
                if isinstance(s, dict) and str(s.get("say") or "").strip() and s.get("write")]
    field = m.get("field") if m.get("field") in ("text", "line", "email", "url", "search", "number") else "text"
    return {"langs": langs, "english": bool(m.get("english")), "clean": m.get("clean") is not False, "field": field, "snippets": snippets,
            "words": [str(w).strip()[:60] for w in (m.get("words") or [])[:80] if str(w).strip()], "auto": bool(m.get("auto"))}


class Take:
    """One time of speaking. What is said before a pause is written down during it, so that little is left to do at Stop."""

    def __init__(self, helper, wish: dict, send):
        self.helper, self.wish, self.send = helper, wish, send
        self.ear, self.parts, self.lang = Ear(), [], None
        self.sure = wish["langs"][0] if len(wish["langs"]) == 1 else None    # the language, once enough was heard to tell
        self.early = None           # (how much sound it covers, its answer): the newest try at the part still open
        self.job, self.over = None, False

    def _model(self):
        path = pick(find_models(), self.wish["langs"], self.wish["english"])
        if not path:
            raise RuntimeError(SETUP)
        return path

    async def _hear(self, pcm: bytes, do: str = "hear") -> dict:
        w = self.wish
        q = {"do": do, "model": self._model(), "langs": [self.sure] if self.sure else w["langs"], "english": w["english"], "words": w["words"], "before": self.parts[-1][-200:] if self.parts else ""}
        a = await asyncio.get_running_loop().run_in_executor(None, self.helper.ask, q, pcm)
        if not self.sure and a.get("lang") and len(pcm) >= 3 * 2 * RATE:
            self.sure = a["lang"]
        return a

    async def feed(self, data: bytes) -> bool:
        """Takes in sound; True when it is time to stop by itself."""
        if self.over:
            return False
        e = self.ear
        e.feed(data)
        idle = not self.job or self.job.done()
        if idle and e.any and e.last and e.quiet >= 0.5 and (not self.early or self.early[0] < e.last):
            self.job = asyncio.ensure_future(self._try())
        elif idle and not self.sure and e.last >= 3 * 2 * RATE:     # use the time while you speak: it saves seconds after Stop
            self.job = asyncio.ensure_future(self._which())
        return e.total / 2 / RATE > LONGEST or bool(self.wish["auto"] and e.any and e.quiet >= 2.0 and (self.parts or e.last))

    async def _which(self):
        try:
            await self._hear(bytes(self.ear.pcm), "which")
        except Exception:
            self.sure = self.wish["langs"][0]

    async def _try(self):
        e, end = self.ear, self.ear.done
        try:
            a = await self._hear(bytes(e.pcm[:end]))
        except Exception:
            return      # Stop tries again and says what is wrong
        if self.over:
            return
        self.early = (end, a)
        await self.send({"type": "heard", "text": " ".join(self.parts + [a["text"]]).strip()})
        if end / 2 / RATE >= 18:        # Whisper listens to 30 seconds at most: this part is finished
            self._keep(a)
            del e.pcm[:end]
            e.done, e.last = e.done - end, max(0, e.last - end)
            self.early = None

    def _keep(self, a: dict):
        if a["text"]:
            self.parts.append(a["text"])
            self.lang = a["lang"] or self.lang

    async def stop(self):
        if self.job:
            await asyncio.wait([self.job])
        self.over = True
        e = self.ear
        if e.any and e.last:
            if self.early and self.early[0] >= e.last:
                self._keep(self.early[1])
            else:
                self._keep(await self._hear(e.take()))
        said = " ".join(self.parts).strip()
        w = self.wish
        lang = "en" if w["english"] else self.lang or w["langs"][0]
        text = tidy(said, lang, w["field"], w["clean"], w["words"], w["snippets"])
        await self.send({"type": "done", "text": text, "said": said, "lang": self.lang})


class Voice:
    def __init__(self):
        self.helper = Helper()

    def state(self) -> dict:
        ok = bool(find_models()) and bool(find_python())
        return {"type": "voice", "state": "loading" if ok else "missing", "problem": None if ok else SETUP}

    async def session(self, ws):
        loop, take = asyncio.get_running_loop(), None

        async def send(m):
            try:
                await ws.send(json.dumps(m))
            except ConnectionClosed:
                pass

        async def warm():
            """Load Whisper as the keyboard opens, not when you have finished speaking."""
            path = pick(find_models(), ["en", "hi"], False) or pick(find_models(), ["en"], False)
            try:
                await loop.run_in_executor(None, self.helper.ask, {"do": "load", "model": path})
                await send({"type": "voice", "state": "ready", "problem": None})
            except Exception as e:
                await send({"type": "voice", "state": "missing", "problem": str(e)})

        async def finish(t):
            try:
                await t.stop()
            except Exception as e:
                t.over = True
                await send({"type": "failed", "message": str(e)})

        s = await loop.run_in_executor(None, self.state)
        await send(s)
        jobs = {asyncio.ensure_future(warm())} if s["state"] == "loading" else set()
        try:
            async for raw in ws:
                if isinstance(raw, bytes):
                    if take and await take.feed(raw):
                        await send({"type": "stopped"})
                        jobs.add(asyncio.ensure_future(finish(take)))
                        take = None
                    continue
                try:
                    m = json.loads(raw)
                except ValueError:
                    continue
                kind = m.get("type") if isinstance(m, dict) else None
                if kind == "start":
                    if take:
                        take.over = True
                    take = Take(self.helper, _wish(m), send)
                elif kind == "stop" and take:
                    jobs.add(asyncio.ensure_future(finish(take)))
                    take = None
                elif kind == "cancel" and take:
                    take.over, take = True, None
        except ConnectionClosed:
            pass
        finally:
            if take:
                take.over = True
            for j in jobs:
                j.cancel()
