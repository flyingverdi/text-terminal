package dev.textterminal.launcher

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import dev.textterminal.core.SensorKind
import dev.textterminal.core.SensorSnapshot
import dev.textterminal.core.SensorState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reads the phone's sensors for Sensor Viewer. Nothing is registered until
 * [start] and everything is released in [stop], so the sensors only run
 * while the screen is visible. Readings arrive many times a second; the
 * screen is updated [TICK_MS] apart and the sparklines every
 * [RECORD_EVERY] ticks, so they cover a few seconds.
 */
class SensorReader(context: Context) {
    private val manager: SensorManager? = context.getSystemService(SensorManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    /** The sensor behind each kind, or null when the phone has none. */
    private val sensors: Map<SensorKind, Sensor?> = SensorKind.entries.associateWith { manager?.getDefaultSensor(TYPES.getValue(it)) }

    private val _snapshot = MutableStateFlow(
        SensorSnapshot(
            sensors.mapValues { (kind, sensor) ->
                SensorState(kind, available = sensor != null, name = sensor?.name, maxRange = sensor?.maximumRange?.toDouble())
            },
        ),
    )
    val snapshot: StateFlow<SensorSnapshot> = _snapshot.asStateFlow()

    /** The newest raw reading of each kind, written on the main thread by [listener]. */
    private val latest = mutableMapOf<SensorKind, List<Double>>()
    private val kindOf: Map<Sensor, SensorKind> = sensors.entries.mapNotNull { (k, s) -> s?.let { it to k } }.toMap()
    private var ticks = 0

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val kind = kindOf[event.sensor] ?: return
            val n = if (kind.axes == 3) 3 else 1
            latest[kind] = List(minOf(n, event.values.size)) { event.values[it].toDouble() }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val tick = object : Runnable {
        override fun run() {
            val record = ticks++ % RECORD_EVERY == 0
            val current = _snapshot.value.sensors
            _snapshot.value = SensorSnapshot(
                current.mapValues { (kind, state) -> latest[kind]?.let { state.withReading(it, record) } ?: state },
            )
            handler.postDelayed(this, TICK_MS)
        }
    }

    fun start() {
        val m = manager ?: return
        sensors.forEach { (kind, sensor) ->
            if (sensor != null) m.registerListener(listener, sensor, if (kind.axes == 3) SensorManager.SENSOR_DELAY_GAME else SensorManager.SENSOR_DELAY_UI, handler)
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun stop() {
        manager?.unregisterListener(listener)
        handler.removeCallbacks(tick)
    }

    private val SensorKind.axes get() = if (this == SensorKind.ACCEL || this == SensorKind.GYRO || this == SensorKind.MAG) 3 else 1

    companion object {
        const val TICK_MS = 100L
        const val RECORD_EVERY = 3

        private val TYPES = mapOf(
            SensorKind.ACCEL to Sensor.TYPE_ACCELEROMETER,
            SensorKind.GYRO to Sensor.TYPE_GYROSCOPE,
            SensorKind.MAG to Sensor.TYPE_MAGNETIC_FIELD,
            SensorKind.PRESSURE to Sensor.TYPE_PRESSURE,
            SensorKind.LIGHT to Sensor.TYPE_LIGHT,
            SensorKind.PROXIMITY to Sensor.TYPE_PROXIMITY,
        )
    }
}
