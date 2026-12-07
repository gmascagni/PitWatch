package com.pitwatch.app.transport

import com.pitwatch.app.protocol.ControllerEvent
import com.pitwatch.app.protocol.LocalAccessMode
import com.pitwatch.app.protocol.MeatAlarmAction
import com.pitwatch.app.protocol.ProtocolCodec
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Deterministic-yet-organic Big Green Egg / EGG Genius physics simulator emitting genuine protocol events
 * (`temps`, `set_temp`, `open_pit`, `opened`/`closed`, `meat_alarm`, etc.) so graphing,
 * alarms, Auto Slow-Down, and Cook Logs can be tested cleanly off-hardware.
 */
class SimulatedTransport(
    private val onEvent: (ControllerEvent) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var simJob: Job? = null

    private var setTempF = 225.0
    private var pitTempF = 218.0
    private var meat1F = 148.0
    private var meat2F = 142.0
    private var meat3F = Double.NaN // Unplugged probe 3 by default unless activated
    private var blowerPct = 28.0
    private var lidOpen = false
    private var openPitEnabled = true
    private var lidOpenedRemainingTicks = 0
    private var packetDropRemainingTicks = 0
    private var scale = TempScale.FAHRENHEIT
    private var cookId = 884201
    private var tickSec = (System.currentTimeMillis() / 1000L).toInt()
    private var localAccess = LocalAccessMode.AUTHENTICATED
    private var deviceName = "Demo EGG"

    private val meatAlarmAction = Array(3) { MeatAlarmAction.OFF }
    private val meatDoneWire = IntArray(3) { TemperatureUnits.fahrenheitToWire(203) }
    private val meatWarmWire = IntArray(3) { TemperatureUnits.fahrenheitToWire(165) }

    val isRunning: Boolean
        get() = simJob?.isActive == true

    fun start() {
        if (simJob?.isActive == true) return
        setTempF = 225.0
        pitTempF = 218.0
        meat1F = 148.0
        meat2F = 142.0
        meat3F = Double.NaN
        blowerPct = 28.0
        lidOpen = false
        lidOpenedRemainingTicks = 0
        packetDropRemainingTicks = 0
        tickSec = (System.currentTimeMillis() / 1000L).toInt()
        onEvent(
            ControllerEvent.DeviceIdentity(
                deviceId = 376356,
                hwId = 14,
                uid = "sim-376356",
                deviceName = deviceName,
                pin = 4321,
                disabled = false
            )
        )
        onEvent(
            ControllerEvent.FirmwareVersions(
                wifi = "sim-2.4",
                app = "sim-6.8",
                boot = "1.0",
                host = "esp32-sim"
            )
        )
        onEvent(ControllerEvent.LocalAccessChanged(localAccess))
        onEvent(ControllerEvent.TempScaleChanged(scale))
        onEvent(ControllerEvent.SetTempLimits(TemperatureUnits.fahrenheitToWire(100), TemperatureUnits.fahrenheitToWire(500)))
        onEvent(ControllerEvent.OpenPitConfig(openPitEnabled, 240, 60, 60, lidOpen))
        onEvent(ControllerEvent.Synced)

        simJob = scope.launch {
            while (isActive) {
                stepPhysics()
                delay(1_000L)
            }
        }
    }

    fun stop() {
        simJob?.cancel()
        simJob = null
    }

    fun handleCommand(json: String): Boolean {
        val event = ProtocolCodec.parse(json) ?: return false
        when (event) {
            is ControllerEvent.SetTempUpdated -> {
                setTempF = (TemperatureUnits.wireToDisplayFloat(event.valueWire, TempScale.FAHRENHEIT) ?: 225f).toDouble()
                onEvent(ControllerEvent.SetTempUpdated(event.valueWire))
            }
            is ControllerEvent.OpenPitConfig -> {
                openPitEnabled = event.enabled
                onEvent(ControllerEvent.OpenPitConfig(openPitEnabled, 240, 60, 60, lidOpen))
            }
            is ControllerEvent.TempScaleChanged -> {
                scale = event.scale
                onEvent(event)
            }
            is ControllerEvent.LocalAccessChanged -> {
                localAccess = event.mode
                onEvent(event)
            }
            is ControllerEvent.DeviceIdentity -> {
                event.deviceName?.let {
                    deviceName = it
                    onEvent(
                        ControllerEvent.DeviceIdentity(
                            deviceId = 376356,
                            hwId = 14,
                            uid = "sim-376356",
                            deviceName = it,
                            pin = 4321,
                            disabled = false
                        )
                    )
                }
            }
            is ControllerEvent.MeatAlarmConfig -> {
                val idx = event.sensor - 1
                if (idx in 0..2) {
                    meatAlarmAction[idx] = event.action
                    event.doneTempWire?.let { meatDoneWire[idx] = it }
                    event.warmTempWire?.let { meatWarmWire[idx] = it }
                }
                onEvent(event)
            }
            is ControllerEvent.StepStatus -> {
                onEvent(event.copy(active = event.index == 0))
            }
            ControllerEvent.Ping -> onEvent(ControllerEvent.Pong)
            else -> Unit
        }
        return true
    }

    // Simulator test controls for verifying UI, Ramp Mode, and alarms offline
    fun triggerLidOpen(durationSec: Int = 20) {
        lidOpen = true
        lidOpenedRemainingTicks = durationSec
        onEvent(ControllerEvent.LidStateChanged(true))
    }

    fun triggerPitSpike() {
        pitTempF = setTempF + 38.0
    }

    fun triggerPitDrop() {
        pitTempF = setTempF - 36.0
    }

    fun triggerPacketLoss(seconds: Int = 70) {
        packetDropRemainingTicks = seconds
    }

    fun fastForwardMeatNearTarget(probeIndex: Int = 1, degreesBelowTargetF: Double = 4.0) {
        val idx = (probeIndex - 1).coerceIn(0, 2)
        val targetF = TemperatureUnits.wireToDisplayFloat(meatDoneWire[idx], TempScale.FAHRENHEIT)?.toDouble() ?: 203.0
        val newVal = (targetF - degreesBelowTargetF).coerceAtLeast(100.0)
        when (probeIndex) {
            1 -> meat1F = newVal
            2 -> meat2F = newVal
            3 -> meat3F = newVal
        }
    }

    fun toggleProbe3Plugged() {
        meat3F = if (meat3F.isNaN()) 135.0 else Double.NaN
    }

    private fun stepPhysics() {
        tickSec++
        if (lidOpen) {
            pitTempF -= 1.2
            blowerPct = 0.0
            lidOpenedRemainingTicks--
            if (lidOpenedRemainingTicks <= 0) {
                lidOpen = false
                onEvent(ControllerEvent.LidStateChanged(false))
            }
        } else {
            val error = setTempF - pitTempF
            val targetBlower = (error * 4.8 + 18.0).coerceIn(0.0, 100.0)
            blowerPct += (targetBlower - blowerPct) * 0.35
            val heatDelta = (blowerPct - 18.0) * 0.025 + Random.nextDouble(-0.18, 0.18)
            pitTempF = (pitTempF + heatDelta).coerceIn(65.0, 550.0)
        }

        fun stepMeat(current: Double, rate: Double): Double {
            if (current.isNaN()) return current
            val diff = pitTempF - current
            val stallFactor = if (current in 158.0..171.0) 0.28 else 1.0
            return current + (diff * rate * stallFactor)
        }

        meat1F = stepMeat(meat1F, 0.0028)
        meat2F = stepMeat(meat2F, 0.0022)
        meat3F = stepMeat(meat3F, 0.0025)

        if (packetDropRemainingTicks > 0) {
            packetDropRemainingTicks--
            return
        }

        fun toWire(degF: Double): Int =
            if (degF.isNaN()) TemperatureUnits.TEMP_UNPLUGGED
            else TemperatureUnits.fahrenheitToWire(degF.roundToInt())

        onEvent(
            ControllerEvent.TempsFrame(
                sec = tickSec,
                cookId = cookId,
                setTempWire = TemperatureUnits.fahrenheitToWire(setTempF.roundToInt()),
                blowerRaw = (blowerPct * 100.0).roundToInt().coerceIn(0, 10_000),
                pitWire = toWire(pitTempF),
                meat1Wire = toWire(meat1F),
                meat2Wire = toWire(meat2F),
                meat3Wire = toWire(meat3F)
            )
        )
    }
}
