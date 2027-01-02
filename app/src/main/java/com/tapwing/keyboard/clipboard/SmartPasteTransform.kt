// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.clipboard

import com.tapwing.keyboard.data.KeyboardLocales
import java.net.URI

enum class SmartPasteActionKind {
    CLEAN_URL,
    NORMALIZE_ADDRESS,
    FORMAT_IBAN,
    TRANSLATE_SNIPPET
}

data class SmartPasteOffer(
    val kind: SmartPasteActionKind,
    val transformedText: String,
    val sourceLanguageHint: String? = null
)

/**
 * Pure offline Smart Paste 2.0 transformations with zero network calls:
 * - strips URL tracking query parameters while preserving functional parameters,
 * - normalizes multi-line street addresses to clean single-line text,
 * - formats valid ISO 13616 IBANs into 4-character groups,
 * - detects likely foreign-language snippets for a 1-tap translate chip,
 * - enforces a 5-minute OTP TTL and blocks non-OTP smart offers in sensitive/private contexts.
 */
object SmartPasteTransform {

    const val OTP_MAX_TTL_MS = 300_000L

    private val TRACKING_PARAM_EXACT = setOf(
        "fbclid", "gclid", "dclid", "msclkid", "twclid",
        "mc_cid", "mc_eid", "igshid", "si", "ref_src",
        "ref_url", "spm", "yclid", "wickedid", "_hsenc", "_hsmi"
    )
    private val MULTILINE_WS_REGEX = Regex("""\s*\r?\n\s*""")
    private val MULTI_SPACE_REGEX = Regex("""[ \t]{2,}""")
    private val WORD_REGEX = Regex("""\p{L}{2,}""")

    private val STOP_WORDS_EN = setOf("the", "and", "with", "that", "this", "from", "have", "your", "will", "please", "thanks", "tomorrow", "meeting")
    private val STOP_WORDS_DE = setOf("der", "die", "das", "und", "mit", "nicht", "bitte", "danke", "morgen", "wir", "ich", "sind", "für", "über")
    private val STOP_WORDS_FR = setOf("les", "des", "une", "est", "avec", "pour", "dans", "merci", "bonjour", "vous", "nous")
    private val STOP_WORDS_ES = setOf("los", "las", "una", "con", "para", "por", "gracias", "hola", "mañana", "pero", "como")

    /**
     * Removes known tracking query parameters from an `http(s)` URL while preserving all
     * functional parameters (such as `v`, `q`, `id`, `page`, `t`, `search`).
     * Returns `null` if the URL has no tracking parameters or is not a valid `http(s)` URL.
     */
    fun stripTrackingParams(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val rawQuery = uri.rawQuery ?: return null
        val parts = rawQuery.split('&').filter { it.isNotEmpty() }
        val kept = ArrayList<String>(parts.size)
        var removedAny = false
        for (part in parts) {
            val key = part.substringBefore('=').lowercase()
            if (key.startsWith("utm_") || key in TRACKING_PARAM_EXACT) {
                removedAny = true
            } else {
                kept += part
            }
        }
        if (!removedAny) return null
        val rebuiltQuery = kept.takeIf { it.isNotEmpty() }?.joinToString("&")
        val scheme = uri.scheme
        val authority = uri.rawAuthority ?: return null
        val path = uri.rawPath.orEmpty()
        val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
        return buildString {
            append(scheme).append("://").append(authority).append(path)
            if (rebuiltQuery != null) append('?').append(rebuiltQuery)
            append(fragment)
        }
    }

    /**
     * Collapses multi-line addresses into a single comma-separated line when [text] looks like
     * a postal address spanning 2+ lines.
     */
    fun normalizeAddressSingleLine(text: String): String? {
        val trimmed = text.trim()
        if (!trimmed.contains('\n')) return null
        if (!ClipboardClassifier.looksLikeAddress(trimmed)) return null
        val collapsed = trimmed
            .split(MULTILINE_WS_REGEX)
            .map { it.trim().trimEnd(',') }
            .filter { it.isNotEmpty() }
            .joinToString(", ")
            .replace(MULTI_SPACE_REGEX, " ")
        return collapsed.takeIf { it.isNotEmpty() && it != trimmed }
    }

    fun formatIban(text: String): String? = ClipboardClassifier.formatIbanIfValid(text)

    fun isOtpWithinTtl(timestampMs: Long, nowMs: Long): Boolean =
        timestampMs > 0L && (nowMs - timestampMs) in 0L..OTP_MAX_TTL_MS

    /**
     * Pure stop-word heuristic detecting when a clipboard snippet is likely written in a
     * language different from [activeLocale] (returns base language code, or `null`).
     */
    fun detectForeignSnippetHint(text: String, activeLocale: String): String? {
        val trimmed = text.trim()
        if (trimmed.length < 18 || trimmed.startsWith("http", ignoreCase = true)) return null
        val tokens = WORD_REGEX.findAll(trimmed.lowercase()).map { it.value }.toList()
        if (tokens.size < 4) return null
        val activeBase = KeyboardLocales.baseLang(activeLocale)
        val counts = mapOf(
            "en" to tokens.count { it in STOP_WORDS_EN },
            "de" to tokens.count { it in STOP_WORDS_DE },
            "fr" to tokens.count { it in STOP_WORDS_FR },
            "es" to tokens.count { it in STOP_WORDS_ES }
        )
        val activeHits = counts[activeBase] ?: 0
        val best = counts.maxByOrNull { it.value } ?: return null
        return if (best.key != activeBase && best.value >= 2 && best.value > activeHits) best.key else null
    }

    /**
     * Resolves at most one clean offline Smart Paste offer for a clipboard item,
     * respecting sensitivity, private editor mode, and the 5-minute OTP TTL.
     */
    fun resolveSmartPasteOffer(
        text: String,
        timestampMs: Long,
        nowMs: Long,
        isSensitive: Boolean,
        isVerificationCode: Boolean,
        isPrivateEditor: Boolean,
        activeLocale: String
    ): SmartPasteOffer? {
        if (isVerificationCode && !isOtpWithinTtl(timestampMs, nowMs)) return null
        if (isSensitive || isPrivateEditor || isVerificationCode) return null

        stripTrackingParams(text)?.let { cleanUrl ->
            return SmartPasteOffer(SmartPasteActionKind.CLEAN_URL, cleanUrl)
        }
        formatIban(text)?.let { grouped ->
            return SmartPasteOffer(SmartPasteActionKind.FORMAT_IBAN, grouped)
        }
        normalizeAddressSingleLine(text)?.let { singleLine ->
            return SmartPasteOffer(SmartPasteActionKind.NORMALIZE_ADDRESS, singleLine)
        }
        detectForeignSnippetHint(text, activeLocale)?.let { lang ->
            return SmartPasteOffer(
                kind = SmartPasteActionKind.TRANSLATE_SNIPPET,
                transformedText = text.trim(),
                sourceLanguageHint = lang
            )
        }
        return null
    }
}
