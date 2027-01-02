// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MappedDictionaryPackTest {

    @Test
    fun roundTripLookupCanonicalAndPrefixMatches() {
        val dir = Files.createTempDirectory("twdict-test").toFile()
        try {
            val dest = File(dir, "de_v1.twdict")
            val ok = MappedDictionaryPack.writeAtomically(
                dest,
                mapOf(
                    "hallo" to ("Hallo" to 500),
                    "haus" to ("Haus" to 900),
                    "halten" to ("halten" to 300),
                    "welt" to ("Welt" to 700),
                    "straße" to ("Straße" to 400)
                )
            )
            assertTrue(ok)
            val pack = MappedDictionaryPack.openOrNull(dest, "de")
            assertNotNull(pack)
            pack!!
            assertEquals(5, pack.entryCount)
            assertTrue(pack.contains("Hallo"))
            assertTrue(pack.contains("straße"))
            assertFalse(pack.contains("unbekannt"))
            assertEquals(900, pack.frequencyOf("haus"))
            assertEquals("Straße", pack.canonicalOf("straße"))
            assertEquals("halten", pack.canonicalOf("halten"))
            assertEquals(listOf("Haus", "Hallo", "halten"), pack.prefixMatches("ha", limit = 3))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptTruncatedOrMissingFilesReturnNullSafely() {
        val dir = Files.createTempDirectory("twdict-corrupt").toFile()
        try {
            assertNull(MappedDictionaryPack.openOrNull(File(dir, "missing.twdict"), "de"))

            val truncated = File(dir, "short.twdict").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            assertNull(MappedDictionaryPack.openOrNull(truncated, "de"))

            val badMagic = File(dir, "bad.twdict").apply { writeBytes(ByteArray(64) { 0x42 }) }
            assertNull(MappedDictionaryPack.openOrNull(badMagic, "de"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mappedNgramTableRoundTripAndCorruptGuard() {
        val dir = Files.createTempDirectory("twngram-test").toFile()
        try {
            val dest = File(dir, "de_bi.twngram")
            assertTrue(
                MappedNgramTable.writeAtomically(
                    dest,
                    listOf(
                        Triple("wie", "geht", 240),
                        Triple("wie", "spät", 180),
                        Triple("guten", "morgen", 250)
                    )
                )
            )
            val table = MappedNgramTable.openOrNull(dest, "de")
            assertNotNull(table)
            table!!
            assertEquals(240, table.scoreFor("wie", "geht"))
            assertEquals(0, table.scoreFor("wie", "xyz"))
            val next = table.nextWordScores("wie", limit = 2)
            assertEquals(listOf("geht", "spät"), next.map { it.nextWord })

            val corrupt = File(dir, "corrupt.twngram").apply { writeBytes(ByteArray(32) { 0x11 }) }
            assertNull(MappedNgramTable.openOrNull(corrupt, "de"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
