"""Credential-free LEXICAL retriever for local tests and evaluation.

It is NOT a substitute for the vector search in Supabase: semantic relevance must be measured with the real
embedding model (see SUPABASE_INTEGRATION.md, `verify-search`). This module exists so that identity filtering,
topic routing and 'insufficient evidence' behaviour can be tested without secrets.
"""
from __future__ import annotations

import math
import re
from collections import Counter
from typing import Any

from .normalize import ingredient_key, name_similarity, normalize_text, single_ingredient_key

STOP = set("the a an of to is are for and or in on it this that what how can i my me do does with about take taking "
           "should be you your any there".split())

TOPIC_PATTERNS: list[tuple[str, re.Pattern[str]]] = [
    ("common_side_effects", re.compile(r"side effect|adverse|reaction|what happens|feel (sick|dizzy)", re.I)),
    ("serious_side_effects", re.compile(r"serious|dangerous|severe|emergency|warning sign|when to (get|seek)|urgent", re.I)),
    ("contraindications", re.compile(r"shouldn.?t (take|use)|should not (take|use)|who (can.?t|cannot|should not)|contraindicat|avoid|not safe", re.I)),
    ("precautions", re.compile(r"precaution|careful|warning|monitor|before (i )?(take|start)", re.I)),
    ("drug_interactions", re.compile(r"interact|together with|combine|mix|along with|with (other )?(medicine|drug)|same time as", re.I)),
    ("pregnancy_and_breastfeeding_information", re.compile(r"pregnan|breast ?feed|nursing|lactat", re.I)),
    ("administration_information", re.compile(r"how (should|do|can|to)\b.{0,12}\btake|how to use|with (food|meals)|empty stomach|when (to|should|do)\b.{0,8}\btake|before meals|after meals|time of day", re.I)),
    ("overdose_information", re.compile(r"overdose|too much|extra dose|double dose", re.I)),
    ("therapeutic_uses", re.compile(r"used for|what is .* for|what does .* do|treat|indicat|why .*(prescribed|taking)|purpose", re.I)),
]
DEFAULT_OVERVIEW = ["therapeutic_uses", "serious_side_effects", "precautions"]


def detect_topics(question: str) -> list[str]:
    topics = [t for t, p in TOPIC_PATTERNS if p.search(question)]
    # a question that mentions "serious" side effects should not also get common ones first
    if "serious_side_effects" in topics and "common_side_effects" in topics and not re.search(r"common", question, re.I):
        topics.remove("common_side_effects")
    return topics or list(DEFAULT_OVERVIEW)


def tokens(text: str) -> list[str]:
    return [t for t in normalize_text(text).split() if t not in STOP and len(t) > 1]


class Catalog:
    """Maps names (generic, ingredient, brand) to ingredient keys. Exact-normalised matches only;
    near matches are returned as candidates so callers can ask for confirmation."""

    def __init__(self, records: list[dict[str, Any]]):
        self.names: dict[str, str] = {}
        for r in records:
            key = ingredient_key(r["active_ingredients"])
            for n in [r["generic_name"], *r["active_ingredients"], *(r.get("brand_names") or [])]:
                self.names[normalize_text(n)] = key
                self.names[single_ingredient_key(n)] = key
        self.keys = sorted(set(self.names.values()))

    def exact(self, name: str) -> str | None:
        return self.names.get(normalize_text(name)) or self.names.get(single_ingredient_key(name))

    def near(self, name: str, threshold: float = 0.70) -> list[str]:
        n = normalize_text(name)
        if not n:
            return []
        return sorted({k for known, k in self.names.items() if name_similarity(n, known) >= threshold})

    def mentioned_in(self, text: str) -> list[str]:
        t = f" {normalize_text(text)} "
        return sorted({k for known, k in self.names.items() if known and f" {known} " in t})


class LocalRetriever:
    def __init__(self, chunks: list[dict[str, Any]]):
        self.chunks = chunks
        self.docs = [Counter(tokens(c["text"])) for c in chunks]
        n = len(chunks)
        df: Counter[str] = Counter()
        for d in self.docs:
            df.update(d.keys())
        self.idf = {t: math.log((n + 1) / (c + 0.5)) + 1 for t, c in df.items()}

    def search(self, query: str, *, ingredient_keys: set[str] | None = None, topics: list[str] | None = None,
               k: int = 5, min_score: float = 0.01) -> list[dict[str, Any]]:
        q = Counter(tokens(query))
        topics_set = set(topics or [])
        hits = []
        for c, d in zip(self.chunks, self.docs):
            if ingredient_keys is not None and c["ingredient_key"] not in ingredient_keys:
                continue
            if topics_set and c["topic"] not in topics_set:
                continue
            score = sum(self.idf.get(t, 0) * (1 + math.log(d[t])) for t in q if t in d)
            if score >= min_score:
                hits.append({"chunk": c, "score": round(score, 4)})
        hits.sort(key=lambda h: -h["score"])
        return hits[:k]
