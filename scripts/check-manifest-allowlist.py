#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Verify merged AndroidManifest permissions and exported components per flavor (A15)."""

from __future__ import annotations

import argparse
import sys
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
COMPONENT_TAGS = ("activity", "activity-alias", "service", "receiver", "provider")


@dataclass(frozen=True)
class FlavorPolicy:
    allowed_permissions: frozenset[str]
    forbidden_permissions: frozenset[str]
    allowed_exported_components: frozenset[tuple[str, str]]


POLICIES: dict[str, FlavorPolicy] = {
    "play": FlavorPolicy(
        allowed_permissions=frozenset(
            {
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.FOREGROUND_SERVICE",
                "android.permission.INTERNET",
                "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.RECORD_AUDIO",
                "android.permission.VIBRATE",
                "android.permission.WAKE_LOCK",
                "com.google.android.apps.aicore.service.BIND_SERVICE",
                "com.tapwing.keyboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            }
        ),
        forbidden_permissions=frozenset(
            {
                "android.permission.CAMERA",
                "android.permission.READ_EXTERNAL_STORAGE",
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.WRITE_EXTERNAL_STORAGE",
            }
        ),
        allowed_exported_components=frozenset(
            {
                ("activity", "com.tapwing.keyboard.settings.SettingsActivity"),
                ("activity", "com.tapwing.keyboard.voice.TapwingVoiceRecognitionActivity"),
                ("receiver", "androidx.profileinstaller.ProfileInstallReceiver"),
                ("receiver", "androidx.work.impl.diagnostics.DiagnosticsReceiver"),
                ("service", "androidx.work.impl.background.systemjob.SystemJobService"),
                ("service", "com.tapwing.keyboard.ime.TapwingInputMethodService"),
                ("service", "com.tapwing.keyboard.voice.TapwingRecognitionService"),
                ("service", "com.tapwing.keyboard.voice.TapwingVoiceInputMethodService"),
            }
        ),
    ),
    "foss": FlavorPolicy(
        allowed_permissions=frozenset(
            {
                "android.permission.RECORD_AUDIO",
                "android.permission.VIBRATE",
                "com.tapwing.keyboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            }
        ),
        forbidden_permissions=frozenset(
            {
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.CAMERA",
                "android.permission.READ_EXTERNAL_STORAGE",
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.WRITE_EXTERNAL_STORAGE",
                "com.google.android.apps.aicore.service.BIND_SERVICE",
                "com.google.android.c2dm.permission.RECEIVE",
                "com.google.android.gms.permission.AD_ID",
            }
        ),
        allowed_exported_components=frozenset(
            {
                ("activity", "com.tapwing.keyboard.settings.SettingsActivity"),
                ("activity", "com.tapwing.keyboard.voice.TapwingVoiceRecognitionActivity"),
                ("receiver", "androidx.profileinstaller.ProfileInstallReceiver"),
                ("service", "com.tapwing.keyboard.ime.TapwingInputMethodService"),
                ("service", "com.tapwing.keyboard.voice.TapwingRecognitionService"),
                ("service", "com.tapwing.keyboard.voice.TapwingVoiceInputMethodService"),
            }
        ),
    ),
}


def inspect_manifest(manifest_path: Path) -> tuple[set[str], set[tuple[str, str]]]:
    root = ET.parse(manifest_path).getroot()
    permissions = {
        name
        for tag in ("uses-permission", "uses-permission-sdk-23")
        for elem in root.findall(tag)
        if (name := elem.attrib.get(f"{ANDROID_NS}name", ""))
    }
    exported: set[tuple[str, str]] = set()
    app = root.find("application")
    if app is not None:
        for tag in COMPONENT_TAGS:
            for elem in app.findall(tag):
                if elem.attrib.get(f"{ANDROID_NS}exported") == "true":
                    name = elem.attrib.get(f"{ANDROID_NS}name", "")
                    exported.add((tag, name))
    return permissions, exported


def validate_manifest(flavor: str, manifest_path: Path) -> list[str]:
    if flavor not in POLICIES:
        return [f"Unknown flavor '{flavor}' (expected one of {sorted(POLICIES)})"]
    policy = POLICIES[flavor]
    permissions, exported = inspect_manifest(manifest_path)

    errors: list[str] = []
    forbidden_found = sorted(permissions & policy.forbidden_permissions)
    unexpected_perms = sorted(permissions - policy.allowed_permissions)
    unexpected_exports = sorted(exported - policy.allowed_exported_components)

    print(
        f"[{flavor}] {manifest_path}: "
        f"{len(permissions)} permissions, {len(exported)} exported components"
    )
    print(f"  permissions: {sorted(permissions)}")
    print(f"  exported: {sorted(f'{t}:{n}' for t, n in exported)}")

    if forbidden_found:
        errors.append(f"[{flavor}] Forbidden permission(s): {forbidden_found}")
    if unexpected_perms:
        errors.append(f"[{flavor}] Unexpected permission(s): {unexpected_perms}")
    if unexpected_exports:
        errors.append(
            f"[{flavor}] Unexpected exported component(s): "
            f"{[f'{t}:{n}' for t, n in unexpected_exports]}"
        )
    return errors


def parse_args(argv: list[str]) -> list[tuple[str, Path]]:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--flavor",
        nargs=2,
        action="append",
        metavar=("FLAVOR", "MANIFEST_PATH"),
        required=True,
        help="Validate a merged AndroidManifest.xml for the given flavor (play or foss).",
    )
    args = parser.parse_args(argv)
    return [(flavor.strip().lower(), Path(path)) for flavor, path in args.flavor]


def main(argv: list[str] | None = None) -> int:
    entries = parse_args(sys.argv[1:] if argv is None else argv)
    all_errors: list[str] = []
    for flavor, manifest_path in entries:
        if not manifest_path.is_file():
            all_errors.append(f"[{flavor}] Manifest file not found: {manifest_path}")
            continue
        all_errors.extend(validate_manifest(flavor, manifest_path))
    if all_errors:
        for err in all_errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1
    print("OK: All checked flavor manifests match permission and exported-component allowlists.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
