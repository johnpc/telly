package com.johncorser.telly.features.settings

import com.johncorser.telly.core.settings.InMemoryKeyValueStore
import com.johncorser.telly.core.settings.ParentalControls
import com.johncorser.telly.core.settings.SettingsRepository
import com.johncorser.telly.features.diagnostics.DiagnosticsEnvironment
import com.johncorser.telly.features.diagnostics.PlaylistTestOutcome
import com.johncorser.telly.features.epg.InMemoryEpgSourceStore
import com.johncorser.telly.features.player.PlaybackSessionSummary
import com.johncorser.telly.features.playlist.FetchProbe
import com.johncorser.telly.features.playlist.InMemoryPlaylistRepository
import com.johncorser.telly.features.playlist.M3uChannel
import com.johncorser.telly.features.playlist.M3uParseStats
import com.johncorser.telly.features.playlist.M3uParser
import com.johncorser.telly.features.playlist.M3uPlaylist
import com.johncorser.telly.features.playlist.PlaylistLoadFailure
import com.johncorser.telly.features.playlist.PlaylistLoadResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Test playlist" and "Copy diagnostics report" on the per-playlist pane. */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelDiagnosticsTest {
    private val url = "http://h.example/get.php?username=bob&password=s3cret"
    private val settings = SettingsRepository(InMemoryKeyValueStore())
    private val playlists = InMemoryPlaylistRepository()
    private val shared = mutableListOf<String>()
    private var failure: PlaylistLoadFailure? = null
    private val probes = mutableListOf<String>()

    private val body =
        """
        #EXTM3U url-tvg="http://e/epg.xml"
        #EXTINF:-1 tvg-id="one" group-title="News",News One
        http://h.example/live/bob/s3cret/1.ts
        """.trimIndent()

    private fun load(requested: String): PlaylistLoadResult {
        probes += requested
        val probe = FetchProbe(sourceUrl = requested, status = 200, contentType = "audio/x-mpegurl", bytes = 120)
        failure?.let { return PlaylistLoadResult.Failed(it, probe.copy(status = 403)) }
        val playlist = M3uParser.parse(body)
        return PlaylistLoadResult.Loaded(playlist, probe, M3uParseStats.of(body, playlist))
    }

    private fun graph(): SettingsGraph =
        SettingsGraph(
            settings = settings,
            playlists = playlists,
            parental = ParentalControls(settings),
            actions =
                SettingsActions(
                    updater = PlaylistUpdater(::load, playlists),
                    updateEpgNow = { 0 },
                    backup = SettingsBackupManager(settings, playlists),
                ),
            stores = SettingsStores(epgSources = InMemoryEpgSourceStore()),
            diagnostics =
                SettingsDiagnostics(
                    environment = DiagnosticsEnvironment("0.2.0", 2, "16 (API 36)", "SHIELD"),
                    loadPlaylist = ::load,
                    playbackSession = {
                        PlaybackSessionSummary(
                            streamUrl = "http://h.example/live/bob/s3cret/1.ts",
                            rebuffers = 3,
                        )
                    },
                    clock = { 1_764_583_200_000 },
                ),
        )

    private suspend fun TestScope.openDetail(): SettingsViewModel {
        playlists.add(
            url,
            M3uPlaylist(channels = listOf(M3uChannel(title = "News One", streamUrl = "http://s/1.ts"))),
            "Living room",
        )
        val model =
            graph().viewModel(
                scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
                callbacks = SettingsCallbacks(onShareDiagnostics = { shared += it }),
            )
        model.activate(RowIds.PLAYLIST_PREFIX + url)
        return model
    }

    @Test
    fun `test playlist shows the OK dialog and reports the pass`() =
        runTest {
            val model = openDetail()

            model.activate(DiagnosticsRowIds.PLAYLIST_TEST)

            val overlay = model.state.value.overlay as SettingsOverlay.Diagnostics
            assertEquals(PlaylistTestOutcome.OK_TITLE, overlay.title)
            assertEquals("1 channels in 1 groups", overlay.lines.first())
            assertEquals("Playlist test passed", model.refreshState.value.message)
            // A test never imports: nothing was shared and no copy was replaced.
            assertTrue(shared.isEmpty())
        }

    @Test
    fun `a failing test names the reason in the dialog and the toast`() =
        runTest {
            failure = PlaylistLoadFailure.HttpStatus(403)
            val model = openDetail()

            model.activate(DiagnosticsRowIds.PLAYLIST_TEST)

            val overlay = model.state.value.overlay as SettingsOverlay.Diagnostics
            assertEquals(PlaylistTestOutcome.FAILED_TITLE, overlay.title)
            assertEquals("HTTP 403", overlay.lines.first())
            assertEquals("Playlist test failed: HTTP 403", model.refreshState.value.message)
        }

    @Test
    fun `copy diagnostics shows the report, shares it, and redacts credentials`() =
        runTest {
            val model = openDetail()

            model.activate(DiagnosticsRowIds.PLAYLIST_DIAGNOSTICS)

            val overlay = model.state.value.overlay as SettingsOverlay.Diagnostics
            assertEquals(DIAGNOSTICS_TITLE, overlay.title)
            assertTrue(overlay.lines.contains("App: 0.2.0 (2)"))
            assertTrue(overlay.lines.contains("Playlist: Living room"))
            assertTrue(overlay.lines.contains("  Rebuffers: 3"))
            assertEquals(1, shared.size)
            assertFalse(shared.single(), shared.single().contains("s3cret"))
            assertEquals(overlay.lines.joinToString("\n"), overlay.shareText)
            assertEquals("Diagnostics report copied", model.refreshState.value.message)
        }

    @Test
    fun `the report sheet renders every line plus the copied note`() =
        runTest {
            val model = openDetail()

            model.activate(DiagnosticsRowIds.PLAYLIST_DIAGNOSTICS)
            val overlay = model.state.value.overlay as SettingsOverlay.Diagnostics

            val rows = diagnosticsRows(overlay)
            assertEquals(overlay.lines.size + 1, rows.size)
            assertEquals(COPIED_NOTE, (rows.last() as SettingsRow.Action).title)
        }

    @Test
    fun `diagnostics rows carry no copied note for a plain test result`() {
        val rows = diagnosticsRows(SettingsOverlay.Diagnostics("t", listOf("a", "b")))

        assertEquals(2, rows.size)
        assertEquals("a", (rows.first() as SettingsRow.Action).title)
    }
}
