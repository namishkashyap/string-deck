"""Makes a written sentence of a spoken one: no "um", no word said twice, corrections applied, lists as lists. Plain rules, no AI: what no
rule is sure about stays as it was said."""
import re

FILLERS = r"(?:u+m+|u+h+|e+rm+|e+r|h+m+|mm+|a+h+m)"
ASIDES = r"(?:you know|i mean|like|basically|sort of|kind of)"
TWICE_OK = {"that", "had", "very", "no", "bye", "really", "so", "ha", "yes", "many", "much", "long", "far"}
OOPS = r"(?:no,? wait|wait,? no|no,? sorry|sorry,? no|actually,? no|oh,? sorry|i mean|or rather)"
DAYS = "monday tuesday wednesday thursday friday saturday sunday today tomorrow tonight".split()
MONTHS = "january february march april may june july august september october november december".split()
NUMBERS = "one two three four five six seven eight nine ten eleven twelve".split()
ORDER = ["first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth"]
MADE_UP = re.compile(r"^\W*(?:thank you(?: (?:so|very) much)?(?: for watching)?|thanks for watching|please subscribe|subtitles by .*|you|bye)\W*$", re.I)


def _kind(word: str):
    w = word.lower().strip(".,!?;:")
    if re.fullmatch(r"[$₹€£]?\d[\d.,:]*(?:am|pm|%|k)?", w) or w in NUMBERS:
        return "number"
    return "day" if w in DAYS else "month" if w in MONTHS else None


def _bare(word: str) -> str:
    return word.lower().strip(".,!?;:\"'।")


def _again(words: list, longest: int, shortest: int) -> list:
    """"I want to, I want to go" -> "I want to go"."""
    i = 0
    while i < len(words):
        for n in range(min(longest, (len(words) - i) // 2), shortest - 1, -1):
            a, b = words[i:i + n], words[i + n:i + 2 * n]
            if [_bare(w) for w in a] != [_bare(w) for w in b] or not all(_bare(w) for w in a):
                continue
            if any(w[-1] in ".!?।" for w in a) or n == 1 and (_bare(a[0]) in TWICE_OK or _bare(a[0]).isdigit()):
                continue
            b[0] = a[0] if a[0][:1].isupper() and n > 1 or not a[0].endswith(",") else b[0]
            words[i:i + 2 * n] = b
            i -= 1
            break
        i += 1
    return words


def _corrected(text: str) -> str:
    """"by Friday, no wait, by Monday" -> "by Monday", when it is clear what the correction replaces."""
    at = 0
    while True:
        m = re.compile(rf"[\s,.;?–—-]+{OOPS}\b[\s,.]*", re.I).search(text, at)
        if not m:
            return text
        before, after = text[:m.start()], text[m.end():]
        start = max((before.rfind(c) for c in ".!?\n"), default=-1) + 1
        said, new = re.findall(r"\S+", before[start:]), re.findall(r"\S+", after)
        cut = None
        for i in range(len(said) - 1, max(-1, len(said) - 7), -1):
            if new and _bare(said[i]) == _bare(new[0]):
                cut = i
                break
        if cut is None and said and new and _kind(new[0]) and _kind(said[-1]) == _kind(new[0]):
            cut = len(said) - 1
        if cut is None:
            at = m.end()
            continue
        if "?" in m[0].split(new[0])[0][:3]:     # it was a question and still is one
            after = re.sub(r"^([^.!?\n]*)\.", r"\1?", after)
            new = re.findall(r"\S+", after)
        first = new[0] if _kind(new[0]) in ("day", "month") and _bare(new[0]) not in ("today", "tomorrow", "tonight") or cut == 0 else new[0][:1].lower() + new[0][1:] if new[0][1:].islower() else new[0]
        text = before[:start] + (" " if start and cut else "") + " ".join(said[:cut] + [first]) + after[len(new[0]):]
        if start and not cut:
            text = before[:start] + " " + first + after[len(new[0]):]


def _listed(text: str) -> str:
    """"First, … Second, … Third, …" -> 1. 2. 3., from three on."""
    if "\n" in text:
        return text
    marks = []
    for i, w in enumerate(ORDER):
        m = re.compile(rf"(?:^|(?<=[.!?:,;])\s+){w}(?:ly)?\b,?\s+", re.I).search(text, marks[-1].end() if marks else 0)
        if not m:
            break
        marks.append(m)
    if len(marks) < 3:
        return text
    rest = ""
    out = [text[:marks[0].start()].rstrip(" ,;.")]
    out = [out[0] + ":"] if out[0] and out[0][-1] not in ":!?" else [x for x in out if x]
    for i, m in enumerate(marks):
        end = marks[i + 1].start() if i + 1 < len(marks) else len(text)
        if i + 1 == len(marks) and (stop := re.compile(r"[.!?]\s+").search(text, m.end())):
            rest, end = text[stop.end():], stop.start()     # what follows the list is not part of its last point
        item = re.sub(r"[\s,;.]+(?:and)?[\s,;]*$", "", text[m.end():end])
        out.append(f"{i + 1}. {item[:1].upper()}{item[1:]}")
    return "\n".join(out + [rest] * bool(rest))


def _capitals(text: str) -> str:
    text = re.sub(r"(^|[.!?]\s+|\n)([a-z])", lambda m: m[1] + m[2].upper(), text)
    return re.sub(r"\bi\b(?=$|[\s,.!?']|m\b)", "I", text)


def _exact(text: str, words: list) -> str:
    """Your own words the way you write them: "string deck" -> "String Deck"."""
    for w in words:
        loose = r"[\s-]*".join(re.escape(p) for p in re.findall(r"[A-Z]?[a-z]+|[A-Z]+(?![a-z])|\d+|[^\W\d_a-zA-Z]+", w)) or re.escape(w)
        text = re.sub(rf"(?<!\w){loose}(?!\w)", lambda _: w, text, flags=re.I)
    return text


def address(text: str) -> str:
    """For a box that wants an e-mail or web address: "ravi dot k at gmail dot com"."""
    t = re.sub(r"[\s,]*\b(dot|point)\b[\s,]*", ".", text.strip(), flags=re.I)
    t = re.sub(r"[\s,]*\bat\b(?: the rate)?(?: of)?[\s,]*", "@", t, count=1, flags=re.I)
    t = re.sub(r"[\s,]*\bunderscore\b[\s,]*", "_", t, flags=re.I)
    t = re.sub(r"[\s,]*\b(?:dash|hyphen)\b[\s,]*", "-", t, flags=re.I)
    t = re.sub(r"[\s,]*\bslash\b[\s,]*", "/", t, flags=re.I)
    return re.sub(r"\s+", "", t).strip(".,").lower()


def tidy(text: str, lang: str = "en", field: str = "text", clean: bool = True, words=(), snippets=()) -> str:
    text = re.sub(r"\s+", " ", text or "").strip()
    if not text or MADE_UP.match(text) and len(text) > 5 and "watching" in text.lower() or re.match(r"^\W*(subtitles by|please subscribe)", text, re.I) or not re.search(r"\w", text):
        return ""
    if field == "url" and not re.search(r"(?i)\b(?:dot|slash)\b|\w\.\w", text):
        field = "search"        # a browser's address bar is for searching too
    if field in ("email", "url"):
        return address(text)
    said = re.sub(r"\W+", " ", text).strip().lower()
    for s in snippets:
        if re.sub(r"\W+", " ", s["say"]).strip().lower() == said:
            return s["write"]
    if clean:
        text = re.sub(rf"(?i)(^|[\s,.…-]+){FILLERS}(?=$|[\s,.…!?-])[,.…-]*", lambda m: m[1][:1] if m[1][:1] in ".!?" else "," if "," in m[1] else " " if m[1] else "", text)
        if lang == "en":
            text = _corrected(text)
            text = re.sub(rf"(?i),\s*{ASIDES},\s*", " ", text)
            text = re.sub(rf"(?i)(^|[.!?]\s+)(?:so,? )?(?:you know|like|basically),\s*", lambda m: m[1], text)
        text = re.sub(r"\s*,(?:\s*,)+", ",", text)
        text = re.sub(r"\s+([,.!?;:।])", r"\1", text)
        text = re.sub(r"(?<!\.)\.\.(?!\.)", ".", text)
        text = re.sub(r",([^\s\d])", r", \1", text)
        text = re.sub(r"([.!?])\s*,\s*", r"\1 ", text)
        text = " ".join(_again(text.split(), 6, 1 if lang == "en" else 3)).strip(" ,")
    if lang == "en":
        text = re.sub(r"(?i)^.*\b(?:scratch|delete) that\b[\s,.]*", "", text) if clean else text
        text = re.sub(r"(?i)(?<!\ba)(?<!\bthe)(?<!\bthis)(?<!\bour)(?<!\bmy)(?<!\beach)(?<!\bevery)[\s,]*(?:^|(?<=[\s,.!?]))new (line|paragraph)\b(?!\s+(?:of|for|item|in|to|is|was|that)\b)[\s,.]*",
                      lambda m: "\n" if m[1].lower() == "line" else "\n\n", text)
        text = _listed(text) if clean else text
        text = _capitals(text)
    text = _exact(text, words)
    for s in snippets:
        text = re.sub(rf"(?<!\w){re.escape(s['say'])}(?!\w)", lambda _: s["write"], text, flags=re.I)
    if field in ("search", "number", "line"):
        text = re.sub(r"\s*\n+\s*", " ", text)
    if field in ("search", "number"):
        text = text.rstrip(".,।")
    return text.strip(" ")
