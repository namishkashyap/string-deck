r"""Add-ons: Python files the user puts in %LOCALAPPDATA%\StringDeck\plugins. Each gives keys something new to do:

    NAME = "Studio lights"

    def warm():
        ...

    ACTIONS = {"Warm light": warm}      # what a key can do; the text a function returns shows on the phone

An add-on is a program and can do anything the user can, so none runs until it is switched on in the Windows app. A file that
changed since then is off again until it is switched on once more."""
import hashlib
import threading
import types
from pathlib import Path

LIMIT = 20   # seconds an action may take before the phone stops waiting for it


def mark(code: bytes) -> str:
    return hashlib.sha256(code).hexdigest()


class Plugins:
    def __init__(self, folder: Path, allowed: dict):
        """[allowed]: {file name: the mark of the file the user switched on}."""
        self.folder, self.allowed = folder, allowed
        self._loaded = {}      # file name -> (mark, name, actions, problem)
        self._lock = threading.Lock()

    def _files(self) -> list:
        return sorted(p for p in self.folder.glob("*.py") if p.is_file()) if self.folder.is_dir() else []

    def _load(self, p: Path):
        """(name, actions, problem) of a file that is switched on; the code runs here for the first time."""
        code = p.read_bytes()
        m = mark(code)
        if self.allowed.get(p.name) != m:   # what runs is exactly what was switched on
            return p.stem, {}, "It changed since you switched it on"
        with self._lock:
            got = self._loaded.get(p.name)
            if got and got[0] == m:
                return got[1:]
            name, actions, problem = p.stem, {}, None
            try:
                mod = types.ModuleType("stringdeck_plugin_" + p.stem)
                mod.__file__ = str(p)
                exec(compile(code, str(p), "exec"), mod.__dict__)
                name = str(getattr(mod, "NAME", p.stem))[:40]
                actions = {str(k)[:60]: f for k, f in dict(getattr(mod, "ACTIONS", {})).items() if callable(f)}
                if not actions:
                    problem = "It has no ACTIONS"
            except BaseException as e:   # an add-on must never take the agent down
                problem = f"{type(e).__name__}: {e}"[:200]
            self._loaded[p.name] = (m, name, actions, problem)
            return name, actions, problem

    def on(self, p: Path) -> bool:
        return self.allowed.get(p.name) == mark(p.read_bytes())

    def items(self) -> list:
        """[{file, name, on, changed, actions, problem}]. Files that are off are listed by file name and never run."""
        out = []
        for p in self._files():
            on = self.on(p)
            name, actions, problem = self._load(p) if on else (p.stem, {}, None)
            out.append({"file": p.name, "name": name, "on": on, "changed": not on and p.name in self.allowed, "actions": list(actions), "problem": problem})
        return out

    def switch(self, file: str, on: bool):
        p = next((p for p in self._files() if p.name == file), None)
        if p is None:
            raise ValueError("That add-on isn't there any more")
        if on:
            self.allowed[file] = mark(p.read_bytes())
        else:
            self.allowed.pop(file, None)

    def run(self, file: str, action: str) -> str | None:
        p = next((p for p in self._files() if p.name == file), None)
        if p is None or not self.on(p):
            raise ValueError(f"The add-on {Path(file).stem} is off. Switch it on in the String Deck app on the PC.")
        name, actions, problem = self._load(p)
        if action not in actions:
            raise ValueError(problem or f"{name} doesn't do that any more")
        box = {}

        def work():
            try:
                box["said"] = actions[action]()
            except BaseException as e:
                box["bad"] = f"{name}: {e or type(e).__name__}"[:200]
        t = threading.Thread(target=work, daemon=True)
        t.start()
        t.join(LIMIT)
        if t.is_alive():
            return f"{name} is still working on it"
        if "bad" in box:
            raise ValueError(box["bad"])
        return str(box["said"])[:200] if box.get("said") else None
