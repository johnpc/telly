package com.johncorser.telly.features.playlist

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import java.util.concurrent.TimeUnit

/**
 * Downloads an M3U playlist body over HTTP(S). [userAgentFor] supplies the
 * per-playlist User-Agent (per-playlist setting > global setting); null
 * keeps the client default. Timeouts are per CONNECT and per READ (no
 * whole-call bound): a 100k-channel Xtream playlist streams for minutes
 * on a slow link and a call timeout would truncate it; a dead socket
 * still fails within [READ_TIMEOUT_S]. The background refresh gate bounds
 * the whole import separately. Every failure is a [PlaylistLoadException]
 * carrying the typed reason and the measured [FetchProbe].
 */
class M3uFetcher(
    private val client: OkHttpClient = playlistHttpClient(),
    private val userAgentFor: (url: String) -> String? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Returns the playlist body, or throws [PlaylistLoadException]. */
    suspend fun fetch(url: String): String = fetchDetailed(url).body

    /** The body plus status / content-type / final URL / bytes / elapsed. */
    suspend fun fetchDetailed(url: String): FetchedBody =
        withContext(Dispatchers.IO) {
            val attempt = Attempt(url, userAgentFor(url))
            runCatching { attempt.run() }.getOrElse { cause -> throw attempt.failure(cause) }
        }

    /** One round-trip's running measurements: probe so far + the body bytes read. */
    private inner class Attempt(
        private val url: String,
        private val userAgent: String?,
    ) {
        private val startedAt = clock()
        private val buffer = Buffer()
        private var probe = FetchProbe(sourceUrl = url, userAgent = userAgent)

        fun run(): FetchedBody =
            client.newCall(request()).execute().use { response ->
                probe =
                    probe.copy(
                        finalUrl = response.request.url.toString(),
                        status = response.code,
                        contentType = response.header("Content-Type"),
                    )
                if (!response.isSuccessful) throw fail(PlaylistLoadFailure.HttpStatus(response.code))
                readBody(response)
                if (buffer.size == 0L) throw fail(PlaylistLoadFailure.EmptyBody)
                FetchedBody(buffer.readUtf8(), measured())
            }

        private fun request(): Request {
            val httpUrl = url.toHttpUrlOrNull() ?: throw fail(PlaylistLoadFailure.InvalidUrl)
            return Request.Builder().url(httpUrl).apply { userAgent?.let { header("User-Agent", it) } }.build()
        }

        /** Chunked so a mid-body timeout still knows how many bytes arrived. */
        private fun readBody(response: Response) {
            val source = response.body?.source() ?: return
            while (source.read(buffer, CHUNK_BYTES) != -1L) {
                probe = probe.copy(bytes = buffer.size)
            }
        }

        /** [buffer] is drained by `readUtf8`, so the running count wins. */
        private fun measured(): FetchProbe =
            probe.copy(bytes = maxOf(probe.bytes, buffer.size), elapsedMs = clock() - startedAt)

        private fun fail(failure: PlaylistLoadFailure) = PlaylistLoadException(failure, measured())

        /** Typed failures pass through; anything else is classified against the measurements. */
        fun failure(cause: Throwable): PlaylistLoadException =
            cause as? PlaylistLoadException
                ?: measured().let { PlaylistLoadException(FetchFailures.classify(cause, it), it, cause) }
    }

    companion object {
        const val CONNECT_TIMEOUT_S = 20L
        const val READ_TIMEOUT_S = 30L
        private const val CHUNK_BYTES = 64L * 1024L

        /** Connect + read bounds only; see the class note on why no call timeout. */
        fun playlistHttpClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .connectTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_S, TimeUnit.SECONDS)
                .build()
    }
}
