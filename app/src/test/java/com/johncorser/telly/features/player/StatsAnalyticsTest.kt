package com.johncorser.telly.features.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.analytics.AnalyticsListener
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Media3 adapter that fills the Stream-info overlay. */
@RunWith(RobolectricTestRunner::class)
class StatsAnalyticsTest {
    private var nowMs = 0L
    private val stats = PlaybackStats({ nowMs })
    private val analytics = StatsAnalytics(stats)
    private val at = mockk<AnalyticsListener.EventTime>(relaxed = true)

    private fun videoFormat(
        bitrate: Int = Format.NO_VALUE,
        average: Int = Format.NO_VALUE,
        peak: Int = Format.NO_VALUE,
    ): Format =
        Format
            .Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setContainerMimeType(MimeTypes.VIDEO_MP2T)
            .setWidth(1_280)
            .setHeight(720)
            .setAverageBitrate(average)
            .setPeakBitrate(peak)
            .apply { if (bitrate != Format.NO_VALUE) setAverageBitrate(bitrate) }
            .build()

    @Test
    fun `a tune, its first frame and its formats land in the session`() {
        analytics.onMediaItemTransition(at, MediaItem.fromUri(Uri.parse("http://h.example/live/u/p/7.ts")), 0)
        nowMs = 850
        analytics.onRenderedFirstFrame(at, Any(), 0)
        analytics.onVideoInputFormatChanged(at, videoFormat(average = 2_500_000), null)
        analytics.onAudioInputFormatChanged(
            at,
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build(),
            null,
        )

        val session = stats.session.value
        assertEquals("http://h.example/live/REDACTED/REDACTED/7.ts", session.redactedUrl)
        assertEquals(850, session.timeToFirstFrameMs)
        assertEquals("1280x720", session.resolution)
        assertEquals("2500 kbps", session.bitrateText)
        assertEquals("video/mp2t", session.container)
        assertEquals("video/avc / audio/mp4a-latm", session.codecs)
    }

    @Test
    fun `a media item with no uri still starts a session`() {
        analytics.onMediaItemTransition(at, null, 0)

        assertEquals("", stats.session.value.streamUrl)
    }

    @Test
    fun `READY then BUFFERING counts a rebuffer, dropped frames accumulate`() {
        analytics.onMediaItemTransition(at, MediaItem.fromUri(Uri.parse("http://h.example/1.ts")), 0)
        analytics.onPlaybackStateChanged(at, Player.STATE_READY)
        analytics.onPlaybackStateChanged(at, Player.STATE_BUFFERING)
        analytics.onPlaybackStateChanged(at, Player.STATE_READY)
        analytics.onDroppedVideoFrames(at, 12, 1_000)

        assertEquals(1, stats.session.value.rebuffers)
        assertEquals(12, stats.session.value.droppedFrames)
    }

    @Test
    fun `a player error is recorded by its code name`() {
        analytics.onPlayerError(
            at,
            PlaybackException("boom", null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS),
        )

        assertEquals("ERROR_CODE_IO_BAD_HTTP_STATUS", stats.session.value.lastErrorCode)
    }

    @Test
    fun `the peak bitrate is used when no average is declared`() {
        analytics.onVideoInputFormatChanged(at, videoFormat(peak = 6_000_000), null)

        assertEquals("6000 kbps", stats.session.value.bitrateText)
    }

    @Test
    fun `an undeclared bitrate reads as unknown`() {
        analytics.onVideoInputFormatChanged(at, videoFormat(average = C.RATE_UNSET_INT), null)

        assertEquals(PlaybackSessionSummary.UNKNOWN, stats.session.value.bitrateText)
    }
}
