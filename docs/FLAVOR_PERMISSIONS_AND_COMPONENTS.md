# Play vs. FOSS Flavor Permissions, Components & SDK Inventory (A15)

**Stand:** `2026-12-29` · Verified against merged Release manifests of `versionCode = 34` (`v2.12.1`) using [`scripts/check-manifest-allowlist.py`](../scripts/check-manifest-allowlist.py) and per-flavor network/FOSS audit (`scripts/check-flavor-network-audit.py`).

> **Important distinction:** A clean, network-permission-free `foss` build is **not** automatically F-Droid store approval. F-Droid has separate reproducible-build, prebuilt-binary, and metadata review criteria.

## 1. Merged `uses-permission` Inventory

| Permission | Play Release | FOSS Release | Origin | Purpose / Consent / Non-use |
| --- | :---: | :---: | --- | --- |
| `android.permission.RECORD_AUDIO` | Yes | Yes | `app/src/main/AndroidManifest.xml` | Runtime permission requested only on mic press or voice settings diagnostics. |
| `android.permission.VIBRATE` | Yes | Yes | `app/src/main/AndroidManifest.xml` | Normal permission used locally for optional keypress haptics. |
| `com.tapwing.keyboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Yes | Yes | AndroidX Core (signature-level) | Platform-internal protection for non-exported dynamic broadcast receivers. |
| `android.permission.INTERNET` | Yes | **Removed** | `app/src/play/AndroidManifest.xml` | Play only: user-initiated SHA-256-verified model/dictionary downloads and explicitly consented opt-in cloud AI/dictation. Explicitly stripped in `foss` via `tools:node="remove"`. |
| `android.permission.ACCESS_NETWORK_STATE` | Yes | **Removed** | Transitive (Play/WorkManager/ML Kit) | Used to check validated network availability before optional consented cloud requests. Explicitly stripped in `foss` via `tools:node="remove"`. |
| `android.permission.WAKE_LOCK` | Yes | No | Transitive (AndroidX WorkManager) | Inherited via WorkManager (pulled in by Play/ML Kit dependencies); not requested at runtime by Tapwing typing logic. |
| `android.permission.FOREGROUND_SERVICE` | Yes | No | Transitive (AndroidX WorkManager) | Inherited via WorkManager; Tapwing does not start a foreground service during normal typing. |
| `android.permission.RECEIVE_BOOT_COMPLETED` | Yes | No | Transitive (AndroidX WorkManager) | Inherited via WorkManager; Tapwing relies on Direct-Boot-aware IME startup, not boot receivers. |
| `com.google.android.apps.aicore.service.BIND_SERVICE` | Yes | No | Transitive (ML Kit GenAI / AICore) | Required only when binding to optional on-device system AI (Gemini Nano / AICore) if present on the device. |

**Explicitly absent in BOTH flavors:** `CAMERA`, `READ_MEDIA_IMAGES`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `READ_CONTACTS`, `ACCESS_FINE_LOCATION`, `AD_ID`.

## 2. Exported Components (`android:exported="true"`)

| Type | Component | Permission Guard | Play | FOSS | Purpose |
| --- | --- | --- | :---: | :---: | --- |
| `activity` | `com.tapwing.keyboard.settings.SettingsActivity` | — (LAUNCHER) | Yes | Yes | Main Tapwing settings & onboarding entry point. |
| `activity` | `com.tapwing.keyboard.voice.TapwingVoiceRecognitionActivity` | — (`ACTION_RECOGNIZE_SPEECH`) | Yes | Yes | Optional system-wide voice recognition sheet; uses `ExternalVoiceSessionRunner` (never recurses into system `SpeechRecognizer`). |
| `service` | `com.tapwing.keyboard.ime.TapwingInputMethodService` | `BIND_INPUT_METHOD` | Yes | Yes | Primary keyboard IME (`directBootAware="true"`). |
| `service` | `com.tapwing.keyboard.voice.TapwingVoiceInputMethodService` | `BIND_INPUT_METHOD` | Yes | Yes | Auxiliary standalone Voice Typing IME slot. |
| `service` | `com.tapwing.keyboard.voice.TapwingRecognitionService` | `RECORD_AUDIO` | Yes | Yes | Optional Android `RecognitionService` provider. |
| `receiver` | `androidx.profileinstaller.ProfileInstallReceiver` | `android.permission.DUMP` | Yes | Yes | Transitive AndroidX Baseline Profile installer (system `DUMP` permission required). |
| `receiver` | `androidx.work.impl.diagnostics.DiagnosticsReceiver` | `android.permission.DUMP` | Yes | No | Transitive WorkManager diagnostic receiver (system `DUMP` permission required). |
| `service` | `androidx.work.impl.background.systemjob.SystemJobService` | `android.permission.BIND_JOB_SERVICE` | Yes | No | Transitive WorkManager JobScheduler binding (system `BIND_JOB_SERVICE` required). |

## 3. Native, SDK & Programmatic Network Surface Differences

- **Play Release AAB:** 16 `arm64-v8a` `.so` libraries (`16KB_ALIGN_OK`), includes Google Play Services ML Kit OCR, Digital Ink (`libdigitalink.so`), and GenAI Prompt/AICore optional on-device bindings plus opt-in cloud client paths.
  - **Allowlisted programmatic network hosts (8):** opt-in cloud AI/STT APIs (`api.groq.com`, `api.openai.com`, `api.x.ai`, `generativelanguage.googleapis.com`, `openrouter.ai`, plus user-configured HTTPS custom endpoint; all require explicit per-provider `CloudConsent`) and SHA-256-pinned model/dictionary downloads (`github.com`, `huggingface.co`, `raw.githubusercontent.com`).
- **FOSS Release AAB:** 15 `arm64-v8a` `.so` libraries (`16KB_ALIGN_OK`), zero Google Play Services / ML Kit / AICore / WorkManager dependencies, zero network permissions (`INTERNET` and `ACCESS_NETWORK_STATE` stripped via `tools:node="remove"`), and **0 programmatic network hosts**.
- **Both flavors** enforce HTTPS/WSS (`usesCleartextTraffic="false"`), `memtagMode="async"`, and automated CI allowlist checks via `scripts/check-manifest-allowlist.py` and `scripts/check-flavor-network-audit.py`.
