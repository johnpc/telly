package com.johncorser.telly.features.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.johncorser.telly.core.design.TELLY_BADGE_FILL
import com.johncorser.telly.core.ui.TellyScreenSpinner
import com.johncorser.telly.core.ui.TellyScreenWhiteText
import com.johncorser.telly.features.player.PlayerState

/**
 * The stream's health over the fullscreen video (stream-resilience contract
 * C3/C4): a centered spinner whenever the player is waiting for data —
 * buffering at a tune or a stall, and all through a reconnect — plus the
 * top-start "Reconnecting n/N" pill while the engine re-prepares with
 * backoff. Both vanish the moment the stream is READY; a spent budget
 * swaps them for the error card with Retry (PlaybackScreenError).
 */
@Composable
internal fun PlaybackScreenHealth(state: PlayerState) {
    if (state == PlayerState.Buffering || state is PlayerState.Reconnecting) PlaybackScreenBuffering()
    if (state is PlayerState.Reconnecting) PlaybackScreenReconnecting(state)
}

/** TiviMate shows a plain spinner while a stream buffers; so does telly. */
@Composable
private fun PlaybackScreenBuffering() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        TellyScreenSpinner(
            size = 48.dp,
            stroke = 4.dp,
            color = Color.White,
            modifier = Modifier.semantics { contentDescription = BUFFERING_DESCRIPTION },
        )
    }
}

@Composable
private fun PlaybackScreenReconnecting(state: PlayerState.Reconnecting) {
    Box(Modifier, contentAlignment = Alignment.TopStart) {
        Box(
            Modifier
                .padding(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(TELLY_BADGE_FILL))
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            TellyScreenWhiteText("Reconnecting ${state.attempt}/${state.of}", fontSize = 15.sp)
        }
    }
}

/** Semantics the acceptance suite reads the spinner by. */
internal const val BUFFERING_DESCRIPTION = "Buffering"
