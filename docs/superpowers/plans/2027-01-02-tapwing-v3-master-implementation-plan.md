# Tapwing v3.0 Master-Implementierungsplan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tapwing auf `v3.0` heben — null Live-Bugs, `< 95 MB` IME-RAM, 120-Hz-flüssig, echtes Offline-Streaming-Diktat mit DACH-Code-Switching, Gboard/SwiftKey-überlegenes Tippen & Wischen sowie unsichtbare, einsteigerfreundliche Alltags-Innovationen ohne Feature-Overload.

**Architecture:** 6 unabhängig auslieferbare Wellen (je 1 Feature-Branch + 1 signierter DCO-Commit + 1 PR). Alle Logik-Änderungen werden als reine, JVM-testbare Einheiten gekapselt (`<= 600` Zeilen pro Datei); native Modelle laufen strikt isoliert im `:ai`-Prozess (`IsolatedAiService`), `mmap`-Wörterbücher entlasten den Dalvik-Heap um ~80 MB, und ein Watchdog-geschützter Hardware-Probe schaltet NPU/GPU nur auf stabilen Treibern frei.

**Tech Stack:** Kotlin `2.5.0`, Jetpack Compose BOM `2026.12.00`, AGP `9.5.3`, Sherpa-ONNX `2.0.3` (Offline + Online Streaming + Qwen3-ASR), LiteRT-LM `0.21.0+`, `MappedByteBuffer` (`.twdict`/`.twngram`), AndroidX Window/Autofill/ProfileInstaller, Kover (`>= 70 %`), `play` + `foss` Flavors.

**Spec:** [2027-01-02-tapwing-audit-and-market-analysis.md](2027-01-02-tapwing-audit-and-market-analysis.md)

## Global Constraints

- **Git & PRs:** Branch von `main`, niemals direkt auf `main` committen; 1 signierter Commit pro PR (`git commit -s`, DCO). Release-Workflows, Signing-Keys, Play-Production-Track und Branch-Protection bleiben unberührt (`AGENTS.md`).
- **Lizenz & Provenienz:** Jede `.kt`-Datei unter `app/src/` beginnt mit dem kanonischen MIT-Lizenzkopf (siehe `AGENTS.md`). Neue Bibliotheken/Modelle in `OpenSourceLicensesCatalog.kt` und `docs/provenance.md` eintragen. Modell-Downloads in `LocalModelCatalog.kt` per URL/Commit, `exactSizeBytes`, SHA-256 und Lizenz pinnen (`DownloadIntegrityVerifier` erhalten).
- **Code-Sicherheit:** Kein unsicheres `!!` in `app/src/main/`. In `suspend`-Pfaden immer `runCatchingCancellable` und `delay` statt `runCatching` und `Thread.sleep`. Neue/refaktorierte Dateien `<= 600` Zeilen.
- **Compose-Invarianten:** In `KeyCap.kt` bleibt `pointerInput` ausschließlich auf `keyIdentity` gekeyt (`rememberUpdatedState` für dynamische Zustände). Keine Snapshot-Reads in `onGloballyPositioned`. Overlays isoliert (`KeyboardOverlays.kt`).
- **Datenschutz:** Jeder Cloud-Aufruf wird durch `CloudProviderPolicy.isConsentValid(...)` gegated. In `privateEditor`, `incognitoMode` oder `IME_FLAG_NO_PERSONALIZED_LEARNING` niemals Wörter lernen, keinen umgebenden Text/Vokabular lesen oder senden, keine Zwischenablage speichern.
- **Akku & Lifecycle:** Native Sprach-/LLM-Modelle niemals in `TapwingInputMethodService.kt` vorwärmen (nur auf Mikrofon-Tipp). `ON_STOP` in `onFinishInputView()` und sofortiges Entladen auf `ACTION_SCREEN_OFF` erhalten. Endlos-Animationen über `PowerEfficiencyPolicy` steuern.
- **FOSS-Freiheit & Play-Gates:** Flavor `foss` bleibt 100 % frei von Google-/Play-/Vendor-NPU-Abhängigkeiten (`NpuFossFreedomTest`, `check-flavor-network-audit.py`: `0` Hosts). Alle 64-Bit-`.so` in `playRelease.aab` erfüllen `p_align >= 16384`. Kover Core-Logic-Coverage `>= 70 %`.
- **Lokalisierung:** Alle neuen/geänderten sichtbaren UI-Strings in allen 9 App-Sprachen pflegen (`en`, `de`, `es`, `fr`, `it`, `nl`, `pl`, `pt`, `tr`).
- **Markenrecht (`TRADEMARKS.md`):** Anbieternamen nur in Engine-Pickern und Datenschutzhinweisen, niemals als Feature-Namen.

## Review Focus

1. **Center-Slot-Sortierung bei 1, 2, 3+ Vorschlägen & Smart-Fill/OTP-Overrides** — Rang #1 darf niemals verloren gehen oder angepinnte OTP-/Autofill-Pills verschieben (abgesichert in **Wave 1, Task 1**).
2. **Privat-/Inkognito-/Passwort-Isolation über alle neuen Features** — `AutoDiffLearner`, `AppStyleProfile`, Smart Paste 2.0 und Streaming-Diktat dürfen in privaten Feldern weder Daten persistieren noch Kontext/Hotwords speichern oder senden (abgesichert in **Wave 3, Task 9** und **Wave 5, Task 14**).
3. **`mmap`-Wörterbuch bei korrupter/abgeschnittener Datei oder Direct-Boot-Lock** — Muss lautlos auf `.tsv.gz` zurückfallen, ohne den Main-Thread zu blockieren oder zu crashen (abgesichert in **Wave 2, Task 4**).
4. **Race zwischen Streaming-ASR und Final-Refinement bei schnellem Stopp/Abbruch/Feldwechsel** — Darf niemals Text doppelt einfügen, native Streams leaken oder ins falsche Feld schreiben (`editorGeneration` + `VoiceSessionLifecycleGuard`, abgesichert in **Wave 3, Task 6**).
5. **NPU/GPU-Treiber-Hang oder nativer Crash im `:ai`-Prozess** — 5-s-Watchdog + Crash-Sentinel pro `(Build.FINGERPRINT, litertlmVersion)` müssen defekte Backends dauerhaft sperren und auf CPU ausweichen, ohne die Tastatur einzufrieren (abgesichert in **Wave 5, Task 17**).

---

## Wave 1 — Live-Device-P0/P1-Fixes & Einsteiger-Perfektion (PR #1)

**Branch:** `git switch -c fix/v3-wave1-consumer-ux origin/main`

### Task 1: Vorschlagsleiste — Center-Slot-Reihenfolge & klares Leertasten-Signal

**Files:**
- Create: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/SuggestionStripSlotOrder.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/SuggestionStripCells.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/ui/keyboard/SuggestionStripSlotOrderTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  internal data class SuggestionSlot(
      val chip: SuggestionChip,
      val originalRank: Int,
      val isPrimaryCenter: Boolean,
      val showAutoCommitIndicator: Boolean
  )

  internal fun arrangeSuggestionSlots(
      suggestions: List<SuggestionChip>,
      autoCorrectActive: Boolean
  ): List<SuggestionSlot>
  ```
- Consumes: `com.tapwing.keyboard.dictionary.SuggestionChip`.

- [ ] **Step 1: Write the failing unit tests**

Create `SuggestionStripSlotOrderTest.kt` covering:
- `arrangeThreeSuggestionsPlacesRankZeroInCenter()` — input `[geht, ghetto, ghettos]` returns `[ghetto (rank=1, center=false), geht (rank=0, center=true), ghettos (rank=2, center=false)]`.
- `arrangeTwoSuggestionsPlacesRankZeroInSecondSlotOrLeftConsistently()` — input `[geht, ghetto]` keeps `rank=0` bolded as `isPrimaryCenter = true`.
- `arrangeOneSuggestionIsCenteredAndPrimary()` — single item has `isPrimaryCenter = true`.
- `smartFillAndOtpNeverReordered()` — if any chip has `isSmartFill || isOtp`, preserve exact order `[0, 1, 2]` with `showAutoCommitIndicator = false`.
- `autoCommitIndicatorOnlyWhenCorrectionOrGrammarAndAutoCorrectActive()` — `showAutoCommitIndicator = true` only on `isPrimaryCenter` when `autoCorrectActive && (chip.isCorrection || chip.isGrammarFix)`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.ui.keyboard.SuggestionStripSlotOrderTest'`
Expected: FAIL (`Unresolved reference: arrangeSuggestionSlots`).

- [ ] **Step 3: Implement `SuggestionStripSlotOrder.kt` and wire into `SuggestionStripCells.kt`**

Implement pure `arrangeSuggestionSlots(...)` in `SuggestionStripSlotOrder.kt` (no Android/Compose imports). In `SuggestionStripCells.kt:228-296`, replace raw `suggestions.forEachIndexed` highlighting (`suggestions.size >= 3 && index == 1`) with `val slots = remember(suggestions, autoCorrectActive) { arrangeSuggestionSlots(suggestions, autoCorrectActive) }`. Use `slot.isPrimaryCenter` for bold/keyText color and draw a subtle `2.dp` rounded accent indicator under the center word when `slot.showAutoCommitIndicator` is true. Pass `autoCorrectActive = prefs.autoCorrect && prefs.autoCorrectStrength != AutoCorrectStrength.OFF` from `SuggestionStrip.kt`.

- [ ] **Step 4: Run focused tests and verify**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.ui.keyboard.SuggestionStripSlotOrderTest' --tests 'com.tapwing.keyboard.SuggestionEngineTest'`
Expected: PASS.

- [ ] **Step 5: Commit Wave 1 Task 1 checkpoint (or squash into Wave 1 PR commit at end of Task 3)**

```bash
git add app/src/main/java/com/tapwing/keyboard/ui/keyboard/SuggestionStripSlotOrder.kt \
  app/src/main/java/com/tapwing/keyboard/ui/keyboard/SuggestionStripCells.kt \
  app/src/main/java/com/tapwing/keyboard/ui/keyboard/SuggestionStrip.kt \
  app/src/test/java/com/tapwing/keyboard/ui/keyboard/SuggestionStripSlotOrderTest.kt
```

---

### Task 2: Alle Live-Clipping-, Jargon-, Duplikat- & Übersetzungs-Fixes

**Files:**
- Modify: `app/src/main/res/values/strings.xml`, `app/src/main/res/values-de/strings.xml` (+ alle 7 weiteren `values-*/strings.xml`)
- Modify: `app/src/main/java/com/tapwing/keyboard/settings/SettingsDictationScreen.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/settings/SettingsAboutAndLicensesScreen.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/settings/SettingsLanguagesAndEmojiScreens.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/settings/SettingsWritingAidScreen.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/settings/SettingsScreens.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/ToolsGridPanel.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/SuggestionStripVoice.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/InlinePanels.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/TranslatePanel.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/EmojiPanelHeaderBar.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/TapwingKeyboardRootFloating.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/CloudAiClient.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/settings/Wave1ConsumerPolishTest.kt`

**Interfaces:**
- Produces: Pure helper `resolveDictationPrivacyFooter(cloudActive: Boolean, providerLabel: String?): DictationPrivacyNotice` in `SettingsDictationScreen.kt` (no contradictory local copy when cloud is active).

- [ ] **Step 1: Write the failing test `Wave1ConsumerPolishTest.kt`**

Assert:
- `resolveDictationPrivacyFooter(cloudActive = true, providerLabel = "Groq")` returns Cloud notice containing `"Groq"` and NOT `"Alles bleibt auf deinem Handy"`.
- `resolveDictationPrivacyFooter(cloudActive = false, providerLabel = null)` returns Local notice.
- All 9 `strings.xml` files resolve `appearance_dark_system`, `about_foss_mit`, `about_releases_changelog`, `edit_cut`, `emoji_tab_reactions_short` cleanly; German `appearance_dark_system` length `<= 8` chars (`"System"`), German `clip_scan_photo` and `summary_clipboard_on` do NOT contain `"OCR"`.
- `ToolsGridPanel` page builder excludes items already pinned in `quickBarActions` and produces `<= 2` pages with no orphan `< 3`-item trailing page.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.settings.Wave1ConsumerPolishTest'`
Expected: FAIL.

- [ ] **Step 3: Apply all verified UI/copy fixes**

Exact fixes (one per live finding):
1. `values-de/strings.xml:261`: `appearance_dark_system` → `"System"` (fixes `✓ Systemstandar`).
2. `SettingsLanguagesAndEmojiScreens.kt`: format `System (Deutsch)` without nested parentheses.
3. `SettingsAboutAndLicensesScreen.kt:112,163`: replace hardcoded English strings with `R.string.about_foss_mit` / `R.string.about_releases_changelog` across all 9 locales.
4. `SettingsDictationScreen.kt` & `values-*/strings.xml`: render dynamic `resolveDictationPrivacyFooter(...)`; hide `voice_dialect_text_only_note` unless dialect picker is visible.
5. `values-*/strings.xml`: replace `"OCR"` in consumer subtitles (`clip_scan_photo`, `summary_clipboard_on`) with natural localized copy (`"Text aus Foto scannen"`, `"Verlauf aktiv · Text aus Foto"`).
6. `values-de/strings.xml:764`: `emoji_tab_reactions_short` → `"Sticker"` (or `"Bilder"`); add right-edge gradient fade to `EmojiPanelHeaderBar.kt`.
7. `InlinePanels.kt:336,371` & `values-de/strings.xml:199`: `edit_cut` → `"Ausschneiden"` (with `maxLines = 1`), merge duplicate `SEL` + `Auswählen` so selection toggle is unmistakable (`"Markieren"` active state).
8. `TranslatePanel.kt`: differentiate the two adjacent `文A` icons (`Icons.Rounded.AutoMode` / `Icons.Rounded.Bolt` for live mode vs `Icons.Rounded.Translate` for execute/panel).
9. `SuggestionStripVoice.kt`: reserve `end = 48.dp` + right horizontal fade brush before the circular Mic button so `Kürzer` / `Kurz` never collides with Mic; show subtle `🔒 Lokal` or `☁️` chip inside active/post-dictation bar.
10. `ToolsGridPanel.kt`: exclude icons already present in `prefs.quickBarActions` from Grid pages; cap at 2 balanced pages; move `Schwebend` into the grid itself; match Mic button styling with main strip (`Icons.Rounded.Mic` tonal pill).
11. `SettingsWritingAidScreen.kt` & `CloudAiClient.kt:530`: align default Groq text model display with `openai/gpt-oss-20b` (fallback stays internal), add dropdown chevron icon to `Modell` pill.
12. `SettingsScreens.kt`: remove duplicate QuickBar settings row so it lives in one single canonical place (`Bedienung & Tasten`).
13. `TapwingKeyboardRootFloating.kt:386`: verify `KeyboardBottomNavBar` spacing/hit targets on MagicOS 11 gesture nav (`showHideKeyboard` always accessible).

- [ ] **Step 4: Run tests and lint check**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.settings.Wave1ConsumerPolishTest' --tests 'com.tapwing.keyboard.QuickBarActionTest'`
Expected: PASS.

---

### Task 3: Einsteiger-Perfektes Erst-Setup & aufgeräumtes Wörterbuch

**Files:**
- Modify: `app/src/main/java/com/tapwing/keyboard/settings/OnboardingWizardSteps.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/settings/OnboardingModelsAndFlow.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/settings/SettingsDictationScreen.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/settings/SettingsDictionaryScreen.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/settings/SettingsDictionarySections.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/data/TapwingPreferenceModels.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/settings/BeginnerDefaultsAndDictionaryUxTest.kt`

**Interfaces:**
- Produces: Pure filter `filterDisplayableCustomWords(entries: List<CustomWordEntry>, stockVocabLower: Set<String>, showStockWords: Boolean): List<CustomWordEntry>` and pure mode summary mapper `dictationModeConsumerLabel(mode: VoiceProcessingMode): Int` (`@StringRes`).

- [ ] **Step 1: Write the failing test `BeginnerDefaultsAndDictionaryUxTest.kt`**

Assert:
- Fresh `TapwingPrefs()` has `autoCorrect == true`, `autoCorrectStrength == AutoCorrectStrength.NORMAL`, `smartBackspaceUndo == true`, `proactiveUndo == true`, `hapticFeedback == true`, `showNumberRow == true`, `consentedCloudProviders.isEmpty()`, `aiProvider == AiProviderType.LOCAL_RULES`.
- `filterDisplayableCustomWords` hides common stock words (`"und"`, `"der"`, `"the"`) from the `Eigene` tab unless `showStockWords = true`, while preserving custom proper nouns and user-added words.
- `OnboardingFlow.selectRecommendedSpeechModel` picks compact German model for `<= 4 GB` RAM (`de`) and multilingual model for `>= 6 GB` RAM without exposing raw quant/parameter strings in consumer title.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.settings.BeginnerDefaultsAndDictionaryUxTest'`
Expected: FAIL.

- [ ] **Step 3: Implement beginner-first Onboarding, Dictation simple/expert split & clean Dictionary UX**

- In `OnboardingWizardSteps.kt`: replace technical subtitle with plain 1-line benefit + 1-tap button `"Offline-Diktat aktivieren (~465 MB)"` / `"Kompaktes Deutsch-Diktat (~103 MB)"` (zero `"Parakeet TDT 0.6B"` jargon in primary label; tiny info caption optional).
- In `SettingsDictationScreen.kt`: top level shows 3 clear consumer choices (`Schnell & Lokal`, `Lokal + KI-Feinschliff`, `Eigene Cloud`), hiding raw model IDs, `API-Key`, `Free-Tier`, and cleanup cards inside collapsed `Erweitert (Experten)`.
- In `SettingsDictionaryScreen.kt` / `SettingsDictionarySections.kt`: apply `filterDisplayableCustomWords` to `Eigene` tab (optional toggle `"Auch Basiswörter"` inside overflow), move raw `Paare`/`3-Gramm` counters into a collapsible `Details`-row.

- [ ] **Step 4: Run Wave 1 verification & commit**

Run:
```bash
./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.settings.*' --tests 'com.tapwing.keyboard.ui.keyboard.SuggestionStripSlotOrderTest'
./scripts/check-spdx-headers.sh
./scripts/check-docs-version.sh
git add -A
git commit -s -m "fix(ux): center-slot suggestions, zero-jargon consumer copy & beginner setup"
```
Expected: All PASS, 1 signed commit on `fix/v3-wave1-consumer-ux`.

---

## Wave 2 — Ultra-Lean RAM (`< 95 MB` PSS) & 120-Hz-Engine (PR #2)

**Branch:** `git switch -c perf/v3-wave2-mmap-and-120hz origin/main`

### Task 4: Memory-Mapped Binary Dictionary & N-Gram Store (`.twdict` / `.twngram`)

**Files:**
- Create: `scripts/build_binary_dictionaries.py`
- Create: `app/src/main/java/com/tapwing/keyboard/dictionary/MappedDictionaryPack.kt`
- Create: `app/src/main/java/com/tapwing/keyboard/dictionary/MappedNgramTable.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/dictionary/OfflineDictionaryPackManager.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/dictionary/StaticNgramStore.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/dictionary/TrigramModel.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/dictionary/MappedDictionaryPackTest.kt`

**Interfaces:**
- Binary format `TWDICT1` (little-endian, 8-byte header `[magic=0x54574431, version=1]`, `wordCount`, `stringPoolOffset`, `freqArrayOffset`, `prefixIndexOffset`, sorted UTF-8 entries for zero-alloc binary search).
- Produces:
  ```kotlin
  class MappedDictionaryPack internal constructor(
      val locale: String,
      private val buffer: ByteBuffer
  ) {
      fun frequencyOf(lowerWord: String): Int
      fun contains(lowerWord: String): Boolean
      fun prefixMatches(lowerPrefix: String, limit: Int): List<String>
      fun foldedPrefixMatches(foldedPrefix: String, limit: Int): List<String>
      companion object {
          fun openOrNull(file: File, locale: String): MappedDictionaryPack?
      }
  }
  ```

- [ ] **Step 1: Write the failing test `MappedDictionaryPackTest.kt`**

Cover:
- Valid tiny binary fixture round-trip: `frequencyOf("hallo") > 0`, `contains("welt") == true`, `prefixMatches("ha", 3)` returns frequency-ranked results.
- **Review Focus #3:** Corrupt magic header, truncated file (`length < 16`), and non-existent file all return `null` from `openOrNull(...)` without throwing; `OfflineDictionaryPackManager` falls back cleanly to `.tsv.gz`.
- Zero crash when `isUserUnlocked() == false` (Direct Boot safe).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.dictionary.MappedDictionaryPackTest'`
Expected: FAIL.

- [ ] **Step 3: Implement generator script + `MappedDictionaryPack` / `MappedNgramTable` + cache wiring**

- Implement `scripts/build_binary_dictionaries.py` converting `app/src/main/assets/dictionaries/*.tsv.gz` & `ngrams/*.tsv.gz` into `.twdict`/`.twngram` (stored uncompressed in APK or lazily extracted to `noBackupFilesDir` for `FileChannel.map(READ_ONLY)` — note: check APK size delta in `docs/agent/SIZE_ANALYSIS.md`!).
- Implement `MappedDictionaryPack.kt` and `MappedNgramTable.kt` with zero-allocation UTF-8 comparison directly against `ByteBuffer` and strict bounds validation.
- Wire into `OfflineDictionaryPackManager.kt` (`MAX_LOADED_PACKS` stays bounded, prefer `mmap` over Java `HashMap`) and `StaticNgramStore.kt`/`TrigramModel.kt`.

- [ ] **Step 4: Run tests & benchmark heap reduction**

Run:
```bash
./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.dictionary.MappedDictionaryPackTest' \
  --tests 'com.tapwing.keyboard.ImeSoakTest'
```
Expected: PASS; `ImeSoakTest` p95 remains `<= 0.1 ms`.

---

### Task 5: 120-Hz-Compose-Feinschliff & Baseline Profile Refresh

**Files:**
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/TapwingKeyboardRoot.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/KeyboardOverlays.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/EmojiPanel.kt`
- Modify: `baselineprofile/src/androidTest/java/com/tapwing/keyboard/baselineprofile/BaselineProfileGenerator.kt`
- Update: `app/src/main/baseline-prof.txt`, `app/src/main/startup-prof.txt`

- [ ] **Step 1: Audit Compose stability metrics**

Run: `./gradlew :app:compilePlayReleaseKotlin -PcomposeCompilerReports=true` (or inspect existing compiler flags) and verify zero unexpected unstable lambdas/parameters on `KeyboardGrid`, `KeyCap`, `SuggestionStrip`, and `EmojiPanel`.

- [ ] **Step 2: Optimize panel switch & emoji scroll hot paths**

- Avoid rebuilding full `LazyVerticalGrid` emoji item lists on panel open (pre-remember static category lists once per locale).
- Ensure `AnimatedContent` panel transitions in `TapwingKeyboardRoot.kt` do not trigger redundant full-grid re-measures under 120 Hz.
- Make `BaselineProfileGenerator` support `-PtapwingTestBuild=true` target package cleanly so release profile generation never risks overwriting the user's productive `com.tapwing.keyboard` install on a daily-driver phone.

- [ ] **Step 3: Verify on test build (when device/emulator available) & commit Wave 2**

Run:
```bash
./gradlew :app:testPlayDebugUnitTest :app:assemblePlayRelease --no-daemon
git add -A
git commit -s -m "perf(memory,ui): mmap binary dictionaries and 120hz baseline profile tuning"
```
Device target gate: Main-IME active `TOTAL PSS < 95 MB` (`Dalvik Heap < 35 MB`), `gfxinfo p90 <= 8.5 ms`, janky `< 2 %`.

---

## Wave 3 — Weltbeste Offline-Spracheingabe: Streaming, Code-Switching, App-Tonfall & Voice-to-Edit (PR #3)

**Branch:** `git switch -c feat/v3-wave3-voice-streaming-and-qwen origin/main`

### Task 6: Echtes Echtzeit-Offline-Streaming (`OnlineRecognizer` + Two-Stage Refine)

**Files:**
- Create: `app/src/main/java/com/tapwing/keyboard/ai/SherpaOnlineStreamingEngine.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/IsolatedAiService.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/IsolatedAiClient.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/LocalModelCatalog.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/voice/TapwingVoiceControllerTwoPassExt.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/SuggestionStripVoice.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/voice/TapwingVoiceRecognitionActivity.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/voice/StreamingRefineRaceTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  internal interface StreamingPartialSink {
      fun onPartial(sessionId: Long, text: String, isEndpoint: Boolean)
  }

  internal object TwoStageVoiceMerger {
      fun mergeFinal(
          sessionId: Long,
          activeSessionId: Long,
          editorGeneration: Long,
          currentEditorGeneration: Long,
          cancelled: Boolean,
          streamedDraft: String,
          refinedFinal: String?
      ): String?
  }
  ```

- [ ] **Step 1: Write the failing test `StreamingRefineRaceTest.kt` (Review Focus #4)**

Assert:
- Rapid stop + cancel before refine completes returns `null` (never commits stale text).
- Focus loss (`editorGeneration != currentEditorGeneration`) returns `null` (never writes to the wrong app/field).
- Empty/failed refine falls back seamlessly to non-blank `streamedDraft` (zero text loss).
- Non-blank `refinedFinal` replaces `streamedDraft` once (zero duplication).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.voice.StreamingRefineRaceTest'`
Expected: FAIL.

- [ ] **Step 3: Implement `SherpaOnlineStreamingEngine.kt` inside `:ai` process + Two-Stage UI**

- Add pinned streaming model entry (SHA-256 + `exactSizeBytes` + license + provenance) to `LocalModelCatalog.kt` (e.g., Sherpa-ONNX streaming Zipformer/Nemotron/Moonshine-v2 multilingual/DE+EN INT8 once exact release archive hash is verified against upstream GitHub releases).
- Run `OnlineRecognizer` strictly inside `:ai` process (`IsolatedAiService`), auto-unloading on `IDLE_UNLOAD_MS` and `ACTION_SCREEN_OFF`.
- Stream live partial words into `SuggestionStripVoice.kt` (ticker pill with gentle fade) and `TapwingVoiceRecognitionActivity.kt` in `< 150 ms` while keeping silent Parakeet/Qwen3 final refinement on stop via `TwoStageVoiceMerger`.
- Guard `play` & `foss`: zero network calls at runtime outside explicit user-tapped download.

- [ ] **Step 4: Run voice test suite**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.voice.*' --tests 'com.tapwing.keyboard.stt.*'`
Expected: PASS.

---

### Task 7: Code-Switching-Durchbruch — `Qwen3-ASR 0.6B` Tier + Offline-Denglisch-Repair

**Files:**
- Create: `app/src/main/java/com/tapwing/keyboard/voice/CodeSwitchLexiconRepair.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/LocalModelCatalog.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/SherpaOnnxLoaderExt.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/OpenSourceLicensesCatalog.kt`
- Modify: `docs/provenance.md`
- Test: `app/src/test/java/com/tapwing/keyboard/voice/CodeSwitchLexiconRepairTest.kt`

**Interfaces:**
- Produces: `CodeSwitchLexiconRepair.repair(raw: String, primaryLocale: String, secondaryLocales: List<String>, customVocabulary: Set<String>): String`

- [ ] **Step 1: Write the failing test `CodeSwitchLexiconRepairTest.kt`**

Cover classic DACH-Denglisch ASR confusions (e.g. `"die plojment"` → `"Deployment"`, `"der komit"` → `"Commit"`, `"ein kurzes mitting"` → `"Meeting"`, `"fremwörk"` → `"Framework"`, `"pull rekwest"` → `"Pull Request"`) while preserving legitimate German words (zero false positives on `"kommen"`, `"Mitte"`, `"für"`).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.voice.CodeSwitchLexiconRepairTest'`
Expected: FAIL.

- [ ] **Step 3: Implement `CodeSwitchLexiconRepair.kt` + add pinned `Qwen3-ASR 0.6B` INT8 spec**

- Wire `CodeSwitchLexiconRepair` strictly when `multilingual == true` inside the offline post-ASR cleanup path.
- Pin `sherpa-qwen3-asr-0.6b-int8` (verify exact upstream `k2-fsa/sherpa-onnx` release URL, `exactSizeBytes`, SHA-256, `Apache-2.0` license) in `LocalModelCatalog.kt`, `OpenSourceLicensesCatalog.kt`, and `docs/provenance.md`. Label consumer-friendly as *"Mehrsprachig Pro (DE + EN mischen)"* (`6+ GB RAM`).
- **Ziel-Gate:** `MixedDeEnDictationEvalTest` bleibt `100 %`; Geräte-Held-Out DE↔EN Mixed-WER `< 10 %` (Qwen3-ASR) / `< 18 %` (Parakeet + Repair).

- [ ] **Step 4: Run tests**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.voice.CodeSwitchLexiconRepairTest' --tests 'com.tapwing.keyboard.LocalModelCatalogAndArchiveTest'`
Expected: PASS.

---

### Task 8: Offline App-Aware Auto-Tone (`AppStyleProfile` → `NaturalVoiceCleaner`)

**Files:**
- Modify: `app/src/main/java/com/tapwing/keyboard/voice/NaturalVoiceCleaner.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ime/VoiceSessionStartExt.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/SuggestionStripVoice.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/voice/OfflineAppStyleCleaningTest.kt`

**Interfaces:**
- Consumes: `com.tapwing.keyboard.stt.AppStyleProfile`, `AppStyleProfiles.fromCategory(...)`.
- Produces: Overload / optional parameter `styleProfile: AppStyleProfile = AppStyleProfile.DEFAULT` on `NaturalVoiceCleaner.cleanForMode(...)` and `parseCommandOrClean(...)`.

- [ ] **Step 1: Write the failing test `OfflineAppStyleCleaningTest.kt`**

Assert:
- `CASUAL_CHAT`: removes trailing period on short single-sentence chat messages (`"Bin gleich da."` → `"Bin gleich da"`), keeps `!`/`?`.
- `FORMAL_EMAIL`: keeps full punctuation, capitalizes greeting/salutation (`"hallo herr müller ich melde mich"` → `"Hallo Herr Müller,\nich melde mich."`), keeps sign-off on its own line (`"viele grüße"`).
- `NOTES_STRUCTURED`: converts spoken enumerations aggressively into clean `- ` bullet points.
- `CODE_TECHNICAL`: suppresses prose punctuation insertion and preserves `camelCase` / `snake_case` / `kebab-case` tokens verbatim.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.voice.OfflineAppStyleCleaningTest'`
Expected: FAIL.

- [ ] **Step 3: Implement offline style formatting & 1-tap style pill**

Add deterministic, zero-latency `applyStyleProfile(text, styleProfile, locale)` inside `NaturalVoiceCleaner.kt`, pass detected category from `VoiceSessionStartExt.kt` (blocked/neutral in private fields), and expose a compact tappable icon pill (`💬` / `✉️` / `📝` / `💻`) inside `SuggestionStripVoice.kt` so users can override tone in 1 tap.

- [ ] **Step 4: Run tests**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.voice.OfflineAppStyleCleaningTest' --tests 'com.tapwing.keyboard.DictationRawVsCleanedBenchmarkTest'`
Expected: PASS; raw-vs-cleaned benchmark never regresses.

---

### Task 9: Unified Hold-to-Talk, Voice-to-Edit auf Auswahl & Live-`AutoDiffLearner`

**Files:**
- Modify: `app/src/main/java/com/tapwing/keyboard/ime/VoiceSessionCoordinator.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/voice/VoiceEditCommandParser.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/voice/VoiceEditExecutor.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/stt/AutoDiffLearner.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/dictionary/AdaptiveDictionaryStore.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/voice/AutoDiffPrivacyAndVoiceEditTest.kt`

- [ ] **Step 1: Write the failing test `AutoDiffPrivacyAndVoiceEditTest.kt` (Review Focus #2)**

Assert:
- Editing a misheard dictated name (`"Mandel"` → `"Manuel"`) once in a normal field records a learned voice correction + hotword boost in `AutoDiffLearner`.
- Doing the exact same edit when `privateEditor == true || incognitoMode == true || noPersonalizedLearning == true` records **0** entries in `AdaptiveDictionaryStore`.
- Selecting text + speaking `"kürzer"` / `"mach das höflicher"` produces an `EditPlan` with preview diff and 1-tap Undo restoring the exact original selection.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.voice.AutoDiffPrivacyAndVoiceEditTest'`
Expected: FAIL.

- [ ] **Step 3: Wire `AutoDiffLearner` post-dictation hook & selection Voice-to-Edit**

- Connect `VoiceCommitDiffTracker` (already in `ime/`) to `AutoDiffLearner` strictly when privacy guard allows (`!isPrivateOrIncognito`).
- Ensure Hold-to-Talk on the Mic button supports slide-left to cancel cleanly.
- Support Voice-to-Edit commands over active editor selection with inline Undo chip.

- [ ] **Step 4: Run Wave 3 verification & commit**

Run:
```bash
./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.voice.*' --tests 'com.tapwing.keyboard.stt.*' --tests 'com.tapwing.keyboard.SensitiveEditorEndToEndPrivacyTest'
./scripts/check-spdx-headers.sh
git add -A
git commit -s -m "feat(voice): offline streaming, Qwen3-ASR code-switching, app tone & AutoDiffLearner"
```
Expected: All PASS, 1 signed commit.

---

## Wave 4 — Gboard- & SwiftKey-überlegenes Tippen, Neural Swipe v2 & 2D-Trackpad (PR #4)

**Branch:** `git switch -c feat/v3-wave4-swipe-v2-and-typing origin/main`

### Task 10: Layout-agnostisches Neural Swipe v2 + kompaktes ContextLM-Reranking

**Files:**
- Create: `app/src/main/java/com/tapwing/keyboard/dictionary/NeuralSwipeV2Runner.kt`
- Create: `app/src/main/java/com/tapwing/keyboard/dictionary/SwipeContextLmReranker.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/dictionary/CompositeSwipeDecoder.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/OpenSourceLicensesCatalog.kt` (wenn neue Gewichte gebündelt)
- Test: `app/src/test/java/com/tapwing/keyboard/dictionary/NeuralSwipeV2BenchmarkTest.kt`

- [ ] **Step 1: Write benchmark & contract test `NeuralSwipeV2BenchmarkTest.kt`**

Assert layout-agnostic decoding across QWERTZ (`de`), QWERTY (`en`), and `de_CH` key rects with latency budget `p95 <= 12 ms` and fallback to existing `SknnSwipeModelRunner` if v2 weights are absent.

- [ ] **Step 2: Implement `NeuralSwipeV2Runner.kt` & `SwipeContextLmReranker.kt`**

- Follow open-weight MIT architecture (layout-agnostic geometric trajectory encoder + `< 2.5M`-param quantized ContextLM reranker over beam top-16 using previous 2 words).
- Keep MIT weights pinned & documented in `NOTICE.md`, `REUSE.toml`, and `docs/provenance.md`.
- **Gate:** Held-Out `futo_swipe_de_300` & `futo_swipe_en_300` Top-1 `>= 86 %` (`p95 <= 12 ms`). Note: if available MIT weights fall short of 86 %, document exact measured delta honestly in `docs/QUALITY_RESULTS.md` rather than fabricating.

- [ ] **Step 3: Run swipe eval tests**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.dictionary.NeuralSwipeV2BenchmarkTest' --tests 'com.tapwing.keyboard.SwipeGestureDecoderTest'`
Expected: PASS.

---

### Task 11: „Never Turn It Off“-Autokorrektur & retroaktive 2-Wort-Korrektur

**Files:**
- Create: `app/src/main/java/com/tapwing/keyboard/dictionary/AutoCorrectConfidencePolicy.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/dictionary/SuggestionEngineWordRankExt.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/dictionary/AdaptiveDictionaryCorrectionsAndVoiceExt.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ime/TextInputCoordinator.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/dictionary/AutoCorrectTrustPolicyTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  internal object AutoCorrectConfidencePolicy {
      fun shouldAutoCommit(
          typedWord: String,
          candidate: String,
          confidenceMargin: Double,
          isRejectedByUserSession: Boolean,
          knownUserWord: Boolean
      ): Boolean
  }
  ```

- [ ] **Step 1: Write the failing test `AutoCorrectTrustPolicyTest.kt`**

Assert:
- When a user presses Backspace-Undo on `"foo" → "for"`, `isRejectedByUserSession == true` prevents auto-correcting `"foo"` again during the session and softly increments suppression count in `AdaptiveDictionaryStore` (never in private fields).
- Unknown proper nouns (mid-sentence capitalized) or URL/handle-like strings are never silently overwritten.
- Retroactive 2-word chip triggers gently for `"seid gestern"` → `"seit gestern"` and `"there house"` → `"their house"` (as clickable chip, not forced rewrite!).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.dictionary.AutoCorrectTrustPolicyTest'`
Expected: FAIL.

- [ ] **Step 3: Implement confidence policy + zero-typo learning guard**

Integrate `AutoCorrectConfidencePolicy` into `TextInputCoordinator.kt` and `SuggestionEngineWordRankExt.kt`. Never learn a word immediately after Backspace-delete of a mistyped word; require confirmed space/commit without immediate edit reversal.
- **Ziel-Gate:** DE WER `< 5,5 %`, EN WER `< 3,8 %`, False Correction `< 0,15 %`.

- [ ] **Step 4: Run tests**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.dictionary.AutoCorrectTrustPolicyTest' --tests 'com.tapwing.keyboard.SuggestionEngineTest'`
Expected: PASS.

---

### Task 12: Echter 2D-Leertasten-Trackpad, Shift-Auswahl & Backspace-Wisch-Vorschau

**Files:**
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/SpacebarTrackpad.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/KeyCapTouchModifiers.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ime/TextInputCoordinator.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/SpacebarTrackpadTest.kt`

- [ ] **Step 1: Extend `SpacebarTrackpadTest.kt` with failing 2D tests**

Assert:
- Quick horizontal swipe (`is2DTrackpadActive == false`) emits `dx != 0`, `dy == 0` (no accidental vertical line jumps).
- After long-press activation (`activate2DTrackpad()`), dragging vertically past `verticalStepPx` emits `dy = ±1` while horizontal emits `dx = ±1`.
- Shift-chord held during trackpad drag emits selection-extend deltas instead of plain cursor moves.
- Backspace left-swipe tracks preview word count; sliding back right reduces preview count to `0` (cancel without deleting!).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.SpacebarTrackpadTest'`
Expected: FAIL.

- [ ] **Step 3: Implement 2D trackpad + Shift-Select + Backspace preview cancellation**

Update `SpacebarTrackpad.kt` (`verticalStepPx` now active strictly when `is2DTrackpadActive == true`, `260 ms` hold trigger), wire `DPAD_UP`/`DPAD_DOWN` & `Shift`-selection extension in `TextInputCoordinator.kt`, and show subtle visual selection preview while swiping Backspace left.

- [ ] **Step 4: Run tests**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.SpacebarTrackpadTest'`
Expected: PASS.

---

### Task 13: Adaptive Einhand-/Zweihand-Touch-Kalibrierung, dezente Tasten-Hints & Haptik-Profile

**Files:**
- Modify: `app/src/main/java/com/tapwing/keyboard/dictionary/TouchModel.kt` (`PersonalTouchOffsetStore`)
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/KeyCap.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/RichHapticsEngine.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/dictionary/TouchModelProfileTest.kt`

- [ ] **Step 1: Write failing test `TouchModelProfileTest.kt`**

Assert `PersonalTouchOffsetStore` maintains distinct offset buckets for `OneHandedMode.OFF`, `LEFT`, and `RIGHT` (with async non-blocking persistence preserved — zero main-thread KeyStore IPC!).

- [ ] **Step 2: Implement & verify**

- Keep `KeyCap.kt` `pointerInput` strictly keyed on `keyIdentity`.
- Add optional subtle corner hints (`ä`/`ö`/`ü`/`ß` on `a`/`o`/`u`/`s` when `showGermanUmlautKeys == false`).
- Distinguish subtle haptic tick profiles in `RichHapticsEngine.kt` (letter tap, space/enter confirm, delete tick, trackpad step).

- [ ] **Step 3: Run Wave 4 verification & commit**

Run:
```bash
./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.dictionary.*' --tests 'com.tapwing.keyboard.SpacebarTrackpadTest'
./scripts/check-spdx-headers.sh
git add -A
git commit -s -m "feat(typing): layout-agnostic swipe v2, trust autocorrect, 2D trackpad & per-hand touch"
```
Expected: All PASS, 1 signed commit.

---

## Wave 5 — „Krasse“ Alltags-Innovationen ohne Feature-Overload & Zukunfts-NPU-Bereitschaft (PR #5)

**Branch:** `git switch -c feat/v3-wave5-smart-innovations-and-npu origin/main`

### Task 14: Smart Paste 2.0 (Offline URL-Tracking-Stripper, Adress-Format, 2FA-OTP-Ablauf, 1-Tap-Translate)

**Files:**
- Create: `app/src/main/java/com/tapwing/keyboard/clipboard/SmartPasteTransform.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/clipboard/ClipboardClassifier.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/SuggestionStrip.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ime/ClipboardSessionController.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/clipboard/SmartPasteTransformTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  internal data class SmartPasteAction(
      val kind: SmartPasteKind, // CLEAN_URL, FORMAT_IBAN, OTP_CODE, TRANSLATE_CLIP
      val transformedText: String,
      val labelResId: Int
  )
  internal fun deriveSmartPasteAction(clipText: String, sensitive: Boolean, isPrivateEditor: Boolean, activeLocale: String): SmartPasteAction?
  ```

- [ ] **Step 1: Write failing test `SmartPasteTransformTest.kt` (Review Focus #2)**

Assert:
- `"https://example.com/shop?id=42&utm_source=ig&fbclid=abc123&gclid=xyz"` → `CLEAN_URL` with `"https://example.com/shop?id=42"` (preserves functional query params like `id=42`, strips `utm_*`, `fbclid`, `gclid`, `si`, `ref_src`, `mc_cid`).
- When `sensitive == true || isPrivateEditor == true`, returns `null` for non-OTP transforms (never mutates passwords/keys/IBANs in private fields).
- OTP chip auto-expires after 5 minutes (no stale codes lingering).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.clipboard.SmartPasteTransformTest'`
Expected: FAIL.

- [ ] **Step 3: Implement & wire Smart Paste 2.0 chip in `SuggestionStrip.kt`**

Pure offline transformation (0 network, 0 extra permissions). Display clean secondary action pill (`"Ohne Tracking"` / `"Bereinigt"`) next to the paste chip when URL contains tracking parameters.

- [ ] **Step 4: Run tests**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.clipboard.*'`
Expected: PASS.

---

### Task 15: Schreibhilfe 2.0 — Eigene & gesprochene Anweisung, Inline-Diff & Engine-Badge

**Files:**
- Create: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/WritingDiffHighlighter.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ui/keyboard/WritingAidPanel.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/WritingToolsEngine.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/WritingToolsPromptsExt.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/ui/keyboard/WritingDiffHighlighterTest.kt`

- [ ] **Step 1: Write failing test `WritingDiffHighlighterTest.kt`**

Assert token-level Myers/LCS diff segments correctly mark `UNCHANGED`, `ADDED`, and `REMOVED` for `"Hallo wie ghet"` → `"Hallo, wie geht es?"` and preserve punctuation without dropping words.

- [ ] **Step 2: Implement Writing Aid 2.0 UI**

Redesign `WritingAidPanel.kt` to eliminate the ~600 px blank dark void:
- Show clear upfront badge: `🔒 Lokal (Sofort)` / `🔒 Lokal (Gemma 4)` / `☁️ Cloud (<Anbieter>)`.
- Add compact action chip row with right-edge scroll fade (fixes `Loc...` clipping).
- Add **„Eigene Anweisung“** row (type or tap Mic to speak instructions like *„höflich absagen, nächste Woche vorschlagen“*).
- Show color-coded inline word diff above a prominent `✓ Übernehmen` button (+ `Rückgängig`).

- [ ] **Step 3: Run tests**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.ui.keyboard.WritingDiffHighlighterTest'`
Expected: PASS.

---

### Task 16: Unsichtbare natürliche Alltags-Helfer (Datum, Zeit, Zeitzone, Smart-Fill ohne Slash)

**Files:**
- Modify: `app/src/main/java/com/tapwing/keyboard/dictionary/InlineSmartTokens.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ime/SmartFieldDetector.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/dictionary/NaturalSmartHelpersTest.kt`

- [ ] **Step 1: Write failing test `NaturalSmartHelpersTest.kt`**

Assert natural triggers (no `/` required) with deterministic injected `LocalDate` / `ZoneId`:
- `"nächsten dienstag"` → localized formatted date chip (never auto-replaces!).
- `"in 3 tagen"` → date chip +3 days.
- `"14:30 EST"` → local time conversion chip (DST-safe).
- `"meine iban"` / `"meine adresse"` → Smart-Fill chip only when user has saved that profile field locally.

- [ ] **Step 2: Implement & run tests**

Run: `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.dictionary.NaturalSmartHelpersTest' --tests 'com.tapwing.keyboard.Wave3AuditInnovationsTest'`
Expected: PASS.

---

### Task 17: Watchdog-geschützter LiteRT-LM NPU/GPU-Probe (Zukunftssicher bis 2029)

**Files:**
- Create: `app/src/main/java/com/tapwing/keyboard/ai/HardwareAccelerationProbe.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/LocalAudioLlmEngine.kt`
- Modify: `app/src/main/java/com/tapwing/keyboard/ai/NanoAvailability.kt`
- Test: `app/src/test/java/com/tapwing/keyboard/ai/HardwareAccelerationProbeTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  internal class HardwareAccelerationProbe(
      private val fingerprint: String,
      private val runtimeVersion: String,
      private val stateDir: File
  ) {
      fun selectPreferredBackends(): List<AudioLlmBackend>
      fun beginProbe(backend: AudioLlmBackend)
      fun markSuccess(backend: AudioLlmBackend)
      fun markFailure(backend: AudioLlmBackend)
      fun hasStaleCrashSentinel(backend: AudioLlmBackend): Boolean
  }
  ```

- [ ] **Step 1: Write failing test `HardwareAccelerationProbeTest.kt` (Review Focus #5)**

Assert:
- Unfinished crash sentinel left behind by a native crash/kill permanently blacklists that backend for the exact `(fingerprint, runtimeVersion)` pair and falls straight back to `CPU`.
- OS update or LiteRT-LM version bump invalidates the old blacklist so newer fixed drivers are safely probed again.
- `foss` build remains 100 % free of vendor NPU/PODAI dependencies (`NpuFossFreedomTest` passes).

- [ ] **Step 2: Implement safe 5-s watchdog probe inside `:ai` process**

Wire `HardwareAccelerationProbe` into `LocalAudioLlmEngine.kt` keeping `CPU` as the guaranteed rock-solid fallback. Update `NanoAvailability.kt` so `ML Kit GenAI` (`play`-only) is strictly gated to foreground `Activity` contexts (`SettingsActivity`, `TapwingVoiceRecognitionActivity`), never called from `InputMethodService`.

- [ ] **Step 3: Run Wave 5 verification & commit**

Run:
```bash
./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.ai.*' --tests 'com.tapwing.keyboard.clipboard.*' --tests 'com.tapwing.keyboard.NpuFossFreedomTest'
./scripts/check-spdx-headers.sh
git add -A
git commit -s -m "feat(innovations): smart paste 2.0, writing diff 2.0, natural helpers & safe NPU probe"
```
Expected: All PASS, 1 signed commit.

---

## Wave 6 — Play-Store-Release-Härtung, Doku-Sync & End-to-End-Abnahme (PR #6)

**Branch:** `git switch -c chore/v3-release-readiness origin/main`

### Task 18: Vollständige Qualitäts-, Geräte-, Sicherheits- & Release-Prüfung

- [ ] **Step 1: Komplette CI-Checkliste lokal ausführen**

```bash
./scripts/check-docs-version.sh
./scripts/check-spdx-headers.sh
python3 scripts/check-flavor-network-audit.py
./gradlew :app:assemblePlayDebug :app:assembleFossDebug \
  :app:testPlayDebugUnitTest :app:testFossDebugUnitTest \
  :app:lintPlayDebug :app:lintFossDebug :app:lintPlayRelease :app:lintFossRelease \
  :app:assemblePlayDebugAndroidTest :app:koverXmlReport :app:koverVerify \
  :app:bundlePlayRelease --no-daemon
```
Expected: Alle Tasks grün; `koverVerify >= 70 %`; `foss` = `0` Hosts; alle 64-Bit-`.so` in `app-play-release.aab` haben `p_align >= 16384`.

- [ ] **Step 2: R8-minimierter Geräte-Abnahmetest (`-PtapwingTestBuild=true`)**

Installiere den R8-Testbuild auf dem Testgerät (HONOR `WKL-AN20`) und verifiziere:
- `SettingsActivity` + `TapwingInputMethodService` starten ohne `FATAL EXCEPTION` / ANR.
- **Fresh-Install-Check:** 3-Schritt-Onboarding + 1-Tipp Offline-Diktat ohne Jargon.
- **Live-UI-Check:** `[ghetto | **geht** | ghettos]` korrekt mittig fett; `System` nicht abgeschnitten; `Kürzer` kollidiert nicht mit Mic; Tools-Grid 2 saubere Seiten; Writing Aid 2.0 mit Diff & Badge.
- **Messwerte:** `TOTAL PSS` Main `< 95 MB`, `gfxinfo p90 <= 8.5 ms`, Honor-Haptik-Matrix (`AN/AN` spürbar, `AUS` still, `System AUS` still).
- **Diktat-Check:** Live-Partials `< 150 ms`, DE+EN-Mischsatz, App-Tonfall in E-Mail vs. Chat, Privatfeld isoliert.

- [ ] **Step 3: Dokumentation synchronisieren & Release-Notes vorbereiten**

- Aktualisiere `CHANGELOG.md`, `README.md` (EN), `docs/README.de.md` (DE Mirror), `PRIVACY_POLICY.md`, `docs/play-store/DATA_SAFETY_AND_REVIEW.md` und `docs/DEFAULTS.md` (neue Defaults & reale Messwerte — **keine** ungemessenen Behauptungen!).
- Führe `./scripts/sync-docs-version.sh && ./scripts/check-docs-version.sh && bash scripts/check-website.sh` aus.
- Trage nur den manuellen Eigentümer-Schritt (*Play-Track `alpha` → `production` nach Abnahme*) in `docs/OWNER_TODO.md` ein.

- [ ] **Step 4: Signierter PR-Abschluss**

```bash
git diff --check
git add -A
git commit -s -m "chore(release): v3.0 docs sync, verification report and owner rollout checklist"
```
PR öffnen, CI + `REUSE Lint` + `DCO Check` + `16 KB ELF Alignment` + `R8 Smoke Test` abwarten, Label `automerge` setzen.
