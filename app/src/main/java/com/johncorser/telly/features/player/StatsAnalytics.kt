package com.johncorser.telly.features.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener

/**
 * Feeds Media3's analytics callbacks into [PlaybackStats] — the ONE adapter
 * behind the "Stream info" overlay, so the engine itself stays free of
 * statistics bookkeeping and a fake engine can drive [PlaybackStats]
 * directly in tests.
 */
@UnstableApi
class StatsAnalytics(
    private val stats: PlaybackStats,
) : AnalyticsListener {
    override fun onMediaItemTransition(
        eventTime: AnalyticsListener.EventTime,
        mediaItem: MediaItem?,
        reason: Int,
    ) = stats.onLoad(mediaItem?.localConfiguration?.uri?.toString().orEmpty())

    override fun onRenderedFirstFrame(
        eventTime: AnalyticsListener.EventTime,
        output: Any,
        renderTimeMs: Long,
    ) = stats.onFrameRendered()

    override fun onPlaybackStateChanged(
        eventTime: AnalyticsListener.EventTime,
        state: Int,
    ) = stats.onPlaying(state == Player.STATE_READY)

    override fun onVideoInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        stats.onVideoFormat(format.sampleMimeType, format.width, format.height, bitrateOf(format))
        format.containerMimeType?.let(stats::onContainer)
    }

    override fun onAudioInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) = stats.onAudioFormat(format.sampleMimeType)

    override fun onDroppedVideoFrames(
        eventTime: AnalyticsListener.EventTime,
        droppedFrames: Int,
        elapsedMs: Long,
    ) = stats.onDroppedFrames(droppedFrames)

    override fun onPlayerError(
        eventTime: AnalyticsListener.EventTime,
        error: PlaybackException,
    ) = stats.onError(error.errorCodeName)

    /** The declared bitrate when the manifest has one, else average/peak. */
    private fun bitrateOf(format: Format): Int =
        listOf(format.bitrate, format.averageBitrate, format.peakBitrate)
            .firstOrNull { it > 0 && it != Format.NO_VALUE && it != C.RATE_UNSET_INT }
            ?: 0
}
