"""Python twin of the app's EpisodeParser.kt (keep the two in step)."""
import re

EP = re.compile(r"(?<![a-z])(?:episode|epi|eps|ep)(?![a-z])\.?\s*(?:no\.?)?\s*[-:#.]?\s*0*(\d{1,3})(?!\d)", re.I)
URDU = re.compile(r"قسط\s*(?:نمبر)?\s*[-:#]?\s*(\d{1,3})")
EXTRA = re.compile(r"\b(teaser|promo|trailer|ost|making of|behind the scenes|bts|interview|review|reaction|recap|best scenes|highlights|full song|title song|sneak peek|bloopers)\b", re.I)
TEASER = re.compile(r"\b(teaser|promo|preview|sneak peek|trailer)\b", re.I)
SPLIT = re.compile(r"\s*\|\s*|\s+[-–—•:]\s+")
BRACKET = re.compile(r"\[[^\]]*\]|\([^)]*\)|【[^】]*】")
HASH = re.compile(r"#\S+")
FULL = re.compile(r"\bfull\s+(drama|episode|hd)\b", re.I)
LEAD = re.compile(r"^\s*(new\s+)?(drama|serial)\s*[:|\-–—]\s*", re.I)
TAIL = re.compile(r"\s+(2nd\s+last|second\s+last|last|final|new|latest|hd)\s*$", re.I)
SPACE = re.compile(r"\s+")
EDGE = re.compile(r"^[\s\-–—|:•.,]+|[\s\-–—|:•.,]+$")


def _strip(s):
    return EDGE.sub("", s)


def _clean(s0):
    s = HASH.sub(" ", BRACKET.sub(" ", s0))
    s = TEASER.sub(" ", s)
    s = LEAD.sub("", FULL.sub(" ", s))
    s = _strip(SPACE.sub(" ", s))
    s = _strip(TAIL.sub("", s))
    s = _strip(TAIL.sub("", s))
    return s


def _first_segment(s):
    for part in SPLIT.split(s):
        if _clean(part).strip():
            return part
    return ""


def parse(raw):
    """-> (series, episode|None, is_episode, is_teaser)"""
    t = raw.replace("｜", "|").replace(" ", " ").strip()
    m = EP.search(t) or URDU.search(t)
    extra = bool(EXTRA.search(t))
    if m is None:
        return (_clean(_first_segment(t)) or t, None, False, bool(TEASER.search(t)))
    ep = int(m.group(1))
    name = _clean(_first_segment(t[: m.start()]))
    if not name:
        after = t[m.end():].lstrip(" -–—|:•")
        name = _clean(_first_segment(after))
    if not name:
        name = "Unknown"
    teaser = bool(TEASER.search(t))
    return (name, ep, (not extra) and (not teaser), teaser)
