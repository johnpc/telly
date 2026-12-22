package com.johncorser.telly.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import com.johncorser.telly.core.design.TELLY_PROGRESS_TRACK

/**
 * Playback widgets shared by the info overlay and the channel panel (rows
 * and overlay must not duplicate each other — jscpd threshold is 0).
 */
private const val PERMILLE = 1000f

/** TiviMate progress line: grey track, accent/grey fill, optional thumb. */
@Composable
fun TellyScreenProgressBar(
    permille: Int,
    modifier: Modifier = Modifier,
    thumb: Boolean = false,
    fill: Color = LocalAccentColor.current,
    thickness: Dp = 2.dp,
) {
    val fraction = permille / PERMILLE
    Box(modifier.testTag("progress-bar"), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(thickness)
                .background(Color(TELLY_PROGRESS_TRACK)),
        )
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(thickness)
                .background(fill),
        )
        if (thumb) {
            Box(Modifier.fillMaxWidth(fraction), contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(fill, CircleShape),
                )
            }
        }
    }
}

/**
 * Channel-logo tile (corners + fill from Appearance -> Logos). The initials
 * are the FALLBACK, shown only until Coil reports the logo loaded: drawn
 * underneath the image they showed through every transparent PNG (issue
 * #12 — "placeholder text is still visible behind them").
 */
@Composable
fun TellyScreenLogoTile(
    logoUrl: String?,
    name: String,
    size: Dp,
    modifier: Modifier = Modifier,
    width: Dp = size,
) {
    val style = LocalLogoStyle.current
    var image by remember(logoUrl) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    Box(
        modifier
            .size(width = width, height = size)
            .clip(RoundedCornerShape(style.cornerDp.dp))
            .background(Color(style.background)),
        contentAlignment = Alignment.Center,
    ) {
        if (image !is AsyncImagePainter.State.Success) {
            Text(
                text = initialsOf(name),
                color = Color.White,
                fontSize = (size.value / 3).sp,
                modifier = Modifier.testTag("logo-initials"),
            )
        }
        logoUrl?.let {
            AsyncImage(
                model = it,
                contentDescription = "$name logo",
                modifier = Modifier.fillMaxSize(),
                onState = { state -> image = state },
            )
        }
    }
}

private fun initialsOf(name: String): String =
    name
        .split(' ')
        .filter { it.isNotBlank() }
        .take(2)
        .map { it.first().uppercaseChar() }
        .joinToString("")
