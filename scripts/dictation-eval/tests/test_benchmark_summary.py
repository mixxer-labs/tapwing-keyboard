# SPDX-License-Identifier: GPL-3.0-or-later

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

EVAL_DIR = Path(__file__).resolve().parent.parent
if str(EVAL_DIR) not in sys.path:
    sys.path.insert(0, str(EVAL_DIR))

import benchmark_summary  # noqa: E402


class BenchmarkSummaryTest(unittest.TestCase):
    def test_parses_pinned_catalog_models(self) -> None:
        models = benchmark_summary.parse_catalog_models()
        self.assertGreaterEqual(len(models), 19)
        ids = {m["id"] for m in models}
        self.assertIn("sherpa-fastconformer-de-pc-int8", ids)
        self.assertIn("whisper-tiny-q5_1", ids)
        for m in models:
            self.assertGreater(m["exact_size_bytes"], 0, f"missing exactSizeBytes for {m['id']}")

    def test_inspects_in_repo_wav_fixtures(self) -> None:
        info = benchmark_summary.inspect_wav_fixtures()
        self.assertGreaterEqual(info["count"], 10)
        self.assertEqual(info["count"], info["valid_16k_mono_pcm"])
        self.assertGreater(info["total_duration_s"], 10.0)

    def test_rendered_table_marks_acoustic_engines_unmeasured(self) -> None:
        models = benchmark_summary.parse_catalog_models()
        fixtures = benchmark_summary.inspect_wav_fixtures()
        sample_eval = {
            "dictation_cases": 30,
            "edit_cases": 30,
            "injection_cases": 6,
            "entity_preservation_percent": 100,
            "self_correction_accuracy_percent": 100,
            "voice_edit_accuracy_percent": 100,
            "prompt_injection_block_percent": 100,
            "remaining_fillers_percent": 0,
            "hallucination_percent": 0,
            "p50_local_rules_latency_ms": 0.41,
        }
        md = benchmark_summary.render_comparison_markdown(models, fixtures, sample_eval, "sample.json")
        self.assertIn("sherpa-fastconformer-de-pc-int8", md)
        self.assertIn("android-on-device-speech", md)
        self.assertIn("cloud-stt-consented", md)
        self.assertIn("unmeasured", md)
        self.assertNotIn("fake", md.lower())

    def test_check_detects_drift_and_write_is_idempotent(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "engine_comparison.md"
            self.assertEqual(benchmark_summary.main(["--write", "--out", str(out)]), 0)
            self.assertEqual(benchmark_summary.main(["--check", "--out", str(out)]), 0)
            out.write_text(out.read_text(encoding="utf-8") + "\ndrift\n", encoding="utf-8")
            self.assertEqual(benchmark_summary.main(["--check", "--out", str(out)]), 1)


if __name__ == "__main__":
    unittest.main()
