// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HardwareAccelerationProbeTest {

    @Test
    fun defaultsToCpuWhenExperimentalHardwareDisabled() {
        val dir = Files.createTempDirectory("hw-probe-cpu").toFile()
        try {
            var probed = false
            val res = HardwareAccelerationProbe.selectSafeBackend(
                sentinelDir = dir,
                buildFingerprint = "HONOR/WKL-AN20/17",
                runtimeVersion = "0.21.0",
                allowExperimentalHardware = false,
                probeAction = {
                    probed = true
                    true
                }
            )
            assertEquals(AudioLlmBackend.CPU, res.selectedBackend)
            assertFalse(probed)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun successfulProbeClearsSentinelAndSelectsHardwareBackend() {
        val dir = Files.createTempDirectory("hw-probe-ok").toFile()
        try {
            val res = HardwareAccelerationProbe.selectSafeBackend(
                sentinelDir = dir,
                buildFingerprint = "fp-1",
                runtimeVersion = "0.21.0",
                allowExperimentalHardware = true,
                preferredHardwareBackend = AudioLlmBackend.GPU,
                probeAction = { true }
            )
            assertEquals(AudioLlmBackend.GPU, res.selectedBackend)
            assertFalse(File(dir, HardwareAccelerationProbe.SENTINEL_FILE_NAME).exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun priorCrashSentinelBlacklistsSameBuildAndOsUpgradeResetsIt() {
        val dir = Files.createTempDirectory("hw-probe-crash").toFile()
        try {
            // Simulate a timeout/crash leaving the sentinel behind.
            val first = HardwareAccelerationProbe.selectSafeBackend(
                sentinelDir = dir,
                buildFingerprint = "fp-1",
                runtimeVersion = "0.21.0",
                allowExperimentalHardware = true,
                preferredHardwareBackend = AudioLlmBackend.GPU,
                probeTimeoutMs = 150L,
                probeAction = {
                    Thread.sleep(500L)
                    true
                }
            )
            assertEquals(AudioLlmBackend.CPU, first.selectedBackend)
            assertTrue(first.timedOut)

            // Same OS fingerprint + runtime version => immediate CPU fallback without re-probing.
            var retriedSameVersion = false
            val second = HardwareAccelerationProbe.selectSafeBackend(
                sentinelDir = dir,
                buildFingerprint = "fp-1",
                runtimeVersion = "0.21.0",
                allowExperimentalHardware = true,
                preferredHardwareBackend = AudioLlmBackend.GPU,
                probeAction = {
                    retriedSameVersion = true
                    true
                }
            )
            assertEquals(AudioLlmBackend.CPU, second.selectedBackend)
            assertTrue(second.blacklistedByPriorCrash)
            assertFalse(retriedSameVersion)

            // OS upgrade invalidates stale sentinel and allows re-probing cleanly.
            val upgraded = HardwareAccelerationProbe.selectSafeBackend(
                sentinelDir = dir,
                buildFingerprint = "fp-2",
                runtimeVersion = "0.21.0",
                allowExperimentalHardware = true,
                preferredHardwareBackend = AudioLlmBackend.GPU,
                probeAction = { true }
            )
            assertEquals(AudioLlmBackend.GPU, upgraded.selectedBackend)
            assertFalse(upgraded.blacklistedByPriorCrash)
        } finally {
            dir.deleteRecursively()
        }
    }
}
