#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Static contract checks for .github/workflows/play-store-release.yml (A04)."""

from __future__ import annotations

import re
import unittest
from pathlib import Path

WORKFLOW_PATH = Path(__file__).resolve().parent.parent / ".github/workflows/play-store-release.yml"


class PlayReleaseWorkflowTest(unittest.TestCase):
    def setUp(self) -> None:
        self.text = WORKFLOW_PATH.read_text(encoding="utf-8")

    def test_concurrency_serializes_releases_without_cancelling(self) -> None:
        self.assertRegex(
            self.text,
            r"(?ms)^concurrency:\s*\n\s+group:\s*play-store-release-com\.tapwing\.keyboard\s*\n\s+cancel-in-progress:\s*false\b",
        )

    def test_least_privilege_and_no_actions_write(self) -> None:
        non_comment = "\n".join(
            line for line in self.text.splitlines() if not line.lstrip().startswith("#")
        )
        self.assertNotIn("actions: write", non_comment)
        self.assertRegex(self.text, r"(?ms)^permissions:\s*\n\s+contents:\s*read\b")

    def test_no_force_push_or_clobber_overwrites(self) -> None:
        self.assertNotRegex(self.text, r"\bgit\s+push\s+(-f|--force)\b")
        self.assertNotIn("--clobber", self.text)

    def test_dry_run_input_and_publish_guards_exist(self) -> None:
        self.assertRegex(self.text, r"(?m)^\s+dry_run:\s*$")
        self.assertEqual(self.text.count("if: ${{ !inputs.dry_run }}"), 3)

    def test_conflict_verification_and_evidence_summary_exist(self) -> None:
        self.assertIn("Verify tag and GitHub release identity (fail on conflict)", self.text)
        self.assertIn("git ls-remote --tags origin", self.text)
        self.assertIn("Write Release Evidence Summary", self.text)
        self.assertIn("GITHUB_STEP_SUMMARY", self.text)

    def test_all_five_signing_and_play_secrets_preserved(self) -> None:
        for secret in (
            "SIGNING_KEYSTORE_BASE64",
            "SIGNING_KEY_ALIAS",
            "SIGNING_STORE_PASSWORD",
            "SIGNING_KEY_PASSWORD",
            "PLAY_SERVICE_ACCOUNT_JSON",
        ):
            self.assertIn(f"secrets.{secret}", self.text)


if __name__ == "__main__":
    unittest.main()
