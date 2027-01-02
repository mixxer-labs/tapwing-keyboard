// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WritingDiffHighlighterTest {

    @Test
    fun highlightsAddedRemovedAndUnchangedTokens() {
        val segments = WritingDiffHighlighter.diffTokens(
            original = "Ich komme morgen vielleicht vorbei",
            rewritten = "Ich komme morgen sicher pünktlich vorbei"
        )
        assertEquals(
            listOf(
                DiffSegment("Ich komme morgen", DiffOp.UNCHANGED),
                DiffSegment("vielleicht", DiffOp.REMOVED),
                DiffSegment("sicher pünktlich", DiffOp.ADDED),
                DiffSegment("vorbei", DiffOp.UNCHANGED)
            ),
            segments
        )
    }

    @Test
    fun identicalTextsProduceSingleUnchangedSegment() {
        val segments = WritingDiffHighlighter.diffTokens("Hallo Welt", "Hallo Welt")
        assertEquals(listOf(DiffSegment("Hallo Welt", DiffOp.UNCHANGED)), segments)
    }

    @Test
    fun handlesEmptyInputsCleanly() {
        assertTrue(WritingDiffHighlighter.diffTokens("", "   ").isEmpty())
        assertEquals(
            listOf(DiffSegment("Neu", DiffOp.ADDED)),
            WritingDiffHighlighter.diffTokens("", "Neu")
        )
        assertEquals(
            listOf(DiffSegment("Alt", DiffOp.REMOVED)),
            WritingDiffHighlighter.diffTokens("Alt", "")
        )
    }
}
