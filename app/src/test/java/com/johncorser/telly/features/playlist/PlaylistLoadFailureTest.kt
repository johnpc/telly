package com.johncorser.telly.features.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import javax.net.ssl.SSLHandshakeException

/** The typed reasons and the one-line message each one shows. */
class PlaylistLoadFailureTest {
    private val probe = FetchProbe(sourceUrl = "http://h.example/x.m3u", bytes = 2_048, elapsedMs = 25_000)

    @Test
    fun `http status names its code`() {
        assertEquals("HTTP 403", PlaylistLoadFailure.HttpStatus(403).message())
    }

    @Test
    fun `timeout reports the elapsed seconds and the bytes received`() {
        assertEquals(
            "Timed out after 25 s (2 KB received)",
            PlaylistLoadFailure.TimedOut(25_000, 2_048).message(),
        )
    }

    @Test
    fun `not-a-playlist quotes the content type and the first line`() {
        assertEquals(
            "Not an M3U playlist (text/html; starts with \"<!DOCTYPE html>\")",
            PlaylistLoadFailure.NotAPlaylist("text/html", "<!DOCTYPE html>").message(),
        )
    }

    @Test
    fun `unreachable appends the detail when there is one`() {
        assertEquals(
            "Could not reach the server (unknown host)",
            PlaylistLoadFailure.Unreachable("unknown host").message(),
        )
        assertEquals("Could not reach the server", PlaylistLoadFailure.Unreachable().message())
    }

    @Test
    fun `every reason has a non-empty one-line message`() {
        val all =
            listOf(
                PlaylistLoadFailure.InvalidUrl,
                PlaylistLoadFailure.Unreachable(),
                PlaylistLoadFailure.Tls,
                PlaylistLoadFailure.CleartextBlocked,
                PlaylistLoadFailure.HttpStatus(500),
                PlaylistLoadFailure.TimedOut(1, 1),
                PlaylistLoadFailure.EmptyBody,
                PlaylistLoadFailure.NotAPlaylist(null, ""),
                PlaylistLoadFailure.NoChannels,
            )
        all.forEach { failure ->
            assertTrue(failure.toString(), failure.message().isNotBlank())
            assertTrue(failure.toString(), '\n' !in failure.message())
        }
    }

    @Test
    fun `dns and connect errors classify as unreachable`() {
        assertEquals(
            PlaylistLoadFailure.Unreachable("unknown host"),
            FetchFailures.classify(UnknownHostException("h.example"), probe),
        )
        assertEquals(
            PlaylistLoadFailure.Unreachable("connection refused"),
            FetchFailures.classify(ConnectException("refused"), probe),
        )
    }

    @Test
    fun `a tls handshake failure classifies as tls`() {
        assertEquals(PlaylistLoadFailure.Tls, FetchFailures.classify(SSLHandshakeException("bad cert"), probe))
    }

    @Test
    fun `okhttp's cleartext refusal classifies as cleartext-blocked`() {
        val cause = UnknownServiceException("CLEARTEXT communication to h.example not permitted")
        assertEquals(PlaylistLoadFailure.CleartextBlocked, FetchFailures.classify(cause, probe))
    }

    @Test
    fun `an unknown-service error that is not cleartext stays unreachable`() {
        val failure = FetchFailures.classify(UnknownServiceException("no protocol"), probe)
        assertEquals(PlaylistLoadFailure.Unreachable("no protocol"), failure)
    }

    @Test
    fun `timeouts carry the measured elapsed time and bytes`() {
        assertEquals(
            PlaylistLoadFailure.TimedOut(25_000, 2_048),
            FetchFailures.classify(SocketTimeoutException("timeout"), probe),
        )
        assertEquals(
            PlaylistLoadFailure.TimedOut(25_000, 2_048),
            FetchFailures.classify(InterruptedIOException("interrupted"), probe),
        )
    }

    @Test
    fun `a typed failure passes through its own classification`() {
        val typed = PlaylistLoadException(PlaylistLoadFailure.NoChannels, probe)
        assertEquals(PlaylistLoadFailure.NoChannels, FetchFailures.classify(typed, probe))
    }

    @Test
    fun `an unexpected throwable degrades to unreachable with its type name`() {
        assertEquals(
            PlaylistLoadFailure.Unreachable("IllegalStateException"),
            FetchFailures.classify(IllegalStateException("?"), probe),
        )
    }

    @Test
    fun `a malformed url classifies as invalid`() {
        assertEquals(PlaylistLoadFailure.InvalidUrl, FetchFailures.classify(IllegalArgumentException("bad"), probe))
    }
}
