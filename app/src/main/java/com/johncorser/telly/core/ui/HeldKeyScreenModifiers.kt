package com.johncorser.telly.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.johncorser.telly.core.input.HoldKeyDetector
import com.johncorser.telly.core.input.KeyReleasePairing

/**
 * The OK keys tv-material's Surface clicks on (`AcceptableKeys`): the two
 * modifiers below sit in front of it on the same node and decide which of
 * those events it may see.
 */
private fun KeyEvent.isOk(): Boolean = key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

/**
 * Swallows an OK RELEASE whose press this node never saw ([KeyReleasePairing]).
 * Applied by the appear-time focus grab: the node that takes focus while
 * OK is still held is exactly the one the orphan release would click.
 */
@Composable
fun Modifier.pairedOkRelease(): Modifier {
    val pairing = remember { KeyReleasePairing() }
    return this
        .onFocusChanged { if (!it.isFocused) pairing.reset() }
        .onPreviewKeyEvent { event ->
            event.isOk() && pairing.orphan(event.type == KeyEventType.KeyDown, event.nativeKeyEvent.repeatCount)
        }
}

/**
 * Long-OK for a clickable row WITHOUT Surface's own `onLongClick`: that
 * implementation flags the row on the first auto-repeat and only clears the
 * flag on the NEXT release it sees — when the release lands on the sheet the
 * hold opened (and is swallowed there), the row eats its next tap. Here the
 * shared [HoldKeyDetector] fires [onHold] once on the first repeat and this
 * node consumes every later repeat and the release itself, so Surface sees
 * one press and (for a short tap) one release — nothing else.
 */
@Composable
fun Modifier.holdOk(onHold: () -> Unit): Modifier {
    val detector = remember { HoldKeyDetector(TAP, HOLD) }
    return onPreviewKeyEvent { event ->
        when {
            !event.isOk() -> false
            event.type != KeyEventType.KeyDown -> detector.onUp() == null
            else -> {
                val repeat = event.nativeKeyEvent.repeatCount
                if (detector.onDown(repeat) == HOLD) onHold()
                repeat > 0
            }
        }
    }
}

private const val TAP = "tap"
private const val HOLD = "hold"
