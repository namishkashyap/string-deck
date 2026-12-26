"""A Twitch channel's chat, read without signing in: Twitch lets anyone read a public chat as "justinfan". Follows aren't in it, and
nothing can be written. New subs, gifts, raids and bits come through the same chat. https://dev.twitch.tv/docs/chat/irc/"""
import asyncio
import random
import re
import time

import websockets

URL = "wss://irc-ws.chat.twitch.tv:443"
KEEP = 100


def channel_of(text: str) -> str:
    """"https://www.twitch.tv/Name" or "@Name" -> "name", or "" when it can't be a channel."""
    m = re.fullmatch(r"(?:(?:https?://)?(?:www\.|m\.)?twitch\.tv/|[@#])?([A-Za-z0-9_]{2,25})/?", text.strip())
    return m[1].lower() if m else ""


def parse(line: str) -> dict | None:
    """One line of chat -> {id, at, name, color, text, kind: chat|event, mod}, or None for the rest."""
    m = re.fullmatch(r"(?:@(\S+) )?:(\S+) (PRIVMSG|USERNOTICE) #\S+(?: :(.*))?", line)
    if not m:
        return None
    tags = dict(t.partition("=")[::2] for t in (m[1] or "").split(";"))
    clean = lambda s: s.replace("\\s", " ").replace("\\:", ";").replace("\\r", "").replace("\\n", " ").replace("\\\\", "\\")
    text = re.sub(r"^\x01ACTION (.*)\x01$", r"\1", m[4] or "")
    out = {"id": tags.get("id") or f"{time.time()}", "at": int(time.time()), "name": clean(tags.get("display-name") or m[2].split("!")[0])[:40],
           "color": tags.get("color") or None, "text": text[:500], "kind": "chat",
           "mod": "broadcaster/" in tags.get("badges", "") or "moderator/" in tags.get("badges", "")}
    if m[3] == "USERNOTICE":
        if tags.get("msg-id") in ("announcement", "viewermilestone"):
            return {**out, "kind": "event", "note": "Announcement" if tags["msg-id"] == "announcement" else clean(tags.get("system-msg", ""))}
        return {**out, "kind": "event", "note": clean(tags.get("system-msg", "")) or "Something happened"}
    if tags.get("bits", "").isdigit():
        return {**out, "kind": "event", "note": f"{out['name']} cheered {tags['bits']} bits"}
    return out


class Chat:
    """Connected only while a phone looks at it. Everything runs on the agent's loop."""

    def __init__(self, changed, url: str = URL):
        self.changed, self.url = changed, url
        self.channel, self.state, self.items = "", "off", []      # state: off | connecting | on | lost
        self._task = None

    def follow(self, channel: str, on: bool):
        if channel != self.channel:
            self.items = []
        elif on and self._task and not self._task.done():
            return
        if self._task:
            self._task.cancel()
            self._task = None
        self.channel, self.state = channel, "off"
        if on and channel:
            self._task = asyncio.create_task(self._run(channel))
        self.changed(None)

    async def _run(self, channel: str):
        wait = 1
        while True:
            self.state = "connecting"
            self.changed(None)
            try:
                async with websockets.connect(self.url, open_timeout=10) as ws:
                    await ws.send("CAP REQ :twitch.tv/tags twitch.tv/commands")
                    await ws.send(f"NICK justinfan{random.randint(10000, 99999)}")
                    await ws.send(f"JOIN #{channel}")
                    async for frame in ws:
                        for line in str(frame).split("\r\n"):
                            self._line(line)
                            if line.startswith("PING"):
                                await ws.send("PONG" + line[4:])
                            elif " 366 " in line or " ROOMSTATE " in line:
                                wait = 1
                                if self.state != "on":
                                    self.state = "on"
                                    self.changed(None)
            except (OSError, asyncio.TimeoutError, websockets.WebSocketException):
                pass
            self.state = "lost"
            self.changed(None)
            await asyncio.sleep(wait)
            wait = min(60, wait * 2)

    def _line(self, line: str):
        gone = re.fullmatch(r"@(\S+) :\S+ CLEAR(MSG|CHAT) #\S+(?: :(.*))?", line)
        if gone:   # a moderator removed it: it goes from the phone too
            tags = dict(t.partition("=")[::2] for t in gone[1].split(";"))
            if gone[2] == "MSG":
                self.items = [m for m in self.items if m["id"] != tags.get("target-msg-id")]
            else:
                self.items = [m for m in self.items if gone[3] and m["name"].lower() != gone[3].lower()]
            self.changed(None)
            return
        m = parse(line)
        if m:
            self.items = (self.items + [m])[-KEEP:]
            self.changed(m)
