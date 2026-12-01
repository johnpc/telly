package com.johncorser.telly.features.settings

import com.johncorser.telly.features.playlist.FetchProbe
import com.johncorser.telly.features.playlist.InMemoryPlaylistRepository
import com.johncorser.telly.features.playlist.M3uParseStats
import com.johncorser.telly.features.playlist.M3uParser
import com.johncorser.telly.features.playlist.M3uPlaylist
import com.johncorser.telly.features.playlist.PlaylistHealth
import com.johncorser.telly.features.playlist.PlaylistLoadFailure
import com.johncorser.telly.features.playlist.PlaylistLoadResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistUpdaterTest {
    private val repository = InMemoryPlaylistRepository()
    private var nowMs = 7_000L
    private val body =
        """
        #EXTM3U url-tvg="http://e/epg.xml"
        #EXTINF:-1 tvg-id="one" group-title="News",News One
        http://s/1.ts
        """.trimIndent()

    private fun loaded(url: String): PlaylistLoadResult {
        val playlist = M3uParser.parse(body)
        return PlaylistLoadResult.Loaded(
            playlist,
            FetchProbe(sourceUrl = url, status = 200),
            M3uParseStats.of(body, playlist),
        )
    }

    private fun failed(
        url: String,
        failure: PlaylistLoadFailure,
    ) = PlaylistLoadResult.Failed(failure, FetchProbe(sourceUrl = url, status = 403))

    private fun updater(load: suspend (String) -> PlaylistLoadResult = ::loaded) =
        PlaylistUpdater(loadPlaylist = load, repository = repository, clock = { nowMs })

    @Test
    fun `update re-fetches, re-parses and re-imports the stored url`() =
        runTest {
            val result = updater().update("http://p/x.m3u")

            assertEquals(PlaylistUpdateResult.Updated(channelCount = 1), result)
            val stored = repository.playlists.value.single()
            assertEquals("http://p/x.m3u", stored.sourceUrl)
            assertEquals(listOf("News One"), stored.playlist.channels.map { it.title })
            assertEquals("http://e/epg.xml", stored.playlist.epgUrl)
        }

    @Test
    fun `a failed load leaves the stored playlist untouched and names the reason`() =
        runTest {
            repository.add("http://p/x.m3u", M3uPlaylist(), name = "Keep")

            val result = updater { url -> failed(url, PlaylistLoadFailure.HttpStatus(403)) }.update("http://p/x.m3u")

            assertEquals(PlaylistUpdateResult.Failed(PlaylistLoadFailure.HttpStatus(403)), result)
            assertEquals("Keep", repository.playlists.value.single().name)
        }

    @Test
    fun `a failed load is persisted on the row so settings can show it later`() =
        runTest {
            repository.add("http://p/x.m3u", M3uPlaylist(), name = "Keep")

            updater { url -> failed(url, PlaylistLoadFailure.HttpStatus(403)) }.update("http://p/x.m3u")

            val stamps = repository.playlists.value.single().stamps
            assertEquals("HTTP 403", stamps.lastFailure)
            assertEquals(7_000L, stamps.lastFailedAtMs)
            assertTrue(PlaylistHealth.of(stamps) is PlaylistHealth.Failed)
        }

    @Test
    fun `updateAll reports the outcome per url`() =
        runTest {
            val updater =
                updater { url -> if (url.contains("bad")) failed(url, PlaylistLoadFailure.NoChannels) else loaded(url) }

            val results = updater.updateAll(listOf("http://p/bad.m3u", "http://p/good.m3u"))

            assertEquals(
                mapOf(
                    "http://p/bad.m3u" to PlaylistUpdateResult.Failed(PlaylistLoadFailure.NoChannels),
                    "http://p/good.m3u" to PlaylistUpdateResult.Updated(channelCount = 1),
                ),
                results,
            )
        }

    @Test
    fun `the boolean seam the background refresher uses follows the typed result`() =
        runTest {
            assertTrue(updater().updateSucceeded("http://p/good.m3u"))
            assertEquals(
                false,
                updater { url -> failed(url, PlaylistLoadFailure.EmptyBody) }.updateSucceeded("http://p/x.m3u"),
            )
        }

    @Test
    fun `a 2xx body with no channels never replaces the stored playlist`() =
        runTest {
            repository.add("http://p/x.m3u", M3uPlaylist(), name = "Keep")

            val result = updater { url -> failed(url, PlaylistLoadFailure.NoChannels) }.update("http://p/x.m3u")

            assertEquals(PlaylistUpdateResult.Failed(PlaylistLoadFailure.NoChannels), result)
            assertEquals("Keep", repository.playlists.value.single().name)
        }
}
