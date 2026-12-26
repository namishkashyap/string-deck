"""Claude Code on this PC: allow or deny what it asks for from the phone, and hear when it is done.

Claude Code calls a web address of ours when it needs a permission (a PermissionRequest hook in ~/.claude/settings.json, put there
only when you switch this on in the Windows app). The phone shows the whole request; its answer goes back. No phone, no answer
in time, or String Deck closed: Claude Code asks on the PC as always. https://code.claude.com/docs/en/hooks
"""
import asyncio
import json
import os
import re
import secrets
import time
from pathlib import Path

WAIT = 60            # seconds a phone has to answer
MAX_BODY, MAX_SHOWN = 20_000_000, 12_000
EVENTS = ("PermissionRequest", "Stop")
# These need more than a yes or a no, so they are only announced.
QUESTIONS = {"AskUserQuestion": "has a question for you", "ExitPlanMode": "has a plan for you to read"}
OURS = re.compile(r"http://127\.0\.0\.1:\d+/claude/[0-9a-f]{32}")


def settings_path() -> Path:
    return Path(os.environ.get("STRINGDECK_CLAUDE") or Path(os.environ.get("CLAUDE_CONFIG_DIR") or Path.home() / ".claude") / "settings.json")


def _read(path: Path) -> dict:
    if not path.exists():
        return {}
    try:
        data = json.loads(path.read_text(encoding="utf-8-sig") or "{}")
        if isinstance(data, dict) and isinstance(data.get("hooks", {}), dict):
            return data
    except ValueError:
        pass
    raise ValueError(f"{path} has a mistake in it, so String Deck left it alone. Repair it first")


def _mine(hook) -> bool:
    return isinstance(hook, dict) and bool(OURS.fullmatch(str(hook.get("url", ""))))


def installed(url: str | None = None) -> bool:
    """Is our hook in Claude Code's settings (with this very address)?"""
    try:
        groups = _read(settings_path()).get("hooks", {}).get("PermissionRequest")
    except (OSError, ValueError):
        return False
    return any(_mine(h) and url in (None, h["url"]) for g in groups or [] if isinstance(g, dict) for h in g.get("hooks") or [])


def install(url: str | None):
    """Put our hooks into Claude Code's settings, or take them out (None). Everything else in the file stays."""
    path = settings_path()
    data = _read(path)
    before = json.dumps(data)
    hooks = data.get("hooks", {})
    for ev in EVENTS:
        groups = hooks.get(ev) if isinstance(hooks.get(ev), list) else []
        kept = []
        for g in groups:
            if isinstance(g, dict) and isinstance(g.get("hooks"), list) and any(map(_mine, g["hooks"])):
                rest = [h for h in g["hooks"] if not _mine(h)]
                if not rest:
                    continue
                g = {**g, "hooks": rest}
            kept.append(g)
        if url:
            kept.append({"hooks": [{"type": "http", "url": url, "timeout": WAIT + 15 if ev == "PermissionRequest" else 5}]})
        if kept:
            hooks[ev] = kept
        elif ev in hooks and not kept:
            del hooks[ev]
    if hooks:
        data["hooks"] = hooks
    else:
        data.pop("hooks", None)
    if json.dumps(data) == before:
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    new = path.with_name(path.name + ".stringdeck")   # written whole first, so a crash can't leave half a file
    new.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    os.replace(new, path)


def _plain(text: str) -> str:
    """Nothing invisible: a character that hides or turns around text is written out."""
    return "".join(c if c in "\n\t" or (c.isprintable() and not 0x202A <= ord(c) <= 0x202E and not 0x2066 <= ord(c) <= 0x2069)
                   else f"\\u{ord(c):04x}" for c in text)


def describe(tool: str, args: dict) -> tuple:
    """(what it wants in a few words, everything it would do)."""
    get = lambda k: str(args.get(k) or "")
    file = os.path.basename(get("file_path") or get("notebook_path"))
    known = {"Bash": "Run a command", "PowerShell": "Run a command", "Edit": f"Change {file}", "MultiEdit": f"Change {file}", "Write": f"Write {file}",
             "NotebookEdit": f"Change {file}", "Read": f"Read {file}", "WebFetch": "Open a web page", "WebSearch": "Search the web"}
    if tool in ("Bash", "PowerShell"):
        rest = {k: v for k, v in args.items() if k not in ("command", "description")}
        return known[tool], "\n\n".join(x for x in (get("command"), get("description"), _rest(rest)) if x)
    if tool == "Edit":
        rest = {k: v for k, v in args.items() if k not in ("file_path", "old_string", "new_string")}
        return known[tool], "\n\n".join(x for x in (get("file_path"), "Takes out:\n" + get("old_string"), "Puts in:\n" + get("new_string"), _rest(rest)) if x)
    if tool == "Write":
        return known[tool], get("file_path") + "\n\n" + get("content")
    name = known.get(tool) or "Use " + tool.removeprefix("mcp__").replace("__", ", ").replace("_", " ")
    return name, _rest(args)


def _rest(args: dict) -> str:
    return "\n".join(f"{k}: {v if isinstance(v, str) else json.dumps(v, ensure_ascii=False)}" for k, v in args.items())


class Claude:
    def __init__(self, cfg: dict, save, phones, show, say):
        """[phones] tells whether a phone that can answer is connected, [show] gets the open requests, [say] a title and text."""
        self.cfg, self._save, self._phones, self._show, self._say = cfg, save, phones, show, say
        c = cfg.get("claude") if isinstance(cfg.get("claude"), dict) else {}
        key = str(c.get("key") or "")
        self.key = key if re.fullmatch(r"[0-9a-f]{32}", key) else secrets.token_hex(16)
        cfg["claude"] = {"on": bool(c.get("on")), "key": self.key}
        self.port = int(cfg.get("claude_port", 8768))
        self.asks = {}      # id -> (what the phone shows, the future with its answer)
        self._server = None
        self.problem = None

    @property
    def url(self) -> str:
        return f"http://127.0.0.1:{self.port}/claude/{self.key}"

    async def start(self):
        if self.cfg["claude"]["on"] and not self._server:
            await self._listen()

    async def _listen(self):
        try:
            self._server = await asyncio.start_server(self._answer_web, "127.0.0.1", self.port)
            self.problem = None
        except OSError:
            self.problem = f"Another program uses port {self.port} on this PC"
            print(f"[claude] {self.problem}")

    async def switch(self, on: bool):
        if on:
            if not self._server:
                await self._listen()
            if self.problem:
                raise ValueError(self.problem)
            install(self.url)
        else:
            install(None)
            if self._server:
                self._server.close()
                self._server = None
            for _, answer in list(self.asks.values()):
                if not answer.done():
                    answer.set_result(None)
        self.cfg["claude"]["on"] = on
        self._save()

    def state(self) -> dict:
        found = settings_path().parent.exists()
        return {"type": "claude_set", "on": self.cfg["claude"]["on"] and installed(self.url), "found": found, "problem": self.problem}

    def message(self) -> dict:
        now = time.monotonic()
        return {"type": "claude", "on": self.cfg["claude"]["on"],
                "asks": [{**{k: v for k, v in a.items() if k != "end"}, "left": max(0, round(a["end"] - now))} for a, f in self.asks.values() if not f.done()]}

    def answer(self, aid: str, allow: bool):
        ask, answer = self.asks.get(aid, (None, None))
        if not ask or answer.done():
            raise ValueError("Claude isn't waiting for that any more")
        if allow and not ask["whole"]:
            raise ValueError("This one is too long to show whole. Answer it on the PC")
        answer.set_result(allow)

    # ---------- what Claude Code sends

    async def _answer_web(self, reader, writer):
        status, body = "404 Not Found", b""
        try:
            async with asyncio.timeout(10):
                head = (await reader.readuntil(b"\r\n\r\n")).decode("latin-1").split("\r\n")
                fields = {k.strip().lower(): v.strip() for k, _, v in (x.partition(":") for x in head[1:])}
                size = int(fields.get("content-length", 0))
                # Claude Code never sends an Origin; a web page in a browser always does.
                if head[0].split(" ")[:2] == ["POST", f"/claude/{self.key}"] and "origin" not in fields and 0 < size <= MAX_BODY:
                    body = await reader.readexactly(size)
            if body:
                out = await self._event(json.loads(body), reader)
                status, body = "200 OK", json.dumps(out).encode() if out else b""
        except (asyncio.IncompleteReadError, asyncio.LimitOverrunError, TimeoutError, ConnectionError):
            writer.close()
            return
        except (ValueError, KeyError, TypeError, AttributeError) as e:
            print(f"[claude] {e!r}")
            status, body = "400 Bad Request", b""
        try:
            writer.write(f"HTTP/1.1 {status}\r\nContent-Type: application/json\r\nContent-Length: {len(body)}\r\nConnection: close\r\n\r\n".encode() + body)
            await writer.drain()
        except ConnectionError:
            pass
        finally:
            writer.close()

    async def _event(self, m: dict, reader) -> dict | None:
        where = os.path.basename(str(m.get("cwd") or "").rstrip("\\/"))[:60]
        event = m.get("hook_event_name")
        if event == "Stop":
            if not m.get("stop_hook_active"):
                said = _plain(" ".join(str(m.get("last_assistant_message") or "").split()))[:160]
                self._say(f"Claude is done{' in ' + where if where else ''}", said)
            return None
        if event != "PermissionRequest":
            return None
        tool, args = str(m.get("tool_name") or ""), m.get("tool_input") if isinstance(m.get("tool_input"), dict) else {}
        if tool in QUESTIONS:
            self._say(f"Claude {QUESTIONS[tool]}", f"In {where}, on the PC" if where else "On the PC")
            return None
        if not self._phones() or len(self.asks) >= 20:
            return None
        title, text = describe(tool, args)
        text = _plain(text)
        aid, answer = secrets.token_hex(4), asyncio.get_running_loop().create_future()
        self.asks[aid] = ({"id": aid, "title": _plain(title)[:120], "tool": tool[:80], "text": text[:MAX_SHOWN], "whole": len(text) <= MAX_SHOWN,
                           "where": where, "end": time.monotonic() + WAIT}, answer)
        self._show()
        gone = asyncio.ensure_future(reader.read(1))   # ends when Claude Code hangs up: answered on the PC, or stopped
        try:
            await asyncio.wait([answer, gone], timeout=WAIT, return_when=asyncio.FIRST_COMPLETED)
            allow = answer.result() if answer.done() else None
        finally:
            gone.cancel()
            answer.cancel()
            self.asks.pop(aid, None)
            self._show()
        if allow is None:
            return None
        decision = {"behavior": "allow"} if allow else {"behavior": "deny", "message": "The user said no, from their phone."}
        return {"hookSpecificOutput": {"hookEventName": "PermissionRequest", "decision": decision}}

    def phones_left(self):
        """Nobody is there to answer any more: let Claude Code ask on the PC at once."""
        if not self._phones():
            for _, answer in list(self.asks.values()):
                if not answer.done():
                    answer.set_result(None)
