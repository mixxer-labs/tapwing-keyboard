# QA-Bericht — API 36 Emulator & R8 Release Verification (2026-12-26)

- **Branch:** `fix/audit-wave-df-benchmarks-and-emulator-qa`
- **Getesteter Code-Stand:** `3cfdcb8` (basierend auf `main` @ `63251bf`, `2.11.1`, `versionCode = 31`)
- **Umgebung:** Host Linux (KVM), JDK Temurin 21, Android SDK (`platforms/android-37.2`, `build-tools/37.0.0`, `ndk/28.2.13676358`)
- **AVD:** `tapwing-local-36` (`android-36/google_apis/x86_64`, gestartet mit `-no-window -no-audio -gpu host -no-snapshot -no-boot-anim -qemu -cpu host`, Boot in 9.4–10.4 s)
  - `ro.build.version.sdk = 36` (`ro.build.version.release = 16`)
  - `ro.product.cpu.abilist = x86_64,arm64-v8a`
  - `PAGE_SIZE = 4096` (kein physischer 16-KB-Kernel!)

> **Hinweis zu den GPU-Flags:** Auf diesem Fedora-45-Host (Kernel `7.3.11`, AMD Radeon RX 7900 XTX / RADV) segfaulteten `-gpu swiftshader_indirect` und `-gpu off` beim Start (Exit 139). `-gpu host -qemu -cpu host` bootete stabil und reproduzierbar.

---

## 1. Zwei reale Bugs, die erst der Emulator aufgedeckt hat (und deren Fixes)

1. **Stiller R8-Startup-Crash in `connectedPlayReleaseAndroidTest` (A05):**
   - **Befund:** Gradle meldete `BUILD SUCCESSFUL` (Exit 0), obwohl das XML-Ergebnis `testRunFailed: Instrumentation run failed due to Process crashed.` enthielt.
   - **Ursache in `logcat` & `mapping.txt`:**
     - `java.lang.NoClassDefFoundError: Failed resolution of: Landroidx/tracing/Trace;` in `AndroidJUnitRunner.onCreate`
     - `java.lang.NoSuchMethodError: No direct method <init>(I)V in class Ld42;` (`kotlin.jvm.internal.Lambda.<init>(int)` von R8 full mode zu `()V` geschrumpft)
     - `java.lang.NoSuchFieldError: No field e of type Lkotlin/time/Duration$Companion; in class Lln0;` (`ComposeUiTestConfig.<init>`)
     - `java.lang.NoSuchFieldError: No field Companion of type Landroidx/compose/ui/input/InputMode$Companion; in class Lpf1;`
     - `java.lang.NoClassDefFoundError: Failed resolution of: Landroidx/core/os/HandlerCompat;` (`AndroidComposeUiTestEnvironment.<init>`)
     - `com.tapwing.keyboard.R$string` sowie der Rückgabetyp `VoiceSessionPlan` über die `-applymapping`-Grenze in `ReleaseSmokeTest`.
   - **Fix (`3cfdcb8`):**
     - Produktions-`app/proguard-rules.pro` blieb **100 % unverändert** (kein Keep-Bloat in ausgelieferten Play/FOSS-Releases).
     - Neue reine Testdatei `app/proguard-release-smoke.pro`, die ausschließlich in `.github/workflows/release-smoke.yml` (per Init-Script) eingebunden wird — ohne Produktions-JNI/ML-Kit/Sherpa/Llamatik/Room/WorkManager/Startup/IME/BackupAgent-Keeps.
     - Neues XML-Gate (`Verify ReleaseSmokeTest XML passed without crashes`) in `.github/workflows/release-smoke.yml`: schlägt fehl bei fehlenden XMLs, `tests < 5`, `failures > 0`, `errors > 0` oder `testRunFailed`.

2. **Settings-Home-Navigation nach Onboarding in UI-Tests (`ReleaseSmokeTest` & `SettingsUiInstrumentedTest`):**
   - **Befund:** Nach Klick auf `Skip` (`R.string.onboarding_skip_all`) liegen `Privacy` (`R.string.nav_privacy`) und `Open-source licenses` (`R.string.nav_licenses`) unter der eingeklappten Sektion `SettingsSection.SYSTEM` (`R.string.settings_more_title`).
   - **Fix (`3cfdcb8`):** Beide Tests klappen `More settings` bei Bedarf auf und prüfen `Privacy` (bzw. `Privacy` + `Back` + `Open-source licenses`) zuverlässig.

---

## 2. Instrumentierte Debug-Suite (`:app:connectedPlayDebugAndroidTest`)

- **Ergebnis:** **24 gesamt — 23 PASS, 0 FAIL, 0 ERROR, 1 erwartetes SKIP** (26 s)
- **Quelle:** `app/build/outputs/androidTest-results/connected/debug/flavors/play/*.xml`

| Testklasse | PASS | FAIL | ERROR | SKIP | Anmerkung |
| --- | :---: | :---: | :---: | :---: | --- |
| `DictationBenchmarkInstrumentedTest` | 1 | 0 | 0 | 1 | `SKIP runRealPipelineCorpusBenchmarkWhenStaged` (kein echtes Audio-Corpus auf Emulator gestaged) |
| `DictationPipelineInstrumentedTest` | 1 | 0 | 0 | 0 | |
| `EverydayKeyboardMatrixInstrumentedTest` | 7 | 0 | 0 | 0 | Inkl. begrenzter `InputConnection`, RTL, Combining Marks & ZWJ (A08) |
| `ReleaseSmokeTest` | 5 | 0 | 0 | 0 | |
| `SensitiveEditorInstrumentedTest` | 3 | 0 | 0 | 0 | Passwort/OTP/E-Mail-Klassifizierung (A08) |
| `SettingsUiInstrumentedTest` | 1 | 0 | 0 | 0 | Onboarding Skip → More settings → Privacy → Back → Licenses |
| `StorageSecurityInstrumentedTest` | 1 | 0 | 0 | 0 | |
| `SuggestionStripHoldToTalkInstrumentedTest` | 4 | 0 | 0 | 0 | |

---

## 3. R8-minimierter `ReleaseSmokeTest` (`:app:connectedPlayReleaseAndroidTest`)

- **Befehl:** `./gradlew -I /tmp/tapwing-release-smoke.init.gradle -PtapwingTestBuild=true :app:connectedPlayReleaseAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.tapwing.keyboard.ReleaseSmokeTest`
- **XML-Ergebnis:** `files=1, tests=5, failures=0, errors=0, run_failed=False` (0 `FATAL EXCEPTION` in `adb logcat -d -s AndroidRuntime:E`)

| Testmethode | Status | Dauer |
| --- | :---: | :---: |
| `settingsLaunchesAndNavigates` | **PASS** | 1.121 s |
| `proguardSensitiveClassesSurviveReleaseMinification` | **PASS** | 0.911 s |
| `waveACoreContractsSurviveReleaseMinification` | **PASS** | 1.048 s |
| `keyboardPageTransitionsAndShiftStateMachineSurviveRelease` | **PASS** | 0.884 s |
| `imeServiceIsDeclaredDirectBootAwareAndInitializes` | **PASS** | 0.881 s |

---

## 4. Live-Smoke mit unveränderter Produktions-`proguard-rules.pro` (Play & FOSS R8)

Gebaut **ohne** Smoke-Init-Script (`./gradlew -PtapwingTestBuild=true :app:assemblePlayRelease :app:assembleFossRelease`, Debug-Signatur mit `.debug`-Suffix für lokale Installation):

| Flavor | Größe | SHA-256 | 16-KB ELF Alignment | Install + IME enable/set | `SettingsActivity` | `logcat` Crashes |
| --- | :---: | --- | --- | :---: | :---: | :---: |
| `playRelease` | 100 MB | `b0007635d60c7710dd75fe799b389b2106cdeed95973b51e10146e1af3accab8` | 16 `.so` — `16KB_ALIGN_OK` | OK (`TapwingInputMethodService`) | `Status: ok`, `WARM`, `171 ms` | `ZERO_CRASHES_PLAY` |
| `fossRelease` | 90 MB | `203b965b69ff9641431d55ae8d85cabaa7af41875b36730a2fc4b8ed57110676` | 15 `.so` — `16KB_ALIGN_OK` | OK (`TapwingInputMethodService`) | `Status: ok`, `WARM`, `153 ms` | `ZERO_CRASHES_FOSS` |

Nach beiden Läufen wurde `com.tapwing.keyboard.debug` deinstalliert, der Emulator sauber beendet (`adb emu kill`) und `/tmp/tapwing-release-smoke.init.gradle` entfernt.

---

## 5. Bewusste Grenzen (was der Emulator NICHT nachweist)

Diese Punkte bleiben bis zum Test auf echter Hardware / in der Play Console **ausdrücklich offen**:

1. **A21 — Fühlbare Haptik auf Honor Magic 9 Pro Max (+ zweitem OEM):** Emulator besitzt keinen physischen LRA-Aktuator.
2. **A05 — Physischer 16-KB-ARM64-Kernel & native Inferenz:** Das AVD läuft mit `PAGE_SIZE = 4096` auf `x86_64` (ARM64-Translation); native `.so`-Laufzeit auf echtem 16-KB-ARM64-Kernel und reale LLM/ASR-Inferenz sind nicht abgenommen.
3. **A06 / A20 — Google Play Console:** Track-Status, 12-Tester/14-Tage-Gate, Data Safety, IARC, Icon (`#225`), Screenshots und Android Vitals erfordern Eigentümer-Zugang.
4. **A07 — Reales akustisches Diktat-Benchmark (Gboard / Rambler):** Kein echtes Mikrofon-/Audio-Corpus und kein Gboard-/Rambler-Referenzlauf auf diesem Host.
5. **A08 / A13 / A14 / A18 — Echte Host-Apps, Akku/Thermik, TalkBack & Spezialhardware:** WebView/Browser/Messenger/Docs auf OEM-Geräten, PSS/Akku-Messung, TalkBack/200-%-Schrift/Foldable sowie Stylus/120-Hz-Prüfung erfordern echte Geräte.
