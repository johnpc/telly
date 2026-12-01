package com.johncorser.telly.features.playlist

import org.junit.Assert.assertEquals
import org.junit.Test

/** The one place the persisted update/failure stamps are interpreted. */
class PlaylistHealthTest {
    @Test
    fun `no stamps at all is never updated`() {
        assertEquals(PlaylistHealth.NeverUpdated, PlaylistHealth.of(PlaylistStamps()))
    }

    @Test
    fun `an import with no later failure is updated`() {
        assertEquals(
            PlaylistHealth.Updated(500),
            PlaylistHealth.of(PlaylistStamps(lastUpdatedMs = 500)),
        )
    }

    @Test
    fun `a failure after the last import wins and carries the last success`() {
        val stamps = PlaylistStamps(lastUpdatedMs = 500, lastFailure = "HTTP 403", lastFailedAtMs = 900)

        assertEquals(PlaylistHealth.Failed("HTTP 403", 900, 500), PlaylistHealth.of(stamps))
    }

    @Test
    fun `an import after a failure clears it`() {
        val stamps = PlaylistStamps(lastUpdatedMs = 1_200, lastFailure = "HTTP 403", lastFailedAtMs = 900)

        assertEquals(PlaylistHealth.Updated(1_200), PlaylistHealth.of(stamps))
    }

    @Test
    fun `a failure with no stamp is ignored (the sentinel is read once)`() {
        val stamps = PlaylistStamps(lastUpdatedMs = 0, lastFailure = "HTTP 403", lastFailedAtMs = 0)

        assertEquals(PlaylistHealth.NeverUpdated, PlaylistHealth.of(stamps))
    }
}
