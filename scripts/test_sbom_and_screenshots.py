#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Unit tests for scripts/generate-sbom.py (A19) and scripts/check-screenshots-sync.sh (A22)."""

from __future__ import annotations

import importlib.util
import subprocess
import sys
import unittest
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
SBOM_SCRIPT = ROOT_DIR / "scripts/generate-sbom.py"
SPEC = importlib.util.spec_from_file_location("generate_sbom", SBOM_SCRIPT)
assert SPEC is not None and SPEC.loader is not None
SBOM_MOD = importlib.util.module_from_spec(SPEC)
sys.modules["generate_sbom"] = SBOM_MOD
SPEC.loader.exec_module(SBOM_MOD)


class SbomAndScreenshotsTest(unittest.TestCase):
    def test_sbom_contains_libraries_and_pinned_models(self) -> None:
        sbom = SBOM_MOD.build_sbom(ROOT_DIR)
        self.assertEqual(sbom["bomFormat"], "CycloneDX")
        self.assertTrue(len(sbom["components"]) > 0)
        self.assertTrue(len(sbom["models"]) > 0)
        for model in sbom["models"]:
            self.assertEqual(len(model["sha256"]), 64)
            self.assertGreater(model["exactSizeBytes"], 0)
            self.assertTrue(model["license"])

    def test_screenshots_sync_script_passes(self) -> None:
        proc = subprocess.run(
            ["bash", str(ROOT_DIR / "scripts/check-screenshots-sync.sh")],
            cwd=ROOT_DIR,
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)
        self.assertIn("OK: All 18 screenshot mirrors match", proc.stdout)


if __name__ == "__main__":
    unittest.main()
