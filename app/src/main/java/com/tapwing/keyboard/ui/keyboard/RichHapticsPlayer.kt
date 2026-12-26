// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import com.tapwing.keyboard.data.TapwingPrefs
import java.util.concurrent.ConcurrentHashMap

/**
 * Executes [RichHapticsEngine] plans on a [View].
 *
 * Defaults to standard system touch haptics via [View.performHapticFeedback] (without
 * `FLAG_IGNORE_*`) so OEM ROMs such as Honor MagicOS play reliable feedback and honor
 * system-wide haptic settings. Optional rich composition primitives (API 31+) are only
 * attempted when explicitly opted in AND the exact requested primitive ID reports support
 * via a non-empty `areAllPrimitivesSupported(primitiveId)` call; any unsupported result
 * or runtime failure falls back once to [View.performHapticFeedback]. Never throws.
 */
object RichHapticsPlayer {

    internal interface HapticsBackend {
        fun hasVibrator(): Boolean
        fun isPrimitiveSupported(primitiveId: Int): Boolean
        fun vibrateComposition(primitiveId: Int, scale: Float): Boolean
        fun performSystemHaptic(fallbackConstant: Int): Boolean
    }

    private val primitiveSupportCache = ConcurrentHashMap<Int, Boolean>()

    private val allEnginePrimitives = intArrayOf(
        RichHapticsEngine.PRIMITIVE_LOW_TICK,
        RichHapticsEngine.PRIMITIVE_CLICK,
        RichHapticsEngine.PRIMITIVE_THUD,
        RichHapticsEngine.PRIMITIVE_TICK
    )

    internal fun clearCacheForTesting() {
        primitiveSupportCache.clear()
    }

    fun play(view: View, kind: RichHapticsEngine.Kind, prefs: TapwingPrefs): Boolean =
        playWithBackend(
            kind = kind,
            prefs = prefs,
            apiLevel = Build.VERSION.SDK_INT,
            backend = AndroidHapticsBackend(view)
        )

    fun supportsAnyRichPrimitive(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val vibrator = resolveVibrator(context) ?: return false
        if (!runCatching { vibrator.hasVibrator() }.getOrDefault(false)) return false
        return allEnginePrimitives.any { enginePrimitive ->
            primitiveSupportCache.getOrPut(enginePrimitive) {
                querySinglePrimitiveSupported(vibrator, enginePrimitive)
            }
        }
    }

    internal fun playWithBackend(
        kind: RichHapticsEngine.Kind,
        prefs: TapwingPrefs,
        apiLevel: Int,
        backend: HapticsBackend
    ): Boolean {
        if (!prefs.hapticFeedback) return false
        val requestedPrimitive = RichHapticsEngine.primitiveFor(kind)
        val primitiveSupported = if (apiLevel >= 31 && prefs.hapticUseRichComposition) {
            runCatching {
                backend.hasVibrator() && primitiveSupportCache.getOrPut(requestedPrimitive) {
                    backend.isPrimitiveSupported(requestedPrimitive)
                }
            }.getOrDefault(false)
        } else {
            false
        }
        val plan = RichHapticsEngine.decide(
            kind = kind,
            intensityPercent = prefs.hapticIntensityPercent,
            apiLevel = apiLevel,
            primitivesSupported = primitiveSupported,
            preferRichComposition = prefs.hapticUseRichComposition
        )
        if (plan.useComposition) {
            val played = runCatching {
                backend.vibrateComposition(plan.primitive, (plan.amplitudePercent / 100f).coerceIn(0.1f, 1.0f))
            }.getOrDefault(false)
            if (played) return true
        }
        return runCatching { backend.performSystemHaptic(plan.fallbackConstant) }.getOrDefault(false)
    }

    private fun resolveVibrator(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private fun toAndroidPrimitive(enginePrimitive: Int): Int = when (enginePrimitive) {
        RichHapticsEngine.PRIMITIVE_CLICK -> VibrationEffect.Composition.PRIMITIVE_CLICK
        RichHapticsEngine.PRIMITIVE_THUD -> VibrationEffect.Composition.PRIMITIVE_THUD
        RichHapticsEngine.PRIMITIVE_TICK -> VibrationEffect.Composition.PRIMITIVE_TICK
        else -> VibrationEffect.Composition.PRIMITIVE_LOW_TICK
    }

    private fun querySinglePrimitiveSupported(vibrator: Vibrator, enginePrimitive: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val androidPrimitive = toAndroidPrimitive(enginePrimitive)
        return runCatching {
            vibrator.areAllPrimitivesSupported(androidPrimitive)
        }.getOrDefault(false)
    }

    private class AndroidHapticsBackend(private val view: View) : HapticsBackend {
        private val vibrator: Vibrator? get() = resolveVibrator(view.context)

        override fun hasVibrator(): Boolean = runCatching {
            vibrator?.hasVibrator() == true
        }.getOrDefault(false)

        override fun isPrimitiveSupported(primitiveId: Int): Boolean {
            val vib = vibrator ?: return false
            return querySinglePrimitiveSupported(vib, primitiveId)
        }

        override fun vibrateComposition(primitiveId: Int, scale: Float): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
            val vib = vibrator ?: return false
            return runCatching {
                val effect = VibrationEffect.startComposition()
                    .addPrimitive(toAndroidPrimitive(primitiveId), scale.coerceIn(0.1f, 1.0f))
                    .compose()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val attrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
                    vib.vibrate(effect, attrs)
                } else {
                    @Suppress("DEPRECATION")
                    vib.vibrate(effect)
                }
                true
            }.getOrDefault(false)
        }

        override fun performSystemHaptic(fallbackConstant: Int): Boolean {
            val constant = when (fallbackConstant) {
                RichHapticsEngine.FALLBACK_CONFIRM ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
                    else HapticFeedbackConstants.KEYBOARD_TAP
                RichHapticsEngine.FALLBACK_LONG_PRESS -> HapticFeedbackConstants.LONG_PRESS
                RichHapticsEngine.FALLBACK_CLOCK_TICK -> HapticFeedbackConstants.CLOCK_TICK
                else -> HapticFeedbackConstants.KEYBOARD_TAP
            }
            return runCatching { view.performHapticFeedback(constant) }.getOrDefault(false)
        }
    }
}
