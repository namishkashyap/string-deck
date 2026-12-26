"""Which app is in front on the PC, so a phone can bring up the page of keys made for it."""
import ctypes
import os
import threading
import time
from ctypes import wintypes as wt

import psutil
import win32api

_u32 = ctypes.WinDLL("user32")
_u32.GetForegroundWindow.restype = wt.HWND
_u32.GetWindowThreadProcessId.argtypes = [wt.HWND, ctypes.POINTER(wt.DWORD)]
_u32.GetWindowTextW.argtypes = [wt.HWND, wt.LPWSTR, ctypes.c_int]
_u32.IsWindowVisible.argtypes = [wt.HWND]
_u32.GetWindow.argtypes = [wt.HWND, wt.UINT]
_u32.GetWindow.restype = wt.HWND
_ENUM = ctypes.WINFUNCTYPE(wt.BOOL, wt.HWND, wt.LPARAM)
_u32.EnumWindows.argtypes = [_ENUM, wt.LPARAM]
_u32.EnumChildWindows.argtypes = [wt.HWND, _ENUM, wt.LPARAM]

BROWSERS = {"chrome.exe", "msedge.exe", "firefox.exe", "brave.exe", "opera.exe", "vivaldi.exe", "arc.exe"}
# Apps people also use in a browser tab: the end of the tab's title -> the app it stands for.
SITES = {"figma": "figma.exe"}
_NAMES: dict = {}


def _pid(hwnd) -> int:
    pid = wt.DWORD()
    _u32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
    return pid.value


def _title(hwnd) -> str:
    buf = ctypes.create_unicode_buffer(300)
    _u32.GetWindowTextW(hwnd, buf, 300)
    return buf.value


def app_name(path: str) -> str:
    """"C:\\...\\blender.exe" -> "Blender", as its maker calls it."""
    if path not in _NAMES:
        name = ""
        try:
            lang, page = win32api.GetFileVersionInfo(path, "\\VarFileInfo\\Translation")[0]
            name = (win32api.GetFileVersionInfo(path, f"\\StringFileInfo\\{lang:04x}{page:04x}\\FileDescription") or "").strip()
        except Exception:
            pass
        stem = os.path.splitext(os.path.basename(path))[0]
        _NAMES[path] = (name if 0 < len(name) <= 40 else stem[:1].upper() + stem[1:])[:40]
    return _NAMES[path]


def app_of(hwnd):
    """{"exe", "name", "path"} of the app a window belongs to, or None."""
    try:
        pid = _pid(hwnd)
        path = psutil.Process(pid).exe()
        if os.path.basename(path).lower() == "applicationframehost.exe":  # a Store app sits inside this frame
            inner = []

            def each(child, _):
                if _pid(child) != pid:
                    inner.append(_pid(child))
                return not inner
            _u32.EnumChildWindows(hwnd, _ENUM(each), 0)
            if not inner:
                return None
            path = psutil.Process(inner[0]).exe()
    except (psutil.Error, OSError, ValueError):
        return None
    exe = os.path.basename(path).lower()
    if exe in BROWSERS:
        title = _title(hwnd).lower()
        for sign, app in SITES.items():
            if any(part.strip() == sign for part in title.replace("—", "–").replace(" - ", "–").split("–")):
                return {"exe": app, "name": sign.capitalize(), "path": path}
    return {"exe": exe, "name": app_name(path), "path": path}


def in_front():
    hwnd = _u32.GetForegroundWindow()
    return app_of(hwnd) if hwnd else None


def running() -> list:
    """The apps with a window open, to pick one from."""
    seen = {}

    def each(hwnd, _):
        if _u32.IsWindowVisible(hwnd) and not _u32.GetWindow(hwnd, 4) and _title(hwnd):
            a = app_of(hwnd)
            if a and a["exe"] not in ("explorer.exe", "textinputhost.exe"):
                seen.setdefault(a["exe"], {"exe": a["exe"], "name": a["name"]})
        return True
    _u32.EnumWindows(_ENUM(each), 0)
    return sorted(seen.values(), key=lambda a: a["name"].lower())


class Front(threading.Thread):
    """Calls [changed] with the app in front whenever it changes. Rests while nobody is connected."""

    def __init__(self, wanted: threading.Event, changed):
        super().__init__(daemon=True, name="front")
        self._wanted, self._changed = wanted, changed
        self.now = None

    def run(self):
        last = None
        while True:
            self._wanted.wait()
            try:
                hwnd = _u32.GetForegroundWindow()
                seen = (hwnd, _title(hwnd)) if hwnd else None
                if seen and seen != last:
                    last = seen
                    a = app_of(hwnd)
                    if a and (self.now is None or a["exe"] != self.now["exe"]):
                        self.now = a
                        self._changed(a)
            except Exception as e:  # keep looking whatever one window does
                print(f"[front] {e}")
            time.sleep(0.35)
