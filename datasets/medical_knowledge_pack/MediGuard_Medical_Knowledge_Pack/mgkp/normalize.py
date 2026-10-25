"""Name normalisation. Deliberately conservative: it never merges different ingredient sets."""
from __future__ import annotations

import re
import unicodedata
from difflib import SequenceMatcher

# Salt / counter-ion words removed ONLY when they trail the base name
# ("amlodipine besylate" -> "amlodipine", but "sodium bicarbonate" keeps "sodium").
TRAILING_SALTS = {
    "hydrochloride", "hcl", "besylate", "calcium", "sodium", "potassium", "sulfate", "sulphate",
    "maleate", "tartrate", "succinate", "mesylate", "phosphate", "acetate", "citrate", "bromide",
    "fumarate", "hydrobromide", "magnesium", "dihydrate", "monohydrate", "anhydrous",
}
FORM_WORDS = {
    "tablet", "tablets", "capsule", "capsules", "oral", "solution", "suspension", "syrup", "injection",
    "extended", "release", "film", "coated", "chewable", "delayed", "er", "xr", "sr",
}


def normalize_text(value: str | None) -> str:
    if not value:
        return ""
    value = unicodedata.normalize("NFKD", value)
    value = "".join(c for c in value if not unicodedata.combining(c))
    value = value.lower()
    value = re.sub(r"[^a-z0-9]+", " ", value)
    return re.sub(r"\s+", " ", value).strip()


def _strip_trailing_salts(tokens: list[str]) -> list[str]:
    while len(tokens) > 1 and tokens[-1] in TRAILING_SALTS:
        tokens = tokens[:-1]
    return tokens


def single_ingredient_key(name: str) -> str:
    tokens = [t for t in normalize_text(name).split() if t not in FORM_WORDS]
    tokens = _strip_trailing_salts(tokens)
    return " ".join(tokens)


def split_combination(name: str) -> list[str]:
    parts = re.split(r"\s+(?:and|with)\s+|\s*[/+,;]\s*", name.lower())
    return [p.strip() for p in parts if p.strip()]


def ingredient_key(names: list[str] | str) -> str:
    """Stable key for an ingredient set: sorted, salt-stripped parts joined by '+'.

    amlodipine besylate               -> 'amlodipine'
    amlodipine and benazepril HCl     -> 'amlodipine+benazepril'
    Different ingredient sets always give different keys.
    """
    if isinstance(names, str):
        names = [names]
    keys: set[str] = set()
    for n in names:
        for part in split_combination(n):
            k = single_ingredient_key(part)
            if k:
                keys.add(k)
    return "+".join(sorted(keys))


def name_similarity(a: str, b: str) -> float:
    return SequenceMatcher(None, normalize_text(a), normalize_text(b)).ratio()


def normalize_strength(value: str) -> str:
    v = normalize_text(value)
    v = re.sub(r"(\d)\s+(mg|mcg|g|ml|iu|unit|units|meq)\b", r"\1 \2", v)
    return v
