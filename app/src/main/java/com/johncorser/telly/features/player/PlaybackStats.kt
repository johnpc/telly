package com.johncorser.telly.features.player

import com.johncorser.telly.core.state.StateMachine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Accumulates one engine's [PlaybackSessionSummary]: a tune starts a fresh
 * session, the first rendered frame measures time-to-first-frame, a
 * Playing → Buffering transition counts a rebuffer, formats and errors fill
 * in as Media3 reports them. Plain logic (clock injected, no Media3 types)
 * so the fake engine in tests drives it exactly like the real one;
 * [sink] publishes every finished update so the diagnostics report can read
 * the last session of a channel after playback moved on.
 */
@StateMachine("Playback session stats")
class PlaybackStats(
    private val clock: () -> Long,
    private val sink: (PlaybackSessionSummary) -> Unit = {},
) {
    private val mutable = MutableStateFlow(PlaybackSessionSummary())

    /** Null until the first tune — never a `0 = never` clock sentinel. */
    private var loadedAtMs: Long? = null
    private var playing = false

    /** The session of the stream playing now (empty before the first tune). */
    val session: StateFlow<PlaybackSessionSummary> = mutable.asStateFlow()

    fun onLoad(
        streamUrl: String,
        channelName: String = "",
    ) {
        loadedAtMs = clock()
        playing = false
        publish(PlaybackSessionSummary(channelName = channelName, streamUrl = streamUrl))
    }

    /** A rendered frame; the first one after a load is the time-to-first-frame. */
    fun onFrameRendered() {
        val since = loadedAtMs ?: return
        if (mutable.value.timeToFirstFrameMs > 0) return
        update { it.copy(timeToFirstFrameMs = clock() - since) }
    }

    /** Engine state: a return to buffering after playing is a rebuffer. */
    fun onPlaying(isPlaying: Boolean) {
        if (!isPlaying && playing) update { it.copy(rebuffers = it.rebuffers + 1) }
        playing = isPlaying
    }

    fun onVideoFormat(
        codec: String?,
        width: Int,
        height: Int,
        bitrate: Int,
    ) = update {
        it.copy(
            videoCodec = codec ?: it.videoCodec,
            width = if (width > 0) width else it.width,
            height = if (height > 0) height else it.height,
            bitrate = if (bitrate > 0) bitrate else it.bitrate,
        )
    }

    fun onAudioFormat(codec: String?) = update { it.copy(audioCodec = codec ?: it.audioCodec) }

    /** The container the media source sniffed ("HLS", "MPEG-TS", "MP4"). */
    fun onContainer(container: String) = update { it.copy(container = container) }

    fun onDroppedFrames(count: Int) = update { it.copy(droppedFrames = it.droppedFrames + count) }

    fun onError(errorCodeName: String) = update { it.copy(lastErrorCode = errorCodeName) }

    private fun update(change: (PlaybackSessionSummary) -> PlaybackSessionSummary) {
        mutable.update(change)
        sink(mutable.value)
    }

    private fun publish(next: PlaybackSessionSummary) {
        mutable.value = next
        sink(next)
    }
}

/**
 * The last session any engine recorded, so the settings diagnostics report
 * can quote playback after the player screen is gone. One [shared] instance
 * per process (the `PipState.shared` idiom): every engine writes into it and
 * the newest real session wins; tests use their own instance.
 */
class PlaybackSessionLog {
    private val mutable = MutableStateFlow<PlaybackSessionSummary?>(null)

    val last: StateFlow<PlaybackSessionSummary?> = mutable.asStateFlow()

    fun record(summary: PlaybackSessionSummary) {
        if (summary.streamUrl.isNotEmpty()) mutable.value = summary
    }

    companion object {
        /** The log every real engine feeds (the diagnostics report reads it). */
        val shared = PlaybackSessionLog()
    }
}
