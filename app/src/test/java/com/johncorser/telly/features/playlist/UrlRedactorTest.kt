package com.johncorser.telly.features.playlist

import org.junit.Assert.assertEquals
import org.junit.Test

/** Credentials must never reach a report, clipboard or share sheet. */
class UrlRedactorTest {
    @Test
    fun `keeps a plain url untouched`() {
        assertEquals(
            "http://host.example:8090/playlist.m3u",
            UrlRedactor.redact("http://host.example:8090/playlist.m3u"),
        )
    }

    @Test
    fun `masks userinfo credentials but keeps the host`() {
        assertEquals(
            "https://REDACTED@host.example/list.m3u",
            UrlRedactor.redact("https://bob:s3cret@host.example/list.m3u"),
        )
    }

    @Test
    fun `masks credential query values and keeps the parameter names`() {
        assertEquals(
            "http://h.example/get.php?username=REDACTED&password=REDACTED&type=m3u_plus&output=ts",
            UrlRedactor.redact("http://h.example/get.php?username=bob&password=s3cret&type=m3u_plus&output=ts"),
        )
    }

    @Test
    fun `masks token-style parameters too`() {
        assertEquals(
            "http://h.example/list?token=REDACTED&key=REDACTED&id=7",
            UrlRedactor.redact("http://h.example/list?token=abc&key=def&id=7"),
        )
    }

    @Test
    fun `masks the xtream credential pair after a known path prefix`() {
        assertEquals(
            "http://h.example/live/REDACTED/REDACTED/1234.ts",
            UrlRedactor.redact("http://h.example/live/bob/s3cret/1234.ts"),
        )
    }

    @Test
    fun `masks a bare xtream stream path`() {
        assertEquals(
            "http://h.example/REDACTED/REDACTED/1234.ts",
            UrlRedactor.redact("http://h.example/bob/s3cret/1234.ts"),
        )
    }

    @Test
    fun `masks a timeshift path and keeps its window segments`() {
        assertEquals(
            "http://h.example/timeshift/REDACTED/REDACTED/60/2026-12-01:10-00/55.ts",
            UrlRedactor.redact("http://h.example/timeshift/bob/s3cret/60/2026-12-01:10-00/55.ts"),
        )
    }

    @Test
    fun `leaves a non-credential path shape alone`() {
        assertEquals(
            "http://h.example/iptv/lists/weekly.m3u",
            UrlRedactor.redact("http://h.example/iptv/lists/weekly.m3u"),
        )
    }

    @Test
    fun `passes a non-url through unchanged`() {
        assertEquals("not-a-url", UrlRedactor.redact("not-a-url"))
    }
}
