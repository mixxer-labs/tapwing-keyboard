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
    internal val pointerA: FloatArray, // [2H][P]
    internal val pointerAb: FloatArray, // [P]
    internal val pointerB: FloatArray, // [4][P]
    internal val pointerBb: FloatArray, // [P]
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
        val curInit = ws.bufA
        val posX = ws.posX
        val posY = ws.posY
        val globalLen = ln1p(totalLength) / 3.0
        val unitAspect = unit * aspect
        for (j in 0 until steps) {
            val dx = if (j > 0) px[j] - px[j - 1] else 0.0
            val dy = if (j > 0) py[j] - py[j - 1] else 0.0
            val dt = if (j > 0) pt[j] - pt[j - 1] else 0.0
            val base = j * IN_FEATURES
            curInit[base] = (px[j] / unit).toFloat()
            curInit[base + 1] = (py[j] / unitAspect).toFloat()
            curInit[base + 2] = dx.toFloat()
            curInit[base + 3] = dy.toFloat()
            curInit[base + 4] = (ln1p(max(dt, 0.0)) / 4.0).toFloat()
            curInit[base + 5] = if (totalLength >= 1e-6) (j / denomSteps).toFloat() else 0f
            curInit[base + 6] = (hypot(dx, dy) / 2.0).toFloat()
            curInit[base + 7] = globalLen.toFloat()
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

        var cur = ws.bufA
        var nxt = ws.bufB
        var channels = IN_FEATURES

        // 1. Conv1D stack (same padding, ReLU), channels innermost.
        for (conv in convs) {
            val cin = conv.cin
            val cout = conv.cout
            for (t in 0 until steps) {
                val outOffset = t * cout
                System.arraycopy(conv.b, 0, nxt, outOffset, cout)
                for (k in 0 until kernel) {
                    val tt = t + k - pad
                    if (tt < 0 || tt >= steps) continue
                    SknnSwipeModelLoader.gemvAccum(
                        out = nxt,
                        outOffset = outOffset,
                        nOut = cout,
                        x = cur,
                        xOffset = tt * cin,
                        nIn = cin,
                        w = conv.w,
                        wOffset = k * cin * cout
                    )
                }
                for (co in 0 until cout) {
                    val idx = outOffset + co
                    if (nxt[idx] < 0f) nxt[idx] = 0f
                }
            }
            val tmp = cur
            cur = nxt
            nxt = tmp
            channels = cout
        }

        // 2. Bidirectional GRU stack (PyTorch gate order r, z, n; r scales recurrent term only).
        val gi = ws.gi
        val gh = ws.gh
        val h = ws.h
        for (layer in 0 until config.gruLayers) {
            for (d in 0 until 2) {
                val dir = dirs[layer * 2 + d]
                val wih = dir.wih
                val whh = dir.whh
                val bih = dir.bih
                val bhh = dir.bhh

                for (t in 0 until steps) {
                    val gOffset = t * hidden3
                    System.arraycopy(bih, 0, gi, gOffset, hidden3)
                    SknnSwipeModelLoader.gemvAccum(
                        out = gi,
                        outOffset = gOffset,
                        nOut = hidden3,
                        x = cur,
                        xOffset = t * channels,
                        nIn = channels,
                        w = wih,
                        wOffset = 0
                    )
                }

                h.fill(0f, 0, hidden)
                for (s in 0 until steps) {
                    val t = if (d == 0) s else steps - 1 - s
                    System.arraycopy(bhh, 0, gh, 0, hidden3)
                    SknnSwipeModelLoader.gemvAccum(
                        out = gh,
                        outOffset = 0,
                        nOut = hidden3,
                        x = h,
                        xOffset = 0,
                        nIn = hidden,
                        w = whh,
                        wOffset = 0
                    )
                    val gOffset = t * hidden3
                    val dstOffset = t * hidden2 + d * hidden
                    for (j in 0 until hidden) {
                        val r = sigmoid(gi[gOffset + j] + gh[j])
                        val z = sigmoid(gi[gOffset + hidden + j] + gh[hidden + j])
                        val nn = fastTanh(gi[gOffset + hidden2 + j] + r * gh[hidden2 + j])
                        val nextH = (1f - z) * nn + z * h[j]
                        h[j] = nextH
                        nxt[dstOffset + j] = nextH
                    }
                }
            }
            val tmp = cur
            cur = nxt
            nxt = tmp
            channels = hidden2
        }

        // 3. Shared pointer head + linear blank scorer.
        val charLogits = Array(steps) { FloatArray(keyCount) }
        val blankLogits = FloatArray(steps)
        val a = ws.ptrA
        val ab = ws.ptrAb
        val b = pointerB
        val posX = ws.posX
        val posY = ws.posY
        val keyX = ws.keyX
        val keyY = ws.keyY
        val keyW = ws.keyW
        val keyH = ws.keyH
        val b0Offset = 0
        val b1Offset = pointer
        val b2Offset = 2 * pointer
        val b3Offset = 3 * pointer

        for (t in 0 until steps) {
            val zOffset = t * hidden2
            System.arraycopy(pointerAb, 0, a, 0, pointer)
            SknnSwipeModelLoader.gemvAccum(
                out = a,
                outOffset = 0,
                nOut = pointer,
                x = cur,
                xOffset = zOffset,
                nIn = hidden2,
                w = pointerA,
                wOffset = 0
            )
            for (p in 0 until pointer) {
                ab[p] = a[p] + pointerBb[p]
            }

            var bl = blankB
            for (i in 0 until hidden2) {
                bl += cur[zOffset + i] * blankW[i]
            }
            if (!bl.isFinite()) return null
            blankLogits[t] = bl

            val pxT = posX[t]
            val pyT = posY[t]
            val row = charLogits[t]
            for (k in 0 until keyCount) {
                val f0 = pxT - keyX[k]
                val f1 = pyT - keyY[k]
                val f2 = keyW[k]
                val f3 = keyH[k]
                var acc = pointerWb
                for (p in 0 until pointer) {
                    val pre = ab[p] +
                        f0 * b[b0Offset + p] +
                        f1 * b[b1Offset + p] +
                        f2 * b[b2Offset + p] +
                        f3 * b[b3Offset + p]
                    acc += pointerW[p] * fastTanh(pre)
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
