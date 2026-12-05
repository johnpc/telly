package com.johncorser.telly.features.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo

/**
 * Hands load failures to the visible reconnector instead of Media3's silent
 * loop. Stock Media3 retries a live progressive stream SIX times (0..5 s
 * apart) and only surfaces the error once the renderer starves — with an
 * 8 s read timeout per attempt that is the "30 s of buffering before
 * anything happens" the stream-resilience contract retires (C4: a visible
 * reconnect within 10 s).
 *
 * Here only an HTTP status answer earns one silent retry after 1 s (a 503
 * hiccup or a not-yet-published HLS segment recovers without a pill, C7 /
 * C11); every other IO failure — timeout, reset, truncated body, stuck
 * playlist — is fatal at once, so `onPlayerError` fires and the
 * [EngineReconnector] owns the backoff, the pill and the health log.
 * Parser errors stay fatal as in the base policy.
 */
@UnstableApi
class ResilienceLoadErrorPolicy : DefaultLoadErrorHandlingPolicy(SILENT_RETRIES) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorInfo): Long {
        val httpStatus = PlaybackFailure.httpStatusOf(loadErrorInfo.exception) != null
        return if (httpStatus && loadErrorInfo.errorCount <= SILENT_RETRIES) SILENT_RETRY_DELAY_MS else C.TIME_UNSET
    }

    companion object {
        /** HTTP-status failures retried silently before the error surfaces. */
        const val SILENT_RETRIES = 1
        const val SILENT_RETRY_DELAY_MS = 1_000L
    }
}
