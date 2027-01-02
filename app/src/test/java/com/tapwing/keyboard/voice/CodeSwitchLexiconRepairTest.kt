// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class CodeSwitchLexiconRepairTest {

    @Test
    fun repairsCommonDachDenglischWhenMultilingualEnabled() {
        assertEquals(
            "Ich bin im Call und danach im Meeting.",
            CodeSwitchLexiconRepair.repair("Ich bin im käll und danach im mieting.", multilingual = true)
        )
        assertEquals(
            "Die Deadline ist morgen, bitte Feedback im Review.",
            CodeSwitchLexiconRepair.repair("Die dedlein ist morgen, bitte fiedbäck im riwju.", multilingual = true)
        )
        assertEquals(
            "Habe den Branch committet und gemerged auf Staging.",
            CodeSwitchLexiconRepair.repair("Habe den bränch kommittet und gemörtscht auf stäking.", multilingual = true)
        )
        assertEquals(
            "Das Deployment und der Pull Request sind im Backlog für den nächsten Sprint.",
            CodeSwitchLexiconRepair.repair(
                "Das diploiment und der pulrikwest sind im bäklock für den nächsten sprint.",
                multilingual = true
            )
        )
    }

    @Test
    fun doesNothingWhenMultilingualDisabled() {
        val raw = "Wir haben ein mieting und warten auf fiedbäck zur dedlein."
        assertEquals(raw, CodeSwitchLexiconRepair.repair(raw, multilingual = false))
    }

    @Test
    fun avoidsFalsePositivesOnLegitimateGermanWords() {
        val german = "Es ist kalt draußen, wir brauchen Kohle für die Miete, kein Fall von Brand oder Regie."
        assertEquals(german, CodeSwitchLexiconRepair.repair(german, multilingual = true))
    }

    @Test
    fun cleanerAppliesCodeSwitchRepairOnlyInMultilingualMode() {
        val cleanedMulti = NaturalVoiceCleaner.clean(
            rawTranscript = "ich bin im käll und habe eine dedlein",
            locale = "de-DE",
            multilingual = true
        )
        assertEquals("Ich bin im Call und habe eine Deadline.", cleanedMulti)

        val cleanedMono = NaturalVoiceCleaner.clean(
            rawTranscript = "ich bin im käll",
            locale = "de-DE",
            multilingual = false
        )
        assertEquals("Ich bin im käll.", cleanedMono)
    }
}
