// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

internal fun formatSmartEntities(input: String, baseLang: String, multilingual: Boolean): String {
    var text = input
    // Fast-path guards so sub-millisecond benchmark stays untouched for ordinary prose
    if (text.contains(" at ", ignoreCase = true) || text.contains('@')) {
        text = NaturalVoiceCleanerRules.spokenEmailRegex.replace(text) { m ->
            val user = m.groupValues[1].lowercase()
                .replace(NaturalVoiceCleanerRules.emailDotRegex, ".")
                .replace(" ", "")
            val domain = m.groupValues[2].lowercase()
                .replace(NaturalVoiceCleanerRules.emailDotRegex, ".")
                .replace(" ", "")
            val tld = m.groupValues[3].lowercase()
            "$user@$domain.$tld"
        }
    }
    if (baseLang == "de" && text.contains("uhr", ignoreCase = true)) {
        text = NaturalVoiceCleanerRules.germanTimeWithMinutesRegex.replace(text) { m ->
            "${m.groupValues[1]}:${m.groupValues[2]} Uhr"
        }
        if (text.contains("bis", ignoreCase = true)) {
            text = NaturalVoiceCleanerRules.germanTimeRangeRegex.replace(text) { m ->
                "${m.groupValues[1]}–${m.groupValues[2]} Uhr"
            }
        }
    }
    if (baseLang == "de" && text.contains("euro", ignoreCase = true)) {
        text = NaturalVoiceCleanerRules.germanEuroWithCentsRegex.replace(text) { m ->
            "${m.groupValues[1]},${m.groupValues[2]} €"
        }
    }
    if (baseLang == "en" || multilingual) {
        text = NaturalVoiceCleanerRules.englishCompactClockTimeRegex.replace(text) { m ->
            "${m.groupValues[1]} ${m.groupValues[2]}:${m.groupValues[3]}"
        }
    }
    if (text.contains("prozent", ignoreCase = true)) {
        text = NaturalVoiceCleanerRules.germanPercentRegex.replace(text) { m -> "${m.groupValues[1]} %" }
    }
    if (text.contains("percent", ignoreCase = true)) {
        text = NaturalVoiceCleanerRules.englishPercentRegex.replace(text) { m -> "${m.groupValues[1]}%" }
    }
    return text
}

internal fun precedingWordLower(source: String, matchStart: Int): String {
    var end = matchStart - 1
    while (end >= 0 && source[end] == ' ') end--
    if (end < 0 || !source[end].isLetter()) return ""
    var start = end
    while (start > 0 && source[start - 1].isLetter()) start--
    return source.substring(start, end + 1).lowercase()
}

internal fun replaceSpokenPunctuation(input: String, baseLang: String, multilingual: Boolean): String {
    var text = input
    val replacements = NaturalVoiceCleanerRules.spokenPunctByLang[baseLang] ?: NaturalVoiceCleanerRules.spokenPunctByLang["en"].orEmpty()
    for ((pattern, symbol) in replacements) {
        text = text.replace(pattern, symbol)
    }
    if (baseLang == "de") {
        if (NaturalVoiceCleanerRules.germanArticleGuardedPunctRegex.containsMatchIn(text)) {
            val snapshot = text
            text = NaturalVoiceCleanerRules.germanArticleGuardedPunctRegex.replace(snapshot) { m ->
                val prev = precedingWordLower(snapshot, m.range.first)
                if (prev in NaturalVoiceCleanerRules.germanPunctNounDeterminers) {
                    m.value
                } else {
                    when (m.value.lowercase()) {
                        "fragezeichen" -> "?"
                        "ausrufezeichen" -> "!"
                        "doppelpunkt" -> ":"
                        "semikolon" -> ";"
                        "komma" -> ","
                        else -> m.value
                    }
                }
            }
        }
        if (text.contains("punkt", ignoreCase = true)) {
            text = text.replace(NaturalVoiceCleanerRules.germanSpokenPunktRegex, ".")
        }
    }
    if (multilingual && baseLang != "en") {
        for ((pattern, symbol) in NaturalVoiceCleanerRules.bilingualSafeEnglishPunct) {
            text = text.replace(pattern, symbol)
        }
    }
    return text
}

internal fun formatSpokenOrdinalLists(input: String, baseLang: String, multilingual: Boolean): String {
    var text = input
    if (baseLang == "de" || multilingual) {
        if (NaturalVoiceCleanerRules.germanOrdinalFirst.containsMatchIn(text) && NaturalVoiceCleanerRules.germanOrdinalSecond.containsMatchIn(text)) {
            text = NaturalVoiceCleanerRules.germanOrdinalSplit.replace(text) { m ->
                val num = when (m.groupValues[1].lowercase()) {
                    "erstens" -> "1."
                    "zweitens" -> "2."
                    "drittens" -> "3."
                    "viertens" -> "4."
                    "fünftens" -> "5."
                    "sechstens" -> "6."
                    "siebtens" -> "7."
                    "achtens" -> "8."
                    else -> m.groupValues[1]
                }
                "\n$num "
            }.trimStart('\n', ' ')
        }
    }
    if (baseLang == "en" || multilingual) {
        if (NaturalVoiceCleanerRules.englishOrdinalPair.containsMatchIn(text) || NaturalVoiceCleanerRules.englishOrdinalTriple.containsMatchIn(text)) {
            text = NaturalVoiceCleanerRules.englishOrdinalSplit.replace(text) { m ->
                val num = when (m.groupValues[1].lowercase()) {
                    "first", "firstly" -> "1."
                    "second", "secondly" -> "2."
                    "third", "thirdly" -> "3."
                    "fourth", "fourthly" -> "4."
                    "fifth", "fifthly" -> "5."
                    "sixth", "sixthly" -> "6."
                    else -> m.groupValues[1]
                }
                "\n$num "
            }.trimStart('\n', ' ')
        }
    }
    return text
}

/**
 * Automatically formats spoken bullet lists & enumerations into clean "• Item" lines:
 * 1) Inline trailing trigger ("Milch, Eier, Brot als Stichpunkte" / "... as bullet points")
 * 2) Repeated numbered markers ("Punkt 1 Budget Punkt 2 Zeitplan", "Nummer 1 ... Nummer 2 ...")
 * 3) Recognized list lead-ins ("Einkaufsliste: Milch, Eier, Brot und Butter",
 *    "Aufgaben für heute: Mails beantworten, Code reviewen und einkaufen",
 *    "Shopping list: milk, eggs and coffee")
 */
internal fun formatAutomaticBulletListsImpl(input: String): String {
    if (input.isBlank() || input.contains("\n• ") || input.contains("\n1. ")) return input

    // 1) Inline trailing list cue ("... als Stichpunkte" / "... as bullet points")
    val trailingMatch = NaturalVoiceCleanerRules.trailingBulletSuffixRegex.find(input)
    if (trailingMatch != null) {
        val body = input.substring(0, trailingMatch.range.first).trim().trimEnd(',', ':', ';')
        val formatted = tryFormatHeaderOrItemsAsBullets(body, minItemsWithoutColon = 2)
        if (formatted != null) return formatted
    }

    // 2) Repeated spoken numbered points ("Punkt 1 ... Punkt 2 ...", "Nummer 1 ... Nummer 2 ...", "Item 1 ... Item 2 ...")
    if (input.contains("punkt", ignoreCase = true) ||
        input.contains("nummer", ignoreCase = true) ||
        input.contains("point", ignoreCase = true) ||
        input.contains("number", ignoreCase = true) ||
        input.contains("item", ignoreCase = true)
    ) {
        val matches = NaturalVoiceCleanerRules.spokenNumberedPointRegex.findAll(input).toList()
        if (matches.size >= 2) {
            val lead = input.substring(0, matches.first().range.first).trim().trimEnd(',', ';')
            val items = matches.mapIndexedNotNull { idx, m ->
                val start = m.range.last + 1
                val end = if (idx + 1 < matches.size) matches[idx + 1].range.first else input.length
                input.substring(start, end).trim().trimEnd(',', ';', '.').takeIf { it.isNotEmpty() }
            }
            if (items.size >= 2) {
                val bullets = items.joinToString("\n") { "• $it" }
                return if (lead.isNotEmpty()) {
                    val header = if (lead.endsWith(':')) lead else "$lead:"
                    "$header\n$bullets"
                } else {
                    bullets
                }
            }
        }
    }

    // 3) Spoken list lead-in with or without explicit colon
    val leadInMatch = NaturalVoiceCleanerRules.spokenListLeadInRegex.find(input)
    if (leadInMatch != null) {
        val header = leadInMatch.groupValues[1].trim()
        val rest = leadInMatch.groupValues[2].trim()
        val group1End = leadInMatch.groups[1]?.range?.last
        val hasColon = group1End != null && input.getOrNull(group1End + 1) == ':'
        val items = splitConciseListItems(rest, minItems = if (hasColon) 2 else 3)
        if (items != null) {
            return "$header:\n" + items.joinToString("\n") { "• $it" }
        }
    }

    // 4) Generic short header with explicit colon ("Für das Meeting: Design, Budget und Release")
    if (input.contains(':')) {
        val colonMatch = NaturalVoiceCleanerRules.explicitColonListHeaderRegex.find(input)
        if (colonMatch != null) {
            val header = colonMatch.groupValues[1].trim()
            val rest = colonMatch.groupValues[2].trim()
            val headerWords = header.split(' ').count { it.isNotBlank() }
            if (headerWords in 1..6 && !header.contains('.') && !header.contains('?')) {
                val items = splitConciseListItems(rest, minItems = 3)
                if (items != null) {
                    return "$header:\n" + items.joinToString("\n") { "• $it" }
                }
            }
        }
    }

    return input
}

internal fun tryFormatHeaderOrItemsAsBullets(body: String, minItemsWithoutColon: Int): String? {
    if (body.isBlank()) return null
    val colonMatch = NaturalVoiceCleanerRules.explicitColonListHeaderRegex.find(body)
    if (colonMatch != null) {
        val header = colonMatch.groupValues[1].trim()
        val rest = colonMatch.groupValues[2].trim()
        val items = splitConciseListItems(rest, minItems = 2, maxWordsPerItem = 12)
        if (items != null) {
            return "$header:\n" + items.joinToString("\n") { "• $it" }
        }
    }
    val items = splitConciseListItems(body, minItems = minItemsWithoutColon, maxWordsPerItem = 12)
    return items?.joinToString("\n") { "• $it" }
}

internal fun splitConciseListItems(
    raw: String,
    minItems: Int,
    maxWordsPerItem: Int = 7
): List<String>? {
    val cleaned = raw.trim().trimEnd('.', '!', '?')
    if (cleaned.isEmpty()) return null
    val parts = NaturalVoiceCleanerRules.listItemSplitRegex.split(cleaned)
        .map { it.trim().trimEnd(',', ';', '.') }
        .filter { it.isNotEmpty() }
    if (parts.size < minItems) return null
    // Guardrail: reject normal prose clauses that happen to have commas and "und"
    if (parts.any { part -> part.split(' ').count { it.isNotBlank() } > maxWordsPerItem }) {
        return null
    }
    return parts
}

internal fun normalizeWhitespaceAndPunctuation(input: String): String {
    return input
        .replace(NaturalVoiceCleanerRules.multiSpacesRegex, " ")
        .replace(NaturalVoiceCleanerRules.spaceBeforePunctRegex, "$1")
        .replace(NaturalVoiceCleanerRules.spacesAroundNewlineRegex) { match ->
            if (match.value.contains("\n\n")) "\n\n" else "\n"
        }
        .trim()
}

internal fun insertGreetingCommas(input: String): String {
    val idx = input.indexOf("\n\n")
    if (idx <= 0) return input
    val firstLine = input.substring(0, idx).trimEnd()
    if (firstLine.isEmpty() || firstLine.last() in setOf(',', '.', '!', '?', ':')) return input
    val words = firstLine.split(' ').filter { it.isNotEmpty() }
    if (words.size in 1..4 && NaturalVoiceCleanerRules.greetingPrefixRegex.containsMatchIn(firstLine)) {
        return firstLine + "," + input.substring(idx)
    }
    return input
}

internal val germanCommaCapSubordinateRegex = Regex(
    """,\s+(Dass|Weil|Obwohl|Damit|Sodass|Sobald|Falls|Nachdem|Bevor|Während|Wenn)\b"""
)

internal fun normalizeMidSentenceSubordinateCase(input: String): String =
    germanCommaCapSubordinateRegex.replace(input) { m ->
        ", ${m.groupValues[1].lowercase()}"
    }

internal val OTHER_LANG_MID_SENTENCE_CONTINUATION_LOCALES = setOf(
    "fr", "es", "it", "pt", "nl", "pl", "tr", "ru", "uk", "el"
)

internal val otherLangCommaCapContinuationRegex = Regex(
    """,\s+(Que|Qui|Parce|Mais|Donc|Quand|Pendant|Avant|Après|Porque|Pero|Aunque|Cuando|Mientras|Antes|Después|Sino|Che|Perché|Però|Quando|Mentre|Dopo|Mas|Embora|Enquanto|Depois|Omdat|Hoewel|Zodat|Wanneer|Terwijl|Voordat|Nadat|Maar|Że|Ponieważ|Chociaż|Żeby|Kiedy|Ale|Lecz|Oraz|Albo|Çünkü|Ama|Fakat|Ancak|Eğer|Veya|Что|Чтобы|Потому|Хотя|Если|Когда|Но|Или|Що|Щоб|Тому|Хоча|Якщо|Коли|Але|Або|Ότι|Επειδή|Αλλά|Όταν|Και|Γιατί)(?!\p{L})"""
)

internal fun normalizeOtherLangMidSentenceCase(input: String): String =
    otherLangCommaCapContinuationRegex.replace(input) { m ->
        ", ${m.groupValues[1].lowercase()}"
    }

internal fun insertGermanSubordinateCommas(input: String): String {
    if (input.length < 18) return input
    return NaturalVoiceCleanerRules.germanSubordinateConj.replace(input) { match ->
        val before = input.substring(0, match.range.first)
        val after = input.substring(match.range.last + 1)
        if (NaturalVoiceCleanerRules.germanPrepWaehrendFollow.containsMatchIn(after) ||
            NaturalVoiceCleanerRules.germanPronominalDamitFollow.containsMatchIn(after)
        ) {
            return@replace match.value
        }
        val currentSentence = before.substringAfterLast('.').substringAfterLast('!').substringAfterLast('?').substringAfterLast('\n')
        val words = currentSentence.trim().split(NaturalVoiceCleanerRules.whitespaceSplitRegex).filter { it.isNotEmpty() }
        val lastWord = words.lastOrNull()?.lowercase()?.trim(',', '.', '!', '?', ':').orEmpty()
        if (words.size >= 3 && lastWord !in NaturalVoiceCleanerRules.germanCommaExcludePrev) ", " else match.value
    }
}

internal fun capitalizeSentences(input: String): String {
    val sb = StringBuilder(input.length)
    var capitalizeNext = true
    for ((index, ch) in input.withIndex()) {
        if (capitalizeNext && ch.isLetter()) {
            sb.append(ch.uppercaseChar())
            capitalizeNext = false
        } else {
            sb.append(ch)
            when {
                ch == '\n' -> capitalizeNext = true
                ch in ".!?" && input.getOrNull(index + 1)?.isWhitespace() == true -> {
                    capitalizeNext = true
                }
                ch == '•' && input.getOrNull(index + 1) == ' ' -> capitalizeNext = true
            }
        }
    }
    return sb.toString()
}

internal fun ensureTerminalPunctuation(input: String, baseLang: String, multilingual: Boolean): String {
    if (input.isEmpty()) return input
    val lastLine = input.substringAfterLast('\n')
    if (NaturalVoiceCleanerRules.listLineEndRegex.matches(lastLine)) return input
    val last = input.last()
    val lastCodePoint = input.codePointBefore(input.length)
    if (last in setOf('.', '!', '?', ':', ';', '\n') ||
        Character.getType(lastCodePoint) == Character.OTHER_SYMBOL.toInt()
    ) {
        return input
    }
    val tagQuestion = when {
        multilingual -> NaturalVoiceCleanerRules.germanTagQuestions.containsMatchIn(input) || NaturalVoiceCleanerRules.englishTagQuestions.containsMatchIn(input)
        baseLang == "de" -> NaturalVoiceCleanerRules.germanTagQuestions.containsMatchIn(input)
        else -> NaturalVoiceCleanerRules.englishTagQuestions.containsMatchIn(input)
    }
    if (tagQuestion) return "$input?"

    val lastSentence = input
        .substringAfterLast('.')
        .substringAfterLast('!')
        .substringAfterLast('?')
        .substringAfterLast('\n')
        .trimStart()
    val lastSentenceLower = lastSentence.lowercase()
    val firstWord = lastSentenceLower.substringBefore(' ').trim(',', '.')
    val startersToCheck = buildSet {
        addAll(NaturalVoiceCleanerRules.questionStartersByLang[baseLang] ?: NaturalVoiceCleanerRules.questionStartersByLang["en"].orEmpty())
        if (multilingual) {
            addAll(NaturalVoiceCleanerRules.questionStartersByLang["en"].orEmpty())
            if (baseLang != "de") addAll(NaturalVoiceCleanerRules.questionStartersByLang["de"].orEmpty())
        }
    }
    val isQuestion = firstWord in startersToCheck ||
        startersToCheck.any { starter ->
            starter.contains(' ') &&
                (lastSentenceLower == starter || lastSentenceLower.startsWith("$starter "))
        }
    val suffix = if (isQuestion) "?" else "."
    return "$input$suffix"
}
