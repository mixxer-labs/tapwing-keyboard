#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Unit tests for scripts/check-manifest-allowlist.py (A15)."""

from __future__ import annotations

import importlib.util
import tempfile
import unittest
from pathlib import Path

SCRIPT_PATH = Path(__file__).resolve().parent / "check-manifest-allowlist.py"
SPEC = importlib.util.spec_from_file_location("check_manifest_allowlist", SCRIPT_PATH)
assert SPEC is not None and SPEC.loader is not None
MODULE = importlib.util.module_from_spec(SPEC)
import sys
sys.modules["check_manifest_allowlist"] = MODULE
SPEC.loader.exec_module(MODULE)


def _write_manifest(tmp: Path, name: str, perms: list[str], exported: list[tuple[str, str]]) -> Path:
    perm_xml = "\n".join(f'    <uses-permission android:name="{p}" />' for p in perms)
    comp_xml = "\n".join(
        f'        <{tag} android:name="{cname}" android:exported="true" />'
        for tag, cname in exported
    )
    path = tmp / name
    path.write_text(
        f"""<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
{perm_xml}
    <application>
{comp_xml}
    </application>
</manifest>
""",
        encoding="utf-8",
    )
    return path


class ManifestAllowlistTest(unittest.TestCase):
    def test_valid_play_and_foss_manifests_pass(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            tmp = Path(td)
            play = _write_manifest(
                tmp,
                "play.xml",
                sorted(MODULE.POLICIES["play"].allowed_permissions),
                sorted(MODULE.POLICIES["play"].allowed_exported_components),
            )
            foss = _write_manifest(
                tmp,
                "foss.xml",
                sorted(MODULE.POLICIES["foss"].allowed_permissions),
                sorted(MODULE.POLICIES["foss"].allowed_exported_components),
            )
            self.assertEqual(MODULE.validate_manifest("play", play), [])
            self.assertEqual(MODULE.validate_manifest("foss", foss), [])

    def test_internet_in_foss_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            foss = _write_manifest(
                Path(td),
                "foss-bad.xml",
                sorted(MODULE.POLICIES["foss"].allowed_permissions | {"android.permission.INTERNET"}),
                sorted(MODULE.POLICIES["foss"].allowed_exported_components),
            )
            errors = MODULE.validate_manifest("foss", foss)
            self.assertTrue(any("Forbidden" in e and "INTERNET" in e for e in errors))

    def test_unknown_permission_in_play_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            play = _write_manifest(
                Path(td),
                "play-bad.xml",
                sorted(MODULE.POLICIES["play"].allowed_permissions | {"android.permission.READ_CONTACTS"}),
                sorted(MODULE.POLICIES["play"].allowed_exported_components),
            )
            errors = MODULE.validate_manifest("play", play)
            self.assertTrue(any("Unexpected permission" in e and "READ_CONTACTS" in e for e in errors))

    def test_unexpected_exported_component_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            foss = _write_manifest(
                Path(td),
                "foss-export.xml",
                sorted(MODULE.POLICIES["foss"].allowed_permissions),
                sorted(MODULE.POLICIES["foss"].allowed_exported_components | {("receiver", "com.example.SneakyReceiver")}),
            )
            errors = MODULE.validate_manifest("foss", foss)
            self.assertTrue(any("Unexpected exported component" in e and "SneakyReceiver" in e for e in errors))


if __name__ == "__main__":
    unittest.main()
