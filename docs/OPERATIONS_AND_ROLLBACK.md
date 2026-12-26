# Operations, Diagnostics & Rollback Runbook (A20)

**Stand:** `2026-12-26` · Applies to `com.tapwing.keyboard` (`applicationId = com.tapwing.keyboard`)

## 1. Zero-PII Diagnostic Principles

Tapwing runs **no** advertising SDKs, **no** third-party behavioral analytics, and **no** background crash-telemetry uploads.
When a user explicitly inspects or shares a diagnostic report, [`ZeroPiiDiagnosticReport.kt`](../app/src/main/java/com/tapwing/keyboard/data/ZeroPiiDiagnosticReport.kt) enforces strict allowlisting:
- **Allowed fields only:** `app_version`, `version_code`, `abi`, `android_api`, `ram_gb`, `thermal_status`, `power_save_mode`, `locale`, `voice_engine`, `voice_tier`, `ai_provider`, `inline_autofill`, and catalog `installed_models`.
- **Forbidden (never read or rendered):** typed text, clipboard contents, screenshots, voice audio, API keys, personal profile data, file paths, or secret-shaped tokens (`sanitizeCode` collapses whitespace, slashes, and secret markers to `"unknown"`).

## 2. Release Monitoring (Google Play Console / Android Vitals)

After any staged rollout (recommended: **Internal → Alpha → Beta → 10% → 50% → 100%**), monitor:
1. **Crash rate & ANR rate** in Android Vitals (both main IME process and `:ai` process).
2. **Startup / R8 regressions** (`ClassNotFoundException`, `LinkageError`, native `.so` load failures on 16-KB devices).
3. **User feedback** on core typing, haptic feedback (A21), dictation fallback honesty (A01), and backup/restore (A02/A03).

## 3. Immediate Rollout-Halt Triggers

**Stop rollout immediately** if any single confirmed report shows:
- Data loss (dictionary, snippets, settings, or pinned clips wiped unexpectedly).
- Cross-editor commit (text inserted into the wrong input field or after editor switch/cancel).
- Privacy breach (audio, surrounding text, or vocabulary sent without explicit consent, or persisted from password/OTP/incognito/`IME_FLAG_NO_PERSONALIZED_LEARNING` fields).
- Misleading backup success (failed mandatory write reported as succeeded).
- Reproducible crash/ANR on startup or normal typing.

## 4. Rollback & Forward-Fix Procedure

Google Play **does not allow downgrading** already-installed users to an equal or lower `versionCode`. Therefore:
1. **Halt the staged rollout** in Google Play Console immediately (protects users who have not updated yet).
2. **Keep GitHub Release draft/tag clean** — do not overwrite published release assets or force-push tags (enforced by `play-store-release.yml`, A04).
3. **Ship a targeted forward-fix** on a new branch from the release tag:
   - Bump `versionCode` (+1) and patch `versionName` via a regular PR.
   - Add regression test reproducing the defect.
   - Pass full CI, dual-flavor manifest allowlist (`check-manifest-allowlist.py`), 16-KB ELF check, and `release-smoke.yml`.
   - Run `play-store-release.yml` with `dry_run = true`, verify the *Release Evidence Summary*, then publish to the affected track with explicit owner approval.
