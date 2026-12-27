# DE/EN Typing & Geometric Swipe Benchmark — Synthetic JVM Baseline (A09 / A10)

**Stand:** `2026-12-26` · Branch: `fix/audit-wave-df-benchmarks-and-emulator-qa`
**Suite:** [`TypingAndSwipeQualityBenchmarkTest.kt`](../app/src/test/java/com/tapwing/keyboard/TypingAndSwipeQualityBenchmarkTest.kt)

> **Abgrenzung:** Dies ist eine reproduzierbare **synthetische JVM-Baseline** (ohne echtes Touch-Display, ohne menschliche Tippfehlerverteilung und ohne Gboard-Vergleich). Sie dient als Regressionsanker, bevor `microRerankerProvider` (A09) oder `NeuralSwipeDecoder` / `SknnSwipeModelRunner` (A10) überhaupt hinter einem Flag aktiviert werden.

## 1. A09 — Typing Suggestions, Autocorrect & Undo (`SuggestionEngine` + `UndoManager`)

- **Erfasste Metriken (gemessen, 16 Abfragen + 8 gültige Wörter):**
  - `fruhstuck` → `Frühstück`, `gruße` → `Grüße` / `Gruß` / `große`, `morg` → `morgen`
  - `dont` → `don't`, `cant` → `can't`, `tomorow` → `tomorrow`, `recieve` → `receive`, `definately` → `definitely`, `teh` → `the`
  - **EN-Tippfehler-Trefferquote:** `6/6` (`100 %`)
  - **Falsche Autokorrekturen auf gültigen Wörtern** (`Bahnhof`, `große`, `Entschuldigung`, `Straße`, `meeting`, `schedule`, `privacy`, `keyboard`): **`0/8`** (`0 %`)
  - Vollständige Einzelwörter ohne vorheriges Wort (`viele`, `hallo`, `danke`, `bitte`, `hello`, `thanks`, `please`) gaben leer zurück (`9/16` nicht-leer), keine falsche Ersetzung.
  - **1-Tap-Undo & Feldwechsel-Clear (`UndoManager`):** `PASS`
  - **Latenz:** `p50 = 0.306 ms`, `p95 = 4.108 ms`

## 2. A10 — Geometric Swipe Decoder (`SwipeGestureDecoder.decodeSwipe`)

- **Datensatz:** 40 deterministisch synthetisierte Finger-Traces (20 DE auf QWERTZ, 20 EN auf QWERTY, inkl. kurzer Wörter, Doppelbuchstaben wie `hallo`/`hello`/`better`/`immer` und Richtungswechseln).
- **Gemessene Ergebnisse:**
  - **Top-1:** `31/40` (`77.5 %`)
  - **Top-3:** `31/40` (`77.5 %`)
  - **Latenz:** `p50 = 0.451 ms`, `p95 = 1.775 ms`

## 3. Entscheidung zu optionalen KI-Modulen
- **`microRerankerProvider` (A09):** bleibt standardmäßig `null` bis ein menschlicher/realistischer DE/EN-Tippdatensatz eine Verbesserung ohne Anstieg falscher Autokorrekturen belegt.
- **`NeuralSwipeDecoder` / `SknnSwipeModelRunner` (A10):** bleiben experimentell/unverdrahtet bis ein gehaltener echter Touch-Datensatz das geometrische DTW-Baseline-Ergebnis auf Zielhardware ohne Latenz-/RAM-Regression übertrifft.
