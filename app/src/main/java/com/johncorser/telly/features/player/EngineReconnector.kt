package com.johncorser.telly.features.player

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import com.johncorser.telly.core.state.StateMachine

/**
 * Auto-reconnect for live streams that error ([onError]), silently wedge
 * ([onStall]) or hit a clean EOF ([onDrop]): while the [policy]'s budget
 * lasts, a recovery is posted through [schedule] (the player's own thread in
 * prod, a capturing list in tests) and the engine surfaces
 * [PlayerState.Reconnecting] with the attempt number; a spent budget
 * surfaces [PlayerState.Error] with a displayable cause. Every attempt is
 * written to the playback health [log] (contract C13).
 *
 * Timers are part of the connection state. Every event — a new load, stop,
 * release ([reset]), an error, a stall, a drop, READY — bumps the [epoch],
 * so whatever was armed before it (a retry, the stable-playback budget
 * restore) can never fire on the next stream, re-prepare a stopped pipeline
 * or touch a released player. Retirement is an epoch check inside the posted
 * closure — the scheduler seam stays a plain post with no cancel handle.
 */
@StateMachine("Engine connection")
class EngineReconnector(
    private val player: ExoPlayer,
    private val policy: ReconnectPolicy,
    private val schedule: (Long, () -> Unit) -> Unit,
    private val log: (String) -> Unit = {},
) {
    /** Bumped by every connection event; a posted closure fires only while its epoch is current. */
    private var epoch = 0

    /** Fresh budget AND nothing pending — every new stream / stop / release. */
    fun reset() {
        policy.reset()
        epoch++
    }

    /** The state to surface for [error]; arms the retry when the budget allows. */
    fun onError(error: PlaybackException): PlayerState =
        recover(PlaybackFailure.describe(error)) {
            // A live-window overrun rejoins the edge first; otherwise just re-prepare.
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) player.seekToDefaultPosition()
            player.prepare()
        }

    /**
     * A silently wedged stream (stall watchdog, no error event): the wedged
     * pipeline must be dropped before re-preparing — plain prepare() is a
     * no-op on a non-idle player — so the retry stops, rejoins the live edge
     * (finite archives keep their position) and prepares again.
     */
    fun onStall(): PlayerState = recover(PlaybackFailure.STALLED, ::restart)

    /** A live stream reported ENDED: a clean EOF is a drop, not the end (contract C5). */
    fun onDrop(): PlayerState = recover(PlaybackFailure.DROPPED, ::restart)

    /**
     * READY arms the budget restore: after [STABLE_MS] without another
     * event the spent attempts are forgiven (C13 "resets after 30 s of
     * stable playback"). An error inside that window retires the restore.
     */
    fun onReady() {
        arm(STABLE_MS) {
            policy.reset()
            log("reconnect budget restored after ${STABLE_MS}ms stable")
        }
    }

    private fun restart() {
        player.stop()
        if (player.isCurrentMediaItemLive) player.seekToDefaultPosition()
        player.prepare()
    }

    private fun recover(
        cause: String,
        action: () -> Unit,
    ): PlayerState {
        val step = policy.next()
        if (step == null) {
            log("reconnect budget spent: $cause")
            epoch++
            return PlayerState.Error(cause)
        }
        log("reconnect ${step.number}/${step.of} in ${step.delayMs}ms: $cause")
        arm(step.delayMs, action)
        return PlayerState.Reconnecting(step.number, step.of)
    }

    private fun arm(
        delayMs: Long,
        action: () -> Unit,
    ) {
        val armed = ++epoch
        schedule(delayMs) { if (armed == epoch) action() }
    }

    companion object {
        /** Uninterrupted playback that earns the budget back (contract C13). */
        const val STABLE_MS = 30_000L
    }
}
