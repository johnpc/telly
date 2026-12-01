package com.johncorser.telly.features.settings

import com.johncorser.telly.features.playlist.PlaylistStamps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the per-playlist pane words the stored stamps. */
class PlaylistStatusTextTest {
    @Test
    fun `an unused playlist reads never updated`() {
        assertEquals("Never updated", PlaylistStatusText.playlist(PlaylistStamps()))
        assertEquals("Never fetched", PlaylistStatusText.epg(PlaylistStamps()))
    }

    @Test
    fun `a failure names its typed reason`() {
        val summary =
            PlaylistStatusText.playlist(
                PlaylistStamps(lastUpdatedMs = 1_000, lastFailure = "HTTP 403", lastFailedAtMs = 2_000),
            )

        assertTrue(summary, summary.startsWith("Failed "))
        assertTrue(summary, summary.endsWith(": HTTP 403"))
    }

    @Test
    fun `a successful import reads updated`() {
        assertTrue(PlaylistStatusText.playlist(PlaylistStamps(lastUpdatedMs = 2_000)).startsWith("Updated "))
    }

    @Test
    fun `the epg line follows its own two stamps`() {
        assertTrue(PlaylistStatusText.epg(PlaylistStamps(epgLastUpdatedMs = 5_000)).startsWith("Updated "))
        assertTrue(
            PlaylistStatusText
                .epg(PlaylistStamps(epgLastUpdatedMs = 5_000, epgFailedAtMs = 9_000))
                .startsWith("Failed "),
        )
    }
}
