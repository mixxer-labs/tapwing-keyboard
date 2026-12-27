#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Generate a deterministic CycloneDX-style JSON SBOM and model/native digest inventory (A19)."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import tomllib
import zipfile
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent


def parse_version_catalog(toml_path: Path) -> list[dict[str, str]]:
    data = tomllib.loads(toml_path.read_text(encoding="utf-8"))
    versions = {
        k: v if isinstance(v, str) else v.get("strictly") or v.get("require") or str(v)
        for k, v in data.get("versions", {}).items()
    }
    components: list[dict[str, str]] = []
    for alias, entry in sorted(data.get("libraries", {}).items()):
        if isinstance(entry, str):
            parts = entry.split(":")
            group_name = ":".join(parts[:2])
            version = parts[2] if len(parts) > 2 else "unknown"
        else:
            if "module" in entry:
                group_name = entry["module"]
            else:
                group_name = f"{entry.get('group', '')}:{entry.get('name', alias)}"
            if "version" in entry:
                v = entry["version"]
                version = v if isinstance(v, str) else v.get("ref", "unknown")
            elif "version.ref" in entry:
                version = versions.get(entry["version.ref"], entry["version.ref"])
            else:
                version = "unknown"
        components.append(
            {
                "type": "library",
                "name": group_name,
                "version": version,
                "alias": alias,
            }
        )
    return components


def parse_model_catalog(kt_path: Path) -> list[dict[str, object]]:
    text = kt_path.read_text(encoding="utf-8")
    models: list[dict[str, object]] = []
    pattern = re.compile(
        r'id\s*=\s*"([^"]+)".*?exactSizeBytes\s*=\s*([0-9_]+)L.*?sha256\s*=\s*"([0-9a-f]{64})".*?licenseName\s*=\s*"([^"]+)"',
        re.DOTALL,
    )
    for match in pattern.finditer(text):
        models.append(
            {
                "type": "machine-learning-model",
                "name": match.group(1),
                "exactSizeBytes": int(match.group(2).replace("_", "")),
                "sha256": match.group(3),
                "license": match.group(4),
            }
        )
    return sorted(models, key=lambda m: str(m["name"]))


def scan_aab_native_libs(aab_path: Path) -> list[dict[str, object]]:
    if not aab_path.is_file():
        return []
    libs: list[dict[str, object]] = []
    with zipfile.ZipFile(aab_path) as zf:
        for info in sorted(zf.infolist(), key=lambda i: i.filename):
            if info.filename.endswith(".so"):
                digest = hashlib.sha256(zf.read(info.filename)).hexdigest()
                libs.append(
                    {
                        "path": info.filename,
                        "sizeBytes": info.file_size,
                        "sha256": digest,
                    }
                )
    return libs


def build_sbom(root: Path = ROOT_DIR) -> dict[str, object]:
    version_props = (root / "version.properties").read_text(encoding="utf-8")
    ver_name = re.search(r"^versionName=(.+)$", version_props, re.MULTILINE)
    ver_code = re.search(r"^versionCode=(\d+)$", version_props, re.MULTILINE)
    libraries = parse_version_catalog(root / "gradle/libs.versions.toml")
    models = parse_model_catalog(
        root / "app/src/main/java/com/tapwing/keyboard/ai/LocalModelCatalog.kt"
    )
    play_aab = root / "app/build/outputs/bundle/playRelease/app-play-release.aab"
    foss_aab = root / "app/build/outputs/bundle/fossRelease/app-foss-release.aab"
    return {
        "bomFormat": "CycloneDX",
        "specVersion": "1.5",
        "metadata": {
            "component": {
                "type": "application",
                "name": "com.tapwing.keyboard",
                "version": ver_name.group(1).strip() if ver_name else "unknown",
                "versionCode": int(ver_code.group(1)) if ver_code else 0,
                "license": "GPL-3.0-or-later",
            }
        },
        "components": libraries,
        "models": models,
        "nativeLibraries": {
            "playRelease": scan_aab_native_libs(play_aab),
            "fossRelease": scan_aab_native_libs(foss_aab),
        },
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, help="Write JSON SBOM to the given path.")
    parser.add_argument(
        "--summary-only",
        action="store_true",
        help="Print summary counts without writing a file.",
    )
    args = parser.parse_args(argv)
    sbom = build_sbom(ROOT_DIR)
    native = sbom["nativeLibraries"]
    assert isinstance(native, dict)
    print(
        f"SBOM: {len(sbom['components'])} Gradle libraries, "
        f"{len(sbom['models'])} pinned models, "
        f"{len(native['playRelease'])} play .so libs, "
        f"{len(native['fossRelease'])} foss .so libs"
    )
    if args.output and not args.summary_only:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(sbom, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print(f"Wrote SBOM to {args.output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
