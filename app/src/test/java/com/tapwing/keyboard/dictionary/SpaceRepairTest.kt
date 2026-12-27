// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.quality.TypingCorpus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SpaceRepairTest {

    @Test
    fun repairsMissingSpacePairsDeAndEn() {
        val dePack = TypingCorpus.loadBundledDictionaryPack("de")
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")
        val deNgram = TypingCorpus.loadStaticNgramTable("de")
        val enNgram = TypingCorpus.loadStaticNgramTable("en")

        assertEquals(
            "hallo wie",
            SpaceRepair.findSplitOrMissedSpacebar("hallowie", "de", offlinePack = dePack, staticNgramTable = deNgram)?.replacement?.lowercase()
        )
        assertEquals(
            "ich bin",
            SpaceRepair.findSplitOrMissedSpacebar("ichbin", "de", offlinePack = dePack, staticNgramTable = deNgram)?.replacement?.lowercase()
        )
        assertEquals(
            "how are",
            SpaceRepair.findSplitOrMissedSpacebar("howare", "en", offlinePack = enPack, staticNgramTable = enNgram)?.replacement?.lowercase()
        )
        assertEquals(
            "good morning",
            SpaceRepair.findSplitOrMissedSpacebar("goodmorning", "en", offlinePack = enPack, staticNgramTable = enNgram)?.replacement?.lowercase()
        )
    }

    @Test
    fun repairsMissedSpacebarCharactersDeAndEn() {
        val dePack = TypingCorpus.loadBundledDictionaryPack("de")
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")
        val deNgram = TypingCorpus.loadStaticNgramTable("de")
        val enNgram = TypingCorpus.loadStaticNgramTable("en")

        val deMissed = SpaceRepair.findSplitOrMissedSpacebar("hallovwie", "de", offlinePack = dePack, staticNgramTable = deNgram)
        assertNotNull("Expected 'hallovwie' to repair", deMissed)
        assertEquals("hallo wie", deMissed?.replacement?.lowercase())
        assertEquals(SpaceRepairKind.MISSED_SPACEBAR, deMissed?.kind)

        val deMissed2 = SpaceRepair.findSplitOrMissedSpacebar("ichbbin", "de", offlinePack = dePack, staticNgramTable = deNgram)
        assertNotNull("Expected 'ichbbin' to repair", deMissed2)
        assertEquals("ich bin", deMissed2?.replacement?.lowercase())

        val enMissed = SpaceRepair.findSplitOrMissedSpacebar("goodnmorning", "en", offlinePack = enPack, staticNgramTable = enNgram)
        assertNotNull("Expected 'goodnmorning' to repair", enMissed)
        assertEquals("good morning", enMissed?.replacement?.lowercase())
    }

    @Test
    fun repairsAccidentalSpaceMergeWithoutMergingValidPhrases() {
        val dePack = TypingCorpus.loadBundledDictionaryPack("de")
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")
        val deNgram = TypingCorpus.loadStaticNgramTable("de")
        val enNgram = TypingCorpus.loadStaticNgramTable("en")

        val deMerge = SpaceRepair.findAccidentalSpaceMerge("ha", "llo", "de", offlinePack = dePack, staticNgramTable = deNgram)
        assertNotNull("Expected 'ha' + 'llo' -> 'hallo'", deMerge)
        assertEquals("hallo", deMerge?.replacement?.lowercase())
        assertEquals(6, deMerge?.replaceCharCount)
        assertEquals(SpaceRepairKind.MERGE, deMerge?.kind)

        val deMerge2 = SpaceRepair.findAccidentalSpaceMerge("mor", "gen", "de", offlinePack = dePack, staticNgramTable = deNgram)
        assertEquals("morgen", deMerge2?.replacement?.lowercase())

        val enMerge = SpaceRepair.findAccidentalSpaceMerge("yester", "day", "en", offlinePack = enPack, staticNgramTable = enNgram)
        assertEquals("yesterday", enMerge?.replacement?.lowercase())
        assertNull(SpaceRepair.findAccidentalSpaceMerge("to", "day", "en", offlinePack = enPack, staticNgramTable = enNgram))

        // Valid two-word phrases must NOT be merged
        assertNull(SpaceRepair.findAccidentalSpaceMerge("ich", "bin", "de", offlinePack = dePack, staticNgramTable = deNgram))
        assertNull(SpaceRepair.findAccidentalSpaceMerge("in", "the", "en", offlinePack = enPack, staticNgramTable = enNgram))
        assertNull(SpaceRepair.findAccidentalSpaceMerge("for", "you", "en", offlinePack = enPack, staticNgramTable = enNgram))
    }

    @Test
    fun neverSplitsValidGermanCompoundsOrEnglishWords() {
        val dePack = TypingCorpus.loadBundledDictionaryPack("de")
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")
        val deNgram = TypingCorpus.loadStaticNgramTable("de")
        val enNgram = TypingCorpus.loadStaticNgramTable("en")

        val deCompounds = listOf(
            "Hausaufgabe", "Krankenhaus", "Bahnhofstraße", "Wörterbuch",
            "Geschwindigkeitsbegrenzung", "Bundesregierung", "Frühstückspause",
            "Datenschutzerklärung", "Tastaturbelegung", "Entschuldigung"
        )
        for (word in deCompounds) {
            assertNull(
                "Must never split German compound '$word'",
                SpaceRepair.findSplitOrMissedSpacebar(word, "de", offlinePack = dePack, staticNgramTable = deNgram)
            )
        }

        val enWords = listOf(
            "keyboard", "understand", "basketball", "something",
            "notebook", "everybody", "afternoon", "wonderful"
        )
        for (word in enWords) {
            assertNull(
                "Must never split English word '$word'",
                SpaceRepair.findSplitOrMissedSpacebar(word, "en", offlinePack = enPack, staticNgramTable = enNgram)
            )
        }
    }

    @Test
    fun meetsSpaceRepairGateOnDeAndEnCorpora() {
        checkCorpusGate("de", seed = 101L)
        checkCorpusGate("en", seed = 202L)
    }

    private fun checkCorpusGate(locale: String, seed: Long) {
        val sentences = TypingCorpus.loadSentences(locale)
        val pack = TypingCorpus.loadBundledDictionaryPack(locale)
        val ngram = TypingCorpus.loadStaticNgramTable(locale)
        val rng = Random(seed)
        val spaceNeighbors = charArrayOf('c', 'v', 'b', 'n', 'm')

        var totalInjected = 0
        var repaired = 0
        var validWords = 0
        var falseSplits = 0

        for (sentence in sentences) {
            val words = sentence.words
            // False-split rate on valid corpus words
            for (w in words) {
                if (w.length < 3 || !w.all(Char::isLetter)) continue
                validWords++
                if (SpaceRepair.findSplitOrMissedSpacebar(w, locale, offlinePack = pack, staticNgramTable = ngram) != null) {
                    falseSplits++
                }
            }

            // Missing space & missed spacebar on known pairs
            for (i in 0 until words.lastIndex) {
                val a = words[i].lowercase()
                val b = words[i + 1].lowercase()
                if (a.length < 2 || b.length < 2) continue
                if (!a.all(Char::isLetter) || !b.all(Char::isLetter)) continue
                if (!pack.contains(a) || !pack.contains(b)) continue
                if (pack.contains(a + b)) continue

                totalInjected++
                val missing = SpaceRepair.findSplitOrMissedSpacebar(a + b, locale, offlinePack = pack, staticNgramTable = ngram)
                if (missing?.replacement?.lowercase() == "$a $b") repaired++

                val ch = spaceNeighbors[rng.nextInt(spaceNeighbors.size)]
                if (!pack.contains("$a$ch$b")) {
                    totalInjected++
                    val missed = SpaceRepair.findSplitOrMissedSpacebar("$a$ch$b", locale, offlinePack = pack, staticNgramTable = ngram)
                    if (missed?.replacement?.lowercase() == "$a $b") repaired++
                }
            }

            // Accidental space merge on known words >= 5 chars
            for (w in words) {
                val lw = w.lowercase()
                if (lw.length < 5 || !lw.all(Char::isLetter) || !pack.contains(lw)) continue
                val splitAt = 2 + rng.nextInt(lw.length - 3)
                val left = lw.substring(0, splitAt)
                val right = lw.substring(splitAt)
                if (pack.contains(left) && pack.contains(right)) continue
                totalInjected++
                val merged = SpaceRepair.findAccidentalSpaceMerge(left, right, locale, offlinePack = pack, staticNgramTable = ngram)
                if (merged?.replacement?.lowercase() == lw) repaired++
            }
        }

        val repairRate = repaired.toDouble() / totalInjected.coerceAtLeast(1)
        val falseSplitRate = falseSplits.toDouble() / validWords.coerceAtLeast(1)
        println(
            "SPACE_REPAIR_GATE_$locale repaired=$repaired/$totalInjected (${"%.2f".format(repairRate * 100)}%) " +
                "falseSplits=$falseSplits/$validWords (${"%.3f".format(falseSplitRate * 100)}%)"
        )
        assertTrue(
            "Expected >= 80% space errors repaired for $locale, got ${"%.2f".format(repairRate * 100)}% ($repaired/$totalInjected)",
            repairRate >= 0.80
        )
        assertTrue(
            "Expected < 0.2% false splits for $locale, got ${"%.3f".format(falseSplitRate * 100)}% ($falseSplits/$validWords)",
            falseSplitRate < 0.002
        )
    }
}
