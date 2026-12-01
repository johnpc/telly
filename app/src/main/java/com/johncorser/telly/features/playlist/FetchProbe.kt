package com.johncorser.telly.features.playlist

import java.io.IOException

/**
 * What one playlist HTTP round-trip actually did — the facts the
 * diagnostics report prints, whether or not the fetch succeeded. URLs are
 * stored RAW here; readers redact them ([UrlRedactor]) before display.
 */
data class FetchProbe(
    val sourceUrl: String,
    /** The URL the body came from after redirects (null before a response). */
    val finalUrl: String? = null,
    val status: Int? = null,
    val contentType: String? = null,
    val bytes: Long = 0,
    val elapsedMs: Long = 0,
    /** The User-Agent header sent; null = the HTTP client's default. */
    val userAgent: String? = null,
)

/** A fetched playlist body with the round-trip facts behind it. */
data class FetchedBody(
    val body: String,
    val probe: FetchProbe,
)

/**
 * The typed failure of a playlist fetch, carried as an [IOException] so
 * every existing `fetch` caller keeps working while new callers read
 * [failure] and [probe].
 */
class PlaylistLoadException(
    val failure: PlaylistLoadFailure,
    val probe: FetchProbe,
    cause: Throwable? = null,
) : IOException(failure.message(), cause)
