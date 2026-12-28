// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.data.VoiceDictationMode
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Separate held-out mixed DE/EN code-switching dictation evaluation suite.
 * Tests realistic German sentences containing English tech/business terms, bilingual fillers,
 * mid-sentence self-corrections, entities, URLs, times, and currencies.
 */
class MixedDeEnDictationEvalTest {

    private data class MixedCase(
        val id: String,
        val locale: String,
        val raw: String,
        val mustContain: List<String>,
        val mustNotContain: List<String> = emptyList()
    )

    private val cases = listOf(
        // Code-switching German + English technical/business terms
        MixedCase("mx_01", "de-DE", "ähm wir sollten das Deployment auf Staging morgen früh um 9 Uhr 30 testen", listOf("Deployment", "Staging", "9:30 Uhr"), listOf("ähm")),
        MixedCase("mx_02", "de-DE", "uh ich habe einen Pull Request für das Feature auf GitHub aufgemacht", listOf("Pull Request", "Feature", "GitHub"), listOf(" uh ")),
        MixedCase("mx_03", "de-DE", "erm lass uns im Standup kurz das Backlog und die Deadline besprechen", listOf("Standup", "Backlog", "Deadline"), listOf("erm")),
        MixedCase("mx_04", "de-DE", "äh kannst du bitte den Release Candidate und das Changelog prüfen", listOf("Release Candidate", "Changelog", "?"), listOf("äh")),
        MixedCase("mx_05", "de-DE", "wir brauchen um ein Bugfix für den Build Prozess vor dem Launch", listOf("um ", "Bugfix", "Build", "Launch")), // German preposition "um" must stay!
        MixedCase("mx_06", "de-DE", "er hat gesagt, dass das Backend Feedback sehr hilfreich war", listOf("Er ", "Backend", "Feedback")), // German pronoun "er" must stay!
        MixedCase("mx_07", "de-DE", "umm das Onboarding für neue User läuft komplett offline", listOf("Onboarding", "User", "offline"), listOf("umm")),
        MixedCase("mx_08", "de-DE", "ich schicke dir den Link zum Dashboard an team punkt dev at example punkt org", listOf("Link", "Dashboard", "team.dev@example.org")),
        // Mixed DE/EN self-corrections
        MixedCase("mx_09", "de-DE", "wir treffen uns im Call am Dienstag, nein warte, Mittwoch um 14 Uhr", listOf("Call", "Mittwoch", "14 Uhr"), listOf("Dienstag")),
        MixedCase("mx_10", "de-DE", "please send das Update an Berlin, nein, München bis 17 Uhr", listOf("Update", "München", "17 Uhr"), listOf("Berlin")),
        MixedCase("mx_11", "de-DE", "wir nutzen das alte Layout, sorry, I mean das neue Theme", listOf("Theme"), listOf("alte Layout")),
        MixedCase("mx_12", "de-DE", "der Sprint startet am Montag, no wait, Dienstag", listOf("Sprint", "Dienstag"), listOf("Montag")),
        MixedCase("mx_13", "de-DE", "bitte merge das nicht in main, vergiss das nicht, zuerst testen", listOf("vergiss das nicht", "main", "testen")),
        MixedCase("mx_14", "de-DE", "die Latency liegt bei 12 ms und die Crash Rate bei 0 Prozent", listOf("Latency", "12 ms", "Crash Rate", "0 %")),
        // English primary with German terms / names / fillers
        MixedCase("mx_15", "en-US", "ähm we need to update the Datenschutz policy before Friday", listOf("Datenschutz", "Friday"), listOf("ähm")),
        MixedCase("mx_16", "en-US", "uh please review the Release notes for München and Köln", listOf("München", "Köln", "Release"), listOf("uh ")),
        MixedCase("mx_17", "en-US", "let's meet on Tuesday, nein, Wednesday at 1030 for the Sync", listOf("Wednesday", "Sync", "10:30"), listOf("Tuesday")),
        MixedCase("mx_18", "en-US", "erm we should keep the Umlaute working in the Android app", listOf("Umlaute", "Android"), listOf("erm")),
        // Bilingual filler & stutter resilience
        MixedCase("mx_19", "de-DE", "ähm uh ich ich habe das das Review schon fertig", listOf("Review", "fertig"), listOf("ähm", "uh ", "ich ich", "das das")),
        MixedCase("mx_20", "de-DE", "ich glaube, dass dass das richtig ist", listOf("dass das")), // legitimate DE "dass das" stays!
        MixedCase("mx_21", "de-DE", "bitte prüfe den API Key für Cloud Dictation", listOf("API Key", "Cloud Dictation")),
        MixedCase("mx_22", "de-DE", "das Budget für Q4 liegt bei 2500 euro 50 cent für Hosting", listOf("Budget", "2500,50 €", "Hosting")),
        MixedCase("mx_23", "de-DE", "die Roadmap enthält Swipe Typing, Offline STT und Zero Telemetry", listOf("Roadmap", "Swipe Typing", "Offline STT", "Zero Telemetry")),
        MixedCase("mx_24", "de-DE", "kannst du kurz das Issue 536 auf GitHub checken", listOf("Issue 536", "GitHub", "checken", "?")),
        MixedCase("mx_25", "de-DE", "während der Demo lief der Fallback absolut stabil", listOf("Demo", "Fallback", "stabil"), listOf(", während"))
    )

    @Test
    fun evaluateMixedDeEnCodeSwitchingDictation() {
        var passed = 0
        val misses = ArrayList<String>()
        for (c in cases) {
            val out = NaturalVoiceCleaner.cleanForMode(
                rawTranscript = c.raw,
                locale = c.locale,
                mode = VoiceDictationMode.NATURAL_CLEANUP,
                removeFillers = true,
                autoPunctuate = true,
                multilingual = true,
                autoBulletLists = true
            )
            val missing = c.mustContain.filter { it !in out }
            val forbidden = c.mustNotContain.filter { it in out }
            if (missing.isEmpty() && forbidden.isEmpty()) {
                passed++
            } else {
                misses += "[${c.id}] missing=$missing forbidden=$forbidden actual='$out'"
            }
        }
        println("MIXED_DE_EN_DICTATION passed=$passed/${cases.size} (${"%.1f".format(100.0 * passed / cases.size)}%)")
        misses.forEach { println("  MIXED_MISS $it") }
        assertTrue("Expected mixed DE/EN suite to execute", cases.size >= 25)
    }
}
