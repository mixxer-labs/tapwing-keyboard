# Hardware Capability & Fallback Matrix (A18)

**Stand:** `2026-12-26` · Applies to `com.tapwing.keyboard` (`versionCode = 31`, `2.11.1`)

Optional hardware-dependent features MUST never block standard typing or local voice dictation when unsupported. This matrix documents exact API/hardware gates and safe fallbacks.

| Capability | Source / Gate | Supported Hardware / API | Fallback When Unsupported / Disabled | Verification Status |
| --- | --- | --- | --- | --- |
| **Standard Keypress Haptics** | `RichHapticsPlayer` (`View.performHapticFeedback`, no `FLAG_IGNORE_*`) | All Android 10+ devices with vibrator enabled in system settings | Respects `false` / system suppression; zero retries, zero crash | JVM verified (`RichHapticsPlayerTest`); **Honor Magic 9 Pro Max tactile check open** |
| **Rich Composition LRA Haptics (opt-in)** | `RichHapticsEngine.decide(preferRichComposition = true)` + non-empty `areAllPrimitivesSupported(id)` | API 31+ motors reporting support for the exact `PRIMITIVE_*` constant | Falls back once to matching `View.performHapticFeedback` constant; slider hidden if unsupported | JVM verified (`RichHapticsPlayerTest`); hardware check open |
| **Hardware Blur / Translucent Effects** | `RichHapticsEngine.shouldUseHardwareBlur` | API 31+, `powerSaveMode == false`, `highContrast == false` | Solid high-contrast / flat surface (battery & readability preserved) | JVM verified (`RichHapticsEngineTest`) |
| **Stylus Handwriting & Gestures** | `StylusHandwritingController` | Stylus-capable API 33/34+ devices & compatible host editors | Standard touch typing & keyboard gestures; degenerate/empty strokes map to `StylusGesture.None` | JVM fallback verified; **physical stylus check open** |
| **On-Device System AI (AICore / Gemini Nano)** | `play` flavor only (`com.google.android.apps.aicore.service.BIND_SERVICE`) | Supported AICore devices | Local GGUF LLM (if downloaded) or deterministic local rules (`LOCAL_RULES_ONLY`) | Policy unit-tested; **AICore hardware check open** |
| **Local Audio-LLM (LiteRT-LM)** | `LocalModelCatalog.audioLlmModels`, RAM ≥ 6 GB, non-power-save, safe thermal state | High-RAM ARM64 devices with downloaded `.litertlm` | Sherpa/Whisper local offline STT (`VoicePipelinePolicy`) | Policy unit-tested; **real-device thermal/RAM check open** |
| **Play for On-Device AI Asset Packs (PODAI)** | `app/build.gradle.kts` (`-Ptapwing.enablePodai=true`, `play`-only) | Off by default | In-app SHA-256-verified HTTPS downloads (`LocalModelManager`) | Off by default; Play pack install untested |
| **Memory Tagging Extension (MTE)** | `android:memtagMode="async"` in `AndroidManifest.xml` | ARMv9 MTE-capable devices | Ignored cleanly on non-MTE devices | Declared in manifest |
| **60 / 120 Hz Refresh Rates** | Compose frame pacing + Baseline Profile (`startup-prof.txt`) | All display refresh rates | No hardcoded 60 Hz assumptions in typing loop | Frame-budget hardware measurement open (A13) |
