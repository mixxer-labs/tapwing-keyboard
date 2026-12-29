// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.AutoCorrectStrength
import com.tapwing.keyboard.quality.TypingCorpus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Generalizable regression tests for Track B autocorrect quality, pipeline ordering,
 * compound guards, rejected-correction suppression, and local learn/forget behavior.
 */
class TrackBAutocorrectHardeningTest {

    private fun autoFix(
        word: String,
        locale: String,
        pack: LoadedDictionaryPack,
        ngram: StaticNgramTable,
        prefix: String = ""
    ): String? = SuggestionEngine.suggestionsFor(
        textBeforeCursor = "$prefix$word",
        locale = locale,
        includeEmoji = false,
        includeGrammarChips = false,
        includeMath = false,
        offlinePack = pack,
        staticNgramTable = ngram,
        autoCorrectStrength = AutoCorrectStrength.NORMAL
    ).firstOrNull { it.isCorrection }?.text

    @Test
    fun singleWordTyposAreNotFalselySplitByZeroBigramSpaceRepair() {
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")
        val enNgram = TypingCorpus.loadStaticNgramTable("en")
        val dePack = TypingCorpus.loadBundledDictionaryPack("de")
        val deNgram = TypingCorpus.loadStaticNgramTable("de")

        val enCases = mapOf(
            "happned" to "happened",
            "Nohting" to "Nothing",
            "sovle" to "solve",
            "nubmer" to "number",
            "likley" to "likely",
            "atually" to "actually"
        )
        for ((typo, expected) in enCases) {
            val got = autoFix(typo, "en", enPack, enNgram)
            assertEquals("EN typo '$typo' must fix to '$expected' instead of splitting", expected, got)
        }

        val deCases = mapOf(
            "Alkhol" to "Alkohol",
            "gaznen" to "ganzen",
            "kotsen" to "kosten",
            "Schlue" to "Schule"
        )
        for ((typo, expected) in deCases) {
            val got = autoFix(typo, "de", dePack, deNgram)
            assertEquals("DE typo '$typo' must fix to '$expected' instead of splitting", expected, got)
        }
    }

    @Test
    fun rareCapitalizedPackEntriesDoNotHijackTypoCorrection() {
        val dePack = TypingCorpus.loadBundledDictionaryPack("de")
        val deNgram = TypingCorpus.loadStaticNgramTable("de")
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")
        val enNgram = TypingCorpus.loadStaticNgramTable("en")

        assertEquals("muss", autoFix("musa", "de", dePack, deNgram)?.lowercase())
        assertFalse(
            "Rare capitalized pack entry 'Noe' must not be emitted as an autocorrection",
            SuggestionEngine.suggestionsFor(
                textBeforeCursor = "noe",
                locale = "en",
                includeEmoji = false,
                includeGrammarChips = false,
                includeMath = false,
                offlinePack = enPack,
                staticNgramTable = enNgram
            ).any { it.text == "Noe" && it.isCorrection }
        )
        assertFalse(
            "Rare capitalized pack entry 'NP' must not be emitted as an autocorrection",
            SuggestionEngine.suggestionsFor(
                textBeforeCursor = "np",
                locale = "en",
                includeEmoji = false,
                includeGrammarChips = false,
                includeMath = false,
                offlinePack = enPack,
                staticNgramTable = enNgram
            ).any { it.text == "NP" && it.isCorrection }
        )

        // High-frequency real lowercase nouns/days keep canonical casing when uncontested
        assertEquals("Fenster", autoFix("fenster", "de", dePack, deNgram, prefix = "Das "))
        assertEquals("Monday", autoFix("monday", "en", enPack, enNgram, prefix = "See you "))
    }

    @Test
    fun accidentalSpaceMergeRunsBeforeCasingOnlyCanonicalizationAndHandlesJunkShortFragments() {
        val dePack = TypingCorpus.loadBundledDictionaryPack("de")
        val deNgram = TypingCorpus.loadStaticNgramTable("de")
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")
        val enNgram = TypingCorpus.loadStaticNgramTable("en")

        val deCases = listOf(
            "ich brau che" to "brauche",
            "mit and eren" to "anderen",
            "will k ommen" to "kommen",
            "im Zim mer" to "Zimmer"
        )
        for ((input, expected) in deCases) {
            val got = SuggestionEngine.suggestionsFor(
                textBeforeCursor = input,
                locale = "de",
                includeEmoji = false,
                includeGrammarChips = false,
                includeMath = false,
                offlinePack = dePack,
                staticNgramTable = deNgram
            ).firstOrNull { it.isCorrection }?.text
            assertEquals("DE accidental space '$input' must merge to '$expected'", expected, got)
        }

        val enCases = listOf(
            "you sh ould" to "should",
            "my fing er" to "finger",
            "the effor ts" to "efforts"
        )
        for ((input, expected) in enCases) {
            val got = SuggestionEngine.suggestionsFor(
                textBeforeCursor = input,
                locale = "en",
                includeEmoji = false,
                includeGrammarChips = false,
                includeMath = false,
                offlinePack = enPack,
                staticNgramTable = enNgram
            ).firstOrNull { it.isCorrection }?.text
            assertEquals("EN accidental space '$input' must merge to '$expected'", expected, got)
        }
    }

    @Test
    fun germanThreePartCompoundGuardProtectsRealCompoundsWithoutBlockingFunctionWordSpaceErrors() {
        val dePack = TypingCorpus.loadBundledDictionaryPack("de")
        val deIndex = LanguageVocabularies.indexFor("de")

        assertTrue(
            "Valid 3-part compound 'Sprachmodelldatei' must remain protected",
            SuggestionEngine.isLikelyValidGermanCompoundOrInflection("sprachmodelldatei", deIndex, dePack, null)
        )
        assertTrue(
            "Valid 3-part compound 'Kundenserviceteam' must remain protected",
            SuggestionEngine.isLikelyValidGermanCompoundOrInflection("kundenserviceteam", deIndex, dePack, null)
        )
        // Ensure a 3-part concatenation whose tail is not a noun is NOT falsely protected as a compound.
        val syntheticPack = LoadedDictionaryPack(
            langCode = "de",
            wordFreq = mapOf("sprach" to 500, "modell" to 500, "datei" to 500, "laufen" to 500, "kommen" to 500, "gehen" to 500),
            wordsByPrefix2 = emptyMap(),
            topSwipePool = emptyList(),
            lowerToCanonical = mapOf("sprach" to "sprach", "modell" to "modell", "datei" to "Datei", "laufen" to "laufen", "kommen" to "kommen", "gehen" to "gehen")
        )
        assertFalse(
            "Non-noun 3-part concatenation must NOT be treated as a German compound",
            SuggestionEngine.isLikelyValidGermanCompoundOrInflection("laufenkommengehen", deIndex, syntheticPack, null)
        )
    }

    @Test
    fun rejectedCorrectionPersistsAcrossReloadAndIsNeverRepeatedUntilUnrejected() {
        val tmp = File.createTempFile("tapwing_reject_", ".json")
        tmp.deleteOnExit()
        val store = AdaptiveDictionaryStore(storageFile = tmp, synchronousPersistence = true)
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")

        // Before rejection, 'teh' corrects to 'the'
        assertEquals(
            "the",
            SuggestionEngine.autoCorrectionFor("teh", "en", dictionaryStore = store, offlinePack = enPack)?.lowercase()
        )

        store.recordCorrectionRejected("teh", learningEnabled = true, incognito = false, rejectedTarget = "the")
        assertNull(SuggestionEngine.autoCorrectionFor("teh", "en", dictionaryStore = store, offlinePack = enPack))

        val reloaded = AdaptiveDictionaryStore(storageFile = tmp, synchronousPersistence = true)
        assertNull(SuggestionEngine.autoCorrectionFor("teh", "en", dictionaryStore = reloaded, offlinePack = enPack))

        // Suggestion strip must not offer 'teh' -> 'the' as an autocorrection chip
        val chips = SuggestionEngine.suggestionsFor(
            textBeforeCursor = "teh",
            locale = "en",
            includeEmoji = false,
            includeGrammarChips = false,
            includeMath = false,
            dictionaryStore = reloaded,
            offlinePack = enPack
        )
        assertTrue("Rejected word must not produce isCorrection chip: $chips", chips.none { it.isCorrection })

        // Unrejecting restores normal behavior
        reloaded.unrejectCorrection("teh")
        assertEquals(
            "the",
            SuggestionEngine.autoCorrectionFor("teh", "en", dictionaryStore = reloaded, offlinePack = enPack)?.lowercase()
        )
    }

    @Test
    fun localLearningPrivacyAndForgetWordOnlyWorkProperly() {
        val store = AdaptiveDictionaryStore(storageFile = null)

        // Privacy: incognito & learningEnabled=false never record words or rejections
        repeat(3) {
            store.recordTypedWord("Geheimname", null, learningEnabled = true, incognito = true, locale = "de")
            store.recordTypedWord("Privatwort", null, learningEnabled = false, incognito = false, locale = "de")
        }
        store.recordCorrectionRejected("teh", learningEnabled = true, incognito = true, rejectedTarget = "the")
        store.recordChosenCorrection("teh", "tea", learningEnabled = false, incognito = false)
        assertFalse(store.isKnownWord("Geheimname"))
        assertFalse(store.isKnownWord("Privatwort"))
        assertFalse(store.isKnownWord("teh"))
        assertNull(store.preferredCorrectionFor("teh"))

        // Deliberately typed word learns fast (2 observations) and can be forgotten without blocking stock words
        repeat(2) {
            store.recordTypedWord("morgen", "guten", learningEnabled = true, incognito = false, locale = "de")
        }
        assertTrue(store.isKnownWord("morgen"))
        store.forgetLearnedWordOnly("morgen")
        assertFalse(store.isKnownWord("morgen"))
        assertFalse("forgetLearnedWordOnly must NOT permanently block stock word", store.isBlockedWord("morgen"))
        val stockStillSuggested = SuggestionEngine.suggestionsFor(
            textBeforeCursor = "morg",
            locale = "de",
            includeEmoji = false,
            includeGrammarChips = false,
            includeMath = false,
            dictionaryStore = store
        )
        assertTrue(stockStillSuggested.any { it.text.equals("morgen", ignoreCase = true) })
    }

    @Test
    fun passwordOtpAndTechnicalTokensAreNeverAutocorrected() {
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")
        val sensitiveOrTech = listOf(
            "482910",
            "G-123456",
            "p@ssw0rd",
            "https://tapwing.de/docs",
            "alice@example.org",
            "parseJsonPayload",
            "user_session_id",
            "std::vector",
            "a=>b"
        )
        for (tok in sensitiveOrTech) {
            assertTrue("Token '$tok' must be skipped", AutoCorrectAndGrammarRules.shouldSkipAutoCorrectToken(tok, "en"))
            assertNull(
                "Token '$tok' must never be autocorrected",
                SuggestionEngine.autoCorrectionFor(tok, "en", offlinePack = enPack)
            )
        }
    }
}
