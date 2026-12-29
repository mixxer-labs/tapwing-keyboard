// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.os.StrictMode
import com.tapwing.keyboard.BuildConfig

/**
 * Installs a log-only [StrictMode.ThreadPolicy] on debug builds so synchronous
 * disk reads/writes, network calls, or slow calls on the IME main thread are
 * surfaced immediately in logcat without affecting release builds or JVM tests.
 */
internal object ImeStrictMode {

    fun installIfDebug(
        isDebug: Boolean = BuildConfig.DEBUG,
        applyPolicy: () -> Unit = ::applyDefaultThreadPolicy
    ): Boolean {
        if (!isDebug) return false
        runCatching { applyPolicy() }
        return true
    }

    private fun applyDefaultThreadPolicy() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build()
        )
    }
}
