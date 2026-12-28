// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import kotlin.math.pow

enum class IsolatedAiConnectionState {
    DISCONNECTED,
    BINDING,
    CONNECTED,
    RECONNECTING,
    DEGRADED
}

/**
 * Reason why an isolated `:ai` request fell back instead of returning a remote result.
 */
enum class IsolatedAiFallbackReason {
    PROCESS_DIED,
    SERVICE_UNAVAILABLE,
    REMOTE_ERROR,
    INFERENCE_ERROR
}

/**
 * Result wrapper for IPC calls to [IAiInferenceService].
 * Process death and remote failures always map to [Fallback] instead of throwing.
 */
sealed interface IsolatedAiOutcome<out T> {
    data class Success<T>(val value: T) : IsolatedAiOutcome<T>
    data class Fallback(
        val reason: IsolatedAiFallbackReason,
        val detail: String = ""
    ) : IsolatedAiOutcome<Nothing>
}

inline fun <T> IsolatedAiOutcome<T>.getOrElse(onFallback: (IsolatedAiOutcome.Fallback) -> T): T =
    when (this) {
        is IsolatedAiOutcome.Success -> value
        is IsolatedAiOutcome.Fallback -> onFallback(this)
    }

/**
 * Pure bounded exponential backoff policy for reconnecting after `:ai` process death.
 * Prevents endless retry loops when the remote process repeatedly fails or is OOM-killed.
 */
data class IsolatedAiBackoffPolicy(
    val maxReconnectAttempts: Int = 3,
    val initialDelayMs: Long = 250L,
    val maxDelayMs: Long = 2_000L,
    val multiplier: Double = 2.0
) {
    init {
        require(maxReconnectAttempts >= 0) { "maxReconnectAttempts must be >= 0" }
        require(initialDelayMs >= 0L) { "initialDelayMs must be >= 0" }
        require(maxDelayMs >= initialDelayMs) { "maxDelayMs must be >= initialDelayMs" }
        require(multiplier.isFinite() && multiplier >= 1.0) { "multiplier must be finite and >= 1.0" }
    }

    fun canRetry(failedAttempts: Int): Boolean =
        failedAttempts in 0 until maxReconnectAttempts

    fun delayForAttempt(attemptIndex: Int): Long {
        if (attemptIndex <= 0) return initialDelayMs
        val scaled = initialDelayMs.toDouble() * multiplier.pow(attemptIndex)
        if (!scaled.isFinite() || scaled >= maxDelayMs.toDouble()) return maxDelayMs
        return scaled.toLong().coerceIn(initialDelayMs, maxDelayMs)
    }
}

/**
 * Callbacks emitted by an [IsolatedAiServiceConnector] for a single bind generation.
 */
interface IsolatedAiBinderCallbacks {
    fun onConnected(service: IAiInferenceService)
    fun onDisconnected()
    fun onBindingDied()
    fun onNullBinding()
}

/**
 * Platform seam for binding to the non-exported `:ai` service.
 * Allows pure JVM tests to inject a fake binder without Android framework runtime dependencies.
 */
interface IsolatedAiServiceConnector {
    /**
     * Initiates binding to [IsolatedAiService]. Returns `true` if the bind request was accepted.
     */
    fun bind(callbacks: IsolatedAiBinderCallbacks): Boolean

    /**
     * Safely releases the current binding. Must be idempotent and never throw.
     */
    fun unbind()
}
