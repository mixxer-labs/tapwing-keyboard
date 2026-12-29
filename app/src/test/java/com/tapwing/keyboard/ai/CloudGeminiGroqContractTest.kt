// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import com.sun.net.httpserver.HttpServer
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.stt.CloudRateLimitTracker
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger

/**
 * Contract tests for the two remaining cloud providers (Gemini & Groq):
 * valid key (200), missing key (local guard, no network), invalid key (401/403),
 * offline/unreachable port, timeout, rate limit (429 + Retry-After cooldown),
 * and safe migration away from removed providers.
 */
class CloudGeminiGroqContractTest {

    private lateinit var server: HttpServer
    private var port: Int = 0
    private val geminiStatus = AtomicInteger(200)
    private val groqStatus = AtomicInteger(200)
    private val geminiRetryAfter = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private val groqRetryAfter = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private val geminiDelayMs = AtomicInteger(0)
    private val groqDelayMs = AtomicInteger(0)
    private val requestCount = AtomicInteger(0)

    @Before
    fun setUp() {
        CloudRateLimitTracker.shared.recordSuccess(AiProviderType.GEMINI_API.name)
        CloudRateLimitTracker.shared.recordSuccess(AiProviderType.GROQ_API.name)
        requestCount.set(0)
        geminiStatus.set(200)
        groqStatus.set(200)
        geminiRetryAfter.set(null)
        groqRetryAfter.set(null)
        geminiDelayMs.set(0)
        groqDelayMs.set(0)

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        port = server.address.port
        server.createContext("/gemini") { ex ->
            requestCount.incrementAndGet()
            val delay = geminiDelayMs.get()
            if (delay > 0) Thread.sleep(delay.toLong())
            val code = geminiStatus.get()
            geminiRetryAfter.get()?.let { ex.responseHeaders.add("Retry-After", it) }
            val body = if (code == 200) {
                """{"candidates":[{"content":{"parts":[{"text":"Hallo Welt."}]}}]}"""
            } else {
                """{"error":{"message":"err"}}"""
            }
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/groq") { ex ->
            requestCount.incrementAndGet()
            val delay = groqDelayMs.get()
            if (delay > 0) Thread.sleep(delay.toLong())
            val code = groqStatus.get()
            groqRetryAfter.get()?.let { ex.responseHeaders.add("Retry-After", it) }
            val body = if (code == 200) {
                """{"choices":[{"message":{"content":"Hello world."}}]}"""
            } else {
                """{"error":{"message":"err"}}"""
            }
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
        CloudRateLimitTracker.shared.recordSuccess(AiProviderType.GEMINI_API.name)
        CloudRateLimitTracker.shared.recordSuccess(AiProviderType.GROQ_API.name)
    }

    @Test
    fun onlyGeminiAndGroqRemainAsCloudProviders() {
        assertEquals(
            listOf(AiProviderType.GEMINI_API, AiProviderType.GROQ_API),
            SecureKeyStorage.CLOUD_PROVIDERS
        )
        assertEquals(
            setOf(AiProviderType.GEMINI_API, AiProviderType.GROQ_API),
            CloudProviderPolicy.disclosures.keys
        )
        assertEquals("gemini-3.8-flash", AiModelCatalog.defaultTextModelFor(AiProviderType.GEMINI_API))
        assertEquals("gemini-3.5-transcribe", AiModelCatalog.defaultAudioModelFor(AiProviderType.GEMINI_API))
        assertEquals("openai/gpt-oss-20b", AiModelCatalog.defaultTextModelFor(AiProviderType.GROQ_API))
        assertEquals("whisper-large-v3-turbo", AiModelCatalog.defaultAudioModelFor(AiProviderType.GROQ_API))
    }

    @Test
    fun removedCloudProvidersMigrateSafelyToLocalRulesWithoutSilentCloudSwitch() {
        for (removed in listOf("OPENROUTER_API", "XAI_API", "OPENAI_COMPATIBLE", "openrouter_api")) {
            assertEquals(
                AiProviderType.LOCAL_RULES,
                TapwingPreferencesRepository.resolveLegacyDictationProvider(removed, AiProviderType.GEMINI_API)
            )
            assertEquals(
                AiProviderType.LOCAL_RULES,
                TapwingPreferencesRepository.resolveLegacyDictationProvider(removed, AiProviderType.GROQ_API)
            )
        }
    }

    @Test
    fun missingApiKeyFailsLocallyWithoutNetworkRequestForBothProviders() = runTest {
        assumeTrue(DistributionCapabilities.CLOUD_ENABLED)
        val geminiConsent = CloudProviderPolicy.requireConsent(setOf(AiProviderType.GEMINI_API.name), AiProviderType.GEMINI_API)
        val groqConsent = CloudProviderPolicy.requireConsent(setOf(AiProviderType.GROQ_API.name), AiProviderType.GROQ_API)

        val gRes = CloudAiClient.rewrite(
            text = "Hallo", action = WritingAction.PROOFREAD, locale = "de",
            provider = AiProviderType.GEMINI_API, apiKey = "   ", model = "", customEndpoint = "", consent = geminiConsent
        )
        val qRes = CloudAiClient.rewrite(
            text = "Hello", action = WritingAction.PROOFREAD, locale = "en",
            provider = AiProviderType.GROQ_API, apiKey = "", model = "", customEndpoint = "", consent = groqConsent
        )
        assertTrue(gRes is CloudAiResult.Failure && gRes.message.contains("API key", ignoreCase = true))
        assertTrue(qRes is CloudAiResult.Failure && qRes.message.contains("API key", ignoreCase = true))
        assertEquals(0, requestCount.get())
    }

    @Test
    fun geminiAndGroqHandle200And401And403And429WithCooldown() = runTest {
        val parts = CloudAiClient.buildPromptParts("Hallo", WritingAction.PROOFREAD, "de")

        // 200 OK
        val (g200, gOk) = CloudAiClient.callGeminiSingleModel(
            apiKey = "valid-gemini", cleanModel = "gemini-3.8-flash",
            parts = parts, fastMode = true,
            geminiEndpointOverride = "http://127.0.0.1:$port/gemini"
        )
        assertEquals(200, g200)
        assertEquals(CloudAiResult.Success("Hallo Welt.", "Gemini (gemini-3.8-flash)"), gOk)

        val (q200, qOk) = CloudAiClient.callOpenAiCompatibleWithStatus(
            apiKey = "valid-groq", model = "openai/gpt-oss-20b",
            endpoint = "http://127.0.0.1:$port/groq", parts = parts, fastMode = true,
            label = "Groq (openai/gpt-oss-20b)", rateLimitKey = AiProviderType.GROQ_API.name
        )
        assertEquals(200, q200)
        assertEquals(CloudAiResult.Success("Hello world.", "Groq (openai/gpt-oss-20b)"), qOk)

        // 401 & 403 invalid key
        for (badCode in listOf(401, 403)) {
            geminiStatus.set(badCode)
            groqStatus.set(badCode)
            val (gc, gr) = CloudAiClient.callGeminiSingleModel(
                apiKey = "bad", cleanModel = "gemini-3.8-flash",
                parts = parts, fastMode = true,
                geminiEndpointOverride = "http://127.0.0.1:$port/gemini"
            )
            val (qc, qr) = CloudAiClient.callOpenAiCompatibleWithStatus(
                apiKey = "bad", model = "openai/gpt-oss-20b",
                endpoint = "http://127.0.0.1:$port/groq", parts = parts, fastMode = true,
                label = "Groq", rateLimitKey = AiProviderType.GROQ_API.name
            )
            assertEquals(badCode, gc)
            assertTrue(gr is CloudAiResult.Failure)
            assertEquals(badCode, qc)
            assertTrue(qr is CloudAiResult.Failure)
        }

        // 429 rate-limit with Retry-After activates cooldown
        geminiStatus.set(429)
        geminiRetryAfter.set("30")
        val (g429, gRl) = CloudAiClient.callGeminiSingleModel(
            apiKey = "valid", cleanModel = "gemini-3.8-flash",
            parts = parts, fastMode = true,
            geminiEndpointOverride = "http://127.0.0.1:$port/gemini"
        )
        assertEquals(429, g429)
        assertTrue(gRl is CloudAiResult.Failure)
        assertTrue(CloudRateLimitTracker.shared.isCoolingDown(AiProviderType.GEMINI_API.name))

        groqStatus.set(429)
        groqRetryAfter.set("30")
        val (q429, qRl) = CloudAiClient.callOpenAiCompatibleWithStatus(
            apiKey = "valid", model = "openai/gpt-oss-20b",
            endpoint = "http://127.0.0.1:$port/groq", parts = parts, fastMode = true,
            label = "Groq", rateLimitKey = AiProviderType.GROQ_API.name
        )
        assertEquals(429, q429)
        assertTrue(qRl is CloudAiResult.Failure)
        assertTrue(CloudRateLimitTracker.shared.isCoolingDown(AiProviderType.GROQ_API.name))
    }

    @Test
    fun offlineClosedPortReturnsFailureForBothProviders() = runTest {
        val unusedPort = ServerSocket(0).use { it.localPort }
        val parts = CloudAiClient.buildPromptParts("Hallo", WritingAction.PROOFREAD, "de")

        val (gc, gr) = CloudAiClient.callGeminiSingleModel(
            apiKey = "valid", cleanModel = "gemini-3.8-flash",
            parts = parts, fastMode = true,
            geminiEndpointOverride = "http://127.0.0.1:$unusedPort/gemini"
        )
        val (qc, qr) = CloudAiClient.callOpenAiCompatibleWithStatus(
            apiKey = "valid", model = "openai/gpt-oss-20b",
            endpoint = "http://127.0.0.1:$unusedPort/groq", parts = parts, fastMode = true,
            label = "Groq", rateLimitKey = AiProviderType.GROQ_API.name
        )
        assertEquals(-1, gc)
        assertTrue(gr is CloudAiResult.Failure)
        assertEquals(-1, qc)
        assertTrue(qr is CloudAiResult.Failure)
    }

    @Test
    fun slowServerTriggersClientTimeoutFailure() = runTest {
        val parts = CloudAiClient.buildPromptParts("Hallo", WritingAction.PROOFREAD, "de")
        // Verify fast-mode read timeout (10s) triggers IOException cleanly when server stalls past it
        geminiDelayMs.set(11_500)
        val (gc, gr) = CloudAiClient.callGeminiSingleModel(
            apiKey = "valid", cleanModel = "gemini-3.8-flash",
            parts = parts, fastMode = true,
            geminiEndpointOverride = "http://127.0.0.1:$port/gemini"
        )
        assertEquals(-1, gc)
        assertTrue("Expected timeout Failure, got $gr", gr is CloudAiResult.Failure)
    }
}
