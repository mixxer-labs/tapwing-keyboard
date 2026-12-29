// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.ai.DownloadIntegrityVerifier
import com.tapwing.keyboard.ai.LocalModelCatalog
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

internal object SknnSwipeModelLoader {
        const val MAGIC = "SKNN"
        const val FORMAT_VERSION = 1
        const val DTYPE_FLOAT32 = 0
        const val DTYPE_FLOAT16 = 1
        const val IN_FEATURES = 8
        const val KEY_FEATURES = 4
        const val MIN_HEADER_BYTES = 44
        const val MODEL_FORMAT = "SKNN v1 (Conv1D + BiGRU + pointer/blank)"
        const val DEFAULT_MODEL_NAME = "youcoded-swipe-typing-sknn-v1"
        val DEFAULT_SUPPORTED_LOCALES: Set<String> = setOf("en", "es", "fr", "de")

        internal const val MAX_STEPS = 512
        internal const val MAX_CONV_LAYERS = 8
        internal const val MAX_CONV_CHANNELS = 1024
        internal const val MAX_KERNEL_SIZE = 15
        internal const val MAX_HIDDEN_SIZE = 512
        internal const val MAX_GRU_LAYERS = 4
        internal const val MAX_POINTER_WIDTH = 256

        /**
         * Verifies exact byte size and SHA-256 checksum of [file] against [spec] via
         * [DownloadIntegrityVerifier].
         */
        fun verifyModelFile(
            file: File,
            spec: LocalModelCatalog.NeuralSwipeModelSpec
        ): Result<Unit> = DownloadIntegrityVerifier.verify(
            file = file,
            expectedSizeBytes = spec.exactSizeBytes,
            expectedSha256 = spec.sha256
        )

        /**
         * Loads and validates an `SKNN` v1 model file from disk. When [spec] is provided,
         * verifies exact byte size and SHA-256 via [verifyModelFile] before reading weights.
         */
        fun loadFromFile(
            file: File,
            spec: LocalModelCatalog.NeuralSwipeModelSpec? = null,
            modelName: String = spec?.id ?: DEFAULT_MODEL_NAME,
            supportedLocales: Set<String> = spec?.supportedLanguages ?: DEFAULT_SUPPORTED_LOCALES
        ): Result<SknnSwipeModelRunner> {
            if (spec != null) {
                verifyModelFile(file, spec).getOrElse { return Result.failure(it) }
            } else if (!file.isFile) {
                return Result.failure(IllegalArgumentException("SKNN model file is missing"))
            }
            val bytes = try {
                file.readBytes()
            } catch (e: Exception) {
                return Result.failure(e)
            }
            return loadFromBytes(
                bytes = bytes,
                modelName = modelName,
                supportedLocales = supportedLocales
            )
        }

        /**
         * Parses and strictly validates an `SKNN` v1 little-endian binary payload.
         * Rejects bad magic, unsupported versions/dtypes, out-of-range dimensions,
         * truncated or trailing bytes, and any `NaN`/`Infinity` weights.
         */
        fun loadFromBytes(
            bytes: ByteArray,
            modelName: String = DEFAULT_MODEL_NAME,
            supportedLocales: Set<String> = DEFAULT_SUPPORTED_LOCALES
        ): Result<SknnSwipeModelRunner> {
            if (bytes.size < MIN_HEADER_BYTES) {
                return Result.failure(IllegalArgumentException("SKNN payload too small: ${bytes.size} bytes"))
            }
            val reader = BinaryReader(bytes)
            val magic = reader.readAscii(4)
            if (magic != MAGIC) {
                return Result.failure(IllegalArgumentException("Invalid SKNN magic: expected '$MAGIC'"))
            }

            val version = reader.readU32() ?: return truncated()
            val dtype = reader.readU32() ?: return truncated()
            val steps = reader.readU32() ?: return truncated()
            val inFeatures = reader.readU32() ?: return truncated()
            val keyFeatures = reader.readU32() ?: return truncated()
            val nConv = reader.readU32() ?: return truncated()
            val kernel = reader.readU32() ?: return truncated()
            val hidden = reader.readU32() ?: return truncated()
            val layers = reader.readU32() ?: return truncated()
            val pointer = reader.readU32() ?: return truncated()

            if (version != FORMAT_VERSION.toLong()) {
                return Result.failure(IllegalArgumentException("Unsupported SKNN version: $version"))
            }
            if (dtype != DTYPE_FLOAT32.toLong() && dtype != DTYPE_FLOAT16.toLong()) {
                return Result.failure(IllegalArgumentException("Unsupported SKNN dtype: $dtype"))
            }
            if (inFeatures != IN_FEATURES.toLong() || keyFeatures != KEY_FEATURES.toLong()) {
                return Result.failure(
                    IllegalArgumentException("Unexpected SKNN feature dims: in=$inFeatures, key=$keyFeatures")
                )
            }
            if (steps !in 2L..MAX_STEPS.toLong()) {
                return Result.failure(IllegalArgumentException("Invalid SKNN steps: $steps"))
            }
            if (nConv > MAX_CONV_LAYERS.toLong()) {
                return Result.failure(IllegalArgumentException("Invalid SKNN conv layer count: $nConv"))
            }
            if (kernel !in 1L..MAX_KERNEL_SIZE.toLong() || (kernel % 2L) == 0L) {
                return Result.failure(IllegalArgumentException("Invalid SKNN kernel size: $kernel"))
            }
            if (hidden !in 1L..MAX_HIDDEN_SIZE.toLong()) {
                return Result.failure(IllegalArgumentException("Invalid SKNN hidden size: $hidden"))
            }
            if (layers !in 1L..MAX_GRU_LAYERS.toLong()) {
                return Result.failure(IllegalArgumentException("Invalid SKNN GRU layer count: $layers"))
            }
            if (pointer !in 1L..MAX_POINTER_WIDTH.toLong()) {
                return Result.failure(IllegalArgumentException("Invalid SKNN pointer width: $pointer"))
            }

            val nConvInt = nConv.toInt()
            val convChannels = IntArray(nConvInt)
            for (i in 0 until nConvInt) {
                val ch = reader.readU32() ?: return truncated()
                if (ch !in 1L..MAX_CONV_CHANNELS.toLong()) {
                    return Result.failure(IllegalArgumentException("Invalid SKNN conv channels[$i]: $ch"))
                }
                convChannels[i] = ch.toInt()
            }

            val stepsInt = steps.toInt()
            val kernelInt = kernel.toInt()
            val hiddenInt = hidden.toInt()
            val layersInt = layers.toInt()
            val pointerInt = pointer.toInt()
            val dtypeInt = dtype.toInt()
            val expectedParams = computeExpectedParameterCount(
                convChannels = convChannels,
                kernelSize = kernelInt,
                hiddenSize = hiddenInt,
                gruLayers = layersInt,
                pointerWidth = pointerInt
            )
            val bytesPerParam = if (dtypeInt == DTYPE_FLOAT16) 2L else 4L
            val expectedTotalBytes = reader.position.toLong() + expectedParams * bytesPerParam
            if (expectedTotalBytes != bytes.size.toLong()) {
                return Result.failure(
                    IllegalArgumentException(
                        "SKNN byte count mismatch: expected $expectedTotalBytes bytes, got ${bytes.size}"
                    )
                )
            }

            reader.isHalf = dtypeInt == DTYPE_FLOAT16

            // Conv layers: exported as [cout][cin][k], transposed to row-major [k * cin][cout].
            var cin = IN_FEATURES
            val convLayers = Array(nConvInt) { i ->
                val cout = convChannels[i]
                val rawCount = cout * cin * kernelInt
                val rawW = reader.readFiniteTensor(rawCount) ?: return nonFiniteOrTruncated("conv[$i].w")
                val bias = reader.readFiniteTensor(cout) ?: return nonFiniteOrTruncated("conv[$i].b")
                val wRows = Array(kernelInt * cin) { FloatArray(cout) }
                for (co in 0 until cout) {
                    for (ci in 0 until cin) {
                        val rawBase = (co * cin + ci) * kernelInt
                        for (k in 0 until kernelInt) {
                            wRows[k * cin + ci][co] = rawW[rawBase + k]
                        }
                    }
                }
                val layer = ConvLayer(cin, cout, wRows, bias)
                cin = cout
                layer
            }

            // Bidirectional GRU layers: PyTorch gate order (r, z, n).
            val hidden2 = 2 * hiddenInt
            val hidden3 = 3 * hiddenInt
            var gruInDim = cin
            val gruDirs = ArrayList<GruDirection>(layersInt * 2)
            for (l in 0 until layersInt) {
                for (d in 0 until 2) {
                    val rawWih = reader.readFiniteTensor(hidden3 * gruInDim)
                        ?: return nonFiniteOrTruncated("gru[$l,$d].wih")
                    val rawWhh = reader.readFiniteTensor(hidden3 * hiddenInt)
                        ?: return nonFiniteOrTruncated("gru[$l,$d].whh")
                    val bih = reader.readFiniteTensor(hidden3)
                        ?: return nonFiniteOrTruncated("gru[$l,$d].bih")
                    val bhh = reader.readFiniteTensor(hidden3)
                        ?: return nonFiniteOrTruncated("gru[$l,$d].bhh")
                    gruDirs += GruDirection(
                        wihRows = transposeToRows(rawWih, hidden3, gruInDim),
                        whhRows = transposeToRows(rawWhh, hidden3, hiddenInt),
                        bih = bih,
                        bhh = bhh
                    )
                }
                gruInDim = hidden2
            }

            // Pointer and blank heads.
            val rawA = reader.readFiniteTensor(pointerInt * hidden2) ?: return nonFiniteOrTruncated("pointer.A")
            val ab = reader.readFiniteTensor(pointerInt) ?: return nonFiniteOrTruncated("pointer.Ab")
            val rawB = reader.readFiniteTensor(pointerInt * KEY_FEATURES) ?: return nonFiniteOrTruncated("pointer.B")
            val bb = reader.readFiniteTensor(pointerInt) ?: return nonFiniteOrTruncated("pointer.Bb")
            val w = reader.readFiniteTensor(pointerInt) ?: return nonFiniteOrTruncated("pointer.w")
            val wb = reader.readFiniteTensor(1) ?: return nonFiniteOrTruncated("pointer.wb")
            val blankW = reader.readFiniteTensor(hidden2) ?: return nonFiniteOrTruncated("blank.w")
            val blankB = reader.readFiniteTensor(1) ?: return nonFiniteOrTruncated("blank.b")

            if (reader.remaining != 0) {
                return Result.failure(IllegalArgumentException("SKNN payload has ${reader.remaining} unexpected trailing bytes"))
            }

            val config = SknnModelConfig(
                version = FORMAT_VERSION,
                dtype = dtypeInt,
                steps = stepsInt,
                inFeatures = IN_FEATURES,
                keyFeatures = KEY_FEATURES,
                convChannels = convChannels,
                kernelSize = kernelInt,
                hiddenSize = hiddenInt,
                gruLayers = layersInt,
                pointerWidth = pointerInt,
                parameterCount = expectedParams.toInt()
            )
            val pointerAbPlusBb = FloatArray(pointerInt) { p -> ab[p] + bb[p] }
            return Result.success(
                SknnSwipeModelRunner(
                    config = config,
                    convs = convLayers,
                    dirs = gruDirs.toTypedArray(),
                    pointerARows = transposeToRows(rawA, pointerInt, hidden2),
                    pointerAbPlusBb = pointerAbPlusBb,
                    pointerB = transpose(rawB, pointerInt, KEY_FEATURES),
                    pointerW = w,
                    pointerWb = wb[0],
                    blankW = blankW,
                    blankB = blankB[0],
                    modelName = modelName,
                    supportedLocales = supportedLocales
                )
            )
        }

        internal fun truncated(): Result<SknnSwipeModelRunner> =
            Result.failure(IllegalArgumentException("Truncated SKNN header"))

        internal fun nonFiniteOrTruncated(tensorName: String): Result<SknnSwipeModelRunner> =
            Result.failure(IllegalArgumentException("Invalid (truncated or non-finite) SKNN tensor: $tensorName"))

        internal fun computeExpectedParameterCount(
            convChannels: IntArray,
            kernelSize: Int,
            hiddenSize: Int,
            gruLayers: Int,
            pointerWidth: Int
        ): Long {
            var params = 0L
            var cin = IN_FEATURES.toLong()
            for (coutInt in convChannels) {
                val cout = coutInt.toLong()
                params += cout * cin * kernelSize.toLong() + cout
                cin = cout
            }
            val h = hiddenSize.toLong()
            val h2 = 2L * h
            val h3 = 3L * h
            var inDim = cin
            for (l in 0 until gruLayers) {
                params += 2L * (h3 * inDim + h3 * h + 2L * h3)
                inDim = h2
            }
            val p = pointerWidth.toLong()
            params += p * h2 + p
            params += p * KEY_FEATURES.toLong() + p
            params += p + 1L
            params += h2 + 1L
            return params
        }

        internal fun transpose(matrix: FloatArray, rows: Int, cols: Int): FloatArray {
            val out = FloatArray(matrix.size)
            for (r in 0 until rows) {
                val rowBase = r * cols
                for (c in 0 until cols) {
                    out[c * rows + r] = matrix[rowBase + c]
                }
            }
            return out
        }

        internal fun transposeToRows(matrix: FloatArray, rows: Int, cols: Int): Array<FloatArray> {
            val out = Array(cols) { FloatArray(rows) }
            for (r in 0 until rows) {
                val rowBase = r * cols
                for (c in 0 until cols) {
                    out[c][r] = matrix[rowBase + c]
                }
            }
            return out
        }

        internal fun gemvRowsAccum(
            out: FloatArray,
            nOut: Int,
            x: FloatArray,
            nIn: Int,
            wRows: Array<FloatArray>,
            wRowOffset: Int = 0
        ) {
            var i = 0
            while (i + 4 <= nIn) {
                val x0 = x[i]
                val x1 = x[i + 1]
                val x2 = x[i + 2]
                val x3 = x[i + 3]
                val wIdx = wRowOffset + i
                val r0 = wRows[wIdx]
                val r1 = wRows[wIdx + 1]
                val r2 = wRows[wIdx + 2]
                val r3 = wRows[wIdx + 3]
                for (o in 0 until nOut) {
                    out[o] += x0 * r0[o] + x1 * r1[o] + x2 * r2[o] + x3 * r3[o]
                }
                i += 4
            }
            while (i < nIn) {
                val xv = x[i]
                val r = wRows[wRowOffset + i]
                for (o in 0 until nOut) {
                    out[o] += xv * r[o]
                }
                i++
            }
        }

        internal fun halfToFloat(halfBits: Int): Float {
            val sign = (halfBits ushr 15) and 1
            val exp = (halfBits ushr 10) and 0x1F
            val man = halfBits and 0x3FF
            val value = when (exp) {
                0 -> Math.scalb(man.toDouble(), -24).toFloat()
                31 -> if (man != 0) Float.NaN else Float.POSITIVE_INFINITY
                else -> Math.scalb((man or 0x400).toDouble(), exp - 25).toFloat()
            }
            return if (sign != 0) -value else value
        }

        internal fun fastExp(x: Float): Float {
            val clamped = when {
                x < -87f -> -87f
                x > 87f -> 87f
                else -> x
            }
            val t = clamped * 1.44269504089f
            val n = (t + 12582912f) - 12582912f
            val r = (t - n) * 0.69314718056f
            var p = 1f / 720f
            p = p * r + 1f / 120f
            p = p * r + 1f / 24f
            p = p * r + 1f / 6f
            p = p * r + 0.5f
            p = p * r + 1f
            p = p * r + 1f
            val scale = Float.fromBits((n.toInt() + 127) shl 23)
            return p * scale
        }

        internal fun sigmoid(x: Float): Float = 1f / (1f + fastExp(-x))

        internal fun fastTanh(x: Float): Float = 1f - 2f / (fastExp(2f * x) + 1f)

        internal fun lowerBound(arr: DoubleArray, size: Int, target: Double): Int {
            var lo = 0
            var hi = size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (arr[mid] < target) {
                    lo = mid + 1
                } else {
                    hi = mid
                }
            }
            return lo
        }

        internal fun computeKeyPitchUnit(
            cx: DoubleArray,
            cy: DoubleArray,
            count: Int,
            nearestOut: DoubleArray
        ): Double {
            if (count < 2) return 1.0
            for (i in 0 until count) {
                var best = Double.POSITIVE_INFINITY
                for (j in 0 until count) {
                    if (i == j) continue
                    val d = hypot(cx[i] - cx[j], cy[i] - cy[j])
                    if (d < best) best = d
                }
                nearestOut[i] = best
            }
            nearestOut.sort(0, count)
            val median = nearestOut[count / 2]
            if (!median.isFinite() || median <= 0.0) return 0.0
            return 1.0 / max(1e-3, median)
        }

        internal fun deduplicateKeyRects(rects: List<SknnKeyRect>): List<SknnKeyRect>? {
            val seen = HashSet<Char>(rects.size)
            val out = ArrayList<SknnKeyRect>(rects.size)
            for (rect in rects) {
                val ch = rect.char.lowercaseChar()
                if (seen.add(ch)) {
                    out += rect.copy(char = ch)
                }
            }
            return if (out.size >= 2) out else null
        }

        internal fun deriveKeyRectsFromCenters(keyCenters: List<KeyCenter>): List<SknnKeyRect>? {
            val seen = HashSet<Char>(keyCenters.size)
            val unique = ArrayList<KeyCenter>(keyCenters.size)
            for (kc in keyCenters) {
                if (!kc.x.isFinite() || !kc.y.isFinite()) return null
                val ch = kc.char.lowercaseChar()
                if (seen.add(ch)) {
                    unique += KeyCenter(ch, kc.x, kc.y)
                }
            }
            val n = unique.size
            if (n < 2) return null

            // Estimate horizontal pitch from nearest neighbor distances.
            val minDist = DoubleArray(n)
            for (i in 0 until n) {
                var best = Double.POSITIVE_INFINITY
                for (j in 0 until n) {
                    if (i == j) continue
                    val d = hypot((unique[i].x - unique[j].x).toDouble(), (unique[i].y - unique[j].y).toDouble())
                    if (d > 1e-6 && d < best) best = d
                }
                minDist[i] = if (best.isFinite()) best else 0.0
            }
            minDist.sort()
            val dxPitch = minDist[n / 2].toFloat()
            if (!dxPitch.isFinite() || dxPitch <= 0f) return null

            // Estimate vertical pitch from minimum row separation (> half horizontal pitch).
            val minRowDy = ArrayList<Float>(n)
            val rowThreshold = dxPitch * 0.5f
            for (i in 0 until n) {
                var bestDy = Float.POSITIVE_INFINITY
                for (j in 0 until n) {
                    if (i == j) continue
                    val dy = abs(unique[i].y - unique[j].y)
                    if (dy > rowThreshold && dy < bestDy) bestDy = dy
                }
                if (bestDy.isFinite()) minRowDy += bestDy
            }
            val dyPitch = if (minRowDy.isNotEmpty()) {
                minRowDy.sort()
                minRowDy[minRowDy.size / 2]
            } else {
                dxPitch
            }
            if (!dyPitch.isFinite() || dyPitch <= 0f) return null

            val halfW = dxPitch * 0.5f
            val halfH = dyPitch * 0.5f
            return unique.map { kc ->
                SknnKeyRect(
                    char = kc.char,
                    x = kc.x - halfW,
                    y = kc.y - halfH,
                    width = dxPitch,
                    height = dyPitch
                )
            }
        }
    }
