"""The volume of each app that plays sound, and which speakers or headphones the PC uses."""
import threading
import warnings

from . import front


class Mixer(threading.Thread):
    """Talks to Windows on its own thread, only while a phone shows the mixer. [changed] gets every new state."""

    def __init__(self, changed):
        super().__init__(daemon=True, name="mixer")
        self._changed = changed
        self.wanted = threading.Event()
        self.state = None
        self._todo = {}
        self._lock = threading.Lock()
        self._go = threading.Event()

    def set(self, app: str, level=None, muted=None):
        with self._lock:
            old = self._todo.get(app, {})
            self._todo[app] = {**old, **({"level": max(0, min(100, int(level)))} if level is not None else {}),
                               **({"muted": bool(muted)} if muted is not None else {})}
        self._go.set()

    def use(self, device: str):
        if self.state and not any(d["id"] == device for d in self.state["devices"]):
            raise ValueError("Those speakers aren't connected any more")
        with self._lock:
            self._todo["device"] = device
        self._go.set()

    def look(self):
        self._go.set()

    def run(self):
        import pythoncom
        pythoncom.CoInitialize()
        warnings.filterwarnings("ignore", module="pycaw")
        while True:
            self.wanted.wait()
            self._go.clear()
            try:
                self._turn()
            except Exception as e:  # a device came or went meanwhile: the next look sees it
                print(f"[mixer] {e}")
            self._go.wait(1.0)

    def _turn(self):
        # QueryInterface, never ctypes.cast: a cast pointer is released twice, which ends the whole agent.
        from comtypes import CLSCTX_ALL
        from pycaw.constants import DEVICE_STATE, EDataFlow, ERole
        from pycaw.pycaw import AudioUtilities, IAudioSessionControl2, IAudioSessionManager2, ISimpleAudioVolume
        with self._lock:
            todo, self._todo = self._todo, {}
        if todo.get("device"):
            AudioUtilities.SetDefaultDevice(todo.pop("device"), [ERole.eConsole, ERole.eMultimedia, ERole.eCommunications])
        enum = AudioUtilities.GetDeviceEnumerator()
        try:
            current = enum.GetDefaultAudioEndpoint(0, 1).GetId()
        except Exception:
            current = None
        found = enum.EnumAudioEndpoints(EDataFlow.eRender.value, DEVICE_STATE.ACTIVE.value)
        devices, apps = [], {}
        for i in range(found.GetCount()):
            dev = found.Item(i)
            did = dev.GetId()
            devices.append({"id": did, "name": self._label(AudioUtilities, dev), "on": did == current})
            manager = dev.Activate(IAudioSessionManager2._iid_, CLSCTX_ALL, None).QueryInterface(IAudioSessionManager2)
            sessions = manager.GetSessionEnumerator()
            for n in range(sessions.GetCount()):
                ctl = sessions.GetSession(n).QueryInterface(IAudioSessionControl2)
                a = self._app(ctl)
                if not a:
                    continue
                vol = ctl.QueryInterface(ISimpleAudioVolume)
                want = todo.get(a["id"], {})
                if "level" in want:
                    vol.SetMasterVolume(want["level"] / 100, None)
                    if want["level"] > 0 and "muted" not in want:
                        want["muted"] = False
                if "muted" in want:
                    vol.SetMute(int(want["muted"]), None)
                row = apps.setdefault(a["id"], {**a, "level": 0, "muted": True, "playing": False})
                row["level"] = max(row["level"], round(vol.GetMasterVolume() * 100))
                row["muted"] = row["muted"] and bool(vol.GetMute())
                row["playing"] = row["playing"] or ctl.GetState() == 1
        rows = sorted(apps.values(), key=lambda a: (a["id"] == "system", not a["playing"], a["name"].lower()))
        now = {"type": "mixer", "apps": rows, "devices": sorted(devices, key=lambda d: d["name"].lower())}
        if now != self.state:
            self.state = now
            self._changed(now)

    _names: dict = {}

    def _label(self, util, dev) -> str:
        did = dev.GetId()
        if did not in self._names:
            self._names[did] = (util.CreateDevice(dev).FriendlyName or "Speakers")[:60]
        return self._names[did]

    @staticmethod
    def _app(ctl):
        import psutil
        try:
            if ctl.GetState() == 2:  # it ended
                return None
            pid = ctl.GetProcessId()
            if not pid or ctl.IsSystemSoundsSession() == 0:
                return {"id": "system", "name": "System sounds", "icon": None}
            path = psutil.Process(pid).exe()
        except Exception:
            return None
        import os
        exe = os.path.basename(path).lower()
        return {"id": exe, "name": front.app_name(path), "icon": "run:" + path}
