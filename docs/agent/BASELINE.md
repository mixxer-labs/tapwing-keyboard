# Phase 0 Baseline (`docs/agent/BASELINE.md`)

Stand: `2026-12-29T09:50:07Z` · Branch: `chore/agent-phase0-baseline` · Basis-Commit: `29fdaa2ca1cd045e978ad955b3664538d338d4a1` (`29fdaa2`, `origin/main`) · Version: **`2.12.1`** (`versionCode = 34`)

> Alle Zahlen in dieser Datei wurden in Phase 0 frisch gemessen. Wo ältere Doku abweicht oder ein Messschritt auf diesem Host blockiert war, ist dies explizit vermerkt.

---

## 1. Umgebung & Git-Status

| Eigenschaft | Wert |
| --- | --- |
| OS / Kernel | `Linux 7.3.11-300.fc45.x86_64 x86_64 GNU/Linux` (30 GiB RAM, `/home` auf `btrfs`) |
| JDK (`JAVA_HOME`) | `Temurin-21` (`/home/manuelblasaditsch/.local/share/jdks/temurin-21`), `openjdk 21.0.13.1` |
| Android SDK (`ANDROID_HOME`) | `/home/manuelblasaditsch/Android/sdk` |
| Installierte System-Images | Nur `android-36/google_apis/x86_64` (**API 29 und API 37 fehlen**) |
| Vorhandene AVDs | `cleancheck`, `planee-dev-api36`, `satzfink-api36`, `tapwing-local-36` |
| KVM | `/dev/kvm` vorhanden (`crw-rw-rw-`) |
| Offene PRs / Issues (`gh`) | `0` offene PRs, `0` offene Issues |
| PR `#497` (`chore/release-v2.11.2-c32`) | Bereits **`CLOSED`** (`2026-12-28T12:24:03Z`, `mergedAt: null`) |
| Remote-Branches (`git branch -a`) | `origin/main`, `origin/chore/bing-verification-tag`, `origin/chore/release-v2.11.2-c32`, `origin/chore/seo-audit-indexnow`, `origin/fix/2.12.1-typing-and-bottom-offset`, `origin/fix/bing-msvalidate-typo` |
| Neues Tag bei `git fetch origin` | `v2.12.1` |

---

## 2. Statische Prüfungen, Android-Checkliste & Bundle

| Befehl | Exit | Ergebnis |
| --- | ---: | --- |
| `./scripts/check-docs-version.sh` | `0` | `PASS` — `v2.12.1` (`versionCode=34`), Privacy-Datum `2026-12-26` |
| `./scripts/check-spdx-headers.sh` | `0` | `PASS` — alle `497` Kotlin-Dateien unter `app/src/` tragen `GPL-3.0-or-later` |
| `./gradlew :app:assemblePlayDebug :app:assembleFossDebug :app:testPlayDebugUnitTest :app:testFossDebugUnitTest :app:lintPlayDebug :app:lintFossDebug :app:lintPlayRelease :app:lintFossRelease :app:assemblePlayDebugAndroidTest :app:koverXmlReport :app:koverVerify --no-daemon` | `0` | `BUILD SUCCESSFUL` |
| `./gradlew :app:bundlePlayRelease --no-daemon` | `0` | `BUILD SUCCESSFUL` |
| `./scripts/check-16kb-alignment.sh` *(baut fehlendes `fossRelease`-AAB mit)* | `0` | `16KB_ALIGN_OK` — `playRelease`: **16** 64-Bit-`.so`, `fossRelease`: **15** 64-Bit-`.so` (`lintVitalFossRelease`: 0 Fehler, 0 Warnungen) |
| `python3 scripts/check-manifest-allowlist.py --flavor play app/build/intermediates/merged_manifest/playRelease/processPlayReleaseMainManifest/AndroidManifest.xml --flavor foss app/build/intermediates/merged_manifest/fossRelease/processFossReleaseMainManifest/AndroidManifest.xml` | `0` | `PASS` — `play`: 9 Permissions / 8 exportierte Komponenten; `foss`: 3 Permissions / 6 exportierte Komponenten |

*Hinweis zum Manifest-Check:* Auf `playDebug`/`fossDebug` schlägt `check-manifest-allowlist.py` erwartungsgemäß fehl (`EXIT 1`), da Debug-Builds `com.tapwing.keyboard.debug.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, `androidx.activity.ComponentActivity`, `com.tapwing.keyboard.debug.DebugKeyboardMatrixActivity` und `com.tapwing.keyboard.debug.DebugTestAutofillService` hinzufügen.

### Unit-Tests, Lint & Kover

| Check | Ergebnis |
| --- | --- |
| `testPlayDebugUnitTest` | `173` Suites, **`1.108`** Tests, `0` Failures, `0` Errors, `0` Skipped |
| `testFossDebugUnitTest` | `169` Suites, **`1.081`** Tests, `0` Failures, `0` Errors, `1` Skipped (`CloudConsentEnforcementTest.cloudAiClientRewriteBlocksWithoutConsentAndAllowsWithMatchingConsent` via `AssumptionViolatedException`, Cloud-AI in `foss` aus) |
| `lintPlayDebug` / `lintFossDebug` | `78` Warnings, `1` Hint (`0` Errors) |
| `lintPlayRelease` / `lintFossRelease` | `76` Warnings, `1` Hint (`0` Errors) |
| Kover Instruction Coverage | **`71.14%`** (`200,499` / `281,834`) |
| Kover Branch Coverage | **`56.69%`** (`13,961` / `24,626`) |
| Kover Line Coverage | **`73.03%`** (`27,085` / `37,085`) |
| Kover Method Coverage | **`68.68%`** (`3,057` / `4,451`) |
| Kover Class Coverage | **`69.52%`** (`634` / `912`) |

---

## 3. Artefaktgrößen

| Artefakt | Bytes | MiB |
| --- | ---: | ---: |
| `app/build/outputs/apk/play/debug/app-play-debug.apk` | `440,574,426` | `420.16 MiB` |
| `app/build/outputs/apk/foss/debug/app-foss-debug.apk` | `402,291,077` | `383.65 MiB` |
| `app/build/outputs/bundle/playRelease/app-play-release.aab` | `63,333,713` | `60.40 MiB` |
| `app/build/outputs/bundle/fossRelease/app-foss-release.aab` | `56,332,693` | `53.72 MiB` |

---

## 4. Quality Harness & Swipe-Benchmarks

Befehl (`EXIT 0`):
```bash
./gradlew :app:testPlayDebugUnitTest \
  --tests 'com.tapwing.keyboard.quality.QualityHarnessTest' \
  --tests 'com.tapwing.keyboard.quality.GermanSwipeRealEvalTest' \
  --tests 'com.tapwing.keyboard.TypingAndSwipeQualityBenchmarkTest' \
  --tests 'com.tapwing.keyboard.SwipeGestureDecoderBenchmarkTest' \
  --rerun-tasks --info --no-daemon
```

### 4.1 `QualityHarnessTest.evaluateAndCheckQualityBaseline`

| Datensatz | Umfang | WER | Fehlkorrekturrate | Top-1 | Top-3 | Keystroke Savings | p50 | p95 |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **DE** (`tatoeba_de_2000`) | 2.000 Sätze / 13.219 Tokens | **`7.37%`** (`0.07367336424523442`) | **`0.13%`** (`0.0013247957606535659`) | `33.42%` | `33.80%` | `39.16%` | `0.04219 ms` | `0.417097 ms` |
| **EN** (`tatoeba_en_2000`) | 2.000 Sätze / 15.144 Tokens | **`5.30%`** (`0.053047331577933336`) | **`0.21%`** (`0.0020551024340119454`) | `28.24%` | `28.75%` | `39.09%` | `0.03554 ms` | `0.246449 ms` |
| **REAL_FUTO_EN** (DTW) | 300 Spuren | — | — | `54.00%` | `64.67%` | — | `0.652596 ms` | `1.856869 ms` |
| **SYNTHETIC_DE** | 20 Spuren | — | — | `100.00%` | `100.00%` | — | `0.856585 ms` | `1.885389 ms` |
| **SYNTHETIC_EN** | 20 Spuren | — | — | `100.00%` | `100.00%` | — | `0.694006 ms` | `1.416911 ms` |

Fehlerklassen-Aufschlüsselung (`QUALITY_BREAKDOWN_*`):
- **DE:** `CLEAN=27/9500`, `GAUSSIAN_TAP=390/2878`, `OMISSION=114/183`, `TRANSPOSITION=46/178`, `MISSING_SPACE=113/220`, `ACCIDENTAL_SPACE=46/112`, `MISSED_SPACEBAR=59/148`
- **EN:** `CLEAN=27/11451`, `GAUSSIAN_TAP=427/2831`, `OMISSION=112/174`, `TRANSPOSITION=41/182`, `MISSING_SPACE=44/260`, `ACCIDENTAL_SPACE=41/79`, `MISSED_SPACEBAR=12/167`

*Abweichung gegenüber Doku/Plan:* `docs/QUALITY_RESULTS.md` (Stand v2.12) nennt DE WER `7,25 %` (`p50/p95 = 0,040 / 0,340 ms`). Die frische Messung auf `29fdaa2` (v2.12.1) ergibt **`7,37 %`** (`+0,12 pp`, `p50/p95 = 0,042 / 0,417 ms`). Track B sollte die Ursache prüfen (neues Gate nicht abschwächen).

### 4.2 `GermanSwipeRealEvalTest.measureRealGermanSwipeDtwVsNeuralFusion`

| Modus (`REAL_FUTO_DE`, `n=300`, `inPack=282`) | Top-1 | Top-3 | p50 | p95 |
| --- | ---: | ---: | ---: | ---: |
| DTW | `59.00%` (`177/300`) | `70.67%` (`212/300`) | `1.17 ms` | `2.45 ms` |
| **FUSED (SKNN+DTW)** | **`77.00%`** (`231/300`) | **`85.33%`** (`256/300`) | `12.63 ms` | `14.64 ms` |

*Hinweis EN Neural-Swipe:* Die in `docs/QUALITY_RESULTS.md` genannte Zahl `75,67 % Top-1 / 84,67 % Top-3` (EN tuned, v2.12) wurde in den vier Phase-0-Testklassen **nicht** erneut ausgeführt (`QualityHarnessTest` prüft DTW: `54.00% / 64.67%`).

### 4.3 `TypingAndSwipeQualityBenchmarkTest`

- `typingQualityAndUndoBaselineDeEn`: `nonEmpty=9/16`, `enTypoHit=6/6`, `falseAutocorrects=0`, `undo=PASS`, `p50=0.283 ms`, `p95=1.614 ms`
- `geometricSwipeBenchmarkDeAndEn`: `total=40`, `top1=31/40 (77.5%)`, `top3=31/40 (77.5%)`, `p50=0.260 ms`, `p95=0.328 ms`

### 4.4 `SwipeGestureDecoderBenchmarkTest`

- `benchmarkNoisyJitteredSwipes`: `OVERALL N=426 Top-1=99.1% (422/426) Top-3=100.0% (426/426)` (`DE_diacritic` `22/24`, `BI_DE_on_EN` `38/40`; einzige Non-Top-1: `'schön'`, `'möchte'`)
- `benchmarkCleanMultilingualAndBilingualSwipes`: `OVERALL N=426 Top-1=99.1% (422/426) Top-3=100.0% (426/426)` (`DE_diacritic` `22/24`, `BI_DE_on_EN` `38/40`; einzige Non-Top-1: `'schön'`, `'möchte'`)

---

## 5. Emulator-Baseline (`tapwing-local-36`) — **BLOCKIERT**

| Metrik | Wert |
| --- | --- |
| Kaltstart (`SettingsActivity`) | **Nicht messbar** (Emulator `SIGSEGV`) |
| Tastatur sichtbar (`mInputShown=true`) | **Nicht messbar** (Emulator `SIGSEGV`) |
| Frame-Jank beim schnellen Tippen (`dumpsys gfxinfo`) | **Nicht messbar** (Emulator `SIGSEGV`) |
| PSS-Speicher (`dumpsys meminfo`) | **Nicht messbar** (Emulator `SIGSEGV`) |

### Exakter Fehlerbefund

Android Emulator `37.2.12.0` (`build_id 16428233`, AVD `tapwing-local-36`, `hw.gpu.enabled = no`, `hw.ramSize = 2G` → `2560MB`, `/home` auf `btrfs`) stürzte in allen drei Startversuchen unmittelbar nach der Setup-Phase mit `SIGSEGV` ab:

1. `emulator -avd tapwing-local-36 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot-save`:
   - `WARNING | File System is not ext4, disable QuickbootFileBacked feature`
   - `WARNING | Failed to load snapshot 'default_boot'` (`Reason: different AVD configuration`)
   - `Speicherzugriffsfehler (Speicherabzug geschrieben)`
2. `emulator -avd tapwing-local-36 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot-load -no-snapshot-save`:
   - `USER_INFO | Emulator is performing a full startup.` → `Speicherzugriffsfehler (Speicherabzug geschrieben)`
3. `emulator -avd tapwing-local-36 -no-window -no-audio -no-boot-anim -gpu guest -no-snapshot-load -no-snapshot-save`:
   - `USER_INFO | Emulator is performing a full startup.` → `Speicherzugriffsfehler (Speicherabzug geschrieben)`

Gemeinsame Warnung in allen drei Läufen:
`WARNING: cannnot unmap ptr ... as it is in the protected range from ...`

Zusätzliche Lücke: Es sind keine SDK-System-Images für **API 29** oder **API 37** installiert (nur `android-36/google_apis/x86_64`). Details und erforderliche Nutzeraktion stehen in [`OWNER.md`](OWNER.md).
