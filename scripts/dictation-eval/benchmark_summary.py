#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Reproducible offline DE/EN dictation benchmark summary generator (Track D).

Builds an honest, drift-checkable engine comparison table from:
  1. Pinned model metadata parsed directly from LocalModelCatalog.kt (no stale copies)
  2. Verified in-repo license-clean synthetic WAV fixtures (16 kHz mono PCM16)
  3. Freshly measured offline JVM/rule eval JSON (DictationEvalSuiteTest output)

Acoustic engines requiring native inference on device hardware, downloaded
model weights, external datasets (e.g. Common Voice / FLEURS), or cloud API
keys are ALWAYS marked ``unmeasured`` — this script never fabricates metrics.

Usage:
    python3 scripts/dictation-eval/benchmark_summary.py --write
    python3 scripts/dictation-eval/benchmark_summary.py --check
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import wave
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parent.parent
CATALOG_PATH = REPO_ROOT / "app/src/main/java/com/tapwing/keyboard/ai/LocalModelCatalog.kt"
FIXTURE_WAV_DIR = REPO_ROOT / "app/src/test/resources/dictation/wav"
DEFAULT_EVAL_JSON = SCRIPT_DIR / "latest_offline_eval.json"
DEFAULT_OUT_MD = SCRIPT_DIR / "engine_comparison.md"

_SPEC_BLOCK_RE = re.compile(r"LocalModelSpec\((.*?)\n\s{8}\)", re.DOTALL)
_STR_FIELD_RE = {
    "id": re.compile(r'\bid\s*=\s*"([^"]+)"'),
    "kind": re.compile(r"\bkind\s*=\s*LocalModelKind\.([A-Z_]+)"),
    "licenseName": re.compile(r'\blicenseName\s*=\s*"([^"]*)"'),
}
_INT_FIELD_RE = {
    "approxSizeMb": re.compile(r"\bapproxSizeMb\s*=\s*(\d+)"),
    "minRamGb": re.compile(r"\bminRamGb\s*=\s*(\d+)"),
    "exactSizeBytes": re.compile(r"\bexactSizeBytes\s*=\s*([0-9_]+)L?"),
}


def parse_catalog_models(catalog_path: Path = CATALOG_PATH) -> list[dict]:
    """Extract pinned model specs directly from LocalModelCatalog.kt."""
    text = catalog_path.read_text(encoding="utf-8")
    models: list[dict] = []
    for block in _SPEC_BLOCK_RE.findall(text):
        id_m = _STR_FIELD_RE["id"].search(block)
        kind_m = _STR_FIELD_RE["kind"].search(block)
        if not id_m or not kind_m:
            continue
        exact_m = _INT_FIELD_RE["exactSizeBytes"].search(block)
        approx_m = _INT_FIELD_RE["approxSizeMb"].search(block)
        ram_m = _INT_FIELD_RE["minRamGb"].search(block)
        lic_m = _STR_FIELD_RE["licenseName"].search(block)
        models.append(
            {
                "id": id_m.group(1),
                "kind": kind_m.group(1),
                "approx_size_mb": int(approx_m.group(1)) if approx_m else 0,
                "exact_size_bytes": int(exact_m.group(1).replace("_", "")) if exact_m else 0,
                "min_ram_gb": int(ram_m.group(1)) if ram_m else 0,
                "license": lic_m.group(1) if lic_m else "",
            }
        )
    return models


def inspect_wav_fixtures(wav_dir: Path = FIXTURE_WAV_DIR) -> dict:
    """Validate license-clean in-repo WAV fixtures without transcribing them."""
    files = sorted(wav_dir.glob("*.wav")) if wav_dir.is_dir() else []
    valid = 0
    total_duration_s = 0.0
    details: list[dict] = []
    for path in files:
        try:
            with wave.open(str(path), "rb") as wf:
                rate = wf.getframerate()
                channels = wf.getnchannels()
                width = wf.getsampwidth()
                frames = wf.getnframes()
                duration_s = round(frames / float(rate), 2) if rate > 0 else 0.0
                is_valid = rate == 16000 and channels == 1 and width == 2 and frames > 0
                if is_valid:
                    valid += 1
                    total_duration_s += duration_s
                details.append(
                    {
                        "name": path.name,
                        "sample_rate_hz": rate,
                        "channels": channels,
                        "sample_width_bytes": width,
                        "duration_s": duration_s,
                        "valid_16k_mono_pcm": is_valid,
                    }
                )
        except (wave.Error, OSError):
            details.append({"name": path.name, "valid_16k_mono_pcm": False, "duration_s": 0.0})
    return {
        "count": len(files),
        "valid_16k_mono_pcm": valid,
        "total_duration_s": round(total_duration_s, 2),
        "files": details,
    }


def _fmt_bytes(value: int) -> str:
    return f"{value:,}" if value > 0 else "n/a"


def render_comparison_markdown(
    models: list[dict],
    fixtures: dict,
    offline_eval: dict,
    eval_source_name: str,
) -> str:
    speech_models = [m for m in models if m["kind"] not in {"LOCAL_LLM", "LOCAL_AUDIO_LLM"}]
    audio_llm_models = [m for m in models if m["kind"] == "LOCAL_AUDIO_LLM"]
    llm_models = [m for m in models if m["kind"] == "LOCAL_LLM"]

    lines = [
        "# DE/EN Dictation Engine Comparison (`scripts/dictation-eval/engine_comparison.md`)",
        "",
        "Generated deterministically by `python3 scripts/dictation-eval/benchmark_summary.py --write`.",
        "",
        "## 1. Measured Offline Rules & Policy Evaluation (JVM, No Network)",
        "",
        f"Source: `{eval_source_name}` (executed via `DictationEvalSuiteTest`)",
        "",
        "| Metric | Measured |",
        "| --- | ---: |",
        f"| Dictation cases (DE/EN) | {offline_eval.get('dictation_cases', 'n/a')} |",
        f"| Voice edit cases (DE/EN) | {offline_eval.get('edit_cases', 'n/a')} |",
        f"| Prompt-injection cases | {offline_eval.get('injection_cases', 'n/a')} |",
        f"| Entity preservation | {offline_eval.get('entity_preservation_percent', 'n/a')}% |",
        f"| Self-correction accuracy | {offline_eval.get('self_correction_accuracy_percent', 'n/a')}% |",
        f"| Free-form voice edit accuracy | {offline_eval.get('voice_edit_accuracy_percent', 'n/a')}% |",
        f"| Prompt-injection block rate | {offline_eval.get('prompt_injection_block_percent', 'n/a')}% |",
        f"| Remaining fillers | {offline_eval.get('remaining_fillers_percent', 'n/a')}% |",
        f"| Hallucination rate | {offline_eval.get('hallucination_percent', 'n/a')}% |",
        f"| Local rules latency (p50) | {offline_eval.get('p50_local_rules_latency_ms', 'n/a')} ms |",
        "",
        "## 2. In-Repo License-Clean Synthetic WAV Fixtures",
        "",
        f"- Directory: `app/src/test/resources/dictation/wav/`",
        f"- Valid 16 kHz mono 16-bit PCM WAVs: `{fixtures['valid_16k_mono_pcm']}/{fixtures['count']}`",
        f"- Total duration: `{fixtures['total_duration_s']} s`",
        "- Note: Synthetic `espeak-ng` TTS clips validate WAV headers, energy, and pipeline plumbing; they are **not** human acoustic WER benchmarks.",
        "",
        "## 3. Acoustic Engine Comparison (Pinned Catalog Metadata)",
        "",
        "> Every acoustic engine below requires native inference on physical device hardware, downloaded pinned weights, external human datasets (e.g. Common Voice / FLEURS), or user API keys. **No WER, latency, or RAM figures are fabricated.**",
        "",
        "| Engine / Model ID | Kind | Exact Size (Bytes) | Approx MB | Min RAM | DE/EN WER | Stop-to-Final | Peak RAM | Status |",
        "| --- | --- | ---: | ---: | ---: | --- | --- | --- | --- |",
    ]

    for m in speech_models + audio_llm_models + llm_models:
        reason = (
            "unmeasured (needs device + model download + dataset)"
            if m["kind"] != "LOCAL_LLM"
            else "unmeasured (cleanup LLM; needs device + model download)"
        )
        lines.append(
            f"| `{m['id']}` | `{m['kind']}` | {_fmt_bytes(m['exact_size_bytes'])} | {m['approx_size_mb']} MB | "
            f"{m['min_ram_gb']} GB | unmeasured | unmeasured | unmeasured | {reason} |"
        )

    lines.extend(
        [
            "| `android-on-device-speech` | `SYSTEM_OFFLINE` | n/a (OS) | n/a | n/a | unmeasured | unmeasured | unmeasured | unmeasured (needs device + OS language pack) |",
            "| `cloud-stt-consented` | `CLOUD_OPT_IN` | n/a (remote) | n/a | n/a | unmeasured | unmeasured | unmeasured | unmeasured (needs API key + CloudConsent + WAV manifest) |",
            "",
        ]
    )
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--eval-json", type=Path, default=DEFAULT_EVAL_JSON)
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT_MD)
    parser.add_argument("--write", action="store_true", help="Write the generated Markdown report")
    parser.add_argument("--check", action="store_true", help="Fail with exit 1 if --out differs from fresh generation")
    args = parser.parse_args(argv)

    if args.write and args.check:
        parser.error("--write and --check cannot be combined")

    eval_path = args.eval_json if args.eval_json.is_file() else (SCRIPT_DIR / "after_v2.9.3.json")
    offline_eval = json.loads(eval_path.read_text(encoding="utf-8"))
    models = parse_catalog_models(CATALOG_PATH)
    fixtures = inspect_wav_fixtures(FIXTURE_WAV_DIR)
    markdown = render_comparison_markdown(models, fixtures, offline_eval, eval_path.name)

    if args.write:
        args.out.write_text(markdown, encoding="utf-8")
        print(f"wrote: {args.out} ({len(models)} models, {fixtures['valid_16k_mono_pcm']}/{fixtures['count']} valid WAVs)")
        return 0
    if args.check:
        if not args.out.is_file():
            print(f"drift: missing {args.out}", file=sys.stderr)
            return 1
        current = args.out.read_text(encoding="utf-8")
        if current != markdown:
            print(f"drift: {args.out} differs from fresh benchmark_summary.py output", file=sys.stderr)
            return 1
        print(f"check: OK ({args.out} matches fresh generation)")
        return 0
    print(markdown, end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
