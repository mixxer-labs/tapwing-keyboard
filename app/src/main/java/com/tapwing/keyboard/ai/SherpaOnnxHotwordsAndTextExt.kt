// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import android.os.Looper
import com.tapwing.keyboard.data.KeyboardLocales
import java.io.File
import java.util.Locale

internal fun SherpaOnnxEngine.loadTokenVocabCached(tokensFile: File): SherpaOnnxEngine.CachedTokenVocab {
    val cacheKey = "${tokensFile.absolutePath}:${tokensFile.lastModified()}:${tokensFile.length()}"
    this.tokenVocabCache[cacheKey]?.let { return it }
    val vocab = hashSetOf<String>()
    var maxTokenLen = 1
    tokensFile.forEachLine(Charsets.UTF_8) { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return@forEachLine
        val sym = trimmed.substringBeforeLast(' ', "").trim()
        if (sym.isNotEmpty() && !sym.startsWith("<")) {
            vocab += sym
            if (sym.length > maxTokenLen) maxTokenLen = sym.length
        }
    }
    val entry = SherpaOnnxEngine.CachedTokenVocab(vocab, maxTokenLen)
    if (this.tokenVocabCache.size >= 8) this.tokenVocabCache.clear()
    this.tokenVocabCache[cacheKey] = entry
    return entry
}

internal fun SherpaOnnxEngine.buildHotwordsStringImpl(
    hotwords: Collection<String>,
    tokensFile: File?,
    maxTerms: Int = 25
): String {
    if (hotwords.isEmpty() || tokensFile == null || !tokensFile.isFile) return ""
    val (vocab, maxTokenLen) = loadTokenVocabCached(tokensFile)
    if (vocab.isEmpty()) return ""

    val seenLower = hashSetOf<String>()
    val lines = ArrayList<String>(minOf(maxTerms, hotwords.size))
    for (raw in hotwords) {
        if (lines.size >= maxTerms) break
        val term = raw.trim()
        if (term.length !in 2..36 || term.none { it.isLetter() } || term.any { it == '\n' || it == '\r' || it == ':' }) {
            continue
        }
        if (!seenLower.add(term.lowercase())) continue
        val tokenized = tokenizeForSentencePieceVocab(term, vocab, maxTokenLen)
            ?: tokenizeForSentencePieceVocab(term.lowercase(), vocab, maxTokenLen)
        if (!tokenized.isNullOrEmpty()) {
            lines += tokenized.joinToString(" ")
        }
    }
    return lines.joinToString("\n")
}

internal fun tokenizeForSentencePieceVocab(
    term: String,
    vocab: Set<String>,
    maxTokenLen: Int
): List<String>? {
    val spWord = "\u2581${term.trim().replace(' ', '\u2581')}"
    val pieces = ArrayList<String>()
    var idx = 0
    while (idx < spWord.length) {
        val endLimit = minOf(spWord.length, idx + maxTokenLen)
        var matched: String? = null
        for (end in endLimit downTo (idx + 1)) {
            val sub = spWord.substring(idx, end)
            if (sub in vocab) {
                matched = sub
                break
            }
        }
        if (matched == null) return null
        pieces += matched
        idx += matched.length
    }
    return pieces
}

internal fun ensureOffMainThreadImpl() {
    check(Looper.myLooper() != Looper.getMainLooper()) {
        "Sherpa-ONNX model loading must execute on a background dispatcher"
    }
}

internal fun SherpaOnnxEngine.resolveCanaryLanguageImpl(languageCode: String?, defaultLanguage: String = Locale.getDefault().language): String {
    val candidate = languageCode ?: defaultLanguage
    val base = KeyboardLocales.baseLang(candidate)
    return if (base in this.CANARY_LANGS) base else "en"
}

internal fun applyEndpointPreviewImpl(
    committedSegments: StringBuilder,
    segment: String,
    wasEndpoint: Boolean
): String {
    val cleanSegment = segment.trim()
    if (wasEndpoint) {
        if (cleanSegment.isNotEmpty()) {
            if (committedSegments.isNotEmpty()) committedSegments.append(' ')
            committedSegments.append(cleanSegment)
        }
        return committedSegments.toString().trim()
    }
    val base = committedSegments.toString().trim()
    return when {
        base.isEmpty() -> cleanSegment
        cleanSegment.isEmpty() -> base
        else -> "$base $cleanSegment"
    }
}

internal val MULTI_SPACE_REGEX = Regex("""[ \t]{2,}""")

internal fun cleanTranscriptImpl(raw: String): String =
    raw.replace(MULTI_SPACE_REGEX, " ").trim()
