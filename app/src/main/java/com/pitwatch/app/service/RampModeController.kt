package com.pitwatch.app.service

import com.pitwatch.app.data.RampModeConfig
import com.pitwatch.app.protocol.TemperatureUnits
import kotlin.math.roundToInt

data class RampEvaluationResult(
    val isRamping: Boolean,
    val progressFraction: Float,
    val computedPitTargetWire: Int?,
    val shouldSendCommand: Boolean
)

/**
 * Progressive Ramp Mode controller.
 * Smoothly steps down pit setpoint toward [RampModeConfig.holdPitWire] as the control meat
 * probe approaches its target temperature, preventing carry-over overcooking.
 *
 * [evaluate] is strictly read-only so UI observers never consume command cooldowns; only the
 * background monitor service calls [ensureBasePitTarget] and [markCommandSent] after dispatch.
 */
class RampModeController(
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private var basePitTargetWire: Int? = null
    private var lastCommandedSetTempWire: Int? = null
    private var lastCommandSentAtMs: Long = 0L

    fun setBasePitTarget(pitTargetWire: Int) {
        synchronized(lock) {
            basePitTargetWire = pitTargetWire
            lastCommandedSetTempWire = null
            lastCommandSentAtMs = 0L
        }
    }

    fun ensureBasePitTarget(pitTargetWire: Int) {
        synchronized(lock) {
            if (basePitTargetWire == null && TemperatureUnits.isValidReading(pitTargetWire)) {
                basePitTargetWire = pitTargetWire
            }
        }
    }

    fun markCommandSent(quantizedWire: Int) {
        synchronized(lock) {
            lastCommandedSetTempWire = quantizedWire
            lastCommandSentAtMs = nowMsProvider()
        }
    }

    fun reset() {
        synchronized(lock) {
            basePitTargetWire = null
            lastCommandedSetTempWire = null
            lastCommandSentAtMs = 0L
        }
    }

    fun evaluate(
        config: RampModeConfig,
        currentSetTempWire: Int,
        meatWire: Int,
        meatTargetWire: Int,
        minSetpointWire: Int = TemperatureUnits.fahrenheitToWire(100)
    ): RampEvaluationResult {
        if (!config.enabled ||
            !TemperatureUnits.isValidReading(meatWire) ||
            !TemperatureUnits.isValidReading(meatTargetWire) ||
            config.startDeltaWire <= 0
        ) {
            return RampEvaluationResult(false, 0f, null, false)
        }

        val snapshotAnchor: Int
        val lastSent: Int?
        val lastSentAt: Long
        synchronized(lock) {
            snapshotAnchor = basePitTargetWire ?: currentSetTempWire
            lastSent = lastCommandedSetTempWire
            lastSentAt = lastCommandSentAtMs
        }

        if (snapshotAnchor <= config.holdPitWire) {
            return RampEvaluationResult(false, 0f, null, false)
        }

        val rampStartTemp = meatTargetWire - config.startDeltaWire
        if (meatWire < rampStartTemp) {
            return RampEvaluationResult(false, 0f, snapshotAnchor, false)
        }

        val progress = ((meatWire - rampStartTemp).toFloat() / config.startDeltaWire.toFloat())
            .coerceIn(0f, 1f)

        val rawDesired = snapshotAnchor - ((snapshotAnchor - config.holdPitWire) * progress).roundToInt()
        val quantum = config.stepQuantumWire.coerceAtLeast(10)
        val stepsFromHold = ((rawDesired - config.holdPitWire) / quantum.toFloat()).roundToInt()
        val quantized = (config.holdPitWire + stepsFromHold * quantum)
            .coerceIn(maxOf(config.holdPitWire, minSetpointWire), snapshotAnchor)

        val now = nowMsProvider()
        val steppedLower = quantized < currentSetTempWire - (quantum / 2) &&
            (lastSent == null || quantized < lastSent)
        val cooledDownRate = (now - lastSentAt) >= 15_000L

        val shouldSend = steppedLower && cooledDownRate

        return RampEvaluationResult(
            isRamping = true,
            progressFraction = progress,
            computedPitTargetWire = quantized,
            shouldSendCommand = shouldSend
        )
    }
}
