package com.example.mse.data.source

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.example.mse.model.Vec3
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emptyFlow

interface MotionSource {
    val hasAccel: Boolean
    val hasGyro: Boolean
    val hasCompass: Boolean
    fun accel(): Flow<Vec3>
    fun gyro(): Flow<Vec3>
    fun headingDeg(): Flow<Float>
}

class PhoneMotionSource(context: Context) : MotionSource {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotation = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val magnetic = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val accelSensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroSensor = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    override val hasAccel = accelSensor != null
    override val hasGyro = gyroSensor != null
    override val hasCompass = rotation != null || (magnetic != null && accelSensor != null)

    private fun vectorFlow(sensor: Sensor?): Flow<Vec3> = if (sensor == null) emptyFlow() else callbackFlow {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                trySend(Vec3(e.values[0], e.values[1], e.values[2]))
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { manager.unregisterListener(listener) }
    }.conflate()

    override fun accel() = vectorFlow(accelSensor)

    override fun gyro() = vectorFlow(gyroSensor)

    // ROTATION_VECTOR — уже злиті датчиком дані (стабільніший азимут); без нього рахуємо з акселерометра + магнітометра.
    override fun headingDeg(): Flow<Float> = if (!hasCompass) emptyFlow() else callbackFlow {
        val matrix = FloatArray(9)
        val orientation = FloatArray(3)
        var gravity: FloatArray? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val ok = when (e.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(matrix, e.values); true
                    }
                    Sensor.TYPE_ACCELEROMETER -> { gravity = e.values.clone(); false }
                    else -> {
                        val g = gravity
                        g != null && SensorManager.getRotationMatrix(matrix, null, g, e.values)
                    }
                }
                if (!ok) return
                SensorManager.getOrientation(matrix, orientation)
                trySend(((Math.toDegrees(orientation[0].toDouble()) + 360) % 360).toFloat())
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        if (rotation != null) {
            manager.registerListener(listener, rotation, SensorManager.SENSOR_DELAY_UI)
        } else {
            manager.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_UI)
            manager.registerListener(listener, magnetic, SensorManager.SENSOR_DELAY_UI)
        }
        awaitClose { manager.unregisterListener(listener) }
    }.conflate()
}
