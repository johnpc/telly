package com.johncorser.telly.features.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The playback session record behind the Stream-info overlay. */
class PlaybackStatsTest {
    private var nowMs = 0L
    private val recorded = mutableListOf<PlaybackSessionSummary>()
    private val stats = PlaybackStats({ nowMs }, recorded::add)

    @Test
    fun `a tune starts a fresh session`() {
        stats.onDroppedFrames(9)
        stats.onLoad("http://s.example/1.ts")

        assertEquals("http://s.example/1.ts", stats.session.value.streamUrl)
        assertEquals(0, stats.session.value.droppedFrames)
        assertEquals(0, stats.session.value.rebuffers)
    }

    @Test
    fun `the first frame after a load measures time to first frame`() {
        stats.onLoad("http://s.example/1.ts")
        nowMs = 1_250
        stats.onFrameRendered()
        nowMs = 4_000
        stats.onFrameRendered()

        assertEquals(1_250, stats.session.value.timeToFirstFrameMs)
    }

    @Test
    fun `a frame before any load does not measure anything`() {
        stats.onFrameRendered()

        assertEquals(0, stats.session.value.timeToFirstFrameMs)
    }

    @Test
    fun `returning out of playing counts one rebuffer`() {
        stats.onLoad("http://s.example/1.ts")
        stats.onPlaying(true)
        stats.onPlaying(false)
        stats.onPlaying(true)
        stats.onPlaying(false)

        assertEquals(2, stats.session.value.rebuffers)
    }

    @Test
    fun `buffering before the first playing is not a rebuffer`() {
        stats.onLoad("http://s.example/1.ts")
        stats.onPlaying(false)
        stats.onPlaying(false)

        assertEquals(0, stats.session.value.rebuffers)
    }

    @Test
    fun `formats, container, dropped frames and errors accumulate`() {
        stats.onLoad("http://s.example/1.ts")
        stats.onContainer("video/mp2t")
        stats.onVideoFormat("video/avc", 1280, 720, 2_500_000)
        stats.onAudioFormat("audio/mp4a-latm")
        stats.onDroppedFrames(4)
        stats.onDroppedFrames(7)
        stats.onError("ERROR_CODE_IO_BAD_HTTP_STATUS")

        val session = stats.session.value
        assertEquals("video/mp2t", session.container)
        assertEquals("1280x720", session.resolution)
        assertEquals("2500 kbps", session.bitrateText)
        assertEquals("video/avc / audio/mp4a-latm", session.codecs)
        assertEquals(11, session.droppedFrames)
        assertEquals("ERROR_CODE_IO_BAD_HTTP_STATUS", session.lastErrorCode)
    }

    @Test
    fun `an unknown format leaves the previous values alone`() {
        stats.onLoad("http://s.example/1.ts")
        stats.onVideoFormat("video/avc", 1920, 1080, 4_000_000)
        stats.onVideoFormat(null, 0, 0, 0)

        assertEquals("1920x1080", stats.session.value.resolution)
        assertEquals("video/avc", stats.session.value.videoCodec)
    }

    @Test
    fun `an empty session renders em-dashes, never nulls`() {
        val lines = PlaybackSessionSummary().lines()

        assertTrue(lines.any { it == "Resolution: —" })
        assertTrue(lines.any { it == "Bitrate: —" })
        assertTrue(lines.any { it == "Last error: none" })
        assertEquals(10, lines.size)
    }

    @Test
    fun `the summary redacts the stream url`() {
        stats.onLoad("http://h.example/live/bob/s3cret/7.ts")

        assertEquals("http://h.example/live/REDACTED/REDACTED/7.ts", stats.session.value.redactedUrl)
        assertTrue(stats.session.value.lines().none { it.contains("s3cret") })
    }

    @Test
    fun `every update reaches the sink`() {
        stats.onLoad("http://s.example/1.ts")
        stats.onDroppedFrames(1)

        assertEquals(2, recorded.size)
        assertEquals(1, recorded.last().droppedFrames)
    }

    @Test
    fun `the session log keeps the last real session and ignores empty ones`() {
        val log = PlaybackSessionLog()
        assertNull(log.last.value)

        log.record(PlaybackSessionSummary())
        assertNull(log.last.value)

        log.record(PlaybackSessionSummary(streamUrl = "http://s.example/1.ts"))
        log.record(PlaybackSessionSummary(streamUrl = "http://s.example/2.ts"))

        assertEquals("http://s.example/2.ts", log.last.value?.streamUrl)
    }
}
