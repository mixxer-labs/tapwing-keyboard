// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LocalModelValidationTest {

    @Test
    fun validatesLiteRtLmHeaderStrictlyAndRejectsGgufOrHtml() {
        val litert = File.createTempFile("gemma_", ".litertlm")
        val gguf = File.createTempFile("llm_", ".gguf")
        val html = File.createTempFile("bad_", ".litertlm")
        try {
            litert.writeBytes("LITERTLM\u0000\u0001".toByteArray(Charsets.US_ASCII))
            gguf.writeBytes("GGUF\u0003\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII))
            html.writeBytes("<html".toByteArray(Charsets.US_ASCII))

            assertTrue(LocalModelManager.hasValidModelHeader(litert, LocalModelKind.LOCAL_AUDIO_LLM))
            assertFalse(LocalModelManager.hasValidModelHeader(gguf, LocalModelKind.LOCAL_AUDIO_LLM))
            assertFalse(LocalModelManager.hasValidModelHeader(html, LocalModelKind.LOCAL_AUDIO_LLM))
            assertFalse(LocalModelManager.hasValidModelHeader(litert, LocalModelKind.SHERPA_TRANSDUCER))
        } finally {
            litert.delete()
            gguf.delete()
            html.delete()
        }
    }

    @Test
    fun audioLlmBackendSelectorDefaultsToCpuOnly() {
        val selector = AudioLlmBackendSelector()
        val tried = mutableListOf<AudioLlmBackend>()
        val selected = selector.selectAndLoad("gemma-4-E2B-it.litertlm") { backend ->
            tried += backend
        }
        assertEquals(AudioLlmBackend.CPU, selected)
        assertEquals(listOf(AudioLlmBackend.CPU), tried)
    }

    @Test
    fun sherpaTranslationCapabilityUsesAsrPlusTextTranslation() {
        val parakeet = LocalModelCatalog.findById(LocalModelCatalog.ID_PARAKEET_ULTRA)!!
        val gemma = LocalModelCatalog.findById(LocalModelCatalog.ID_GEMMA4_E2B)!!
        assertEquals(
            LocalSpeechTranslationCapability.ASR_PLUS_TEXT_TRANSLATION,
            LocalInferenceEngine.resolveTranslationCapability(parakeet, "en")
        )
        assertEquals(
            LocalSpeechTranslationCapability.NONE,
            LocalInferenceEngine.resolveTranslationCapability(gemma, "en")
        )
    }
}
