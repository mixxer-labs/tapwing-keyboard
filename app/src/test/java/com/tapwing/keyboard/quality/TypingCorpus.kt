// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.quality

import com.tapwing.keyboard.dictionary.BundledDictionaryLoader
import com.tapwing.keyboard.dictionary.KeyCenter
import com.tapwing.keyboard.dictionary.LoadedDictionaryPack
import com.tapwing.keyboard.dictionary.OfflineDictionaryPackManager
import com.tapwing.keyboard.dictionary.StaticNgramStore
import com.tapwing.keyboard.dictionary.StaticNgramTable
import com.tapwing.keyboard.dictionary.SwipePoint
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

enum class SwipeDatasetKind {
    REAL_FUTO,
    SYNTHETIC
}

data class CorpusSentence(
    val id: Long,
    val text: String,
    val words: List<String>
)

data class SwipeSample(
    val id: Long,
    val word: String,
    val points: List<SwipePoint>,
    val canvasWidth: Float,
    val canvasHeight: Float,
    val kind: SwipeDatasetKind
)

/**
 * Loads deterministic held-out DE/EN typing corpora, real FUTO human swipe traces,
 * synthetic swipe traces, and production bundled dictionaries / static n-grams for JVM QA.
 */
object TypingCorpus {
    private val PUNCT_SPLIT_RE = Regex("[.!?…,;:()\\[\\]{}\"„“‚‘«»—–/\\s]+")

    fun tokenizeSentence(text: String): List<String> =
        text.split(PUNCT_SPLIT_RE)
            .map { it.trim('\'', '-') }
            .filter { token -> token.isNotEmpty() && token.any(Char::isLetter) }

    fun loadSentences(langCode: String): List<CorpusSentence> {
        val resourcePath = when (langCode.lowercase()) {
            "de" -> "quality/tatoeba_de_2000.tsv.gz"
            "en" -> "quality/tatoeba_en_2000.tsv.gz"
            else -> error("Unsupported corpus language: $langCode")
        }
        val stream = requireNotNull(TypingCorpus::class.java.classLoader?.getResourceAsStream(resourcePath)) {
            "Missing test corpus resource: $resourcePath"
        }
        val sentences = ArrayList<CorpusSentence>(2048)
        GZIPInputStream(stream).use { gzip ->
            BufferedReader(InputStreamReader(gzip, Charsets.UTF_8)).useLines { lines ->
                for (line in lines) {
                    val tab = line.indexOf('\t')
                    if (tab <= 0 || tab >= line.lastIndex) continue
                    val id = line.substring(0, tab).toLongOrNull() ?: continue
                    val text = line.substring(tab + 1).trim()
                    val words = tokenizeSentence(text)
                    if (words.isNotEmpty()) {
                        sentences += CorpusSentence(id = id, text = text, words = words)
                    }
                }
            }
        }
        return sentences
    }

    /**
     * Exact normalized QWERTY key grid from FUTO's `swipe-5/layouts/qwerty.json`
     * scaled to [width] x [height].
     */
    fun futoQwertyGrid(width: Float = 1000f, height: Float = 360f): List<KeyCenter> {
        val row1 = "qwertyuiop"
        val row2 = "asdfghjkl"
        val row3 = "zxcvbnm"
        val centers = ArrayList<KeyCenter>(26)
        val row2Shift = 0.0004672897f
        row1.forEachIndexed { idx, ch ->
            centers += KeyCenter(ch, (0.05f + idx * 0.1f) * width, (1f / 6f) * height)
        }
        row2.forEachIndexed { idx, ch ->
            centers += KeyCenter(ch, (0.10f + row2Shift + idx * 0.1f) * width, 0.5f * height)
        }
        row3.forEachIndexed { idx, ch ->
            centers += KeyCenter(ch, (0.20f + row2Shift + idx * 0.1f) * width, (5f / 6f) * height)
        }
        return centers
    }

    fun standardGrid(rows: List<String>, keyW: Float = 100f, rowH: Float = 120f): List<KeyCenter> {
        val centers = ArrayList<KeyCenter>(32)
        rows.forEachIndexed { rIdx, row ->
            val offset = rIdx * (keyW * 0.28f)
            row.forEachIndexed { cIdx, ch ->
                centers += KeyCenter(
                    char = ch,
                    x = offset + cIdx * keyW + keyW * 0.5f,
                    y = rIdx * rowH + rowH * 0.5f
                )
            }
        }
        return centers
    }

    val qwertzDeGrid: List<KeyCenter> = standardGrid(listOf("qwertzuiop", "asdfghjkl", "yxcvbnm"))
    val qwertyEnGrid: List<KeyCenter> = standardGrid(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"))

    fun futoQwertzGrid(width: Float = 1000f, height: Float = 360f): List<KeyCenter> {
        val row1 = "qwertzuiop"
        val row2 = "asdfghjkl"
        val row3 = "yxcvbnm"
        val centers = ArrayList<KeyCenter>(26)
        val row2Shift = 0.0004672897f
        row1.forEachIndexed { idx, ch ->
            centers += KeyCenter(ch, (0.05f + idx * 0.1f) * width, (1f / 6f) * height)
        }
        row2.forEachIndexed { idx, ch ->
            centers += KeyCenter(ch, (0.10f + row2Shift + idx * 0.1f) * width, 0.5f * height)
        }
        row3.forEachIndexed { idx, ch ->
            centers += KeyCenter(ch, (0.20f + row2Shift + idx * 0.1f) * width, (5f / 6f) * height)
        }
        return centers
    }

    fun loadRealFutoSwipesDe(
        scaleWidth: Float = 1000f,
        scaleHeight: Float = 360f
    ): List<SwipeSample> = loadFutoSwipesFromResource("quality/futo_swipe_de_300.jsonl.gz", scaleWidth, scaleHeight)

    fun loadRealFutoSwipesEn(
        scaleWidth: Float = 1000f,
        scaleHeight: Float = 360f
    ): List<SwipeSample> = loadFutoSwipesFromResource("quality/futo_swipe_en_300.jsonl.gz", scaleWidth, scaleHeight)

    private fun loadFutoSwipesFromResource(
        resourcePath: String,
        scaleWidth: Float,
        scaleHeight: Float
    ): List<SwipeSample> {
        val stream = requireNotNull(TypingCorpus::class.java.classLoader?.getResourceAsStream(resourcePath)) {
            "Missing FUTO swipe resource: $resourcePath"
        }
        val samples = ArrayList<SwipeSample>(320)
        GZIPInputStream(stream).use { gzip ->
            BufferedReader(InputStreamReader(gzip, Charsets.UTF_8)).useLines { lines ->
                for (line in lines) {
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) continue
                    samples += parseFutoJsonLine(trimmed, scaleWidth, scaleHeight)
                }
            }
        }
        return samples
    }

    private fun parseFutoJsonLine(
        line: String,
        scaleWidth: Float,
        scaleHeight: Float
    ): SwipeSample {
        val id = extractLongField(line, "\"id\":")
        val word = extractStringField(line, "\"word\":\"")
        val w = extractFloatField(line, "\"w\":")
        val h = extractFloatField(line, "\"h\":")
        val ptsStart = line.indexOf("\"pts\":[[")
        require(ptsStart >= 0) { "Malformed FUTO swipe record: missing pts" }
        val arrStart = ptsStart + "\"pts\":".length
        val arrEnd = line.indexOf("]]", arrStart)
        require(arrEnd > arrStart) { "Malformed FUTO swipe record: unterminated pts" }
        val inner = line.substring(arrStart + 2, arrEnd)
        val pointChunks = inner.split("],[")
        val points = ArrayList<SwipePoint>(pointChunks.size)
        for (chunk in pointChunks) {
            val parts = chunk.split(',')
            if (parts.size < 3) continue
            val x = parts[0].toFloat() * scaleWidth
            val y = parts[1].toFloat() * scaleHeight
            val t = parts[2].toLong()
            points += SwipePoint(x = x, y = y, timestampMs = t)
        }
        return SwipeSample(
            id = id,
            word = word,
            points = points,
            canvasWidth = w,
            canvasHeight = h,
            kind = SwipeDatasetKind.REAL_FUTO
        )
    }

    private fun extractLongField(line: String, marker: String): Long {
        val idx = line.indexOf(marker)
        require(idx >= 0) { "Missing $marker in $line" }
        val start = idx + marker.length
        val end = line.indexOf(',', start).let { if (it < 0) line.indexOf('}', start) else it }
        return line.substring(start, end).trim().toLong()
    }

    private fun extractFloatField(line: String, marker: String): Float {
        val idx = line.indexOf(marker)
        require(idx >= 0) { "Missing $marker in $line" }
        val start = idx + marker.length
        val end = line.indexOf(',', start).let { if (it < 0) line.indexOf('}', start) else it }
        return line.substring(start, end).trim().toFloat()
    }

    private fun extractStringField(line: String, marker: String): String {
        val idx = line.indexOf(marker)
        require(idx >= 0) { "Missing $marker in $line" }
        val start = idx + marker.length
        val end = line.indexOf('"', start)
        return line.substring(start, end)
    }

    fun syntheticSwipeSamples(
        words: List<String>,
        grid: List<KeyCenter>
    ): List<SwipeSample> {
        val byChar = grid.associateBy { it.char }
        return words.mapIndexedNotNull { idx, word ->
            val valid = word.lowercase().mapNotNull { byChar[it] }
            if (valid.size < 2) return@mapIndexedNotNull null
            val pts = ArrayList<SwipePoint>(valid.size * 4)
            var t = 0L
            for (i in valid.indices) {
                val cur = valid[i]
                if (i == 0) {
                    pts += SwipePoint(cur.x, cur.y, t)
                } else {
                    val prev = valid[i - 1]
                    val steps = 4
                    for (s in 1..steps) {
                        t += 18L
                        val f = s.toFloat() / steps
                        val wobble = if (s % 2 == 0) 2.5f else -2.5f
                        pts += SwipePoint(
                            x = prev.x + (cur.x - prev.x) * f + wobble,
                            y = prev.y + (cur.y - prev.y) * f,
                            timestampMs = t
                        )
                    }
                }
            }
            SwipeSample(
                id = idx.toLong(),
                word = word.lowercase(),
                points = pts,
                canvasWidth = 1000f,
                canvasHeight = 360f,
                kind = SwipeDatasetKind.SYNTHETIC
            )
        }
    }

    val defaultSyntheticDeWords: List<String> = listOf(
        "hallo", "bitte", "danke", "immer", "nicht", "heute", "morgen", "sehen", "alles", "leben",
        "arbeit", "wasser", "zeit", "haus", "welt", "frau", "mann", "kind", "stadt", "tag"
    )

    val defaultSyntheticEnWords: List<String> = listOf(
        "hello", "please", "thanks", "better", "never", "today", "world", "water", "time", "house",
        "light", "night", "right", "might", "think", "sound", "first", "about", "after", "under"
    )

    private fun resolveAssetFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relativePath"),
            File("app/src/main/assets/$relativePath")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("Could not locate asset file $relativePath from cwd=${File(".").absolutePath}")
    }

    fun loadBundledDictionaryPack(langCode: String): LoadedDictionaryPack {
        val file = resolveAssetFile("dictionaries/${langCode.lowercase()}.tsv.gz")
        val bundled = FileInputStream(file).use { BundledDictionaryLoader.loadGzip(langCode, it) }
        return OfflineDictionaryPackManager.fromBundledPack(bundled)
    }

    fun loadStaticNgramTable(langCode: String): StaticNgramTable {
        val file = resolveAssetFile("ngrams/${langCode.lowercase()}.tsv.gz")
        return FileInputStream(file).use { StaticNgramStore.parseStream(langCode, it) }
    }
}
