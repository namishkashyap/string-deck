"""Frames per second of the game in front, read from RivaTuner Statistics Server (it comes with MSI Afterburner).
RTSS measures it for every 3D program and publishes it in shared memory, so nothing is injected here and no admin is needed.
Without RTSS running there is no number."""
import ctypes
import struct
from ctypes import wintypes as wt

_k = ctypes.WinDLL("kernel32")
_k.OpenFileMappingW.restype = wt.HANDLE
_k.OpenFileMappingW.argtypes = [wt.DWORD, wt.BOOL, wt.LPCWSTR]
_k.MapViewOfFile.restype = ctypes.c_void_p
_k.MapViewOfFile.argtypes = [wt.HANDLE, wt.DWORD, wt.DWORD, wt.DWORD, ctypes.c_size_t]
_k.UnmapViewOfFile.argtypes = [ctypes.c_void_p]
_k.CloseHandle.argtypes = [wt.HANDLE]

NAME = "RTSSSharedMemoryV2"
FRESH = 2000   # ms: a program that drew nothing for this long isn't running a game any more


def front_pid() -> int:
    pid = wt.DWORD()
    u = ctypes.windll.user32
    u.GetWindowThreadProcessId(u.GetForegroundWindow(), ctypes.byref(pid))
    return pid.value


def read(name: str = NAME, pid: int | None = None) -> dict | None:
    """{"app", "fps"} of the program in front (or of [pid]), or None."""
    h = _k.OpenFileMappingW(4, False, name)
    if not h:
        return None
    view = _k.MapViewOfFile(h, 4, 0, 0, 0)
    try:
        if not view:
            return None
        sign, version, size, at, count = struct.unpack("<5I", ctypes.string_at(view, 20))
        if sign != 0x52545353 or version < 0x20000 or not 284 <= size <= 1 << 20 or count > 4096:   # 'RTSS'
            return None
        now, want = _k.GetTickCount() & 0xFFFFFFFF, front_pid() if pid is None else pid
        for i in range(count):
            p, app, _, t0, t1, frames = struct.unpack("<I260s4I", ctypes.string_at(view + at + i * size, 280))
            if p == want and p and frames and t1 > t0 and (now - t1) & 0xFFFFFFFF < FRESH:
                return {"app": app.split(b"\0")[0].decode("mbcs", "replace").rsplit("\\", 1)[-1], "fps": round(1000 * frames / (t1 - t0))}
        return None
    finally:
        if view:
            _k.UnmapViewOfFile(view)
        _k.CloseHandle(h)
