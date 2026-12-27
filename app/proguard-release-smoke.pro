# SPDX-License-Identifier: GPL-3.0-or-later
#
# Test-only ProGuard rules injected exclusively by .github/workflows/release-smoke.yml
# (via release-test.init.gradle) so AndroidJUnitRunner, Compose UI test hooks, and
# ReleaseSmokeTest can link across the -applymapping boundary against the R8-minified
# release APK without adding keep rules to production Play/FOSS releases.
#
# Production-critical entry points (TapwingInputMethodService, SettingsActivity,
# TapwingBackupAgent, ML Kit, Sherpa-ONNX, Llamatik, Room, WorkManager, Startup)
# are intentionally NOT listed here so regressions in app/proguard-rules.pro fail here.

# AndroidJUnitRunner & Kotlin stdlib ABI used directly by androidTest
-keep class androidx.tracing.** { *; }
-keep class androidx.activity.** { *; }
-keep class androidx.collection.** { *; }
-keep class androidx.concurrent.futures.** { *; }
-keep class androidx.core.os.** { *; }
-keep class androidx.core.view.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.atomicfu.** { *; }
-keep class kotlinx.coroutines.** { *; }

# Compose UI test harness hooks (createAndroidComposeRule / semantics / input)
-keep class androidx.compose.runtime.** { *; }
-keep class androidx.compose.ui.** { *; }

# Pure Kotlin state/policy/layout helpers & R.string constants invoked directly by ReleaseSmokeTest
-keep class com.tapwing.keyboard.R$string { *; }
-keep class com.tapwing.keyboard.ui.keyboard.KeyboardLayouts { *; }
-keep class com.tapwing.keyboard.ui.keyboard.KeyboardLayoutPage { *; }
-keep class com.tapwing.keyboard.ui.keyboard.KeyActionType { *; }
-keep class com.tapwing.keyboard.ui.keyboard.KeySpec { *; }
-keep class com.tapwing.keyboard.ui.keyboard.BoardTouchCoordinatorKt { *; }
-keep class com.tapwing.keyboard.ui.keyboard.ShiftState { *; }
-keep class com.tapwing.keyboard.ui.keyboard.ShiftTapResult { *; }
-keep class com.tapwing.keyboard.ui.keyboard.RichHapticsEngine { *; }
-keep class com.tapwing.keyboard.ui.keyboard.RichHapticsEngine$* { *; }
-keep class com.tapwing.keyboard.voice.VoicePipelinePolicy { *; }
-keep class com.tapwing.keyboard.voice.VoicePolicyInput { *; }
-keep class com.tapwing.keyboard.voice.VoiceSessionPlan { *; }
-keep class com.tapwing.keyboard.data.FullBackupArchiveCodec { *; }
-keep class com.tapwing.keyboard.data.FullBackupArchiveCodec$* { *; }
-keep class com.tapwing.keyboard.data.InstallIdentityGuard { *; }
-keep class com.tapwing.keyboard.data.TapwingPrefs { *; }
-keep class com.tapwing.keyboard.data.VoiceDictationMode { *; }
-keep class com.tapwing.keyboard.data.VoiceProcessingMode { *; }
