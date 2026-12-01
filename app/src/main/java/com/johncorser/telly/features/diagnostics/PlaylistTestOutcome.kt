package com.johncorser.telly.features.diagnostics

import com.johncorser.telly.features.playlist.PlaylistLoadResult

/**
 * The "Test playlist" verdict: the headline the result dialog titles itself
 * with plus the facts behind it. A test NEVER imports — it only reports.
 */
object PlaylistTestOutcome {
    const val OK_TITLE = "Playlist OK"
    const val FAILED_TITLE = "Playlist failed"

    fun titleOf(result: PlaylistLoadResult): String =
        when (result) {
            is PlaylistLoadResult.Loaded -> OK_TITLE
            is PlaylistLoadResult.Failed -> FAILED_TITLE
        }

    /** Dialog body: the verdict line first, then the round-trip facts. */
    fun lines(result: PlaylistLoadResult): List<String> = listOf(headline(result)) + facts(result)

    private fun headline(result: PlaylistLoadResult): String =
        when (result) {
            is PlaylistLoadResult.Loaded -> "${result.parse.channelCount} channels in ${result.parse.groupCount} groups"
            is PlaylistLoadResult.Failed -> result.failure.message()
        }

    private fun facts(result: PlaylistLoadResult): List<String> {
        val probe = result.probe
        return listOf(
            "HTTP ${probe.status ?: "—"} · ${probe.bytes} bytes · ${probe.elapsedMs}ms",
            "Content-Type: ${probe.contentType ?: "—"}",
            "User-Agent: ${probe.userAgent ?: "client default"}",
        )
    }
}
