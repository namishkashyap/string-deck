"""Tells when a long render or export is done. Renderers don't say so themselves, so this watches how hard they work: one that
kept the processor or the graphics card busy for a while and then went quiet has finished (or stopped)."""
import os

# program -> its name. Only programs that are left alone while they work.
APPS = {
    "blender.exe": "Blender", "adobe substance 3d painter.exe": "Substance Painter", "adobe substance 3d designer.exe": "Substance Designer",
    "afterfx.exe": "After Effects", "aerender.exe": "After Effects", "adobe premiere pro.exe": "Premiere Pro", "adobe media encoder.exe": "Media Encoder",
    "resolve.exe": "DaVinci Resolve", "cinema 4d.exe": "Cinema 4D", "maya.exe": "Maya", "mayabatch.exe": "Maya", "3dsmax.exe": "3ds Max",
    "houdini.exe": "Houdini", "houdinifx.exe": "Houdini", "husk.exe": "Houdini", "karma.exe": "Houdini", "keyshot.exe": "KeyShot",
    "marmoset toolbag 5.exe": "Marmoset Toolbag", "toolbag.exe": "Marmoset Toolbag", "ffmpeg.exe": "FFmpeg", "handbrake.exe": "HandBrake",
    "handbrake.worker.exe": "HandBrake", "unrealeditor.exe": "Unreal Editor", "topaz video ai.exe": "Topaz Video AI",
}
CPU, CPU_WITH_GPU, GPU = 35, 2, 60      # % of the whole PC. A graphics card render still keeps a processor core going.
QUIET = 20                              # seconds of rest that mean "done" and not "between two frames"


class Jobs:
    def __init__(self):
        self._work = {}     # program -> [when it began, when it was last busy]

    def look(self, procs: list, gpu: float | None, now: float) -> list:
        """[procs] are the process readings (name, cpu). Gives [{"app", "minutes"}] for what has just finished."""
        cpu = {}
        for p in procs:
            exe = p["name"].lower()
            if exe in APPS:
                cpu[exe] = cpu.get(exe, 0) + p["cpu"]
        for exe, c in cpu.items():
            if c >= CPU or (gpu or 0) >= GPU and c >= CPU_WITH_GPU:
                self._work.setdefault(exe, [now, now])[1] = now
        done = []
        for exe, (began, last) in list(self._work.items()):
            if now - last >= QUIET:   # also when the program was closed
                del self._work[exe]
                done.append({"app": APPS[exe], "minutes": (last - began) / 60})
        return done
