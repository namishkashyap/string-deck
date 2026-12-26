"""The phone over its USB cable. Android's own adb makes the phone's port 8765 lead to this PC, and String Deck does that by
itself whenever a phone is plugged in. It needs USB debugging on the phone, which only its owner can switch on."""
import asyncio
import os
import re
import secrets
import shutil
import subprocess
import time
import urllib.request
import zipfile
from pathlib import Path

NO_WINDOW = 0x08000000
OWN = Path(os.environ.get("LOCALAPPDATA", Path.home())) / "StringDeck" / "platform-tools"
URL = "https://dl.google.com/android/repository/platform-tools-latest-windows.zip"
FILES = ("adb.exe", "AdbWinApi.dll", "AdbWinUsbApi.dll", "NOTICE.txt")


def find_adb() -> str | None:
    """An adb this PC already has comes first: two different ones keep stopping each other."""
    sdks = [os.environ.get(k) for k in ("ANDROID_HOME", "ANDROID_SDK_ROOT")]
    sdks.append(os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk"))
    spots = [Path(s) / "platform-tools" / "adb.exe" for s in sdks if s] + [Path.home() / "platform-tools" / "adb.exe", OWN / "adb.exe"]
    return shutil.which("adb") or next((str(p) for p in spots if p.is_file()), None)


def download() -> str:
    """Google's platform tools, only the files adb needs."""
    OWN.mkdir(parents=True, exist_ok=True)
    tmp = OWN / "download.zip"
    try:
        with urllib.request.urlopen(URL, timeout=30) as r, open(tmp, "wb") as f:
            shutil.copyfileobj(r, f)
        with zipfile.ZipFile(tmp) as z:
            for n in FILES:
                (OWN / n).write_bytes(z.read("platform-tools/" + n))
    except (OSError, KeyError, zipfile.BadZipFile):
        raise ValueError("Google's USB tool couldn't be downloaded. Check the internet connection and try again") from None
    finally:
        tmp.unlink(missing_ok=True)
    return str(OWN / "adb.exe")


def parse(text: str) -> dict:
    """adb's device list -> {serial: (state, model)}, only real cables (no emulators, no Wi-Fi debugging)."""
    out = {}
    for line in text.splitlines():
        w = line.split()
        if len(w) < 2 or w[0].startswith(("emulator-", "adb-")) or ":" in w[0]:
            continue
        model = next((x[6:].replace("_", " ") for x in w[2:] if x.startswith("model:")), "")
        out[w[0]] = (w[1], model)
    return out


class Usb:
    def __init__(self, cfg: dict, save, changed, port: int = 5037):
        self.cfg, self.save, self.changed, self.adb_port = cfg, save, changed, port
        self.adb = None
        self.busy = False
        self.problem = None
        self.phones = {}        # serial -> {"name", "state": ready | allow | no_app | waiting}
        self._open_until = 0.0  # a phone that turns up before this also gets String Deck opened, connected by cable
        self._task = None

    def state(self) -> dict:
        return {"type": "usb", "on": bool(self.cfg.get("usb")), "adb": bool(self.adb or find_adb()), "busy": self.busy,
                "problem": self.problem, "phones": list(self.phones.values())}

    def start(self):
        if self.cfg.get("usb"):
            self._begin()

    def _begin(self):
        if self._task is None or self._task.done():
            self._task = asyncio.get_running_loop().create_task(self._watch())

    async def set(self, on: bool, get: bool):
        """Switch it on or off. [get] allows downloading adb when this PC has none."""
        if not on:
            self.cfg["usb"] = False
            self.save()
            if self._task:
                self._task.cancel()
                self._task = None
            for serial, p in self.phones.items():
                if p["state"] in ("ready", "no_app"):
                    await self._adb("-s", serial, "reverse", "--remove", f"tcp:{self.cfg['port']}")
            self.phones, self.problem, self.busy = {}, None, False
            return self.changed()
        self.adb = find_adb()
        if not self.adb:
            if not get:
                raise ValueError("This PC needs Google's USB tool first")
            self.busy = True
            self.changed()
            try:
                self.adb = await asyncio.get_running_loop().run_in_executor(None, download)
            finally:
                self.busy = False
                self.changed()
        self.cfg["usb"] = True
        self.save()
        self._open_until = time.monotonic() + 180
        for serial, p in list(self.phones.items()):
            if p["state"] in ("ready", "no_app"):
                await self._plug(serial, p["name"])
        self._begin()
        self.changed()

    async def _adb(self, *args) -> tuple:
        def go():
            try:
                r = subprocess.run([self.adb or "adb", *args], capture_output=True, text=True, encoding="utf-8", errors="replace",
                                   timeout=20, creationflags=NO_WINDOW, stdin=subprocess.DEVNULL)
                return r.returncode, r.stdout + r.stderr
            except (OSError, subprocess.TimeoutExpired) as e:
                return 1, str(e)
        return await asyncio.get_running_loop().run_in_executor(None, go)

    async def _watch(self):
        """Hears from adb the moment a phone is plugged in or allows this PC."""
        self.adb = self.adb or find_adb()
        while self.adb:
            writer = None
            try:
                code, said = await self._adb("start-server")
                if code:
                    raise OSError(said)
                reader, writer = await asyncio.open_connection("127.0.0.1", self.adb_port)
                ask = b"host:track-devices-l"
                writer.write(b"%04x" % len(ask) + ask)
                await writer.drain()
                if await reader.readexactly(4) != b"OKAY":
                    raise OSError("adb didn't answer")
                self.problem = None
                while True:
                    size = int(await reader.readexactly(4), 16)
                    await self._seen(parse((await reader.readexactly(size)).decode("utf-8", "replace")))
            except (OSError, ValueError, asyncio.IncompleteReadError) as e:
                print(f"[usb] {e!r}"[:200])
                self.phones = {}
                self.problem = "The USB tool stopped. Trying again"
                self.changed()
            finally:
                if writer:
                    writer.close()
            await asyncio.sleep(4)

    async def _seen(self, now: dict):
        self.phones = {s: p for s, p in self.phones.items() if s in now}
        for serial, (state, model) in now.items():
            old = self.phones.get(serial)
            name = model or (old or {}).get("name") or "Phone"
            if state == "device":
                if not old or old["state"] not in ("ready", "no_app"):
                    await self._plug(serial, name)
            else:
                self.phones[serial] = {"name": name, "state": "allow" if state == "unauthorized" else "waiting"}
        self.changed()

    async def _plug(self, serial: str, name: str):
        port = self.cfg["port"]
        code, said = await self._adb("-s", serial, "reverse", f"tcp:{port}", f"tcp:{port}")
        if code:
            print(f"[usb] {said.strip()[:200]}")
            self.phones[serial] = {"name": name, "state": "waiting"}
            return
        self.phones[serial] = {"name": name, "state": "ready"}
        if time.monotonic() > self._open_until:
            return
        # The phone gets a key of its own and asks its owner before it uses the cable.
        key = secrets.token_hex(16)
        label = f"{name} (USB)"[:40]
        plain = lambda t: re.sub(r"[^\w .()-]", "", t)[:40] or "PC"
        code, said = await self._adb("-s", serial, "shell", "am", "start", "-n", "dev.stringdeck/.MainActivity", "-a", "dev.stringdeck.USB",
                                     "--es", "key", key, "--es", "pc", f"'{plain(self.cfg['name'])}'", "--ei", "port", str(port))
        if code or "Error" in said:
            self.phones[serial]["state"] = "no_app"
            return
        self.cfg["phones"] = [p for p in self.cfg.get("phones", []) if p.get("name") != label][-19:] + \
                             [{"name": label, "key": key, "since": int(time.time())}]
        self.save()
