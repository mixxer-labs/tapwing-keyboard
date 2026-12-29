#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Unit tests for scripts/score_blindtest.py."""

from __future__ import annotations

import importlib.util
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

SCRIPT_PATH = Path(__file__).resolve().parent / "score_blindtest.py"
SPEC = importlib.util.spec_from_file_location("score_blindtest", SCRIPT_PATH)
assert SPEC is not None and SPEC.loader is not None
MODULE = importlib.util.module_from_spec(SPEC)
sys.modules["score_blindtest"] = MODULE
SPEC.loader.exec_module(MODULE)


class ScoreBlindtestTest(unittest.TestCase):
    def test_word_edit_distance_and_tokenization(self) -> None:
        self.assertEqual(MODULE.tokenize("Hallo, Welt! Äpfel & Straße."), ["hallo", "welt", "äpfel", "straße"])
        self.assertEqual(MODULE.word_edit_distance(["a", "b", "c"], ["a", "b", "c"]), 0)
        self.assertEqual(MODULE.word_edit_distance(["a", "b", "c"], ["a", "x", "c"]), 1)
        self.assertEqual(MODULE.word_edit_distance(["a", "b"], ["a", "b", "c", "d"]), 2)
        self.assertEqual(MODULE.word_edit_distance(["a", "b", "c"], []), 3)

    def test_evaluates_wer_false_corrections_swipe_and_deduplicated_preferences(self) -> None:
        csv_content = """tester_id,keyboard_blind_id,actual_keyboard,task_type,lang,item_id,reference,hypothesis,false_corrections,swipe_hit_top1,preference_winner
T01,A,tapwing,typing,de,T01,"Wir treffen uns morgen.","Wir treffen uns morgen.",0,,tapwing
T01,B,gboard,typing,de,T01,"Wir treffen uns morgen.","Wir treffen und morgen.",1,,tapwing
T01,A,tapwing,swipe,en,S01,"meet tomorrow morning","meet tomorrow morning",0,1,tie
T01,B,gboard,swipe,en,S01,"meet tomorrow morning","meat tomorrow morning",0,0,tie
T02,A,gboard,dictation,de,D01,"Guten Morgen alle zusammen","Guten Morgen alle zusammen",0,,gboard
T02,B,tapwing,dictation,de,D01,"Guten Morgen alle zusammen","Guten Morgen alle",0,,gboard
"""
        with tempfile.TemporaryDirectory() as td:
            csv_path = Path(td) / "sample.csv"
            csv_path.write_text(csv_content, encoding="utf-8")
            rows = MODULE.load_rows([csv_path])
            summary = MODULE.evaluate_rows(rows)

            self.assertEqual(summary["tester_count"], 2)
            self.assertFalse(summary["meets_min_testers"])

            tapwing = summary["overall"]["tapwing"]
            gboard = summary["overall"]["gboard"]
            # tapwing: 4+3+4 = 11 ref words, 0+0+1 = 1 edit -> WER = 1/11
            self.assertEqual(tapwing["ref_words"], 11)
            self.assertEqual(tapwing["word_edits"], 1)
            self.assertAlmostEqual(tapwing["wer"], 1 / 11, places=6)
            self.assertEqual(tapwing["false_corrections"], 0)
            self.assertAlmostEqual(tapwing["swipe_top1_accuracy"], 1.0)

            # gboard: 11 ref words, 1+1+0 = 2 edits -> WER = 2/11, 1 false correction
            self.assertEqual(gboard["word_edits"], 2)
            self.assertAlmostEqual(gboard["wer"], 2 / 11, places=6)
            self.assertEqual(gboard["false_corrections"], 1)
            self.assertAlmostEqual(gboard["false_correction_rate"], 1 / 11, places=6)
            self.assertAlmostEqual(gboard["swipe_top1_accuracy"], 0.0)

            # Preferences deduplicated per (tester_id, task_type, item_id): 3 unique items
            self.assertEqual(summary["preferences"]["total_votes"], 3)
            self.assertEqual(summary["preferences"]["counts"], {"gboard": 1, "tapwing": 1, "tie": 1})

            # CLI JSON mode works cleanly
            buf = io.StringIO()
            with redirect_stdout(buf):
                rc = MODULE.main(["--json", str(csv_path)])
            self.assertEqual(rc, 0)
            parsed = json.loads(buf.getvalue())
            self.assertEqual(parsed["tester_count"], 2)

    def test_five_testers_flag_turns_true(self) -> None:
        rows = [
            MODULE.BlindtestRow(
                tester_id=f"T0{i}",
                keyboard_blind_id="A",
                actual_keyboard="tapwing",
                task_type="typing",
                lang="de",
                item_id="T01",
                reference="Hallo Welt",
                hypothesis="Hallo Welt",
                false_corrections=0,
                swipe_hit_top1=None,
                preference_winner="tapwing",
            )
            for i in range(1, 6)
        ]
        summary = MODULE.evaluate_rows(rows)
        self.assertEqual(summary["tester_count"], 5)
        self.assertTrue(summary["meets_min_testers"])
        md = MODULE.format_markdown(summary)
        self.assertNotIn("WARNING:", md)


if __name__ == "__main__":
    unittest.main()
