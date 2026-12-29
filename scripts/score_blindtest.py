#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Score Tapwing vs. Gboard human blindtest CSV logs (WER, false corrections, swipe, preference)."""

from __future__ import annotations

import argparse
import csv
import json
import re
import sys
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path

MIN_RECOMMENDED_TESTERS = 5
TOKEN_RE = re.compile(r"[^\W_]+(?:'[^\W_]+)?", re.UNICODE)


@dataclass(frozen=True)
class BlindtestRow:
    tester_id: str
    keyboard_blind_id: str
    actual_keyboard: str
    task_type: str
    lang: str
    item_id: str
    reference: str
    hypothesis: str
    false_corrections: int
    swipe_hit_top1: float | None
    preference_winner: str


def tokenize(text: str) -> list[str]:
    """Normalize and split text into lowercase word tokens for WER calculation."""
    return [m.group(0).lower() for m in TOKEN_RE.finditer(text)]


def word_edit_distance(ref: list[str], hyp: list[str]) -> int:
    """Compute Levenshtein edit distance at the word level."""
    if not ref:
        return len(hyp)
    if not hyp:
        return len(ref)
    prev = list(range(len(hyp) + 1))
    for i, r_tok in enumerate(ref, start=1):
        curr = [i] + [0] * len(hyp)
        for j, h_tok in enumerate(hyp, start=1):
            cost = 0 if r_tok == h_tok else 1
            curr[j] = min(
                prev[j] + 1,      # deletion
                curr[j - 1] + 1,  # insertion
                prev[j - 1] + cost,  # substitution
            )
        prev = curr
    return prev[-1]


def load_rows(paths: list[Path]) -> list[BlindtestRow]:
    rows: list[BlindtestRow] = []
    for path in paths:
        with path.open("r", encoding="utf-8", newline="") as fh:
            reader = csv.DictReader(fh)
            for raw in reader:
                kb = (raw.get("actual_keyboard") or "").strip().lower()
                if not kb:
                    continue
                fc_raw = (raw.get("false_corrections") or "0").strip()
                fc = int(fc_raw) if fc_raw else 0
                swipe_raw = (raw.get("swipe_hit_top1") or "").strip()
                swipe_hit = float(swipe_raw) if swipe_raw != "" else None
                rows.append(
                    BlindtestRow(
                        tester_id=(raw.get("tester_id") or "").strip(),
                        keyboard_blind_id=(raw.get("keyboard_blind_id") or "").strip().upper(),
                        actual_keyboard=kb,
                        task_type=(raw.get("task_type") or "typing").strip().lower(),
                        lang=(raw.get("lang") or "unknown").strip().lower(),
                        item_id=(raw.get("item_id") or "").strip(),
                        reference=(raw.get("reference") or "").strip(),
                        hypothesis=(raw.get("hypothesis") or "").strip(),
                        false_corrections=max(0, fc),
                        swipe_hit_top1=swipe_hit,
                        preference_winner=(raw.get("preference_winner") or "").strip().lower(),
                    )
                )
    return rows


def _empty_bucket() -> dict[str, float]:
    return {
        "items": 0,
        "ref_words": 0,
        "word_edits": 0,
        "false_corrections": 0,
        "swipe_items": 0,
        "swipe_hits": 0.0,
    }


def _finalize_bucket(bucket: dict[str, float]) -> dict[str, object]:
    ref_words = int(bucket["ref_words"])
    word_edits = int(bucket["word_edits"])
    fc = int(bucket["false_corrections"])
    swipe_items = int(bucket["swipe_items"])
    swipe_hits = float(bucket["swipe_hits"])
    return {
        "items": int(bucket["items"]),
        "ref_words": ref_words,
        "word_edits": word_edits,
        "wer": (word_edits / ref_words) if ref_words > 0 else 0.0,
        "false_corrections": fc,
        "false_correction_rate": (fc / ref_words) if ref_words > 0 else 0.0,
        "swipe_items": swipe_items,
        "swipe_top1_accuracy": (swipe_hits / swipe_items) if swipe_items > 0 else None,
    }


def evaluate_rows(rows: list[BlindtestRow]) -> dict[str, object]:
    testers = sorted({r.tester_id for r in rows if r.tester_id})
    keyboards = sorted({r.actual_keyboard for r in rows})

    overall: dict[str, dict[str, float]] = defaultdict(_empty_bucket)
    by_task: dict[str, dict[str, dict[str, float]]] = defaultdict(lambda: defaultdict(_empty_bucket))
    by_lang: dict[str, dict[str, dict[str, float]]] = defaultdict(lambda: defaultdict(_empty_bucket))

    # Deduplicate preference votes per (tester_id, task_type, item_id) so paired A/B rows
    # with the same preference_winner are counted once.
    pref_seen: set[tuple[str, str, str]] = set()
    preferences: dict[str, int] = defaultdict(int)

    for row in rows:
        ref_toks = tokenize(row.reference)
        hyp_toks = tokenize(row.hypothesis)
        edits = word_edit_distance(ref_toks, hyp_toks)
        n_ref = len(ref_toks)

        for bucket in (
            overall[row.actual_keyboard],
            by_task[row.task_type][row.actual_keyboard],
            by_lang[row.lang][row.actual_keyboard],
        ):
            bucket["items"] += 1
            bucket["ref_words"] += n_ref
            bucket["word_edits"] += edits
            bucket["false_corrections"] += row.false_corrections
            if row.task_type == "swipe" and row.swipe_hit_top1 is not None:
                bucket["swipe_items"] += 1
                bucket["swipe_hits"] += row.swipe_hit_top1

        if row.preference_winner:
            pref_key = (row.tester_id, row.task_type, row.item_id)
            if pref_key not in pref_seen:
                pref_seen.add(pref_key)
                preferences[row.preference_winner] += 1

    total_votes = sum(preferences.values())
    pref_summary = {
        "total_votes": total_votes,
        "counts": dict(sorted(preferences.items())),
        "shares": {
            k: (v / total_votes) if total_votes > 0 else 0.0
            for k, v in sorted(preferences.items())
        },
    }

    return {
        "tester_count": len(testers),
        "testers": testers,
        "meets_min_testers": len(testers) >= MIN_RECOMMENDED_TESTERS,
        "keyboards": keyboards,
        "overall": {kb: _finalize_bucket(overall[kb]) for kb in keyboards},
        "by_task": {
            task: {kb: _finalize_bucket(by_task[task][kb]) for kb in sorted(by_task[task])}
            for task in sorted(by_task)
        },
        "by_lang": {
            lang: {kb: _finalize_bucket(by_lang[lang][kb]) for kb in sorted(by_lang[lang])}
            for lang in sorted(by_lang)
        },
        "preferences": pref_summary,
    }


def format_markdown(summary: dict[str, object]) -> str:
    lines: list[str] = []
    tester_count = summary["tester_count"]
    lines.append(f"# Blindtest Evaluation Summary (n={tester_count} testers)")
    if not summary["meets_min_testers"]:
        lines.append(
            f"> WARNING: Only {tester_count} tester(s) recorded "
            f"(minimum recommended: {MIN_RECOMMENDED_TESTERS})."
        )
    lines.append("")
    lines.append("## Overall")
    lines.append("| Keyboard | Items | Ref Words | WER | False Corrections | FC Rate | Swipe Top-1 |")
    lines.append("| --- | ---: | ---: | ---: | ---: | ---: | ---: |")
    overall = summary["overall"]
    assert isinstance(overall, dict)
    for kb, stats in overall.items():
        swipe_str = (
            f"{stats['swipe_top1_accuracy'] * 100:.2f}%"
            if stats["swipe_top1_accuracy"] is not None
            else "—"
        )
        lines.append(
            f"| `{kb}` | {stats['items']} | {stats['ref_words']} | "
            f"{stats['wer'] * 100:.2f}% | {stats['false_corrections']} | "
            f"{stats['false_correction_rate'] * 100:.2f}% | {swipe_str} |"
        )

    by_task = summary["by_task"]
    assert isinstance(by_task, dict)
    if by_task:
        lines.append("")
        lines.append("## By Task")
        lines.append("| Task | Keyboard | Items | WER | FC Rate | Swipe Top-1 |")
        lines.append("| --- | --- | ---: | ---: | ---: | ---: |")
        for task, kb_map in by_task.items():
            for kb, stats in kb_map.items():
                swipe_str = (
                    f"{stats['swipe_top1_accuracy'] * 100:.2f}%"
                    if stats["swipe_top1_accuracy"] is not None
                    else "—"
                )
                lines.append(
                    f"| `{task}` | `{kb}` | {stats['items']} | "
                    f"{stats['wer'] * 100:.2f}% | {stats['false_correction_rate'] * 100:.2f}% | {swipe_str} |"
                )

    prefs = summary["preferences"]
    assert isinstance(prefs, dict)
    lines.append("")
    lines.append(f"## Human Preference ({prefs['total_votes']} deduplicated votes)")
    if prefs["total_votes"] == 0:
        lines.append("- No preference votes recorded.")
    else:
        for winner, count in prefs["counts"].items():
            share = prefs["shares"][winner] * 100
            lines.append(f"- `{winner}`: {count} ({share:.1f}%)")

    return "\n".join(lines) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv_files", nargs="+", type=Path, help="One or more blindtest CSV files.")
    parser.add_argument("--json", action="store_true", help="Output machine-readable JSON.")
    args = parser.parse_args(argv)

    missing = [str(p) for p in args.csv_files if not p.is_file()]
    if missing:
        print(f"ERROR: File(s) not found: {missing}", file=sys.stderr)
        return 1

    rows = load_rows(args.csv_files)
    summary = evaluate_rows(rows)
    if args.json:
        print(json.dumps(summary, indent=2, sort_keys=True))
    else:
        print(format_markdown(summary), end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
