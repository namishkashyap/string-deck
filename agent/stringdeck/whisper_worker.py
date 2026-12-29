"""Turns speech into text with faster-whisper. voice.py starts this with a Python that has the package (often not the agent's own), so it
uses nothing of the agent's. It never downloads: the model is a folder that is already on the PC.

stdin:  a line of JSON; {"do": "hear", "id", "model", "langs", "english", "words", "before", "n"} is followed by n bytes of 16 kHz mono PCM
        {"do": "which", ...} the same way only finds the language, {"do": "load", "id", "model"} only gets ready
stdout: a line of JSON for each: {"id", "text", "lang"} or {"id", "error"}
"""
import json
import os
import sys

if sys.path and os.path.normcase(os.path.abspath(sys.path[0] or ".")) == os.path.normcase(os.path.dirname(os.path.abspath(__file__))):
    del sys.path[0]     # the agent's modules must not stand in for Python's own
os.environ["HF_HUB_OFFLINE"] = "1"

LIKE = {"hi": ("ur",), "pa": ()}    # spoken Hindi and Urdu are close: what sounds like Urdu to Whisper is Hindi when only Hindi was picked


def choose(probs: dict, langs: list) -> str:
    """The most likely of the picked languages. English is only given up for a clear winner: an accent isn't another language."""
    score = {l: probs.get(l, 0) + sum(probs.get(x, 0) for x in LIKE.get(l, ()) if x not in langs) for l in langs}
    best = max(langs, key=lambda l: score[l])
    if best != "en" and "en" in score and score[best] < 2 * score["en"]:
        return "en"
    return best


def main():
    out = sys.stdout
    sys.stdout = sys.stderr     # nothing a library prints may get between the answers
    import numpy as np
    from faster_whisper import WhisperModel
    models = {}

    def model(path):
        if path not in models:
            models.clear()      # one at a time: each takes hundreds of MB
            models[path] = WhisperModel(path, device="cpu", compute_type="int8", cpu_threads=max(2, min(6, (os.cpu_count() or 4) // 2)), local_files_only=True)
        return models[path]

    def hear(q, pcm):
        m = model(q["model"])
        x = np.frombuffer(pcm, np.int16).astype(np.float32) / 32768
        peak = float(np.abs(x).max()) if len(x) else 0
        if peak < 0.004:
            return {"text": "", "lang": None}
        x = x * min(8.0, 0.7 / peak)      # a quiet phone microphone
        langs = q["langs"]
        lang = langs[0]
        if len(langs) > 1:
            lang = choose(dict(m.detect_language(x)[2]), langs)
        if q["do"] == "which":
            return {"lang": lang}
        words = ", ".join(q.get("words") or [])
        parts, _ = m.transcribe(x, language=lang, task="translate" if q.get("english") and lang != "en" else "transcribe", beam_size=q.get("beam", 1),
                                temperature=[0.0, 0.4], condition_on_previous_text=False, vad_filter=True, vad_parameters={"min_silence_duration_ms": 700},
                                hotwords=words or None, initial_prompt=q.get("before") or None)
        text = " ".join(p.text.strip() for p in parts if not (p.no_speech_prob > 0.7 and p.avg_logprob < -0.7))
        return {"text": text.strip(), "lang": lang}

    while True:
        line = sys.stdin.buffer.readline()
        if not line:
            return
        q = json.loads(line)
        pcm = sys.stdin.buffer.read(q["n"]) if q.get("n") else b""
        try:
            a = hear(q, pcm) if q["do"] in ("hear", "which") else (model(q["model"]), {})[1]
        except Exception as e:
            a = {"error": f"{type(e).__name__}: {e}"[:300]}
        out.write(json.dumps({"id": q["id"], **a}) + "\n")
        out.flush()


if __name__ == "__main__":
    main()
