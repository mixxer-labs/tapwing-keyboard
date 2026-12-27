// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BinaryDictionaryTrieTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun roundTripsSortedCasePreservingEntriesViaByteBufferAndMemoryMap() {
        val entries = listOf(
            "Fenster" to 1200,
            "München" to 900,
            "hallo" to 5000,
            "haus" to 3200,
            "häuser" to 400,
            "ich" to 15000,
            "tür" to 800
        )
        val bytes = BinaryDictionaryTrie.encode(entries, langCode = "de")
        val trie = BinaryDictionaryTrie.openBuffer("de", bytes)

        assertEquals(entries.size, trie.size)
        assertTrue(trie.contains("hallo"))
        assertTrue(trie.contains("HALLO"))
        assertTrue(trie.contains("fenster"))
        assertEquals("Fenster", trie.canonicalOf("fenster"))
        assertEquals("München", trie.canonicalOf("münchen"))
        assertEquals("häuser", trie.canonicalOf("HÄUSER"))
        assertEquals(15000, trie.frequencyOf("ich"))
        assertEquals(0, trie.frequencyOf("unbekannt"))
        assertFalse(trie.contains("unbekannt"))
        assertNull(trie.canonicalOf("unbekannt"))

        val haMatches = trie.prefixMatches("ha", limit = 5)
        assertTrue("Expected hallo in prefix matches: $haMatches", haMatches.contains("hallo"))
        assertTrue("Expected haus in prefix matches: $haMatches", haMatches.contains("haus"))
        assertEquals("hallo", haMatches.first())

        // Memory-mapped FileChannel roundtrip
        val file = tempFolder.newFile("de.twdt")
        file.writeBytes(bytes)
        val mapped = BinaryDictionaryTrie.openMappedFile("de", file)
        assertEquals(entries.size, mapped.size)
        assertEquals("München", mapped.canonicalOf("münchen"))
        assertEquals(5000, mapped.frequencyOf("hallo"))
    }

    @Test
    fun handlesCorruptOrTruncatedBufferSafely() {
        val empty = BinaryDictionaryTrie.openBuffer("en", ByteArray(0))
        assertTrue(empty.isEmpty)

        val badMagic = BinaryDictionaryTrie.openBuffer("en", "NOPE000012345678".toByteArray())
        assertTrue(badMagic.isEmpty)

        val truncated = BinaryDictionaryTrie.openBuffer("en", byteArrayOf('T'.code.toByte(), 'W'.code.toByte(), 'D'.code.toByte(), 'T'.code.toByte(), 1, 0))
        assertTrue(truncated.isEmpty)
    }
}
