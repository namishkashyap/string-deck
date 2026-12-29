"""Everything around the deck's core: pages that follow the app in front, the mixer, history and alerts, notifications,
rules, sounds and files for the phone. Each has its own module; this one connects them to the agent and its phones.

client -> page_app{id, app, name}, front_apps -> {"type":"front_apps"}, packs -> {"type":"packs"}, pack_add{id}
agent  -> {"type":"front","exe","name"} when another app comes to the front
client -> mixer_watch{on}, mixer_set{app, level?, muted?}, mixer_device{id}; agent -> {"type":"mixer","apps","devices"}
client -> history{span: hour|day} -> {"type":"history"}; alert_set{item}, alert_remove{id}; agent -> {"type":"alerts"}, {"type":"alert"}
client -> notes_set{on?, app?, show?}, notes_dismiss{ids}; agent -> {"type":"notes"} and {"type":"note"} for a new one
client -> rule_set{item}, rule_remove{id}, rule_try{item}; agent -> {"type":"rules"}, and {"type":"do"} for the phone's part of a rule
client -> sounds, sound_play{file}, sound_stop, sound_volume{level}; agent -> {"type":"sounds"}
client -> home -> {"type":"home","set","items"}, home_tap{id}; admin -> home_set{url, token} (see home.py)
client -> plugins -> {"type":"plugins","items"}, plugin_run{file, action}; admin -> plugin_set{file, on} (see plugins.py)
client -> chat_watch{on}, chat_set{channel}; agent -> {"type":"chat","channel","state","items"}, {"type":"chat_line"} (see twitch.py)
client -> levels_watch{on}, slide{id, level}, slide_tap{id}; agent -> {"type":"levels","items":{slider's id: {"level","on"}}} (keys.py's sliders)
client -> claude_answer{id, allow}; agent -> {"type":"claude","on","asks"}, {"type":"claude_note","title","text"}; admin -> claude, claude_set{on} (see claude.py)
client -> studio_watch{on}, studio{do, ...}; agent -> {"type":"studio"}, {"type":"studio_takes"}, "studio_pic", "studio_shot", "studio_level" (see studio.py)
client -> files, file_piece{id, offset}, file_forget{id}; admin -> send_files{paths}; agent -> {"type":"files"}, {"type":"file_offer"}
"""
import asyncio
import base64
import json
import os
import secrets
import time
from pathlib import Path

from . import apps as launcher
from . import config as config_store
from . import keys as own_keys
from . import claude, front, history, home, jobs, mixer, notify, outbox, packs, plugins, rules, sounds, studio, twitch, voice

FEATURES = ["follow", "mixer", "history", "notes", "rules", "sounds", "files", "fps", "render", "home", "web", "plugins", "chat", "double", "pics", "share", "folders", "sliders", "if", "claude", "studio", "voice"]
PLUGINS = Path(os.environ.get("STRINGDECK_PLUGINS") or Path(os.environ.get("LOCALAPPDATA", Path.home())) / "StringDeck" / "plugins")


class Extras:
    def __init__(self, agent, inbox):
        self.agent, self.cfg, self.loop = agent, agent.cfg, None
        a = self.cfg.get("alerts")
        self.cfg["alerts"] = [c for c in map(history.clean_alert, history.START_ALERTS if a is None else a) if c][:20]
        self.cfg["rules"] = [c for c in map(rules.clean, self.cfg.get("rules") or []) if c][:40]
        n = self.cfg.get("notes") if isinstance(self.cfg.get("notes"), dict) else {}
        self.cfg["notes"] = {"on": bool(n.get("on")), "hidden": [str(x)[:60] for x in n.get("hidden") or []][:100]}
        self.history = history.History(config_store.CONFIG_PATH.with_name("history.json"))
        self.alerts = history.Alerts()
        self.watcher = rules.Watcher()
        self.front = front.Front(agent.sensors.wanted, self._soon(self._front_changed))
        self.mixer = mixer.Mixer(self._soon(self._mixer_changed))
        self.notes = notify.Notes(self._soon(lambda _: self.send_notes()), self._soon(self._fresh_note))
        self.sounds = sounds.Player(inbox / "Sounds", self._soon(self._sounds_changed))
        self.outbox = outbox.Outbox(inbox / "To phone")
        self.jobs = jobs.Jobs()
        h = self.cfg.get("home")
        self.cfg["home"] = {"url": str(h.get("url", "")), "token": str(h.get("token", ""))} if isinstance(h, dict) else {"url": "", "token": ""}
        p = self.cfg.get("plugins")
        self.cfg["plugins"] = {str(k): str(v) for k, v in p.items()} if isinstance(p, dict) else {}
        self.plugins = plugins.Plugins(PLUGINS, self.cfg["plugins"])
        self.cfg["chat"] = twitch.channel_of(str(self.cfg.get("chat") or ""))
        self.chat = twitch.Chat(self._chat_changed)
        self._levels = None     # where the sliders were when the phones last heard
        self._home_levels = {}  # a slider's thing in Home Assistant -> {"level", "on"}
        self._home_asked, self._home_busy, self._home_set, self._home_todo = -9.0, False, {}, {}
        self.claude = claude.Claude(self.cfg, self._save, self._can_answer, lambda: self._all(self.claude.message()),
                                    lambda title, text: self._all({"type": "claude_note", "title": title, "text": text}))
        self.studio = studio.Studio(self.cfg.get("studio"), self._save_studio, self._soon(self._studio_changed), self._soon(self._takes_changed),
                                    self._soon(lambda src, jpg: self._to("studio", studio.shot_text(src, jpg))),
                                    self._soon(lambda n: self._to("studio", {"type": "studio_level", "level": n})))
        self.voice = voice.Voice()
        self._pics = set()      # the takes whose picture was sent, for the phones on the page now
        self.watching = {}      # "mixer" -> the clients looking at it
        self._sampled = 0.0
        self._behind = None     # the app that was in front before
        self.handlers = {k[3:]: getattr(self, k) for k in dir(self) if k.startswith("do_")}
        self.icons = set()

    def _soon(self, fn):
        """For the threads: run [fn] on the agent's own loop."""
        return lambda *a: self.loop and self.loop.call_soon_threadsafe(fn, *a)

    def start(self):
        self.loop = asyncio.get_running_loop()
        for t in (self.front, self.mixer, self.notes, self.sounds):
            t.start()
        self._settle_notes()
        asyncio.ensure_future(self.claude.start())

    # ---------- sending

    def _all(self, msg: dict):
        self.agent._send_all(json.dumps(msg), "dock")

    def _to(self, what: str, msg):
        """[msg] goes to the phones looking at that page; a text is sent as it is."""
        for r in msg.get("apps", []) if isinstance(msg, dict) else []:
            if r.get("icon"):
                self.icons.add(r["icon"])
        text = json.dumps(msg) if isinstance(msg, dict) else msg
        for c in list(self.watching.get(what, ())):
            self.agent.broadcast([c.ws], text)

    def hello(self) -> list:
        """What a phone gets when it connects."""
        out = [self.alerts_msg(), self.rules_msg(), self.notes_msg(), self.claude.message()]
        if self.front.now:
            out.append({"type": "front", "exe": self.front.now["exe"], "name": self.front.now["name"]})
        return [json.dumps(m) for m in out]

    def gone(self, client):
        for group in self.watching.values():
            group.discard(client)
        self._settle_watching()
        self.claude.phones_left()

    def _settle_watching(self):
        apps = self.watching.get("levels") and any(a["slider"]["what"] == "app" for a in self._sliders())
        (self.mixer.wanted.set if self.watching.get("mixer") or apps else self.mixer.wanted.clear)()
        self.chat.follow(self.cfg["chat"], bool(self.watching.get("chat")))
        self.studio.watched = len(self.watching.get("studio") or ())

    def joined(self, client):
        self._settle_notes()
        self.happened({"event": "phone_joined"})

    def _save(self):
        config_store.save(self.cfg)

    # ---------- once a second

    def tick(self, stats: dict | None):
        """[stats] is the newest reading, or None while no phone is connected."""
        now = time.monotonic()
        self.send_levels()
        if now - self._sampled >= history.FINE:
            self._sampled = now
            self.history.add(stats)
        if stats is None:
            self.watcher.__init__()   # what happened with nobody connected isn't news
            return
        for a in self.alerts.check(self.cfg["alerts"], stats):
            self._all(a)
            self.happened({"event": "alert"})
        for ev in self.watcher.look(bool((stats.get("meeting") or {}).get("id")), rules.locked()):
            self.happened(ev)

    def work(self, procs: list, stats: dict):
        """The newest process list: did a render or an export just finish?"""
        for j in self.jobs.look(procs, (stats.get("gpu") or {}).get("load"), time.monotonic()):
            if any(a["metric"] == "render" and a["on"] and j["minutes"] >= a["level"] for a in self.cfg["alerts"]):
                self._all({"type": "alert", "id": "render", "metric": "render", "value": round(j["minutes"]), "at": int(time.time()),
                           "text": f"{j['app']} looks finished", "why": f"It worked hard for {round(j['minutes'])} min and went quiet"})
                self.happened({"event": "alert"})

    # ---------- sliders you add yourself

    def _sliders(self) -> list:
        return [a for a in self.cfg["apps"] if a.get("slider")]

    def _mixer_changed(self, m: dict):
        self._to("mixer", m)
        self.send_levels()

    def _level(self, s: dict) -> dict:
        nothing = {"level": None, "on": False}
        if s["what"] == "volume":
            a = self.agent.audio.state()
            return {"level": a["volume"], "on": not a["muted"]} if a else nothing
        if s["what"] == "brightness":
            level = self.agent.brightness.level
            return {"level": level, "on": level is not None}
        if s["what"] == "app":
            r = next((r for r in (self.mixer.state or {}).get("apps", []) if r["id"] == s["app"]), None)
            return {"level": r["level"], "on": not r["muted"]} if r else nothing
        return self._home_levels.get(s["of"], nothing)

    def send_levels(self, again: bool = False):
        """Where each slider is, to the phones that show them, when something moved."""
        if not self.watching.get("levels"):
            return
        rows = self._sliders()
        self._ask_home({a["slider"]["of"] for a in rows if a["slider"]["what"] == "home"})
        now = {a["id"]: self._level(a["slider"]) for a in rows}
        if again or now != self._levels:
            self._levels = now
            self._to("levels", {"type": "levels", "items": now})

    def levels_soon(self):
        self._settle_watching()
        self.send_levels(True)

    def _ask_home(self, things: set):
        """Every three seconds, where the lights and so on are now."""
        if not things or self._home_busy or not self.cfg["home"]["url"] or time.monotonic() - self._home_asked < 3:
            return
        self._home_busy = True

        def look():
            h, out = self._home(), {}
            for t in things:
                try:
                    out[t] = h.level(t)
                except ValueError:
                    out[t] = {"level": None, "on": False}
            return out

        async def ask():
            began = time.monotonic()
            try:
                got = await self.loop.run_in_executor(None, look)
                # A light fades to its new level: until it is there, the slider stays where the finger left it.
                self._home_levels = {k: self._home_levels.get(k, v) if began - self._home_set.get(k, -9) < 3 else v for k, v in got.items()}
            except Exception as e:
                print(f"[home] {e}")
            finally:
                self._home_busy, self._home_asked = False, time.monotonic()
            self.send_levels()
        asyncio.ensure_future(ask())

    def _slider(self, args) -> dict:
        a = next((a for a in self._sliders() if a["id"] == args.get("id")), None)
        if not a:
            raise ValueError("That slider is gone")
        return a["slider"]

    async def do_levels_watch(self, client, args):
        group = self.watching.setdefault("levels", set())
        (group.add if args.get("on") else group.discard)(client)
        self.levels_soon()

    async def do_slide(self, client, args):
        s, level = self._slider(args), max(0, min(100, int(args.get("level", 0))))
        if s["what"] == "volume":
            self.agent.audio.set_volume(level)
        elif s["what"] == "brightness":
            self.agent.brightness.set(level)
        elif s["what"] == "app":
            self.mixer.set(s["app"], level)
        else:
            self._home_levels[s["of"]] = {"level": level, "on": level > 0}
            self._home_set[s["of"]] = time.monotonic()
            waiting = s["of"] in self._home_todo
            self._home_todo[s["of"]] = level
            if not waiting:
                await self._move_home(s["of"])
        self.send_levels()

    async def _move_home(self, thing: str):
        """The newest place of the finger, one request at a time: Home Assistant can't keep up with every step of it."""
        try:
            while True:
                level = self._home_todo[thing]
                await self.loop.run_in_executor(None, lambda: self._home().slide(thing, level))
                if self._home_todo[thing] == level:
                    return
        finally:
            self._home_todo.pop(thing, None)
            self._home_set[thing] = time.monotonic()

    async def do_slide_tap(self, client, args):
        """The slider's icon: mute and unmute, or a light on and off."""
        s = self._slider(args)
        if s["what"] == "volume":
            self.agent.audio.toggle_mute()
        elif s["what"] == "app":
            r = next((r for r in (self.mixer.state or {}).get("apps", []) if r["id"] == s["app"]), None)
            if not r:
                raise ValueError("That app isn't playing anything now")
            self.mixer.set(s["app"], muted=not r["muted"])
        elif s["what"] == "home":
            await self.loop.run_in_executor(None, lambda: self._home().tap(s["of"]))
            self._home_asked = self._home_set[s["of"]] = -9.0
        self.send_levels()

    # ---------- smart home

    def _home(self) -> home.Home:
        h = self.cfg["home"]
        if not h["url"]:
            raise ValueError("Connect Home Assistant in the String Deck app on the PC first")
        return home.Home(h["url"], home.unseal(h["token"]))

    async def do_home(self, client, args):
        if not self.cfg["home"]["url"]:
            return {"type": "home", "set": False, "items": []}
        return {"type": "home", "set": True, "items": await self.loop.run_in_executor(None, lambda: self._home().things())}

    async def do_home_tap(self, client, args):
        await self.loop.run_in_executor(None, lambda: self._home().tap(str(args.get("id", ""))))

    async def do_home_set(self, client, args):
        url, token = str(args.get("url", "")).strip(), str(args.get("token", "")).strip()
        if url:
            if not token and url == self.cfg["home"]["url"]:
                token = home.unseal(self.cfg["home"]["token"])
            h = home.Home(url, token)
            n = len(await self.loop.run_in_executor(None, h.things))   # only what works is kept
            self.cfg["home"] = {"url": h.url, "token": home.seal(token)}
        else:
            self.cfg["home"] = {"url": "", "token": ""}
        self._save()
        self._all({"type": "home", "set": bool(url), "items": []})
        return f"Connected. {n} things to switch." if url else "Disconnected from Home Assistant"

    # ---------- Claude Code

    def _can_answer(self) -> bool:
        return any(c.role == "dock" and "claude" in c.can for c in self.agent.clients.values())

    async def do_claude(self, client, args):
        return self.claude.state()

    async def do_claude_set(self, client, args):
        try:
            await self.claude.switch(bool(args.get("on")))
        except OSError as e:
            raise ValueError(f"Claude Code's settings can't be changed: {e.strerror or e}") from None
        self._all(self.claude.message())
        return self.claude.state()

    async def do_claude_answer(self, client, args):
        self.claude.answer(str(args.get("id", "")), args.get("allow") is True)

    # ---------- add-ons

    async def do_plugins(self, client, args):
        msg = {"type": "plugins", "items": await self.loop.run_in_executor(None, self.plugins.items)}
        return {**msg, "folder": str(PLUGINS)} if client.role == "admin" else msg

    async def do_plugin_set(self, client, args):
        self.plugins.switch(str(args.get("file", "")), bool(args.get("on")))
        self._save()
        return await self.do_plugins(client, args)

    async def do_plugin_run(self, client, args):
        return await self.loop.run_in_executor(None, self.plugins.run, str(args.get("file", "")), str(args.get("action", "")))

    # ---------- Twitch chat

    def chat_msg(self) -> dict:
        return {"type": "chat", "channel": self.cfg["chat"], "state": self.chat.state, "items": self.chat.items}

    def _chat_changed(self, line: dict | None):
        self._to("chat", {"type": "chat_line", **line} if line else self.chat_msg())

    async def do_chat_watch(self, client, args):
        group = self.watching.setdefault("chat", set())
        (group.add if args.get("on") else group.discard)(client)
        self._settle_watching()
        return self.chat_msg() if args.get("on") else None

    async def do_chat_set(self, client, args):
        text = str(args.get("channel", ""))
        name = twitch.channel_of(text)
        if text.strip() and not name:
            raise ValueError("That isn't a Twitch channel name")
        self.cfg["chat"] = name
        self._save()
        self._settle_watching()
        return self.chat_msg()

    # ---------- the app in front

    def _front_changed(self, a: dict):
        self._all({"type": "front", "exe": a["exe"], "name": a["name"]})
        if self._behind:
            self.happened({"event": "app_leave", "app": self._behind})
        if self.agent._look_lit():
            self.agent._send_all(self.agent.launcher_msg())
        self._behind = a["exe"]
        self.happened({"event": "app_front", "app": a["exe"]})

    async def do_front_apps(self, client, args):
        return {"type": "front_apps", "items": await self.loop.run_in_executor(None, front.running)}

    async def do_page_app(self, client, args):
        exe = str(args.get("app") or "").lower().strip()[:80]
        for p in self.cfg["key_pages"]:
            if exe and p.get("app") == exe:   # one page for each app
                p.pop("app")
                p.pop("app_name", None)
            if p["id"] == args.get("id"):
                p.pop("app", None)
                p.pop("app_name", None)
                if exe:
                    p.update(app=exe, app_name=str(args.get("name") or exe)[:40])
        self.cfg["key_pages"] = own_keys.pages(self.cfg["key_pages"])
        self.agent._launcher_changed()

    async def do_packs(self, client, args):
        return {"type": "packs", "items": packs.shown()}

    async def do_pack_add(self, client, args):
        if args.get("id") not in packs.PACKS:
            raise ValueError("There is no such page")
        ps, apps = self.cfg["key_pages"], self.cfg["apps"]
        name, exe, items = packs.build(args["id"])
        if len(ps) >= own_keys.MAX_PAGES or len(apps) + len(items) > own_keys.MAX_KEYS:
            raise ValueError("There is no room for another page")
        page = {"id": secrets.token_hex(4), "name": name[:24]}
        if not any(p.get("app") == exe for p in ps):
            page.update(app=exe, app_name=name)
        ps.append(page)
        apps += [{**i, "page": page["id"]} for i in items]
        self.agent._launcher_changed()
        return f"Added a page for {name}"

    # ---------- volume of each app

    async def do_mixer_watch(self, client, args):
        group = self.watching.setdefault("mixer", set())
        (group.add if args.get("on") else group.discard)(client)
        self._settle_watching()
        if args.get("on"):
            self.mixer.look()
            return self.mixer.state

    async def do_mixer_set(self, client, args):
        self.mixer.set(str(args.get("app", "")), args.get("level"), args.get("muted"))

    async def do_mixer_device(self, client, args):
        self.mixer.use(str(args.get("id", "")))
        self.agent.audio.look()

    # ---------- history and alerts

    async def do_history(self, client, args):
        return self.history.message(str(args.get("span", "hour")))

    def alerts_msg(self):
        return {"type": "alerts", "items": self.cfg["alerts"]}

    def _put(self, key: str, item: dict, most: int):
        rows = self.cfg[key]
        i = next((i for i, r in enumerate(rows) if r["id"] == item["id"]), None)
        if i is not None:
            rows[i] = item
        elif len(rows) >= most:
            raise ValueError(f"{most} is the most")
        else:
            rows.append(item)
        self._save()

    async def do_alert_set(self, client, args):
        item = history.clean_alert(args.get("item"))
        if not item:
            raise ValueError("Choose what to watch and its level")
        self._put("alerts", item, 20)
        self._all(self.alerts_msg())

    async def do_alert_remove(self, client, args):
        self.cfg["alerts"] = [a for a in self.cfg["alerts"] if a["id"] != args.get("id")]
        self._save()
        self._all(self.alerts_msg())

    # ---------- the PC's notifications

    def notes_msg(self):
        n = self.cfg["notes"]
        items = [x for x in self.notes.items if x["app"] not in n["hidden"]] if n["on"] else []
        self.icons.update(x["icon"] for x in items if x["icon"])
        return {"type": "notes", "on": n["on"], "hidden": n["hidden"], "items": items, "problem": self.notes.problem if n["on"] else None}

    def send_notes(self):
        self._all(self.notes_msg())

    def _fresh_note(self, x: dict):
        if self.cfg["notes"]["on"] and x["app"] not in self.cfg["notes"]["hidden"]:
            self._all({"type": "note", **x})

    def _settle_notes(self):
        on = self.cfg["notes"]["on"] and any(c.role == "dock" for c in self.agent.clients.values())
        (self.notes.wanted.set if on else self.notes.wanted.clear)()

    async def do_notes_set(self, client, args):
        n = self.cfg["notes"]
        if "on" in args:
            n["on"] = bool(args["on"])
            if not n["on"]:
                self.notes.forget()
        app = str(args.get("app") or "")[:60]
        if app:
            n["hidden"] = [x for x in n["hidden"] if x != app] + ([] if args.get("show") else [app])
        self._save()
        self._settle_notes()
        self.send_notes()

    async def do_notes_dismiss(self, client, args):
        self.notes.dismiss(args.get("ids") or [])

    # ---------- rules

    def rules_msg(self):
        return {"type": "rules", "items": self.cfg["rules"]}

    def happened(self, ev: dict):
        for r in self.watcher.matching(self.cfg["rules"], ev):
            asyncio.ensure_future(self._follow(r))

    async def _follow(self, r: dict, client=None):
        if r.get("only") and not client and not self.agent.world.check(r["only"]):   # Try does it anyway
            return
        if r["phone"]:
            self._all({"type": "do", "rule": r["name"], **r["phone"]})
        if r["steps"]:
            by = client or self.agent.nobody
            try:
                await own_keys.run(r["steps"], lambda action, args: self.agent.run_cmd(by, action, args), self.agent.world)
            except Exception as e:
                if client:
                    raise
                self._all({"type": "result", "id": -1, "action": "rule", "ok": False, "message": f"{r['name']}: {e}"})

    async def do_rule_set(self, client, args):
        item = rules.clean(args.get("item"))
        if not item:
            raise ValueError("A rule needs something that starts it and something to do")
        old = next((r for r in self.cfg["rules"] if r["id"] == item["id"]), None)
        if old and "if" not in client.can:
            if own_keys.newer(old):
                raise ValueError("Update String Deck on this phone to change this rule")
            if old.get("only"):
                item["only"] = old["only"]
        self._put("rules", item, 40)
        self._all(self.rules_msg())

    async def do_rule_remove(self, client, args):
        self.cfg["rules"] = [r for r in self.cfg["rules"] if r["id"] != args.get("id")]
        self._save()
        self._all(self.rules_msg())

    async def do_rule_try(self, client, args):
        item = rules.clean(args.get("item"))
        if not item:
            raise ValueError("Nothing to try yet")
        await self._follow(item, client)

    # ---------- soundboard

    def sounds_msg(self):
        return {"type": "sounds", "items": sounds.sounds(self.sounds.folder), "playing": list(self.sounds.playing), "volume": self.sounds.volume}

    def _sounds_changed(self, problem):
        if problem:
            self._all({"type": "result", "id": -1, "action": "sound", "ok": False, "message": problem})
        self._all(self.sounds_msg())

    async def do_sounds(self, client, args):
        return self.sounds_msg()

    async def do_sound_play(self, client, args):
        self.sounds.play(str(args.get("file", "")))

    async def do_sound_stop(self, client, args):
        self.sounds.stop()

    async def do_sound_volume(self, client, args):
        self.sounds.set_volume(args.get("level", 80))

    # ---------- files for the phone

    async def do_files(self, client, args):
        return {"type": "files", "items": self.outbox.items()}

    async def do_file_piece(self, client, args):
        return await self.loop.run_in_executor(None, self.outbox.piece, str(args.get("id")), int(args.get("offset", 0)))

    async def do_file_forget(self, client, args):
        self.outbox.drop(str(args.get("id")))

    async def do_send_files(self, client, args):
        new = self.outbox.offer(args.get("paths") or [])
        if not new:
            raise ValueError("Those files can't be read")
        items = [x for x in self.outbox.items() if x["id"] in new]
        self._all({"type": "file_offer", "items": items})
        self._all({"type": "files", "items": self.outbox.items()})
        if not any(c.role == "dock" for c in self.agent.clients.values()):
            return "Waiting for a phone to connect"
        return f"Sent {items[0]['name']} to the phone" if len(items) == 1 else f"Sent {len(items)} files to the phone"

    # ---------- studio

    def _save_studio(self, settings):
        self.cfg["studio"] = dict(settings)
        self.loop.call_soon_threadsafe(self._save)

    def _studio_changed(self):
        self._to("studio", {"type": "studio", **self.studio.state()})

    def _takes_changed(self):
        asyncio.ensure_future(self._send_takes())

    async def _send_takes(self):
        if not self.watching.get("studio"):
            return
        items = await self.loop.run_in_executor(None, self.studio.takes)
        self._to("studio", {"type": "studio_takes", "items": items})
        for t in items:
            if t["files"] and t["progress"] is None and t["id"] not in self._pics:
                jpg = await self.loop.run_in_executor(None, self.studio.picture, t["id"])
                if jpg:
                    self._pics.add(t["id"])
                    self._to("studio", {"type": "studio_pic", "id": t["id"], "jpg": base64.b64encode(jpg).decode()})

    async def do_studio_watch(self, client, args):
        group = self.watching.setdefault("studio", set())
        (group.add if args.get("on") else group.discard)(client)
        self._settle_watching()
        if args.get("on"):
            self._pics.clear()
            if self.studio.what == "idle":
                await self.loop.run_in_executor(None, self.studio.look)
            self._studio_changed()
            await self._send_takes()

    async def do_studio(self, client, args):
        s, what, tid = self.studio, str(args.get("do", "")), str(args.get("id", ""))
        run = lambda fn, *a: self.loop.run_in_executor(None, fn, *a)
        if what == "view":
            s.show(str(args.get("name")))
        elif what == "preview":
            await run(s.preview, bool(args.get("on")))
        elif what in ("record", "stop", "cancel", "look"):
            return await run(getattr(s, what))
        elif what == "pause":
            await run(s.pause, bool(args.get("on")))
        elif what == "set":
            await run(s.change, args)
        elif what == "rename":
            await run(s.rename, tid, str(args.get("name", "")))
        elif what == "delete":
            return await run(s.delete, tid)
        elif what == "open":
            await run(s.open, tid, str(args.get("what")))
            return "Opened on the PC"
        elif what == "send":
            return await self.do_send_files(client, {"paths": [str(s.file(tid, str(args.get("what"))))]})
        elif what == "again":
            await run(s.again, tid)
        else:
            raise ValueError("Unknown studio command")
