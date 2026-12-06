package com.pitwatch.app.transport

/**
 * Pure Kotlin reconnect & failover pacing policy.
 * Enforces bounded-cap infinite backoff (never stops trying after 75s), a failover cooldown
 * window so BLE <-> LAN drops cannot enter an unpaced ECONNREFUSED ping-pong storm, and
 * strict BLE <-> LAN alternation in AUTO mode so neither transport starves the other.
 */
class ReconnectPolicy(
    private val backoffScheduleMs: LongArray = DEFAULT_BACKOFF_MS,
    private val failoverCooldownMs: Long = DEFAULT_FAILOVER_COOLDOWN_MS
) {
    private var attemptIndex: Int = 0
    private var lastLanAttemptMs: Long = Long.MIN_VALUE / 2
    private var lastBleAttemptMs: Long = Long.MIN_VALUE / 2
    private var nextAutoPrefersBle: Boolean = true

    fun nextDelayMs(): Long {
        val idx = attemptIndex.coerceAtMost(backoffScheduleMs.lastIndex)
        attemptIndex++
        return backoffScheduleMs[idx]
    }

    fun resetBackoff() {
        attemptIndex = 0
    }

    fun canAttemptImmediateLanFailover(nowMs: Long): Boolean =
        (nowMs - lastLanAttemptMs) >= failoverCooldownMs

    fun canAttemptImmediateBleFailover(nowMs: Long): Boolean =
        (nowMs - lastBleAttemptMs) >= failoverCooldownMs

    fun markLanAttempt(nowMs: Long) {
        lastLanAttemptMs = nowMs
    }

    fun markBleAttempt(nowMs: Long) {
        lastBleAttemptMs = nowMs
    }

    fun preferBleNext() {
        nextAutoPrefersBle = true
    }

    fun preferLanNext() {
        nextAutoPrefersBle = false
    }

    fun nextAutoPrefersBleAndFlip(hasBle: Boolean, hasLan: Boolean): Boolean {
        if (!hasBle) return false
        if (!hasLan) return true
        val pick = nextAutoPrefersBle
        nextAutoPrefersBle = !nextAutoPrefersBle
        return pick
    }

    fun resetAll() {
        attemptIndex = 0
        lastLanAttemptMs = Long.MIN_VALUE / 2
        lastBleAttemptMs = Long.MIN_VALUE / 2
        nextAutoPrefersBle = true
    }

    companion object {
        val DEFAULT_BACKOFF_MS = longArrayOf(3_000L, 6_000L, 12_000L, 24_000L, 30_000L, 60_000L)
        const val DEFAULT_FAILOVER_COOLDOWN_MS = 15_000L
    }
}
