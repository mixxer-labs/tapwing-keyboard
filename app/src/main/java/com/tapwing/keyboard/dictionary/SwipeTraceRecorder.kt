// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Privacy-safe, opt-in local recorder for anonymized swipe gesture traces so users can manually
 * export their own traces for offline evaluation or fine-tuning.
 *
 * Privacy invariants:
 * - Strictly OFF by default (`TapwingPrefs.swipeTraceRecordingEnabled = false`).
 * - Hard-blocked in `privateEditor`, `incognitoMode`, `isPasswordField`, and
 *   `IME_FLAG_NO_PERSONALIZED_LEARNING`.
 * - Stores data exclusively in local app storage ([storageFile]); zero network access, zero
 *   telemetry, zero automatic uploads.
 * - Bounded circular retention ([MAX_TRACES]) prevents unbounded disk growth.
 */
class SwipeTraceRecorder(
    private val storageFile: File?,
    private val maxTraces: Int = MAX_TRACES,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()

    /**
     * Records one committed swipe trace if and only if [optInEnabled] is `true` and no privacy
     * guard flag is active. Returns `true` when persisted.
     */
    fun recordIfAllowed(
        optInEnabled: Boolean,
        privateEditor: Boolean,
        incognitoMode: Boolean,
        isPasswordField: Boolean,
        noPersonalizedLearning: Boolean,
        word: String,
        locale: String,
        points: List<SwipePoint>,
        canvasWidth: Float,
        canvasHeight: Float
    ): Boolean {
        if (!isRecordingAllowed(
                optInEnabled = optInEnabled,
                privateEditor = privateEditor,
                incognitoMode = incognitoMode,
                isPasswordField = isPasswordField,
                noPersonalizedLearning = noPersonalizedLearning
            )
        ) {
            return false
        }
        val cleanWord = word.trim()
        if (cleanWord.length < 2 || !cleanWord.all { it.isLetter() } || points.size < 4) return false
        if (!(canvasWidth > 0f) || !(canvasHeight > 0f)) return false
        val file = storageFile ?: return false

        val t0 = points.first().timestampMs
        val ptsArray = JSONArray()
        for (p in points.take(MAX_POINTS_PER_TRACE)) {
            if (!p.x.isFinite() || !p.y.isFinite()) return false
            val nx = (p.x / canvasWidth).coerceIn(-0.25f, 1.25f)
            val ny = (p.y / canvasHeight).coerceIn(-0.25f, 1.25f)
            val dt = (p.timestampMs - t0).coerceAtLeast(0L)
            ptsArray.put(
                JSONArray()
                    .put(round4(nx))
                    .put(round4(ny))
                    .put(dt)
            )
        }
        val record = JSONObject()
            .put("ts", clockMs())
            .put("locale", KeyboardLocales.baseLang(locale))
            .put("word", cleanWord.lowercase(Locale.ROOT))
            .put("w", round2(canvasWidth))
            .put("h", round2(canvasHeight))
            .put("pts", ptsArray)
            .toString()

        return synchronized(lock) {
            runCatching {
                file.parentFile?.mkdirs()
                val existing = if (file.isFile) {
                    file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
                } else {
                    emptyList()
                }
                val updated = (existing + record).takeLast(maxTraces.coerceAtLeast(1))
                val tmp = File(file.parentFile, "${file.name}.tmp")
                tmp.writeText(updated.joinToString("\n") + "\n", Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
                true
            }.getOrDefault(false)
        }
    }

    fun traceCount(): Int = synchronized(lock) {
        val file = storageFile ?: return 0
        if (!file.isFile) return 0
        runCatching {
            file.useLines(Charsets.UTF_8) { lines -> lines.count { it.isNotBlank() } }
        }.getOrDefault(0)
    }

    /**
     * Returns the full anonymized JSONL payload for explicit user-initiated export.
     */
    fun exportJsonl(): String = synchronized(lock) {
        val file = storageFile ?: return ""
        if (!file.isFile) return ""
        runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
    }

    fun clearAll() {
        synchronized(lock) {
            runCatching { storageFile?.delete() }
        }
    }

    private fun round4(v: Float): Double = kotlin.math.round(v * 10_000.0) / 10_000.0
    private fun round2(v: Float): Double = kotlin.math.round(v * 100.0) / 100.0

    companion object {
        const val MAX_TRACES = 500
        const val MAX_POINTS_PER_TRACE = 256
        const val FILE_NAME = "swipe_traces_local.jsonl"

        fun isRecordingAllowed(
            optInEnabled: Boolean,
            privateEditor: Boolean,
            incognitoMode: Boolean,
            isPasswordField: Boolean,
            noPersonalizedLearning: Boolean
        ): Boolean =
            optInEnabled &&
                !privateEditor &&
                !incognitoMode &&
                !isPasswordField &&
                !noPersonalizedLearning
    }
}
