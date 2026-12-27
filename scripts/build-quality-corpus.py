#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Build deterministic held-out DE/EN typing corpora and real FUTO swipe sample set for T0.2.

Reads raw exports from --src-dir (default /tmp/tapwing-quality-src) and writes compact,
deterministic gzip files (mtime=0, filename="") into app/src/test/resources/quality/:
  - tatoeba_de_2000.tsv.gz       (CC-BY-2.0-FR, 2,000 held-out sentences, id % 10 == 9)
  - tatoeba_en_2000.tsv.gz       (CC-BY-2.0-FR, 2,000 held-out sentences, id % 10 == 9)
  - futo_swipe_en_300.jsonl.gz   (MIT, 300 real human EN swipe traces from futo-org/swipe.futo.org)

Never commits raw exports. Prints SHA-256 checksums for docs/provenance.md.
"""

from __future__ import annotations

import argparse
import bz2
import gzip
import hashlib
import io
import json
import os
import re
from pathlib import Path

WORD_RE = re.compile(r"^[A-Za-zÀ-ÖØ-öø-ÿÄÖÜäöüß'-]+$")
SENTENCE_PUNCT_RE = re.compile(r"[.!?…,;:()\[\]{}\"\u201e\u201c\u201a\u2018\u00ab\u00bb\u2014\u2013/]+")
PLACEHOLDER_RE = re.compile(r"\b(?:tom|mary|toms|marys|tom's|mary's)\b", re.IGNORECASE)
ASCII_LOWER_WORD_RE = re.compile(r"^[a-z]{3,12}$")


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def write_deterministic_gzip(path: Path, data: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("wb") as raw:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw, compresslevel=9, mtime=0) as gz:
            gz.write(data)


def extract_tatoeba(src_bz2: Path, out_gz: Path, limit: int = 2000, modulo: int = 10, remainder: int = 9) -> tuple[int, str]:
    selected: list[tuple[int, str]] = []
    with bz2.open(src_bz2, "rt", encoding="utf-8") as fh:
        for line in fh:
            parts = line.rstrip("\n").split("\t")
            if len(parts) < 3:
                continue
            try:
                sid = int(parts[0])
            except ValueError:
                continue
            if sid % modulo != remainder:
                continue
            text = parts[2].strip()
            if not text or len(text) > 160:
                continue
            if PLACEHOLDER_RE.search(text):
                continue
            if any(ch.isdigit() for ch in text):
                continue
            cleaned = SENTENCE_PUNCT_RE.sub(" ", text)
            tokens = [t.strip("'-") for t in cleaned.split()]
            tokens = [t for t in tokens if t]
            if not (4 <= len(tokens) <= 14):
                continue
            if not all(WORD_RE.match(t) for t in tokens):
                continue
            # Require at least one letter per token and avoid stray punctuation-only fragments
            if any(not any(c.isalpha() for c in t) for t in tokens):
                continue
            selected.append((sid, text))

    selected.sort(key=lambda pair: pair[0])
    chosen = selected[:limit]
    if len(chosen) < limit:
        raise RuntimeError(f"Only found {len(chosen)} eligible sentences in {src_bz2} (need {limit})")

    buf = io.StringIO()
    for sid, sentence in chosen:
        buf.write(f"{sid}\t{sentence}\n")
    write_deterministic_gzip(out_gz, buf.getvalue().encode("utf-8"))
    return len(chosen), sha256_file(out_gz)


def extract_futo_swipes(src_jsonl: Path, out_gz: Path, limit: int = 300) -> tuple[int, str]:
    seen_words: set[str] = set()
    selected: list[dict] = []

    with src_jsonl.open("r", encoding="utf-8", errors="replace") as fh:
        for raw_line in fh:
            line = raw_line.strip()
            if not line or not line.endswith("}"):
                continue
            try:
                rec = json.loads(line)
            except json.JSONDecodeError:
                continue
            word_raw = str(rec.get("word", "")).strip().lower()
            if not ASCII_LOWER_WORD_RE.match(word_raw):
                continue
            if word_raw in seen_words:
                continue
            points = rec.get("data")
            if not isinstance(points, list) or len(points) < 6 or len(points) > 250:
                continue
            cw = rec.get("canvas_width")
            ch = rec.get("canvas_height")
            if not isinstance(cw, (int, float)) or not isinstance(ch, (int, float)) or cw <= 0 or ch <= 0:
                continue
            if rec.get("orientation") and "portrait" not in str(rec.get("orientation")):
                continue
            valid_pts: list[list[float | int]] = []
            t0: int | None = None
            ok = True
            for pt in points:
                if not isinstance(pt, dict):
                    ok = False
                    break
                x = pt.get("x")
                y = pt.get("y")
                t = pt.get("t")
                if not isinstance(x, (int, float)) or not isinstance(y, (int, float)) or not isinstance(t, (int, float)):
                    ok = False
                    break
                if x < -0.1 or x > 1.1 or y < -0.1 or y > 1.1:
                    ok = False
                    break
                ti = int(t)
                if t0 is None:
                    t0 = ti
                # Compact representation: [x, y, dt_ms]
                valid_pts.append([round(float(x), 4), round(float(y), 4), max(0, ti - t0)])
            if not ok or len(valid_pts) < 6:
                continue
            seen_words.add(word_raw)
            selected.append(
                {
                    "id": rec.get("id"),
                    "word": word_raw,
                    "w": round(float(cw), 2),
                    "h": round(float(ch), 2),
                    "pts": valid_pts,
                }
            )
            if len(selected) >= limit:
                break

    if len(selected) < limit:
        raise RuntimeError(f"Only found {len(selected)} valid FUTO swipes in {src_jsonl} (need {limit})")

    buf = io.StringIO()
    for item in selected:
        buf.write(json.dumps(item, separators=(",", ":"), ensure_ascii=True) + "\n")
    write_deterministic_gzip(out_gz, buf.getvalue().encode("utf-8"))
    return len(selected), sha256_file(out_gz)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--src-dir", type=Path, default=Path("/tmp/tapwing-quality-src"))
    parser.add_argument("--out-dir", type=Path, default=Path("app/src/test/resources/quality"))
    parser.add_argument("--tatoeba-limit", type=int, default=2000)
    parser.add_argument("--futo-limit", type=int, default=300)
    args = parser.parse_args()

    de_bz2 = args.src_dir / "deu_sentences.tsv.bz2"
    en_bz2 = args.src_dir / "eng_sentences.tsv.bz2"
    futo_jsonl = args.src_dir / "futo_test_head.jsonl"

    de_out = args.out_dir / "tatoeba_de_2000.tsv.gz"
    en_out = args.out_dir / "tatoeba_en_2000.tsv.gz"
    futo_out = args.out_dir / "futo_swipe_en_300.jsonl.gz"

    de_n, de_sha = extract_tatoeba(de_bz2, de_out, limit=args.tatoeba_limit)
    en_n, en_sha = extract_tatoeba(en_bz2, en_out, limit=args.tatoeba_limit)
    futo_n, futo_sha = extract_futo_swipes(futo_jsonl, futo_out, limit=args.futo_limit)

    print(f"DE Tatoeba: {de_n} sentences, {os.path.getsize(de_out)} bytes, sha256={de_sha}")
    print(f"EN Tatoeba: {en_n} sentences, {os.path.getsize(en_out)} bytes, sha256={en_sha}")
    print(f"EN FUTO:    {futo_n} swipes, {os.path.getsize(futo_out)} bytes, sha256={futo_sha}")
    print(f"Input DE sha256={sha256_file(de_bz2)}")
    print(f"Input EN sha256={sha256_file(en_bz2)}")


if __name__ == "__main__":
    main()
