package com.johncorser.telly.features.settings

/**
 * Row ids of the per-playlist Diagnostics block (telly addition; the
 * captured reference tree lives in [RowIds]).
 */
object DiagnosticsRowIds {
    /** "Last update": the typed outcome of the newest load attempt. */
    const val PLAYLIST_STATUS = "playlist.status"

    /** "Test playlist": fetch + parse without importing, then report. */
    const val PLAYLIST_TEST = "playlist.test"

    /** "Copy diagnostics report": clipboard + share + on-screen text. */
    const val PLAYLIST_DIAGNOSTICS = "playlist.diagnostics"
}
