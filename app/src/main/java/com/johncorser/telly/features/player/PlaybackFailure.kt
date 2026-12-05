package com.johncorser.telly.features.player

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException

/**
 * Turns a Media3 failure into the one line the player shows next to Retry
 * (contract C6/C8: name the HTTP status when there is one). The engine's
 * own causes — a wedged pipeline the stall watchdog caught, a live stream
 * that hit a clean EOF — are the two constants. Unknown codes keep their
 * `errorCodeName`, which is still more useful than "error".
 */
object PlaybackFailure {
    /** The stall watchdog spent the budget on a silently wedged stream. */
    const val STALLED = "Stream stalled"

    /** A live stream kept ending (clean EOF / connection drop) on every attempt. */
    const val DROPPED = "Stream keeps dropping"

    fun describe(error: PlaybackException): String {
        httpStatusOf(error)?.let { return "HTTP $it" }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Connection timed out"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "Connection failed"
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "Bad HTTP response"
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            -> "Unplayable stream"
            else -> error.errorCodeName
        }
    }

    /** The HTTP status in [error]'s cause chain (Media3 wraps it several layers deep), if any. */
    fun httpStatusOf(error: Throwable?): Int? =
        generateSequence(error) { it.cause }
            .filterIsInstance<InvalidResponseCodeException>()
            .firstOrNull()
            ?.responseCode
}
