// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Must be called while holding [lock].
 * Returns the scheduled backoff delay in ms, or `null` if retry attempts are exhausted.
 */
internal fun IsolatedAiClient.scheduleReconnectLocked(): Long? {
    reconnectJob?.cancel()
    reconnectJob = null
    val attemptIndex = consecutiveFailures
    if (!backoffPolicy.canRetry(attemptIndex)) {
        _connectionState.value = IsolatedAiConnectionState.DEGRADED
        return null
    }
    consecutiveFailures = attemptIndex + 1
    val delayMs = backoffPolicy.delayForAttempt(attemptIndex)
    _connectionState.value = IsolatedAiConnectionState.RECONNECTING
    val scheduledGeneration = activeGeneration
    reconnectJob = scope.launch {
        delay(delayMs)
        attemptReconnect(scheduledGeneration)
    }
    return delayMs
}

internal suspend fun IsolatedAiClient.attemptReconnect(scheduledGeneration: Long) {
    val (bindGeneration, deferred) = synchronized(lock) {
        if (explicitlyClosed ||
            scheduledGeneration != activeGeneration ||
            _connectionState.value != IsolatedAiConnectionState.RECONNECTING
        ) {
            return
        }
        prepareBindLocked(IsolatedAiConnectionState.RECONNECTING)
    }

    val accepted = try {
        connector.bind(createCallbacks(bindGeneration))
    } catch (_: Throwable) {
        false
    }
    if (!accepted) {
        handleBindFailure(bindGeneration, "isolated_ai_reconnect_bind_rejected")
        return
    }

    val bound = withTimeoutOrNull(bindTimeoutMs) {
        deferred.await()
    }
    if (bound == null) {
        handleBindFailure(bindGeneration, "isolated_ai_reconnect_bind_timeout")
    }
}

internal fun IsolatedAiClient.safeUnbind() {
    try {
        connector.unbind()
    } catch (_: Throwable) {
        // Never propagate unbind failures into the IME process.
    }
}

internal fun IsolatedAiClient.emitDiagnostic(event: String) {
    try {
        onDiagnostic(event)
    } catch (_: Throwable) {
        // Diagnostics must never crash the caller.
    }
}
