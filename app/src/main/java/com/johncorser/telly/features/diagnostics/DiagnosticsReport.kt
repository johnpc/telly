package com.johncorser.telly.features.diagnostics

import com.johncorser.telly.features.playlist.FetchProbe
import com.johncorser.telly.features.playlist.M3uParseStats
import com.johncorser.telly.features.playlist.UrlRedactor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Builds the plain-text diagnostics report a user can paste into an issue:
 * app + device, the playlist round-trip (status, content type, bytes,
 * elapsed, User-Agent), what the parser found, the typed failure, the EPG
 * state and the last playback session. Pure logic — every URL goes through
 * [UrlRedactor] first, so a report can never leak provider credentials.
 */
object DiagnosticsReport {
    /** The report as the lines the share text joins and the on-screen list renders. */
    fun lines(diagnostics: PlaylistDiagnostics): List<String> =
        header(diagnostics) + request(diagnostics.probe) + parsed(diagnostics.parse) + verdict(diagnostics)

    fun text(diagnostics: PlaylistDiagnostics): String = lines(diagnostics).joinToString("\n")

    private fun header(diagnostics: PlaylistDiagnostics): List<String> =
        listOf(
            "telly playlist diagnostics",
            "App: ${diagnostics.environment.appVersionName} (${diagnostics.environment.appVersionCode})",
            "Device: ${diagnostics.environment.deviceModel}, Android ${diagnostics.environment.androidVersion}",
            "Generated: ${formatUtc(diagnostics.generatedAtMs)}",
            "Playlist: ${diagnostics.playlistName}",
            "Source URL: ${UrlRedactor.redact(diagnostics.sourceUrl)}",
        )

    private fun request(probe: FetchProbe?): List<String> =
        listOf(
            "Final URL: ${probe?.finalUrl?.let(UrlRedactor::redact) ?: NONE}",
            "HTTP status: ${probe?.status ?: NONE}",
            "Content-Type: ${probe?.contentType ?: NONE}",
            "Bytes: ${probe?.bytes ?: 0}",
            "Elapsed: ${probe?.elapsedMs ?: 0}ms",
            "User-Agent: ${probe?.userAgent ?: "client default"}",
        )

    private fun parsed(parse: M3uParseStats?): List<String> =
        listOf(
            "#EXTM3U present: ${yesNo(parse?.hasHeader)}",
            "EXTINF count: ${parse?.extinfCount ?: NONE}",
            "Channels parsed: ${parse?.channelCount ?: NONE}",
            "VOD entries parsed: ${parse?.vodCount ?: NONE}",
            "Groups: ${parse?.groupCount ?: NONE}",
            "url-tvg present: ${yesNo(parse?.hasUrlTvg)}",
        ) + firstLines(parse)

    private fun firstLines(parse: M3uParseStats?): List<String> =
        listOf("First ${M3uParseStats.FIRST_LINES} lines:") +
            (
                parse
                    ?.firstLines
                    ?.takeIf { it.isNotEmpty() }
                    ?.map { "  " + UrlRedactor.redact(it) }
                    ?: listOf("  $NONE")
            )

    private fun verdict(diagnostics: PlaylistDiagnostics): List<String> =
        listOf(
            "Failure: ${diagnostics.failure?.let { "${it::class.simpleName}: ${it.message()}" } ?: "none"}",
            "Playlist status: ${diagnostics.playlistStatus}",
            "EPG status: ${diagnostics.epgStatus}",
            "Last playback session:",
        ) + (diagnostics.playback?.lines()?.map { "  $it" } ?: listOf("  no playback recorded"))

    private fun yesNo(value: Boolean?): String =
        when (value) {
            true -> "yes"
            false -> "no"
            null -> NONE
        }

    /** UTC so two reports from different time zones are comparable. */
    private fun formatUtc(atMs: Long): String =
        SimpleDateFormat(TIMESTAMP_PATTERN, Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(atMs))

    private const val TIMESTAMP_PATTERN = "yyyy-MM-dd HH:mm:ss 'UTC'"
    private const val NONE = "—"
}
