// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SwipeTraceRecorderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val samplePoints = listOf(
        SwipePoint(100f, 120f, 1000L),
        SwipePoint(220f, 140f, 1050L),
        SwipePoint(380f, 180f, 1110L),
        SwipePoint(500f, 160f, 1170L)
    )

    @Test
    fun blocksRecordingWhenOptOutOrInAnyPrivateMode() {
        val file = tempFolder.newFile("traces.jsonl")
        val recorder = SwipeTraceRecorder(file)

        assertFalse(recorder.recordIfAllowed(false, false, false, false, false, "hallo", "de", samplePoints, 1000f, 360f))
        assertFalse(recorder.recordIfAllowed(true, true, false, false, false, "hallo", "de", samplePoints, 1000f, 360f))
        assertFalse(recorder.recordIfAllowed(true, false, true, false, false, "hallo", "de", samplePoints, 1000f, 360f))
        assertFalse(recorder.recordIfAllowed(true, false, false, true, false, "hallo", "de", samplePoints, 1000f, 360f))
        assertFalse(recorder.recordIfAllowed(true, false, false, false, true, "hallo", "de", samplePoints, 1000f, 360f))
        assertEquals(0, recorder.traceCount())
        assertEquals("", recorder.exportJsonl())
    }

    @Test
    fun recordsExportsRespectsCapAndClearsLocally() {
        val file = tempFolder.newFile("traces_cap.jsonl")
        val recorder = SwipeTraceRecorder(file, maxTraces = 2, clockMs = { 123456L })

        assertTrue(recorder.recordIfAllowed(true, false, false, false, false, "Hallo", "de_DE", samplePoints, 1000f, 360f))
        assertTrue(recorder.recordIfAllowed(true, false, false, false, false, "Welt", "de", samplePoints, 1000f, 360f))
        assertTrue(recorder.recordIfAllowed(true, false, false, false, false, "Heute", "de", samplePoints, 1000f, 360f))

        assertEquals(2, recorder.traceCount())
        val exported = recorder.exportJsonl()
        assertFalse(exported.contains("\"hallo\""))
        assertTrue(exported.contains("\"welt\""))
        assertTrue(exported.contains("\"heute\""))
        assertTrue(exported.contains("\"locale\":\"de\""))

        recorder.clearAll()
        assertEquals(0, recorder.traceCount())
        assertEquals("", recorder.exportJsonl())
    }
}
