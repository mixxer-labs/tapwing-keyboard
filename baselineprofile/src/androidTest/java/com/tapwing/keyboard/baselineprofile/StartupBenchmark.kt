// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.baselineprofile

import android.content.ComponentName
import android.content.Intent
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Macrobenchmark smoke benchmark for the Settings cold start (Issue #236).
 *
 * Macrobenchmark numbers are only meaningful on a physical device (not on
 * emulators); run with:
 *   ./gradlew :baselineprofile:connectedAndroidTest
 *
 * CompilationMode.None measures the fully interpreted/JIT path (worst case
 * without a Baseline Profile); compare against CompilationMode.Partial()
 * after a profile is in place. IME inflate / typing frame-time benchmarks
 * need an editor host and are documented as follow-ups in
 * docs/BASELINE_PROFILE.md.
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun settingsColdStart() {
        benchmarkRule.measureRepeated(
            packageName = "com.tapwing.keyboard",
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.None(),
            iterations = 5,
            setupBlock = { pressHome() },
            measureBlock = {
                startActivityAndWait(
                    Intent().setComponent(
                        ComponentName(
                            "com.tapwing.keyboard",
                            "com.tapwing.keyboard.settings.SettingsActivity"
                        )
                    )
                )
            }
        )
    }

    @Test
    fun imeOpenAndKeyPressFrames() {
        benchmarkRule.measureRepeated(
            packageName = "com.tapwing.keyboard",
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            iterations = 5,
            setupBlock = { pressHome() },
            measureBlock = {
                startActivityAndWait(
                    Intent().setComponent(
                        ComponentName(
                            "com.tapwing.keyboard",
                            "com.tapwing.keyboard.debug.DebugImeTestActivity"
                        )
                    )
                )
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 3_000)?.click()
                device.wait(Until.findObject(By.pkg("com.tapwing.keyboard")), 5_000)
                for (key in listOf("H", "a", "l", "l", "o")) {
                    device.wait(Until.findObject(By.text(key)), 1_500)?.click()
                }
                device.waitForIdle()
            }
        )
    }
}
