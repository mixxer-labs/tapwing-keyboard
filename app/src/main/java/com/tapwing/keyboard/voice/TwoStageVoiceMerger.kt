// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

/**
 * Thread-safe, pure-JVM state guard for two-stage voice dictation (fast live streaming preview
 * followed by high-accuracy final refine pass).
 *
 * Prevents late partials, cancelled sessions, editor-focus switches, or duplicate final callbacks
 * from mutating previews or double-committing text.
 */
internal class TwoStageVoiceMerger {

    private val lock = Any()
    private var activeSessionId: Long = 0L
    private var activeEditorGeneration: Long = 0L
    private var cancelled: Boolean = false
    private var committed: Boolean = false
    private var latestPartial: String = ""

    fun begin(sessionId: Long, editorGeneration: Long) {
        synchronized(lock) {
            activeSessionId = sessionId
            activeEditorGeneration = editorGeneration
            cancelled = false
            committed = false
            latestPartial = ""
        }
    }

    /**
     * Accepts a live streaming partial preview only when session and editor generation match
     * and the session has neither been cancelled nor committed.
     * Returns the trimmed preview text to render, or `null` if the update must be dropped.
     */
    fun acceptPartial(sessionId: Long, editorGeneration: Long, rawPartial: String): String? {
        val trimmed = rawPartial.trim()
        if (trimmed.isEmpty()) return null
        synchronized(lock) {
            if (sessionId <= 0L || sessionId != activeSessionId) return null
            if (editorGeneration != activeEditorGeneration) return null
            if (cancelled || committed) return null
            latestPartial = trimmed
            return trimmed
        }
    }

    /**
     * Atomically commits the final refined transcript (falling back to [latestPartial] when
     * [rawFinal] is blank). Returns the text to commit exactly once, or `null` if stale,
     * cancelled, editor-changed, already committed, or both texts are blank.
     */
    fun acceptFinalRefine(sessionId: Long, editorGeneration: Long, rawFinal: String): String? {
        synchronized(lock) {
            if (sessionId <= 0L || sessionId != activeSessionId) return null
            if (editorGeneration != activeEditorGeneration) return null
            if (cancelled || committed) return null
            val candidate = rawFinal.trim().ifEmpty { latestPartial }
            if (candidate.isEmpty()) return null
            committed = true
            return candidate
        }
    }

    fun cancel(sessionId: Long) {
        synchronized(lock) {
            if (sessionId == 0L || sessionId == activeSessionId) {
                cancelled = true
                latestPartial = ""
            }
        }
    }

    fun currentPartial(sessionId: Long): String = synchronized(lock) {
        if (sessionId == activeSessionId && !cancelled) latestPartial else ""
    }

    fun isCommitted(sessionId: Long): Boolean = synchronized(lock) {
        sessionId == activeSessionId && committed
    }

    fun isCancelled(sessionId: Long): Boolean = synchronized(lock) {
        sessionId == activeSessionId && cancelled
    }
}
