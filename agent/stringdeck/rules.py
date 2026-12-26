"""Simple rules: when something happens on the PC, do these steps and show this on the phone.

config.json "rules": {"id", "name", "on", "when": {"event": one of EVENTS, "app"?, "time"?, "days"?, "metric"?},
                      "steps": [as in keys.py], "only"?: a condition (world.py), "phone": {"open"?: page, "saver"?: true, "wake"?: true, "text"?}}
"""
import ctypes
import re
import secrets
import time
from ctypes import wintypes as wt

EVENTS = {"call_start", "call_end", "lock", "unlock", "app_front", "app_leave", "time", "alert", "phone_joined"}
PAGES = {"home", "screen", "apps", "controls", "focus", "clipboard", "meeting", "stream", "mixer", "history", "notes", "sounds"}

_wts = ctypes.WinDLL("wtsapi32")
_wts.WTSQuerySessionInformationW.argtypes = [wt.HANDLE, wt.DWORD, ctypes.c_int, ctypes.POINTER(ctypes.c_void_p), ctypes.POINTER(wt.DWORD)]
_wts.WTSFreeMemory.argtypes = [ctypes.c_void_p]


def locked() -> bool | None:
    """Is the PC locked? None when Windows doesn't say."""
    buf, size = ctypes.c_void_p(), wt.DWORD()
    if not _wts.WTSQuerySessionInformationW(None, 0xFFFFFFFF, 25, ctypes.byref(buf), ctypes.byref(size)):
        return None
    try:   # WTSINFOEX: level, (padding), session id, state, flags
        flags = ctypes.cast(buf, ctypes.POINTER(ctypes.c_int32))[4]
        return {0: True, 1: False}.get(flags)
    finally:
        _wts.WTSFreeMemory(buf)


def clean(r) -> dict | None:
    from . import keys, world
    if not isinstance(r, dict) or not isinstance(r.get("when"), dict) or r["when"].get("event") not in EVENTS:
        return None
    w = r["when"]
    when = {"event": w["event"]}
    if when["event"] in ("app_front", "app_leave"):
        app = str(w.get("app") or "").lower().strip()[:80]
        if not re.fullmatch(r"[^\\/:*?\"<>|]+\.exe", app):
            return None
        when.update(app=app, app_name=str(w.get("app_name") or app)[:40])
    if when["event"] == "time":
        if not re.fullmatch(r"([01]\d|2[0-3]):[0-5]\d", str(w.get("time"))):
            return None
        days = sorted({int(d) for d in w.get("days") or [] if str(d) in "0123456"})
        when.update(time=w["time"], days=days or list(range(7)))
    phone, p = {}, r.get("phone") if isinstance(r.get("phone"), dict) else {}
    if p.get("open") in PAGES:
        phone["open"] = p["open"]
    for k in ("saver", "wake"):
        if p.get(k):
            phone[k] = True
    if str(p.get("text") or "").strip():
        phone["text"] = str(p["text"]).strip()[:120]
    steps = keys._steps(r.get("steps"))
    if not steps and not phone:
        return None
    rid = str(r.get("id") or "")
    return {"id": rid if re.fullmatch(r"[0-9a-f]{8}", rid) else secrets.token_hex(4), "name": str(r.get("name") or "").strip()[:40] or "Rule",
            "on": bool(r.get("on", True)), "when": when, "steps": steps, "phone": phone,
            **({"only": only} if (only := world.clean(r.get("only"))) else {})}


class Watcher:
    """Turns what the PC looks like now into events. Call [look] about once a second."""

    def __init__(self):
        self._call = self._locked = self._minute = None
        self._ran = {}

    def look(self, call: bool, is_locked, clock=None) -> list:
        out = []
        if self._call is not None and call != self._call:
            out.append({"event": "call_start" if call else "call_end"})
        self._call = call
        if is_locked is not None:
            if self._locked is not None and is_locked != self._locked:
                out.append({"event": "lock" if is_locked else "unlock"})
            self._locked = is_locked
        t = clock or time.localtime()
        minute = time.strftime("%H:%M", t)
        if self._minute is not None and minute != self._minute:
            out.append({"event": "time", "time": minute, "day": t.tm_wday})
        self._minute = minute
        return out

    def matching(self, rules: list, ev: dict, now: float | None = None) -> list:
        """The rules this event starts. The same rule rests 3 seconds, so two rules can't set each other off for ever."""
        now = time.monotonic() if now is None else now
        out = []
        for r in rules:
            w = r["when"]
            if not r["on"] or w["event"] != ev["event"]:
                continue
            if w["event"] in ("app_front", "app_leave") and w["app"] != ev.get("app"):
                continue
            if w["event"] == "time" and (w["time"] != ev["time"] or ev["day"] not in w["days"]):
                continue
            if now - self._ran.get(r["id"], -99) < 3:
                continue
            self._ran[r["id"]] = now
            out.append(r)
        return out
