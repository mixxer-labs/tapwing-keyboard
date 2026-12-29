// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.ai.LocalModelCatalog
import java.io.File
import kotlin.math.hypot
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.min

class SknnSwipeModelRunner internal constructor(
    val config: SknnModelConfig,
    internal val convs: Array<ConvLayer>,
    internal val dirs: Array<GruDirection>,
    internal val pointerARows: Array<FloatArray>, // [2H][P]
    internal val pointerAbPlusBb: FloatArray, // [P] (Ab + Bb pre-summed)
    internal val pointerB: FloatArray, // [4][P]
    internal val pointerW: FloatArray, // [P]
    internal val pointerWb: Float,
    internal val blankW: FloatArray, // [2H]
    internal val blankB: Float,
    override val modelName: String = DEFAULT_MODEL_NAME,
    override val supportedLocales: Set<String> = SknnSwipeModelLoader.DEFAULT_SUPPORTED_LOCALES
) : NeuralSwipeModelRunner {

    override val modelFormat: String = MODEL_FORMAT

    override val isReady: Boolean = config.steps > 0

    internal val scratch = object : ThreadLocal<Workspace>() {
        override fun initialValue(): Workspace = Workspace()
    }

    override fun infer(
        points: List<SwipePoint>,
        keyCenters: List<KeyCenter>,
        locale: String
    ): NeuralSwipeLogits? {
        if (!isReady || points.isEmpty() || keyCenters.size < 2) return null
        val rects = deriveKeyRectsFromCenters(keyCenters) ?: return null
        return inferWithRects(points, rects, locale)
    }

    /**
     * Runs inference using explicit key rectangles in uniform pixel coordinates.
     * Matches `itsdestin/openswipe` `LanguageEngine::Impl::toSwipePoints` + `SwipeNet::buildInput`.
     */
    fun inferWithRects(
        points: List<SwipePoint>,
        keyRects: List<SknnKeyRect>,
        locale: String
    ): NeuralSwipeLogits? {
        if (!isReady || points.isEmpty() || keyRects.size < 2) return null

        val uniqueRects = SknnSwipeModelLoader.deduplicateKeyRects(keyRects) ?: return null
        if (uniqueRects.size < 2) return null

        var x0 = Float.POSITIVE_INFINITY
        var y0 = Float.POSITIVE_INFINITY
        var x1 = Float.NEGATIVE_INFINITY
        var y1 = Float.NEGATIVE_INFINITY
        for (rect in uniqueRects) {
            if (!rect.x.isFinite() || !rect.y.isFinite() || !rect.width.isFinite() || !rect.height.isFinite()) {
                return null
            }
            if (rect.width <= 0f || rect.height <= 0f) return null
            x0 = min(x0, rect.x)
            y0 = min(y0, rect.y)
            x1 = max(x1, rect.x + rect.width)
            y1 = max(y1, rect.y + rect.height)
        }
        val boxW = x1 - x0
        val boxH = y1 - y0
        if (!(boxW > 0f) || !(boxH > 0f) || !boxW.isFinite() || !boxH.isFinite()) return null
        val aspect = (boxH / boxW).toDouble()
        if (!aspect.isFinite() || aspect <= 0.0) return null

        val keyCount = uniqueRects.size
        val ws = scratch.get() ?: Workspace().also { scratch.set(it) }
        val steps = config.steps
        val maxConvWidth = config.convChannels.maxOrNull() ?: IN_FEATURES
        val hidden = config.hiddenSize
        val pointer = config.pointerWidth
        val maxFeatWidth = max(IN_FEATURES, max(maxConvWidth, 2 * hidden))
        ws.ensureCapacity(steps, keyCount, maxFeatWidth, hidden, pointer, points.size)

        val normCx = ws.normCx
        val normCy = ws.normCy
        val normHw = ws.normHw
        val normHh = ws.normHh
        val alphabet = CharArray(keyCount)
        for (k in 0 until keyCount) {
            val rect = uniqueRects[k]
            alphabet[k] = rect.char
            normCx[k] = ((rect.x + rect.width * 0.5f - x0) / boxW).toDouble()
            normCy[k] = ((rect.y + rect.height * 0.5f - y0) / boxH).toDouble()
            normHw[k] = (rect.width * 0.5f / boxW).toDouble()
            normHh[k] = (rect.height * 0.5f / boxH).toDouble()
        }

        // Unit = inverse median distance to nearest other key center in normalized [0, 1] space.
        val unit = SknnSwipeModelLoader.computeKeyPitchUnit(normCx, normCy, keyCount, ws.nearestScratch)
        if (!unit.isFinite() || unit <= 0.0) return null

        // Prepare trace in key-width units and cumulative arc length.
        val n = points.size
        val traceX = ws.traceX
        val traceY = ws.traceY
        val traceT = ws.traceT
        val arcLen = ws.arcLen
        val t0 = points[0].timestampMs.toDouble()
        for (i in 0 until n) {
            val p = points[i]
            if (!p.x.isFinite() || !p.y.isFinite()) return null
            val nx = (p.x - x0) / boxW
            val ny = (p.y - y0) / boxH
            val tx = nx * unit
            val ty = ny * unit * aspect
            traceX[i] = tx
            traceY[i] = ty
            traceT[i] = p.timestampMs.toDouble() - t0
            arcLen[i] = if (i == 0) {
                0.0
            } else {
                arcLen[i - 1] + hypot(tx - traceX[i - 1], ty - traceY[i - 1])
            }
        }

        val totalLength = arcLen[n - 1]
        if (!totalLength.isFinite()) return null

        // Resample to `steps` evenly spaced arc-length samples.
        val px = ws.px
        val py = ws.py
        val pt = ws.pt
        val denomSteps = (steps - 1).toDouble()
        for (j in 0 until steps) {
            if (totalLength < 1e-6) {
                px[j] = traceX[0]
                py[j] = traceY[0]
                pt[j] = traceT[n - 1] * j / denomSteps
            } else {
                val target = totalLength * j / denomSteps
                val idx = SknnSwipeModelLoader.lowerBound(arcLen, n, target)
                when {
                    idx <= 0 -> {
                        px[j] = traceX[0]
                        py[j] = traceY[0]
                        pt[j] = traceT[0]
                    }
                    else -> {
                        val hi = if (idx >= n) n - 1 else idx
                        val lo = hi - 1
                        val d = arcLen[hi] - arcLen[lo]
                        val f = if (d > 0.0) (target - arcLen[lo]) / d else 1.0
                        px[j] = traceX[lo] + f * (traceX[hi] - traceX[lo])
                        py[j] = traceY[lo] + f * (traceY[hi] - traceY[lo])
                        pt[j] = traceT[lo] + f * (traceT[hi] - traceT[lo])
                    }
                }
            }
        }

        // Build per-step input features (steps x 8) and pointer positions (steps x 2).
        val curInitRows = ws.bufARows
        val posX = ws.posX
        val posY = ws.posY
        val globalLen = ln1p(totalLength) / 3.0
        val unitAspect = unit * aspect
        for (j in 0 until steps) {
            val dx = if (j > 0) px[j] - px[j - 1] else 0.0
            val dy = if (j > 0) py[j] - py[j - 1] else 0.0
            val dt = if (j > 0) pt[j] - pt[j - 1] else 0.0
            val row = curInitRows[j]
            row[0] = (px[j] / unit).toFloat()
            row[1] = (py[j] / unitAspect).toFloat()
            row[2] = dx.toFloat()
            row[3] = dy.toFloat()
            row[4] = (ln1p(max(dt, 0.0)) / 4.0).toFloat()
            row[5] = if (totalLength >= 1e-6) (j / denomSteps).toFloat() else 0f
            row[6] = (hypot(dx, dy) / 2.0).toFloat()
            row[7] = globalLen.toFloat()
            posX[j] = px[j].toFloat()
            posY[j] = py[j].toFloat()
        }

        // Prepare key geometry in key-width units.
        val keyX = ws.keyX
        val keyY = ws.keyY
        val keyW = ws.keyW
        val keyH = ws.keyH
        for (k in 0 until keyCount) {
            keyX[k] = (normCx[k] * unit).toFloat()
            keyY[k] = (normCy[k] * unitAspect).toFloat()
            keyW[k] = (2.0 * normHw[k] * unit).toFloat()
            keyH[k] = (2.0 * normHh[k] * unitAspect).toFloat()
        }

        return forward(ws, alphabet, keyCount)
    }

    internal fun forward(
        ws: Workspace,
        alphabet: CharArray,
        keyCount: Int
    ): NeuralSwipeLogits? {
        val steps = config.steps
        val kernel = config.kernelSize
        val pad = kernel / 2
        val hidden = config.hiddenSize
        val hidden2 = 2 * hidden
        val hidden3 = 3 * hidden
        val pointer = config.pointerWidth

        var cur = ws.bufARows
        var nxt = ws.bufBRows
        var channels = IN_FEATURES

        // 1. Conv1D stack (same padding, ReLU), zero-offset per-row GEMV for C2 SuperWord SIMD.
        for (conv in convs) {
            val cin = conv.cin
            val cout = conv.cout
            val wRows = conv.wRows
            val bias = conv.b
            for (t in 0 until steps) {
                val outRow = nxt[t]
                System.arraycopy(bias, 0, outRow, 0, cout)
                for (k in 0 until kernel) {
                    val tt = t + k - pad
                    if (tt < 0 || tt >= steps) continue
                    SknnSwipeModelLoader.gemvRowsAccum(
                        out = outRow,
                        nOut = cout,
                        x = cur[tt],
                        nIn = cin,
                        wRows = wRows,
                        wRowOffset = k * cin
                    )
                }
                for (co in 0 until cout) {
                    if (outRow[co] < 0f) outRow[co] = 0f
                }
            }
            val tmp = cur
            cur = nxt
            nxt = tmp
            channels = cout
        }

        // 2. Bidirectional GRU stack (PyTorch gate order r, z, n; r scales recurrent term only).
        val giRows = ws.giRows
        val gh = ws.gh
        val h = ws.h
        for (layer in 0 until config.gruLayers) {
            for (d in 0 until 2) {
                val dir = dirs[layer * 2 + d]
                val wihRows = dir.wihRows
                val whhRows = dir.whhRows
                val bih = dir.bih
                val bhh = dir.bhh

                for (t in 0 until steps) {
                    val giRow = giRows[t]
                    System.arraycopy(bih, 0, giRow, 0, hidden3)
                    SknnSwipeModelLoader.gemvRowsAccum(
                        out = giRow,
                        nOut = hidden3,
                        x = cur[t],
                        nIn = channels,
                        wRows = wihRows
                    )
                }

                h.fill(0f, 0, hidden)
                val dstBase = d * hidden
                for (s in 0 until steps) {
                    val t = if (d == 0) s else steps - 1 - s
                    System.arraycopy(bhh, 0, gh, 0, hidden3)
                    SknnSwipeModelLoader.gemvRowsAccum(
                        out = gh,
                        nOut = hidden3,
                        x = h,
                        nIn = hidden,
                        wRows = whhRows
                    )
                    val giRow = giRows[t]
                    val dstRow = nxt[t]
                    for (j in 0 until hidden) {
                        val r = sigmoid(giRow[j] + gh[j])
                        val z = sigmoid(giRow[hidden + j] + gh[hidden + j])
                        val nn = fastTanh(giRow[hidden2 + j] + r * gh[hidden2 + j])
                        val nextH = (1f - z) * nn + z * h[j]
                        h[j] = nextH
                        dstRow[dstBase + j] = nextH
                    }
                }
            }
            val tmp = cur
            cur = nxt
            nxt = tmp
            channels = hidden2
        }

        // 3. Shared pointer head + linear blank scorer.
        // Precompute A*h + Ab + Bb per time step via SIMD-friendly row GEMV and hoist key-only terms.
        val ptrARows = ws.ptrARows
        for (t in 0 until steps) {
            val ptrRow = ptrARows[t]
            System.arraycopy(pointerAbPlusBb, 0, ptrRow, 0, pointer)
            SknnSwipeModelLoader.gemvRowsAccum(
                out = ptrRow,
                nOut = pointer,
                x = cur[t],
                nIn = hidden2,
                wRows = pointerARows
            )
        }

        val charLogits = Array(steps) { FloatArray(keyCount) }
        val blankLogits = FloatArray(steps)
        val b = pointerB
        val posX = ws.posX
        val posY = ws.posY
        val keyX = ws.keyX
        val keyY = ws.keyY
        val keyW = ws.keyW
        val keyH = ws.keyH
        val posTerm = ws.posTerm
        val keyTerm = ws.keyTerm
        val b0Offset = 0
        val b1Offset = pointer
        val b2Offset = 2 * pointer
        val b3Offset = 3 * pointer

        for (k in 0 until keyCount) {
            val negKx = -keyX[k]
            val negKy = -keyY[k]
            val kw = keyW[k]
            val kh = keyH[k]
            val kBase = k * pointer
            for (p in 0 until pointer) {
                keyTerm[kBase + p] =
                    negKx * b[b0Offset + p] +
                    negKy * b[b1Offset + p] +
                    kw * b[b2Offset + p] +
                    kh * b[b3Offset + p]
            }
        }

        for (t in 0 until steps) {
            val curRow = cur[t]
            var bl = blankB
            for (i in 0 until hidden2) {
                bl += curRow[i] * blankW[i]
            }
            if (!bl.isFinite()) return null
            blankLogits[t] = bl

            val pxT = posX[t]
            val pyT = posY[t]
            val abRow = ptrARows[t]
            for (p in 0 until pointer) {
                posTerm[p] = abRow[p] + pxT * b[b0Offset + p] + pyT * b[b1Offset + p]
            }

            val row = charLogits[t]
            for (k in 0 until keyCount) {
                val kBase = k * pointer
                var acc = pointerWb
                for (p in 0 until pointer) {
                    acc += pointerW[p] * fastTanh(posTerm[p] + keyTerm[kBase + p])
                }
                if (!acc.isFinite()) return null
                row[k] = acc
            }
        }

        return NeuralSwipeLogits(
            alphabet = alphabet,
            charLogits = charLogits,
            blankLogits = blankLogits
        )
    }


    companion object {
        const val MAGIC = "SKNN"
        const val FORMAT_VERSION = 1
        const val DTYPE_FLOAT32 = 0
        const val DTYPE_FLOAT16 = 1
        const val IN_FEATURES = 8
        const val KEY_FEATURES = 4
        const val MIN_HEADER_BYTES = 44
        const val MODEL_FORMAT = "SKNN v1 (Conv1D + BiGRU + pointer/blank)"
        const val DEFAULT_MODEL_NAME = "youcoded-swipe-typing-sknn-v1"
        fun verifyModelFile(
            file: File,
            spec: LocalModelCatalog.NeuralSwipeModelSpec
        ): Result<Unit> = SknnSwipeModelLoader.verifyModelFile(file, spec)

        fun loadFromFile(
            file: File,
            spec: LocalModelCatalog.NeuralSwipeModelSpec? = null,
            modelName: String = spec?.id ?: DEFAULT_MODEL_NAME,
            supportedLocales: Set<String> = spec?.supportedLanguages ?: SknnSwipeModelLoader.DEFAULT_SUPPORTED_LOCALES
        ): Result<SknnSwipeModelRunner> = SknnSwipeModelLoader.loadFromFile(file, spec, modelName, supportedLocales)

        fun loadFromBytes(
            bytes: ByteArray,
            modelName: String = DEFAULT_MODEL_NAME,
            supportedLocales: Set<String> = SknnSwipeModelLoader.DEFAULT_SUPPORTED_LOCALES
        ): Result<SknnSwipeModelRunner> = SknnSwipeModelLoader.loadFromBytes(bytes, modelName, supportedLocales)

        internal fun fastExp(x: Float): Float = SknnSwipeModelLoader.fastExp(x)

        internal fun sigmoid(x: Float): Float = SknnSwipeModelLoader.sigmoid(x)

        internal fun fastTanh(x: Float): Float = SknnSwipeModelLoader.fastTanh(x)

        internal fun deriveKeyRectsFromCenters(keyCenters: List<KeyCenter>): List<SknnKeyRect>? = SknnSwipeModelLoader.deriveKeyRectsFromCenters(keyCenters)
    }
}
