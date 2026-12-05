package com.johncorser.telly.features.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.net.SocketTimeoutException

@RunWith(RobolectricTestRunner::class)
class ResilienceLoadErrorPolicyTest {
    private val policy = ResilienceLoadErrorPolicy()
    private val spec = DataSpec(Uri.parse("http://s/1.ts"))

    private fun info(
        error: IOException,
        errorCount: Int,
    ): LoadErrorInfo =
        LoadErrorInfo(
            LoadEventInfo(1L, spec, spec.uri, emptyMap(), 0L, 0L, 0L),
            MediaLoadData(C.DATA_TYPE_MEDIA),
            error,
            errorCount,
        )

    private fun status(code: Int): IOException =
        InvalidResponseCodeException(
            code,
            "nope",
            null,
            emptyMap(),
            spec,
            ByteArray(0),
        )

    @Test
    fun `one silent retry for every data type, live progressive included`() {
        assertEquals(1, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA_PROGRESSIVE_LIVE))
        assertEquals(1, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
        assertEquals(1, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MANIFEST))
    }

    @Test
    fun `an HTTP status answer earns one silent retry after a second, then surfaces`() {
        assertEquals(1_000L, policy.getRetryDelayMsFor(info(status(503), errorCount = 1)))
        assertEquals(1_000L, policy.getRetryDelayMsFor(info(status(404), errorCount = 1)))
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(info(status(503), errorCount = 2)))
    }

    @Test
    fun `a timeout or a cut connection surfaces at once so the reconnector owns the backoff`() {
        val timeout =
            HttpDataSourceException(
                SocketTimeoutException(),
                spec,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                HttpDataSourceException.TYPE_READ,
            )
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(info(timeout, errorCount = 1)))
        assertEquals(
            C.TIME_UNSET,
            policy.getRetryDelayMsFor(info(IOException("unexpected end of stream"), errorCount = 1)),
        )
    }

    @Test
    fun `a parser error stays fatal`() {
        val malformed = ParserException.createForMalformedContainer("bad", null)
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(info(malformed, errorCount = 1)))
    }
}
