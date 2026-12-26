"""The PC's running programs. psutil.process_iter shares its Process objects between threads, so two scans at once
overwrite each other's .info: every scan goes through here, one at a time, and gets its own copy."""
import ctypes
import threading
from ctypes import wintypes as wt

import psutil

_lock = threading.Lock()


def scan(*attrs) -> list:
    """[(process, {attr: value})] for every running program."""
    with _lock:
        return [(p, dict(p.info)) for p in psutil.process_iter(attrs)]


class _INFO(ctypes.Structure):   # SYSTEM_PROCESS_INFORMATION, as far as it is needed
    _fields_ = [("next", wt.ULONG), ("threads", wt.ULONG), ("private_ws", ctypes.c_int64), ("faults", wt.ULONG), ("high", wt.ULONG),
                ("cycles", ctypes.c_uint64), ("created", ctypes.c_int64), ("user", ctypes.c_int64), ("kernel", ctypes.c_int64),
                ("name_len", wt.USHORT), ("name_max", wt.USHORT), ("name", ctypes.c_void_p), ("priority", wt.LONG),
                ("pid", ctypes.c_void_p), ("parent", ctypes.c_void_p), ("handles", wt.ULONG), ("session", wt.ULONG),
                ("key", ctypes.c_size_t), ("peak_virtual", ctypes.c_size_t), ("virtual", ctypes.c_size_t), ("peak_faults", wt.ULONG),
                ("peak_ws", ctypes.c_size_t), ("ws", ctypes.c_size_t)]


def table() -> dict:
    """{pid: (name, memory in bytes, CPU seconds used, start time)} of everything running, in one question to Windows.
    Asking program by program took seconds on a PC with many of them."""
    size = wt.ULONG(1 << 20)
    while True:
        buf = ctypes.create_string_buffer(size.value)
        code = ctypes.windll.ntdll.NtQuerySystemInformation(5, buf, size, ctypes.byref(size))
        if code == 0:
            break
        if code & 0xFFFFFFFF != 0xC0000004:   # anything but "that didn't fit"
            raise OSError(f"Windows didn't list its programs ({code & 0xFFFFFFFF:#x})")
        size.value += 1 << 16
    out, at = {}, 0
    while True:
        p = _INFO.from_buffer(buf, at)
        name = ctypes.wstring_at(p.name, p.name_len // 2) if p.name else ""
        out[p.pid or 0] = name, p.ws, (p.user + p.kernel) / 1e7, p.created
        if not p.next:
            return out
        at += p.next
