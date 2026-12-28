// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

/**
 * Focused, zero-allocation German orthography and grammar helper rules:
 * - Unambiguous pre-1996 short-vowel `ß` -> modern `ss` mapping (preserving legitimate `ß` words)
 * - Deterministic `seid`/`seit` temporal vs. verb checks
 * - Conservative `du`/`Sie` consistency hint detection
 */
internal object GermanOrthographyRules {

    /**
     * Unambiguously pre-1996 German short-vowel `ß` spellings mapped to modern `ss`.
     * Legitimate `ß` words (Straße, Maße, Buße, groß, weiß, heiß, außer, Fuß, Gruß, Spaß)
     * are deliberately excluded.
     */
    internal val PRE_1996_TO_MODERN_SS: Map<String, String> = mapOf(
        "daß" to "dass",
        "muß" to "muss",
        "mußt" to "musst",
        "mußte" to "musste",
        "mußten" to "mussten",
        "mußtest" to "musstest",
        "mußtet" to "musstet",
        "müßte" to "müsste",
        "müßten" to "müssten",
        "müßtest" to "müsstest",
        "müßtet" to "müsstet",
        "müßen" to "müssen",
        "müßt" to "müsst",
        "läßt" to "lässt",
        "bißchen" to "bisschen",
        "paß" to "pass",
        "fluß" to "fluss",
        "kuß" to "kuss",
        "schloß" to "schloss",
        "haß" to "hass",
        "faßt" to "fasst",
        "paßt" to "passt",
        "haßt" to "hasst",
        "wußte" to "wusste",
        "wußten" to "wussten",
        "wüßte" to "wüsste",
        "wüßten" to "wüssten",
        "schluß" to "schluss",
        "laßt" to "lasst",
        "vergißt" to "vergisst",
        "vermißt" to "vermisst",
        "mißt" to "misst",
        "küßt" to "küsst",
        "preßt" to "presst",
        "meßt" to "messt",
        "gewußt" to "gewusst",
        "bewußt" to "bewusst",
        "gewiß" to "gewiss",
        "imbiß" to "imbiss",
        "riß" to "riss",
        "biß" to "biss",
        "expreß" to "express"
    )

    internal val PRE_1996_GERMAN_SS_WORDS: Set<String> = PRE_1996_TO_MODERN_SS.keys

    private val trailingWordRegex = Regex("""(\p{L}+)$""")
    private val seidTimeRegex = Regex(
        """\b(seid)(\s+(?:gestern|heute|vorgestern|wann|langem|kurzem|dem|damals|montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonntag|januar|februar|märz|april|mai|juni|juli|august|september|oktober|november|dezember|einem|einer|zwei|drei|vier|fünf|sechs|sieben|acht|neun|zehn|vielen|einigen|jahren|monaten|wochen|tagen|stunden|minuten|sekunden|\d+))\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val formalPronounRegex = Regex("""(?<!^)\b(?:Ihnen|Ihr|Ihre|Ihrem|Ihren|Ihrer|Sie)\b""")
    private val informalWordTrailingRegex = Regex("""\b(dein|deine|deinem|deinen|deiner|dich|dir)\s*$""", RegexOption.IGNORE_CASE)
    private val informalContextRegex = Regex("""\b(?:du|dich|dir|dein|deine|deinem|deinen|deiner)\b""", RegexOption.IGNORE_CASE)
    private val formalTrailingRegex = Regex("""\b(Ihnen|Ihre|Ihrem|Ihren|Ihrer)\s*$""")

    fun pre1996ModernReplacement(word: String): String? {
        val modern = PRE_1996_TO_MODERN_SS[word.lowercase()] ?: return null
        return CandidateRanker.preserveLeadingCase(word, modern)
    }

    fun detectGermanGrammarHint(window: String): GrammarHint? {
        val trailing = trailingWordRegex.find(window)
        if (trailing != null) {
            val word = trailing.groupValues[1]
            val modern = pre1996ModernReplacement(word)
            if (modern != null) {
                return GrammarHint(
                    description = "Neue Rechtschreibung: „$modern“",
                    replaceCharCount = word.length,
                    replacement = modern
                )
            }
        }

        val seidTime = seidTimeRegex.find(window)
        if (seidTime != null) {
            val fixed = CandidateRanker.preserveLeadingCase(seidTime.groupValues[1], "seit")
            return GrammarHint(
                description = "„seit“ bei Zeitangabe",
                replaceCharCount = seidTime.value.length,
                replacement = "$fixed${seidTime.groupValues[2]}"
            )
        }

        // Conservative du/Sie consistency hints (surface only as optional chip, never autocorrect)
        val informalEnd = informalWordTrailingRegex.find(window)
        if (informalEnd != null) {
            val prefixBefore = window.substring(0, informalEnd.range.first)
            if (formalPronounRegex.containsMatchIn(prefixBefore)) {
                val inf = informalEnd.groupValues[1]
                val suggestion = when (inf.lowercase()) {
                    "dein" -> "Ihr"
                    "deine" -> "Ihre"
                    "deinem" -> "Ihrem"
                    "deinen" -> "Ihren"
                    "deiner" -> "Ihrer"
                    "dich" -> "Sie"
                    "dir" -> "Ihnen"
                    else -> null
                }
                if (suggestion != null) {
                    return GrammarHint(
                        description = "Einheitliches „Sie“: „$suggestion“",
                        replaceCharCount = informalEnd.value.length,
                        replacement = suggestion
                    )
                }
            }
        }
        val formalEnd = formalTrailingRegex.find(window)
        if (formalEnd != null) {
            val prefixBefore = window.substring(0, formalEnd.range.first)
            if (informalContextRegex.containsMatchIn(prefixBefore) && !formalPronounRegex.containsMatchIn(prefixBefore)) {
                val form = formalEnd.groupValues[1]
                val suggestion = when (form.lowercase()) {
                    "ihnen" -> "dir"
                    "ihre" -> "deine"
                    "ihrem" -> "deinem"
                    "ihren" -> "deinen"
                    "ihrer" -> "deiner"
                    else -> null
                }
                if (suggestion != null) {
                    return GrammarHint(
                        description = "Einheitliches „du“: „$suggestion“",
                        replaceCharCount = formalEnd.value.length,
                        replacement = suggestion
                    )
                }
            }
        }

        return null
    }
}
