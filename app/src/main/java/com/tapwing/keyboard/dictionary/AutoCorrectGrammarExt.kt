// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales

private val dupWordRegex = Regex("""\b(\p{L}{2,})\s+\1$""", RegexOption.IGNORE_CASE)
private val missingSentenceCapRegex = Regex("""([.!?]\s+)(\p{Ll}\p{L}*)$""")
private val spaceBeforePunctRegex = Regex("""(\p{L}+)\s+([,.!?])$""")
private val missingSpaceAfterCommaRegex = Regex("""(\p{L}{2,}),(\p{L}{2,})$""")
private val germanDassPronounRegex = Regex("""(,\s+)das(\s+(?:ich|du|er|sie|es|wir|ihr|man|nicht|alles))\s*$""", RegexOption.IGNORE_CASE)
private val germanVerbDasRegex = Regex("""\b(glaube|hoffe|denke|weiß|weiss|finde|schade|gut|toll|super)\s+das\s*$""", RegexOption.IGNORE_CASE)
private val englishArticleRegex = Regex("""\b(a|an)\s+(\p{L}{2,})\s*$""", RegexOption.IGNORE_CASE)
private val trailingBigramThreeRegex = Regex("""(?<![\p{L}'’-])(\p{L}[\p{L}'’-]*)[ \t]+(\p{L}[\p{L}'’-]*)[ \t]+(\p{L}[\p{L}'’-]*)[ \t]*$""")
private val trailingBigramTwoRegex = Regex("""(?<![\p{L}'’-])(\p{L}[\p{L}'’-]*)[ \t]+(\p{L}[\p{L}'’-]*)[ \t]*$""")

private val ENGLISH_AN_EXCEPTIONS = setOf("hour", "hours", "honest", "honor", "honour", "heir", "herb")
private val ENGLISH_A_EXCEPTIONS = setOf(
    "university", "user", "users", "unique", "unit", "units", "united", "uniform",
    "universal", "use", "useful", "useless", "usual", "euro", "europe", "european", "one", "once"
)

private val verificationLabel = Regex(
    """(?<![\p{L}\d])(?:bestätigungs-?code|verifizierungs-?code|sicherheits-?code|einmal-?(?:code|passwort)|anmelde-?code|prüf-?code|tan|otp|2fa|mfa|totp|pin|(?:dein|your)\s+code\s+(?:ist|is)|(?:verification|security|authentication|sign[- ]in|login|one[- ]time)\s+(?:code|password|pin)|passcode|2fa code|code de (?:vérification|confirmation|sécurité|connexion)|code à usage unique|código de (?:verificación|confirmación|seguridad|acceso|inicio)|codice di (?:verifica|conferma|sicurezza|accesso)|código de (?:verificação|confirmação|segurança|acesso)|verificatiecode|bevestigingscode|beveiligingscode|eenmalige code|kod (?:weryfikacyjny|potwierdzający|bezpieczeństwa|jednorazowy)|doğrulama kodu|onay kodu|güvenlik kodu|tek kullanımlık (?:şifre|kod)|код (?:подтверждения|проверки|безопасности|доступа)|одноразовый (?:код|пароль)|код (?:підтвердження|перевірки|безпеки|доступу)|одноразовий (?:код|пароль)|رمز (?:التحقق|التأكيد|الأمان|الدخول)|كود (?:التحقق|التأكيد)|κωδικός (?:επαλήθευσης|επιβεβαίωσης|ασφαλείας|πρόσβασης))(?![\p{L}\d])""",
    RegexOption.IGNORE_CASE
)
private val verificationDigits = Regex("""(?<![\p{L}\d/@])(?:[0-9]{3}[- ][0-9]{3}|[0-9]{4}[- ][0-9]{4}|[0-9]{4,8})(?![\p{L}\d/@])""")

internal fun AutoCorrectAndGrammarRules.detectGrammarHintImpl(
    textBeforeCursor: String,
    locale: String,
    staticNgramTable: StaticNgramTable? = null
): GrammarHint? {
    if (textBeforeCursor.length < 3) return null
    val base = KeyboardLocales.baseLang(locale)
    val window = if (textBeforeCursor.length > 64) textBeforeCursor.substring(textBeforeCursor.length - 64) else textBeforeCursor

    val dupMatch = dupWordRegex.find(window)
    if (dupMatch != null) {
        val word = dupMatch.groupValues[1]
        return GrammarHint(
            description = if (base == "de") "Doppeltes Wort entfernen" else "Remove duplicate word",
            replaceCharCount = dupMatch.value.length,
            replacement = word
        )
    }

    val capMatch = missingSentenceCapRegex.find(window)
    if (capMatch != null) {
        val sep = capMatch.groupValues[1]
        val word = capMatch.groupValues[2]
        if (word.length >= 2 && CandidateRanker.isAtSentenceStart(window, word)) {
            val fixed = word.replaceFirstChar { it.uppercaseChar() }
            return GrammarHint(
                description = if (base == "de") "Satzanfang groß" else "Capitalize sentence start",
                replaceCharCount = capMatch.value.length,
                replacement = "$sep$fixed"
            )
        }
    }

    val spacePunctMatch = spaceBeforePunctRegex.find(window)
    if (spacePunctMatch != null) {
        val word = spacePunctMatch.groupValues[1]
        val punct = spacePunctMatch.groupValues[2]
        return GrammarHint(
            description = if (base == "de") "Leerzeichen vor Satzzeichen" else "Fix spacing",
            replaceCharCount = spacePunctMatch.value.length,
            replacement = "$word$punct"
        )
    }

    val commaSpaceMatch = missingSpaceAfterCommaRegex.find(window)
    if (commaSpaceMatch != null) {
        val left = commaSpaceMatch.groupValues[1]
        val right = commaSpaceMatch.groupValues[2]
        return GrammarHint(
            description = if (base == "de") "Leerzeichen nach Komma" else "Add space after comma",
            replaceCharCount = commaSpaceMatch.value.length,
            replacement = "$left, $right"
        )
    }

    if (base == "de") {
        val dassPronoun = germanDassPronounRegex.find(window)
        if (dassPronoun != null) {
            return GrammarHint(
                description = "„dass“ statt „das“",
                replaceCharCount = dassPronoun.value.length,
                replacement = "${dassPronoun.groupValues[1]}dass${dassPronoun.groupValues[2]}"
            )
        }
        val verbDas = germanVerbDasRegex.find(window)
        if (verbDas != null) {
            return GrammarHint(
                description = "„, dass“",
                replaceCharCount = verbDas.value.length,
                replacement = "${verbDas.groupValues[1]}, dass"
            )
        }
    }

    if (base == "en") {
        val artMatch = englishArticleRegex.find(window)
        if (artMatch != null) {
            val art = artMatch.groupValues[1]
            val nextW = artMatch.groupValues[2]
            val nextLower = nextW.lowercase()
            val needsAn = (nextLower[0] in "aeiou" && nextLower !in ENGLISH_A_EXCEPTIONS) ||
                nextLower in ENGLISH_AN_EXCEPTIONS
            val artLower = art.lowercase()
            if (artLower == "a" && needsAn) {
                val fixedArt = if (art[0].isUpperCase()) "An" else "an"
                return GrammarHint(
                    description = "Use 'an'",
                    replaceCharCount = artMatch.value.length,
                    replacement = "$fixedArt $nextW"
                )
            } else if (artLower == "an" && !needsAn) {
                val fixedArt = if (art[0].isUpperCase()) "A" else "a"
                return GrammarHint(
                    description = "Use 'a'",
                    replaceCharCount = artMatch.value.length,
                    replacement = "$fixedArt $nextW"
                )
            }
        }
    }

    if (staticNgramTable != null &&
        !staticNgramTable.isEmpty &&
        KeyboardLocales.baseLang(staticNgramTable.langCode) == base
    ) {
        detectRealWordBigramHint(window, base, staticNgramTable)?.let { return it }
    }

    if (base == "de") {
        GermanOrthographyRules.detectGermanGrammarHint(window)?.let { return it }
    }

    return null
}

internal fun AutoCorrectAndGrammarRules.detectRealWordBigramHint(
    window: String,
    base: String,
    staticNgramTable: StaticNgramTable
): GrammarHint? {
    fun buildHint(group: MatchGroup, replacementWord: String): GrammarHint {
        val cased = CandidateRanker.preserveLeadingCase(group.value, replacementWord)
        val suffix = window.substring(group.range.last + 1)
        return GrammarHint(
            description = if (base == "de") {
                "„${cased.lowercase()}“ statt „${group.value.lowercase()}“"
            } else {
                "Use '$cased'"
            },
            replaceCharCount = window.length - group.range.first,
            replacement = cased + suffix
        )
    }

    val threeMatch = trailingBigramThreeRegex.find(window)
    if (threeMatch != null) {
        val prev = threeMatch.groups[1]
        val middle = threeMatch.groups[2]
        val next = threeMatch.groups[3]
        if (prev != null && middle != null && next != null) {
            val fixed = CandidateRanker.resolveRealWordConfusion(
                word = middle.value,
                locale = base,
                staticNgramTable = staticNgramTable,
                previousWord = prev.value,
                nextWord = next.value
            )
            if (fixed != null) {
                return buildHint(middle, fixed)
            }
        }
    }

    val twoMatch = trailingBigramTwoRegex.find(window)
    if (twoMatch != null) {
        val first = twoMatch.groups[1]
        val second = twoMatch.groups[2]
        if (first != null && second != null) {
            val fixedSecond = CandidateRanker.resolveRealWordConfusion(
                word = second.value,
                locale = base,
                staticNgramTable = staticNgramTable,
                previousWord = first.value,
                nextWord = null
            )
            if (fixedSecond != null) {
                return buildHint(second, fixedSecond)
            }
            val fixedFirst = CandidateRanker.resolveRealWordConfusion(
                word = first.value,
                locale = base,
                staticNgramTable = staticNgramTable,
                previousWord = null,
                nextWord = second.value
            )
            if (fixedFirst != null) {
                return buildHint(first, fixedFirst)
            }
        }
    }

    return null
}

internal fun AutoCorrectAndGrammarRules.extractOtpFromClipboardImpl(clipText: String): String? {
    val clean = clipText.trim()
    if (clean.length !in 4..500) return null
    // Require 6..8 digits for unlabeled standalone strings so years ("2026") and
    // 5-digit postal codes ("10115") are not falsely masked/auto-cleared as OTPs.
    if (verificationDigits.matches(clean)) {
        val digits = clean.filter(Char::isDigit)
        if (digits.length >= 6) return digits
    }
    val labels = verificationLabel.findAll(clean).toList()
    if (labels.isEmpty()) return null
    val candidates = verificationDigits.findAll(clean).mapNotNull { digits ->
        val distance = labels.minOf { label ->
            when {
                digits.range.first > label.range.last -> digits.range.first - label.range.last
                digits.range.last < label.range.first -> label.range.first - digits.range.last
                else -> Int.MAX_VALUE
            }
        }
        if (distance <= 32) digits.value.filter(Char::isDigit) to distance else null
    }.sortedBy { it.second }.toList()
    val first = candidates.firstOrNull() ?: return null
    return first.first.takeUnless {
        candidates.getOrNull(1)?.let { other -> other.second == first.second && other.first != first.first } == true
    }
}
