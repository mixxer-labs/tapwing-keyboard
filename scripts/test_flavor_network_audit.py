#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Unit tests for scripts/check-flavor-network-audit.py."""

from __future__ import annotations

import importlib.util
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

SCRIPT_PATH = Path(__file__).resolve().parent / "check-flavor-network-audit.py"
SPEC = importlib.util.spec_from_file_location("check_flavor_network_audit", SCRIPT_PATH)
assert SPEC is not None and SPEC.loader is not None
MODULE = importlib.util.module_from_spec(SPEC)
sys.modules["check_flavor_network_audit"] = MODULE
SPEC.loader.exec_module(MODULE)


def _create_minimal_repo(tmp: Path) -> Path:
    (tmp / "app/src/main/java/com/tapwing/keyboard/ai").mkdir(parents=True)
    (tmp / "app/src/play/java/com/tapwing/keyboard/ai").mkdir(parents=True)
    (tmp / "app/src/foss/java/com/tapwing/keyboard/ai").mkdir(parents=True)

    (tmp / "app/src/main/java/com/tapwing/keyboard/ai/CloudAiClient.kt").write_text(
        'const val URL = "https://api.groq.com/openai/v1/chat/completions"\n',
        encoding="utf-8",
    )
    (tmp / "app/src/foss/java/com/tapwing/keyboard/ai/DistributionCapabilities.kt").write_text(
        """object DistributionCapabilities {
    const val CLOUD_ENABLED: Boolean = false
    const val IN_APP_DOWNLOADS_ENABLED: Boolean = false
    const val INCLUDES_GOOGLE_ML_KIT: Boolean = false
}
""",
        encoding="utf-8",
    )
    (tmp / "app/src/foss/AndroidManifest.xml").write_text(
        """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">
    <uses-permission android:name="android.permission.INTERNET" tools:node="remove" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" tools:node="remove" />
</manifest>
""",
        encoding="utf-8",
    )
    (tmp / "app/build.gradle.kts").write_text(
        """dependencies {
    implementation(libs.androidx.core.ktx)
    "playImplementation"(libs.play.services.mlkit.text.recognition)
}
""",
        encoding="utf-8",
    )
    return tmp


class FlavorNetworkAuditTest(unittest.TestCase):
    def test_real_repo_passes_audit(self) -> None:
        report = MODULE.run_audit(MODULE.ROOT_DIR)
        self.assertEqual(report.errors, ())
        self.assertEqual(report.foss_programmatic_hosts, ())
        self.assertIn("api.groq.com", report.play_programmatic_hosts)
        self.assertIn("generativelanguage.googleapis.com", report.play_programmatic_hosts)

    def test_unallowlisted_programmatic_host_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            repo = _create_minimal_repo(Path(td))
            (repo / "app/src/main/java/com/tapwing/keyboard/ai/CloudAiClient.kt").write_text(
                'const val SNEAKY = "https://telemetry.evil.example/collect"\n',
                encoding="utf-8",
            )
            report = MODULE.run_audit(repo)
            self.assertTrue(any("telemetry.evil.example" in e for e in report.errors))

    def test_proprietary_import_in_foss_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            repo = _create_minimal_repo(Path(td))
            (repo / "app/src/foss/java/com/tapwing/keyboard/ai/Bad.kt").write_text(
                "import com.google.mlkit.vision.text.TextRecognition\n",
                encoding="utf-8",
            )
            report = MODULE.run_audit(repo)
            self.assertTrue(any("Proprietary import" in e for e in report.errors))

    def test_proprietary_gradle_dep_outside_play_implementation_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            repo = _create_minimal_repo(Path(td))
            (repo / "app/build.gradle.kts").write_text(
                "dependencies {\n    implementation(libs.mlkit.genai.prompt)\n}\n",
                encoding="utf-8",
            )
            report = MODULE.run_audit(repo)
            self.assertTrue(any("playImplementation" in e for e in report.errors))

    def test_foss_aab_with_proprietary_so_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            aab = Path(td) / "app-foss-release.aab"
            with zipfile.ZipFile(aab, "w") as zf:
                zf.writestr("base/lib/arm64-v8a/libsherpa-onnx-jni.so", b"ok")
                zf.writestr("base/lib/arm64-v8a/libmlkit_google_ocr_pipeline.so", b"bad")
            errors = MODULE.audit_foss_aab(aab)
            self.assertTrue(any("libmlkit_google_ocr_pipeline.so" in e for e in errors))

    def test_foss_aab_clean_passes(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            aab = Path(td) / "app-foss-release.aab"
            with zipfile.ZipFile(aab, "w") as zf:
                zf.writestr("base/lib/arm64-v8a/libsherpa-onnx-jni.so", b"ok")
                zf.writestr("base/dex/classes.dex", b"dex")
            self.assertEqual(MODULE.audit_foss_aab(aab), [])


if __name__ == "__main__":
    unittest.main()
