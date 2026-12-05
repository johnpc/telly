package com.johncorser.telly.e2e.fixtures

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * How each fault profile maps onto what MockWebServer 4.12 can do with a
 * pre-materialised body: a uniform throttle (bytes per period, then sleep),
 * a headers delay, a body delay (headers flushed first), a socket close at
 * exactly half the body, chunked encoding (no Content-Length, so Media3
 * treats the stream as live). Exact: realtime/starve pacing, slow-ttfb,
 * dead, eof, drop (clean EOF after `at` seconds), reset (truncated chunked
 * body — a FIN, not an RST), wrong-type, unaligned, fail-first, same-scheme
 * redirect, hls-404, hls-stale, `stall;at=0` (no byte for `for` seconds on
 * an open connection). Approximated: `stall;at>0` delivers `at` seconds as
 * one burst, then `for` seconds of silence, repeating. NOT stageable, and
 * answered 400 instead of faked: slow-ramp, realtime;preroll>0,
 * redirect;scheme=https.
 */
object IffyResponses {
    private const val TS_TYPE = "video/mp2t"
    private const val HLS_TYPE = "application/vnd.apple.mpegurl"
    private const val CHUNK_BYTES = 16 * 1024
    private const val TICK_MS = 100L
    private const val MS_PER_SECOND = 1_000.0
    private const val HLS_WINDOW = 3

    /** Longer than any scenario looks: the connection stays open with headers only. */
    private const val DEAD_HOLD_MS = 120_000L
    private const val HTTP_OK = 200
    private const val HTTP_BAD_REQUEST = 400

    fun status(code: Int): MockResponse = MockResponse().setResponseCode(code)

    fun badRequest(why: String): MockResponse {
        val response = MockResponse().setResponseCode(HTTP_BAD_REQUEST).setHeader("Content-Type", "text/plain")
        return response.setBody(why)
    }

    fun stream(profile: IffyProfile): MockResponse {
        unstageable(profile)?.let { return badRequest(it) }
        if (profile.has("eof")) return MockResponse().setResponseCode(HTTP_OK).setHeader("Content-Type", TS_TYPE)
        val type = if (profile.has("wrong-type")) profile.str("wrong-type", "type") else TS_TYPE
        val response = MockResponse().setResponseCode(HTTP_OK).setHeader("Content-Type", type)
        response.setHeader("Cache-Control", "no-cache")
        if (profile.has(
                "slow-ttfb",
            )
        ) {
            response.setHeadersDelay(profile.num("slow-ttfb", "ms").toLong(), TimeUnit.MILLISECONDS)
        }
        val offset = if (profile.has("unaligned")) profile.int("unaligned", "offset") else 0
        response.setChunkedBody(Buffer().write(bodyFor(profile, offset)), CHUNK_BYTES)
        if (profile.has("dead")) response.setBodyDelay(DEAD_HOLD_MS, TimeUnit.MILLISECONDS)
        pace(profile, response)
        return response
    }

    fun segment(
        profile: IffyProfile,
        body: ByteArray,
    ): MockResponse {
        val response = MockResponse().setResponseCode(HTTP_OK).setHeader("Content-Type", TS_TYPE)
        response.setBody(Buffer().write(body))
        if (profile.paced) pace(profile, response)
        return response
    }

    /** The live media playlist whose newest segment completed at [elapsedSeconds] (stale profiles freeze the clock). */
    fun hlsPlaylist(
        profile: IffyProfile,
        elapsedSeconds: Double,
    ): MockResponse {
        var elapsed = elapsedSeconds
        if (profile.has("hls-stale")) {
            val at = profile.num("hls-stale", "at")
            val hold = profile.num("hls-stale", "for")
            elapsed = if (elapsed < at + hold) min(elapsed, at) else elapsed - hold
        }
        val response = MockResponse().setResponseCode(HTTP_OK).setHeader("Content-Type", HLS_TYPE)
        return response.setBody(mediaPlaylist(elapsed))
    }

    /**
     * The first request already sees a full [HLS_WINDOW] (like a real live
     * origin, which has been running before the viewer tuned): a one-segment
     * start made Media3 starve 2 s into every HLS tune, which hid the staged
     * fault behind a spinner of the fixture's own making.
     */
    private fun mediaPlaylist(elapsedSeconds: Double): String {
        val newest = (elapsedSeconds / IffyMedia.SEGMENT_S).toInt() + HLS_WINDOW - 1
        val first = max(0, newest - HLS_WINDOW + 1)
        val duration = "%.1f".format(Locale.US, IffyMedia.SEGMENT_S)
        return buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${IffyMedia.SEGMENT_S.toInt()}\n")
            append("#EXT-X-MEDIA-SEQUENCE:$first\n")
            for (seq in first..newest) append("#EXTINF:$duration,\nseg-$seq.ts\n")
        }
    }

    /** What this fixture cannot produce — named, never silently approximated. */
    private fun unstageable(profile: IffyProfile): String? =
        when {
            profile.has("slow-ramp") -> "slow-ramp is not stageable: one uniform throttle per body, no two-phase rate"
            profile.has("realtime") && profile.num("realtime", "preroll") > 0 ->
                "realtime;preroll>0 is not stageable: a head start needs a second delivery rate"
            burstStallWithPacing(
                profile,
            ) -> "stall;at>0 is the one throttle (burst, then silence); add no other paced profile"
            else -> null
        }

    private fun burstStallWithPacing(profile: IffyProfile): Boolean {
        if (!profile.has("stall") || profile.num("stall", "at") <= 0) return false
        return profile.names.any { it != "stall" && it in IffyProfile.PACED }
    }

    /** The body bytes: from the unaligned [offset], cut at `drop;at` (clean EOF) or 2 × `reset;at` (closed at half). */
    private fun bodyFor(
        profile: IffyProfile,
        offset: Int,
    ): ByteArray {
        val data = IffyMedia.data
        val end =
            when {
                profile.has("drop") -> offset + IffyMedia.bytesFor(profile.num("drop", "at"))
                profile.has("reset") -> offset + 2 * IffyMedia.bytesFor(profile.num("reset", "at"))
                else -> data.size
            }
        return data.copyOfRange(offset, min(end, data.size))
    }

    private fun pace(
        profile: IffyProfile,
        response: MockResponse,
    ) {
        if (profile.has("reset")) response.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        if (profile.has("stall")) {
            val holdMs = (profile.num("stall", "for") * MS_PER_SECOND).toLong()
            val at = profile.num("stall", "at")
            if (at > 0) {
                response.throttleBody(IffyMedia.bytesFor(at).toLong(), holdMs, TimeUnit.MILLISECONDS)
                return
            }
            response.setBodyDelay(holdMs, TimeUnit.MILLISECONDS)
        }
        if (profile.paced) {
            val perTick = IffyMedia.bytesFor(TICK_MS / MS_PER_SECOND, profile.rate).toLong()
            response.throttleBody(perTick, TICK_MS, TimeUnit.MILLISECONDS)
        }
    }
}
