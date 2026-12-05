package com.johncorser.telly.features.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReconnectPolicyTest {
    @Test
    fun `four attempts back off 1, 2, 4, 8 seconds, then the budget runs out`() {
        val policy = ReconnectPolicy()

        val steps = (1..ReconnectPolicy.MAX_ATTEMPTS).map { policy.next()!! }

        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L), steps.map { it.delayMs })
        assertEquals(listOf(1, 2, 3, 4), steps.map { it.number })
        assertEquals(setOf(4), steps.map { it.of }.toSet())
        assertNull(policy.next())
    }

    @Test
    fun `reset restores the full budget`() {
        val policy = ReconnectPolicy(maxAttempts = 2)
        policy.next()
        policy.next()
        assertNull(policy.next())

        policy.reset()

        assertEquals(ReconnectAttempt(1, 2, 1_000L), policy.next())
    }

    @Test
    fun `the delay never exceeds the cap (contract C13 - 8, 8, 8)`() {
        val policy = ReconnectPolicy(maxAttempts = 10, baseDelayMs = 1_000L, maxDelayMs = 8_000L)

        val delays = (1..10).mapNotNull { policy.next()?.delayMs }

        assertEquals(10, delays.size)
        assertEquals(8_000L, delays.max())
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 8_000L), delays.take(5))
    }
}
