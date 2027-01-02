// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.UUID

/**
 * Pure zero-latency offline smart tokens for the keyboard suggestion strip (no network):
 * - Date / time / dev tokens: `/heute`, `/today`, `/morgen`, `/tomorrow`, `/gestern`, `/yesterday`,
 *   `/kw`, `/week`, `/zeit`, `/time`, `/jetzt`, `/now`, `/iso`, `/uuid`
 * - Relative day offsets: `in 3 tagen`, `in 5 days`
 * - Offline timezone converter: `14 uhr de in ny`, `14:30 berlin in tokyo`, `18 uhr in utc`, `10:15 london to sf`
 */
object InlineSmartTokens {

    private val RELATIVE_DAYS_REGEX = Regex(
        """(?i)(?:^|[\s(])(in\s+(\d{1,3})\s+(tag|tagen|day|days))$"""
    )
    private val RELATIVE_WEEKDAY_REGEX = Regex(
        """(?i)(?:^|[\s(])((?:nächsten|naechsten|next)\s+(montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonntag|monday|tuesday|wednesday|thursday|friday|saturday|sunday)|übermorgen|uebermorgen|day\s+after\s+tomorrow)$"""
    )
    private val SINGLE_ZONE_TIME_REGEX = Regex(
        """(?i)(?:^|[\s(])((\d{1,2})(?::(\d{2}))?\s+(utc|gmt|est|edt|pst|pdt|cst|cdt|cet|cest|mez|mesz|jst|bst|ist|aest))$"""
    )
    private val CURRENCY_HINT_REGEX = Regex(
        """(?i)(?:^|[\s(])((\d+(?:[.,]\d{1,2})?)\s*(usd|gbp|chf))$"""
    )
    private val LOCAL_SNIPPET_TRIGGER_REGEX = Regex(
        """(?i)(?:^|[\s(])((?:meine\s+(?:iban|adresse|email|e-mail)|my\s+(?:iban|address|email)))$"""
    )
    private val INDICATIVE_EUR_RATES: Map<String, Double> = mapOf(
        "usd" to 0.92,
        "gbp" to 1.18,
        "chf" to 1.06
    )
    private val WEEKDAY_ALIASES: Map<String, java.time.DayOfWeek> = mapOf(
        "montag" to java.time.DayOfWeek.MONDAY,
        "monday" to java.time.DayOfWeek.MONDAY,
        "dienstag" to java.time.DayOfWeek.TUESDAY,
        "tuesday" to java.time.DayOfWeek.TUESDAY,
        "mittwoch" to java.time.DayOfWeek.WEDNESDAY,
        "wednesday" to java.time.DayOfWeek.WEDNESDAY,
        "donnerstag" to java.time.DayOfWeek.THURSDAY,
        "thursday" to java.time.DayOfWeek.THURSDAY,
        "freitag" to java.time.DayOfWeek.FRIDAY,
        "friday" to java.time.DayOfWeek.FRIDAY,
        "samstag" to java.time.DayOfWeek.SATURDAY,
        "saturday" to java.time.DayOfWeek.SATURDAY,
        "sonntag" to java.time.DayOfWeek.SUNDAY,
        "sunday" to java.time.DayOfWeek.SUNDAY
    )
    private val TIMEZONE_CONVERT_REGEX = Regex(
        """(?i)(?:^|[\s(])((\d{1,2})(?::(\d{2}))?(?:\s*uhr)?(?:\s+([a-z]{2,12}))?\s+(?:in|to|nach)\s+([a-z]{2,12}))$"""
    )
    private val SLASH_TOKEN_REGEX = Regex(
        """(?i)(?:^|[\s(])(/[a-zäöüß]{2,12})$"""
    )
    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
    private val ISO_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val DE_DATE_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val DE_FULL_DATE_FMT = DateTimeFormatter.ofPattern("EEEE, dd.MM.yyyy", Locale.GERMAN)
    private val EN_FULL_DATE_FMT = DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy", Locale.ENGLISH)

    private val zoneAliases: Map<String, String> = mapOf(
        "de" to "Europe/Berlin",
        "berlin" to "Europe/Berlin",
        "muc" to "Europe/Berlin",
        "at" to "Europe/Vienna",
        "wien" to "Europe/Vienna",
        "vienna" to "Europe/Vienna",
        "ch" to "Europe/Zurich",
        "zürich" to "Europe/Zurich",
        "zurich" to "Europe/Zurich",
        "cet" to "Europe/Berlin",
        "cest" to "Europe/Berlin",
        "mez" to "Europe/Berlin",
        "mesz" to "Europe/Berlin",
        "uk" to "Europe/London",
        "gb" to "Europe/London",
        "london" to "Europe/London",
        "gmt" to "Europe/London",
        "bst" to "Europe/London",
        "ny" to "America/New_York",
        "nyc" to "America/New_York",
        "newyork" to "America/New_York",
        "est" to "America/New_York",
        "edt" to "America/New_York",
        "la" to "America/Los_Angeles",
        "sf" to "America/Los_Angeles",
        "pst" to "America/Los_Angeles",
        "pdt" to "America/Los_Angeles",
        "chicago" to "America/Chicago",
        "cst" to "America/Chicago",
        "cdt" to "America/Chicago",
        "tokyo" to "Asia/Tokyo",
        "tokio" to "Asia/Tokyo",
        "jp" to "Asia/Tokyo",
        "jst" to "Asia/Tokyo",
        "dubai" to "Asia/Dubai",
        "gst" to "Asia/Dubai",
        "sydney" to "Australia/Sydney",
        "aest" to "Australia/Sydney",
        "india" to "Asia/Kolkata",
        "indien" to "Asia/Kolkata",
        "ist" to "Asia/Kolkata",
        "utc" to "UTC"
    )

    fun evaluateTrailingToken(
        textBeforeCursor: String,
        locale: String,
        now: ZonedDateTime = ZonedDateTime.now(),
        localSnippets: Map<String, String> = emptyMap(),
        privateOrIncognito: Boolean = false,
        uuidProvider: () -> String = { UUID.randomUUID().toString() }
    ): MathSuggestion? {
        val trimmed = textBeforeCursor.trimEnd()
        if (trimmed.isEmpty() || textBeforeCursor.lastOrNull()?.isWhitespace() == true) return null
        val isGerman = KeyboardLocales.baseLang(locale) == "de"

        if (!privateOrIncognito && localSnippets.isNotEmpty()) {
            LOCAL_SNIPPET_TRIGGER_REGEX.find(trimmed)?.let { match ->
                val full = match.groupValues[1]
                val key = full.lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")
                val value = localSnippets[key] ?: localSnippets[key.replace("e-mail", "email")]
                if (!value.isNullOrBlank()) {
                    return MathSuggestion(
                        formattedResult = value.trim(),
                        replaceCharCount = full.length,
                        appendEqualsPrefix = false
                    )
                }
            }
        }

        SLASH_TOKEN_REGEX.find(trimmed)?.let { match ->
            val token = match.groupValues[1]
            val result = evaluateSlashToken(token, isGerman, now, uuidProvider)
            if (result != null) {
                return MathSuggestion(
                    formattedResult = result,
                    replaceCharCount = token.length,
                    appendEqualsPrefix = false
                )
            }
        }

        RELATIVE_WEEKDAY_REGEX.find(trimmed)?.let { match ->
            val full = match.groupValues[1]
            val lower = full.lowercase(Locale.ROOT)
            val targetDate = if (lower.startsWith("übermorgen") || lower.startsWith("uebermorgen") || lower.startsWith("day")) {
                now.toLocalDate().plusDays(2)
            } else {
                val dayWord = match.groupValues[2].lowercase(Locale.ROOT)
                val targetDow = WEEKDAY_ALIASES[dayWord] ?: return@let
                var delta = targetDow.value - now.dayOfWeek.value
                if (delta <= 0) delta += 7
                now.toLocalDate().plusDays(delta.toLong())
            }
            val formatted = if (isGerman) targetDate.format(DE_FULL_DATE_FMT) else targetDate.format(EN_FULL_DATE_FMT)
            return MathSuggestion(
                formattedResult = formatted,
                replaceCharCount = full.length,
                appendEqualsPrefix = false
            )
        }

        CURRENCY_HINT_REGEX.find(trimmed)?.let { match ->
            val full = match.groupValues[1]
            val amount = match.groupValues[2].replace(',', '.').toDoubleOrNull() ?: return@let
            val currency = match.groupValues[3].lowercase(Locale.ROOT)
            val rate = INDICATIVE_EUR_RATES[currency] ?: return@let
            val eur = amount * rate
            val formatted = if (isGerman) {
                "≈ ${"%.2f".format(Locale.GERMAN, eur)} € (ca.)"
            } else {
                "≈ €${"%.2f".format(Locale.ENGLISH, eur)} (approx.)"
            }
            return MathSuggestion(
                formattedResult = formatted,
                replaceCharCount = full.length,
                appendEqualsPrefix = false
            )
        }

        SINGLE_ZONE_TIME_REGEX.find(trimmed)?.let { match ->
            val full = match.groupValues[1]
            val hour = match.groupValues[2].toIntOrNull() ?: return@let
            val minute = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            val srcAlias = match.groupValues[4].lowercase(Locale.ROOT)
            if (hour !in 0..23 || minute !in 0..59) return@let
            val srcZoneId = zoneAliases[srcAlias] ?: return@let
            val srcZone = ZoneId.of(srcZoneId)
            val sourceZdt = now.withZoneSameInstant(srcZone)
                .withHour(hour)
                .withMinute(minute)
                .withSecond(0)
                .withNano(0)
            val localZdt = sourceZdt.withZoneSameInstant(now.zone)
            val abbr = localZdt.zone.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).ifBlank { now.zone.id }
            return MathSuggestion(
                formattedResult = "${localZdt.format(TIME_FMT)} $abbr",
                replaceCharCount = full.length,
                appendEqualsPrefix = false
            )
        }

        RELATIVE_DAYS_REGEX.find(trimmed)?.let { match ->
            val full = match.groupValues[1]
            val days = match.groupValues[2].toLongOrNull() ?: return@let
            if (days in 1L..365L) {
                val targetDate = now.toLocalDate().plusDays(days)
                val formatted = if (isGerman) {
                    targetDate.format(DE_FULL_DATE_FMT)
                } else {
                    targetDate.format(EN_FULL_DATE_FMT)
                }
                return MathSuggestion(
                    formattedResult = formatted,
                    replaceCharCount = full.length,
                    appendEqualsPrefix = false
                )
            }
        }

        TIMEZONE_CONVERT_REGEX.find(trimmed)?.let { match ->
            val full = match.groupValues[1]
            val hour = match.groupValues[2].toIntOrNull() ?: return@let
            val minute = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            if (hour !in 0..23 || minute !in 0..59) return@let
            val srcAlias = match.groupValues[4].lowercase(Locale.ROOT)
            val dstAlias = match.groupValues[5].lowercase(Locale.ROOT)
            val dstZoneId = zoneAliases[dstAlias] ?: return@let
            val srcZone = if (srcAlias.isNotEmpty()) {
                val srcZoneId = zoneAliases[srcAlias] ?: return@let
                ZoneId.of(srcZoneId)
            } else {
                now.zone
            }
            val dstZone = ZoneId.of(dstZoneId)
            val sourceZdt = now.withZoneSameInstant(srcZone)
                .withHour(hour)
                .withMinute(minute)
                .withSecond(0)
                .withNano(0)
            val targetZdt = sourceZdt.withZoneSameInstant(dstZone)
            val dayDelta = java.time.temporal.ChronoUnit.DAYS.between(
                sourceZdt.toLocalDate(),
                targetZdt.toLocalDate()
            )
            val zoneAbbr = dstZone.rules.getOffset(targetZdt.toInstant()).let {
                if (dstZoneId == "UTC") "UTC"
                else targetZdt.zone.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).ifBlank { dstAlias.uppercase(Locale.ROOT) }
            }
            val suffix = when {
                dayDelta > 0 -> " (+${dayDelta}d)"
                dayDelta < 0 -> " (${dayDelta}d)"
                else -> ""
            }
            return MathSuggestion(
                formattedResult = "${targetZdt.format(TIME_FMT)} $zoneAbbr$suffix",
                replaceCharCount = full.length,
                appendEqualsPrefix = false
            )
        }

        return null
    }

    private fun evaluateSlashToken(
        token: String,
        isGerman: Boolean,
        now: ZonedDateTime,
        uuidProvider: () -> String
    ): String? {
        val dateFmt = if (isGerman) DE_DATE_FMT else ISO_DATE_FMT
        return when (token.lowercase(Locale.ROOT)) {
            "/heute", "/today" -> now.toLocalDate().format(dateFmt)
            "/morgen", "/tomorrow" -> now.toLocalDate().plusDays(1).format(dateFmt)
            "/gestern", "/yesterday" -> now.toLocalDate().minusDays(1).format(dateFmt)
            "/kw", "/week" -> {
                val wk = now.toLocalDate().get(WeekFields.ISO.weekOfWeekBasedYear())
                if (isGerman) "KW $wk" else "W$wk"
            }
            "/zeit", "/time", "/jetzt", "/now" -> now.format(TIME_FMT)
            "/iso" -> now.toLocalDate().format(ISO_DATE_FMT)
            "/uuid" -> uuidProvider()
            else -> null
        }
    }
}
