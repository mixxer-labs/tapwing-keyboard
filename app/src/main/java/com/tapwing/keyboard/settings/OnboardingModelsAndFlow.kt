// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.settings

import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.delay
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.ModelInstallState
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.ui.theme.pixelCanvasColor

internal enum class OnboardingStep {
    ENABLE_KEYBOARD,
    SELECT_KEYBOARD,
    READY
}

/**
 * Pure JVM-testable responsive layout policy for Onboarding under large font scales
 * (up to 200%+) and narrow viewports so buttons, chips, and badges never clip or truncate.
 */
internal object OnboardingLayoutPolicy {
    const val LARGE_FONT_SCALE_THRESHOLD: Float = 1.5f
    const val LANGUAGE_GRID_FONT_SCALE_THRESHOLD: Float = 1.4f
    const val NARROW_WIDTH_DP: Float = 340f
    const val MIN_TOUCH_TARGET_DP: Float = 48f

    fun shouldStackOnboardingControls(fontScale: Float, availableWidthDp: Float): Boolean =
        fontScale >= LARGE_FONT_SCALE_THRESHOLD || availableWidthDp < NARROW_WIDTH_DP

    fun resolveLanguagePillColumns(fontScale: Float, availableWidthDp: Float): Int =
        if (fontScale >= LANGUAGE_GRID_FONT_SCALE_THRESHOLD || availableWidthDp < NARROW_WIDTH_DP) 2 else 4
}

internal enum class EnableKeyboardExplainerState {
    NOT_SHOWN,
    VISIBLE,
    CONFIRMED
}

internal enum class EnableKeyboardAction {
    SHOW_PRIVACY_EXPLAINER,
    OPEN_SYSTEM_SETTINGS
}

internal enum class PlaygroundPrompt {
    SWIPE_OR_TYPE,
    DICTATE_SELF_CORRECTION
}

internal enum class PlaygroundStatus {
    IDLE,
    RUNNING,
    COMPLETED
}

internal data class PlaygroundState(
    val status: PlaygroundStatus = PlaygroundStatus.IDLE,
    val activePrompt: PlaygroundPrompt = PlaygroundPrompt.SWIPE_OR_TYPE,
    val completedPrompts: Set<PlaygroundPrompt> = emptySet(),
    val startedAtMs: Long? = null,
    val remainingSeconds: Int = OnboardingPlayground.DURATION_SECONDS,
    val swipeDraft: String = "",
    val dictationDraft: String = "",
    val isReadyToFinish: Boolean = false
) {
    fun draftFor(prompt: PlaygroundPrompt): String = when (prompt) {
        PlaygroundPrompt.SWIPE_OR_TYPE -> swipeDraft
        PlaygroundPrompt.DICTATE_SELF_CORRECTION -> dictationDraft
    }
}

/**
 * Pure JVM-testable 15-second guided playground state and timer model for Step 3 (READY).
 * All transitions accept an explicit monotonic timestamp (`nowMs`) so tests can drive time
 * deterministically with a fake clock.
 */
internal object OnboardingPlayground {
    const val DURATION_SECONDS: Int = 15
    const val DURATION_MS: Long = DURATION_SECONDS * 1_000L

    fun start(state: PlaygroundState, nowMs: Long): PlaygroundState =
        if (state.status == PlaygroundStatus.COMPLETED) {
            PlaygroundState(
                status = PlaygroundStatus.RUNNING,
                activePrompt = PlaygroundPrompt.SWIPE_OR_TYPE,
                startedAtMs = nowMs,
                remainingSeconds = DURATION_SECONDS
            )
        } else {
            state.copy(
                status = PlaygroundStatus.RUNNING,
                startedAtMs = state.startedAtMs ?: nowMs,
                remainingSeconds = if (state.status == PlaygroundStatus.IDLE) {
                    DURATION_SECONDS
                } else {
                    state.remainingSeconds
                },
                isReadyToFinish = false
            )
        }

    fun tick(state: PlaygroundState, nowMs: Long): PlaygroundState {
        if (state.status != PlaygroundStatus.RUNNING) return state
        val startedAt = state.startedAtMs ?: return state
        val elapsedMs = (nowMs - startedAt).coerceAtLeast(0L)
        val remainingMs = (DURATION_MS - elapsedMs).coerceAtLeast(0L)
        val remainingSeconds = ((remainingMs + 999L) / 1_000L).toInt().coerceIn(0, DURATION_SECONDS)
        return if (remainingMs == 0L) {
            state.copy(
                status = PlaygroundStatus.COMPLETED,
                remainingSeconds = 0,
                isReadyToFinish = true
            )
        } else {
            state.copy(remainingSeconds = remainingSeconds)
        }
    }

    fun selectPrompt(
        state: PlaygroundState,
        prompt: PlaygroundPrompt,
        nowMs: Long
    ): PlaygroundState {
        val base = when (state.status) {
            PlaygroundStatus.IDLE -> start(state, nowMs)
            PlaygroundStatus.RUNNING -> tick(state, nowMs)
            PlaygroundStatus.COMPLETED -> state
        }
        return base.copy(activePrompt = prompt)
    }

    fun updateDraft(
        state: PlaygroundState,
        prompt: PlaygroundPrompt,
        text: String,
        nowMs: Long
    ): PlaygroundState {
        val base = when {
            state.status == PlaygroundStatus.IDLE && text.isNotEmpty() -> start(state, nowMs)
            state.status == PlaygroundStatus.RUNNING -> tick(state, nowMs)
            else -> state
        }
        return when (prompt) {
            PlaygroundPrompt.SWIPE_OR_TYPE -> base.copy(swipeDraft = text)
            PlaygroundPrompt.DICTATE_SELF_CORRECTION -> base.copy(dictationDraft = text)
        }
    }

    fun completePrompt(
        state: PlaygroundState,
        prompt: PlaygroundPrompt,
        nowMs: Long
    ): PlaygroundState {
        val base = when (state.status) {
            PlaygroundStatus.IDLE -> start(state, nowMs)
            PlaygroundStatus.RUNNING -> tick(state, nowMs)
            PlaygroundStatus.COMPLETED -> state
        }
        val completed = base.completedPrompts + prompt
        val nextIncomplete = PlaygroundPrompt.entries.firstOrNull { it !in completed }
        return if (nextIncomplete == null) {
            base.copy(
                status = PlaygroundStatus.COMPLETED,
                completedPrompts = completed,
                remainingSeconds = 0,
                isReadyToFinish = true
            )
        } else {
            base.copy(
                completedPrompts = completed,
                activePrompt = nextIncomplete
            )
        }
    }

    fun reset(): PlaygroundState = PlaygroundState()

    fun elapsedProgress(state: PlaygroundState): Float = when (state.status) {
        PlaygroundStatus.IDLE -> 0f
        PlaygroundStatus.COMPLETED -> 1f
        PlaygroundStatus.RUNNING ->
            ((DURATION_SECONDS - state.remainingSeconds).toFloat() / DURATION_SECONDS.toFloat())
                .coerceIn(0f, 1f)
    }
}

/**
 * Pure JVM-testable 3-step beginner setup state machine:
 * 1) Enable Tapwing (with pre-warning privacy explainer before system settings)
 * -> 2) Select Tapwing -> 3) Ready + optional 1-click offline voice model.
 */
internal object OnboardingFlow {
    const val TOTAL_STEPS: Int = 3
    const val DEFAULT_ASSUMED_RAM_GB: Int = 4

    private val RECOMMENDED_SPEECH_MODEL_COMPARATOR: Comparator<LocalModelSpec> =
        compareByDescending<LocalModelSpec> { it.kind.isSherpa }
            .thenByDescending { it.nativePunctuation }
            .thenByDescending { it.minRamGb }
            .thenBy { if (it.supportedLanguages.isEmpty()) Int.MAX_VALUE else it.supportedLanguages.size }
            .thenByDescending { it.isRecommended }
            .thenBy { it.approxSizeMb }
            .thenBy { it.id }

    /**
     * Pure JVM-testable selection of the best local speech model for [totalRamGb] and
     * [languageCode] using only metadata from [models] (e.g. [LocalModelCatalog.speechModels]).
     * Never returns a non-speech model or a model whose `minRamGb` exceeds [totalRamGb].
     */
    fun selectRecommendedSpeechModel(
        models: List<LocalModelSpec>,
        totalRamGb: Int,
        languageCode: String
    ): LocalModelSpec? {
        if (totalRamGb <= 0) return null
        val withinRamBudget = models.filter {
            it.kind == com.tapwing.keyboard.ai.LocalModelKind.SHERPA_TRANSDUCER && it.minRamGb <= totalRamGb
        }
        if (withinRamBudget.isEmpty()) return null
        val matchingLocale = withinRamBudget.filter { it.supportsLocale(languageCode) }
        if (matchingLocale.isEmpty()) return null
        return matchingLocale.minWithOrNull(RECOMMENDED_SPEECH_MODEL_COMPARATOR)
    }

    fun resolveInitialStep(imeEnabled: Boolean, imeSelected: Boolean): OnboardingStep = when {
        imeEnabled && imeSelected -> OnboardingStep.READY
        imeEnabled -> OnboardingStep.SELECT_KEYBOARD
        else -> OnboardingStep.ENABLE_KEYBOARD
    }

    fun resolveAutoAdvanceStep(
        current: OnboardingStep,
        imeEnabled: Boolean,
        imeSelected: Boolean
    ): OnboardingStep = when (current) {
        OnboardingStep.ENABLE_KEYBOARD -> when {
            imeEnabled && imeSelected -> OnboardingStep.READY
            imeEnabled -> OnboardingStep.SELECT_KEYBOARD
            else -> OnboardingStep.ENABLE_KEYBOARD
        }
        OnboardingStep.SELECT_KEYBOARD -> if (imeSelected) OnboardingStep.READY else OnboardingStep.SELECT_KEYBOARD
        OnboardingStep.READY -> OnboardingStep.READY
    }

    fun resolveEnableKeyboardClick(
        imeEnabled: Boolean,
        explainerState: EnableKeyboardExplainerState
    ): EnableKeyboardAction = when {
        imeEnabled || explainerState == EnableKeyboardExplainerState.CONFIRMED ->
            EnableKeyboardAction.OPEN_SYSTEM_SETTINGS
        else -> EnableKeyboardAction.SHOW_PRIVACY_EXPLAINER
    }

    fun onEnableKeyboardClick(
        imeEnabled: Boolean,
        explainerState: EnableKeyboardExplainerState
    ): Pair<EnableKeyboardExplainerState, EnableKeyboardAction> =
        when (resolveEnableKeyboardClick(imeEnabled, explainerState)) {
            EnableKeyboardAction.OPEN_SYSTEM_SETTINGS ->
                explainerState to EnableKeyboardAction.OPEN_SYSTEM_SETTINGS
            EnableKeyboardAction.SHOW_PRIVACY_EXPLAINER ->
                EnableKeyboardExplainerState.VISIBLE to EnableKeyboardAction.SHOW_PRIVACY_EXPLAINER
        }

    fun onConfirmPrivacyExplainer(
        explainerState: EnableKeyboardExplainerState
    ): Pair<EnableKeyboardExplainerState, EnableKeyboardAction?> =
        if (explainerState == EnableKeyboardExplainerState.VISIBLE) {
            EnableKeyboardExplainerState.CONFIRMED to EnableKeyboardAction.OPEN_SYSTEM_SETTINGS
        } else {
            explainerState to null
        }

    fun onDismissPrivacyExplainer(): EnableKeyboardExplainerState =
        EnableKeyboardExplainerState.NOT_SHOWN

    fun recommendedBeginnerVoiceModel(
        locale: String,
        totalRamGb: Int = DEFAULT_ASSUMED_RAM_GB
    ): LocalModelSpec =
        selectRecommendedSpeechModel(
            models = LocalModelCatalog.speechModels,
            totalRamGb = totalRamGb,
            languageCode = locale
        ) ?: LocalModelCatalog.recommendedSherpa()
}
