package com.johncorser.telly.features.playback

import com.johncorser.telly.core.state.StateMachine
import com.johncorser.telly.features.groups.GroupToolSession
import com.johncorser.telly.features.playback.tracks.TrackPickerKind
import com.johncorser.telly.features.playlist.db.ChannelEntity

/** Which layer currently covers the fullscreen video. */
@StateMachine("Fullscreen overlay")
sealed interface PlaybackOverlay {
    /** Bare playback: zero chrome (capture 33). */
    data object None : PlaybackOverlay

    /** Bottom info overlay with programme data + shortcut cards (capture 34). */
    data object Info : PlaybackOverlay

    /** Info overlay expanded with the transport row (round3-ref 03b). */
    data object InfoTransport : PlaybackOverlay

    /** Compact channel-change overlay while the new stream tunes (round3-ref 10). */
    data object ZapInfo : PlaybackOverlay

    /** Bottom icon quick-bar from long-OK / MENU at fullscreen (round3-ref 07/08). */
    data object QuickBar : PlaybackOverlay

    /** Channel list panel over the dimmed video (captures 36/47). */
    data object Panel : PlaybackOverlay

    /** Right-side sheet from long-OK on a panel row (round3-ref 05). */
    data class ChannelMenu(
        val channelId: Long,
    ) : PlaybackOverlay

    /** A screen pushed on top of another overlay; BACK pops to [back]. */
    sealed interface Pushed : PlaybackOverlay {
        val back: PlaybackOverlay
    }

    /** Branded placeholder for menu entries whose feature is a later slice. */
    data class ComingSoon(
        val feature: String,
        override val back: PlaybackOverlay = None,
    ) : Pushed

    /** The sheet's "Program description": the airing programme's synopsis. */
    data class Description(
        val title: String,
        val text: String,
        override val back: PlaybackOverlay = None,
    ) : Pushed

    /**
     * "Channel options" pane, live §41 rows (capture 41). It replaces the
     * sheet (ref-round6 §A), so [back] is the panel, not the channel menu.
     */
    data class ChannelOptions(
        val channel: ChannelEntity,
        override val back: PlaybackOverlay = None,
    ) : Pushed

    /** "Stop recording?" GuidedStep from a second Record (recording slice). */
    data class RecordingStop(
        val recordingId: Long,
        val channelName: String,
        override val back: PlaybackOverlay = None,
    ) : Pushed

    /** The custom-recording form (channel prefilled in the sheet's menu). */
    data class CustomRecording(
        override val back: PlaybackOverlay = None,
    ) : Pushed

    /** The sheet's Block/Unblock PIN dialog; BACK cancels back to the sheet. */
    data class BlockPin(
        val channel: ChannelEntity,
        val mode: BlockPinMode,
        override val back: PlaybackOverlay = None,
    ) : Pushed

    /**
     * Quick-bar track picker dialog (video / audio / audio-sync / CC,
     * ux-spec §3.14). Sticky — BACK or a pick closes it.
     */
    data class TrackPicker(
        val kind: TrackPickerKind,
        override val back: PlaybackOverlay = None,
    ) : Pushed

    /**
     * "Stream info": the tuned stream's format + health facts (telly
     * addition). Sticky, and BACK returns to bare playback like the
     * quick-bar's track pickers do.
     */
    data class StreamInfo(
        override val back: PlaybackOverlay = None,
    ) : Pushed

    /** A pushed group/bulk tool screen (Create group, Assign EPG, …). */
    data class GroupTool(
        val session: GroupToolSession,
        override val back: PlaybackOverlay = None,
    ) : Pushed
}

/** D-pad / media keys playback reacts to (mapped from KeyEvents in the UI). */
enum class PlaybackKey {
    OK,
    LONG_OK,
    MENU,
    BACK,
    UP,
    DOWN,
    LEFT,
    RIGHT,
    CHANNEL_UP,
    CHANNEL_DOWN,
    REWIND,
    FAST_FORWARD,
}
