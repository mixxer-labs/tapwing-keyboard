// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies that native model failures (RuntimeException, UnsatisfiedLinkError, LinkageError)
 * cannot abort teardown or crash the keyboard IME process.
 */
class NativeCrashIsolationTest {

    @Test
    fun screenOffTeardownIsolatesRuntimeAndLinkageErrorsAcrossAllSteps() {
        val events = mutableListOf<String>()

        teardownEnginesForScreenOff(
            isolatedAiClient = null,
            cancelVoice = {
                events += "cancelVoice"
                throw RuntimeException("simulated voice cancel failure")
            },
            clearSensitiveClipboard = {
                events += "clearSensitiveClipboard"
            },
            clearKeyCache = {
                events += "clearKeyCache"
                throw UnsatisfiedLinkError("simulated native key wipe error")
            },
            unloadLocalEngines = {
                events += "unloadLocalEngines"
                throw UnsatisfiedLinkError("libllama.so missing symbol")
            }
        )

        assertEquals(
            listOf("cancelVoice", "clearSensitiveClipboard", "clearKeyCache", "unloadLocalEngines"),
            events
        )
    }

    @Test
    fun runNativeUnloadSafelyIsolatesExceptionsAndLinkageErrors() {
        val calls = mutableListOf<String>()

        val ok1 = runNativeUnloadSafely("whisper") {
            calls += "whisper"
            throw UnsatisfiedLinkError("native crash")
        }
        val ok2 = runNativeUnloadSafely("llm") {
            calls += "llm"
            throw IllegalStateException("corrupt handle")
        }
        val ok3 = runNativeUnloadSafely("sherpa") {
            calls += "sherpa"
        }

        assertFalse(ok1)
        assertFalse(ok2)
        assertTrue(ok3)
        assertEquals(listOf("whisper", "llm", "sherpa"), calls)
    }

    @Test
    fun speechTranslationRouterRecoversWhenLocalLlmThrowsNativeLinkageError() = runTest {
        val plan = SpeechTranslationRouter.resolvePlan(
            SpeechTranslationRoutingInput(
                sourceLanguage = "de",
                targetLanguage = "en",
                hasInstalledAnyLocalAsr = true,
                hasInstalledLocalLlm = true,
                geminiNanoAvailable = false
            )
        )
        assertEquals(SpeechTranslationRoute.LOCAL_ASR_PLUS_LOCAL_LLM, plan.route)

        val result = SpeechTranslationRouter.execute(
            plan = plan,
            onLocalLlm = {
                throw UnsatisfiedLinkError("simulated native llama.cpp failure")
            }
        )

        assertTrue("Native linkage error must return Result.failure instead of crashing IME", result.isFailure)
        assertTrue(result.exceptionOrNull() is UnsatisfiedLinkError)
    }

    @Test
    fun speechTranslationRouterFallsBackWhenFirstLocalRouteThrows() = runTest {
        val plan = SpeechTranslationRouter.resolvePlan(
            SpeechTranslationRoutingInput(
                sourceLanguage = "de",
                targetLanguage = "en",
                hasInstalledWhisperModel = true,
                hasInstalledAnyLocalAsr = true,
                hasInstalledLocalLlm = true,
                geminiNanoAvailable = true
            )
        )
        val result = SpeechTranslationRouter.execute(
            plan = plan,
            onWhisperDirectEnglish = { throw UnsatisfiedLinkError("whisper JNI error") },
            onGeminiNano = { Result.success("Hello world") }
        )

        assertTrue(result.isSuccess)
        val execution = result.getOrThrow()
        assertEquals("Hello world", execution.translatedText)
        assertEquals(SpeechTranslationRoute.LOCAL_ASR_PLUS_GEMINI_NANO, execution.usedRoute)
        assertTrue(execution.fallbackUsed)
    }
}
