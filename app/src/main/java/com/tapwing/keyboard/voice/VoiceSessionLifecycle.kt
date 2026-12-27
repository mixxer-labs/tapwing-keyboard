// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * In-memory metadata + bounded audio payload for a failed final-pass capture
 * that may be safely retried while its session generation and 2-minute TTL
 * remain valid. Never retained on disk; bytes are zeroed on discard/expiry.
 */
internal class VoiceRetryArtifact(
    val sessionId: Long,
    val audioBytes: ByteArray,
    val createdAtMs: Long,
    val maxAgeMs: Long = DEFAULT_RETRY_TTL_MS
) {
    fun isValid(nowMs: Long): Boolean {
        if (nowMs - createdAtMs > maxAgeMs) return false
        return audioBytes.size > WavHeaderUtil.HEADER_BYTES &&
            audioBytes.size <= MAX_RETRY_AUDIO_BYTES
    }

    fun wipe() {
        audioBytes.fill(0)
    }

    companion object {
        const val DEFAULT_RETRY_TTL_MS: Long = 2 * 60_000L
        const val MAX_RETRY_AUDIO_BYTES: Int = 8 * 1024 * 1024
    }
}

/**
 * Pure session-generation and single-commit guard for dictation sessions.
 * Prevents stale jobs/callbacks from older sessions from mutating UI state or
 * committing text twice, and enforces deterministic RAM-only retry cleanup.
 */
internal class VoiceSessionLifecycleGuard(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val generationCounter = AtomicLong(0L)

    @Volatile
    private var activeSessionId: Long = 0L

    @Volatile
    private var committedSessionId: Long = 0L

    @Volatile
    private var activeRetry: VoiceRetryArtifact? = null

    fun beginSession(): Long {
        clearRetryArtifact()
        val next = generationCounter.incrementAndGet()
        activeSessionId = next
        return next
    }

    fun currentSessionId(): Long = activeSessionId

    fun isCurrent(sessionId: Long): Boolean = sessionId > 0L && sessionId == activeSessionId

    @Synchronized
    fun tryMarkCommitted(sessionId: Long): Boolean {
        if (!isCurrent(sessionId)) return false
        if (committedSessionId == sessionId) return false
        committedSessionId = sessionId
        return true
    }

    @Synchronized
    fun invalidateActiveSession(): Long {
        clearRetryArtifact()
        val next = generationCounter.incrementAndGet()
        activeSessionId = 0L
        return next
    }

    @Synchronized
    fun registerRetryAudioBytes(
        sessionId: Long,
        audioBytes: ByteArray,
        maxAgeMs: Long = VoiceRetryArtifact.DEFAULT_RETRY_TTL_MS
    ): Boolean {
        if (!isCurrent(sessionId)) {
            audioBytes.fill(0)
            return false
        }
        val cappedTtl = maxAgeMs.coerceIn(1L, VoiceRetryArtifact.DEFAULT_RETRY_TTL_MS)
        if (audioBytes.size <= WavHeaderUtil.HEADER_BYTES || audioBytes.size > VoiceRetryArtifact.MAX_RETRY_AUDIO_BYTES) {
            audioBytes.fill(0)
            return false
        }
        val existing = activeRetry
        if (existing != null && existing.audioBytes !== audioBytes) {
            existing.wipe()
        }
        val artifact = VoiceRetryArtifact(
            sessionId = sessionId,
            audioBytes = audioBytes,
            createdAtMs = clockMs(),
            maxAgeMs = cappedTtl
        )
        if (!artifact.isValid(clockMs())) {
            artifact.wipe()
            activeRetry = null
            return false
        }
        activeRetry = artifact
        return true
    }

    @Synchronized
    fun consumeValidRetryArtifact(): VoiceRetryArtifact? {
        val artifact = activeRetry ?: return null
        activeRetry = null
        if (!artifact.isValid(clockMs())) {
            artifact.wipe()
            return null
        }
        return artifact
    }

    @Synchronized
    fun hasValidRetryArtifact(): Boolean {
        val artifact = activeRetry ?: return false
        if (!artifact.isValid(clockMs())) {
            activeRetry = null
            artifact.wipe()
            return false
        }
        return true
    }

    @Synchronized
    fun clearRetryArtifact() {
        val artifact = activeRetry ?: return
        activeRetry = null
        artifact.wipe()
    }
}

/**
 * Formats a final transcript for atomic replacement of an active composing span
 * without inserting duplicate leading spaces or colliding with preceding words.
 */
internal object AtomicVoiceCommitFormatter {
    fun formatForInsertion(
        finalText: String,
        beforeCursorExcludingComposing: String
    ): String {
        val clean = finalText.trim()
        if (clean.isEmpty()) return ""
        val before = beforeCursorExcludingComposing
        if (before.isEmpty()) return clean
        val lastChar = before.last()
        val firstChar = clean.first()
        val needsSpace = !lastChar.isWhitespace() &&
            lastChar !in "([{\"„'" &&
            firstChar !in ".,!?;:)]}\"”'\n"
        return if (needsSpace) " $clean" else clean
    }

    fun stripTrailingComposing(beforeCursorWithComposing: String, composingText: String): String {
        if (composingText.isEmpty()) return beforeCursorWithComposing
        return if (beforeCursorWithComposing.endsWith(composingText)) {
            beforeCursorWithComposing.dropLast(composingText.length)
        } else {
            beforeCursorWithComposing
        }
    }
}
