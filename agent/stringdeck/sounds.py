"""Soundboard: sounds in Downloads\\String Deck\\Sounds, played on the PC from the phone."""
import ctypes
import queue
import threading
from pathlib import Path

KINDS = {".mp3", ".wav", ".wma", ".m4a", ".aac"}
_mci = ctypes.WinDLL("winmm").mciSendStringW
_mci.argtypes = [ctypes.c_wchar_p, ctypes.c_wchar_p, ctypes.c_uint, ctypes.c_void_p]


def _say(text: str) -> str:
    buf = ctypes.create_unicode_buffer(128)
    code = _mci(text, buf, 128, None)
    if code:
        raise OSError(f"sound error {code}")
    return buf.value


def sounds(folder: Path) -> list:
    if not folder.is_dir():
        return []
    found = [p for p in folder.iterdir() if p.suffix.lower() in KINDS and p.is_file()]
    return [{"file": p.name, "name": p.stem[:40]} for p in sorted(found, key=lambda p: p.name.lower())[:120]]


class Player(threading.Thread):
    """Plays several sounds at once. Windows wants one thread to open, play and close them, so this one does it all."""

    def __init__(self, folder: Path, changed):
        super().__init__(daemon=True, name="sounds")
        self.folder, self._changed = folder, changed
        self._todo = queue.Queue()
        self.playing = {}   # file -> its name with Windows
        self.volume = 80

    def play(self, file: str):
        """Tap once to play, again to stop."""
        name = Path(file).name
        if name not in {s["file"] for s in sounds(self.folder)}:
            raise ValueError("That sound isn't on the PC any more")
        self._todo.put(("play", name))

    def stop(self):
        self._todo.put(("stop", None))

    def set_volume(self, level: int):
        self.volume = max(0, min(100, int(level)))
        self._todo.put(("volume", None))

    def run(self):
        n = 0
        while True:
            try:
                do, name = self._todo.get(timeout=0.2 if self.playing else None)
            except queue.Empty:
                do = name = None
            before = set(self.playing)
            if do == "stop" or (do == "play" and name in self.playing):
                for f in [name] if name else list(self.playing):
                    self._close(f)
            elif do == "play":
                n += 1
                alias = f"deck{n}"
                try:
                    _say(f'open "{self.folder / name}" type mpegvideo alias {alias}')
                    self.playing[name] = alias
                    _say(f"setaudio {alias} volume to {self.volume * 10}")
                    _say(f"play {alias}")
                except OSError as e:
                    print(f"[sounds] {name}: {e}")
                    self._close(name)
                    self._changed(f"Windows can't play {name}")
            elif do == "volume":
                for alias in self.playing.values():
                    self._try(f"setaudio {alias} volume to {self.volume * 10}")
            for f, alias in list(self.playing.items()):
                if self._try(f"status {alias} mode") not in ("playing", "seeking"):
                    self._close(f)
            if set(self.playing) != before or do == "volume":
                self._changed(None)

    def _try(self, text):
        try:
            return _say(text)
        except OSError:
            return None

    def _close(self, name):
        alias = self.playing.pop(name, None)
        if alias:
            self._try(f"close {alias}")
