"""The PC's readings over the last hour and day, and the alerts when one goes too far."""
import json
import re
import secrets
import time
from pathlib import Path

import psutil

METRICS = {  # id: (name, unit, True when the alert is for going under)
    "cpu_temp": ("CPU temperature", "°", False), "gpu_temp": ("GPU temperature", "°", False),
    "cpu_load": ("CPU load", "%", False), "gpu_load": ("GPU load", "%", False),
    "memory": ("Memory", "%", False), "disk": ("Disk", "%", False), "battery": ("Battery", "%", True),
    "render": ("Render or export", " min", False)}   # done after at least that long (jobs.py)
KEPT = ("cpu_temp", "cpu_load", "gpu_temp", "gpu_load", "memory")
FINE, COARSE = 10, 60   # seconds between samples: the last hour, and the last day


def values(stats: dict) -> dict:
    """{metric: number or None} of one stats message."""
    gpu, bat = stats.get("gpu") or {}, stats.get("battery")
    part = lambda d: 100 * d["used"] / d["total"] if d and d.get("total") else None
    return {"cpu_temp": stats["cpu"]["temp"], "cpu_load": stats["cpu"]["load"], "gpu_temp": gpu.get("temp"), "gpu_load": gpu.get("load"),
            "memory": part(stats.get("mem")), "disk": part(stats.get("disk")),
            "battery": bat["percent"] if bat and not bat.get("plugged") else None}


class History:
    def __init__(self, path: Path):
        self.path = path
        self.fine, self.coarse = [], []   # [t, one value per KEPT]
        self._bucket, self._saved = [], time.time()
        try:
            day_ago = time.time() - 86400
            rows = json.loads(path.read_text(encoding="utf-8"))["day"]
            self.coarse = [r for r in rows if len(r) == 1 + len(KEPT) and day_ago < r[0] <= time.time()]
        except (OSError, ValueError, KeyError, TypeError):
            pass

    def add(self, stats: dict | None):
        """One sample, every FINE seconds. Without a phone there are no temperatures: reading them would keep the graphics
        card awake, so only the load and the memory are noted."""
        now = time.time()
        if stats:
            v = values(stats)
        else:
            v = {"cpu_load": psutil.cpu_percent(None), "memory": psutil.virtual_memory().percent}
        row = [int(now)] + [None if v.get(k) is None else round(v[k], 1) for k in KEPT]
        self.fine = [r for r in self.fine if r[0] > now - 3600] + [row]
        self._bucket.append(row)
        if now - self._bucket[0][0] >= COARSE - 1:
            self.coarse = [r for r in self.coarse if r[0] > now - 86400] + [self._mean(self._bucket)]
            self._bucket = []
        if now - self._saved > 600:
            self.save()

    @staticmethod
    def _mean(rows):
        out = [rows[-1][0]]
        for i in range(1, len(KEPT) + 1):
            got = [r[i] for r in rows if r[i] is not None]
            out.append(round(sum(got) / len(got), 1) if got else None)
        return out

    def save(self):
        self._saved = time.time()
        try:
            tmp = self.path.with_suffix(".tmp")
            tmp.write_text(json.dumps({"day": self.coarse}, separators=(",", ":")), encoding="utf-8")
            tmp.replace(self.path)
        except OSError as e:
            print(f"[history] {e}")

    def message(self, span: str) -> dict:
        """At most 240 points, oldest first; null where nothing was measured."""
        rows, length = (self.coarse, 86400) if span == "day" else (self.fine, 3600)
        n, now = 240, time.time()
        step = length / n
        slots = [[] for _ in range(n)]
        for r in rows:
            i = int((r[0] - (now - length)) / step)
            if 0 <= i < n:
                slots[i].append(r)
        series, peak, low = {}, {}, {}
        for k, name in enumerate(KEPT, 1):
            vals = []
            for s in slots:
                got = [r[k] for r in s if r[k] is not None]
                vals.append(round(sum(got) / len(got), 1) if got else None)
            every = [r[k] for r in rows if r[k] is not None and r[0] > now - length]
            series[name], peak[name], low[name] = vals, max(every, default=None), min(every, default=None)
        return {"type": "history", "span": "day" if span == "day" else "hour", "series": series, "max": peak, "min": low}


def clean_alert(a) -> dict | None:
    if not isinstance(a, dict) or a.get("metric") not in METRICS:
        return None
    try:
        level = max(1, min(120, int(a.get("level", 85))))
        wait = max(0, min(600, int(a.get("for", 10))))
    except (TypeError, ValueError):
        return None
    aid = str(a.get("id") or "")
    return {"id": aid if re.fullmatch(r"[0-9a-f]{8}", aid) else secrets.token_hex(4), "metric": a["metric"], "level": level,
            "for": wait, "on": bool(a.get("on", True))}


START_ALERTS = [{"metric": "gpu_temp", "level": 85, "for": 10, "on": False}, {"metric": "cpu_temp", "level": 95, "for": 10, "on": False},
                {"metric": "battery", "level": 15, "for": 0, "on": False}, {"metric": "render", "level": 2, "for": 0, "on": False}]


class Alerts:
    """Says so once when a reading stays past its level, and is ready again after it came back a little."""

    def __init__(self):
        self._since, self._told = {}, set()

    def check(self, alerts: list, stats: dict, now: float | None = None) -> list:
        now = time.monotonic() if now is None else now
        v, out = values(stats), []
        for a in alerts:
            x, under = v.get(a["metric"]), METRICS[a["metric"]][2]
            key = (a["id"], a["metric"], a["level"])
            if not a["on"] or x is None:
                self._since.pop(key, None)
                self._told.discard(key)
                continue
            past = x <= a["level"] if under else x >= a["level"]
            back = x > a["level"] + 3 if under else x < a["level"] - 3
            if not past:
                self._since.pop(key, None)
                if back:
                    self._told.discard(key)
                continue
            if now - self._since.setdefault(key, now) >= a["for"] and key not in self._told:
                self._told.add(key)
                name, unit, _ = METRICS[a["metric"]]
                out.append({"type": "alert", "id": a["id"], "metric": a["metric"], "value": round(x), "at": int(time.time()),
                            "text": f"{name} is {round(x)}{unit}", "why": f"You asked to know at {a['level']}{unit}"})
        return out
