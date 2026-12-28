// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.quality.TypingCorpus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic German orthography, grammar, compound, and bilingual DE/EN corpus tests.
 */
class GermanAndBilingualCorpusTest {

    @Test
    fun germanCompoundsAreRecognizedWithoutFalseSplits() {
        val pack = TypingCorpus.loadBundledDictionaryPack("de")
        val compounds = listOf(
            "Datenschutzerklärung",
            "Releaseplanung",
            "Tastaturlayout",
            "Wörterbuchupdate",
            "Krankenhausaufenthalt",
            "Geburtstagsgeschenk",
            "Wochenendausflug",
            "Straßenbahnlinie",
            "Anwendungsentwicklung",
            "Sprachmodelldatei"
        )
        for (word in compounds) {
            val split = SuggestionEngine.findWordSplitCorrection(word.lowercase(), "de", offlinePack = pack)
            assertNull("Valid German compound '$word' must not be split (got '$split')", split)
            val isValid = SuggestionEngine.isLikelyValidGermanCompoundOrInflection(
                lower = word.lowercase(),
                primaryIndex = LanguageVocabularies.indexFor("de"),
                offlinePack = pack,
                dictionaryStore = null
            )
            assertTrue("Expected compound '$word' to be recognized as valid", isValid)
        }
    }

    @Test
    fun germanNounCapitalizationSuggestionsWork() {
        val pack = TypingCorpus.loadBundledDictionaryPack("de")
        val lowercaseNouns = listOf("entwicklung", "sicherheit", "möglichkeit", "freundschaft", "information", "fenster")
        for (noun in lowercaseNouns) {
            val chips = SuggestionEngine.suggestionsFor(
                textBeforeCursor = "Die $noun",
                locale = "de-DE",
                offlinePack = pack,
                includeEmoji = false,
                includeGrammarChips = false,
                includeMath = false
            )
            val expected = noun.replaceFirstChar { it.uppercaseChar() }
            assertTrue(
                "Expected noun capitalization '$expected' for '$noun', got ${chips.map { it.text }}",
                chips.any { it.text == expected && it.isCorrection }
            )
        }
    }

    @Test
    fun dasDassSeidSeitAndDuSieGrammarHintsWork() {
        // das / dass
        assertEquals("glaube, dass", SuggestionEngine.detectGrammarHint("Ich glaube das", "de-DE")?.replacement)
        assertEquals(", dass ich", SuggestionEngine.detectGrammarHint("Schön, das ich", "de-DE")?.replacement)
        assertNull("Correct 'dass' must not be flagged", SuggestionEngine.detectGrammarHint("Ich hoffe, dass du kommst", "de-DE"))

        // seid / seit (bigram-backed "seit ihr" + deterministic temporal "seid <time>")
        val deTable = TypingCorpus.loadStaticNgramTable("de")
        assertEquals("seid ihr", SuggestionEngine.detectGrammarHint("Wo seit ihr", "de-DE", staticNgramTable = deTable)?.replacement)
        assertEquals("seit gestern", SuggestionEngine.detectGrammarHint("Wir warten seid gestern", "de-DE")?.replacement)
        assertEquals("seit zwei", SuggestionEngine.detectGrammarHint("Das läuft seid zwei", "de-DE")?.replacement)
        assertNull("Correct 'seit gestern' must not be flagged", SuggestionEngine.detectGrammarHint("Ich bin seit gestern hier", "de-DE"))
        assertNull("Correct 'seid ihr' must not be flagged", SuggestionEngine.detectGrammarHint("Seid ihr fertig", "de-DE"))

        // du / Sie consistency (chip-only hint)
        val formalMix = SuggestionEngine.detectGrammarHint("Können Sie bitte dein", "de-DE")
        assertNotNull(formalMix)
        assertEquals("Ihr", formalMix?.replacement)

        val formalDat = SuggestionEngine.detectGrammarHint("Ich schicke Ihnen dir", "de-DE")
        assertNotNull(formalDat)
        assertEquals("Ihnen", formalDat?.replacement)

        val informalMix = SuggestionEngine.detectGrammarHint("Kannst du bitte Ihre", "de-DE")
        assertNotNull(informalMix)
        assertEquals("deine", informalMix?.replacement)

        assertNull("Consistent formal form must not trigger hint", SuggestionEngine.detectGrammarHint("Können Sie bitte Ihr", "de-DE"))
        assertNull("Consistent informal form must not trigger hint", SuggestionEngine.detectGrammarHint("Kannst du bitte deine", "de-DE"))
    }

    @Test
    fun pre1996ShortVowelEszettIsFlaggedWhileLegitimateEszettWordsStayIntact() {
        val pre1996 = mapOf(
            "daß" to "dass",
            "Daß" to "Dass",
            "muß" to "muss",
            "mußte" to "musste",
            "müßte" to "müsste",
            "läßt" to "lässt",
            "bißchen" to "bisschen",
            "Paß" to "Pass",
            "Fluß" to "Fluss",
            "Schluß" to "Schluss",
            "wußte" to "wusste"
        )
        for ((old, modern) in pre1996) {
            val hint = SuggestionEngine.detectGrammarHint("Das $old", "de-DE")
            assertNotNull("Expected pre-1996 hint for '$old'", hint)
            assertEquals("Expected '$old' -> '$modern'", modern, hint?.replacement)
        }

        val legitimateEszett = listOf(
            "Straße", "Maße", "Buße", "groß", "weiß", "heiß",
            "außer", "Fuß", "Gruß", "Spaß", "süß", "schließen", "gießen", "fließen"
        )
        for (word in legitimateEszett) {
            assertNull(
                "Legitimate ß word '$word' must NEVER be flagged",
                SuggestionEngine.detectGrammarHint("Das $word", "de-DE")
            )
        }
    }

    @Test
    fun bilingualDeEnNeverGermanizesEnglishWordsInsideGermanSentences() {
        val dePack = TypingCorpus.loadBundledDictionaryPack("de")
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")
        val sentencesWithEnglishToken = listOf(
            "Ich mache ein " to "deployment",
            "Wir testen das " to "staging",
            "Bitte prüfe das " to "feature",
            "Das ist im " to "review",
            "Wir brauchen einen " to "merge",
            "Das ist jetzt " to "offline",
            "Die App läuft " to "online",
            "Lade das " to "backup",
            "Starte den " to "download",
            "Bitte mache ein " to "update",
            "Ich brauche " to "feedback",
            "Das war ein " to "meeting",
            "Wir pushen den " to "commit",
            "Erstelle einen " to "branch",
            "Prüfe das " to "release"
        )
        for ((prefix, engWord) in sentencesWithEnglishToken) {
            val auto = SuggestionEngine.autoCorrectionFor(
                word = engWord,
                locale = "de-DE",
                secondaryLocales = listOf("en"),
                offlinePack = dePack,
                secondaryOfflinePacks = mapOf("en" to enPack)
            )
            assertTrue(
                "English word '$engWord' in '$prefix$engWord' must not be Germanized to unrelated word (got '$auto')",
                auto == null || auto.equals(engWord, ignoreCase = true)
            )
        }
    }
}
