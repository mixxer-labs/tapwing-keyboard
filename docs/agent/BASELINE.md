# Phase 0 Baseline — v2.14.0 Abschlussauftrag (`docs/agent/BASELINE.md`)

Stand: `2026-12-29` · Branch: `chore/v2.14-phase0-baseline` · Ausgangsstand: **`v2.13.0`** (`versionCode = 35`, `origin/main`)

> Alle nachfolgenden Geräte-, Build- und Inventarwerte wurden für den Abschlussauftrag `v2.14.0` frisch gemessen. Qualitäts-Referenzwerte stammen aus der abgenommenen `v2.13.0`-Integration (siehe `PROGRESS.md` und `REPORT.md`).

---

## 1. Testgerät (Wireless ADB)

| Eigenschaft | Wert |
| --- | --- |
| Hersteller / Modell / Device | `HONOR` / `WKL-AN20` / `HNWKL` |
| Transport | Wireless ADB (`adb-ANBX026A09000481-1zNSDo._adb-tls-connect._tcp`, `192.168.178.148:44959`) |
| Android-Version / SDK | Android `17` (API `37`) |
| ABI | `arm64-v8a` |
| RAM (`MemTotal` / `MemAvailable`) | `15,545,452 kB` (`~14.8 GiB`) / `6,540,456 kB` (`~6.2 GiB`) |
| Display | `1320 × 2868` px, `560 dpi` (`3.5×`) |
| Bildrate (`mActiveModeId=2`) | `120.0 Hz` (`supportedRefreshRates: [120, 60, 30] Hz`, `renderFrameRate: 60.0` im Ruhemodus) |
| Ursprüngliche Standard-IME | `com.tapwing.keyboard/.ime.TapwingInputMethodService` (unverändert wiederhergestellt) |
| Installierte Play-App (geschützt) | `com.tapwing.keyboard` `v2.12.1` (`versionCode=34`, `lastUpdateTime=2026-12-28 17:38:04`) — **nicht angerührt** |

---

## 2. Build-Artefaktgrößen (`v2.13.0`)

Befehl: `./gradlew :app:assemblePlayDebug :app:bundlePlayRelease :app:bundleFossRelease --no-daemon` (`BUILD SUCCESSFUL` in `1m 42s`).

| Artefakt | Bytes | MiB |
| --- | ---: | ---: |
| `app/build/outputs/apk/play/debug/app-play-debug.apk` | `440,525,903` | `420.12 MiB` |
| `app/build/outputs/bundle/playRelease/app-play-release.aab` | `63,222,586` | `60.29 MiB` |
| `app/build/outputs/bundle/fossRelease/app-foss-release.aab` | `56,189,375` | `53.59 MiB` |

*Hinweis:* Vorherige R8-Größenanalyse (`SIZE_ANALYSIS.md`, v2.12.1) weist `BUNDLE-METADATA` mit ~20 % des AAB aus; die 8 Llamatik/GGML/Whisper-`.so`-Bibliotheken belegen komprimiert `12.92 MiB` in beiden Flavors.

---

## 3. Handy-Basislinie (`com.tapwing.keyboard.debug`, ohne heruntergeladene Modelle)

| Metrik | Messung | Hinweis |
| --- | --- | --- |
| Kaltstart `SettingsActivity` (3 Läufe) | `371 ms` / `356 ms` / `350 ms` (**Median: `356 ms`**) | `WaitTime`: `373 / 358 / 352 ms`, `LaunchState: COLD` |
| Kaltstart `DebugKeyboardMatrixActivity` | `385 ms` (`WaitTime: 387 ms`) | `LaunchState: COLD` |
| Zeit bis Tastatur sichtbar (`mInputShown=true`) | **`73 ms`** (`poll=1` nach Fokus-Tap auf `field_single_line`) | Warm-IME; `force-stop` setzt Android-IME zurück, daher nach Start erneut `ime set` |
| `dumpsys gfxinfo` (40 Taps, Debug-Build) | `141` Frames, **`43` Janky (`30.50%`)**, Legacy `53 (37.59%)` | p50 `6 ms`, p90 `109 ms`, p95 `129 ms`, p99 `4150 ms`; Missed Vsync `36`, Slow UI `42`, Slow draw `8`; GPU p50/p95 `2 / 3 ms` |
| `dumpsys meminfo` (Debug-Build, 0 Modelle) | **`TOTAL PSS: 332,092 kB` (`324.3 MiB`)** | `TOTAL RSS: 559,608 kB`, `Native Heap: 60,180 kB`, `Dalvik Heap: 38,464 kB`, `Graphics: 36,428 kB` |
| Modell-Verzeichnis (`files/`) | `0` Modelle heruntergeladen | `tapwing_typing_stats.json` (296 B, verschlüsselt) wurde durch die 40 Taps geschrieben |

*Ehrliche Einschränkung:* Diese Basislinie lief auf `playDebug` (unminifiziert, `StrictMode` aktiv, ohne Baseline Profile). Die `uiautomator`-Textauslese (`ui2.xml`) lieferte im Lauf kein `EditText`-Tag zurück; der verifizierte End-to-End-Textcheck und die R8-Messung folgen auf einem lokalen `.rtest`-Build in Spur C und im Komplett-Test.

---

## 4. Qualitäts- & CI-Referenzwerte (`v2.13.0`, aus `PROGRESS.md` / `REPORT.md`)

| Gate | Ziel / Ausgangswert `v2.13.0` |
| --- | --- |
| Unit-Tests `playDebug` / `fossDebug` | `1157/1157` (1 skip) / `1130/1130` (2 skip) |
| Lint | `0` Errors |
| Kover Instruction Coverage | `71.46%` |
| DE WER (`tatoeba_de_2000`) / Fehlkorrektur | ≤ `6.72%` / ≤ `0.1325%` |
| EN WER (`tatoeba_en_2000`) / Fehlkorrektur | ≤ `4.62%` / ≤ `0.2055%` |
| Swipe Top-1 DE (`REAL_FUTO_DE` Fused) | ≥ `77.00%` (`p95 = 6.70 ms`, Ziel ≤ `15 ms`) |
| Swipe Top-1 EN (laut Auftrag) | ≥ `75.67%` (`p95 = 6.69 ms`, Ziel ≤ `15 ms`) |
| 16-KB-Alignment | `PASS` (`playRelease` 16 `.so`, `fossRelease` 15 `.so`) |
| Flavor-Netzwerk-Audit | `play` 8 Hosts, `foss` 0 Hosts |

---

## 5. Bestandsaufnahme Code, Modelle & Einstellungen (`v2.13.0`)

### 5.1 Kotlin-Dateien & Codezeilen

| Quellverzeichnis | Dateien | LOC |
| --- | ---: | ---: |
| `app/src/main` | `300` | `94,595` |
| `app/src/play` | `5` | `1,355` |
| `app/src/foss` | `4` | `81` |
| `app/src/test` | `182` | `42,744` |
| `app/src/androidTest` | `9` | `1,202` |
| **Gesamt** | **`500`** | **`139,977`** |

### 5.2 Einstellungen (`app/src/main/java/com/tapwing/keyboard/settings/`)

| Komponente | Anzahl |
| --- | ---: |
| `MinimalToggleRow(` Treffer gesamt (inkl. Definition in `SettingsRowComponents.kt:245`) | **`55`** |
| `MinimalToggleRow(` Aufrufe (exkl. Definition) | **`54`** |
| `MinimalNavRow(` | `4` |
| `MinimalActionRow(` | `58` |
| `MinimalValueRow(` | `18` |
| Andere Row-Aufrufe (`SettingsRow`/`ChoiceRow`/etc.) | `76` |

### 5.3 Modellkatalog (`app/src/main/java/com/tapwing/keyboard/ai/LocalModelCatalog.kt`)

- **`allModels`: `19` Modelle** (`7` Sherpa + `4` Whisper + `6` GGUF-LLM + `2` LiteRT-LM Audio-LLM)
- **`moonshineModels` (separat gepinnt, nicht ladbar): `13` Modelle**
- **Unsichtbare Infrastruktur (bleibt):** `1` `neuralSwipeModels` (`youcoded-swipe-typing-sknn-v1`, bundled `swipe-model.bin`) + `1` `vadModels` (`silero-vad-v6.3-onnx`)

| Gruppe | ID | Anzeigename | Größe | Ziel v2.14.0 |
| --- | --- | --- | ---: | --- |
| Sherpa | `sherpa-fastconformer-de-pc-int8` | NVIDIA FastConformer Deutsch (Int8) | `103 MB` | **BEHALTEN** (Diktat „Kompakt“) |
| Sherpa | `sherpa-parakeet-ultra-0.6b-int8` | NVIDIA Parakeet Ultra 0.6B (Int8) | `464 MB` | **BEHALTEN** (Diktat „Beste Qualität“, Standard) |
| Sherpa | `sherpa-streaming-zipformer-de` | Kroko Live-Streaming Deutsch | `54 MB` | Prüfen (nur unsichtbar behalten, falls nötig) |
| Sherpa | `sherpa-nemotron-3.5-streaming-multilingual-int8` | NVIDIA Nemotron 3.5 Live Multilingual (Int8) | `470 MB` | Entfernen |
| Sherpa | `sherpa-parakeet-v3-0.6b-int8` | NVIDIA Parakeet TDT 0.6B v3 (Int8) | `465 MB` | Erst auf Handy vergleichen, dann entfernen |
| Sherpa | `sherpa-parakeet-v2-en-int8` | NVIDIA Parakeet TDT 0.6B v2 Englisch (Int8) | `460 MB` | Entfernen |
| Sherpa | `sherpa-canary-180m-flash-int8` | NVIDIA Canary 180M Flash (Int8) | `146 MB` | Entfernen |
| Whisper | `whisper-base-q5_1` | Whisper Base (Q5_1) | `60 MB` | Entfernen |
| Whisper | `whisper-tiny-q5_1` | Whisper Tiny (Q5_1) | `32 MB` | Entfernen |
| Whisper | `whisper-small-q5_1` | Whisper Small (Q5_1) | `190 MB` | Entfernen |
| Whisper | `whisper-large-v3-turbo-q5_0` | Whisper Large-v3 Turbo (Q5_0) | `574 MB` | Entfernen |
| LLM (GGUF) | `llm-lfm2.5-1.2b-q4km` | LiquidAI LFM2.5 1.2B Instruct (Q4_K_M) | `731 MB` | Entfernen |
| LLM (GGUF) | `llm-qwen3.5-0.8b-q4km` | Qwen 3.5 0.8B (Q4_K_M) | `533 MB` | Entfernen |
| LLM (GGUF) | `llm-qwen3.5-2b-q4km` | Qwen 3.5 2B (Q4_K_M) | `1280 MB` | Entfernen |
| LLM (GGUF) | `llm-gemma3-1b-q4km` | Google Gemma 3 1B IT (Q4_K_M) | `806 MB` | Entfernen |
| LLM (GGUF) | `llm-lfm2.5-2.6b-q4km` | LiquidAI LFM2.5 2.6B (Q4_K_M) | `1670 MB` | Entfernen |
| LLM (GGUF) | `llm-qwen3.5-4b-q4km` | Qwen 3.5 4B (Q4_K_M) | `2740 MB` | Entfernen |
| Audio-LLM | `gemma-4-e2b-it-litertlm` | Gemma 4 E2B Audio (LiteRT-LM) | `2468 MB` | **BEHALTEN** (Schreibhilfe, ab 6 GB RAM) |
| Audio-LLM | `gemma-4-e4b-it-litertlm` | Gemma 4 E4B Audio (LiteRT-LM) | `3490 MB` | Entfernen |
| Moonshine | `moonshine-v2-*` (`13` Einträge) | Moonshine Streaming v2 (EN/DE/ES/AR/JA/VI/ZH/TL) | `32–269 MB` | Entfernen |
| Infra | `youcoded-swipe-typing-sknn-v1` | youcoded swipe-typing CTC+GRU | `2.0 MB` (bundled) | **UNSICHTBARE INFRA** |
| Infra | `silero-vad-v6.3-onnx` | Silero VAD v6.3 (ONNX) | `2.1 MB` | **UNSICHTBARE INFRA** |
