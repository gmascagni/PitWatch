package com.pitwatch.app

import com.pitwatch.app.transport.ReconnectPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectPolicyTest {
    @Test
    fun `backoff caps cleanly and never terminates after 75 seconds`() {
        val policy = ReconnectPolicy()
        val delays = (1..10).map { policy.nextDelayMs() }
        assertEquals(listOf(3_000L, 6_000L, 12_000L, 24_000L, 30_000L, 60_000L, 60_000L, 60_000L, 60_000L, 60_000L), delays)

        policy.resetBackoff()
        assertEquals(3_000L, policy.nextDelayMs())
    }

    @Test
    fun `failover cooldown blocks immediate BLE LAN ping-pong storm`() {
        val policy = ReconnectPolicy(failoverCooldownMs = 15_000L)
        assertTrue(policy.canAttemptImmediateLanFailover(1_000L))
        policy.markLanAttempt(1_000L)
        assertFalse(policy.canAttemptImmediateLanFailover(1_005L))
        assertFalse(policy.canAttemptImmediateLanFailover(15_999L))
        assertTrue(policy.canAttemptImmediateLanFailover(16_000L))
    }

    @Test
    fun `AUTO mode strictly alternates BLE and LAN so BLE never starves at 60s backoff`() {
        val policy = ReconnectPolicy()
        val picks = (1..6).map {
            policy.nextAutoPrefersBleAndFlip(hasBle = true, hasLan = true)
        }
        assertEquals(listOf(true, false, true, false, true, false), picks)

        assertFalse(policy.nextAutoPrefersBleAndFlip(hasBle = false, hasLan = true))
        assertTrue(policy.nextAutoPrefersBleAndFlip(hasBle = true, hasLan = false))
    }
}
