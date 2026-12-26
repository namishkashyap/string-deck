"""Files from the PC to a phone. The PC offers them by name; the phone fetches the ones its person wants, piece by piece."""
import base64
import secrets
import time
from pathlib import Path

PIECE = 256 * 1024
KEEP = 60


class Outbox:
    def __init__(self, folder: Path):
        self.folder = folder       # files put here show up on the phone too
        self._offers = {}          # id -> (path, when)

    def offer(self, paths: list) -> list:
        """Remember these files; returns what a phone may know about them (never where they are)."""
        new = []
        for p in list(paths)[:50]:
            path = Path(str(p))
            if path.is_file():
                fid = next((i for i, (q, _) in self._offers.items() if q == path), None) or secrets.token_hex(8)
                self._offers[fid] = (path, time.time())
                new.append(fid)
        for fid in sorted(self._offers, key=lambda i: self._offers[i][1])[:-KEEP]:
            del self._offers[fid]
        return new

    def _scan(self):
        if self.folder.is_dir():
            known = {p for p, _ in self._offers.values()}
            for p in self.folder.iterdir():
                if p.is_file() and p not in known and not p.name.startswith((".", "~")) and p.name.lower() != "desktop.ini":
                    self._offers[secrets.token_hex(8)] = (p, p.stat().st_mtime)

    def items(self) -> list:
        self._scan()
        out = []
        for fid, (p, at) in list(self._offers.items()):
            try:
                out.append({"id": fid, "name": p.name, "size": p.stat().st_size, "at": int(at)})
            except OSError:
                del self._offers[fid]
        return sorted(out, key=lambda x: -x["at"])

    def piece(self, fid: str, offset: int) -> dict:
        if fid not in self._offers:
            raise ValueError("The PC no longer offers that file")
        path = self._offers[fid][0]
        try:
            with open(path, "rb") as f:
                f.seek(max(0, offset))
                data = f.read(PIECE)
            size = path.stat().st_size
        except OSError:
            raise ValueError(f"The PC can't read {path.name} any more") from None
        return {"type": "file_piece", "id": fid, "offset": offset, "size": size, "data": base64.b64encode(data).decode()}

    def drop(self, fid: str):
        self._offers.pop(fid, None)
