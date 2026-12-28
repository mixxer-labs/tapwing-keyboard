# Qualitätsergebnisse: Vorher / Nachher (`docs/QUALITY_RESULTS.md`)

Stand: `2026-12-27` · Harness: [`QualityHarnessTest.kt`](../app/src/test/java/com/tapwing/keyboard/quality/QualityHarnessTest.kt) · Baseline: [`QUALITY_BASELINE.md`](QUALITY_BASELINE.md)

> **Transparenzhinweis:** Tipp-Metriken basieren auf deterministisch verrauschten Held-Out-Tatoeba-Sätzen (`2.000` DE, `2.000` EN, `id % 10 == 9`). Swipe-Metriken trennen strikt zwischen **echten menschlichen Spuren** (`futo-org/swipe.futo.org`, EN, 300 Spuren) und **synthetischen Spuren** (DE/EN, je 20 Spuren). Keine Behauptungen über Gboard-Parität vor echtem Blindtest (`docs/OWNER_TODO.md`).

---

## 1. Tippqualität (Simulierte Touch-Fehler auf Held-Out Tatoeba 2k DE/EN)

| Stand / Aufgabe | Sprache | WER (↓) | Rel. vs. Baseline | Fehlkorrekturrate (↓) | Top-1 (↑) | Top-3 (↑) | Keystroke Savings (↑) | p50 / p95 Latenz | Gate |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| T0.2 Baseline | **DE** | 16,49 % | — | 0,48 % | 27,85 % | 29,00 % | 36,58 % | 0,025 / 0,297 ms | Baseline |
| T0.2 Baseline | **EN** | 13,90 % | — | 0,33 % | 24,16 % | 25,24 % | 36,36 % | 0,022 / 0,165 ms | Baseline |
| **T1.1 Touch-Modell** | **DE** | **10,74 %** | **−34,9 %** | **0,48 %** | 33,78 % | 34,22 % | 36,62 % | 0,036 / 0,343 ms | **PASS** (≥ 30 %, FC nicht höher) |
| **T1.1 Touch-Modell** | **EN** | **9,26 %** | **−33,4 %** | **0,33 %** | 28,94 % | 29,28 % | 36,40 % | 0,030 / 0,206 ms | **PASS** (≥ 30 %, FC nicht höher) |
| **T1.2 SpaceRepair** | **DE** | **8,53 %** | **−48,3 %** | 0,52 % | 35,04 % | 36,13 % | 36,50 % | 0,037 / 0,340 ms | **PASS** (80,60 % rep., 0,090 % falseSplit) |
| **T1.2 SpaceRepair** | **EN** | **7,23 %** | **−48,0 %** | 0,42 % | 30,08 % | 31,61 % | 36,31 % | 0,031 / 0,205 ms | **PASS** (94,60 % rep., 0,182 % falseSplit) |
| **T1.3 Vertrauensregeln** | **DE** | **8,29 %** | **−49,7 %** | **0,39 %** | 35,13 % | 36,18 % | 36,59 % | 0,037 / 0,344 ms | **PASS** (FC < 0,5 %) |
| **T1.3 Vertrauensregeln** | **EN** | **6,83 %** | **−50,9 %** | **0,42 %** | 30,28 % | 31,60 % | 36,34 % | 0,032 / 0,212 ms | **PASS** (FC < 0,5 %) |
| **T1.4 150k/60k + Trigramme** | **DE** | **7,48 %** | **−54,7 %** | **0,10 %** | 33,27 % | 33,68 % | 36,83 % | 0,038 / 0,337 ms | **PASS** (Space 84,38 % / 0,025 %, p95 < 20 ms, +4,6 MB) |
| **T1.4 150k/60k + Trigramme** | **EN** | **5,54 %** | **−60,1 %** | **0,19 %** | 28,02 % | 28,53 % | 36,46 % | 0,033 / 0,211 ms | **PASS** (Space 93,20 % / 0,026 %, p95 < 20 ms, +4,6 MB) |
| **v2.12 Linear-Rerank + Trigramm-Wire** | **DE** | **7,25 %** | **−56,0 %** | **0,13 %** | 33,50 % | 33,88 % | **39,16 %** | 0,040 / 0,340 ms | **PASS** (FC < 0,4 %, p95 < 20 ms, +0 Bytes) |
| **v2.12 Linear-Rerank + Trigramm-Wire** | **EN** | **5,30 %** | **−61,9 %** | **0,21 %** | 28,24 % | 28,75 % | **39,09 %** | 0,035 / 0,215 ms | **PASS** (FC < 0,4 %, p95 < 20 ms, +0 Bytes) |

*Hinweis T1.4 (D0.2):* Ab T1.4 sind die Bigramm- und Trigramm-Tabellen sowie das DE/EN-Truecasing **streng leak-frei** (`excluded=2000` Held-Out-Satz-IDs aus T0.2). `MicroNeuralReranker` (C2) wurde vollständig entfernt. Asset-Größen: `dictionaries/` 5,1 MB (DE/EN 150k, 11 weitere 60k), `ngrams/` 1,5 MB (DE/EN Bigramme + 13 Trigramm-Tabellen) — zusammen **+4,6 MB** gegenüber T0.2 (Budget ≤ +15 MB).

Fehleraufschlüsselung `GAUSSIAN_TAP` nach T1.1:
- **DE:** `1.160 / 2.878` → **`438 / 2.878`** (−62,2 %)
- **EN:** `1.065 / 2.831` → **`424 / 2.831`** (−60,2 %)

Verbleibende Hauptfehlerquellen vor T1.2:
- DE: `MISSING_SPACE=186/220`, `ACCIDENTAL_SPACE=104/112`, `MISSED_SPACEBAR=148/148`
- EN: `MISSING_SPACE=213/260`, `ACCIDENTAL_SPACE=73/79`, `MISSED_SPACEBAR=167/167`

---

## 2. Wischqualität (Echt vs. Synthetisch getrennt)

| Stand / Aufgabe | Sprache | Datensatzart | Spuren | Top-1 | Top-3 | p50 / p95 Latenz | Gate |
| --- | --- | --- | ---: | ---: | ---: | ---: | --- |
| T0.2 Baseline | **EN** | **Echt (FUTO)** | 300 | 54,00 % | 64,67 % | 0,858 / 2,719 ms | Baseline |
| T0.2 Baseline | **DE** | Synthetisch | 20 | 100,00 % | 100,00 % | 0,908 / 2,205 ms | Baseline |
| T0.2 Baseline | **EN** | Synthetisch | 20 | 100,00 % | 100,00 % | 0,735 / 1,523 ms | Baseline |
| **T1.5 Neural-Swipe (SKNN v1)** | **EN** | **Echt (FUTO)** | 300 | 72,67 % (+18,67 pp) | 78,33 % (+13,66 pp) | 9,63 / 11,86 ms | **PASS** (≥ +5 pp, p95 < 30 ms) |
| **v2.12 Neural-Swipe tuned** | **EN** | **Echt (FUTO)** | 300 | **75,67 %** (+21,67 pp) | **84,67 %** (+20,00 pp) | 10,99 / 13,56 ms | **PASS** (85 %-Top-1-Ziel mit 2,1-MB-`SKNN`-v1 begrenzt; siehe D4.2) |
| **v2.12 DTW Baseline** | **DE** | **Echt (FUTO `swipe-5` QWERTZ)** | 300 | 59,00 % | 70,67 % | 1,15 / 2,42 ms | Baseline (neu gemessen) |
| **v2.12 Neural-Swipe (SKNN v1 + Umlaut/ß)** | **DE** | **Echt (FUTO `swipe-5` QWERTZ)** | 300 | 72,00 % (+13,00 pp) | 78,67 % (+8,00 pp) | 10,29 / 12,03 ms | **PASS** (≥ +5 pp, p95 < 30 ms) |
| **v2.12 Neural-Swipe tuned** | **DE** | **Echt (FUTO `swipe-5` QWERTZ)** | 300 | **77,00 %** (+18,00 pp) | **85,33 %** (+14,66 pp) | 11,38 / 13,51 ms | **PASS** (in-Pack 81,91 % Top-1 / 90,78 % Top-3) |
| T1.5 Neural-Swipe (SKNN v1) | **DE** | Synthetisch | 20 | 85,00 % (−15,00 pp) | — | — / 11,66 ms | Info (echter FUTO-DE-Datensatz maßgeblich) |
| T1.5 Neural-Swipe (SKNN v1) | **EN** | Synthetisch | 20 | 95,00 % (−5,00 pp) | 100,00 % | 10,68 / 12,38 ms | Info (echter FUTO-EN-Datensatz maßgeblich) |

*Hinweis T1.5 / v2.12:* Das MIT-lizenzierte `SKNN`-v1-Modell (`swipe-model.bin`, 2.115.260 Bytes, SHA-256 `941272a7…6110`) ist in `play` und `foss` offline gebündelt, wird erst beim ersten Wischen geladen (`ACTION_SCREEN_OFF` entlädt sofort) und per SHA-256/Größe geprüft. Freigeschaltet in `DEFAULT_ENABLED_LOCALES` sind **`en`** und (ab v2.12) **`de`**. Das Tuning (`beamWidth = 32`, `lengthNormAlpha = 0.0`, `priorWeight = 0.8`, Trie-Cap `80k` EN / `150k` DE, `IdentityHashMap<TrieNode, BeamState>` ohne String-Allokationen im Beam-Loop, Vor-1996-Kurz-Vokal-`ß`-Filter für DE) erfolgte ausschließlich auf strikt disjunkten FUTO-`swipe-5`-Splits (`n=986` EN: 73,23 % → 77,48 % Top-1; `n=1.094` DE: 64,35 % → 71,57 % Top-1). Einmalige Messung auf den unberührten Held-Out-Sets (`futo_swipe_en_300` / `futo_swipe_de_300`): **EN 75,67 % Top-1 / 84,67 % Top-3** (`p95 = 13,56 ms`), **DE 77,00 % Top-1 / 85,33 % Top-3** (`p95 = 13,51 ms`). `es` und `fr` bleiben auf geometrischem DTW, bis reale Datensätze das Gate belegen. Live-Vorschau und Commit nutzen identisch `decodeFused(...)`.

---

## 3. Getrennte Vorhersage- & Recall@10-Metriken (`v2.12`, Held-Out 2k DE/EN)

| Aufgabe | Sprache | Stand | Top-1 | Top-3 | Recall@10 | Delta Top-1 |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| Nächstes Wort (`NEXT`) | **DE** | Vorher (nur Bigramme) | 11,31 % | 19,69 % | 29,31 % | — |
| Nächstes Wort (`NEXT`) | **DE** | **v2.12 (+ Trigramm-Wire)** | **14,40 %** | **23,35 %** | **32,98 %** | **+3,09 pp** |
| Präfix 2 Zeichen (`PREFIX2`) | **DE** | Vorher | 17,65 % | 37,52 % | 53,20 % | — |
| Präfix 2 Zeichen (`PREFIX2`) | **DE** | **v2.12 (Linear-Rerank + Tri)** | **22,37 %** | **43,44 %** | **53,24 %** | **+4,72 pp** |
| Auslassung (`OMIT`) | **DE** | Vorher | 30,60 % | 48,09 % | 54,10 % | — |
| Auslassung (`OMIT`) | **DE** | **v2.12 (Linear-Rerank + Guard)** | **40,98 %** | **53,01 %** | **66,12 %** | **+10,38 pp** |
| Buchstabendreher (`TRANSP`) | **DE** | Vorher → **v2.12** | 63,48 % → **66,29 %** | — | 68,54 % → **70,22 %** | **+2,81 pp** |
| Nächstes Wort (`NEXT`) | **EN** | Vorher (nur Bigramme) | 12,84 % | 22,76 % | 33,56 % | — |
| Nächstes Wort (`NEXT`) | **EN** | **v2.12 (+ Trigramm-Wire)** | **16,57 %** | **26,90 %** | **37,76 %** | **+3,73 pp** |
| Präfix 2 Zeichen (`PREFIX2`) | **EN** | Vorher | 16,99 % | 37,70 % | 56,99 % | — |
| Präfix 2 Zeichen (`PREFIX2`) | **EN** | **v2.12 (Linear-Rerank + Tri)** | **23,66 %** | **47,34 %** | **57,20 %** | **+6,67 pp** |
| Auslassung (`OMIT`) | **EN** | Vorher | 27,01 % | 47,70 % | 52,30 % | — |
| Auslassung (`OMIT`) | **EN** | **v2.12 (Linear-Rerank + Guard)** | **37,36 %** | **60,34 %** | **70,69 %** | **+10,35 pp** |
| Buchstabendreher (`TRANSP`) | **EN** | Vorher → **v2.12** | 65,38 % → **73,08 %** | — | 80,77 % → **85,16 %** | **+7,70 pp** |

## 4. Gemischtsprachiges Diktat DE/EN (`MixedDeEnDictationEvalTest`, 25 Fälle)

- Vorher (`24/25`, **96,0 %**): `mx_19` ließ den Stotterer `"ich ich habe das das Review"` wegen pauschaler Erhaltung von `"das das"` durch.
- Nachher (`25/25`, **100,0 %**): `"das das"` bleibt nur noch unmittelbar nach `"dass"` erhalten (`"dass das das Ziel ist"`). Bestehende 30+30 Diktat-Eval-Suite (`DictationEvalSuiteTest`): 100 % Entitäten, 0 % Halluzinationen, 0 % Füllwörter, 100 % Selbstkorrektur, 100 % Prompt-Injection-Block (`p50 = 0,37 ms`).

---

## 5. Alltagsdetails & Gefühlte Geschwindigkeit (`v2.12`, Schritt 2.5)

- **Main-Thread-Entlastung (`TextInputContextRefreshExt.kt`):**
  - *Vorher:* `trigramTableProvider` (lädt & entpackt `assets/ngrams/*_tri.tsv.gz`) und `touchOffsetStoreProvider?.offsetsSnapshot()` liefen synchron auf dem UI-/Main-Thread vor `withContext(Dispatchers.Default)` (`EverydayPolishAndPerfTest` belegte `1` synchronen Aufruf).
  - *Nachher:* Beide Provider laufen strikt innerhalb von `withContext(Dispatchers.Default)` (`0` Aufrufe auf dem Caller-/Main-Thread).
- **Allokationsreduktion auf dem Tasten-Hot-Path:**
  - `secondaryOfflinePacksSnapshot`: gibt `emptyMap()` zurück, wenn keine Zweitsprache aktiv ist (kein `buildMap` pro Tastendruck).
  - `contextKey`: vor dimensionierter `StringBuilder(256)` ohne `enabledLocales.joinToString(",")`-Zwischenstring.
  - `TextInputTypingAndKeysExt.kt`: indizierte Schleife statt `firstOrNull { ... }`-Closure bei jedem Buchstabendruck.
- **Laufzeiten (`EverydayPolishAndPerfTest`):** `TextInputCoordinator`-Init `p50 = 0,036 ms`, `SuggestionEngine` `p50 = 0,116 ms / p95 = 0,639 ms` (Steady-State 2k-Satz-Harness: DE `p50 = 0,040 ms / p95 = 0,340 ms`, EN `p50 = 0,035 ms / p95 = 0,215 ms`).
- **Audit Alltagsfunktionen:** OTP-Chip (`extractOtpFromClipboard`), Clipboard-Chip nach Kopieren (`ClipboardSessionController`), Leertasten-Cursorsteuerung (`moveCursor2D`), Backspace-Wort-Wischen (`adjustBackspaceSwipeSelection`), Undo/Redo (`performUndo`/`performRedo`), Auto-Space/Doppelleertasten-Punkt (`handleSpace`) alle vorhanden, verdrahtet und per Unit-Tests grün. Lazy-Loading, `ON_STOP` und `ACTION_SCREEN_OFF`-Entladung unverändert.
