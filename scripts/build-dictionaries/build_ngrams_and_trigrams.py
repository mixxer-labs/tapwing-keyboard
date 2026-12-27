#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Build deterministic static bigram and quantized trigram tables from local Tatoeba exports.

Strictly excludes any held-out sentence IDs provided via --exclude-ids (D0.2).
Writes UTF-8 LF gzip (level 9, mtime=0, filename="") files.
"""

from __future__ import annotations

import argparse
import bz2
import gzip
import hashlib
import math
import re
import unicodedata
from collections import Counter
from pathlib import Path

CLAUSE_SPLIT_RE = re.compile(r"[.!?…;:,()\[\]{}\"„“‚‘«»—–/\n\r\t]+")
LETTER_CLASS = (
    r"A-Za-z\u00C0-\u00D6\u00D8-\u00F6\u00F8-\u024F\u1E00-\u1EFF"
    r"\u0370-\u03FF\u1F00-\u1FFF"
    r"\u0400-\u04FF\u0500-\u052F"
    r"\u0621-\u064A\u066E-\u06D3\u06FA-\u06FF"
)
VALID_WORD_RE = re.compile(rf"^[{LETTER_CLASS}]+(?:['-][{LETTER_CLASS}]+)*$")
PLACEHOLDER_TOKENS = frozenset({"tom", "mary", "toms", "marys", "tom's", "mary's"})


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def load_excluded_ids(path: Path | None) -> frozenset[str]:
    if path is None or not path.is_file():
        return frozenset()
    ids: set[str] = set()
    opener = gzip.open if path.suffix == ".gz" else open
    with opener(path, "rt", encoding="utf-8") as fh:
        for line in fh:
            tab = line.find("\t")
            if tab > 0:
                ids.add(line[:tab].strip())
    return frozenset(ids)


def normalize_token(raw: str, lang: str) -> str:
    norm = unicodedata.normalize("NFC", raw.strip()).replace("\u2019", "'").replace("\u2018", "'")
    if lang == "tr":
        norm = norm.replace("I", "ı").replace("İ", "i")
    return norm.lower()


def is_valid_token(tok: str, lang: str) -> bool:
    if not tok or tok in PLACEHOLDER_TOKENS or tok == "n't":
        return False
    if len(tok) == 1:
        return lang == "en" and tok in ("i", "a")
    return bool(VALID_WORD_RE.match(tok))


def quantize_top(counter: Counter, limit: int) -> list[tuple[tuple[str, ...], int]]:
    top = counter.most_common(limit)
    if not top:
        return []
    logs = [math.log1p(c) for _, c in top]
    lo, hi = min(logs), max(logs)
    span = max(hi - lo, 1e-9)
    out: list[tuple[tuple[str, ...], int]] = []
    for gram, count in top:
        q = int(round(1.0 + 254.0 * (math.log1p(count) - lo) / span))
        q = max(1, min(255, q))
        out.append((gram, q))
    out.sort(key=lambda item: (item[0][:-1], -item[1], item[0][-1]))
    return out


def write_gz(path: Path, lines: list[str]) -> tuple[int, str]:
    path.parent.mkdir(parents=True, exist_ok=True)
    payload = ("\n".join(lines) + "\n").encode("utf-8") if lines else b""
    with path.open("wb") as raw:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw, compresslevel=9, mtime=0) as gz:
            gz.write(payload)
    return path.stat().st_size, sha256_file(path)


def build_for_lang(
    lang: str,
    src_bz2: Path,
    exclude_ids: frozenset[str],
    bigram_out: Path | None,
    trigram_out: Path | None,
    bigram_limit: int,
    trigram_limit: int,
) -> None:
    bigrams: Counter[tuple[str, str]] = Counter()
    trigrams: Counter[tuple[str, str, str]] = Counter()
    excluded_seen = 0

    with bz2.open(src_bz2, "rt", encoding="utf-8") as fh:
        for line in fh:
            parts = line.rstrip("\n").split("\t", 2)
            if len(parts) != 3:
                continue
            if exclude_ids and parts[0].strip() in exclude_ids:
                excluded_seen += 1
                continue
            text = parts[2]
            for clause in CLAUSE_SPLIT_RE.split(text):
                raw_tokens = clause.split()
                tokens = [normalize_token(t, lang) for t in raw_tokens]
                tokens = [t for t in tokens if is_valid_token(t, lang)]
                n = len(tokens)
                if n < 2:
                    continue
                if bigram_out is not None:
                    for i in range(n - 1):
                        bigrams[(tokens[i], tokens[i + 1])] += 1
                if trigram_out is not None and n >= 3:
                    for i in range(n - 2):
                        trigrams[(tokens[i], tokens[i + 1], tokens[i + 2])] += 1

    if bigram_out is not None:
        quant_bi = quantize_top(bigrams, bigram_limit)
        lines = [f"{g[0]}\t{g[1]}\t{q}" for g, q in quant_bi]
        sz, sha = write_gz(bigram_out, lines)
        print(f"BIGRAM {lang}: {len(quant_bi)} pairs, {sz} bytes, sha256={sha}, excluded={excluded_seen}")

    if trigram_out is not None:
        quant_tri = quantize_top(trigrams, trigram_limit)
        lines = [f"{g[0]}\t{g[1]}\t{g[2]}\t{q}" for g, q in quant_tri]
        sz, sha = write_gz(trigram_out, lines)
        print(f"TRIGRAM {lang}: {len(quant_tri)} triples, {sz} bytes, sha256={sha}, excluded={excluded_seen}")


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("--lang", required=True)
    p.add_argument("--input", required=True, type=Path)
    p.add_argument("--exclude-ids", type=Path, default=None)
    p.add_argument("--bigram-out", type=Path, default=None)
    p.add_argument("--trigram-out", type=Path, default=None)
    p.add_argument("--bigram-limit", type=int, default=30000)
    p.add_argument("--trigram-limit", type=int, default=20000)
    args = p.parse_args()
    build_for_lang(
        lang=args.lang,
        src_bz2=args.input,
        exclude_ids=load_excluded_ids(args.exclude_ids),
        bigram_out=args.bigram_out,
        trigram_out=args.trigram_out,
        bigram_limit=args.bigram_limit,
        trigram_limit=args.trigram_limit,
    )


if __name__ == "__main__":
    main()
