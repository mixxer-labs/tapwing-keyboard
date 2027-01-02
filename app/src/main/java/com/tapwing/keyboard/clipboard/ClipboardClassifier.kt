// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.clipboard

import com.tapwing.keyboard.dictionary.SuggestionEngine
import java.math.BigInteger

enum class ClipboardCategory {
    TEXT,
    URL,
    EMAIL,
    PHONE,
    ADDRESS,
    CODE,
    IMAGE
}

enum class ClipboardPanelFilter {
    ALL,
    PINNED,
    LINKS,
    CONTACTS_ADDRESS,
    CODES,
    IMAGES,
    TEXT
}

data class ExtractedClipEntity(
    val value: String,
    val category: ClipboardCategory
)

/**
 * Pure JVM-testable smart classifier, search filter, and sensitive-preview masker
 * for Tapwing's clipboard strip chips and clipboard history panel.
 */
object ClipboardClassifier {

    private val URL_REGEX = Regex(
        """^(?:https?://\S+|www\.[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+(?:/\S*)?|[A-Za-z0-9-]+\.(?:com|de|org|net|io|app|eu|at|ch|co|dev|ai|me|info)(?:/\S*)?)$""",
        RegexOption.IGNORE_CASE
    )
    private val EMAIL_REGEX = Regex(
        """^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$"""
    )
    private val PHONE_REGEX = Regex(
        """^(?:\+|00)?\d[\d\s\-()./]{6,18}\d$"""
    )
    private val STREET_KEYWORD_REGEX = Regex(
        """\b(?:straße|strasse|str\.|weg|platz|allee|gasse|ring|damm|ufer|chaussee|street|st\.|avenue|ave\.|road|rd\.|boulevard|blvd\.|lane|ln\.|drive|dr\.|way|court|ct\.)\b""",
        RegexOption.IGNORE_CASE
    )
    private val HOUSE_NUMBER_REGEX = Regex("""\b\d{1,4}[a-zA-Z]?\b""")
    private val POSTAL_CITY_REGEX = Regex("""\b\d{4,5}\s+[A-ZÄÖÜ][a-zäöüßA-ZÄÖÜ-]{2,}\b""")
    private val SHORT_CODE_REGEX = Regex("""^(?:#?[A-Z0-9]{4,16}|[A-Z]{1,4}-\d{4,10}|\d{4,8}|[A-Z0-9]{2,5}(?:-[A-Z0-9]{2,5}){1,3})$""")
    private val EMBEDDED_URL_REGEX = Regex(
        """\b(?:https?://[^\s<>")]+|www\.[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+(?:/[^\s<>")]*)?)""",
        RegexOption.IGNORE_CASE
    )
    private val EMBEDDED_EMAIL_REGEX = Regex(
        """\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"""
    )
    private val EMBEDDED_PHONE_REGEX = Regex(
        """(?<![\dA-Za-z])(?:\+|00)?\d[\d\s\-()./]{7,18}\d(?![\dA-Za-z])"""
    )
    private val PLAIN_TEXT_WHITESPACE_REGEX = Regex("""[ \t\r\n]+""")
    private val IBAN_NORMALIZED_REGEX = Regex("""^[A-Z]{2}\d{2}[A-Z0-9]{11,30}$""")
    private val IBAN_MOD_97 = BigInteger.valueOf(97L)

    fun isValidIban(text: String): Boolean {
        val compact = text.trim().replace(" ", "").replace("-", "").uppercase()
        if (compact.length !in 15..34 || !IBAN_NORMALIZED_REGEX.matches(compact)) return false
        val rearranged = compact.substring(4) + compact.substring(0, 4)
        val numeric = buildString(rearranged.length * 2) {
            for (ch in rearranged) {
                if (ch in 'A'..'Z') append((ch - 'A') + 10) else append(ch)
            }
        }
        return runCatching { BigInteger(numeric).mod(IBAN_MOD_97) == BigInteger.ONE }.getOrDefault(false)
    }

    /**
     * Returns the canonical 4-character grouped IBAN when [text] is a valid ISO 13616 IBAN
     * and differs from the trimmed input (e.g. ungrouped or lowercase).
     */
    fun formatIbanIfValid(text: String): String? {
        val trimmed = text.trim()
        if (!isValidIban(trimmed)) return null
        val compact = trimmed.replace(" ", "").replace("-", "").uppercase()
        val grouped = compact.chunked(4).joinToString(" ")
        return if (grouped != trimmed) grouped else null
    }

    fun classify(text: String, isImage: Boolean = false): ClipboardCategory {
        if (isImage) return ClipboardCategory.IMAGE
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ClipboardCategory.TEXT

        val singleLine = !trimmed.contains('\n')
        if (singleLine) {
            if (URL_REGEX.matches(trimmed)) return ClipboardCategory.URL
            if (EMAIL_REGEX.matches(trimmed)) return ClipboardCategory.EMAIL
            if (isPhoneNumber(trimmed)) return ClipboardCategory.PHONE
        }

        if (SuggestionEngine.extractOtpFromClipboard(trimmed) != null) {
            return ClipboardCategory.CODE
        }

        if (looksLikeAddress(trimmed)) {
            return ClipboardCategory.ADDRESS
        }

        if (singleLine && isValidIban(trimmed)) {
            return ClipboardCategory.CODE
        }

        if (singleLine && trimmed.length in 4..24 && SHORT_CODE_REGEX.matches(trimmed) && trimmed.any { it.isDigit() }) {
            return ClipboardCategory.CODE
        }

        return ClipboardCategory.TEXT
    }

    fun matchesFilter(clip: ClipboardClip, filter: ClipboardPanelFilter): Boolean = when (filter) {
        ClipboardPanelFilter.ALL -> true
        ClipboardPanelFilter.PINNED -> clip.pinned
        ClipboardPanelFilter.IMAGES -> clip.isImage
        ClipboardPanelFilter.LINKS -> !clip.isImage && classify(clip.text) == ClipboardCategory.URL
        ClipboardPanelFilter.CONTACTS_ADDRESS -> !clip.isImage && classify(clip.text) in setOf(
            ClipboardCategory.ADDRESS,
            ClipboardCategory.EMAIL,
            ClipboardCategory.PHONE
        )
        ClipboardPanelFilter.CODES -> !clip.isImage && classify(clip.text) == ClipboardCategory.CODE
        ClipboardPanelFilter.TEXT -> !clip.isImage
    }

    fun filterAndSearch(
        clips: List<ClipboardClip>,
        filter: ClipboardPanelFilter,
        query: String
    ): List<ClipboardClip> {
        val needle = query.trim().lowercase()
        return clips.filter { clip ->
            if (!matchesFilter(clip, filter)) return@filter false
            if (needle.isEmpty()) return@filter true
            clip.text.lowercase().contains(needle) ||
                (clip.ocrText?.lowercase()?.contains(needle) == true)
        }
    }

    /**
     * Produces a fully masked preview for sensitive clipboard items and verification codes
     * without revealing any characters of passwords, tokens, IBANs, or cards.
     */
    fun maskSensitivePreview(text: String, isVerificationCode: Boolean): String {
        val trimmed = text.trim()
        if (isVerificationCode) {
            val len = trimmed.length.coerceIn(4, 8)
            return "•".repeat(len)
        }
        return "••••••••"
    }

    fun formatCompactAge(timestampMs: Long, nowMs: Long, german: Boolean): String {
        if (timestampMs <= 0L) return ""
        val diffSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 60L -> if (german) "Jetzt" else "Now"
            diffSec < 3600L -> "${diffSec / 60L}m"
            diffSec < 86400L -> "${diffSec / 3600L}h"
            else -> "${diffSec / 86400L}d"
        }
    }

    /**
     * Extracts actionable entities (URLs, email addresses, phone numbers, OTP codes) from
     * composite/multi-line clipboard blocks so users can insert a single entity in 1 tap.
     * Returns an empty list if the entire clip is already just that single entity.
     */
    fun extractEntities(text: String, maxEntities: Int = 3): List<ExtractedClipEntity> {
        val trimmed = text.trim()
        if (trimmed.length < 12) return emptyList()
        val found = ArrayList<ExtractedClipEntity>(maxEntities)
        val seen = HashSet<String>()

        fun addIfNovel(raw: String, category: ClipboardCategory) {
            val clean = raw.trim().trimEnd('.', ',', ';', ':', ')', ']')
            if (clean.isEmpty() || clean.equals(trimmed, ignoreCase = true)) return
            if (seen.add(clean.lowercase()) && found.size < maxEntities) {
                found += ExtractedClipEntity(clean, category)
            }
        }

        EMBEDDED_EMAIL_REGEX.findAll(trimmed).forEach { addIfNovel(it.value, ClipboardCategory.EMAIL) }
        EMBEDDED_URL_REGEX.findAll(trimmed).forEach { addIfNovel(it.value, ClipboardCategory.URL) }
        SuggestionEngine.extractOtpFromClipboard(trimmed)?.let { addIfNovel(it, ClipboardCategory.CODE) }
        EMBEDDED_PHONE_REGEX.findAll(trimmed).forEach { match ->
            val candidate = match.value.trim()
            if (isPhoneNumber(candidate)) {
                addIfNovel(candidate, ClipboardCategory.PHONE)
            }
        }
        return found
    }

    /** Strips zero-width/NBSP artifacts and collapses excessive whitespace while preserving clean paragraph breaks. */
    fun normalizePlainText(text: String): String =
        text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace('\u00A0', ' ')
            .replace(Regex("""[\u200B-\u200D\uFEFF]"""), "")
            .lines()
            .joinToString("\n") { line ->
                line.trim().replace(Regex("""[ \t]+"""), " ")
            }
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()

    private fun isPhoneNumber(trimmed: String): Boolean {
        if (!PHONE_REGEX.matches(trimmed)) return false
        val digits = trimmed.count { it.isDigit() }
        // Avoid classifying plain 6-digit OTPs or 4-digit years as phone numbers
        if (digits < 7 || digits > 16) return false
        return trimmed.startsWith("+") || trimmed.startsWith("0") ||
            trimmed.any { it == ' ' || it == '-' || it == '/' || it == '(' }
    }

    internal fun looksLikeAddress(trimmed: String): Boolean {
        if (trimmed.length !in 8..220) return false
        val hasStreetAndNumber = STREET_KEYWORD_REGEX.containsMatchIn(trimmed) &&
            HOUSE_NUMBER_REGEX.containsMatchIn(trimmed)
        val hasPostalCity = POSTAL_CITY_REGEX.containsMatchIn(trimmed)
        return hasStreetAndNumber || hasPostalCity
    }

    private val TRACKING_QUERY_KEYS = setOf(
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid",
        "mc_cid", "mc_eid", "igsh", "igshid", "si", "ref_src",
        "ref_url", "spm", "yclid", "mkt_tok", "vero_id",
        "sc_campaign", "sc_medium", "sc_source", "_hsenc", "_hsmi"
    )

    /**
     * Removes known analytics/tracking query parameters from an HTTP(S) URL locally.
     * Returns null when the input is not a URL or contains no tracking parameters.
     */
    fun stripTrackingParams(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) return null
        val qIdx = trimmed.indexOf('?')
        if (qIdx < 0) return null
        val hashIdx = trimmed.indexOf('#', startIndex = qIdx)
        val base = trimmed.substring(0, qIdx)
        val query = if (hashIdx >= 0) trimmed.substring(qIdx + 1, hashIdx) else trimmed.substring(qIdx + 1)
        val fragment = if (hashIdx >= 0) trimmed.substring(hashIdx) else ""
        if (query.isEmpty()) return null

        val parts = query.split('&')
        var removedAny = false
        val kept = parts.filter { part ->
            val key = part.substringBefore('=').lowercase(java.util.Locale.ROOT)
            val isTracker = key.startsWith("utm_") || key in TRACKING_QUERY_KEYS
            if (isTracker) {
                removedAny = true
                false
            } else {
                part.isNotEmpty()
            }
        }
        if (!removedAny) return null
        return if (kept.isEmpty()) {
            "$base$fragment"
        } else {
            "$base?${kept.joinToString("&")}$fragment"
        }
    }

    /**
     * Formats the visible expiry status for a clipboard entry.
     * Pinned clips never expire and always return a dedicated pinned label.
     */
    fun formatExpiryLabel(
        clip: ClipboardClip,
        retention: com.tapwing.keyboard.data.ClipboardRetention,
        nowMs: Long,
        de: Boolean
    ): String? {
        if (clip.pinned) {
            return if (de) "Angepinnt · läuft nie ab" else "Pinned · never expires"
        }
        if (retention.durationMs <= 0L) return null
        val remainingMs = (clip.timestampMs + retention.durationMs - nowMs).coerceAtLeast(0L)
        val totalMinutes = (remainingMs / 60_000L).coerceAtLeast(1L)
        val totalHours = totalMinutes / 60L
        val totalDays = totalHours / 24L
        return when {
            remainingMs == 0L -> if (de) "Läuft gleich ab" else "Expiring now"
            totalDays >= 1L -> if (de) "Läuft in ${totalDays} T. ab" else "Expires in ${totalDays}d"
            totalHours >= 1L -> if (de) "Läuft in ${totalHours} Std. ab" else "Expires in ${totalHours}h"
            else -> if (de) "Läuft in ${totalMinutes} Min. ab" else "Expires in ${totalMinutes}m"
        }
    }
}
