"""Your own pictures and GIFs on keys. Kept small, in String Deck's own folder, and named by what is in them:
"3f2a91c07be4d5a6.webp". A key's "pic" is that name; the phone asks for it like any icon ("pic:" + name)."""
import hashlib
import io
import os
import re
import time
from pathlib import Path

FOLDER = Path(os.environ.get("STRINGDECK_PICTURES") or Path(os.environ.get("LOCALAPPDATA", Path.home())) / "StringDeck" / "pictures")
NAME = re.compile(r"[0-9a-f]{16}\.(webp|gif)")
MAX_UPLOAD, MAX_KEPT = 8_000_000, 1_200_000
SIDE, GIF_SIDE, MAX_FRAMES = 256, 192, 90


def _name(data: bytes, ext: str) -> str:
    return hashlib.sha256(data).hexdigest()[:16] + ext


def _keep(name: str, data: bytes) -> str:
    FOLDER.mkdir(parents=True, exist_ok=True)
    path = FOLDER / name
    if not path.exists():
        tmp = path.with_suffix(".tmp")
        tmp.write_bytes(data)
        tmp.replace(path)
    return name


def _gif(img, side: int, most: int) -> bytes:
    """The GIF made smaller. Frames that are left out give their time to the one before."""
    from PIL import Image
    total = min(getattr(img, "n_frames", 1), 1000)
    step = -(-total // most)
    frames, times = [], []
    for i in range(total):
        img.seek(i)
        ms = max(20, int(img.info.get("duration") or 100))
        if i % step:
            times[-1] += ms
            continue
        f = img.convert("RGBA")
        f.thumbnail((side, side), Image.LANCZOS)
        frames.append(f)
        times.append(ms)
    out = io.BytesIO()
    frames[0].save(out, "GIF", save_all=True, append_images=frames[1:], duration=times, loop=0, disposal=2, optimize=False)
    return out.getvalue()


def add(data: bytes) -> str:
    """Make a picture or GIF small enough for a key, store it and return its name."""
    from PIL import Image, ImageOps
    if len(data) > MAX_UPLOAD:
        raise ValueError("That picture is too big. Use one under 8 MB")
    try:
        img = Image.open(io.BytesIO(data))
        if img.width * img.height > 60_000_000:
            raise ValueError("too large")
        if img.format == "GIF" and getattr(img, "n_frames", 1) > 1:
            for side, most in ((GIF_SIDE, MAX_FRAMES), (128, 60), (96, 30)):
                small = _gif(img, side, most)
                if len(small) <= MAX_KEPT:
                    return _keep(_name(small, ".gif"), small)
            raise ValueError("too large")
        img = ImageOps.exif_transpose(img)
        img = img.convert("RGBA" if img.has_transparency_data else "RGB")
        img.thumbnail((SIDE, SIDE), Image.LANCZOS)
        out = io.BytesIO()
        img.save(out, "WEBP", quality=88, method=4)
    except Exception:
        raise ValueError("That picture can't be used. Try a JPG, PNG, WebP or GIF") from None
    return _keep(_name(out.getvalue(), ".webp"), out.getvalue())


def read(name: str) -> bytes | None:
    try:
        return (FOLDER / name).read_bytes() if NAME.fullmatch(name) else None
    except OSError:
        return None


def take(name: str, data: bytes) -> bool:
    """A picture that came inside someone's layout file: stored only if it is what its name says, and small."""
    from PIL import Image
    if not NAME.fullmatch(name) or len(data) > MAX_KEPT or _name(data, name[16:]) != name:
        return False
    try:
        img = Image.open(io.BytesIO(data))
        if img.format != ("GIF" if name.endswith(".gif") else "WEBP") or max(img.size) > 512 or getattr(img, "n_frames", 1) > 200:
            return False
        img.load()
    except Exception:
        return False
    _keep(name, data)
    return True


def tidy(used: set):
    """Forget pictures no key has any more. New ones wait a day: their key may not be saved yet."""
    for p in FOLDER.glob("*") if FOLDER.is_dir() else []:
        try:
            if p.name not in used and time.time() - p.stat().st_mtime > 86400:
                p.unlink()
        except OSError:
            pass
