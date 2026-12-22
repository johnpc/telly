package com.johncorser.telly.core.input

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyReleasePairingTest {
    private val pairing = KeyReleasePairing()

    @Test
    fun `a press and its release both pass`() {
        assertFalse(pairing.orphan(down = true, repeatCount = 0))
        assertFalse(pairing.orphan(down = false, repeatCount = 0))
    }

    @Test
    fun `a release with no press here is an orphan`() {
        assertTrue(pairing.orphan(down = false, repeatCount = 0))
    }

    @Test
    fun `auto-repeats of a hold that started elsewhere do not legitimise the release`() {
        assertFalse(pairing.orphan(down = true, repeatCount = 2))
        assertFalse(pairing.orphan(down = true, repeatCount = 3))
        assertTrue(pairing.orphan(down = false, repeatCount = 0))
    }

    @Test
    fun `a held press on this node still pairs with its release`() {
        assertFalse(pairing.orphan(down = true, repeatCount = 0))
        assertFalse(pairing.orphan(down = true, repeatCount = 1))
        assertFalse(pairing.orphan(down = false, repeatCount = 0))
    }

    @Test
    fun `each release consumes the press so the next bare release is an orphan again`() {
        pairing.orphan(down = true, repeatCount = 0)
        pairing.orphan(down = false, repeatCount = 0)
        assertTrue(pairing.orphan(down = false, repeatCount = 0))
    }

    @Test
    fun `losing focus forgets the press`() {
        pairing.orphan(down = true, repeatCount = 0)
        pairing.reset()
        assertTrue(pairing.orphan(down = false, repeatCount = 0))
    }
}
