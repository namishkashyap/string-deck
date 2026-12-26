"""What the PC is doing now, for steps that ask first ("if I'm in a call..."), for keys that light up by themselves, and
the variables your keys can remember (config.json "vars": {"scene": "2"}; a name or text can show one as {scene}).

A condition: {"is": one of KINDS, "not"?: true, "app"?, "app_name"?, "from"?, "to"?, "name"?, "how"?: "same"|"least", "value"?}
"""
import re
import time
from urllib.parse import quote

KINDS = {"call", "mic", "app", "playing", "muted", "locked", "time", "var"}
NAME = re.compile(r"\w{1,24}")
MAX_VARS = 100


def _clock(v) -> str | None:
    return str(v) if re.fullmatch(r"([01]\d|2[0-3]):[0-5]\d", str(v)) else None


def clean(c) -> dict | None:
    """A condition made safe to store, or None."""
    if not isinstance(c, dict) or c.get("is") not in KINDS:
        return None
    out = {"is": c["is"], **({"not": True} if c.get("not") else {})}
    if c["is"] == "app":
        app = str(c.get("app") or "").lower().strip()[:80]
        if not re.fullmatch(r'[^\\/:*?"<>|]+\.exe', app):
            return None
        out.update(app=app, app_name=str(c.get("app_name") or app)[:40])
    if c["is"] == "time":
        if not _clock(c.get("from")) or not _clock(c.get("to")):
            return None
        out.update({"from": c["from"], "to": c["to"]})
    if c["is"] == "var":
        name = str(c.get("name") or "").strip()
        if not NAME.fullmatch(name):
            return None
        out.update(name=name, how="least" if c.get("how") == "least" else "same", value=str(c.get("value", "")).strip()[:200])
    return out


def number(text) -> float | None:
    try:
        n = float(str(text).replace(",", "."))
        return n if abs(n) < 1e15 else None   # also leaves out nan and inf
    except ValueError:
        return None


def shown(n: float) -> str:
    return str(int(n)) if n == int(n) else f"{n:.6g}"


def fill(text: str, values: dict, web: bool = False) -> str:
    """{name} becomes the variable's value. Anything else in braces stays as it is."""
    def put(m):
        v = values.get(m[1])
        return m[0] if v is None else quote(v, safe="") if web else v
    return re.sub(r"\{(\w{1,24})\}", put, text)


class World:
    def __init__(self, agent, changed):
        self.agent, self._changed = agent, changed
        v = agent.cfg.get("vars")
        self.vars = agent.cfg["vars"] = {k: str(x)[:200] for k, x in list(v.items())[:MAX_VARS] if NAME.fullmatch(str(k))} if isinstance(v, dict) else {}

    def set(self, name: str, how: str, value: str):
        old = self.vars.get(name, "")
        if how == "add":
            new = shown((number(old) or 0) + (number(value) or 0))
        elif how == "flip":
            new = "off" if old == "on" else "on"
        else:
            new = value
        if name not in self.vars and len(self.vars) >= MAX_VARS:
            raise ValueError(f"{MAX_VARS} variables is the most")
        if new != old or name not in self.vars:
            self.vars[name] = new[:200]
            self._changed()

    def check(self, c: dict) -> bool:
        return self._is(c) != bool(c.get("not"))

    def _is(self, c: dict) -> bool:
        a, kind = self.agent, c["is"]
        call = a.meetings.state() or {}
        if kind == "call":
            return bool(call.get("id"))
        if kind == "mic":
            return bool(call.get("id") and call.get("mic"))
        if kind == "app":
            return (a.more.front.now or {}).get("exe") == c["app"]
        if kind == "playing":
            return bool(a.media and a.media.state.get("playing"))
        if kind == "muted":
            return bool((a.audio.state() or {}).get("muted"))
        if kind == "locked":
            from . import rules
            return bool(rules.locked())
        if kind == "time":
            now = time.strftime("%H:%M")
            return c["from"] <= now < c["to"] if c["from"] <= c["to"] else now >= c["from"] or now < c["to"]   # past midnight
        have, want = self.vars.get(c["name"], ""), c["value"]
        x, y = number(have or 0), number(want or 0)
        if c["how"] == "least":
            return x is not None and y is not None and x >= y
        return have.lower() == want.lower() or (bool(have) and bool(want) and x is not None and x == y)
