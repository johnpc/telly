package com.johncorser.telly.features.player

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.net.SocketTimeoutException

@RunWith(RobolectricTestRunner::class)
class PlaybackFailureTest {
    private val spec = DataSpec(Uri.parse("http://s/1.ts"))

    private fun http(status: Int): IOException =
        InvalidResponseCodeException(status, "nope", null, emptyMap(), spec, ByteArray(0))

    private fun playback(
        cause: Throwable?,
        code: Int,
    ): PlaybackException = PlaybackException("boom", cause, code)

    @Test
    fun `an HTTP status anywhere in the cause chain names the status`() {
        val wrapped = IOException("outer", IOException("middle", http(503)))

        assertEquals(
            "HTTP 503",
            PlaybackFailure.describe(playback(wrapped, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)),
        )
        assertEquals(503, PlaybackFailure.httpStatusOf(wrapped))
    }

    @Test
    fun `a bad status without the response exception still reads as HTTP`() {
        assertEquals(
            "Bad HTTP response",
            PlaybackFailure.describe(playback(null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)),
        )
    }

    @Test
    fun `timeouts, connection failures and unplayable bodies read as plain English`() {
        val timeout =
            HttpDataSourceException(
                SocketTimeoutException(),
                spec,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                HttpDataSourceException.TYPE_READ,
            )
        assertEquals(
            "Connection timed out",
            PlaybackFailure.describe(playback(timeout, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)),
        )
        assertEquals(
            "Connection failed",
            PlaybackFailure.describe(playback(null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)),
        )
        assertEquals(
            "Unplayable stream",
            PlaybackFailure.describe(playback(null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)),
        )
        assertEquals(
            "Unplayable stream",
            PlaybackFailure.describe(playback(null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)),
        )
    }

    @Test
    fun `unknown codes keep their Media3 name`() {
        assertEquals(
            "ERROR_CODE_IO_UNSPECIFIED",
            PlaybackFailure.describe(playback(null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)),
        )
        assertNull(PlaybackFailure.httpStatusOf(IOException("no status")))
        assertNull(PlaybackFailure.httpStatusOf(null))
    }
}
