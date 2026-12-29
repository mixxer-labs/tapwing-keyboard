// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import com.tapwing.keyboard.ai.CloudAiClient
import com.tapwing.keyboard.ai.CloudAiResult
import com.tapwing.keyboard.ai.CloudProviderPolicy
import com.tapwing.keyboard.ai.DistributionCapabilities
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.voice.CloudDictation
import com.tapwing.keyboard.voice.CloudSpeechProvider
import com.tapwing.keyboard.voice.GeminiLiveConfig
import com.tapwing.keyboard.voice.GeminiLiveDictation
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Verifies per-flavor network-destination guarantees and FOSS freedom across
 * both `play` and `foss` unit test runs.
 */
class FlavorNetworkAuditTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun repoFile(path: String): File {
        val file = listOf(File(path), File("..", path), File("../..", path)).firstOrNull { it.exists() }
        assertNotNull("Could not locate $path", file)
        return requireNotNull(file)
    }

    @Test
    fun fossFlavorDisablesAllCloudAndNetworkClientsEvenWithExplicitConsent() = runTest {
        if (DistributionCapabilities.CLOUD_ENABLED) {
            // In `play`, capabilities are consistently enabled together.
            assertTrue(DistributionCapabilities.IN_APP_DOWNLOADS_ENABLED)
            assertTrue(DistributionCapabilities.INCLUDES_GOOGLE_ML_KIT)
            return@runTest
        }

        // In `foss`, all three distribution flags must be strictly false.
        assertFalse(DistributionCapabilities.IN_APP_DOWNLOADS_ENABLED)
        assertFalse(DistributionCapabilities.INCLUDES_GOOGLE_ML_KIT)

        val consent = CloudProviderPolicy.requireConsent(
            setOf(AiProviderType.GROQ_API.name, AiProviderType.GEMINI_API.name),
            AiProviderType.GROQ_API
        )
        val rewrite = CloudAiClient.rewrite(
            text = "Hallo Welt",
            action = WritingAction.PROOFREAD,
            locale = "de",
            provider = AiProviderType.GROQ_API,
            apiKey = "gsk-dummy",
            model = "llama-3.3-70b-versatile",
            customEndpoint = "",
            consent = consent
        )
        assertTrue("Expected CloudAiClient.rewrite to fail closed in foss, got $rewrite", rewrite is CloudAiResult.Failure)

        val dummyWav = File(tempFolder.root, "sample.wav").apply { writeBytes(ByteArray(64)) }
        val dictation = CloudDictation(
            provider = CloudSpeechProvider.GROQ,
            apiKey = "gsk-dummy",
            natural = true,
            removeFillers = true,
            autoPunctuate = true,
            consent = consent
        )
        assertTrue(
            "Expected CloudDictation.transcribe to fail closed in foss",
            dictation.transcribe(dummyWav, "de").isFailure
        )

        // GeminiLiveDictation must never open a WebSocket without valid consent.
        val socketCalls = AtomicInteger(0)
        val live = GeminiLiveDictation(
            config = GeminiLiveConfig("dummy-key", smartFormatting = true, languageCode = "de-DE", consent = null),
            onPreview = {},
            onFailure = {},
            socketFactory = WebSocket.Factory { request, _ ->
                socketCalls.incrementAndGet()
                object : WebSocket {
                    override fun request(): Request = request
                    override fun queueSize(): Long = 0L
                    override fun send(text: String): Boolean = false
                    override fun send(bytes: ByteString): Boolean = false
                    override fun close(code: Int, reason: String?): Boolean = true
                    override fun cancel() {}
                }
            }
        )
        val liveResult = live.finish()
        live.close()
        assertEquals("GeminiLiveDictation must never open a WebSocket without consent", 0, socketCalls.get())
        assertTrue("GeminiLiveDictation must fail closed without consent", liveResult.isFailure)
    }

    @Test
    fun fossManifestRemovesAllNetworkPermissions() {
        val manifest = repoFile("app/src/foss/AndroidManifest.xml").readText()
        assertTrue(
            "foss manifest must remove INTERNET",
            "android.permission.INTERNET" in manifest && """tools:node="remove"""" in manifest
        )
        assertTrue(
            "foss manifest must remove ACCESS_NETWORK_STATE",
            "android.permission.ACCESS_NETWORK_STATE" in manifest
        )
    }

    @Test
    fun fossSourceSetContainsZeroProprietaryImportsOrNetworkClients() {
        val fossDir = repoFile("app/src/foss/java")
        val forbiddenTokens = listOf(
            "com.google.mlkit",
            "com.google.android.gms",
            "com.google.firebase",
            "com.google.android.play",
            "OkHttpClient",
            "HttpURLConnection",
            "https://",
            "http://",
            "wss://"
        )
        val violations = fossDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { idx, line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@mapIndexedNotNull null
                    forbiddenTokens.firstOrNull { it in trimmed }?.let { token ->
                        "${file.name}:${idx + 1} contains '$token'"
                    }
                }.asSequence()
            }
            .toList()
        assertTrue("Proprietary or network references in app/src/foss/java: $violations", violations.isEmpty())
    }

    @Test
    fun gradleBuildScopesProprietaryDependenciesStrictlyToPlayFlavor() {
        val lines = repoFile("app/build.gradle.kts").readLines()
        val forbiddenMarkers = listOf("play.services", "play-services", "com.google.mlkit", "mlkit.", "firebase")
        val nonPlayDepRegex = Regex("""^(implementation|api|runtimeOnly|"fossImplementation"|fossImplementation)\s*\(""")
        val violations = lines.mapIndexedNotNull { idx, raw ->
            val line = raw.trim()
            if (line.startsWith("//") || !nonPlayDepRegex.containsMatchIn(line)) return@mapIndexedNotNull null
            val lower = line.lowercase()
            forbiddenMarkers.firstOrNull { it in lower }?.let { "line ${idx + 1}: $line" }
        }
        assertTrue("Proprietary dependencies must only use playImplementation: $violations", violations.isEmpty())
    }
}
