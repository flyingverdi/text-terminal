package dev.textterminal.launcher

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import dev.textterminal.core.Facing
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phone's compass for Flight Radar and the GNSS sky plot: which way
 * the top of the phone points when it lies flat, or the back camera points
 * when it's held up, in degrees from true north (magnetic north corrected
 * by the local declination once [setPlace] gives a place). Uses the fused
 * rotation vector,
 * else the magnetometer-only one, else accelerometer plus magnetometer.
 * Smoothed and published [TICK_MS] apart; null when the phone has no compass.
 * Only runs between [start] and [stop].
 */
class HeadingReader(context: Context) {
    private val manager: SensorManager? = context.getSystemService(SensorManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val rotation = manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        ?: manager?.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    private val accel = if (rotation == null) manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null
    private val mag = manager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    val available: Boolean = rotation != null || (accel != null && mag != null)

    private val _facing = MutableStateFlow<Facing?>(null)
    val facing: StateFlow<Facing?> = _facing.asStateFlow()

    private var declination = 0.0
    private var unsure = false
    private var gravity: FloatArray? = null
    private var field: FloatArray? = null

    /** Smoothed direction as a unit vector, so 359 and 1 degrees average to 0. */
    private var sx = 0.0
    private var sy = 0.0
    private var have = false

    private val matrix = FloatArray(9)
    private val remapped = FloatArray(9)
    private val angles = FloatArray(3)

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> {
                    SensorManager.getRotationMatrixFromVector(matrix, event.values)
                    onMatrix()
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    gravity = event.values.clone()
                    fromAccelMag()
                }
                Sensor.TYPE_MAGNETIC_FIELD -> {
                    field = event.values.clone()
                    fromAccelMag()
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
            if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD) {
                unsure = accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE || accuracy == SensorManager.SENSOR_STATUS_ACCURACY_LOW
            }
        }
    }

    private fun fromAccelMag() {
        val g = gravity ?: return
        val m = field ?: return
        if (SensorManager.getRotationMatrix(matrix, null, g, m)) onMatrix()
    }

    private fun onMatrix() {
        // Upright, the useful direction is out of the back of the phone, not its top.
        SensorManager.getOrientation(matrix, angles)
        val upright = abs(Math.toDegrees(angles[1].toDouble())) > 50
        if (upright) {
            SensorManager.remapCoordinateSystem(matrix, SensorManager.AXIS_X, SensorManager.AXIS_Z, remapped)
            SensorManager.getOrientation(remapped, angles)
        }
        val a = angles[0].toDouble()
        if (!have) {
            sx = cos(a)
            sy = sin(a)
            have = true
        } else {
            sx += (cos(a) - sx) * SMOOTHING
            sy += (sin(a) - sy) * SMOOTHING
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (have) {
                val deg = Math.toDegrees(atan2(sy, sx)) + declination
                _facing.value = Facing((deg % 360 + 360) % 360, unsure)
            }
            handler.postDelayed(this, TICK_MS)
        }
    }

    /** Where the phone is, for the gap between magnetic and true north there. */
    fun setPlace(latitude: Double, longitude: Double) {
        declination = GeomagneticField(latitude.toFloat(), longitude.toFloat(), 0f, System.currentTimeMillis())
            .declination.toDouble()
    }

    fun start() {
        val m = manager ?: return
        if (!available) return
        listOfNotNull(rotation, accel, mag).forEach { m.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI, handler) }
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun stop() {
        manager?.unregisterListener(listener)
        handler.removeCallbacks(tick)
    }

    companion object {
        const val TICK_MS = 150L
        private const val SMOOTHING = 0.2
    }
}
