# Qualitäts-Baseline (`docs/QUALITY_BASELINE.md`)

Stand: `2026-12-27` · Aufgabe: **T0.2** · Suite: [`QualityHarnessTest.kt`](../app/src/test/java/com/tapwing/keyboard/quality/QualityHarnessTest.kt)

> **Abgrenzung:** Reproduzierbare JVM-Baseline auf `main` (`97b5e31`) **vor** Änderungen an Tipp- oder Wisch-Engine in Phase 1. Synthetische und echte Daten sind strikt getrennt. Die Baseline enthält **keinen** Gboard-Vergleich und ersetzt keine Geräte- oder Blindtests (`docs/OWNER_TODO.md`).

## 1. Datensätze & Seeds

| Datensatz | Art | Umfang | Quelle / Lizenz |
| --- | --- | ---: | --- |
| `tatoeba_de_2000.tsv.gz` | Held-Out-Sätze DE (`id % 10 == 9`) | 2.000 Sätze | Tatoeba (`CC-BY-2.0-FR`, Seed `20261227L`) |
| `tatoeba_en_2000.tsv.gz` | Held-Out-Sätze EN (`id % 10 == 9`) | 2.000 Sätze | Tatoeba (`CC-BY-2.0-FR`, Seed `20261228L`) |
| `futo_swipe_en_300.jsonl.gz` | **Echte** menschliche Swipe-Spuren EN | 300 Spuren | `futo-org/swipe.futo.org` (`MIT`, `swipe-5/layouts/qwerty.json`) |
| Synthetic DE (QWERTZ) | **Synthetische** Swipe-Spuren | 20 Spuren | Deterministischer Pfadgenerator (`TypingCorpus.kt`) |
| Synthetic EN (QWERTY) | **Synthetische** Swipe-Spuren | 20 Spuren | Deterministischer Pfadgenerator (`TypingCorpus.kt`) |

**Wichtiger Hinweis (D0.2):** Die bestehenden Bigramm-Tabellen (`app/src/main/assets/ngrams/{de,en}.tsv.gz`) wurden vor Einführung des `id % 10 == 9`-Held-Out-Splits erzeugt. Ab **T1.4** schließen alle N-Gramm- und Wörterbuch-Builds die exakten IDs aus `tatoeba_{de,en}_2000.tsv.gz` aus.

Rauschparameter (`TouchNoiseSimulator`, `NoiseConfig` Default):
- `tapSigmaRatio = 0.24` (gaußsche Streuung relativ zu Tastenbreite/-höhe)
- `omissionProb = 0.025`, `transpositionProb = 0.025`
- `missingSpaceProb = 0.02`, `accidentalSpaceProb = 0.015`, `missedSpacebarProb = 0.015`

## 2. Tippqualität (Bundled 40k-Wörterbuch + 30k-Bigramme)

| Sprache | Sätze | Tokens | WER (nach Autokorrektur) | Fehlkorrekturrate (saubere Wörter) | Top-1 (Chip/Keep) | Top-3 (Chip/Keep) | Keystroke Savings | Latenz p50 | Latenz p95 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **DE** (`qwertz`) | 2.000 | 13.219 | **16,49 %** | **0,48 %** | 27,85 % | 29,00 % | 36,58 % | 0,025 ms | 0,297 ms |
| **EN** (`qwerty`) | 2.000 | 15.144 | **13,90 %** | **0,33 %** | 24,16 % | 25,24 % | 36,36 % | 0,022 ms | 0,165 ms |

*Hinweis zu Top-1/Top-3:* Bewertet wird `autoChip?.text ?: chips.firstOrNull()?.text ?: typedText` gegen das Zielwort. Bei bereits gültigen Wörtern liefert `SuggestionEngine` häufig keinen Echo-Chip, sondern Suffix-/Vorschlagskandidaten, wodurch diese Rohmetrik konservativ ausfällt; sie dient primär als deterministischer Regressionsanker neben WER, Fehlkorrekturrate und Keystroke Savings.

## 3. Wischqualität (Geometrischer DTW-Decoder, Bundled 40k-Wörterbuch)

| Sprache | Art | Spuren | Top-1 | Top-3 | Latenz p50 | Latenz p95 |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| **EN** (`futoQwerty`) | **Echt (FUTO)** | 300 | **54,00 %** | **64,67 %** | 0,858 ms | 2,719 ms |
| **DE** (`qwertz`) | Synthetisch | 20 | 100,00 % | 100,00 % | 0,908 ms | 2,205 ms |
| **EN** (`qwerty`) | Synthetisch | 20 | 100,00 % | 100,00 % | 0,735 ms | 1,523 ms |

Die große Lücke zwischen synthetischen Traces (100 %) und echten menschlichen FUTO-Traces (54,0 % Top-1) belegt den Bedarf für das neuronale Swipe-Modell (**T1.5**).

## 4. CI-Regressions-Gate

Die Schwellenwerte liegen in [`baseline_thresholds.json`](../app/src/test/resources/quality/baseline_thresholds.json). `QualityHarnessTest.evaluateAndCheckQualityBaseline()` läuft automatisch in `:app:testPlayDebugUnitTest` / `:app:testFossDebugUnitTest` und **lässt die CI fehlschlagen**, sobald eine Metrik um mehr als **1,0 Prozentpunkt** schlechter wird (`werAfterAutocorrect` +0,01, `falseCorrectionRate` +0,01, `top1Accuracy` −0,01, `top3Accuracy` −0,01, `keystrokeSavings` −0,01, Swipe `top1`/`top3` −0,01).

Gates dürfen nie nachträglich gesenkt und Testkorpora nie an die Implementierung angepasst werden.
