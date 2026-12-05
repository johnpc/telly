package com.johncorser.telly.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/**
 * The app's indeterminate spinner: a rotating 270° arc (tv-material ships
 * no progress indicator). Shared by the fullscreen buffering indicator; the
 * wizard and settings rows draw the same arc at their own sizes.
 */
@Composable
fun TellyScreenSpinner(
    size: Dp,
    stroke: Dp,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val angle by rememberInfiniteTransition(label = "spinner")
        .animateFloat(
            initialValue = 0f,
            targetValue = FULL_TURN,
            animationSpec = infiniteRepeatable(tween(SPIN_MS, easing = LinearEasing)),
            label = "angle",
        )
    Canvas(modifier.size(size)) {
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = ARC_SWEEP,
            useCenter = false,
            style = Stroke(width = stroke.toPx(), cap = StrokeCap.Round),
        )
    }
}

private const val SPIN_MS = 1_000
private const val FULL_TURN = 360f
private const val ARC_SWEEP = 270f
