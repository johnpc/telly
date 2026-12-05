package com.johncorser.telly.features.player

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EngineReconnectorTest {
    private val player = mockk<ExoPlayer>(relaxed = true)
    private val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
    private val log = mutableListOf<String>()

    private fun reconnector(policy: ReconnectPolicy = ReconnectPolicy()) =
        EngineReconnector(player, policy, { d, t -> scheduled += d to t }) { log += it }

    private fun fire() = scheduled.removeAt(0).second()

    private fun timeout() = PlaybackException("t", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)

    @Test
    fun `every attempt is numbered, delayed per the budget and written to the health log`() {
        val reconnector = reconnector()

        assertEquals(PlayerState.Reconnecting(1, 4), reconnector.onError(timeout()))
        assertEquals(1_000L, scheduled.single().first)
        fire()
        assertEquals(PlayerState.Reconnecting(2, 4), reconnector.onError(timeout()))
        assertEquals(2_000L, scheduled.single().first)

        assertEquals(
            listOf("reconnect 1/4 in 1000ms: Connection timed out", "reconnect 2/4 in 2000ms: Connection timed out"),
            log,
        )
        verify(exactly = 1) { player.prepare() }
    }

    @Test
    fun `a spent budget surfaces the displayable cause and logs it`() {
        val reconnector = reconnector(ReconnectPolicy(maxAttempts = 1))
        reconnector.onError(timeout())
        fire()

        assertEquals(PlayerState.Error("Connection timed out"), reconnector.onError(timeout()))
        assertEquals("reconnect budget spent: Connection timed out", log.last())
    }

    @Test
    fun `a live stream's clean EOF restarts from the live edge on the same budget`() {
        val reconnector = reconnector()
        every { player.isCurrentMediaItemLive } returns true

        assertEquals(PlayerState.Reconnecting(1, 4), reconnector.onDrop())
        fire()

        verify {
            player.stop()
            player.seekToDefaultPosition()
            player.prepare()
        }
        assertEquals("reconnect 1/4 in 1000ms: ${PlaybackFailure.DROPPED}", log.single())
    }

    @Test
    fun `thirty seconds of stable playback restore the budget`() {
        val reconnector = reconnector(ReconnectPolicy(maxAttempts = 1))
        reconnector.onError(timeout())
        fire()

        reconnector.onReady()
        assertEquals(EngineReconnector.STABLE_MS, scheduled.single().first)
        fire()

        assertEquals(PlayerState.Reconnecting(1, 1), reconnector.onError(timeout()))
        assertEquals("reconnect budget restored after 30000ms stable", log[1])
    }

    @Test
    fun `an error inside the stable window keeps the spent budget`() {
        val reconnector = reconnector(ReconnectPolicy(maxAttempts = 1))
        reconnector.onError(timeout())
        fire()
        reconnector.onReady()
        val stableRestore = scheduled.removeAt(0).second

        assertEquals(PlayerState.Error("Connection timed out"), reconnector.onError(timeout()))
        stableRestore() // retired: the error bumped the epoch
        assertEquals(PlayerState.Error("Connection timed out"), reconnector.onError(timeout()))
    }

    @Test
    fun `reset retires a pending retry and the stable restore alike`() {
        val reconnector = reconnector()
        reconnector.onError(timeout())
        reconnector.onReady()

        reconnector.reset()
        scheduled.forEach { it.second() }

        verify(exactly = 0) { player.prepare() }
    }
}
