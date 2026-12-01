package com.johncorser.telly.features.playlist

/**
 * WHY a playlist could not be loaded — one variant per cause a user can act
 * on, replacing the old generic "load failed". Shared vocabulary with the
 * telly-apple / telly-web ports (same names, same one-line messages).
 */
sealed class PlaylistLoadFailure {
    /** Not an http(s) URL at all. */
    data object InvalidUrl : PlaylistLoadFailure()

    /** DNS lookup or TCP connect failed; [detail] = the exception's own words. */
    data class Unreachable(
        val detail: String? = null,
    ) : PlaylistLoadFailure()

    /** The TLS handshake failed (bad certificate, protocol mismatch, …). */
    data object Tls : PlaylistLoadFailure()

    /** Plain `http://` refused by the device's network security policy. */
    data object CleartextBlocked : PlaylistLoadFailure()

    data class HttpStatus(
        val code: Int,
    ) : PlaylistLoadFailure()

    /** Connect or read timed out after [elapsedMs] with [bytesReceived] of body. */
    data class TimedOut(
        val elapsedMs: Long,
        val bytesReceived: Long,
    ) : PlaylistLoadFailure()

    /** HTTP 2xx with a zero-length body. */
    data object EmptyBody : PlaylistLoadFailure()

    /** HTTP 2xx but no `#EXTM3U` header and no `#EXTINF` entry at all. */
    data class NotAPlaylist(
        val contentType: String?,
        val firstLine: String,
    ) : PlaylistLoadFailure()

    /** A real M3U that yielded zero channels. */
    data object NoChannels : PlaylistLoadFailure()

    /** The one-line, user-facing reason ("HTTP 403", "Timed out after 25 s …"). */
    fun message(): String =
        when (this) {
            InvalidUrl -> "Enter a valid http(s) URL"
            is Unreachable -> "Could not reach the server" + (detail?.let { " ($it)" } ?: "")
            Tls -> "Secure connection (TLS) failed"
            CleartextBlocked -> "Plain http:// is blocked by the device's network policy"
            is HttpStatus -> "HTTP $code"
            is TimedOut -> timedOutMessage()
            EmptyBody -> "The server sent an empty response"
            is NotAPlaylist -> "Not an M3U playlist (${contentType ?: "no content type"}; starts with \"$firstLine\")"
            NoChannels -> "The playlist has no channels"
        }

    private fun TimedOut.timedOutMessage(): String =
        "Timed out after ${elapsedMs / MS_PER_SECOND} s (${bytesReceived / BYTES_PER_KB} KB received)"

    private companion object {
        const val MS_PER_SECOND = 1_000L
        const val BYTES_PER_KB = 1_024L
    }
}
