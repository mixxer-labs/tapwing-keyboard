// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.data.DialectProfile
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.BavarianVocabulary
import com.tapwing.keyboard.stt.AppStyleProfile

sealed interface VoiceCommandResult {
    data class Text(val cleanedText: String) : VoiceCommandResult
    data class RewriteAction(val action: WritingAction) : VoiceCommandResult
    data class ReplaceText(val target: String, val replacement: String) : VoiceCommandResult
    data class AppendEmojis(
        val emojis: String,
        val isContextual: Boolean = false,
        val count: Int = 1
    ) : VoiceCommandResult
    data class Plan(val plan: VoicePlan) : VoiceCommandResult
    data object DeleteLastWord : VoiceCommandResult
    data object DeleteLastSentence : VoiceCommandResult
    data object ClearAll : VoiceCommandResult
    data object UndoLast : VoiceCommandResult
    data object SelectAll : VoiceCommandResult
    data object CopyAll : VoiceCommandResult
    data object PasteClipboard : VoiceCommandResult
    data object SendAction : VoiceCommandResult
}

/**
 * Multilingual natural voice dictation cleanup engine (Rambler-grade + Gboard-beating):
 * - strips hesitation fillers and prefix/word stutters (with safe bilingual DE+EN code-switching),
 * - applies mid-sentence & clause-level self-corrections in primary and secondary languages,
 * - automatically detects spoken bullet lists, checklists, numbered points & ordinal enumerations,
 * - formats spoken punctuation, times, emails & emojis, inserts German subordinate commas,
 * - applies personal dictionary casing, learned voice corrections & conservative fuzzy name matching,
 * - detects voice editing, clipboard, send, and AI rewrite commands.
 */
object NaturalVoiceCleaner {

    fun parseCommandOrClean(
        rawTranscript: String,
        locale: String,
        removeFillers: Boolean = true,
        autoPunctuate: Boolean = true,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        multilingual: Boolean = false,
        autoBulletLists: Boolean = true,
        dialectProfile: DialectProfile = DialectProfile.STANDARD,
        styleProfile: AppStyleProfile = AppStyleProfile.DEFAULT
    ): VoiceCommandResult {
        val trimmed = rawTranscript.trim()
        if (trimmed.isEmpty()) return VoiceCommandResult.Text("")
        val lower = trimmed.lowercase().trimEnd('.', '!', '?')

        when {
            lower in setOf("lösche das letzte wort", "letztes wort löschen", "delete last word", "scratch last word") -> {
                return VoiceCommandResult.DeleteLastWord
            }
            lower in setOf("lösche den letzten satz", "letzten satz löschen", "delete last sentence", "scratch that") -> {
                return VoiceCommandResult.DeleteLastSentence
            }
            lower in setOf("alles löschen", "text löschen", "clear all", "delete all") -> {
                return VoiceCommandResult.ClearAll
            }
            lower in setOf("rückgängig", "mach das rückgängig", "undo", "undo that") -> {
                return VoiceCommandResult.UndoLast
            }
            lower in setOf("alles markieren", "alles auswählen", "select all") -> {
                return VoiceCommandResult.SelectAll
            }
            lower in setOf("alles kopieren", "text kopieren", "copy all") -> {
                return VoiceCommandResult.CopyAll
            }
            lower in setOf("einfügen", "aus zwischenablage einfügen", "paste", "paste clipboard") -> {
                return VoiceCommandResult.PasteClipboard
            }
            lower in setOf("absenden", "nachricht senden", "senden", "send message", "send") -> {
                return VoiceCommandResult.SendAction
            }
            lower in setOf(
                "mach es freundlicher", "freundlicher formulieren", "mach es lockerer",
                "make it friendly", "make it casual"
            ) -> {
                return VoiceCommandResult.RewriteAction(WritingAction.CASUAL)
            }
            lower in setOf(
                "mach es professionell", "mach es professioneller", "professioneller formulieren",
                "formeller formulieren", "make it professional", "make it formal"
            ) -> {
                return VoiceCommandResult.RewriteAction(WritingAction.PROFESSIONAL)
            }
            lower in setOf("mach es kürzer", "kürzer fassen", "make it shorter", "make it concise") -> {
                return VoiceCommandResult.RewriteAction(WritingAction.CONCISE)
            }
            lower in setOf("mach es herzlicher", "wärmer formulieren", "make it warmer", "make it emotive") -> {
                return VoiceCommandResult.RewriteAction(WritingAction.EMOTIVE)
            }
            lower in setOf(
                "als stichpunkte", "als liste", "mach stichpunkte daraus", "stichpunkte erstellen",
                "make it bullet points", "turn into bullet points", "bullet points", "bullet list"
            ) -> {
                return VoiceCommandResult.RewriteAction(WritingAction.BULLET_LIST)
            }
            lower in setOf("fasse das zusammen", "zusammenfassen", "summarize", "summarize that") -> {
                return VoiceCommandResult.RewriteAction(WritingAction.SUMMARIZE)
            }
            lower in setOf("formuliere das um", "umformulieren", "rephrase", "rephrase that") -> {
                return VoiceCommandResult.RewriteAction(WritingAction.REPHRASE)
            }
            lower in setOf("korrigiere das", "korrigieren", "proofread", "fix grammar") -> {
                return VoiceCommandResult.RewriteAction(WritingAction.PROOFREAD)
            }
            lower in setOf("übersetze das", "auf englisch übersetzen", "translate that", "translate to english") -> {
                return VoiceCommandResult.RewriteAction(WritingAction.TRANSLATE)
            }
        }

        when (val editCmd = VoiceEditCommandParser.parse(trimmed)) {
            is VoiceEditCommand.ReplaceText -> {
                return VoiceCommandResult.ReplaceText(editCmd.target, editCmd.replacement)
            }
            is VoiceEditCommand.AppendEmojis -> {
                return VoiceCommandResult.AppendEmojis(
                    emojis = editCmd.emojis,
                    isContextual = editCmd.isContextual,
                    count = editCmd.count
                )
            }
            is VoiceEditCommand.Rewrite -> {
                return VoiceCommandResult.RewriteAction(editCmd.action)
            }
            is VoiceEditCommand.Plan -> {
                return VoiceCommandResult.Plan(editCmd.plan)
            }
            null -> Unit
        }

        return VoiceCommandResult.Text(
            clean(
                rawTranscript = trimmed,
                locale = locale,
                removeFillers = removeFillers,
                autoPunctuate = autoPunctuate,
                dictionaryStore = dictionaryStore,
                multilingual = multilingual,
                autoBulletLists = autoBulletLists,
                dialectProfile = dialectProfile,
                styleProfile = styleProfile
            )
        )
    }

    private val CONCISE_HEDGE_PREFIX_DE = Regex(
        """^(?:ich wollte (?:dir |euch |ihnen )?(?:nur )?(?:mal )?(?:kurz )?(?:sagen|mitteilen|bescheid sagen),?\s*(?:dass\s+)?|eigentlich wollte ich (?:nur )?(?:kurz )?fragen,?\s*(?:ob\s+)?)""",
        RegexOption.IGNORE_CASE
    )
    private val CONCISE_HEDGE_PREFIX_EN = Regex(
        """^(?:i just wanted to (?:quickly )?(?:let you know|say|tell you|ask)\s*(?:that\s+|if\s+)?|basically,?\s*|actually,?\s*)""",
        RegexOption.IGNORE_CASE
    )

    internal fun cleanForMode(
        rawTranscript: String,
        locale: String,
        mode: VoiceDictationMode,
        fieldCategory: DictationFieldCategory = DictationFieldCategory.GENERAL,
        removeFillers: Boolean = true,
        autoPunctuate: Boolean = true,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        multilingual: Boolean = false,
        autoBulletLists: Boolean = true,
        dialectProfile: DialectProfile = DialectProfile.STANDARD,
        styleProfile: AppStyleProfile = AppStyleProfile.DEFAULT
    ): String {
        val trimmed = rawTranscript.trim()
        if (trimmed.isEmpty()) return ""
        if (mode == VoiceDictationMode.VERBATIM) return trimmed

        val suppressByStyle = styleProfile == AppStyleProfile.CODE_TECHNICAL
        val effectivePunct = autoPunctuate && !fieldCategory.suppressAutoFormatting && !suppressByStyle
        val effectiveBullets = autoBulletLists && !fieldCategory.suppressAutoFormatting && !suppressByStyle
        val cleaned = clean(
            rawTranscript = trimmed,
            locale = locale,
            removeFillers = removeFillers,
            autoPunctuate = effectivePunct,
            dictionaryStore = dictionaryStore,
            multilingual = multilingual,
            autoBulletLists = effectiveBullets,
            dialectProfile = dialectProfile,
            styleProfile = styleProfile
        )
        if (mode != VoiceDictationMode.CONCISE) return cleaned
        return condenseConciseRules(cleaned, KeyboardLocales.baseLang(locale))
    }

    internal fun condenseConciseRules(cleanedText: String, baseLang: String): String {
        var out = cleanedText.trim()
        if (out.isEmpty()) return ""
        val hadAsk = out.contains("fragen", ignoreCase = true) || out.contains("ask", ignoreCase = true)
        val afterDe = CONCISE_HEDGE_PREFIX_DE.replace(out, "")
        val afterEn = CONCISE_HEDGE_PREFIX_EN.replace(afterDe, "")
        if (afterEn.isNotBlank() && afterEn != out) {
            out = afterEn.trim()
            if (hadAsk && out.endsWith(".")) {
                out = out.dropLast(1) + "?"
            }
        }
        val cond = com.tapwing.keyboard.ai.LocalWritingAssistant.condenseOnly(
            out,
            baseLang
        )
        return cond.ifBlank { out }
    }

    fun clean(
        rawTranscript: String,
        locale: String,
        removeFillers: Boolean = true,
        autoPunctuate: Boolean = true,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        multilingual: Boolean = false,
        autoBulletLists: Boolean = true,
        dialectProfile: DialectProfile = DialectProfile.STANDARD,
        styleProfile: AppStyleProfile = AppStyleProfile.DEFAULT
    ): String {
        var text = rawTranscript.trim()
        if (text.isEmpty()) return ""
        val baseLang = KeyboardLocales.baseLang(locale)
        val isCodeStyle = styleProfile == AppStyleProfile.CODE_TECHNICAL
        val effectiveAutoPunct = autoPunctuate && !isCodeStyle
        val effectiveAutoBullets = autoBulletLists && !isCodeStyle

        text = applySelfCorrections(text, baseLang, multilingual)

        if (removeFillers) {
            text = stripFillers(text, baseLang, multilingual)
        }

        if (dialectProfile != DialectProfile.STANDARD && (baseLang == "de" || multilingual)) {
            text = BavarianVocabulary.cautiousPhoneticNormalize(text, dialectProfile)
        }

        if (multilingual) {
            text = CodeSwitchLexiconRepair.repair(text, multilingual = true)
        }

        text = formatSmartEntities(text, baseLang, multilingual)
        text = replaceSpokenPunctuation(text, baseLang, multilingual)
        text = formatSpokenOrdinalLists(text, baseLang, multilingual)
        if (effectiveAutoBullets) {
            text = formatAutomaticBulletLists(text)
        }
        text = normalizeWhitespaceAndPunctuation(text)

        if (dictionaryStore != null && text.isNotEmpty()) {
            text = applyPersonalizedDictionary(text, locale, dictionaryStore)
        }

        if (effectiveAutoPunct && text.isNotEmpty()) {
            text = insertGreetingCommas(text)
            if (baseLang == "de") {
                text = insertGermanSubordinateCommas(text)
                text = normalizeMidSentenceSubordinateCase(text)
            } else if (baseLang in OTHER_LANG_MID_SENTENCE_CONTINUATION_LOCALES) {
                text = normalizeOtherLangMidSentenceCase(text)
            }
            text = capitalizeSentences(text)
            text = ensureTerminalPunctuation(text, baseLang, multilingual)
        }

        return applyStyleProfile(text.trim(), styleProfile, baseLang)
    }

    private val EMAIL_GREETING_SPLIT = Regex(
        """^((?:hallo|liebe[rs]?|sehr\s+geehrte[rs]?|guten\s+(?:tag|morgen|abend)|hi|hey|dear)\s+[^,\n]{1,40},)\s+(\S)""",
        RegexOption.IGNORE_CASE
    )
    private val EMAIL_CLOSING_SPLIT = Regex(
        """(?<=[^\n])\s+((?:mit\s+freundlichen\s+grüßen|viele\s+grüße|beste\s+grüße|liebe\s+grüße|best\s+regards|kind\s+regards|sincerely)\b)""",
        RegexOption.IGNORE_CASE
    )
    private val NOTES_SEMICOLON_LIST = Regex(
        """^((?:aufgaben|todo|to-do|notizen|punkte|notes|tasks):)\s+(.+;.+)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
    )
    private val TRAILING_ABBREV_REGEX = Regex(
        """(?:z\.b\.|u\.a\.|bzw\.|etc\.|dr\.|prof\.|nr\.|ca\.|d\.h\.|mr\.|mrs\.|ms\.|e\.g\.|i\.e\.)$""",
        RegexOption.IGNORE_CASE
    )

    internal fun applyStyleProfile(
        text: String,
        styleProfile: AppStyleProfile,
        @Suppress("UNUSED_PARAMETER") baseLang: String = "de"
    ): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return trimmed
        return when (styleProfile) {
            AppStyleProfile.DEFAULT,
            AppStyleProfile.CODE_TECHNICAL -> trimmed
            AppStyleProfile.CASUAL_CHAT -> {
                if ('\n' in trimmed || !trimmed.endsWith(".") || trimmed.endsWith("...")) return trimmed
                val words = trimmed.split(NaturalVoiceCleanerRules.whitespaceSplitRegex)
                if (words.size > 8 || TRAILING_ABBREV_REGEX.containsMatchIn(trimmed)) return trimmed
                trimmed.dropLast(1)
            }
            AppStyleProfile.FORMAL_EMAIL -> {
                val withGreeting = EMAIL_GREETING_SPLIT.replace(trimmed) { m ->
                    "${m.groupValues[1]}\n\n${m.groupValues[2]}"
                }
                EMAIL_CLOSING_SPLIT.replace(withGreeting) { m ->
                    "\n\n${m.groupValues[1]}"
                }
            }
            AppStyleProfile.NOTES_STRUCTURED -> {
                NOTES_SEMICOLON_LIST.replace(trimmed) { m ->
                    val header = m.groupValues[1]
                    val items = m.groupValues[2].split(';')
                        .map { it.trim().trimEnd('.') }
                        .filter { it.isNotEmpty() }
                    if (items.size < 2) m.value
                    else buildString {
                        append(header)
                        for (item in items) {
                            append("\n- ")
                            append(item)
                        }
                    }
                }
            }
        }
    }

    private fun applyPersonalizedDictionary(
        input: String,
        locale: String,
        store: AdaptiveDictionaryStore
    ): String {
        return NaturalVoiceCleanerRules.wordTokenRegex.replace(input) { match ->
            val word = match.value
            val voiceFix = store.preferredVoiceCorrectionFor(word)
            if (voiceFix != null) return@replace voiceFix
            val canonical = store.canonicalMidSentenceCasingFor(word, locale)
            if (canonical != null) return@replace canonical
            store.bestFuzzyCustomMatch(word, locale) ?: word
        }
    }

    private fun applySelfCorrections(input: String, baseLang: String, multilingual: Boolean): String {
        var text = when (baseLang) {
            "de" -> applyGermanSelfCorrections(input)
            "en" -> applyEnglishSelfCorrections(input)
            else -> applyOtherLangSelfCorrections(input, baseLang)
        }
        if (multilingual) {
            if (baseLang != "en") text = applyEnglishSelfCorrections(text)
            if (baseLang != "de") text = applyGermanSelfCorrections(text)
        }
        return text
    }

    private fun applyOtherLangSelfCorrections(input: String, baseLang: String): String {
        val regex = NaturalVoiceCleanerRules.romanceAndOtherSelfCorrections[baseLang] ?: return input
        return regex.replace(input, "")
    }

    private val leadingEnFillerRegex = Regex("""^(?:um|uh),?\s+(?=[a-z']{2,})""", RegexOption.IGNORE_CASE)

    private fun applyGermanSelfCorrections(input: String): String {
        val discarded = NaturalVoiceCleanerRules.germanDiscardClause.replace(input, "")
        val simpleCorrected = NaturalVoiceCleanerRules.germanSimpleValueCorrection.replace(discarded, "")
        val clockCorrected = NaturalVoiceCleanerRules.germanClockCorrection.replace(simpleCorrected, "")
        val placeCorrected = NaturalVoiceCleanerRules.germanPlaceCorrection.replace(clockCorrected) { match ->
            if (clockCorrected.startsWith("nach ", match.range.last + 1, ignoreCase = true)) "" else "nach "
        }
        val prepCorrected = NaturalVoiceCleanerRules.germanPrepPairCorrection.replace(placeCorrected, "")
        val amountCorrected = NaturalVoiceCleanerRules.germanAmountOrShortPhraseCorrection.replace(prepCorrected, "")
        val phraseCorrected = NaturalVoiceCleanerRules.germanPhraseCorrection.replace(amountCorrected, "")
        return NaturalVoiceCleanerRules.germanCommaMeanCorrection.replace(phraseCorrected, "")
    }

    private fun applyEnglishSelfCorrections(input: String): String {
        val discarded = NaturalVoiceCleanerRules.englishDiscardClause.replace(input) { match ->
            if (NaturalVoiceCleanerRules.englishNegatedDiscardPrefix.containsMatchIn(match.groupValues[1])) match.value else ""
        }
        val scratched = NaturalVoiceCleanerRules.englishClauseScratchCorrection.replace(discarded, "")
        val dayCorrected = NaturalVoiceCleanerRules.englishDayCorrection.replace(scratched, "")
        val prepCorrected = NaturalVoiceCleanerRules.englishPrepPairCorrection.replace(dayCorrected, "")
        return NaturalVoiceCleanerRules.englishGeneralCorrection.replace(prepCorrected, "")
    }

    private fun stripFillers(input: String, baseLang: String, multilingual: Boolean): String {
        val withoutPrefixStutters = NaturalVoiceCleanerRules.prefixStutterRegex.replace(input, "")
        val preTrimmed = if (baseLang == "en") {
            leadingEnFillerRegex.replace(withoutPrefixStutters) { m ->
                val rest = withoutPrefixStutters.substring(m.range.last + 1)
                if (rest.startsWith("8") || rest.contains(" Uhr", ignoreCase = true)) m.value else ""
            }
        } else withoutPrefixStutters
        val primaryFillers = NaturalVoiceCleanerRules.fillersByLang[baseLang].orEmpty()
        val fillers = when {
            !multilingual -> primaryFillers
            baseLang == "de" -> primaryFillers + NaturalVoiceCleanerRules.bilingualSafeEnglishFillers
            baseLang == "en" -> NaturalVoiceCleanerRules.bilingualSafeEnglishFillers + NaturalVoiceCleanerRules.fillersByLang["de"].orEmpty() + setOf("ah")
            else -> primaryFillers + NaturalVoiceCleanerRules.bilingualSafeEnglishFillers
        }
        val withoutFillers = NaturalVoiceCleanerRules.nonWhitespaceRegex.replace(preTrimmed) { match ->
            if (match.value.lowercase().trim(',', '.', '!', '?', '…') in fillers) "" else match.value
        }
        val withoutCommaDups = NaturalVoiceCleanerRules.commaDuplicateWord.replace(withoutFillers) { match ->
            val word = match.groupValues[1]
            if (word.lowercase() in NaturalVoiceCleanerRules.intentionalRepeatedWords) match.value else word
        }
        val withoutPhraseStutters = NaturalVoiceCleanerRules.repeatedPhraseStutterRegex.replace(withoutCommaDups) { match ->
            val phrase = match.groupValues[1]
            val words = phrase.lowercase().split(NaturalVoiceCleanerRules.whitespaceSplitRegex)
            if (words.all { it in NaturalVoiceCleanerRules.intentionalRepeatedWords }) match.value else phrase
        }
        return NaturalVoiceCleanerRules.consecutiveDuplicateWord.replace(withoutPhraseStutters) { match ->
            val word = match.groupValues[1]
            val lower = word.lowercase()
            val atSentenceStart = isSentenceStartBefore(withoutPhraseStutters, match.range.first)
            val prevLower = precedingWordLower(withoutPhraseStutters, match.range.first)
            when {
                lower in NaturalVoiceCleanerRules.intentionalRepeatedWords -> match.value
                lower in NaturalVoiceCleanerRules.midSentenceGrammaticalRepeats && !atSentenceStart && prevLower == "dass" -> match.value
                else -> word
            }
        }
    }

    private fun isSentenceStartBefore(text: String, index: Int): Boolean {
        var i = index - 1
        while (i >= 0 && text[i].isWhitespace()) {
            if (text[i] == '\n') return true
            i--
        }
        if (i < 0) return true
        return text[i] == '.' || text[i] == '!' || text[i] == '?'
    }

    internal fun formatAutomaticBulletLists(input: String): String =
        formatAutomaticBulletListsImpl(input)
}
