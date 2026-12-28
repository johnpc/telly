package com.johncorser.telly.features.player

import android.view.LayoutInflater
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.johncorser.telly.R

/**
 * Thin AndroidView host for Media3's PlayerView; zero controller chrome.
 * [textureView] renders through a TextureView instead of the default
 * SurfaceView — multiview panes need it because stacked SurfaceViews exhaust
 * the TV's hardware overlay planes and go black (surface_type is XML-only, so
 * the TextureView path inflates a layout). The view keeps the screen on
 * while the engine's [ScreenHold] is held (issue #21).
 */
@Composable
fun PlayerScreenSurface(
    engine: Media3PlayerEngine,
    modifier: Modifier = Modifier,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    textureView: Boolean = false,
) {
    val state by engine.state.collectAsState()
    val paused by engine.paused.collectAsState()
    val hold = ScreenHold.of(state, paused)
    AndroidView(
        modifier = modifier,
        factory = { context ->
            val view =
                if (textureView) {
                    LayoutInflater.from(context).inflate(R.layout.player_texture_surface, null) as PlayerView
                } else {
                    PlayerView(context)
                }
            view.apply {
                useController = false
                // Seamless zap: keep the old channel's frame while the next
                // stream tunes — no black gap (round3 P0 item 2).
                setKeepContentOnPlayerReset(true)
            }
        },
        update = {
            it.player = engine.player
            it.resizeMode = resizeMode
            hold.applyTo(it)
        },
        // The guide and fullscreen surfaces share one engine across their
        // crossfade; a departing view must let go of the still-live player
        // (listener + surface) instead of relying on the engine's release.
        onRelease = {
            it.player = null
            ScreenHold.Released.applyTo(it)
        },
    )
}
