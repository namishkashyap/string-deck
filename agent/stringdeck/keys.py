"""Your own keys: a name, an icon, a colour and the steps the PC does when you tap it.

A custom key in config.json (beside the launcher's app, run and action items):
  {"id": "9f2c01ab", "name": "Export PNG", "icon": "image", "color": "#FF7A59", "page": "3b0d",
   "steps": [{"do": "keys", "keys": ["ctrl", "alt", "s"]}, {"do": "wait", "ms": 500}, {"do": "text", "text": "final"}],
   "off":  {"name": "...", "steps": [...]},     an on/off key: the second tap does these
   "hold": {"steps": [...]},                    holding the key does these
   "double": {"steps": [...]},                  two quick taps do these
   "lit": {"is": "muted"},                      the key lights up while this is so (world.py); an on/off key follows it too
   "pic": "3f2a91c07be4d5a6.webp"}              its own picture or GIF in place of the icon (pictures.py)
Steps: keys | text | open {"app": id} or {"run": file, folder, link or program} | wait {"ms"} | sound {"file"} |
  home {"id": Home Assistant entity, "name"} | web {"url", "method", "body"} | plugin {"file", "action"} | action {"action": one of ACTIONS} |
  if {"when": condition, "then": [steps], "else": [steps]} | set {"name", "how": to|add|flip, "to"} (a variable, see world.py).
A folder is {"id", "name", "folder": true, ...}: the keys whose "page" is its id are inside it. Folders are on pages, never in each other.
A slider is {"id", "name", "slider": {"what": volume|brightness|app|home, "app"?, "of"?, "tall"?}, ...} (moved by extras.py).
Pages of keys are config.json's "key_pages": [{"id": "main", "name": "Keys"}, ...]; a key without "page" is on the first.
"""
import asyncio
import base64
import ctypes
import json
import os
import re
import secrets
import threading
import time
import urllib.error
import urllib.request
from ctypes import wintypes as wt
from pathlib import Path

from . import apps as launcher
from . import pictures, screen, world as worlds

MAX_KEYS, MAX_PER_PAGE, MAX_PAGES, MAX_STEPS, MAX_WAIT, MAX_TEXT = 200, 48, 12, 20, 30_000, 2000
MAX_DEEP = 3         # an if in an if in an if
NEWER = {"if", "set"}   # steps a phone app from before them can't show, so it can't change their key either
# What an "action" step can do, besides the built-in shortcut keys. Nothing here can lose work.
ACTIONS = {"toggle_mute", "vol_up", "vol_down", "play_pause", "next", "prev", "lock", "screen_off", "sleep"}
MODS = ("ctrl", "shift", "alt", "win")


# ---------- making items safe to store ----------

def _keys(value) -> list:
    """["CTRL","s"] -> ["ctrl","s"], modifiers first, or [] when a key isn't known."""
    if not isinstance(value, list):
        return []
    names = [str(k).lower() for k in value][:5]
    try:
        for k in names:
            screen._vk(k)
    except ValueError:
        return []
    return [m for m in MODS if m in names] + list(dict.fromkeys(k for k in names if k not in MODS))


def _step(s, deep: int = 0) -> dict | None:
    if not isinstance(s, dict):
        return None
    do = s.get("do")
    if do == "keys":
        keys = _keys(s.get("keys"))
        return {"do": "keys", "keys": keys} if keys else None
    if do == "text":
        text = str(s.get("text", ""))[:MAX_TEXT]
        return {"do": "text", "text": text} if text else None
    if do == "open":
        name = str(s.get("name", "")).strip()[:60]
        named = {"name": name} if name else {}
        if s.get("app"):
            return {"do": "open", "app": str(s["app"]).strip()[:300], **named}
        run = str(s.get("run", "")).strip().strip('"')[:400]
        return {"do": "open", "run": run, **named} if run else None
    if do == "sound":
        name = os.path.basename(str(s.get("file", ""))).strip()[:120]
        return {"do": "sound", "file": name} if name else None
    if do == "home":
        eid = str(s.get("id", "")).strip()
        return {"do": "home", "id": eid, "name": str(s.get("name") or eid)[:60]} if re.fullmatch(r"[a-z_]{2,30}\.[a-z0-9_]{1,120}", eid) else None
    if do == "web":
        url = str(s.get("url", "")).strip()[:1000]
        if not re.fullmatch(r"https?://[^/\s@?#]+([/?#]\S*)?", url):
            return None
        return {"do": "web", "url": url, "method": "POST" if s.get("method") == "POST" else "GET", "body": str(s.get("body") or "")[:MAX_TEXT]}
    if do == "plugin":
        file, action = os.path.basename(str(s.get("file", "")))[:80], str(s.get("action", ""))[:60]
        return {"do": "plugin", "file": file, "action": action} if file.endswith(".py") and action else None
    if do == "wait":
        try:
            return {"do": "wait", "ms": max(50, min(MAX_WAIT, int(s.get("ms", 500))))}
        except (TypeError, ValueError):
            return None
    if do == "if" and deep < MAX_DEEP:
        when, yes, no = worlds.clean(s.get("when")), _steps(s.get("then"), deep + 1), _steps(s.get("else"), deep + 1)
        return {"do": "if", "when": when, "then": yes, "else": no} if when and (yes or no) else None
    if do == "set":
        name, how = str(s.get("name") or "").strip(), s.get("how") if s.get("how") in ("add", "flip") else "to"
        to = str(s.get("to", "")).strip()[:200]
        if not worlds.NAME.fullmatch(name) or (how == "add" and worlds.number(to) is None):
            return None
        return {"do": "set", "name": name, "how": how, "to": "" if how == "flip" else to}
    if do == "action" and (s.get("action") in ACTIONS or s.get("action") in launcher.KEYS):
        return {"do": "action", "action": s["action"]}
    return None


def _steps(value, deep: int = 0) -> list:
    return [c for c in (_step(s, deep) for s in (value if isinstance(value, list) else [])[:MAX_STEPS]) if c]


def every(steps: list):
    """Each step, and those inside an if."""
    for s in steps or []:
        yield s
        if s["do"] == "if":
            yield from every(s["then"])
            yield from every(s["else"])


def newer(item: dict) -> bool:
    """Does it have steps that an older phone app would lose when it saves the key?"""
    return any(s["do"] in NEWER for part in parts(item) for s in every(part.get("steps")))


def waits(steps: list) -> int:
    """How long the steps can wait, in ms."""
    return sum(max(waits(s["then"]), waits(s["else"])) if s["do"] == "if" else s.get("ms", 0) for s in steps)


def look(item: dict) -> dict:
    """The parts any key can have: its page, picture or icon, and colour."""
    out = {}
    if re.fullmatch(r"[a-z0-9]{1,16}", str(item.get("page") or "")) and item["page"] != "main":
        out["page"] = item["page"]
    if pictures.NAME.fullmatch(str(item.get("pic") or "")):
        out["pic"] = item["pic"]
    elif re.fullmatch(r"[a-z0-9_]{1,30}", str(item.get("icon") or "")):
        out["icon"] = item["icon"]
    if re.fullmatch(r"#[0-9A-Fa-f]{6}", str(item.get("color") or "")):
        out["color"] = item["color"].upper()
    return out


def _id(item: dict) -> str:
    kid = str(item.get("id") or "")
    return kid if re.fullmatch(r"[0-9a-f]{8}", kid) else secrets.token_hex(4)


def folder(item: dict) -> dict | None:
    name = str(item.get("name", "")).strip()[:40]
    return {"id": _id(item), "name": name, "folder": True, **look(item)} if name else None


def slider(item: dict) -> dict | None:
    s, name = item.get("slider"), str(item.get("name", "")).strip()[:40]
    if not isinstance(s, dict) or not name:
        return None
    out = {"what": s.get("what")}
    if out["what"] == "app":
        out["app"] = str(s.get("app") or "").lower().strip()[:80]
        if not re.fullmatch(r'system|[^\\/:*?"<>|]+\.exe', out["app"]):
            return None
    elif out["what"] == "home":
        out["of"] = str(s.get("of") or "")
        if not re.fullmatch(r"(light|media_player|fan|cover)\.[a-z0-9_]{1,120}", out["of"]):
            return None
    elif out["what"] not in ("volume", "brightness"):
        return None
    if s.get("tall"):
        out["tall"] = True
    return {"id": _id(item), "name": name, "slider": out, **look(item)}


def clean(item: dict) -> dict | None:
    """A custom key made safe to store, or None."""
    name, steps = str(item.get("name", "")).strip()[:40], _steps(item.get("steps"))
    if not name or not steps:
        return None
    out = {"id": _id(item), "name": name, "steps": steps, **look(item)}
    lit = worlds.clean(item.get("lit"))
    if lit:
        out["lit"] = lit
    off = item.get("off")
    if isinstance(off, dict) and _steps(off.get("steps")):
        out["off"] = {"name": str(off.get("name", "")).strip()[:40], "steps": _steps(off["steps"])}
    for more in ("hold", "double"):
        if isinstance(item.get(more), dict) and _steps(item[more].get("steps")):
            out[more] = {"steps": _steps(item[more]["steps"])}
    return out


def pages(value) -> list:
    """The key pages made safe: the first is always "main"."""
    out = [{"id": "main", "name": "Keys"}]
    for p in value if isinstance(value, list) else []:
        if not isinstance(p, dict):
            continue
        pid, name = str(p.get("id", "")), str(p.get("name", "")).strip()[:24]
        app = str(p.get("app") or "").lower().strip()[:80]   # the app it is for: it comes up when that app is in front
        app = {"app": app, "app_name": str(p.get("app_name") or app)[:40]} if re.fullmatch(r'[^\\/:*?"<>|]+\.exe', app) else {}
        if pid == "main":
            out[0].update(name=name or "Keys", **app)
        elif re.fullmatch(r"[a-z0-9]{1,16}", pid) and pid not in {q["id"] for q in out} and len(out) < MAX_PAGES:
            out.append({"id": pid, "name": name or f"Page {len(out) + 1}", **app})
    return out


def settle(items: list, key_pages: list) -> list:
    """Keys whose page is gone go to the first page, and no two keys share an id."""
    pages, folders, seen = {p["id"] for p in key_pages}, {a["id"] for a in items if a.get("folder")}, set()
    for a in items:
        if a.get("page") and a["page"] not in (pages if a.get("folder") else pages | folders):
            del a["page"]
        if a.get("id"):
            while a["id"] in seen:
                a["id"] = secrets.token_hex(4)
            seen.add(a["id"])
    return items


# ---------- doing the steps ----------

def _open(step: dict):
    if step.get("app"):
        launcher.launch({"name": "", "app": step["app"]})
        return
    target = os.path.expandvars(step["run"])
    try:
        os.startfile(target)   # never through a command line
    except OSError:
        raise ValueError(f"Couldn't open {target}") from None


def _web(step: dict, values: dict):
    """Call a web address, like a webhook of IFTTT, Node-RED or n8n."""
    step = {**step, "url": worlds.fill(step["url"], values, web=True), "body": worlds.fill(step["body"], values)}
    body = step["body"].encode() if step["method"] == "POST" else None
    kind = "application/json" if step["body"].lstrip()[:1] in ("{", "[") else "text/plain; charset=utf-8"
    r = urllib.request.Request(step["url"], body, {"User-Agent": "StringDeck", **({"Content-Type": kind} if body is not None else {})}, method=step["method"])
    try:
        urllib.request.urlopen(r, timeout=8).close()
    except urllib.error.HTTPError as e:
        raise ValueError(f"The web address answered with error {e.code}") from None
    except (OSError, ValueError):
        raise ValueError("The web address can't be reached") from None


async def run(steps: list, act, world=None):
    """Do the steps one after the other. [act] runs one of the agent's own commands; [world] answers the ifs and keeps the variables."""
    values = world.vars if world else {}
    loop = asyncio.get_running_loop()
    for i, s in enumerate(steps):
        do = s["do"]
        if do == "wait":
            await asyncio.sleep(s["ms"] / 1000)
            continue
        if i and steps[i - 1]["do"] != "wait":
            await asyncio.sleep(0.06)   # apps drop keys that arrive back to back
        if do == "keys":
            if set(s["keys"]) == {"win", "l"}:   # Windows ignores this one from programs
                await act("lock", {})
            else:
                await loop.run_in_executor(None, screen.combo, s["keys"])
        elif do == "text":
            await loop.run_in_executor(None, screen.type_text, worlds.fill(s["text"], values))
        elif do == "open":
            await loop.run_in_executor(None, _open, s)
        elif do == "sound":
            await act("sound_play", {"file": s["file"]})
        elif do == "home":
            await act("home_tap", {"id": s["id"]})
        elif do == "plugin":
            await act("plugin_run", {"file": s["file"], "action": s["action"]})
        elif do == "web":
            await loop.run_in_executor(None, _web, s, values)
        elif do == "action":
            await act(s["action"] if s["action"] in ACTIONS else "key_" + s["action"], {})
        elif do == "if" and world:
            await run(s["then"] if world.check(s["when"]) else s["else"], act, world)
        elif do == "set" and world:
            world.set(s["name"], s["how"], worlds.fill(s["to"], values))


# ---------- "press it on the PC": reading one shortcut from the PC's keyboard ----------

_LR = {0xA0: "shift", 0xA1: "shift", 0xA2: "ctrl", 0xA3: "ctrl", 0xA4: "alt", 0xA5: "alt", 0x5B: "win", 0x5C: "win",
       0x10: "shift", 0x11: "ctrl", 0x12: "alt"}


def key_name(vk: int) -> str | None:
    """The name of a key by its code: "s", "f5", "enter", "plus"..."""
    for name, code in screen.VKS.items():
        if code == vk:
            return name
    if 0x30 <= vk <= 0x39 or 0x41 <= vk <= 0x5A:
        return chr(vk).lower()
    ch = ctypes.windll.user32.MapVirtualKeyW(vk, 2) & 0x7FFF
    return chr(ch).lower() if 0x20 < ch < 0x250 else None


class _KBD(ctypes.Structure):
    _fields_ = [("vk", wt.DWORD), ("scan", wt.DWORD), ("flags", wt.DWORD), ("time", wt.DWORD), ("extra", ctypes.c_size_t)]


class Recorder:
    """Waits for one shortcut on the PC's keyboard. The keys pressed meanwhile stay out of the app in front, and only that
    one shortcut is read. Runs only while a phone's key editor asks for it, ten seconds at most."""

    def __init__(self):
        self._busy = threading.Lock()
        self._stop = threading.Event()

    def stop(self):
        self._stop.set()

    def feed(self, st: dict, vk: int, down: bool) -> bool:
        """One key going down or up; True keeps it from the app in front. A key held since before isn't ours, so its up passes."""
        if down:
            if st["keys"] is not None and vk not in st["held"]:
                return False   # we have the shortcut: what is typed next belongs to the person
            st["held"].add(vk)
            if st["keys"] is None and vk not in _LR:
                name = key_name(vk)
                if name:
                    mods = {_LR[v] for v in st["held"] if v in _LR}
                    st["keys"] = [m for m in MODS if m in mods] + [name]
            return True
        if vk in st["held"]:
            st["held"].discard(vk)
            return True
        return False

    def record(self, seconds: float = 10) -> list | None:
        if not self._busy.acquire(blocking=False):
            raise ValueError("Already listening for a shortcut")
        self._stop.clear()
        u32 = ctypes.WinDLL("user32", use_last_error=True)
        st = {"held": set(), "keys": None}
        proto = ctypes.WINFUNCTYPE(ctypes.c_ssize_t, ctypes.c_int, wt.WPARAM, wt.LPARAM)
        u32.SetWindowsHookExW.argtypes = [ctypes.c_int, proto, wt.HINSTANCE, wt.DWORD]
        u32.SetWindowsHookExW.restype = wt.HHOOK
        u32.CallNextHookEx.argtypes = [wt.HHOOK, ctypes.c_int, wt.WPARAM, wt.LPARAM]
        u32.CallNextHookEx.restype = ctypes.c_ssize_t
        u32.UnhookWindowsHookEx.argtypes = [wt.HHOOK]

        def on_key(code, wparam, lparam):
            if code == 0:
                k = ctypes.cast(lparam, ctypes.POINTER(_KBD)).contents
                if self.feed(st, k.vk, wparam in (0x100, 0x104)):
                    return 1
            return u32.CallNextHookEx(None, code, wparam, lparam)

        cb = proto(on_key)
        hook = None
        try:
            hook = u32.SetWindowsHookExW(13, cb, None, 0)
            if not hook:
                raise ValueError("Windows didn't let String Deck listen for the shortcut")
            msg = wt.MSG()
            end = time.monotonic() + seconds
            while time.monotonic() < end and not self._stop.is_set():
                while u32.PeekMessageW(ctypes.byref(msg), None, 0, 0, 1):
                    pass
                if st["keys"] is not None and not st["held"]:
                    break
                if st["keys"] is not None:   # a moment for the fingers to come up
                    end = min(end, time.monotonic() + 1.5) if "late" not in st else end
                    st["late"] = True
                time.sleep(0.004)
            return st["keys"]
        finally:
            if hook:
                u32.UnhookWindowsHookEx(hook)
            self._busy.release()


# ---------- layouts kept as files ----------

EXT = ".stringdeck.json"
MAX_LAYOUT = 24_000_000


def parts(item: dict) -> list:
    """Everything a key can do: its tap, second tap, hold and double tap."""
    return [item] + [item[k] for k in ("off", "hold", "double") if item.get(k)]


def save_layout(folder: Path, name: str, items: list, key_pages: list) -> Path:
    folder.mkdir(parents=True, exist_ok=True)
    stem = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", name).strip(" .")[:60] or "My keys"
    path, n = folder / (stem + EXT), 1
    while path.exists():
        n += 1
        path = folder / f"{stem} ({n}){EXT}"
    pics, room = {}, MAX_LAYOUT * 2 // 3
    for n in dict.fromkeys(a["pic"] for a in items if a.get("pic")):
        data = pictures.read(n)
        if data and len(data) * 4 // 3 < room:
            pics[n] = base64.b64encode(data).decode()
            room -= len(pics[n])
    out = {"string_deck_keys": 1, "name": stem, "pages": key_pages, "keys": items, **({"pictures": pics} if pics else {})}
    path.write_text(json.dumps(out, indent=2, ensure_ascii=False),
                    encoding="utf-8")
    return path


def read_layout(path: Path, use: bool = False) -> tuple:
    """(pages, keys) of a layout file, checked like anything else that is stored. [use] also takes in its pictures."""
    if path.stat().st_size > MAX_LAYOUT:
        raise ValueError("That file is too big to be a key layout")
    try:
        data = json.loads(path.read_text(encoding="utf-8-sig"))
        assert isinstance(data, dict) and data.get("string_deck_keys") and isinstance(data.get("keys"), list)
    except (ValueError, AssertionError):
        raise ValueError("That isn't a String Deck key layout") from None
    ps = pages(data.get("pages"))
    items = settle([c for c in (launcher.clean(a) for a in data["keys"][:MAX_KEYS]) if c], ps)
    if use:
        for n, b64 in list(data["pictures"].items())[:MAX_KEYS] if isinstance(data.get("pictures"), dict) else []:
            try:
                pictures.take(str(n), base64.b64decode(b64))
            except (ValueError, TypeError):
                pass
        for a in items:
            if a.get("pic") and pictures.read(a["pic"]) is None:
                del a["pic"]
    return ps, items


def opens(items: list) -> list:
    """Every program, file, folder and link these keys can open, to look at before using someone else's layout."""
    out = []
    for a in items:
        if a.get("run"):
            out.append(a["run"])
        for part in parts(a):
            for s in every(part.get("steps")):
                if s["do"] == "open":
                    out.append(s.get("run") or s.get("name") or s["app"])
                elif s["do"] == "web":
                    out.append(s["url"] + (f" (sends: {s['body']})" if s["body"] else ""))
                elif s["do"] == "home":
                    out.append(f"{s['name']} ({s['id']}, smart home)")
                elif s["do"] == "plugin":
                    out.append(f"{s['file']}: {s['action']} (add-on)")
    return list(dict.fromkeys(out))


def types_text(items: list) -> list:
    """Every text these keys type. Shown whole: a text can be a command typed into the Run box."""
    all_steps = [s for a in items for part in parts(a) for s in every(part.get("steps"))]
    texts = [s["text"] for s in all_steps if s["do"] == "text"]
    # A text can also be put together from variables, so what those are set to is shown too.
    if any("{" in t for t in texts):
        texts += [f"{{{s['name']}}} = {s['to']}" for s in all_steps if s["do"] == "set" and s["to"]]
    return list(dict.fromkeys(texts))


def layouts(folders: list) -> list:
    out = []
    for folder in folders:
        for p in folder.glob("*" + EXT) if folder.is_dir() else []:
            try:
                ps, items = read_layout(p)
                out.append({"file": p.name, "name": p.name[:-len(EXT)], "at": int(p.stat().st_mtime), "keys": len(items),
                            "pages": [q["name"] for q in ps], "opens": opens(items), "types": types_text(items)})
            except (OSError, ValueError):
                continue
    return sorted(out, key=lambda x: -x["at"])[:40]
