package com.johncorser.telly.features.diagnostics

import com.johncorser.telly.features.player.PlaybackSessionSummary
import com.johncorser.telly.features.playlist.FetchProbe
import com.johncorser.telly.features.playlist.M3uParseStats
import com.johncorser.telly.features.playlist.PlaylistLoadFailure

/** App + device identity the report leads with (no user data). */
data class DiagnosticsEnvironment(
    val appVersionName: String,
    val appVersionCode: Long,
    val androidVersion: String,
    val deviceModel: String,
)

/** Everything one "Copy diagnostics report" needs, already gathered. */
data class PlaylistDiagnostics(
    val environment: DiagnosticsEnvironment,
    val generatedAtMs: Long,
    val playlistName: String,
    val sourceUrl: String,
    /** The round-trip facts of the probe this report was built from. */
    val probe: FetchProbe? = null,
    val parse: M3uParseStats? = null,
    val failure: PlaylistLoadFailure? = null,
    /** The EPG's last known state, as the settings pane words it. */
    val epgStatus: String = "unknown",
    val playlistStatus: String = "unknown",
    val playback: PlaybackSessionSummary? = null,
)
