// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

/**
 * Regex rules, filler dictionaries, spoken punctuation tables, and list markers used by
 * [NaturalVoiceCleaner].
 */
internal object NaturalVoiceCleanerRules {

    internal val fillersByLang = mapOf(
        "de" to setOf("äh", "ääh", "ähm", "ähhm", "öhm", "öh", "hm", "hmm", "mhm", "ähhh", "uhm"),
        "en" to setOf("um", "umm", "uh", "uhh", "erm", "er", "ah", "hmm", "hm", "uhm"),
        "fr" to setOf("euh", "euhh", "hm", "hmm"),
        "es" to setOf("eh", "em", "hm", "hmm"),
        "it" to setOf("ehm", "eh", "hm", "hmm"),
        "pt" to setOf("hm", "hmm", "ãh"),
        "nl" to setOf("eh", "uh", "uhm", "hm", "hmm"),
        "pl" to setOf("yy", "yym", "ee", "hm", "hmm"),
        "tr" to setOf("ıı", "ee", "hm", "hmm")
    )
    // Safe English hesitation fillers that never collide with German words ("um" = preposition, "er" = pronoun).
    internal val bilingualSafeEnglishFillers = setOf("umm", "uh", "uhh", "erm", "uhm")

    internal val germanDiscardClause = Regex(
        """(?:^|(?<=[.!?]\s))[^.!?\n]{1,140}?\s*,?\s*\b(?:nein\s*,?\s*vergiss\s+das(?!\s+(?:bitte\s+)?nicht\b)|vergiss\s+das(?!\s+(?:bitte\s+)?nicht\b)|streich\s+das(?!\s+nicht\b)|alles\s+zurück)\b\s*,?\s*(?=\S)""",
        RegexOption.IGNORE_CASE
    )
    internal val englishDiscardClause = Regex(
        """(?:^|(?<=[.!?]\s))([^.!?\n]{1,140}?\s*,?\s*)\b(?:never\s*mind|forget\s+that(?!\s+not\b)|scratch\s+all\s+that|disregard\s+that)\b\s*,?\s*(?=\S)""",
        RegexOption.IGNORE_CASE
    )
    internal val englishNegatedDiscardPrefix = Regex(
        """\b(?:do\s+not|don't|don’t|please\s+do\s+not|please\s+don't)\s*,?\s*$""",
        RegexOption.IGNORE_CASE
    )

    internal val germanMarker = """(?:nein\s*,?\s*warte(?:\s+mal)?|oder\s+nee|nee\s*,?\s*warte|sorry\s*,?\s*ich\s+meine|entschuldigung\s*,?\s*ich\s+meine|ich\s+meine|ich\s+korrigiere|korrektur|besser\s+gesagt|ach\s+nein|ach\s+nee|äh\s+nein|äh\s+warte|eigentlich\s+lieber|nein\s*,?\s*doch|nee\s*,?\s*doch)"""
    internal val germanWeekdays = "montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonntag"
    internal val germanSimpleValueCorrection = Regex(
        """(?<![.!?]\s{0,3})\b(?:$germanWeekdays|\d{1,2}(?::\d{2})?(?:\s*uhr)?)\s*,\s*(?:nein|nee|also)\s*,?\s*(?=(?:$germanWeekdays|\d{1,2}(?::\d{2})?(?:\s*uhr)?)\b)""",
        RegexOption.IGNORE_CASE
    )
    internal val germanClockCorrection = Regex(
        """\bum\s+(?:\d{1,2}(?::\d{2})?|ein(?:s)?|zwei|drei|vier|fünf|sechs|sieben|acht|neun|zehn|elf|zwölf|dreizehn|vierzehn|fünfzehn|sechzehn|siebzehn|achtzehn|neunzehn|zwanzig)\s+uhr\s*,?\s+$germanMarker\s*,?\s*(?=um\s+\S+\s+uhr\b)""",
        RegexOption.IGNORE_CASE
    )
    internal val germanPlaceCorrection = Regex(
        """(?i:\bnach\s+)(?-i:[\p{Lu}][\p{L}-]*)\s*,?\s+(?i:$germanMarker)\s*,?\s*(?=(?i:nach\s+)?[\p{Lu}][\p{L}-]*\b)"""
    )
    internal val germanPrepPairCorrection = Regex(
        """(?<![.!?]\s{0,3})\b(?:an|mit|für|bei|zu|von|auf|in|am|um)\s+(?:\d+(?:[.,:]\d+)?(?:\s*(?:€|euro|uhr|prozent|minuten|personen|leute))?|[\p{L}-]+)\s*,?\s+(?:$germanMarker|nein|nee)\s*,?\s*(?=(?:an|mit|für|bei|zu|von|auf|in|am|um)\s+\S)""",
        RegexOption.IGNORE_CASE
    )
    internal val germanAmountOrShortPhraseCorrection = Regex(
        """(?<![.!?]\s{0,3})\b\d+(?:[.,]\d+)?\s*(?:€|euro|eur|dollar|\$)(?:\s+[\p{L}-]+){0,3}\s*,?\s+(?:$germanMarker|nein|nee)\s*,?\s*(?=\d+(?:[.,]\d+)?\s*(?:€|euro|eur|dollar|\$))""",
        RegexOption.IGNORE_CASE
    )
    internal val germanPhraseCorrection = Regex(
        """(?<!\.\s)\b(?:\d+(?:[.,:]\d+)?(?:\s*(?:€|euro|uhr|prozent|minuten|personen))?|[\p{L}-]+)\s*,?\s+(?:nein\s*,?\s*warte(?:\s+mal)?|oder\s+nee|nee\s*,?\s*warte|sorry\s*,?\s*ich\s+meine|entschuldigung\s*,?\s*ich\s+meine|ich\s+korrigiere|korrektur|ach\s+nein|ach\s+nee|äh\s+nein|äh\s+warte|besser\s+gesagt|eigentlich\s+lieber|nein\s*,?\s*doch|nee\s*,?\s*doch)\s*,?\s*(?=\S)""",
        RegexOption.IGNORE_CASE
    )
    internal val germanCommaMeanCorrection = Regex(
        """(?<![.!?]\s{0,3})\b(?:am\s+[\p{L}-]+|\d+(?:[.,:]\d+)?(?:\s*(?:€|euro|uhr|prozent|minuten))?|(?!hallo\b|hi\b|hey\b|ja\b|also\b|gut\b|okay\b|ok\b|servus\b)[\p{L}-]+)\s*,\s+(?:ich\s+meine|nein|nee)\s*,?\s*(?=\S)""",
        RegexOption.IGNORE_CASE
    )

    internal val weekdays = "monday|tuesday|wednesday|thursday|friday|saturday|sunday"
    internal val englishMarker = """(?:actually\s*,?\s*make\s+(?:that|it)|wait\s*,?\s*make\s+(?:that|it)|no\s*,?\s*make\s+(?:that|it)|let'?s\s+make\s+(?:that|it)|actually\s*,?\s*no|no\s*,?\s*wait|wait\s*,?\s*no|no\s*,?\s*sorry|sorry\s*,?\s*i\s+mean|or\s+rather)"""
    internal val englishClauseScratchCorrection = Regex(
        """(?:^|(?<=[.!?]\s))[^.!?\n]{1,140}?\s*,?\s*\bscratch\s+that\b\s*,?\s*(?=\S)""",
        RegexOption.IGNORE_CASE
    )
    internal val englishDayCorrection = Regex(
        """\b(?:$weekdays)\s*,?\s+(?:$englishMarker|i\s+mean|no)\s*,?\s*(?=(?:$weekdays)\b)""",
        RegexOption.IGNORE_CASE
    )
    internal val englishPrepPairCorrection = Regex(
        """(?<![.!?]\s{0,3})\b(?:to|with|for|at|on|in|by|from)\s+(?:\d+(?::\d{2})?(?:\s*(?:am|pm|a\.m\.|p\.m\.))?|\d+(?:[.,]\d+)?(?:\s*(?:dollars|euros|percent|minutes|people))?|[\p{L}-]+)\s*,?\s+(?:$englishMarker|i\s+mean|no)\s*,?\s*(?=(?:to|with|for|at|on|in|by|from)\s+\S)""",
        RegexOption.IGNORE_CASE
    )
    internal val englishGeneralCorrection = Regex(
        """\b(?:\d{1,2}(?::\d{2})?(?:\s*(?:am|pm|a\.m\.|p\.m\.))?|\d+(?:[.,]\d+)?(?:\s*(?:dollars|euros|percent|minutes))?|[\p{L}-]+)\s*,?\s+(?:$englishMarker|wait\s*,?\s*no|scratch\s+that)\s*,?\s*(?=\S)""",
        RegexOption.IGNORE_CASE
    )

    internal val romanceAndOtherSelfCorrections: Map<String, Regex> = mapOf(
        "fr" to Regex("""\b[\p{L}\d-]+\s*,\s*(?:non|pardon|en\s+fait|je\s+veux\s+dire)\s*,?\s*(?=\S)""", RegexOption.IGNORE_CASE),
        "es" to Regex("""\b[\p{L}\d-]+\s*,\s*(?:no|perdón|perdon|mejor\s+dicho|quiero\s+decir)\s*,?\s*(?=\S)""", RegexOption.IGNORE_CASE),
        "it" to Regex("""\b[\p{L}\d-]+\s*,\s*(?:no|scusa|anzi|cioè|cioe|voglio\s+dire)\s*,?\s*(?=\S)""", RegexOption.IGNORE_CASE),
        "pt" to Regex("""\b[\p{L}\d-]+\s*,\s*(?:não|nao|desculpa|quer\s+dizer|aliás|alias)\s*,?\s*(?=\S)""", RegexOption.IGNORE_CASE),
        "nl" to Regex("""\b[\p{L}\d-]+\s*,\s*(?:nee|sorry|ik\s+bedoel|eigenlijk)\s*,?\s*(?=\S)""", RegexOption.IGNORE_CASE),
        "pl" to Regex("""\b[\p{L}\d-]+\s*,\s*(?:nie|przepraszam|to\s+znaczy|właściwie)\s*,?\s*(?=\S)""", RegexOption.IGNORE_CASE),
        "tr" to Regex("""\b[\p{L}\d-]+\s*,\s*(?:hayır|hayir|pardon|yani|daha\s+doğrusu)\s*,?\s*(?=\S)""", RegexOption.IGNORE_CASE)
    )

    internal val intentionalRepeatedWords = setOf(
        "sehr", "ganz", "ja", "so", "ha", "haha", "na", "nein", "die", "der",
        "very", "really", "bye", "no", "so", "ha", "oh", "that", "had"
    )
    internal val midSentenceGrammaticalRepeats = setOf("das")
    internal val prefixStutterRegex = Regex("""(?<=\s|^)\p{L}{1,3}-\s+(?=\p{L}{2,})""")
    internal val repeatedPhraseStutterRegex = Regex(
        """\b(\p{L}+(?:\s+\p{L}+){1,2})(?:,\s*|\s+)\1(?=\s|[,!?.]|$)""",
        RegexOption.IGNORE_CASE
    )
    internal val commaDuplicateWord = Regex("""\b(\p{L}+),\s+\1(?=\s|[,!?.]|$)""", RegexOption.IGNORE_CASE)
    internal val consecutiveDuplicateWord = Regex("""\b(\p{L}+)[ \t]+\1(?=\s|[,!?.]|$)""", RegexOption.IGNORE_CASE)

    internal val questionStartersByLang = mapOf(
        "de" to setOf(
            "wer", "wie", "was", "warum", "wieso", "weshalb", "wann", "wo", "wohin",
            "woher", "welche", "welcher", "welches", "kannst", "können", "hast", "haben",
            "bist", "seid", "ist", "sind", "darf", "soll", "willst", "möchtest"
        ),
        "en" to setOf(
            "who", "what", "where", "when", "why", "how", "which", "can", "could",
            "would", "should", "do", "does", "did", "is", "are", "am", "have", "has", "will"
        ),
        "fr" to setOf("qui", "quoi", "où", "quand", "pourquoi", "comment", "quel", "quelle", "est-ce", "peux", "pouvez"),
        "es" to setOf("quién", "qué", "dónde", "cuándo", "por qué", "cómo", "cuál", "puedes"),
        "it" to setOf("chi", "cosa", "dove", "quando", "perché", "come", "quale", "puoi"),
        "pt" to setOf("quem", "que", "onde", "quando", "por que", "como", "qual", "pode"),
        "nl" to setOf("wie", "wat", "waar", "wanneer", "waarom", "hoe", "welke", "kun"),
        "pl" to setOf("kto", "co", "gdzie", "kiedy", "dlaczego", "jak", "czy", "możesz"),
        "tr" to setOf("kim", "ne", "nerede", "ne zaman", "neden", "nasıl", "hangi")
    )

    internal val germanTagQuestions = Regex(""",\s*(?:oder|nicht wahr|gell|stimmt's|stimmt es|ne)$""", RegexOption.IGNORE_CASE)
    internal val englishTagQuestions = Regex(""",\s*(?:right|isn't it|aren't you|don't you|won't you|okay)$""", RegexOption.IGNORE_CASE)

    internal val germanSubordinateConj = Regex(
        """(?<=\p{L})\s+(?=(?:weil|obwohl|damit|sodass|sobald|falls|nachdem|bevor|während|dass|ob)\b)""",
        RegexOption.IGNORE_CASE
    )
    internal val germanPrepWaehrendFollow = Regex(
        """^während\s+(?:der|des|dem|den|einer|eines|einem|meiner|meines|deiner|seiner|ihrer|unserer|dieser|dieses|diesem|jeder|allen|aller)\b""",
        RegexOption.IGNORE_CASE
    )
    internal val germanPronominalDamitFollow = Regex(
        """^damit\s+(?:bin|bist|ist|sind|war|waren|wird|werden|habe|hast|hat|haben|kann|kannst|können|einverstanden|zufrieden|fertig|gemeint|verbunden|schluss)\b""",
        RegexOption.IGNORE_CASE
    )
    internal val germanCommaExcludePrev = setOf(
        "und", "oder", "aber", "als", "wie", "denn", "sondern", "außer", "nur",
        "auch", "genau", "gerade", "schon", "erst", "sehr", "so", "deshalb", "darum"
    )
    internal val greetingPrefixRegex = Regex(
        """^(hallo|hi|hey|guten tag|guten morgen|guten abend|liebe grüße|viele grüße|beste grüße|mit freundlichen grüßen|hello|dear)\b""",
        RegexOption.IGNORE_CASE
    )

    internal val germanOrdinalFirst = Regex("""\berstens\b""", RegexOption.IGNORE_CASE)
    internal val germanOrdinalSecond = Regex("""\bzweitens\b""", RegexOption.IGNORE_CASE)
    internal val germanOrdinalSplit = Regex(
        """\s*,?\s*(?:und\s+)?\b(erstens|zweitens|drittens|viertens|fünftens|sechstens|siebtens|achtens)\b[:,]?\s*""",
        RegexOption.IGNORE_CASE
    )

    internal val englishOrdinalPair = Regex("""(?:^|[.,:]\s*)\bfirst(?:ly)?[,:]\s+.+\bsecond(?:ly)?\b""", RegexOption.IGNORE_CASE)
    internal val englishOrdinalTriple = Regex("""\bfirst(?:ly)?\b.+\bsecond(?:ly)?\b.+\bthird(?:ly)?\b""", RegexOption.IGNORE_CASE)
    internal val englishOrdinalSplit = Regex(
        """\s*,?\s*(?:and\s+)?\b(firstly|first|secondly|second|thirdly|third|fourthly|fourth|fifthly|fifth|sixthly|sixth)\b[:,]?\s*""",
        RegexOption.IGNORE_CASE
    )

    // Automatic bullet-point detection patterns
    internal val trailingBulletSuffixRegex = Regex(
        """\s*,?\s*\b(?:als stichpunkte|als liste|als aufzählung|as bullet points|as a bullet list|as a list|as bullets)\b[.!?]*$""",
        RegexOption.IGNORE_CASE
    )
    internal val spokenNumberedPointRegex = Regex(
        """\b(?:punkt|nummer|point|number|item)\s+(?:[1-9]|eins|zwei|drei|vier|fünf|sechs|sieben|acht|one|two|three|four|five|six)\b[:,]?\s*""",
        RegexOption.IGNORE_CASE
    )
    internal val explicitColonListHeaderRegex = Regex(
        """^([^:\n]{2,50}):\s+(.+)$"""
    )
    internal val spokenListLeadInRegex = Regex(
        """^((?:einkaufsliste|aufgabenliste|aufgaben|to-?dos?|checkliste|packliste|zutaten|tagesordnung|agenda|stichpunkte|notizen|ideen|folgende punkte|shopping list|grocery list|groceries|task list|tasks|checklist|packing list|ingredients|action items|key points)(?:\s+(?:für|fuer|for)\s+[\p{L}\d-]+(?:\s+[\p{L}\d-]+)?)?)(?:[:,]|\s+)(.+)$""",
        RegexOption.IGNORE_CASE
    )
    internal val listItemSplitRegex = Regex(
        """\s*(?:;|(?<!\d),(?!\d)(?:\s*(?:und|sowie|and)\b)?|\s+(?:und|sowie|and)\s+)\s*""",
        RegexOption.IGNORE_CASE
    )

    // Smart clock time with minutes ("14 uhr 30" -> "14:30 Uhr"), time ranges, currency cents, percent & spoken email
    internal val germanTimeWithMinutesRegex = Regex(
        """\b([01]?\d|2[0-3])\s+uhr\s+([0-5]\d)\b""",
        RegexOption.IGNORE_CASE
    )
    internal val germanTimeRangeRegex = Regex(
        """\b([01]?\d|2[0-3])(?:\s+uhr)?\s+bis\s+([01]?\d|2[0-3])\s+uhr\b""",
        RegexOption.IGNORE_CASE
    )
    internal val germanEuroWithCentsRegex = Regex(
        """\b(\d+(?:\.\d{3})*)\s+euro\s+(\d{2})(?:\s+cent)?\b""",
        RegexOption.IGNORE_CASE
    )
    internal val germanPercentRegex = Regex(
        """\b(\d+(?:,\d+)?)\s+prozent\b""",
        RegexOption.IGNORE_CASE
    )
    internal val englishCompactClockTimeRegex = Regex(
        """\b(before|at|by|around|after|until|til)\s+([1-9]|1[0-2])([1-5][0-9]|0[5-9])\b""",
        RegexOption.IGNORE_CASE
    )
    internal val englishPercentRegex = Regex(
        """\b(\d+(?:\.\d+)?)\s+percent\b""",
        RegexOption.IGNORE_CASE
    )
    internal val spokenEmailRegex = Regex(
        """\b([a-z0-9._+-]{2,}(?:\s+(?:punkt|dot)\s+[a-z0-9._+-]+)*)\s+(?:at|@)\s+([a-z0-9-]+(?:\s+(?:punkt|dot)\s+[a-z0-9-]+)*)\s+(?:punkt|dot)\s+(de|com|org|net|io|ch|at|eu|ai|dev)\b""",
        RegexOption.IGNORE_CASE
    )

    internal val wordTokenRegex = Regex("""\p{L}+(['-]\p{L}+)?""")
    internal val nonWhitespaceRegex = Regex("""\S+""")
    internal val multiSpacesRegex = Regex("""[ \t]+""")
    internal val whitespaceSplitRegex = Regex("""\s+""")
    internal val emailDotRegex = Regex("""\s+(?:punkt|dot)\s+""")
    internal val spaceBeforePunctRegex = Regex(""" *([.,!?:;])""")
    internal val spacesAroundNewlineRegex = Regex(""" *\n+ *""")
    internal val listLineEndRegex = Regex("""^(?:•|\d+\.)\s.*""")

    internal val germanPunctNounDeterminers = setOf(
        "ein", "einen", "einem", "einer", "kein", "keinen", "keinem",
        "der", "die", "das", "den", "dem", "des",
        "dieses", "dieser", "diesen", "diesem",
        "welches", "welcher", "jedes", "jeder", "ohne", "mit", "als"
    )
    internal val germanArticleGuardedPunctRegex = Regex(
        """\b(fragezeichen|ausrufezeichen|doppelpunkt|semikolon|komma)\b""",
        RegexOption.IGNORE_CASE
    )
    internal val germanSpokenPunktRegex = Regex(
        """(?:,\s*\bpunkt\b|(?<!\b(?:guter|guten|gute|ein|einen|einem|einer|kein|keinen|keinem|der|die|das|den|dem|des|dieser|diesen|diesem|jeder|jeden|wichtiger|wichtigen|letzter|erster|zweiter|dritter|weiterer|zusätzlicher|kritischer|wesentlicher|zentraler|schwacher|starker|schöner|toller|interessanter|wunder|toter|auf|am|zum|vom|im|als)\s)\bpunkt\b(?=\s*(?:$|\n))(?!\s+(?:\d+|eins|zwei|drei|vier|fünf|sechs|sieben|acht|neun|zehn)\b))""",
        RegexOption.IGNORE_CASE
    )

    internal val spokenPunctByLang: Map<String, List<Pair<Regex, String>>> = mapOf(
        "de" to listOf(
            Regex("""\bneuer absatz\b""", RegexOption.IGNORE_CASE) to "\n\n",
            Regex("""\bneue zeile\b""", RegexOption.IGNORE_CASE) to "\n",
            Regex("""\b(?:stichpunkt|aufzählungspunkt|spiegelstrich|nächster punkt)\b\s*""", RegexOption.IGNORE_CASE) to "\n• ",
            Regex("""\bgedankenstrich\b""", RegexOption.IGNORE_CASE) to " – ",
            Regex("""\bbindestrich\b""", RegexOption.IGNORE_CASE) to "-",
            Regex("""\bschrägstrich\b""", RegexOption.IGNORE_CASE) to "/",
            Regex("""\bat zeichen\b""", RegexOption.IGNORE_CASE) to "@",
            Regex("""\banführungszeichen\b""", RegexOption.IGNORE_CASE) to "\"",
            Regex("""\bklammer auf\b""", RegexOption.IGNORE_CASE) to "(",
            Regex("""\bklammer zu\b""", RegexOption.IGNORE_CASE) to ")",
            Regex("""\blächelndes emoji\b""", RegexOption.IGNORE_CASE) to "😊",
            Regex("""\blachendes emoji\b""", RegexOption.IGNORE_CASE) to "😂",
            Regex("""\bzwinkerndes emoji\b""", RegexOption.IGNORE_CASE) to "😉",
            Regex("""\bherz emoji\b""", RegexOption.IGNORE_CASE) to "❤️",
            Regex("""\bfeuer emoji\b""", RegexOption.IGNORE_CASE) to "🔥",
            Regex("""\bfeier emoji\b""", RegexOption.IGNORE_CASE) to "🎉",
            Regex("""\bhäkchen emoji\b""", RegexOption.IGNORE_CASE) to "✅",
            Regex("""\bdaumen hoch emoji\b""", RegexOption.IGNORE_CASE) to "👍",
            Regex("""\brakete emoji\b""", RegexOption.IGNORE_CASE) to "🚀",
            Regex("""\bstern emoji\b""", RegexOption.IGNORE_CASE) to "⭐",
            Regex("""\bdanke emoji\b""", RegexOption.IGNORE_CASE) to "🙏"
        ),
        "fr" to listOf(
            Regex("""\bnouveau paragraphe\b""", RegexOption.IGNORE_CASE) to "\n\n",
            Regex("""\bnouvelle ligne\b""", RegexOption.IGNORE_CASE) to "\n",
            Regex("""\bpoint d'interrogation\b""", RegexOption.IGNORE_CASE) to "?",
            Regex("""\bpoint d'exclamation\b""", RegexOption.IGNORE_CASE) to "!",
            Regex("""\bvirgule\b""", RegexOption.IGNORE_CASE) to ",",
            Regex("""(?:,\s*\bpoint\b|\bpoint final\b)""", RegexOption.IGNORE_CASE) to "."
        ),
        "es" to listOf(
            Regex("""\bnuevo párrafo\b""", RegexOption.IGNORE_CASE) to "\n\n",
            Regex("""\bnueva línea\b""", RegexOption.IGNORE_CASE) to "\n",
            Regex("""\bsigno de interrogación\b""", RegexOption.IGNORE_CASE) to "?",
            Regex("""\bsigno de exclamación\b""", RegexOption.IGNORE_CASE) to "!",
            Regex("""\bcoma\b""", RegexOption.IGNORE_CASE) to ",",
            Regex("""(?:,\s*\bpunto\b|\bpunto final\b)""", RegexOption.IGNORE_CASE) to "."
        ),
        "it" to listOf(
            Regex("""\bnuovo paragrafo\b""", RegexOption.IGNORE_CASE) to "\n\n",
            Regex("""\bnuova riga\b""", RegexOption.IGNORE_CASE) to "\n",
            Regex("""\bpunto interrogativo\b""", RegexOption.IGNORE_CASE) to "?",
            Regex("""\bpunto esclamativo\b""", RegexOption.IGNORE_CASE) to "!",
            Regex("""\bvirgola\b""", RegexOption.IGNORE_CASE) to ",",
            Regex("""(?:,\s*\bpunto\b|\bpunto fermo\b)""", RegexOption.IGNORE_CASE) to "."
        ),
        "pt" to listOf(
            Regex("""\bnovo parágrafo\b""", RegexOption.IGNORE_CASE) to "\n\n",
            Regex("""\bnova linha\b""", RegexOption.IGNORE_CASE) to "\n",
            Regex("""\bponto de interrogação\b""", RegexOption.IGNORE_CASE) to "?",
            Regex("""\bponto de exclamação\b""", RegexOption.IGNORE_CASE) to "!",
            Regex("""\bvírgula\b""", RegexOption.IGNORE_CASE) to ",",
            Regex("""(?:,\s*\bponto\b|\bponto final\b)""", RegexOption.IGNORE_CASE) to "."
        ),
        "nl" to listOf(
            Regex("""\bnieuwe alinea\b""", RegexOption.IGNORE_CASE) to "\n\n",
            Regex("""\bnieuwe regel\b""", RegexOption.IGNORE_CASE) to "\n",
            Regex("""\bvraagteken\b""", RegexOption.IGNORE_CASE) to "?",
            Regex("""\buitroepteken\b""", RegexOption.IGNORE_CASE) to "!",
            Regex("""\bkomma\b""", RegexOption.IGNORE_CASE) to ",",
            Regex("""(?:,\s*\bpunt\b|\bpunt\b(?=\s*$))""", RegexOption.IGNORE_CASE) to "."
        ),
        "pl" to listOf(
            Regex("""\bnowy akapit\b""", RegexOption.IGNORE_CASE) to "\n\n",
            Regex("""\bnowa linia\b""", RegexOption.IGNORE_CASE) to "\n",
            Regex("""\bznak zapytania\b""", RegexOption.IGNORE_CASE) to "?",
            Regex("""\bwykrzyknik\b""", RegexOption.IGNORE_CASE) to "!",
            Regex("""\bprzecinek\b""", RegexOption.IGNORE_CASE) to ",",
            Regex("""(?:,\s*\bkropka\b|\bkropka\b(?=\s*$))""", RegexOption.IGNORE_CASE) to "."
        ),
        "tr" to listOf(
            Regex("""\byeni paragraf\b""", RegexOption.IGNORE_CASE) to "\n\n",
            Regex("""\byeni satır\b""", RegexOption.IGNORE_CASE) to "\n",
            Regex("""\bsoru işareti\b""", RegexOption.IGNORE_CASE) to "?",
            Regex("""\bünlem işareti\b""", RegexOption.IGNORE_CASE) to "!",
            Regex("""\bvirgül\b""", RegexOption.IGNORE_CASE) to ",",
            Regex("""(?:,\s*\bnokta\b|\bnokta\b(?=\s*$))""", RegexOption.IGNORE_CASE) to "."
        ),
        "en" to listOf(
            Regex("""\bnew paragraph\b""", RegexOption.IGNORE_CASE) to "\n\n",
            Regex("""\bnew line\b""", RegexOption.IGNORE_CASE) to "\n",
            Regex("""\b(?:bullet point|next point)\b\s*""", RegexOption.IGNORE_CASE) to "\n• ",
            Regex("""\bquestion mark\b""", RegexOption.IGNORE_CASE) to "?",
            Regex("""\bexclamation mark\b""", RegexOption.IGNORE_CASE) to "!",
            Regex("""\bexclamation point\b""", RegexOption.IGNORE_CASE) to "!",
            Regex("""\bfull stop\b""", RegexOption.IGNORE_CASE) to ".",
            Regex("""(?:,\s*\bcolon\b)""", RegexOption.IGNORE_CASE) to ":",
            Regex("""\bsemicolon\b""", RegexOption.IGNORE_CASE) to ";",
            Regex("""\bcomma\b""", RegexOption.IGNORE_CASE) to ",",
            Regex(
                """(?:,\s*\bperiod\b|(?<!\b(?:this|that|a|an|the|my|your|our|their|some|any|one|same|each|every|long|short|brief|entire|whole|certain|given|current|next|last|first|second|third|grace|trial|waiting|probation|time|pay|school|class)\s)\bperiod\b(?=\s*(?:$|\n)))""",
                RegexOption.IGNORE_CASE
            ) to ".",
            Regex("""(?:,\s*\bdash\b)""", RegexOption.IGNORE_CASE) to " – ",
            Regex("""\bhyphen\b""", RegexOption.IGNORE_CASE) to "-",
            Regex("""(?:,\s*\bslash\b|\bforward slash\b)""", RegexOption.IGNORE_CASE) to "/",
            Regex("""\bat sign\b""", RegexOption.IGNORE_CASE) to "@",
            Regex("""\bopen parenthesis\b""", RegexOption.IGNORE_CASE) to "(",
            Regex("""\bclose parenthesis\b""", RegexOption.IGNORE_CASE) to ")",
            Regex("""\bsmiling emoji\b""", RegexOption.IGNORE_CASE) to "😊",
            Regex("""\blaughing emoji\b""", RegexOption.IGNORE_CASE) to "😂",
            Regex("""\bheart emoji\b""", RegexOption.IGNORE_CASE) to "❤️",
            Regex("""\bfire emoji\b""", RegexOption.IGNORE_CASE) to "🔥",
            Regex("""\bparty emoji\b""", RegexOption.IGNORE_CASE) to "🎉",
            Regex("""\bcheck emoji\b""", RegexOption.IGNORE_CASE) to "✅",
            Regex("""\bthumbs up emoji\b""", RegexOption.IGNORE_CASE) to "👍",
            Regex("""\brocket emoji\b""", RegexOption.IGNORE_CASE) to "🚀",
            Regex("""\bstar emoji\b""", RegexOption.IGNORE_CASE) to "⭐",
            Regex("""\bpray emoji\b""", RegexOption.IGNORE_CASE) to "🙏"
        )
    )

    // Safe English multi-word punctuation cues usable during multilingual DE+EN speech without colliding with normal words.
    internal val bilingualSafeEnglishPunct: List<Pair<Regex, String>> = listOf(
        Regex("""\bnew paragraph\b""", RegexOption.IGNORE_CASE) to "\n\n",
        Regex("""\bnew line\b""", RegexOption.IGNORE_CASE) to "\n",
        Regex("""\b(?:bullet point|next point)\b\s*""", RegexOption.IGNORE_CASE) to "\n• ",
        Regex("""\bquestion mark\b""", RegexOption.IGNORE_CASE) to "?",
        Regex("""\bexclamation (?:mark|point)\b""", RegexOption.IGNORE_CASE) to "!"
    )
}
