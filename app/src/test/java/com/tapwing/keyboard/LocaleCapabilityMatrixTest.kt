// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import com.tapwing.keyboard.data.KeyboardLocales
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies that [KeyboardLocales] matches the actual layout JSON, dictionary,
 * static N-gram, and localized `strings.xml` assets checked into the repository (A11).
 */
class LocaleCapabilityMatrixTest {

    private val layoutsDir = File("src/main/assets/layouts")
    private val dictionariesDir = File("src/main/assets/dictionaries")
    private val ngramsDir = File("src/main/assets/ngrams")
    private val resDir = File("src/main/res")

    @Test
    fun allTypingLocalesHaveLayoutAndDictionaryAssets() {
        assertTrue("Expected layouts dir at ${layoutsDir.absolutePath}", layoutsDir.isDirectory)
        assertTrue("Expected dictionaries dir at ${dictionariesDir.absolutePath}", dictionariesDir.isDirectory)
        for (spec in KeyboardLocales.allTypingLocales) {
            val layoutFile = File(layoutsDir, "${spec.code}.json")
            assertTrue("Missing layout JSON for typing locale ${spec.code}: $layoutFile", layoutFile.isFile)
            val dictFile = File(dictionariesDir, "${spec.baseLanguage}.tsv.gz")
            assertTrue("Missing dictionary asset for typing locale ${spec.code}: $dictFile", dictFile.isFile)
        }
    }

    @Test
    fun additionalLayoutLocalesAreDisjointAndHaveLayoutFiles() {
        val primaryCodes = KeyboardLocales.allTypingLocales.map { it.code }.toSet()
        val additionalCodes = KeyboardLocales.additionalLayoutLocales.map { it.code }
        assertEquals("Duplicate codes in allTypingLocales", primaryCodes.size, KeyboardLocales.allTypingLocales.size)
        assertEquals("Duplicate codes in additionalLayoutLocales", additionalCodes.toSet().size, additionalCodes.size)
        assertTrue(
            "additionalLayoutLocales must be disjoint from allTypingLocales",
            (primaryCodes intersect additionalCodes.toSet()).isEmpty()
        )
        for (spec in KeyboardLocales.additionalLayoutLocales) {
            val layoutFile = File(layoutsDir, "${spec.code}.json")
            assertTrue("Missing layout JSON for layout-only locale ${spec.code}: $layoutFile", layoutFile.isFile)
        }
    }

    @Test
    fun staticNgramsAndUiStringLocalesMatchTypingLocales() {
        val baseLangs = KeyboardLocales.allTypingLocales.map { it.baseLanguage }.toSet()

        val allNgramFiles = ngramsDir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.name.endsWith(".tsv.gz") }
            .map { it.name.removeSuffix(".tsv.gz") }
        val bigramLangs = allNgramFiles.filterNot { it.endsWith("_tri") }.toSet()
        val trigramLangs = allNgramFiles.filter { it.endsWith("_tri") }.map { it.removeSuffix("_tri") }.toSet()
        assertEquals(setOf("de", "en"), bigramLangs)
        assertTrue(baseLangs.containsAll(bigramLangs))
        assertEquals(
            setOf("de", "en", "fr", "es", "it", "pt", "nl", "pl", "tr", "ru", "uk", "ar", "el"),
            trigramLangs
        )
        assertTrue(baseLangs.containsAll(trigramLangs))

        val uiLangs = resDir.listFiles()
            .orEmpty()
            .filter { it.isDirectory && it.name.startsWith("values-") && File(it, "strings.xml").isFile }
            .map { it.name.removePrefix("values-") }
            .toSet()
        assertEquals(setOf("de", "es", "fr", "it", "nl", "pl", "pt", "tr"), uiLangs)
        assertTrue("All UI string locales must exist in allTypingLocales", baseLangs.containsAll(uiLangs))
    }

    @Test
    fun arabicIsRtlAndOtherTypingLocalesAreLtr() {
        for (spec in KeyboardLocales.allTypingLocales) {
            if (spec.baseLanguage == "ar") {
                assertTrue("Arabic must be marked RTL", spec.isRtl)
            } else {
                assertFalse("Locale ${spec.code} must not be marked RTL", spec.isRtl)
            }
        }
    }
}
