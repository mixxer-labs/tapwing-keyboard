// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Crash-safe hardware-acceleration probe guard for the isolated `:ai` process.
 *
 * Uses a persistent sentinel file keyed by `(buildFingerprint, runtimeVersion)` and a bounded
 * watchdog timeout (default 5 s):
 * - If a prior probe crashed or timed out for the same OS build + runtime version, immediately
 *   falls back to [AudioLlmBackend.CPU] without crash-looping.
 * - OS or runtime version upgrades automatically invalidate stale blacklists so newer drivers
 *   can be re-probed cleanly.
 * - Zero proprietary NPU/GPU vendor binaries (100% safe for the `foss` flavor).
 */
internal object HardwareAccelerationProbe {

    const val DEFAULT_PROBE_TIMEOUT_MS = 5_000L
    const val SENTINEL_FILE_NAME = "hw_accel_probe.sentinel"

    data class ProbeResult(
        val selectedBackend: AudioLlmBackend,
        val blacklistedByPriorCrash: Boolean = false,
        val timedOut: Boolean = false,
        val failedWithError: Boolean = false
    )

    fun sentinelKey(buildFingerprint: String, runtimeVersion: String): String =
        "${buildFingerprint.trim()}|${runtimeVersion.trim()}"

    fun selectSafeBackend(
        sentinelDir: File,
        buildFingerprint: String,
        runtimeVersion: String,
        allowExperimentalHardware: Boolean,
        preferredHardwareBackend: AudioLlmBackend = AudioLlmBackend.GPU,
        probeTimeoutMs: Long = DEFAULT_PROBE_TIMEOUT_MS,
        probeAction: () -> Boolean
    ): ProbeResult {
        if (!allowExperimentalHardware || preferredHardwareBackend == AudioLlmBackend.CPU) {
            return ProbeResult(selectedBackend = AudioLlmBackend.CPU)
        }
        val sentinelFile = File(sentinelDir, SENTINEL_FILE_NAME)
        val expectedKey = sentinelKey(buildFingerprint, runtimeVersion)

        // Check existing sentinel: same key => prior crash/hang (blacklist -> CPU).
        // Different key => OS or runtime upgraded (clear stale entry and allow fresh probe).
        if (sentinelFile.isFile) {
            val recorded = runCatching { sentinelFile.readText().trim() }.getOrDefault("")
            if (recorded == expectedKey) {
                return ProbeResult(
                    selectedBackend = AudioLlmBackend.CPU,
                    blacklistedByPriorCrash = true
                )
            }
            runCatching { sentinelFile.delete() }
        }

        // Write crash sentinel before entering native hardware init.
        runCatching {
            if (!sentinelDir.exists()) sentinelDir.mkdirs()
            sentinelFile.writeText(expectedKey)
        }

        val executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "tapwing-hw-probe").apply { isDaemon = true }
        }
        return try {
            val future = executor.submit<Boolean> { probeAction() }
            val ok = future.get(probeTimeoutMs.coerceAtLeast(100L), TimeUnit.MILLISECONDS)
            if (ok) {
                runCatching { sentinelFile.delete() }
                ProbeResult(selectedBackend = preferredHardwareBackend)
            } else {
                ProbeResult(selectedBackend = AudioLlmBackend.CPU, failedWithError = true)
            }
        } catch (_: TimeoutException) {
            // Keep sentinel so subsequent launches fall back immediately to CPU.
            ProbeResult(selectedBackend = AudioLlmBackend.CPU, timedOut = true)
        } catch (_: Throwable) {
            ProbeResult(selectedBackend = AudioLlmBackend.CPU, failedWithError = true)
        } finally {
            executor.shutdownNow()
        }
    }
}
