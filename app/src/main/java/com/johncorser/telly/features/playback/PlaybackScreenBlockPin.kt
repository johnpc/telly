package com.johncorser.telly.features.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.johncorser.telly.features.panel.ChannelPanelScreenPin
import com.johncorser.telly.features.player.PlayerState

/**
 * The blocked-channel PIN prompts over fullscreen playback, both reusing
 * the panel's centered PIN card: the tune gate (zap / panel row / restore
 * of a blocked channel) and the sheet's Block/Unblock confirmation.
 */
@Composable
internal fun PlaybackScreenBlockGate(
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
    keyboard: Boolean = false,
) {
    ChannelPanelScreenPin(onSubmit = onSubmit, onDismiss = onDismiss, keyboard = keyboard)
}

/** The sheet's Block/Unblock PIN dialog; BACK pops back like any pushed screen. */
@Composable
internal fun PlaybackScreenBlockPinDialog(
    viewModel: PlaybackViewModel,
    dialog: PlaybackOverlay.BlockPin,
) {
    ChannelPanelScreenPin(
        onSubmit = viewModel.menu::submitBlockPin,
        title = dialog.mode.title,
        keyboard = viewModel.panel.keyboardPin,
    )
}

/**
 * Everything over the video surface: the key anchor at bare playback, the
 * active overlay, and — over it all — the blocked-channel tune-gate PIN
 * (zap / panel row / restore of a blocked channel).
 */
@Composable
internal fun PlaybackScreenChrome(
    viewModel: PlaybackViewModel,
    overlay: PlaybackOverlay,
    blockPromptOpen: Boolean,
) {
    val bare = overlay == PlaybackOverlay.None || overlay == PlaybackOverlay.ZapInfo
    val playerState by viewModel.playerState.collectAsState()
    if (bare && !blockPromptOpen) {
        // A failed stream swaps the invisible key anchor for the error card:
        // its Retry button owns focus and forwards every other key.
        when (val failure = playerState) {
            is PlayerState.Error ->
                PlaybackScreenError(failure.message, onRetry = viewModel::retryPlayback, onKey = viewModel::onKey)
            else -> PlaybackScreenKeyAnchor(onKey = viewModel::onKey)
        }
    }
    PlaybackScreenOverlays(viewModel, overlay)
    if (blockPromptOpen) {
        PlaybackScreenBlockGate(
            onSubmit = viewModel.blockPrompt::submit,
            onDismiss = viewModel.blockPrompt::dismiss,
            keyboard = viewModel.panel.keyboardPin,
        )
    }
}
