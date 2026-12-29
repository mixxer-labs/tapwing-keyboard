#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Verify per-flavor network destinations and FOSS freedom (no proprietary SDKs/hosts)."""

from __future__ import annotations

import argparse
import re
import sys
import xml.etree.ElementTree as ET
import zipfile
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import urlparse

ROOT_DIR = Path(__file__).resolve().parent.parent

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
TOOLS_NS = "{http://schemas.android.com/tools}"

URL_RE = re.compile(r"""(?:https?|wss?)://[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%-]+""")

# Files allowed to perform programmatic network I/O (play flavor only, gated by
# DistributionCapabilities and explicit per-provider CloudConsent).
PROGRAMMATIC_NETWORK_FILES: frozenset[str] = frozenset(
    {
        "CloudAiClient.kt",
        "CloudAiModelsAndPrompts.kt",
        "CloudDictation.kt",
        "CloudModelDirectory.kt",
        "GeminiLiveDictation.kt",
        "LocalModelCatalog.kt",
        "LocalModelManager.kt",
        "OfflineDictionaryPackManager.kt",
    }
)

# Exhaustive host allowlist for programmatic network requests in the `play` flavor.
# Every cloud AI/STT host requires explicit per-provider CloudConsent; every model/
# dictionary download host is pinned by commit/SHA-256 and exactSizeBytes.
ALLOWED_PLAY_PROGRAMMATIC_HOSTS: frozenset[str] = frozenset(
    {
        "api.groq.com",
        "api.openai.com",
        "api.x.ai",
        "generativelanguage.googleapis.com",
        "openrouter.ai",
        "github.com",
        "huggingface.co",
        "raw.githubusercontent.com",
    }
)

# Documentation, license, and privacy-policy links opened only in the user's browser.
ALLOWED_EXTERNAL_BROWSER_HOSTS: frozenset[str] = frozenset(
    {
        "ai.google.dev",
        "aistudio.google.com",
        "bitwarden.com",
        "commons.apache.org",
        "console.groq.com",
        "console.x.ai",
        "creativecommons.org",
        "developer.android.com",
        "developers.google.com",
        "developers.openai.com",
        "docs.x.ai",
        "groq.com",
        "k2-fsa.github.io",
        "openai.com",
        "platform.openai.com",
        "square.github.io",
        "tapwing.pages.dev",
        "www.apache.org",
        "www.nvidia.com",
        "x.ai",
    }
)

FORBIDDEN_HOST_SUBSTRINGS: tuple[str, ...] = (
    "workers.dev",
    "google-analytics.com",
    "analytics.google.com",
    "firebase",
    "crashlytics",
    "sentry.io",
    "amplitude.com",
    "mixpanel.com",
    "segment.io",
    "adjust.com",
    "appsflyer.com",
)

PROPRIETARY_IMPORT_PREFIXES: tuple[str, ...] = (
    "com.google.mlkit",
    "com.google.android.gms",
    "com.google.firebase",
    "com.google.android.play",
    "com.google.android.apps.aicore",
)

PROPRIETARY_GRADLE_MARKERS: tuple[str, ...] = (
    "play-services",
    "play.services",
    "com.google.mlkit",
    "mlkit.",
    "com.google.firebase",
    "firebase",
    "com.google.android.play",
)

PROPRIETARY_SO_PATTERNS: tuple[str, ...] = (
    "libmlkit",
    "libdigitalink",
    "libbarhopper",
    "libvision",
    "libgms",
    "libfirebase",
    "libaicore",
    "libface_detector",
)


@dataclass(frozen=True)
class AuditReport:
    play_programmatic_hosts: tuple[str, ...]
    browser_link_hosts: tuple[str, ...]
    foss_programmatic_hosts: tuple[str, ...]
    errors: tuple[str, ...]


def extract_hosts_from_tree(src_dir: Path) -> tuple[dict[str, set[str]], dict[str, set[str]]]:
    """Return (programmatic_hosts, browser_hosts), each mapping hostname -> file names."""
    programmatic: dict[str, set[str]] = {}
    browser: dict[str, set[str]] = {}
    if not src_dir.is_dir():
        return programmatic, browser
    for kt_file in sorted(src_dir.rglob("*.kt")):
        is_prog_file = kt_file.name in PROGRAMMATIC_NETWORK_FILES
        for line in kt_file.read_text(encoding="utf-8").splitlines():
            for match in URL_RE.finditer(line):
                raw = match.group(0).rstrip(".,);\"'")
                if "$" in raw.split("/")[2]:
                    # Template host such as https://${url.host}/ (user-configured custom endpoint)
                    continue
                host = (urlparse(raw).hostname or "").lower()
                if not host or host in {"...", "localhost", "127.0.0.1"}:
                    continue
                # In LocalModelCatalog.kt, licenseUrl and repoUrl are browser-only links;
                # only downloadUrl is contacted programmatically.
                is_metadata_link = kt_file.name == "LocalModelCatalog.kt" and (
                    "licenseUrl" in line or "repoUrl" in line
                )
                target = programmatic if (is_prog_file and not is_metadata_link) else browser
                target.setdefault(host, set()).add(kt_file.name)
    return programmatic, browser


def audit_source_hosts(root: Path) -> tuple[set[str], set[str], list[str]]:
    errors: list[str] = []
    main_prog, main_browser = extract_hosts_from_tree(root / "app/src/main/java")
    play_prog, play_browser = extract_hosts_from_tree(root / "app/src/play/java")
    foss_prog, foss_browser = extract_hosts_from_tree(root / "app/src/foss/java")

    if foss_prog or foss_browser:
        errors.append(
            f"[foss] Unexpected URL host(s) in app/src/foss/java: "
            f"{sorted(set(foss_prog) | set(foss_browser))}"
        )

    combined_prog: dict[str, set[str]] = {}
    for mapping in (main_prog, play_prog):
        for host, files in mapping.items():
            combined_prog.setdefault(host, set()).update(files)

    combined_browser: dict[str, set[str]] = {}
    for mapping in (main_browser, play_browser):
        for host, files in mapping.items():
            combined_browser.setdefault(host, set()).update(files)

    for host, files in sorted(combined_prog.items()):
        for bad in FORBIDDEN_HOST_SUBSTRINGS:
            if bad in host:
                errors.append(
                    f"[network] Forbidden telemetry/proxy host '{host}' in {sorted(files)}"
                )
        if host not in ALLOWED_PLAY_PROGRAMMATIC_HOSTS:
            errors.append(
                f"[play] Unallowlisted programmatic network host '{host}' in {sorted(files)}"
            )

    for host, files in sorted(combined_browser.items()):
        for bad in FORBIDDEN_HOST_SUBSTRINGS:
            if bad in host:
                errors.append(
                    f"[network] Forbidden telemetry/proxy host '{host}' in {sorted(files)}"
                )
        if host not in ALLOWED_EXTERNAL_BROWSER_HOSTS and host not in ALLOWED_PLAY_PROGRAMMATIC_HOSTS:
            errors.append(
                f"[links] Unallowlisted external host '{host}' in {sorted(files)}"
            )

    return set(combined_prog), set(combined_browser), errors


def audit_foss_sources_and_manifest(root: Path) -> list[str]:
    errors: list[str] = []

    # 1. Foss manifest must explicitly remove INTERNET and ACCESS_NETWORK_STATE.
    foss_manifest = root / "app/src/foss/AndroidManifest.xml"
    if not foss_manifest.is_file():
        errors.append(f"[foss] Missing manifest: {foss_manifest}")
    else:
        tree = ET.parse(foss_manifest).getroot()
        removed_perms: set[str] = set()
        for elem in tree.findall("uses-permission"):
            name = elem.attrib.get(f"{ANDROID_NS}name", "")
            node_action = elem.attrib.get(f"{TOOLS_NS}node", "")
            if node_action == "remove":
                removed_perms.add(name)
            elif name in {"android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"}:
                errors.append(f"[foss] Manifest declares forbidden network permission: {name}")
        for required_remove in (
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
        ):
            if required_remove not in removed_perms:
                errors.append(
                    f"[foss] Manifest must remove {required_remove} with tools:node=\"remove\""
                )

    # 2. Foss DistributionCapabilities must disable cloud, downloads, and ML Kit.
    caps_file = root / "app/src/foss/java/com/tapwing/keyboard/ai/DistributionCapabilities.kt"
    if not caps_file.is_file():
        errors.append(f"[foss] Missing {caps_file}")
    else:
        caps_text = caps_file.read_text(encoding="utf-8")
        for flag in (
            "const val CLOUD_ENABLED: Boolean = false",
            "const val IN_APP_DOWNLOADS_ENABLED: Boolean = false",
            "const val INCLUDES_GOOGLE_ML_KIT: Boolean = false",
        ):
            if flag not in caps_text:
                errors.append(f"[foss] DistributionCapabilities.kt missing '{flag}'")

    # 3. Foss Kotlin sources must have zero proprietary imports or HTTP/WebSocket clients.
    foss_java = root / "app/src/foss/java"
    if foss_java.is_dir():
        for kt_file in sorted(foss_java.rglob("*.kt")):
            text = kt_file.read_text(encoding="utf-8")
            for line_no, line in enumerate(text.splitlines(), start=1):
                stripped = line.strip()
                if stripped.startswith("//") or stripped.startswith("*"):
                    continue
                if stripped.startswith("import "):
                    for prefix in PROPRIETARY_IMPORT_PREFIXES:
                        if prefix in stripped:
                            errors.append(
                                f"[foss] Proprietary import in {kt_file.name}:{line_no}: {stripped}"
                            )
                for client_token in ("OkHttpClient", "HttpURLConnection", "WebSocket"):
                    if client_token in stripped:
                        errors.append(
                            f"[foss] Network client token '{client_token}' in {kt_file.name}:{line_no}"
                        )

    return errors


def audit_gradle_dependencies(root: Path) -> list[str]:
    """Verify app/build.gradle.kts scopes all proprietary dependencies to playImplementation."""
    errors: list[str] = []
    gradle_file = root / "app/build.gradle.kts"
    if not gradle_file.is_file():
        return [f"[gradle] Missing {gradle_file}"]

    lines = gradle_file.read_text(encoding="utf-8").splitlines()
    for idx, raw_line in enumerate(lines, start=1):
        line = raw_line.strip()
        if not line or line.startswith("//") or line.startswith("/*") or line.startswith("*"):
            continue
        lower = line.lower()
        # Only inspect non-play dependency declarations.
        if re.match(r"""^(implementation|api|runtimeonly|"fossimplementation"|fossimplementation)\s*\(""", lower):
            for marker in PROPRIETARY_GRADLE_MARKERS:
                if marker in lower:
                    errors.append(
                        f"[gradle] Proprietary dependency not scoped to playImplementation "
                        f"(app/build.gradle.kts:{idx}): {line}"
                    )
                    break
    return errors


def audit_foss_aab(aab_path: Path) -> list[str]:
    """Verify a built fossRelease AAB contains zero proprietary native libs or ML Kit metadata."""
    errors: list[str] = []
    if not aab_path.is_file():
        return [f"[foss-aab] File not found: {aab_path}"]
    with zipfile.ZipFile(aab_path) as zf:
        for name in sorted(zf.namelist()):
            lower = name.lower()
            if lower.endswith(".so"):
                base = Path(lower).name
                for pattern in PROPRIETARY_SO_PATTERNS:
                    if pattern in base:
                        errors.append(f"[foss-aab] Proprietary native library found: {name}")
            if "mlkit" in lower or "firebase" in lower:
                errors.append(f"[foss-aab] Unexpected proprietary entry in foss AAB: {name}")
    return errors


def run_audit(root: Path = ROOT_DIR, foss_aab: Path | None = None) -> AuditReport:
    programmatic_hosts, browser_hosts, host_errors = audit_source_hosts(root)
    errors = list(host_errors)
    errors.extend(audit_foss_sources_and_manifest(root))
    errors.extend(audit_gradle_dependencies(root))
    if foss_aab is not None:
        errors.extend(audit_foss_aab(foss_aab))
    return AuditReport(
        play_programmatic_hosts=tuple(sorted(programmatic_hosts)),
        browser_link_hosts=tuple(sorted(browser_hosts)),
        foss_programmatic_hosts=(),
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--root",
        type=Path,
        default=ROOT_DIR,
        help="Repository root directory (defaults to parent of scripts/).",
    )
    parser.add_argument(
        "--foss-aab",
        type=Path,
        default=None,
        help="Optional path to built app-foss-release.aab for binary proprietary-SDK check.",
    )
    args = parser.parse_args(argv)
    report = run_audit(root=args.root, foss_aab=args.foss_aab)

    print(
        f"[play] programmatic network hosts ({len(report.play_programmatic_hosts)}): "
        f"{list(report.play_programmatic_hosts)}"
    )
    print(
        f"[play/foss] external browser-only hosts ({len(report.browser_link_hosts)}): "
        f"{list(report.browser_link_hosts)}"
    )
    print(
        f"[foss] programmatic network hosts ({len(report.foss_programmatic_hosts)}): "
        f"{list(report.foss_programmatic_hosts)}"
    )
    if args.foss_aab is not None:
        print(f"[foss-aab] scanned {args.foss_aab}")

    if report.errors:
        for err in report.errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1

    print("OK: Per-flavor network destination allowlist and FOSS freedom audit passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
