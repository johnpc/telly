package com.johncorser.telly.e2e.fixtures

import android.os.SystemClock
import okhttp3.mockwebserver.MockResponse
import java.util.concurrent.ConcurrentHashMap

/**
 * The fault-profile routes of the fixture host — the Android half of the
 * stream-resilience contract's fault catalog (docs/stream-resilience.md;
 * reference semantics in tools/iffy-stream/server.py):
 *
 *     /iffy/<profile>/stream.ts     progressive MPEG-TS through the profile
 *     /iffy/<profile>/index.m3u8    live HLS (sliding 3-segment window)
 *     /iffy/<profile>/seg-<n>.ts    HLS segments
 *
 * `<profile>` is catalog text (`stall;at=5;for=25+wrong-type`) or an alias
 * `~name` the scenario [bind]s to a profile — the fixture playlist's "Iffy"
 * channels use aliases so ONE imported channel plays whatever fault the
 * scenario under test names (unbound = `clean`). Cross-connection memory
 * (fail-first counters, HLS playlist clocks, bindings) resets per scenario.
 */
object IffyRoutes {
    private const val ALIAS_PREFIX = '~'
    private const val PATH_PARTS = 4
    private const val HTTP_NOT_FOUND = 404
    private const val HTTP_FOUND = 302
    private const val MS_PER_SECOND = 1_000.0

    private val bindings = ConcurrentHashMap<String, String>()
    private val failed = ConcurrentHashMap<String, Int>()
    private val hlsStartedMs = ConcurrentHashMap<String, Long>()

    fun reset() {
        bindings.clear()
        failed.clear()
        hlsStartedMs.clear()
    }

    /** Points alias [alias] at [profile] for the rest of the scenario (validated now, not at tune). */
    fun bind(
        alias: String,
        profile: String,
    ) {
        IffyProfile.parse(profile)
        bindings[alias] = profile
    }

    fun dispatch(
        path: String,
        host: String,
    ): MockResponse {
        val parts = path.split('/')
        if (parts.size != PATH_PARTS) return IffyResponses.status(HTTP_NOT_FOUND)
        val spec = parts[2].let { if (it.startsWith(ALIAS_PREFIX)) bindings[it.drop(1)] ?: "clean" else it }
        val profile =
            try {
                IffyProfile.parse(spec)
            } catch (e: IffyProfileError) {
                return IffyResponses.badRequest(e.message.orEmpty())
            }
        return serve(profile, parts[3], host)
    }

    private fun serve(
        profile: IffyProfile,
        name: String,
        host: String,
    ): MockResponse {
        if (profile.has("fail-first") && shouldFail("${profile.text()}/$name", profile.int("fail-first", "n"))) {
            return IffyResponses.status(profile.int("fail-first", "status"))
        }
        val seq = if (name.startsWith("seg-")) name.removePrefix("seg-").removeSuffix(".ts").toIntOrNull() else null
        return when {
            profile.has("redirect") && name == "stream.ts" -> redirect(profile, host)
            name == "index.m3u8" -> IffyResponses.hlsPlaylist(profile, hlsElapsedSeconds(profile.text()))
            seq != null -> segment(profile, seq)
            name == "stream.ts" -> IffyResponses.stream(profile)
            else -> IffyResponses.status(HTTP_NOT_FOUND)
        }
    }

    /** The first [n] requests for [key] fail (counted across connections, reset per scenario). */
    private fun shouldFail(
        key: String,
        n: Int,
    ): Boolean = failed.merge(key, 1, Int::plus)!! <= n

    private fun hlsElapsedSeconds(key: String): Double {
        val now = SystemClock.elapsedRealtime()
        return (now - hlsStartedMs.getOrPut(key) { now }) / MS_PER_SECOND
    }

    /** Same-server 302 (the reference's second listener is the same port too). HTTPS needs a trusted cert: not stageable. */
    private fun redirect(
        profile: IffyProfile,
        host: String,
    ): MockResponse {
        val scheme = profile.str("redirect", "scheme")
        if (scheme != "http") {
            return IffyResponses.badRequest(
                "redirect;scheme=$scheme is not stageable: no trusted TLS listener",
            )
        }
        val hops = profile.int("redirect", "hops")
        val rest =
            if (hops <= 1) {
                profile.without("redirect")
            } else {
                profile.text().replace("hops=$hops", "hops=${hops - 1}")
            }
        return MockResponse().setResponseCode(HTTP_FOUND).setHeader("Location", "http://$host/iffy/$rest/stream.ts")
    }

    private fun segment(
        profile: IffyProfile,
        seq: Int,
    ): MockResponse {
        val missingOnce = profile.has("hls-404") && seq == profile.int("hls-404", "seq")
        if (missingOnce && shouldFail("${profile.text()}/seg-$seq", 1)) return IffyResponses.status(HTTP_NOT_FOUND)
        return IffyResponses.segment(profile, IffyMedia.segment(seq))
    }
}
