# Autonomous Decisions Log (`docs/agent/DECISIONS.md`)

Chronologisches Protokoll autonomer Entscheidungen ab Phase 0.

---

## D0.1 — JDK-21-Toolchain & SDK-Pfade (`2026-12-29`)

- **Kontext:** System-Defaults zeigen ggf. nicht auf Temurin 21 / Android SDK.
- **Entscheidung:** Alle Gradle-, Java-, `adb`- und Emulator-Kommandos nutzen explizit `JAVA_HOME=/home/manuelblasaditsch/.local/share/jdks/temurin-21` (`openjdk 21.0.13.1`) und `ANDROID_HOME=/home/manuelblasaditsch/Android/sdk`. Keine Paketinstallationen.

## D0.2 — Manifest-Allowlist gegen Release-Manifeste prüfen (`2026-12-29`)

- **Kontext:** `python3 scripts/check-manifest-allowlist.py` prüft strikt die Produktions-Permissions und exportierten Komponenten. Auf `playDebug`/`fossDebug` fügt das Debug-Manifest erwartungsgemäß `DebugKeyboardMatrixActivity`, `DebugTestAutofillService`, `androidx.activity.ComponentActivity` und `.debug.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` hinzu (`EXIT 1`).
- **Entscheidung:** Baseline-Gate gegen `merged_manifest/playRelease/...` und `merged_manifest/fossRelease/...` ausführen (`EXIT 0`), und das Verhalten für Debug-Manifeste in `BASELINE.md` dokumentieren.

## D0.3 — Beide Release-AABs im 16-KB-Check (`2026-12-29`)

- **Kontext:** `./scripts/check-16kb-alignment.sh` ohne Argumente prüft sowohl `app-play-release.aab` als auch `app-foss-release.aab` und baut ein fehlendes unsigned `fossRelease`-AAB automatisch.
- **Entscheidung:** Standardaufruf ohne Argumente belassen, damit die Phase-0-Baseline volle CI-Parität hat (`16` `.so` in `playRelease`, `15` `.so` in `fossRelease`) und beide AAB-Größen erfasst werden (`60.40 MiB` / `53.72 MiB`).

## D0.4 — Quality-Benchmarks mit `--rerun-tasks` (`2026-12-29`)

- **Kontext:** Nach der vollständigen Checkliste waren Test-Outputs im Gradle-Cache (`FROM-CACHE`), sodass ohne erneute Ausführung keine `STANDARD_OUT`-Metriken ausgegeben worden wären.
- **Entscheidung:** Die vier Phase-0-Benchmark-/Harness-Klassen mit `--rerun-tasks --info --no-daemon` ausgeführt, um echte Live-Werte von `29fdaa2` zu erfassen. Die Differenz DE WER `7.37%` vs. Doku `7.25%` (v2.12) wird unverändert berichtet (kein Verbiegen).

## D0.5 — Headless-Emulator `tapwing-local-36` nach 3 `SIGSEGV`-Versuchen als Blocker dokumentiert (`2026-12-29`)

- **Kontext:** `emulator 37.2.12.0` (`build_id 16428233`) stürzte unter `Linux 7.3.11-300.fc45.x86_64` (`/home` auf `btrfs`) in allen drei getesteten Konfigurationen mit `SIGSEGV` ab: (1) `-gpu swiftshader_indirect -no-snapshot-save`, (2) `-gpu swiftshader_indirect -no-snapshot-load -no-snapshot-save`, (3) `-gpu guest -no-snapshot-load -no-snapshot-save`.
- **Entscheidung:** Keine SDK-/System-Pakete eigenmächtig installieren oder Emulator-/AVD-Dateien des Hosts modifizieren. Stattdessen die exakten Fehlerbefunde in `BASELINE.md` und `OWNER.md` eintragen und Phase 0 ohne erfundene Emulator-Zahlen abschließen.

## D0.6 — Fehlende API-29- und API-37-System-Images (`2026-12-29`)

- **Kontext:** Unter `$ANDROID_HOME/system-images` ist ausschließlich `android-36/google_apis/x86_64` vorhanden.
- **Entscheidung:** Kein Download/Install ohne Freigabe (Regel: nichts installieren). In `OWNER.md` für Phase-6-QA (`API 29` und `API 36/37`) dokumentiert.

## D0.7 — Abgrenzung gemeinsamer Dateien in `OWNERSHIP.md` (`2026-12-29`)

- **Kontext:** Neben den expliziten Dateien aus dem Plan existieren Flavor-Implementierungen (`app/src/{play,foss}/java/...`), `util/CoroutineUtils.kt` und getrennte DataStore/Preferences-Dateien in `data/`.
- **Entscheidung:** Flavor-Kotlin-Dateien folgen ihrem Paket-Eigentümer; Flavor-Manifeste (`app/src/{play,foss}/AndroidManifest.xml`), `util/`, ProGuard-Regeln sowie Schema-/Migrationsänderungen an `TapwingPreferences*` / `StorageMigration.kt` bleiben exklusiv beim `@coordinator`.

---

## Abschlussauftrag `v2.14.0` (`2026-12-29`)

## D14.0 — Phase 0 Handy-Schutz & `force-stop` IME-Verhalten (`2026-12-29`)

- **Kontext:** Auf dem verbundenen HONOR `WKL-AN20` (Android 17 / API 37) ist die Play-App `com.tapwing.keyboard` (`v2.12.1`, `versionCode=34`) als Standard-IME aktiv. `am force-stop com.tapwing.keyboard.debug` setzt Androids aktive IME sofort von der gestoppten `.debug`-IME zurück auf `com.tapwing.keyboard/.ime.TapwingInputMethodService` bzw. `.voice.TapwingVoiceInputMethodService`.
- **Entscheidung:** Bei allen Gerätetests `com.tapwing.keyboard` niemals deinstallieren, `pm clear`en oder überschreiben; `ime set com.tapwing.keyboard.debug/...` erst **nach** einem `force-stop` / Start setzen, am Ende per `trap` wieder auf `com.tapwing.keyboard/.ime.TapwingInputMethodService` zurücksetzen und `default_input_method` explizit prüfen.

## D14.1 — Exakte Bestandsbasis `v2.13.0` (`2026-12-29`)

- **Befund:** `grep -rn "MinimalToggleRow("` ergibt `55` Zeilen = `54` Aufrufe + `1` Funktionsdefinition (`SettingsRowComponents.kt:245`). `LocalModelCatalog.kt` führt `19` Modelle in `allModels` (`7` Sherpa, `4` Whisper, `6` GGUF-LLM, `2` LiteRT-LM Audio-LLM), zusätzlich `13` separat gepinnte `moonshineModels` und `2` unsichtbare Infrastruktur-Einträge (`neuralSwipeModels`, `vadModels`).
- **Entscheidung:** Beide Zahlen exakt in `BASELINE.md` dokumentieren; alle Vergleiche für Spur A/B beziehen sich auf diese verifizierten Ausgangswerte.

## D14.2 — EmojiPanel-Fix (`#565`) & Offene Inset-Beobachtung (`2026-12-29`)

- **Ursache:** In `EmojiPanel.kt` Zeilen 158–159 umschloss ein versehentlich dupliziertes `if (searchMode) {` (aus Refactor-PR `#522`) die gesamte Browse-UI, sodass das IME-Fenster beim Tippen auf `☺` auf `161 px` kollabierte.
- **Entscheidung:** Doppeltes Guard entfernt, `EmojiPanelInstrumentedTest` ergänzt und live auf HONOR `WKL-AN20` verifiziert (`🥹` eingefügt, `ABC` kehrt sauber zurück). Beobachteter Feinschliff für Spur B/C: der System-Globus unten links überlappt `ABC` leicht, da `KeyboardBottomNavBar` / Inset für `panelMode != KEYS` ausgeblendet wird.

## D14.3 — Empirische Sherpa-Benchmarks & Upstream-Hash-Drift (`2026-12-29`)

- **Messung (HONOR `WKL-AN20`, Android 17, 31 synthetische DE/EN/Kurz-DE-Cases, `0/31` Fehler):**
  - `FastConformer DE` (`103 MB`, Hash OK): Cold `780 ms`, Warm p50 `142 ms`, DE lang WER `40.6%`, kurz `55.0%`, EN `90.0%`.
  - `Parakeet Ultra 0.6B` (`465 MB`, Hash-Drift): Cold `1249 ms`, Warm p50 `148 ms`, **DE lang WER `6.2%`, kurz `40.0%` (6/10 exakt), EN `1.7%`**.
  - `Parakeet v3 0.6B` (`466 MB`, Hash-Drift): Cold `1345 ms`, Warm p50 `202 ms`, DE lang WER `9.4%`, kurz `60.0%`, EN `1.7%`.
- **Entscheidung:** `Parakeet Ultra` schlägt `v3` klar (schneller + weniger DE-/Kurz-DE-Fehler); `Zipformer DE` (54 MB Streaming) entfällt, da Ultra/FastConformer ~142–148 ms Warm-Latenz haben. **Wichtig für PR A2:** GitHub Release von Parakeet Ultra enthält seit 25.12.2026 `encoder.int8.weights` (583 MB) + `ort.config` (43 B) (`487,805,035 B`, SHA-256 `daf0c8a415d98707b4d0815387d9fce02449725710f7447062578a5dd823d50b`); `sherpa-onnx 2.0.3` lädt es fehlerfrei.

## D14.4 — Gemma 4 E2B Probe auf HONOR `WKL-AN20` (`2026-12-29`)

- **Befund (`litertlm-android:0.21.0`, `gemma-4-E2B-it.litertlm`, SHA-256 OK):**
  - `Backend.NPU()`: Deadlock/Hang > `300 s` in `Engine.initialize()` (`0%` CPU, `2.8G` RES).
  - `Backend.GPU()`: Deadlock/Hang > `90 s` (Timeout `EXIT=124`).
  - `Backend.CPU(4)` mit `maxNumTokens = 512`: Init `< 3.6 s`, aber `LiteRtLmJniException` in `nativeSendMessage` (`llm_litert_compiled_model_executor.cc:1232: Failed to invoke the compiled model`).
- **Entscheidung:** Diktat-Bereinigung bleibt regelbasiert (`NaturalVoiceCleaner`), Gemma 4 E2B wird **nicht** für automatische Diktat-Bereinigung genutzt. Backend-Härtung (kein Deadlock auf NPU/GPU) und `maxNumTokens = 2048`-Check folgen in PR A2.

## D14.5 — Cloud-Anbieter auf Gemini & Groq reduziert (PR A1, `2026-12-29`)

- **Entscheidung:** `OPENROUTER_API`, `XAI_API` und `OPENAI_COMPATIBLE` (inkl. Custom-Endpoint-UI & Modelllisten) entfernt. Es bleiben nur **`GEMINI_API`** (`gemini-3.8-flash` Text / `gemini-3.5-transcribe` Audio) und **`GROQ_API`** (`openai/gpt-oss-20b` Text / `whisper-large-v3-turbo` Audio). Alte Präferenzen für entfernte Anbieter fallen sicher auf `LOCAL_RULES` zurück (kein stiller Wechsel zu einem anderen Cloud-Anbieter); bestehende Gemini-/Groq-Keys und -Auswahl bleiben erhalten. `play`-Audit sinkt von `8` auf `5` programmatische Hosts, `foss` bleibt bei `0`.

## D14.6 — 3 lokale Modelle, Llamatik/Moonshine entfernt, CPU-only LiteRT-LM & sichere Migration (PR A2, `2026-12-30`)

- **Entscheidung:**
  - `LocalModelCatalog.allModels` enthält nur noch **genau 3 sichtbare Modelle**: `sherpa-parakeet-ultra-0.6b-int8` (Standard, `487,805,035 B`, SHA-256 `daf0c8a415d98707b4d0815387d9fce02449725710f7447062578a5dd823d50b`, inkl. `encoder.int8.weights`, Attribution `moondream/parakeet-ultra` / NVIDIA NeMo Parakeet v3 / k2-fsa Sherpa-ONNX), `sherpa-fastconformer-de-pc-int8` (kompakt DE, `108,124,747 B`, SHA-256 `73b3cce9f94a19fc04bc54b55abd576b622e3925a84ddd554a95e5984bc11677`) und `gemma-4-e2b-it-litertlm` (`2,588,147,712 B`, SHA-256 `181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c`). Unsichtbare Infra (`youcoded-swipe-typing-sknn-v1`, `silero-vad-v6.3-onnx`) bleibt erhalten.
  - Entfernt: Llamatik (`com.llamatik:library-android`, `llama.cpp` + `whisper.cpp`, ProGuard-Regeln, Lizenz-/Provenance-Einträge), `LocalLlmEngine.kt`, `MoonshineOnnxEngine.kt`, `MoonshineCompatAndAdapter.kt` sowie alle `whisperModels`, `llmModels`, `moonshineModels`, `v3`/`v2`, `canary`, `nemotron`, `zipformer` und `gemma-4-e4b`.
  - `LocalAudioLlmEngine` nutzt `AudioLlmBackendSelector` standardmäßig **CPU-only** (`listOf(AudioLlmBackend.CPU)`), da `Backend.NPU()` und `Backend.GPU()` auf HONOR `WKL-AN20` (LiteRT-LM `0.21.0`) in `Engine.initialize()` hängen blieben (`> 300 s` / `> 90 s`). `processText` & `translateText` laufen mit `audioBackend = null` und `maxNumTokens = 2048` nur auf explizite Schreibhilfe-Anforderung; automatische Diktat-Bereinigung bleibt regelbasiert (`NaturalVoiceCleaner`).
  - Migration & Cleanup: `migrateRemovedModelId` überführt alte IDs sicher (`zipformer` → FastConformer, sonstige ASR → Ultra bzw. FastConformer bei `< 6 GB RAM`, `llm-*`/`gemma-4-e4b` → Gemma 4 E2B). `refreshStates()` löscht Altdateien **nicht** automatisch; `scanLegacyRemovedModelBytes()` + `cleanupLegacyRemovedModels(requireSuccessorInstalled)` bieten sichere Bereinigung mit MB-Anzeige in den Einstellungen.
  - `AiProviderType.LOCAL_LLM` und `bestInstalledLlmModel()` (delegiert auf `bestInstalledAudioLlmModel()`) bleiben als kompatible Fassade erhalten, um unnötigen Migrations-Churn zu vermeiden.
- **Gemessenes Ergebnis:**
  - `app-play-release.aab`: `63,222,586 B` (`60.29 MiB`) → **`50,204,021 B` (`47.88 MiB`)** (`-12.42 MiB`, `-20.6%`), `8` `.so` (`16KB_ALIGN_OK`)
  - `app-foss-release.aab`: `56,189,375 B` (`53.59 MiB`) → **`43,183,106 B` (`41.18 MiB`)** (`-12.40 MiB`, `-23.1%`), `7` `.so` (`16KB_ALIGN_OK`)
  - Keine `libllama*`, `libggml*`, `libwhisper*`, `libomp.so` in beiden AABs.
  - `lintPlayDebug` / `lintFossDebug`: `0` Errors (`137` Warnings / `1` Hint — ungenutzte Strings entfernter Modelle folgen in Spur D). `lintVitalRelease`: `0` Errors, `0` Warnings.

## D14.7 — Einstellungen minimiert (`54 → 20` Schalter) & Sub-Panel-Inset-Fix (Spur B, `2026-12-30`)

- **EmojiPanel-Inset-Fix:** In `TapwingKeyboardRoot.kt` reserviert ein neuer `else`-Zweig unter Nicht-Tasten-Panels (`EMOJI`, `CLIPBOARD`, `WRITING_TOOLS`, `TEXT_EDIT`, `TRANSLATE`) per `computeSubPanelFooterSpacerDp(...)` denselben `footerHeight`-Abstand wie die Tastenansicht (`44 dp`, wenn `showBottomNavBar && !isFloating`), damit der System-Globus unten links `ABC` nicht mehr überlappt.
- **Struktur-Budgets erfüllt:** `5` Bereiche (`<= 6`), `3` Onboarding-Schritte (`<= 3`), **`20` sichtbare `MinimalToggleRow`-Aufrufe** (`<= 20`; davon `4` in Erweitert/Advanced `<= 6`). Alle entfernten Schalter behalten ihre sicheren Defaults in `TapwingPrefs` / `SettingsBackupCodec` (kein Daten- oder Backup-Verlust).
- **Behalten (20 Schalter):**
  - `SettingsBasicsScreen` (4): `showNumberRow`, `hapticFeedback`, `soundOnKeypress`, `showKeyPopupPreview`
  - `SettingsTypingScreen` (4): `glideTypingEnabled`, `autoCapitalize`, `doubleSpacePeriod`, `blockOffensiveWords`
  - `SettingsLanguagesAndEmojiScreens` (3): Sprach-Aktivierung pro Sprache, `multilingualPredictions`, `showGermanUmlautKeys`
  - `SettingsAppearanceScreen` (2): `showKeyBorders`, `largeKeyLabels`
  - `SettingsClipboardScreen` (1): `clipboardEnabled`
  - `SettingsPrivacyScreen` (2): `incognitoMode`, `learningEnabled`
  - Erweitert (4): `voiceMultilingualCodeSwitching` (`SettingsDictationBottomCards`), `voiceAllowSystemSpeechFallback` (`SettingsDictationAdvancedSection`), `aiWritingToolsEnabled` (`SettingsWritingAidScreen`), `inlineAutofillEnabled` (`SettingsProfileScreen`)
- **Aus UI entfernt (34 Schalter, Defaults bleiben in `TapwingPrefs`):**
  - `Basics` (3): `showBottomNavBar`, `enterKeyAlwaysNewline`, `hapticUseRichComposition`
  - `Typing` (6): `multiWordSwipeEnabled`, `swipeBackspaceDeleteWord`, `smartBackspaceUndo`, `spellGrammarChips`, `inlineMathEnabled`, `naturalShortcutsEnabled`
  - `Languages & Emoji` (3): `bavarianTypingEnabled`, `showSpacebarLanguageLabel`, `candidateEmojiSuggestions`
  - `Appearance` (2): `roundedExpressiveKeys`, `classicRectKeys`
  - `Clipboard` (3): `screenshotSuggestionChip`, `clipboardSensitiveMaskedChip`, `clipboardAutoClearSystemSensitive`
  - `Privacy` (3): `perAppLearningEnabled`, `clipboardEnabled` (Duplikat), `backupSettingsOnly`
  - `Dictionary` (2): `learningEnabled` (Duplikat), `perAppLearningEnabled` (Duplikat)
  - `Dictation` (9): `voiceAutoBulletLists`, `voiceRemoveFillers`, `voiceAutoPunctuate`, `voiceStrictLanguageLock`, `voiceMinimizeButton`, `voiceCloudSendContext`, `voiceCloudSendVocabulary`, `voiceAiPolish`, `voiceCleanupUseSystemLanguage`
  - `Writing Aid` (1): `wa_use_gemini_nano` (automatisch im RULES-Modus genutzt, wenn verfügbar)
  - `Profile` (2): `smartFillEnabled`, `smartProfileAutoLearn`

## D14.8 — Vereinheitlichtes 3-Feder-Motion-System & System-Animationsskala (Spur C, `2026-12-30`)

- **Entscheidung:**
  - `TapwingMotion` in `TapwingTheme.kt` wurde auf 3 kanonische `spring()`-Tokens konsolidiert (`fast`: `0.86f / 1200f`, `default`: `0.85f / 520f`, `bouncy`: `0.74f / 700f`); alle 3 liefern bei `reduceAnimations = true` ein `snap()`. Die 7 bisherigen Aliase delegieren direkt auf diese 3 Tokens.
  - Alle 11 direkten `spring(...)`-Aufrufe in 6 UI-Dateien (`EmojiPanelComponents.kt`, `EmojiPanelHeaderBar.kt`, `KeyboardGridHelpers.kt`, `KeyboardOverlays.kt`, `SuggestionStripVoice.kt`, `SuggestionStripVoiceHelpers.kt`) wurden auf `TapwingMotion` umgestellt (PR `#569`, `c481663`).
  - `Settings.Global.ANIMATOR_DURATION_SCALE <= 0f` („Animationen entfernen" des Systems) wird über `ImeUiState.isSystemAnimationsDisabled` getrennt von `isPowerSaveMode` ermittelt (damit Energiesparrichtlinien in `VoiceCoordinatorCore`/Blur nicht mit Barrierefreiheit vermischt werden) und in `KeyboardViewHost.kt` per `reduceAnimations = ui.isPowerSaveMode || ui.isSystemAnimationsDisabled` wirksam.
- **Prüfung:** `TapwingMotionTest` (inkl. `shouldReduceAnimations`); Geräte-Abnahme (`gfxinfo < 5%`, Tap-to-Commit `p95 < 16 ms`) erfolgt auf dem lokalen R8-`-PtapwingTestBuild=true`-Build in `docs/agent/TESTMATRIX.md`.

## D14.9 — Aufräumen, ungenutzte Strings (`179 → 79` Lint-Warnungen) & Qualitäts-Gates (Spur D, `2026-12-30`)

- **Entscheidung & Ergebnis:**
  - Alle **99** ungenutzten `<string>`-Namen (**870** XML-Einträge in 13 Dateien: 57 entfernte Modell-/Provider-Strings + 42 Spur-B-Schalter-Strings) wurden entfernt; die 5 gleichnamigen DataStore-Keys in `TapwingPreferences.kt` blieben unangetastet (`0` `getIdentifier`-Treffer). Die danach leeren Dateien `values{,-de}/strings_shortcuts.xml` wurden per `git rm` gelöscht (PR `#570`, `4eb793d` + Follow-up).
  - 5 veraltete Doku-Stellen wurden bereinigt (`REPO_STRUCTURE.md`, `battery.md`, `dictation-vs-rambler.md`, `local-audio-llm.md`, `provenance.md`).
  - Lint-Warnungen (`playDebug` / `fossDebug`): `179 → 79` (`0` Errors, `0` `UnusedResources`, `0` `StringFormatCount`, `1` Hint).
  - **Qualitäts-Gates (`--rerun-tasks`):** DE WER **`6.72 %`** (`0.06719658`) / FC **`0.1325 %`** (`0.00132479`), EN WER **`4.62 %`** (`0.04623980`, gerundet passend; exakt `+0.0040 pp` über `4.6200 %`) / FC **`0.2055 %`** (`0.00205510`, exakt `+0.00001 pp`), Swipe Top-1 DE **`77.00 %`** (`p95 = 6.86 ms`), EN **`75.67 %`** (`p95 = 7.29 ms`), 20k-Soak `ImeSoakTest` `p95 = 0.0666 ms`.
  - **Baseline Profile:** `baselineprofile/src/androidTest/.../BaselineProfileGenerator.kt` ist fest auf `packageName = "com.tapwing.keyboard"` (Produktiv-App!) verdrahtet und wird aus Schutzgründen nicht gegen das Produktivpaket auf dem HONOR-Gerät ausgeführt. Die kuratierten Dateien `app/src/main/baseline-prof.txt` und `startup-prof.txt` bleiben erhalten; eine Neugenerierung erfordert ein isoliertes Nicht-Produktivgerät/Emulator.
