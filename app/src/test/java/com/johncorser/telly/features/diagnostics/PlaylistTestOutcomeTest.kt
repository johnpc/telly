package com.johncorser.telly.features.diagnostics

import com.johncorser.telly.features.playlist.FetchProbe
import com.johncorser.telly.features.playlist.M3uChannel
import com.johncorser.telly.features.playlist.M3uParseStats
import com.johncorser.telly.features.playlist.M3uPlaylist
import com.johncorser.telly.features.playlist.PlaylistLoadFailure
import com.johncorser.telly.features.playlist.PlaylistLoadResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "Test playlist" dialog's verdict and facts. */
class PlaylistTestOutcomeTest {
    private val probe =
        FetchProbe(
            sourceUrl = "http://h.example/x.m3u",
            status = 200,
            contentType = "audio/x-mpegurl",
            bytes = 512,
            elapsedMs = 42,
            userAgent = "telly-agent",
        )

    @Test
    fun `a good playlist titles OK and counts channels and groups`() {
        val result =
            PlaylistLoadResult.Loaded(
                playlist = M3uPlaylist(channels = listOf(M3uChannel(title = "One", streamUrl = "http://s/1.ts"))),
                probe = probe,
                parse =
                    M3uParseStats(
                        hasHeader = true,
                        extinfCount = 1,
                        channelCount = 30,
                        vodCount = 0,
                        groupCount = 4,
                        hasUrlTvg = true,
                        firstLines = listOf("#EXTM3U"),
                    ),
            )

        assertEquals(PlaylistTestOutcome.OK_TITLE, PlaylistTestOutcome.titleOf(result))
        assertEquals("30 channels in 4 groups", PlaylistTestOutcome.lines(result).first())
        assertTrue(PlaylistTestOutcome.lines(result).contains("HTTP 200 · 512 bytes · 42ms"))
        assertTrue(PlaylistTestOutcome.lines(result).contains("User-Agent: telly-agent"))
    }

    @Test
    fun `a failure titles failed and leads with the typed reason`() {
        val result = PlaylistLoadResult.Failed(PlaylistLoadFailure.HttpStatus(403), probe.copy(status = 403))

        assertEquals(PlaylistTestOutcome.FAILED_TITLE, PlaylistTestOutcome.titleOf(result))
        assertEquals("HTTP 403", PlaylistTestOutcome.lines(result).first())
        assertTrue(PlaylistTestOutcome.lines(result).contains("HTTP 403 · 512 bytes · 42ms"))
    }

    @Test
    fun `an unprobed failure still renders its facts`() {
        val result =
            PlaylistLoadResult.Failed(
                PlaylistLoadFailure.InvalidUrl,
                FetchProbe(sourceUrl = "telly://nope"),
            )

        val lines = PlaylistTestOutcome.lines(result)

        assertTrue(lines.contains("HTTP — · 0 bytes · 0ms"))
        assertTrue(lines.contains("Content-Type: —"))
        assertTrue(lines.contains("User-Agent: client default"))
    }
}
