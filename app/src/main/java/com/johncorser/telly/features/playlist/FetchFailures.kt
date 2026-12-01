package com.johncorser.telly.features.playlist

import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import javax.net.ssl.SSLException

/**
 * Maps the exception a playlist round-trip died with onto the ONE
 * [PlaylistLoadFailure] it means. Pure: the fetcher hands it the
 * throwable plus what it had measured so far ([FetchProbe]).
 */
object FetchFailures {
    fun classify(
        cause: Throwable,
        probe: FetchProbe,
    ): PlaylistLoadFailure =
        when (cause) {
            is PlaylistLoadException -> cause.failure
            is UnknownServiceException -> cleartextOrUnreachable(cause)
            is SSLException -> PlaylistLoadFailure.Tls
            is InterruptedIOException -> PlaylistLoadFailure.TimedOut(probe.elapsedMs, probe.bytes)
            is UnknownHostException -> PlaylistLoadFailure.Unreachable("unknown host")
            is ConnectException, is NoRouteToHostException -> PlaylistLoadFailure.Unreachable("connection refused")
            is SocketException -> PlaylistLoadFailure.Unreachable(cause.message?.lowercase())
            is IllegalArgumentException -> PlaylistLoadFailure.InvalidUrl
            else -> PlaylistLoadFailure.Unreachable(cause.javaClass.simpleName)
        }

    /** OkHttp reports the network-security-config refusal as an UnknownServiceException. */
    private fun cleartextOrUnreachable(cause: UnknownServiceException): PlaylistLoadFailure =
        if (cause.message.orEmpty().contains("CLEARTEXT", ignoreCase = true)) {
            PlaylistLoadFailure.CleartextBlocked
        } else {
            PlaylistLoadFailure.Unreachable(cause.message)
        }
}
