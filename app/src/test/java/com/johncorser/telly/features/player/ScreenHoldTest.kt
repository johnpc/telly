package com.johncorser.telly.features.player

import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ScreenHoldTest {
    private val flowing =
        listOf(PlayerState.Playing, PlayerState.Buffering, PlayerState.Reconnecting(attempt = 2, of = 4))
    private val stopped =
        listOf(PlayerState.Idle, PlayerState.Ended, PlayerState.Error("HTTP 503"))

    @Test
    fun `playing, buffering and reconnecting hold the screen`() {
        flowing.forEach { assertEquals(it.toString(), ScreenHold.Held, ScreenHold.of(it, paused = false)) }
    }

    @Test
    fun `idle, ended and failed streams release the screen`() {
        stopped.forEach { assertEquals(it.toString(), ScreenHold.Released, ScreenHold.of(it, paused = false)) }
    }

    @Test
    fun `a user pause releases the screen whatever the engine reports`() {
        (flowing + stopped).forEach {
            assertEquals(it.toString(), ScreenHold.Released, ScreenHold.of(it, paused = true))
        }
    }

    @Test
    fun `the hold sets keepScreenOn during playback and clears it on pause`() {
        val view = View(ApplicationProvider.getApplicationContext())
        assertFalse(view.keepScreenOn)

        ScreenHold.of(PlayerState.Playing, paused = false).applyTo(view)
        assertTrue(view.keepScreenOn)

        ScreenHold.of(PlayerState.Playing, paused = true).applyTo(view)
        assertFalse(view.keepScreenOn)

        ScreenHold.of(PlayerState.Buffering, paused = false).applyTo(view)
        assertTrue(view.keepScreenOn)

        ScreenHold.of(PlayerState.Idle, paused = false).applyTo(view)
        assertFalse(view.keepScreenOn)
    }
}
