// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceEngineMode
import com.tapwing.keyboard.data.VoiceProcessingMode

/**
 * Pure policy helpers documenting and enforcing Tapwing's dictation defaults:
 * - Local-first by default (no cloud audio/cleanup without explicit per-provider CloudConsent)
 * - No profanity filter or word censoring
 * - No unrequested language switching when strict lock is active or multilingual is disabled
 * - 1-tap toggle to/from [VoiceDictationMode.VERBATIM] ("Wortwörtlich")
 */
object DictationDefaultsPolicy {

    /**
     * Returns true when [prefs] stays strictly local-first (no cloud consent granted,
     * no unrequested system-speech cloud fallback, and local-first engine/processing mode).
     */
    fun isLocalFirstEffective(prefs: TapwingPrefs): Boolean =
        prefs.consentedCloudProviders.isEmpty() &&
            !prefs.voiceAllowSystemSpeechFallback &&
            prefs.voiceProcessingMode != VoiceProcessingMode.BEST_QUALITY &&
            prefs.voiceEngine != VoiceEngineMode.CLOUD &&
            prefs.voiceEngine != VoiceEngineMode.GEMINI_LIVE

    /**
     * Tapwing never masks or censors dictated profanity.
     */
    fun isProfanityFilterEnabled(): Boolean = false

    /**
     * Returns true only when the user enabled multilingual code-switching and did not lock
     * dictation to a single language.
     */
    fun isLanguageSwitchAllowed(
        multilingualEnabled: Boolean,
        strictLanguageLock: Boolean
    ): Boolean = multilingualEnabled && !strictLanguageLock

    fun isVerbatim(mode: VoiceDictationMode): Boolean =
        mode == VoiceDictationMode.VERBATIM

    /**
     * Computes a 1-tap toggle between [VoiceDictationMode.VERBATIM] ("Wortwörtlich") and the
     * user's previous non-verbatim mode. Returns `(nextMode, rememberedNonVerbatimMode)`.
     */
    fun toggleVerbatim(
        currentMode: VoiceDictationMode,
        previousNonVerbatimMode: VoiceDictationMode = VoiceDictationMode.NATURAL_CLEANUP
    ): Pair<VoiceDictationMode, VoiceDictationMode> {
        val safePrevious = previousNonVerbatimMode.takeIf { it != VoiceDictationMode.VERBATIM }
            ?: VoiceDictationMode.NATURAL_CLEANUP
        return if (currentMode == VoiceDictationMode.VERBATIM) {
            safePrevious to safePrevious
        } else {
            VoiceDictationMode.VERBATIM to currentMode
        }
    }
}
