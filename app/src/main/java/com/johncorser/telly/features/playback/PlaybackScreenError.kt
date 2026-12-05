package com.johncorser.telly.features.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.johncorser.telly.core.design.TELLY_BUTTON_RESTING
import com.johncorser.telly.core.design.TELLY_ERROR_TEXT
import com.johncorser.telly.core.design.TELLY_OVERLAY_CARD
import com.johncorser.telly.core.input.HoldKeyDetector
import com.johncorser.telly.core.ui.FocusScreenDefaults
import com.johncorser.telly.core.ui.TellyScreenWhiteText
import com.johncorser.telly.core.ui.focusOnAppear

/**
 * The spent-budget / dead-stream affordance (stream-resilience contract
 * C6/C8): a centered card naming the cause ("HTTP 503", "Connection timed
 * out") with a focused Retry button. It stands in for the key anchor while
 * it is up, so every key except OK still reaches the playback key map —
 * CH± zaps away, MENU opens the quick-bar, UP/DOWN the info overlay (C14:
 * a failure never blocks input). OK is the button's own click = Retry.
 */
@Composable
internal fun PlaybackScreenError(
    message: String,
    onRetry: () -> Unit,
    onKey: (PlaybackKey) -> Boolean,
) {
    val detector = remember { HoldKeyDetector(PlaybackKey.OK, PlaybackKey.LONG_OK) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Color(TELLY_OVERLAY_CARD))
                .padding(horizontal = 28.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TellyScreenWhiteText("Playback error", fontSize = 18.sp)
            Spacer(Modifier.height(ROW_GAP))
            Text(text = message, color = Color(TELLY_ERROR_TEXT), fontSize = 14.sp)
            Spacer(Modifier.height(ROW_GAP))
            Surface(
                onClick = onRetry,
                modifier = Modifier.focusOnAppear().onKeyEvent { forwardKey(it, detector, onKey) },
                shape = FocusScreenDefaults.shape(),
                scale = FocusScreenDefaults.scale(),
                colors = FocusScreenDefaults.colors(restingContainer = Color(TELLY_BUTTON_RESTING)),
            ) {
                Text(text = "Retry", fontSize = 15.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            }
        }
    }
}

private val ROW_GAP = 12.dp

/** OK belongs to the button (click = Retry); everything else is a playback key. */
private fun forwardKey(
    event: KeyEvent,
    detector: HoldKeyDetector<PlaybackKey>,
    onKey: (PlaybackKey) -> Boolean,
): Boolean {
    if (event.key == Key.DirectionCenter || event.key == Key.Enter) return false
    return mapKeyEvent(event, detector)?.let(onKey) ?: false
}
