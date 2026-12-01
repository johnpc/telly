package com.johncorser.telly.features.playlist

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fetch + parse + classify: the one path every playlist load takes. */
class PlaylistLoaderTest {
    private val server = MockWebServer()
    private var nowMs = 1_000L
    private val loader = PlaylistLoader(M3uFetcher(clock = { nowMs }))

    private val body =
        """
        #EXTM3U url-tvg="http://e.example/epg.xml"
        #EXTINF:-1 tvg-id="one" group-title="News",News One
        http://s.example/1.ts
        #EXTINF:-1 tvg-id="two" group-title="Movies",Movie Time
        http://s.example/2.ts
        """.trimIndent()

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun url(path: String): String {
        server.start()
        return server.url(path).toString()
    }

    @Test
    fun `a good playlist loads with the probe and the parse stats`() =
        runTest {
            server.enqueue(MockResponse().setBody(body).setHeader("Content-Type", "audio/x-mpegurl"))

            val result = loader.load(url("/playlist.m3u")) as PlaylistLoadResult.Loaded

            assertEquals(2, result.playlist.channels.size)
            assertEquals(200, result.probe.status)
            assertEquals("audio/x-mpegurl", result.probe.contentType)
            assertEquals(body.length.toLong(), result.probe.bytes)
            assertTrue(result.parse.hasHeader)
            assertEquals(2, result.parse.extinfCount)
            assertEquals(2, result.parse.groupCount)
            assertTrue(result.parse.hasUrlTvg)
            assertEquals("#EXTM3U url-tvg=\"http://e.example/epg.xml\"", result.parse.firstLines.first())
        }

    @Test
    fun `an http error becomes a typed status failure carrying the probe`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(403))

            val result = loader.load(url("/forbidden.m3u")) as PlaylistLoadResult.Failed

            assertEquals(PlaylistLoadFailure.HttpStatus(403), result.failure)
            assertEquals(403, result.probe.status)
        }

    @Test
    fun `an empty 200 body is EmptyBody`() =
        runTest {
            server.enqueue(MockResponse().setBody(""))

            val result = loader.load(url("/empty.m3u")) as PlaylistLoadResult.Failed

            assertEquals(PlaylistLoadFailure.EmptyBody, result.failure)
        }

    @Test
    fun `a 200 html page is NotAPlaylist with its content type and first line`() =
        runTest {
            server.enqueue(
                MockResponse()
                    .setBody("<!DOCTYPE html>\n<html><body>Login</body></html>")
                    .setHeader("Content-Type", "text/html"),
            )

            val result = loader.load(url("/login.html")) as PlaylistLoadResult.Failed

            assertEquals(PlaylistLoadFailure.NotAPlaylist("text/html", "<!DOCTYPE html>"), result.failure)
            assertEquals(0, result.parse?.extinfCount)
        }

    @Test
    fun `a header with no entries is NoChannels and keeps the parse stats`() =
        runTest {
            server.enqueue(MockResponse().setBody("#EXTM3U\n"))

            val result = loader.load(url("/bare.m3u")) as PlaylistLoadResult.Failed

            assertEquals(PlaylistLoadFailure.NoChannels, result.failure)
            assertTrue(result.parse?.hasHeader == true)
            assertEquals(0, result.parse?.channelCount)
        }

    @Test
    fun `a non-http url fails as InvalidUrl without a request`() =
        runTest {
            val result = loader.load("telly://nope") as PlaylistLoadResult.Failed

            assertEquals(PlaylistLoadFailure.InvalidUrl, result.failure)
            assertEquals("telly://nope", result.probe.sourceUrl)
        }

    @Test
    fun `an unreachable host fails as Unreachable`() =
        runTest {
            val result = loader.load("http://127.0.0.1:1/playlist.m3u") as PlaylistLoadResult.Failed

            assertTrue(result.failure.toString(), result.failure is PlaylistLoadFailure.Unreachable)
        }

    @Test
    fun `the probe records the redirect target as the final url`() =
        runTest {
            server.start()
            val target = server.url("/real.m3u").toString()
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", target))
            server.enqueue(MockResponse().setBody(body))

            val result = loader.load(server.url("/redirect.m3u").toString())

            assertEquals(target, result.probe.finalUrl)
            assertTrue(result is PlaylistLoadResult.Loaded)
        }

    @Test
    fun `the probe measures elapsed time from the injected clock`() =
        runTest {
            server.enqueue(MockResponse().setBody(body))
            val ticking =
                PlaylistLoader(
                    M3uFetcher(clock = {
                        nowMs += 250
                        nowMs
                    }),
                )

            val result = ticking.load(url("/playlist.m3u"))

            assertTrue("elapsed ${result.probe.elapsedMs}", result.probe.elapsedMs >= 250)
        }
}
