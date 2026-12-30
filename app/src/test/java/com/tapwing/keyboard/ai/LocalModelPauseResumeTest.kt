// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import android.content.Context
import android.content.ContextWrapper
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest

class LocalModelPauseResumeTest {

    private lateinit var tempDir: File
    private var server: HttpServer? = null

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("tapwing-pause-resume-test").toFile()
    }

    @After
    fun tearDown() {
        server?.stop(0)
        server = null
        tempDir.deleteRecursively()
    }

    private fun fakeContext(): Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = tempDir
        override fun getNoBackupFilesDir(): File = tempDir
        override fun getCacheDir(): File = tempDir
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun pausePreservesPartAndEtagAndRefreshStatesKeepsThem() {
        val manager = LocalModelManager(fakeContext(), isUserUnlocked = { false })
        val spec = LocalModelCatalog.audioLlmModels.first()
        val target = manager.modelFileFor(spec)
        val part = File(target.parentFile, "${spec.fileName}.part")
        val etag = File(target.parentFile, "${spec.fileName}.part.etag")
        part.writeBytes(ByteArray(4096) { 42 })
        etag.writeText("\"etag-123\"")

        manager.pauseDownload(spec.id)
        val paused = manager.pausedDownloads.value[spec.id]
        assertNotNull("Expected paused download state", paused)
        assertEquals(4096L, paused?.downloadedBytes)
        assertEquals(spec.exactSizeBytes, paused?.totalBytes)
        assertTrue(manager.isDownloadPaused(spec.id))

        // Simulate app restart with a fresh LocalModelManager instance
        val restarted = LocalModelManager(fakeContext(), isUserUnlocked = { true })
        restarted.refreshStates()
        assertTrue("refreshStates after restart must preserve paused .part file", part.isFile)
        assertTrue("refreshStates after restart must preserve paused .etag file", etag.isFile)
        restarted.close()

        manager.refreshStates()
        assertTrue("refreshStates must preserve paused .part file", part.isFile)
        assertTrue("refreshStates must preserve paused .etag file", etag.isFile)
        assertTrue(manager.isDownloadPaused(spec.id))

        manager.cancelDownload(spec.id)
        assertFalse(manager.isDownloadPaused(spec.id))
        assertNull(manager.pausedDownloads.value[spec.id])
        assertFalse("cancelDownload must delete .part file", part.exists())
        assertFalse("cancelDownload must delete .etag file", etag.exists())
        manager.close()
    }

    @Test
    fun resumedDownloadSendsRangeHeaderAndVerifiesExactSizeAndSha256() = runBlocking {
        val payload = ByteArray(100_000) { idx -> (idx % 251).toByte() }
        val expectedHash = sha256Hex(payload)
        var lastRangeHeader: String? = null
        var lastIfRangeHeader: String? = null

        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/model.bin") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            lastRangeHeader = range
            lastIfRangeHeader = exchange.requestHeaders.getFirst("If-Range")
            if (range != null && range.startsWith("bytes=")) {
                val start = range.removePrefix("bytes=").substringBefore('-').toInt()
                val slice = payload.copyOfRange(start, payload.size)
                exchange.responseHeaders.add("ETag", "\"v1-pinned\"")
                exchange.responseHeaders.add("Content-Range", "bytes $start-${payload.size - 1}/${payload.size}")
                exchange.sendResponseHeaders(206, slice.size.toLong())
                exchange.responseBody.use { it.write(slice) }
            } else {
                exchange.responseHeaders.add("ETag", "\"v1-pinned\"")
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            }
        }
        http.start()
        server = http

        val manager = LocalModelManager(fakeContext(), isUserUnlocked = { true })
        val part = File(tempDir, "model.bin.part")
        val etag = File(tempDir, "model.bin.part.etag")
        // Simulate a paused partial download with the first 40,000 bytes on disk.
        part.writeBytes(payload.copyOfRange(0, 40_000))
        etag.writeText("\"v1-pinned\"")

        val digest = manager.downloadWithResume(
            startUrl = "http://127.0.0.1:${http.address.port}/model.bin",
            dest = part,
            maxBytes = payload.size.toLong(),
            allowLoopbackHttpForTests = true,
            onProgress = { _, _ -> }
        )

        assertEquals("bytes=40000-", lastRangeHeader)
        assertEquals("\"v1-pinned\"", lastIfRangeHeader)
        assertEquals(expectedHash, digest)
        assertTrue(
            DownloadIntegrityVerifier.verify(
                file = part,
                expectedSizeBytes = payload.size.toLong(),
                expectedSha256 = expectedHash,
                precomputedSha256 = digest
            ).isSuccess
        )
        // Tampered checksum must still be rejected fail-closed.
        assertTrue(
            DownloadIntegrityVerifier.verify(
                file = part,
                expectedSizeBytes = payload.size.toLong(),
                expectedSha256 = "0".repeat(64),
                precomputedSha256 = digest
            ).isFailure
        )
        manager.close()
    }

    @Test
    fun pauseDownloadExceptionIsCancellationException() {
        val ex: Throwable = PauseDownloadException()
        assertTrue(ex is CancellationException)
    }
}
