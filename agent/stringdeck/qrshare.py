"""Keys as QR codes: a page of keys (or one key) packed small enough for a few codes that another phone scans.
Each code reads "SD1/<number>/<of how many>/<checksum of the whole>/<base45 text>", all in letters a QR code packs tightly."""
import json
import re
import zlib

from . import apps as launcher
from . import keys as own_keys

CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"
PER_CODE, MAX_CODES, MAX_JSON = 720, 12, 400_000
PART = re.compile(r"SD1/(\d{1,2})/(\d{1,2})/([0-9A-F]{8})/([0-9A-Z $%*+\-./:]+)")


def _b45(data: bytes) -> str:
    out = []
    for i in range(0, len(data) - 1, 2):
        n = data[i] * 256 + data[i + 1]
        out += CHARS[n % 45], CHARS[n // 45 % 45], CHARS[n // 2025]
    if len(data) % 2:
        out += CHARS[data[-1] % 45], CHARS[data[-1] // 45]
    return "".join(out)


def _un45(text: str) -> bytes:
    out = bytearray()
    for i in range(0, len(text), 3):
        c = [CHARS.index(x) for x in text[i:i + 3]]
        if len(c) == 3:
            out += (c[0] + c[1] * 45 + c[2] * 2025).to_bytes(2, "big")
        else:
            out.append(c[0] + c[1] * 45)
    return bytes(out)


def pack(name: str, items: list, page: dict | None = None) -> list:
    """The texts of the codes. Pictures stay behind: they don't fit."""
    bare = lambda a: {k: v for k, v in a.items() if k not in ("id", "page", "pic")}
    folders = {a["id"] for a in items if a.get("folder")}
    keys = [{**bare(a), **({"in": [bare(b) for b in items if b.get("page") == a["id"]]} if a.get("folder") else {})}
            for a in items if a.get("page") not in folders]
    data = {"name": name, "keys": keys}
    if page and page.get("app"):
        data.update(app=page["app"], app_name=page.get("app_name", ""))
    raw = zlib.compress(json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode(), 9)
    text = _b45(raw)
    parts = [text[i:i + PER_CODE] for i in range(0, len(text), PER_CODE)]
    if len(parts) > MAX_CODES:
        raise ValueError("These keys are too much for QR codes. Save them as a file instead")
    return [f"SD1/{i}/{len(parts)}/{zlib.crc32(raw):08X}/{p}" for i, p in enumerate(parts, 1)]


def unpack(parts) -> dict:
    """{"name", "app", "app_name", "keys"} from the scanned texts in any order, checked like anything else that is stored."""
    wrong = ValueError("Those codes aren't String Deck keys, or some are missing")
    got = {}
    for p in parts if isinstance(parts, list) else []:
        m = PART.fullmatch(str(p)[:2000])
        if m:
            got[int(m[1])] = (int(m[2]), m[3], m[4])
    if not got or len({(n, crc) for n, crc, _ in got.values()}) != 1:
        raise wrong
    n, crc, _ = next(iter(got.values()))
    if n > MAX_CODES or set(got) != set(range(1, n + 1)):
        raise wrong
    try:
        raw = _un45("".join(got[i][2] for i in range(1, n + 1)))
        if f"{zlib.crc32(raw):08X}" != crc:
            raise wrong
        z = zlib.decompressobj()
        text = z.decompress(raw, MAX_JSON)
        if z.unconsumed_tail:
            raise wrong
        data = json.loads(text)
        bare = lambda rows: [(c, a) for c, a in ((launcher.clean({k: v for k, v in a.items() if k not in ("id", "page", "pic")}), a)
                                                 for a in rows[:own_keys.MAX_PER_PAGE] if isinstance(a, dict)) if c]
        items = []
        for c, a in bare(data["keys"]):
            items.append(c)
            if c.get("folder") and isinstance(a.get("in"), list):   # the keys inside it, which never are folders themselves
                items += [{**b, "page": c["id"]} for b, _ in bare(a["in"]) if not b.get("folder")]
    except (ValueError, KeyError, TypeError, IndexError, OverflowError, AttributeError, zlib.error, RecursionError):
        raise wrong from None
    if not items:
        raise ValueError("There are no keys in those codes")
    return {"name": str(data.get("name") or "Shared keys").strip()[:24] or "Shared keys", "app": data.get("app"),
            "app_name": data.get("app_name"), "keys": items}
