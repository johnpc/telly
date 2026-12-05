package com.johncorser.telly.features.player

import com.johncorser.telly.core.state.StateMachine

/** One step of the reconnect budget: attempt [number] of [of], fired after [delayMs]. */
data class ReconnectAttempt(
    val number: Int,
    val of: Int,
    val delayMs: Long,
)

/**
 * Live-stream auto-reconnect budget (stream-resilience contract C13). On
 * each drop, stall or error the engine asks for the [next] attempt — 1 s,
 * 2 s, 4 s, 8 s, 8 s… doubling and capped at [maxDelayMs] — and re-prepares
 * after its delay. Once [maxAttempts] are spent [next] returns null and the
 * engine surfaces a hard error with a Retry action. [reset] restores the
 * budget: the reconnector calls it after [EngineReconnector.STABLE_MS] of
 * uninterrupted playback, never on the first READY, so a stream that flaps
 * every few seconds cannot retry forever. Pure logic, no clock or Android
 * types — the engine owns the actual scheduling so this stays JVM-testable.
 *
 * Why 4 attempts: a dead connection costs one 8 s read timeout per attempt
 * (see [STREAM_TIMEOUT_MS]), so 8 + (1+8) + (2+8) + (4+8) + (8+8) = 55 s
 * from the first silence to the Retry card — inside the contract's 60 s
 * (C6). A fifth attempt would land at 71 s.
 */
@StateMachine("Reconnect budget")
class ReconnectPolicy(
    private val maxAttempts: Int = MAX_ATTEMPTS,
    private val baseDelayMs: Long = BASE_DELAY_MS,
    private val maxDelayMs: Long = MAX_DELAY_MS,
) {
    private var attempt = 0

    /** The next attempt and its backoff delay, or null once the budget is spent. */
    fun next(): ReconnectAttempt? {
        if (attempt >= maxAttempts) return null
        val delay = (baseDelayMs shl attempt).coerceAtMost(maxDelayMs)
        attempt++
        return ReconnectAttempt(attempt, maxAttempts, delay)
    }

    /** Clears the spent attempts after a stable stretch of playback. */
    fun reset() {
        attempt = 0
    }

    companion object {
        const val MAX_ATTEMPTS = 4
        const val BASE_DELAY_MS = 1_000L

        /** Contract C13: 1, 2, 4, 8, 8… — never the old 30 s wait. */
        const val MAX_DELAY_MS = 8_000L
    }
}
