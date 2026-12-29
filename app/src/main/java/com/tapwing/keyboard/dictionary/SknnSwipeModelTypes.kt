// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.hypot
import kotlin.math.ln1p
import kotlin.math.max


/**
 * Optional key rectangle geometry (in uniform pixel coordinates) for exact `SKNN` v1 input
 * construction when callers have key widths and heights in addition to centers.
 */
data class SknnKeyRect(
    val char: Char,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
)

/**
 * Parsed `SKNN` v1 header metadata.
 */
data class SknnModelConfig(
    val version: Int,
    val dtype: Int,
    val steps: Int,
    val inFeatures: Int,
    val keyFeatures: Int,
    val convChannels: IntArray,
    val kernelSize: Int,
    val hiddenSize: Int,
    val gruLayers: Int,
    val pointerWidth: Int,
    val parameterCount: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SknnModelConfig) return false
        return version == other.version &&
            dtype == other.dtype &&
            steps == other.steps &&
            inFeatures == other.inFeatures &&
            keyFeatures == other.keyFeatures &&
            convChannels.contentEquals(other.convChannels) &&
            kernelSize == other.kernelSize &&
            hiddenSize == other.hiddenSize &&
            gruLayers == other.gruLayers &&
            pointerWidth == other.pointerWidth &&
            parameterCount == other.parameterCount
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + dtype
        result = 31 * result + steps
        result = 31 * result + inFeatures
        result = 31 * result + keyFeatures
        result = 31 * result + convChannels.contentHashCode()
        result = 31 * result + kernelSize
        result = 31 * result + hiddenSize
        result = 31 * result + gruLayers
        result = 31 * result + pointerWidth
        result = 31 * result + parameterCount
        return result
    }
}

/**
 * Pure-Kotlin inference runner for the custom little-endian `SKNN` v1 swipe model format
 * (`youcoded/swipe-typing`, `swipe-model.bin`).
 *
 * Implements the exact architecture and input preprocessing verified against the MIT-licensed
 * reference implementation (`itsdestin/openswipe`, `engine/src/swipe_net.cpp` and
 * `scripts/swipe/swipelib.py`):
 * - Header: magic `SKNN`, 10 little-endian `uint32` fields, then `nConv` conv channel widths.
 * - Weights: float32 (`dtype = 0`) or IEEE-754 float16 (`dtype = 1`), exact byte-length validated,
 *   all values verified finite (`!isNaN && !isInfinite`).
 * - Preprocessing: arc-length resampling to `steps` frames with 8 features per frame
 *   `(x, y, dx, dy, ln1p(max(dt, 0)) / 4, progress, hypot(dx, dy) / 2, ln1p(L) / 3)` and
 *   key geometry scaled to key-pitch units.
 * - Forward pass: `nConv` Conv1D layers (same padding, ReLU) -> `gruLayers` bidirectional GRU
 *   layers (PyTorch `r, z, n` gate order where `r` scales the recurrent projection only) ->
 *   shared pointer scorer `w * tanh(A*h + B*[px-kx, py-ky, kw, kh])` + linear blank scorer.
 *
 * Guarantees:
 * - Zero Android dependencies, zero native `.so` libraries, zero network calls, zero telemetry.
 * - Zero persistent logging of gesture paths or keys.
 * - Thread-safe reusable per-thread float scratch buffers (no per-step GC thrashing).
 */

internal class ConvLayer(
    val cin: Int,
    val cout: Int,
    val wRows: Array<FloatArray>, // [kernel * cin][cout]
    val b: FloatArray // [cout]
)

internal class GruDirection(
    val wihRows: Array<FloatArray>, // [in][3H]
    val whhRows: Array<FloatArray>, // [H][3H]
    val bih: FloatArray, // [3H]
    val bhh: FloatArray // [3H]
)

internal class Workspace {
    var bufARows: Array<FloatArray> = emptyArray()
    var bufBRows: Array<FloatArray> = emptyArray()
    var giRows: Array<FloatArray> = emptyArray()
    var ptrARows: Array<FloatArray> = emptyArray()
    var gh = FloatArray(0)
    var h = FloatArray(0)
    var posTerm = FloatArray(0)
    var keyTerm = FloatArray(0)
    var posX = FloatArray(0)
    var posY = FloatArray(0)
    var px = DoubleArray(0)
    var py = DoubleArray(0)
    var pt = DoubleArray(0)
    var keyX = FloatArray(0)
    var keyY = FloatArray(0)
    var keyW = FloatArray(0)
    var keyH = FloatArray(0)
    var normCx = DoubleArray(0)
    var normCy = DoubleArray(0)
    var normHw = DoubleArray(0)
    var normHh = DoubleArray(0)
    var nearestScratch = DoubleArray(0)
    var traceX = DoubleArray(0)
    var traceY = DoubleArray(0)
    var traceT = DoubleArray(0)
    var arcLen = DoubleArray(0)

    fun ensureCapacity(
        steps: Int,
        keyCount: Int,
        maxFeatWidth: Int,
        hidden: Int,
        pointer: Int,
        traceLen: Int
    ) {
        if (bufARows.size < steps || (steps > 0 && bufARows[0].size < maxFeatWidth)) {
            bufARows = Array(steps) { FloatArray(maxFeatWidth) }
            bufBRows = Array(steps) { FloatArray(maxFeatWidth) }
        }
        val hidden3 = 3 * hidden
        if (giRows.size < steps || (steps > 0 && giRows[0].size < hidden3)) {
            giRows = Array(steps) { FloatArray(hidden3) }
        }
        if (ptrARows.size < steps || (steps > 0 && ptrARows[0].size < pointer)) {
            ptrARows = Array(steps) { FloatArray(pointer) }
        }
        if (gh.size < hidden3) gh = FloatArray(hidden3)
        if (h.size < hidden) h = FloatArray(hidden)
        if (posTerm.size < pointer) posTerm = FloatArray(pointer)
        val keyTermSize = keyCount * pointer
        if (keyTerm.size < keyTermSize) keyTerm = FloatArray(keyTermSize)
        if (posX.size < steps) {
            posX = FloatArray(steps)
            posY = FloatArray(steps)
            px = DoubleArray(steps)
            py = DoubleArray(steps)
            pt = DoubleArray(steps)
        }
        if (keyX.size < keyCount) {
            keyX = FloatArray(keyCount)
            keyY = FloatArray(keyCount)
            keyW = FloatArray(keyCount)
            keyH = FloatArray(keyCount)
            normCx = DoubleArray(keyCount)
            normCy = DoubleArray(keyCount)
            normHw = DoubleArray(keyCount)
            normHh = DoubleArray(keyCount)
            nearestScratch = DoubleArray(keyCount)
        }
        if (traceX.size < traceLen) {
            traceX = DoubleArray(traceLen)
            traceY = DoubleArray(traceLen)
            traceT = DoubleArray(traceLen)
            arcLen = DoubleArray(traceLen)
        }
    }
}

internal class BinaryReader(bytes: ByteArray) {
    private val buffer: ByteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var position: Int
        get() = buffer.position()
        set(value) {
            buffer.position(value)
        }
    val remaining: Int
        get() = buffer.remaining()
    var isHalf: Boolean = false

    fun readAscii(length: Int): String? {
        if (remaining < length) return null
        val tmp = ByteArray(length)
        buffer.get(tmp)
        return String(tmp, Charsets.US_ASCII)
    }

    fun readU32(): Long? {
        if (remaining < 4) return null
        return buffer.int.toLong() and 0xFFFF_FFFFL
    }

    fun readFiniteTensor(count: Int): FloatArray? {
        if (count < 0) return null
        val bytesPerElem = if (isHalf) 2L else 4L
        val neededBytes = count.toLong() * bytesPerElem
        if (neededBytes > remaining.toLong()) return null
        val out = FloatArray(count)
        if (isHalf) {
            for (i in 0 until count) {
                val bits = buffer.short.toInt() and 0xFFFF
                val v = SknnSwipeModelLoader.halfToFloat(bits)
                if (!v.isFinite()) return null
                out[i] = v
            }
        } else {
            for (i in 0 until count) {
                val v = buffer.float
                if (!v.isFinite()) return null
                out[i] = v
            }
        }
        return out
    }
}
