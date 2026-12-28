# Architekturentscheidungen (`docs/DECISIONS.md`)

Stand: `2026-12-28`

Verbindliche Prioritätenfolge bei Mehrdeutigkeiten (`TAPWING_AUDIT_2026-12-27.md` §0):

**Datenschutz > Stabilität > Tippqualität > Funktionsumfang**

---

## D0.1 — Branch-Status & Integration vor Phase 0 (T0.1)

- **Befund:** Auf `main` (`eb76121`) sind alle vier Audit-Wellen bereits per PR gemerged:
  - Wave A (`#498`, Commit `0bb09e7`)
  - Wave B (`#502`, Commit `ff920ec`)
  - Wave C/E (`#500`, Commit `545c854`)
  - Wave D/F (`#501`, Commit `eb76121`)
- **Entscheidung:** Kein erneuter Rebase oder Doppel-Merge der lokalen Wave-A/B/C/E/D/F-Stände. Der einzige offene Branch `origin/chore/release-v2.11.2-c32` (PR `#497`, Commit `2999b7e`) betrifft ein Release und wird gemäß Auftrag **nicht** gemerged, sondern in `docs/OWNER_TODO.md` dokumentiert.
- **Abwägung:** Verhindert doppelte Commits und hält Release-Verantwortung klar beim Eigentümer.

## D0.2 — Held-Out-Split für Qualitäts-Korpora (T0.2 / T1.4)

- **Kontext:** Die gebündelten DE/EN-Bigramm-Tabellen (`app/src/main/assets/ngrams/{de,en}.tsv.gz`) und künftige Trigramm-/Wörterbuch-Builds in T1.4 stammen aus Tatoeba-Satzexporten (`CC-BY-2.0-FR`).
- **Entscheidung:** Der Qualitäts-Harness (T0.2) zieht für DE und EN jeweils 2.000 deterministische Held-Out-Sätze über ein festes ID-Partitionierungsschema (`sentence_id % 10 == 9`, sortiert nach ID, gefiltert auf 4–14 alphabetische Wörter ohne `Tom`/`Mary`-Platzhalter). Die exakten Satz-IDs werden als `id\tsentence` in `app/src/test/resources/quality/tatoeba_{de,en}_2000.tsv.gz` gespeichert. Ab T1.4 müssen alle N-Gramm- und Wörterbuch-Builds diese Satz-IDs zwingend ausschließen.
- **Hinweis zur Baseline:** Da die bestehenden Bigramme auf `main` vor Einführung dieses Held-Out-Splits erzeugt wurden, kann die T0.2-Baseline noch Überschneidungen mit den Bigrammen enthalten; T1.4 baut die N-Gramme strikt ohne diese IDs neu auf und dokumentiert Vorher/Nachher transparent in `docs/QUALITY_RESULTS.md`.
- **Abwägung:** Reproduzierbare, lizenzsaubere Trennung zwischen Training und Evaluation ohne manuelles Kuratieren oder nachträgliches Anpassen von Testkorpora.

## D2.3 — Offene Wörterbuch-Importformate beim Umstieg (T2.3)

- **Gboard:** Unterstützt `.zip` und `# Gboard Dictionary version:1`-TSV (bestehend).
- **HeliBoard / OpenBoard / AOSP:** Unterstützt `word=...,f=...,locale=...,shortcut=...`-Exporte, `# HeliBoard`/`# OpenBoard`-Header sowie TSV/CSV/Klartext.
- **SwiftKey:** SwiftKey bietet kein offen dokumentiertes Rohformat für sein geschlossenes Cloud-Sprachmodell. Unterstützt werden ausschließlich offene JSON-Wortexporte (z. B. aus GDPR-/Microsoft-Datenexporten: Top-Level-Array, `user_words`, `dynamic_lm`, `entries`, `swiftkey_data`) sowie Klartext/CSV. Geschlossene Binärformate werden bewusst nicht reverse-engineered.

## D3.2 — Ausnahmen für reine Datentabellen & Paket-Splits (Phase 3)

- **Entscheidung:** Jede Logik-Quelldatei unter `app/src/main/` liegt nach Abschluss der Phase-3-Splits (`#518`–`#531`) bei maximal 600 Zeilen. Genau **5 reine Daten-, Theme- bzw. Katalogtabellen** sind explizit von der 600-Zeilen-Grenze ausgenommen, da ein künstliches Zerlegen nur deklarative Konstanten oder Wörterbuchdaten fragmentieren würde:
  1. `app/src/main/java/com/tapwing/keyboard/ai/LocalModelCatalog.kt` (1.305 Zeilen)
  2. `app/src/main/java/com/tapwing/keyboard/ui/theme/TapwingTheme.kt` (1.080 Zeilen)
  3. `app/src/main/java/com/tapwing/keyboard/ui/keyboard/KeyboardModels.kt` (944 Zeilen)
  4. `app/src/main/java/com/tapwing/keyboard/dictionary/LanguageVocabularies.kt` (764 Zeilen)
  5. `app/src/main/java/com/tapwing/keyboard/dictionary/LanguageNextWordsData.kt` (635 Zeilen)
- **Abgeschlossene Paket-Splits (alle `play`+`foss`-Builds, Tests, Lint, Kover ≥ 70 % und R8-Smoke grün):**
  - P3.4–P3.10 Einzelmodule: `VoiceSessionCoordinator` (`#518`), `TextInputCoordinator` (`#519`), `AdaptiveDictionaryStore` (`#520`), `SuggestionStrip` (`#521`), `EmojiPanel` (`#522`), `TapwingVoiceController` (`#523`), `ClipboardPanel` (`#524`).
  - Paket-Splits 1–7/7: `ime/` (`#525`), `ui/keyboard/` (`#526`), `dictionary/` (`#527`), `voice/` (`#528`), `ai/` (`#529`), `settings/` (`#530`), `data/` + `clipboard/` (`#531`).
- **Allowlist-Invarianten erhalten:** `HttpURLConnection` / `OkHttpClient` verbleiben strikt in den zentralen Allowlist-Dateien (`CloudConsentEnforcementTest.kt`); `KeyCap.kt`/`KeyCapTouchModifiers.kt` halten `pointerInput` stabil auf `keyIdentity`; Lazy-Loading und `ACTION_SCREEN_OFF`-Entladung bleiben unverändert.
- **Toter Code / Ressourcen (`#532`):** 158 in `playDebug` und `fossDebug` verifiziert ungenutzte `strings.xml`-Einträge über alle 9 Locales entfernt (1.422 Einträge; Lint-Warnungen Debug 241 → 78, Release 239 → 76 bei 0 Fehlern und leerer `app/lint-baseline.xml`).

## D4.1 — Systemadaptive Defaults & Upgrade-Erhalt (`2.12.0`)

- **Neuinstallationen:** `darkMode = DarkModePreference.SYSTEM`, `themeMode = ThemeMode.DYNAMIC` ab Android 12 (API 31+, sonst `ThemeMode.SLATE`), `enabledLocales` aus `LocaleList.getDefault()` und `showSpacebarLanguageLabel = (enabledLocales.size > 1)`.
- **Bestandsnutzer (2.11.1):** Über `DEFAULTS_MIGRATION_VERSION = 1` bleiben bestehende Nutzer unverändert: Bei nicht-leerem DataStore ohne Migrations-Stempel werden fehlende Alt-Schlüssel auf `SLATE`, `DARK`, `showSpacebarLanguageLabel = false` gesetzt; explizit gespeicherte Werte werden niemals überschrieben.
- **Gemessen belassen:** `showGermanUmlautKeys = false` (−9 % Tastenbreite auf 400 dp bei 11 statt 10 Tasten), `roundedExpressiveKeys = true` (identische Slot-Hitbox von 53 dp wie klassische Rechtecke; `classicRectKeys` bleibt 1-Tap-Option), `longPressDelayMs = 280 ms` (über Rollover-Dauer, unter AOSP-Standard).
- **`dictationProvider = GROQ_API`:** Verifiziert fail-closed über `CloudProviderPolicy.consentOrNull(...)` + API-Key-Prüfung; Test `defaultGroqDictationProviderNeverSendsDataWithoutConsent` sichert dies dauerhaft ab. Vollständige Tabelle: [`docs/DEFAULTS.md`](DEFAULTS.md).

## D4.2 — Swipe-Decoding-Tuning (`2.12.0`, Schritt 2.2)

- **Methode:** Hyperparameter (`beamWidth`, `lengthNormAlpha`, `priorWeight`, `MAX_TRIE_WORDS`) ausschließlich auf strikt disjunkten FUTO-`swipe-5`-Splits (`n=986` EN nach Entfernen von 14 überlappenden IDs, `n=1.094` DE) optimiert; Held-Out-Sets (`futo_swipe_en_300`, `futo_swipe_de_300`) einmalig danach gemessen.
- **Gewählte Parameter:** `beamWidth = 32`, `lengthNormAlpha = 0.0`, `priorWeight = 0.8`, Trie-Cap `80.000` (EN/Default) bzw. `150.000` (DE wegen Komposita/Flexion), `IdentityHashMap<TrieNode, BeamState>` ohne String-Allokationen im CTC-Beam-Loop sowie Ausschluss eindeutiger Vor-1996-Kurz-Vokal-`ß`-Schreibweisen (`PRE_1996_GERMAN_SS_WORDS`) im DE-Swipe-Trie (legitime `ß`-Wörter wie `Straße`, `Maße`, `Buße`, `groß`, `weiß`, `Fuß`, `Gruß`, `Spaß` bleiben erhalten).
- **Ergebnisse (unberührtes Held-Out):** EN Top-1 **72,67 % → 75,67 %** (+3,00 pp; Top-3 **78,33 % → 84,67 %**, `p95 = 13,56 ms`), DE Top-1 **72,00 % → 77,00 %** (+5,00 pp; Top-3 **78,67 % → 85,33 %**, `p95 = 13,51 ms`; In-Pack 81,91 % Top-1 / 90,78 % Top-3).
- **Ehrliche Einordnung zum 85-%-EN-Top-1-Ziel:** Mit den eingefrorenen 2,1-MB-`SKNN`-v1-Gewichten ist **75,67 % Top-1** (84,67 % Top-3) auf realen menschlichen Spuren das saubere Pareto-Optimum unter `p95 <= 15 ms` lokal. Für 85 %+ Top-1 auf realem EN wären neu trainierte Encoder-Gewichte nötig; der Opt-in-`SwipeTraceRecorder` schafft die Grundlage dafür.

## D4.3 — Reines Kotlin-Linear-Re-Ranking & Trigramm-Verdrahtung statt Binär-Ranker (`2.12.0`, Schritt 2.3)

- **Befund:** `TrigramTable.nextWordScores` war in `assets/ngrams/*_tri.tsv.gz` bereits gebündelt und von `TapwingInputMethodService.trigramCache` geladen, wurde in `SuggestionEngine` aber gar nicht genutzt. Außerdem sortierte `SuggestionEngineWordRankExt` Fuzzy-Treffer primär nach roher Edit-Distanz und blockierte Korrekturen bei Erreichen des 3-Chip-Limits oder durch seltene 150k-Pack-Einträge (`dak`, `faut`).
- **Entscheidung:** Verdrahtung des bestehenden `TrigramTable` in `SuggestionEngine` / `TextInputContextRefreshExt` plus deterministisches lineares Re-Ranking (Distanz + `ln1p(freq)` + Bigramm + Trigramm + Touch-LL) und seltene-Wörter-Guard (`100x` + `freq >= 1000`, `dist <= 1.05`).
- **Warum kein separates ML-Ranker-Asset:** Diese 0-Byte-Lösung übertrifft das `+3 pp`-Top-1-Gate in **beiden** Sprachen sofort (`NEXT` DE +3,09 pp / EN +3,73 pp; `PREFIX2` DE +4,72 pp / EN +6,67 pp; `OMIT` DE +10,38 pp / EN +10,35 pp) bei `p95 = 0,22–0,34 ms`, Keystroke Savings **39,16 % DE / 39,09 % EN** und FC `0,13 %` (DE) / `0,21 %` (EN). Ein zusätzliches Binärmodell würde APK-Größe und Komplexität ohne erkennbaren Zusatznutzen erhöhen.
