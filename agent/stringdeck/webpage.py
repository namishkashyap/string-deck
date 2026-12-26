"""String Deck in a browser: http://<this PC>:8765 on an iPhone, a tablet or any other computer on the same network. One page
(web.html) from the same port as everything else; it signs in with the pairing code like a phone does.
Also the small helper behind Explorer's "Send to, String Deck"."""
import asyncio
import json
from pathlib import Path

PAGE = Path(__file__).with_name("web.html")
HEADERS = {
    "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff", "Referrer-Policy": "no-referrer",
    # The page loads nothing from anywhere, talks only to this agent, and can't be put inside another site.
    "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src data:; "
                               "connect-src 'self' ws: wss:; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
}


def answer(connection, request):
    """The page for a browser; None lets a WebSocket through."""
    if request.headers.get("Upgrade", "").lower() == "websocket":
        return None
    if request.path.split("?")[0] != "/":
        return connection.respond(404, "Not here\n")
    r = connection.respond(200, PAGE.read_text(encoding="utf-8"))
    for k, v in HEADERS.items():
        if k in r.headers:
            del r.headers[k]
        r.headers[k] = v
    return r


async def send_files(cfg: dict, paths: list):
    """Hand files to the running agent, which offers them to the phone. Says so on screen when that can't be done."""
    import ctypes
    from websockets.asyncio.client import connect
    problem = None
    try:
        async with asyncio.timeout(15), connect(f"ws://127.0.0.1:{cfg['port']}", open_timeout=5, proxy=None) as ws:
            await ws.send(json.dumps({"type": "hello", "code": cfg["pair_code"], "app": "stringdeck-sendto", "role": "admin"}))
            await ws.send(json.dumps({"type": "cmd", "id": 1, "action": "send_files", "args": {"paths": paths}}))
            problem = "String Deck didn't answer. Try again."
            async for raw in ws:
                m = json.loads(raw)
                if m.get("type") == "denied":
                    break
                if m.get("type") == "result" and m.get("id") == 1:
                    problem = None if m.get("ok") else m.get("message")
                    if m.get("ok") and m.get("message", "").startswith("Waiting"):
                        problem = "No phone is connected now. The files are on the phone's Files page when it connects."
                    break
    except Exception:
        problem = "String Deck isn't running on this PC. Open it and try again."
    if problem:
        ctypes.windll.user32.MessageBoxW(None, problem, "String Deck", 0x40 | 0x10000)
