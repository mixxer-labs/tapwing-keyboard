# Release QA — Tapwing `2.12.0` (`versionCode = 32`)

Stand: `2026-12-28` · Branch/Commit-Basis: `main` (`5594b55`, PRs `#534`–`#539`)

## 1. Testumgebung

- **Emulator:** `tapwing-local-36` (Android 16 / API 36, `google_apis` `x86_64`, KVM `/dev/kvm`, `-gpu host` mit AMD Radeon RX 7900 XTX, 4 GB RAM, 1080×2400 @ 420 dpi)
  - *Hinweis zur lokalen Grafik:* `-gpu swiftshader_indirect` und `-gpu guest` (lavapipe) stürzten unter Fedora 45 (`glibc-2.44-3.fc45`) im `RenderThread` mit `SIGSEGV (SEGV_ACCERR)` ab; mit `-gpu host` bootete der Emulator stabil in `16,9 s` und lief ohne Abstürze.
- **Release-R8-Smoke-Test (CI):** Auf allen Feature-PRs `#534`–`#539` lief `Release R8 Smoke Test/R8 Release Smoke Test (emulator)` auf GitHub Actions `ubuntu-latest` (API 36 KVM) grün.

## 2. Automatisierte Instrumented-Tests (`emulator-5554`, API 36)

| Suite | Tests | Fehler | Übersprungen | Ergebnis |
| --- | ---: | ---: | ---: | --- |
| `:app:connectedPlayDebugAndroidTest` (`AccessibilityAndRtl`, `DictationPipeline`, `EverydayKeyboardMatrix`, `ReleaseSmoke`, `SensitiveEditor`, `SettingsUi`, `StorageSecurity`, `SuggestionStripHoldToTalk`, `DictationBenchmark`) | 25 | 0 | 1 | **PASS** |
| `playRelease` Smoke (`ReleaseSmokeTest`, R8-minifiziert) | 5 | 0 | 0 | **PASS** |
| **Gesamt** | **30** | **0** | **1** | **PASS** |

*Hinweis:* Die 1 übersprungene Probe in `playDebug` ist geräte-/umgebungsbedingt (kein reales Mikrofon/AI-Core im Emulator).

## 3. Manuelle/visuelle Emulator-Matrix & Stresstest

| Konfiguration | Auflösung / Dichte | Prüfergebnis |
| --- | --- | --- |
| Phone Light (`night no`) | `1080×2400` / 420 dpi | **PASS** — 3-Schritt-Onboarding klar, Material You Auto aktiv, kein Überlauf |
| Phone Dark (`night yes`) | `1080×2400` / 420 dpi | **PASS** — kontrastreiche Farben, Lesbarkeit sauber |
| Phone 200 % Schrift (`font_scale 2.0`) | `1080×2400` / 420 dpi | **PASS (P2-Hinweis)** — scrollbar & bedienbar, keine Überlappung; Label `EN · 4 GB RA...` neben dem `Recommended`-Badge wird gekürzt (Folge-Polish) |
| Phone RTL (`debug.force_rtl 1`) | `1080×2400` / 420 dpi | **PASS** — kein Crash, saubere Darstellung |
| Tablet Dark | `1600×2560` / 280 dpi | **PASS** — saubere Proportionen und Abstände |
| Foldable Dark | `1812×2176` / 360 dpi | **PASS** — keine Abschneidungen |
| `fossDebug` Installation & Start | `1080×2400` / 420 dpi | **PASS** — sauberer Start, `Material You · Auto` + erkannte Systemsprache `English` aktiv, 0 Crashes |
| `DebugKeyboardMatrixActivity` (Single-line, Cursor/Emoji, Multiline, Incognito Password, Autofill, WebView) | `1080×2400` / 420 dpi | **PASS** — Light & Dark sauber rendert |
| `adb shell monkey -p com.tapwing.keyboard.debug --throttle 50 -v 500` | `1080×2400` / 420 dpi | **PASS** — 500/500 Events injiziert, 0 Dropped Keys/Pointers, **0 Crashes, 0 ANRs** |

*Hinweise:* Alle Display-/Schrift-/RTL-Overrides wurden nach dem Test zurückgesetzt (`wm size reset`, `wm density reset`, `font_scale 1.0`, `debug.force_rtl 0`). Upgrade-Erhalt (`2.11.1` → `2.12.0` über `DEFAULTS_MIGRATION_VERSION = 1`) ist durch Unit-Tests (`OptimalDefaultsAndMigrationTest`) abgesichert.

## 4. Release-Artefakte, Berechtigungen & 16-KB-ELF-Ausrichtung

- **Builds:** `:app:assemblePlayRelease :app:assembleFossRelease -PtapwingTestBuild=true` → **`BUILD SUCCESSFUL` (1m 52s)**
- **APK-Größen:** `app-play-release.apk` = **106 MB**, `app-foss-release.apk` = **96 MB** (kein Anstieg durch Schritt 2.2/2.3/2.4/2.5; +0 Bytes Assets in PR `#536`–`#539`)
- **Manifest-Allowlist (`scripts/check-manifest-allowlist.py`):**
  - `playRelease`: 8 exportierte Komponenten & alle Produktions-Berechtigungen allowlist-konform (einzige Abweichung war das `.debug`-Suffix von `-PtapwingTestBuild=true`: `com.tapwing.keyboard.debug.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`).
  - `fossRelease`: 6 exportierte Komponenten; **nur `RECORD_AUDIO`, `VIBRATE` und `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` — kein `INTERNET`**.
- **16-KB-ELF-Ausrichtung (`scripts/check-16kb-alignment.sh`):**
  - `app-play-release.apk`: **16/16** 64-Bit-`.so`-Bibliotheken → **`16KB_ALIGN_OK`**
  - `app-foss-release.apk`: **15/15** 64-Bit-`.so`-Bibliotheken → **`16KB_ALIGN_OK`**

## 5. Was echte Hardware benötigt (nicht im Emulator prüfbar)

- **LRA-/Vibrations-Haptik:** reale Tastengefühl-Qualität und Stärkeabstufungen (`RichHapticsPlayer`).
- **Echtes Mikrofon & Raumakustik:** Hintergrundgeräusche, Dialekte, BT-Headsets und reale Whisper-/Parakeet-/Audio-LLM-Inferenzgeschwindigkeit.
- **Finger-Ergonomie & Einhand-Komfort:** Tipp- und Wischgefühl auf verschiedenen Displaygrößen, Foldables und Schutzhüllen.
- **API 29/34/37 Hardware-Stichprobe:** reales `Dynamic Color`-Verhalten auf Android 12–17 sowie Drittanbieter-OEM-Hintergrundmanagement.
- **Echter Blindtest:** Gboard-Vergleich mit menschlichen Testern (`docs/OWNER_TODO.md`).
