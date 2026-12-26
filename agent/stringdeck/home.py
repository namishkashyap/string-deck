"""Smart home, through Home Assistant on the user's own network. The address and access token are entered in the Windows app only;
the token is kept encrypted for this Windows user (DPAPI) and never goes to a phone.
POST {url}/api/services/<domain>/<service>, GET {url}/api/states: https://developers.home-assistant.io/docs/api/rest"""
import base64
import ctypes
import json
import re
import urllib.error
import urllib.request
from ctypes import wintypes as wt

# What a tap does for each kind of thing; the rest of Home Assistant (sensors and so on) is left out.
TAP = {"light": "toggle", "switch": "toggle", "fan": "toggle", "input_boolean": "toggle", "cover": "toggle", "media_player": "toggle",
       "humidifier": "toggle", "automation": "toggle", "scene": "turn_on", "script": "turn_on", "button": "press", "input_button": "press"}
# What a slider moves: the reading that says where it is, its top, the service that sets it and that service's own name for the level.
SLIDE = {"light": ("brightness", 255, "turn_on", "brightness_pct", 100), "media_player": ("volume_level", 1, "volume_set", "volume_level", 1),
         "fan": ("percentage", 100, "set_percentage", "percentage", 100), "cover": ("current_position", 100, "set_cover_position", "position", 100)}
ON = {"on", "open", "opening", "playing", "home", "heat", "cool"}


class _BLOB(ctypes.Structure):
    _fields_ = [("size", wt.DWORD), ("data", ctypes.POINTER(ctypes.c_char))]


def _dpapi(data: bytes, seal: bool) -> bytes:
    src = _BLOB(len(data), ctypes.cast(ctypes.create_string_buffer(data, len(data)), ctypes.POINTER(ctypes.c_char)))
    out = _BLOB()
    fn = ctypes.windll.crypt32.CryptProtectData if seal else ctypes.windll.crypt32.CryptUnprotectData
    if not fn(ctypes.byref(src), None, None, None, None, 1, ctypes.byref(out)):   # 1 = never ask on screen
        raise OSError("Windows couldn't lock or unlock the access token")
    try:
        return ctypes.string_at(out.data, out.size)
    finally:
        ctypes.windll.kernel32.LocalFree(ctypes.cast(out.data, ctypes.c_void_p))


def seal(token: str) -> str:
    return base64.b64encode(_dpapi(token.encode(), True)).decode()


def unseal(text: str) -> str:
    return _dpapi(base64.b64decode(text), False).decode()


def address(url: str) -> str:
    url = url.strip().rstrip("/")
    if url and "://" not in url:
        url = "http://" + url
    if not re.fullmatch(r"https?://[^/\s@?#]+(/[^\s?#]*)?", url):
        raise ValueError("That isn't an address like http://homeassistant.local:8123")
    return url


class _Stay(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a):   # the token must not follow a redirect to another place
        return None


class Home:
    def __init__(self, url: str, token: str):
        self.url, self._token = address(url), token
        self._web = urllib.request.build_opener(_Stay)

    def _ask(self, path: str, body: dict | None = None):
        r = urllib.request.Request(self.url + path, None if body is None else json.dumps(body).encode(),
                                   {"Authorization": "Bearer " + self._token, "Content-Type": "application/json"})
        try:
            with self._web.open(r, timeout=6) as a:
                return json.loads(a.read(8_000_000) or b"null")
        except urllib.error.HTTPError as e:
            raise ValueError("Home Assistant refused the access token" if e.code in (401, 403) else f"Home Assistant answered with error {e.code}") from None
        except (OSError, ValueError):
            raise ValueError("Home Assistant can't be reached at that address") from None

    def things(self) -> list:
        """What can be tapped, by name."""
        out = []
        for s in self._ask("/api/states") or []:
            eid = str(s.get("entity_id", ""))
            kind = eid.split(".")[0]
            if kind in TAP and s.get("state") != "unavailable":
                name = str((s.get("attributes") or {}).get("friendly_name") or eid.split(".")[-1].replace("_", " "))[:60]
                out.append({"id": eid, "name": name, "kind": kind, "on": TAP[kind] == "toggle" and s.get("state") in ON})
        return sorted(out, key=lambda t: (list(TAP).index(t["kind"]), t["name"].lower()))

    def tap(self, eid: str):
        kind = eid.split(".")[0]
        if kind not in TAP or not re.fullmatch(r"[a-z_]+\.[a-z0-9_]+", eid):
            raise ValueError("That can't be switched from here")
        self._ask(f"/api/services/{kind}/{TAP[kind]}", {"entity_id": eid})

    def level(self, eid: str) -> dict:
        """{"level": 0-100 or None, "on"} of something with a slider."""
        s = self._ask(f"/api/states/{eid}") or {}
        name, top = SLIDE[eid.split(".")[0]][:2]
        v = (s.get("attributes") or {}).get(name)
        on = s.get("state") in ON
        level = round(v * 100 / top) if isinstance(v, (int, float)) else None if on or s.get("state") == "unavailable" else 0
        return {"level": level, "on": on}

    def slide(self, eid: str, level: int):
        kind = eid.split(".")[0]
        if kind == "light" and level == 0:
            self._ask("/api/services/light/turn_off", {"entity_id": eid})
            return
        _, _, service, arg, top = SLIDE[kind]
        self._ask(f"/api/services/{kind}/{service}", {"entity_id": eid, arg: level * top / 100 if top == 1 else level})
