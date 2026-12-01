package com.johncorser.telly.features.diagnostics

import com.johncorser.telly.features.player.PlaybackSessionSummary
import com.johncorser.telly.features.playlist.FetchProbe
import com.johncorser.telly.features.playlist.M3uParseStats
import com.johncorser.telly.features.playlist.PlaylistLoadFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pasteable report: every fact present, every credential redacted. */
class DiagnosticsReportTest {
    private val environment =
        DiagnosticsEnvironment(
            appVersionName = "0.2.0",
            appVersionCode = 2,
            androidVersion = "16 (API 36)",
            deviceModel = "NVIDIA SHIELD Android TV",
        )

    private val probe =
        FetchProbe(
            sourceUrl = "http://h.example/get.php?username=bob&password=s3cret&type=m3u_plus",
            finalUrl = "http://cdn.example/live/bob/s3cret/list.m3u",
            status = 200,
            contentType = "audio/x-mpegurl",
            bytes = 4_096,
            elapsedMs = 1_234,
            userAgent = "telly-agent",
        )

    private val parse =
        M3uParseStats(
            hasHeader = true,
            extinfCount = 33,
            channelCount = 31,
            vodCount = 2,
            groupCount = 4,
            hasUrlTvg = true,
            firstLines =
                listOf(
                    "#EXTM3U url-tvg=\"http://e.example/epg.xml?token=abc\"",
                    "#EXTINF:-1 tvg-id=\"one\",News One",
                    "http://h.example/live/bob/s3cret/1.ts",
                ),
        )

    private fun diagnostics(
        failure: PlaylistLoadFailure? = null,
        playback: PlaybackSessionSummary? = null,
    ) = PlaylistDiagnostics(
        environment = environment,
        generatedAtMs = 1_796_119_200_000,
        playlistName = "Living room",
        sourceUrl = probe.sourceUrl,
        probe = probe,
        parse = parse,
        failure = failure,
        epgStatus = "Updated Dec 1, 09:00",
        playlistStatus = "Updated Dec 1, 09:05",
        playback = playback,
    )

    @Test
    fun `the report carries app, device and a utc timestamp`() {
        val lines = DiagnosticsReport.lines(diagnostics())

        assertEquals("telly playlist diagnostics", lines.first())
        assertTrue(lines.contains("App: 0.2.0 (2)"))
        assertTrue(lines.contains("Device: NVIDIA SHIELD Android TV, Android 16 (API 36)"))
        assertTrue(lines.contains("Generated: 2026-12-01 10:00:00 UTC"))
        assertTrue(lines.contains("Playlist: Living room"))
    }

    @Test
    fun `the round trip facts are all present`() {
        val lines = DiagnosticsReport.lines(diagnostics())

        assertTrue(lines.contains("HTTP status: 200"))
        assertTrue(lines.contains("Content-Type: audio/x-mpegurl"))
        assertTrue(lines.contains("Bytes: 4096"))
        assertTrue(lines.contains("Elapsed: 1234ms"))
        assertTrue(lines.contains("User-Agent: telly-agent"))
    }

    @Test
    fun `the parse facts are all present`() {
        val lines = DiagnosticsReport.lines(diagnostics())

        assertTrue(lines.contains("#EXTM3U present: yes"))
        assertTrue(lines.contains("EXTINF count: 33"))
        assertTrue(lines.contains("Channels parsed: 31"))
        assertTrue(lines.contains("VOD entries parsed: 2"))
        assertTrue(lines.contains("Groups: 4"))
        assertTrue(lines.contains("url-tvg present: yes"))
        assertTrue(lines.contains("First 3 lines:"))
    }

    @Test
    fun `no credential survives anywhere in the report`() {
        val text = DiagnosticsReport.text(diagnostics(playback = session()))

        assertFalse(text, text.contains("s3cret"))
        assertFalse(text, text.contains("username=bob"))
        assertFalse(text, text.contains("token=abc"))
        assertTrue(
            text,
            text.contains("Source URL: http://h.example/get.php?username=REDACTED&password=REDACTED&type=m3u_plus"),
        )
        assertTrue(text, text.contains("Final URL: http://cdn.example/live/REDACTED/REDACTED/list.m3u"))
        assertTrue(text, text.contains("  http://h.example/live/REDACTED/REDACTED/1.ts"))
    }

    @Test
    fun `a clean load reports no failure`() {
        assertTrue(DiagnosticsReport.lines(diagnostics()).contains("Failure: none"))
    }

    @Test
    fun `a failure is named by type and message`() {
        val lines = DiagnosticsReport.lines(diagnostics(failure = PlaylistLoadFailure.HttpStatus(403)))

        assertTrue(lines.contains("Failure: HttpStatus: HTTP 403"))
    }

    @Test
    fun `the statuses and the playback session are quoted`() {
        val lines = DiagnosticsReport.lines(diagnostics(playback = session()))

        assertTrue(lines.contains("Playlist status: Updated Dec 1, 09:05"))
        assertTrue(lines.contains("EPG status: Updated Dec 1, 09:00"))
        assertTrue(lines.contains("Last playback session:"))
        assertTrue(lines.contains("  Rebuffers: 2"))
        assertTrue(lines.contains("  Time to first frame: 900ms"))
        assertTrue(lines.contains("  Last error: ERROR_CODE_IO_BAD_HTTP_STATUS"))
    }

    @Test
    fun `without playback it says so instead of printing nulls`() {
        val lines = DiagnosticsReport.lines(diagnostics())

        assertTrue(lines.contains("  no playback recorded"))
    }

    @Test
    fun `a report with nothing probed still renders every row`() {
        val bare =
            PlaylistDiagnostics(
                environment = environment,
                generatedAtMs = 0,
                playlistName = "p",
                sourceUrl = "http://h.example/x.m3u",
            )

        val lines = DiagnosticsReport.lines(bare)

        assertTrue(lines.contains("HTTP status: —"))
        assertTrue(lines.contains("User-Agent: client default"))
        assertTrue(lines.contains("#EXTM3U present: —"))
        assertTrue(lines.contains("VOD entries parsed: —"))
        assertTrue(lines.contains("  —"))
        assertFalse(lines.joinToString("\n"), lines.any { it.contains("null") })
    }

    private fun session() =
        PlaybackSessionSummary(
            channelName = "News One",
            streamUrl = "http://h.example/live/bob/s3cret/1.ts",
            container = "video/mp2t",
            videoCodec = "video/avc",
            audioCodec = "audio/mp4a-latm",
            width = 1_280,
            height = 720,
            bitrate = 2_500_000,
            timeToFirstFrameMs = 900,
            rebuffers = 2,
            droppedFrames = 11,
            lastErrorCode = "ERROR_CODE_IO_BAD_HTTP_STATUS",
        )
}
