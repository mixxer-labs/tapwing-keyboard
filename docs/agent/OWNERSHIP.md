# Exclusive File Ownership (`docs/agent/OWNERSHIP.md`)

Stand: `2026-12-29` · Basis: `origin/main` @ `29fdaa2` (`v2.12.1`, `versionCode = 34`)

Every file modified during the autonomous improvement swarm has **exactly one** owner. If a track needs a change in another owner's file (especially Coordinator-only shared files), post the concrete change request on the swarm board instead of editing it directly.

Wave order:
- **Phase 0:** `baseline` (`chore/agent-phase0-baseline`)
- **Wave 1 (parallel, max 3 workers + `@verifier`):** Track A, Track B, Track D
- **Wave 2 (parallel as slots free up):** Track C, Track E, Track F (Track F dead-code/doc cleanup strictly after A–E merge)

---

## Track Ownership Matrix

| Track | Branch prefix | Exclusive production paths | Exclusive test / script / doc paths |
| --- | --- | --- | --- |
| **Track A** (`track-a-stability`) | `feat/track-a-*` / `fix/track-a-*` | `app/src/main/java/com/tapwing/keyboard/ime/` *(except `TextInputSwipeExt.kt`)*<br>`app/src/main/java/com/tapwing/keyboard/data/` *(except shared Preferences schema & migrations listed under Coordinator)*<br>`app/src/main/java/com/tapwing/keyboard/clipboard/`<br>`app/src/{play,foss}/java/com/tapwing/keyboard/clipboard/`<br>`app/src/{play,foss}/java/com/tapwing/keyboard/ime/`<br>`baselineprofile/` | `app/src/test/.../ime/`<br>`app/src/test/.../data/` *(except schema/migration tests coordinated with `@coordinator`)*<br>`ClipboardStoreTest.kt`, `ClipboardUpgradeTest.kt`, `ClipboardAndUndoEdgesTest.kt`, `AsyncPersistenceTest.kt`, `BatteryEfficiencyTest.kt`, `StorageMigrationAndDirectBootTest.kt`, `baselineprofile/` tests |
| **Track B** (`track-b-autocorrect`) | `feat/track-b-*` / `fix/track-b-*` | `app/src/main/java/com/tapwing/keyboard/dictionary/` *(excluding the 10 swipe files owned by Track C)*<br>`app/src/main/java/com/tapwing/keyboard/undo/` | `quality/QualityHarnessTest.kt`, `quality/PredictionRecallEvalTest.kt`, `quality/QualityMetrics.kt`, `quality/TouchNoiseSimulator.kt`, `quality/TypingCorpus.kt`, `SuggestionEngineTest.kt`, `AdaptiveDictionaryTest.kt`, `AdaptiveLearningUpgradeTest.kt`, `AutoCorrect*Test.kt`, `DictionaryAndSuggestionEdgesTest.kt`, `CustomDictionaryParserTest.kt`, `UndoManagerTest.kt`, `prediction/`, `dialect/`, non-swipe `dictionary/*Test.kt` |
| **Track C** (`track-c-swipe`) | `feat/track-c-*` / `fix/track-c-*` | `app/src/main/java/com/tapwing/keyboard/dictionary/CompositeSwipeDecoder.kt`<br>`app/src/main/java/com/tapwing/keyboard/dictionary/MultiWordSwipeSplitter.kt`<br>`app/src/main/java/com/tapwing/keyboard/dictionary/NeuralSwipeDecoder.kt`<br>`app/src/main/java/com/tapwing/keyboard/dictionary/NeuralSwipeEngineManager.kt`<br>`app/src/main/java/com/tapwing/keyboard/dictionary/SknnSwipeModelLoader.kt`<br>`app/src/main/java/com/tapwing/keyboard/dictionary/SknnSwipeModelRunner.kt`<br>`app/src/main/java/com/tapwing/keyboard/dictionary/SknnSwipeModelTypes.kt`<br>`app/src/main/java/com/tapwing/keyboard/dictionary/SwipeGestureDecoder.kt`<br>`app/src/main/java/com/tapwing/keyboard/dictionary/SwipeGestureGeometryExt.kt`<br>`app/src/main/java/com/tapwing/keyboard/dictionary/SwipeTraceRecorder.kt`<br>`app/src/main/java/com/tapwing/keyboard/ime/TextInputSwipeExt.kt`<br>`app/src/main/assets/models/` *(licence/SHA-256 & Coordinator approval required for weight changes)* | `SwipeGestureDecoderTest.kt`, `SwipeGestureDecoderBenchmarkTest.kt`, `SwipeTurningPointsTest.kt`, `TypingAndSwipeQualityBenchmarkTest.kt`, `quality/GermanSwipeRealEvalTest.kt`, `dictionary/MultiWordSwipeT24Test.kt`, `dictionary/NeuralSwipeDecoderTest.kt`, `dictionary/NeuralSwipeGateTest.kt`, `dictionary/SknnSwipeModelRunnerTest.kt`, `dictionary/SwipeTraceRecorderTest.kt`, `swipe/` |
| **Track D** (`track-d-dictation`) | `feat/track-d-*` / `fix/track-d-*` | `app/src/main/java/com/tapwing/keyboard/voice/`<br>`app/src/main/java/com/tapwing/keyboard/stt/`<br>`app/src/main/java/com/tapwing/keyboard/ai/`<br>`app/src/{play,foss}/java/com/tapwing/keyboard/ai/`<br>`app/src/play/java/com/tapwing/keyboard/voice/` | `scripts/dictation-eval/`<br>`app/src/test/.../voice/`<br>`app/src/test/.../stt/`<br>`app/src/test/.../ai/`<br>`VoiceReliabilityAndBenchmarkTest.kt`, `VoiceServicePaletteTest.kt`, `VoiceStructuralStateTest.kt`, `DictationErrorAndFidelityTest.kt`, `DictationProfilesAndCleanupUpgradeTest.kt`, `AudioSignalProcessorTest.kt`, `CleanupPromptBuilderTest.kt`, `SuperchargedSttAndLocalLlmTest.kt`, `SttAndAiPolicyEdgesTest.kt`, `TranslatePanelMicStateTest.kt`, `Dictation*InstrumentedTest.kt`, `SuggestionStripHoldToTalkInstrumentedTest.kt` |
| **Track E** (`track-e-ui-a11y`) | `feat/track-e-*` / `fix/track-e-*` | `app/src/main/java/com/tapwing/keyboard/ui/`<br>`app/src/main/java/com/tapwing/keyboard/settings/`<br>`app/src/main/java/com/tapwing/keyboard/emoji/`<br>`app/src/main/assets/layouts/` | `app/src/test/.../ui/`<br>`app/src/test/.../ux/`<br>`BoardTouchCoordinatorTest.kt`, `KeyboardLayoutsTest.kt`, `KeyboardGridMetricsTest.kt`, `SplitKeyboardTest.kt`, `ExpressiveUiAndFeaturesTest.kt`, `PopupAndAlternatesTest.kt`, `SpacebarTrackpadTest.kt`, `StabilityPerformanceAndA11yTest.kt`, `TouchPathPerformanceAndA11yT25Test.kt`, `SettingsUiInstrumentedTest.kt`, `AccessibilityAndRtlInstrumentedTest.kt` |
| **Track F** (`track-f-trust-size-qa`) | `feat/track-f-*` / `chore/track-f-*` | None in `app/src/main/` *(dead-code removal only after Tracks A–E merge, coordinated with `@coordinator`)* | `scripts/` *(except `scripts/dictation-eval/`)*<br>`docs/` *(including `docs/agent/BLINDTEST.md`; excluding Coordinator-owned `docs/agent/{PROGRESS,DECISIONS,OWNER,REPORT}.md`)*<br>`.github/`<br>`CloudConsentEnforcementTest.kt`, `PrivacyHardeningTest.kt`, `SensitiveEditorGuardTest.kt`, `ZeroPiiDiagnosticReportTest.kt`, `ReleaseProguardRulesTest.kt`, `SensitiveEditorInstrumentedTest.kt`, `StorageSecurityInstrumentedTest.kt`, `ReleaseSmokeTest.kt`, `EverydayKeyboardMatrixInstrumentedTest.kt` |

---

## Coordinator-Only Shared Files

Only `@coordinator` may modify the following files (workers request changes via the swarm board):

- `version.properties`
- `CHANGELOG.md`
- `README.md` (and generated sync outputs via `./scripts/sync-docs-version.sh`)
- `build.gradle.kts`, `app/build.gradle.kts`, `gradle/libs.versions.toml`
- `app/src/main/AndroidManifest.xml`, `app/src/play/AndroidManifest.xml`, `app/src/foss/AndroidManifest.xml`
- All `app/src/main/res/values*/strings.xml` (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-nl`, `values-pl`, `values-pt`, `values-tr`)
- DataStore / Preferences schema & migrations (`data/TapwingPreferences.kt`, `data/TapwingPreferenceModels.kt`, `data/TapwingPreferencesCodecExt.kt`, `data/StorageMigration.kt` when changing persisted keys or migrations)
- ProGuard rules (`app/proguard-rules.pro`, `app/proguard-release-smoke.pro`)
- Shared utilities (`app/src/main/java/com/tapwing/keyboard/util/`)
- Swarm coordination logs (`docs/agent/PROGRESS.md`, `docs/agent/DECISIONS.md`, `docs/agent/OWNER.md`, `docs/agent/REPORT.md`) after Phase 0 baseline merge

---

## Boundary Rules

1. **No cross-track edits:** `@verifier` rejects any PR touching files outside the author's row above.
2. **Swipe vs. Typing split:** `dictionary/` belongs to Track B **except** the 10 swipe files explicitly assigned to Track C. `ime/` belongs to Track A **except** `ime/TextInputSwipeExt.kt`, which belongs to Track C.
3. **Quality baseline integrity:** Track B owns `quality/QualityHarnessTest.kt` and may only *tighten* gates, never weaken `app/src/test/resources/quality/baseline_thresholds.json` or tune on held-out sets.
4. **Dead-code & doc cleanup:** Track F starts code cleanup only after Tracks A–E are merged into `main`.
5. **Rebase discipline:** After any PR squash-merges into `main`, active worktrees rebase before opening/updating their PRs.
