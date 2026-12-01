package com.johncorser.telly.features.playlist

import com.johncorser.telly.core.state.StateMachine
import kotlinx.coroutines.CancellationException

/** The outcome of one fetch + parse of a playlist URL — never a bare boolean. */
@StateMachine("Playlist load outcome")
sealed interface PlaylistLoadResult {
    val probe: FetchProbe

    data class Loaded(
        val playlist: M3uPlaylist,
        override val probe: FetchProbe,
        val parse: M3uParseStats,
    ) : PlaylistLoadResult

    data class Failed(
        val failure: PlaylistLoadFailure,
        override val probe: FetchProbe,
        /** Present when the body arrived but was not a usable playlist. */
        val parse: M3uParseStats? = null,
    ) : PlaylistLoadResult

    val failureOrNull: PlaylistLoadFailure? get() = (this as? Failed)?.failure
}

/**
 * Fetch + parse + classify, the one path the wizard, "Update playlist",
 * the background refresher and "Test playlist" all go through. Every
 * exception becomes a typed [PlaylistLoadResult.Failed] (cancellation
 * excepted); a 2xx body that is not an M3U or holds no channel is a
 * failure too — the stored playlist must never be replaced by nothing.
 */
class PlaylistLoader(
    private val fetcher: M3uFetcher,
) {
    suspend fun load(url: String): PlaylistLoadResult =
        runCatching { fetcher.fetchDetailed(url) }
            .fold(
                onSuccess = ::classify,
                onFailure = { cause ->
                    if (cause is CancellationException) throw cause
                    failed(cause, url)
                },
            )

    private fun failed(
        cause: Throwable,
        url: String,
    ): PlaylistLoadResult.Failed {
        val probe = (cause as? PlaylistLoadException)?.probe ?: FetchProbe(sourceUrl = url)
        return PlaylistLoadResult.Failed(FetchFailures.classify(cause, probe), probe)
    }

    private fun classify(fetched: FetchedBody): PlaylistLoadResult {
        val playlist = M3uParser.parse(fetched.body)
        val stats = M3uParseStats.of(fetched.body, playlist)
        return when {
            !stats.looksLikePlaylist ->
                PlaylistLoadResult.Failed(
                    PlaylistLoadFailure.NotAPlaylist(
                        fetched.probe.contentType,
                        stats.firstLines.firstOrNull().orEmpty(),
                    ),
                    fetched.probe,
                    stats,
                )
            playlist.channels.isEmpty() ->
                PlaylistLoadResult.Failed(
                    PlaylistLoadFailure.NoChannels,
                    fetched.probe,
                    stats,
                )
            else -> PlaylistLoadResult.Loaded(playlist, fetched.probe, stats)
        }
    }
}
