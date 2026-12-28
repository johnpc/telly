package com.johncorser.telly.features.player

import android.view.View
import com.johncorser.telly.core.state.StateMachine

/**
 * Whether a player surface keeps the TV awake (issue #21: Fire OS slept
 * after ~5 min of live playback with no remote input, because nothing held
 * the screen). DERIVED from the engine's connection state and the user
 * pause: held while video is flowing or about to flow again (Playing,
 * Buffering, Reconnecting), released when paused, idle, ended or failed.
 * A surface that leaves the screen detaches its view, and the window stops
 * counting that view's hold with it, so leaving the player releases too.
 */
@StateMachine("Screen hold")
enum class ScreenHold {
    Held,
    Released,
    ;

    /** Writes this hold onto [view] (`View.keepScreenOn` — the window's KEEP_SCREEN_ON). */
    fun applyTo(view: View) {
        view.keepScreenOn = this == Held
    }

    companion object {
        fun of(
            state: PlayerState,
            paused: Boolean,
        ): ScreenHold = if (!paused && flowing(state)) Held else Released

        private fun flowing(state: PlayerState): Boolean =
            when (state) {
                PlayerState.Playing, PlayerState.Buffering, is PlayerState.Reconnecting -> true
                PlayerState.Idle, PlayerState.Ended, is PlayerState.Error -> false
            }
    }
}
