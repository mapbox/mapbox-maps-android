package com.mapbox.maps.plugin.locationcomponent

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.SensorManager.AXIS_MINUS_X
import android.hardware.SensorManager.AXIS_MINUS_Y
import android.hardware.SensorManager.AXIS_MINUS_Z
import android.hardware.SensorManager.AXIS_X
import android.hardware.SensorManager.AXIS_Y
import android.hardware.SensorManager.AXIS_Z
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import androidx.annotation.RestrictTo
import com.mapbox.maps.logW
import kotlin.math.PI
import kotlin.math.abs

/**
 * This class handles compass events and tracks the current device heading.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class LocationCompassEngine(context: Context) : SensorEventListener {
  private val windowManager: WindowManager =
    context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
  private val sensorManager: SensorManager =
    context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
  private val compassListeners = mutableSetOf<CompassListener>()
  private val calibrationListeners = mutableSetOf<LocationCompassCalibrationListener>()

  // Not all devices have a rotation vector sensor, the accelerometer and magnetic field sensors are the fallback.
  private val compassSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
  private val gravitySensor: Sensor? = getFallbackSensor(Sensor.TYPE_ACCELEROMETER)
  private val magneticFieldSensor: Sensor? = getFallbackSensor(Sensor.TYPE_MAGNETIC_FIELD)

  private val rotationMatrix = FloatArray(9)
  private val adjustedRotationMatrix = FloatArray(9)
  private var rotationVectorValue: FloatArray? = null
  private var compassUpdateNextTimestamp: Long = 0
  private val gravityValues = FloatArray(3)
  private val magneticValues = FloatArray(3)
  private val orientation = FloatArray(3)

  init {
    if (compassSensor == null) {
      logW(
        TAG,
        "Rotation vector sensor not supported on device, falling back to accelerometer and magnetic field."
      )
    }
  }

  private fun getFallbackSensor(type: Int): Sensor? =
    if (compassSensor == null) sensorManager.getDefaultSensor(type) else null

  internal fun addCompassListener(compassListener: CompassListener) {
    if (compassListeners.isEmpty()) {
      registerSensorListeners()
    }
    compassListeners.add(compassListener)
  }

  internal fun removeCompassListener(compassListener: CompassListener) {
    if (compassListeners.remove(compassListener) && compassListeners.isEmpty()) {
      unregisterSensorListeners()
    }
  }

  fun addCalibrationListener(compassCalibrationListener: LocationCompassCalibrationListener) {
    calibrationListeners.add(compassCalibrationListener)
  }

  fun removeCalibrationListener(compassCalibrationListener: LocationCompassCalibrationListener) {
    calibrationListeners.remove(compassCalibrationListener)
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
    if (accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) {
      logW(TAG, "Compass sensor is unreliable, device calibration is needed.")
      calibrationListeners.forEach { it.onCompassCalibrationNeeded() }
    }
  }

  override fun onSensorChanged(event: SensorEvent) {
    when (event.sensor.type) {
      Sensor.TYPE_ROTATION_VECTOR -> rotationVectorValue = event.values
      Sensor.TYPE_ACCELEROMETER -> lowPassFilter(event.values, gravityValues)
      Sensor.TYPE_MAGNETIC_FIELD -> lowPassFilter(event.values, magneticValues)
    }
    updateOrientation()
  }

  private fun updateOrientation() {
    // Return early if the compass was updated too recently.
    val currentTime = SystemClock.elapsedRealtime()
    if (currentTime < compassUpdateNextTimestamp) {
      return
    }
    if (rotationVectorValue != null) {
      SensorManager.getRotationMatrixFromVector(rotationMatrix, rotationVectorValue)
    } else {
      // Get rotation matrix given the gravity and geomagnetic matrices
      SensorManager.getRotationMatrix(rotationMatrix, null, gravityValues, magneticValues)
    }
    @Suppress("DEPRECATION")
    val displayRotation = windowManager.defaultDisplay.rotation
    val (worldAxisForDeviceAxisX, worldAxisForDeviceAxisY) = getWorldAxisFromRotation(displayRotation)
    updateOrientationAngles(worldAxisForDeviceAxisX, worldAxisForDeviceAxisY)
    val (adjustedWorldAxisForDeviceAxisX, adjustedWorldAxisForDeviceAxisY) =
      adjustWorldAxis(displayRotation, worldAxisForDeviceAxisX, worldAxisForDeviceAxisY)
    updateOrientationAngles(adjustedWorldAxisForDeviceAxisX, adjustedWorldAxisForDeviceAxisY)

    // The x-axis is all we care about here.
    notifyCompassChangeListeners(Math.toDegrees(orientation[0].toDouble()).toFloat())
    compassUpdateNextTimestamp = currentTime + LocationComponentConstants.COMPASS_UPDATE_RATE_MS
  }

  /**
   * Remaps [rotationMatrix] to the world axes [axisX] and [axisY] and transforms it into azimuth/pitch/roll in [orientation].
   */
  private fun updateOrientationAngles(axisX: Int, axisY: Int) {
    SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, adjustedRotationMatrix)
    SensorManager.getOrientation(adjustedRotationMatrix, orientation)
  }

  private fun adjustWorldAxis(
    displayRotation: Int,
    worldAxisForDeviceAxisX: Int,
    worldAxisForDeviceAxisY: Int
  ): Pair<Int, Int> = when {
    orientation[1] < -PI / 4 -> {
      // The pitch is less than -45 degrees.
      // Remap the axes as if the device screen was the instrument panel.
      when (displayRotation) {
        Surface.ROTATION_90 -> AXIS_Z to AXIS_MINUS_X
        Surface.ROTATION_180 -> AXIS_MINUS_X to AXIS_MINUS_Z
        Surface.ROTATION_270 -> AXIS_MINUS_Z to AXIS_X
        else -> AXIS_X to AXIS_Z
      }
    }
    orientation[1] > PI / 4 -> {
      // The pitch is larger than 45 degrees.
      // Remap the axes as if the device screen was upside down and facing back.
      when (displayRotation) {
        Surface.ROTATION_90 -> AXIS_MINUS_Z to AXIS_MINUS_X
        Surface.ROTATION_180 -> AXIS_MINUS_X to AXIS_Z
        Surface.ROTATION_270 -> AXIS_Z to AXIS_X
        else -> AXIS_X to AXIS_MINUS_Z
      }
    }
    abs(orientation[2]) > PI / 2 -> {
      // The roll is less than -90 degrees, or is larger than 90 degrees.
      // Remap the axes as if the device screen was face down.
      when (displayRotation) {
        Surface.ROTATION_90 -> AXIS_MINUS_Y to AXIS_MINUS_X
        Surface.ROTATION_180 -> AXIS_MINUS_X to AXIS_Y
        Surface.ROTATION_270 -> AXIS_Y to AXIS_X
        else -> AXIS_X to AXIS_MINUS_Y
      }
    }
    else -> worldAxisForDeviceAxisX to worldAxisForDeviceAxisY
  }

  private fun getWorldAxisFromRotation(displayRotation: Int): Pair<Int, Int> = when (displayRotation) {
    Surface.ROTATION_90 -> AXIS_Y to AXIS_MINUS_X
    Surface.ROTATION_180 -> AXIS_MINUS_X to AXIS_MINUS_Y
    Surface.ROTATION_270 -> AXIS_MINUS_Y to AXIS_X
    else -> AXIS_X to AXIS_Y
  }

  private fun notifyCompassChangeListeners(heading: Float) {
    compassListeners.forEach { it.onCompassChanged(heading) }
  }

  private fun registerSensorListeners() {
    if (isCompassSensorAvailable()) {
      // Does nothing if the sensors are already registered.
      sensorManager.registerListener(this, compassSensor, SENSOR_DELAY_MICROS)
    } else {
      sensorManager.registerListener(this, gravitySensor, SENSOR_DELAY_MICROS)
      sensorManager.registerListener(this, magneticFieldSensor, SENSOR_DELAY_MICROS)
    }
  }

  private fun unregisterSensorListeners() {
    if (isCompassSensorAvailable()) {
      sensorManager.unregisterListener(this, compassSensor)
    } else {
      sensorManager.unregisterListener(this, gravitySensor)
      sensorManager.unregisterListener(this, magneticFieldSensor)
    }
  }

  private fun isCompassSensorAvailable() = compassSensor != null

  /**
   * Smooths [smoothedValues] in place towards [newValues] with a low-pass filter.
   *
   * @param newValues the new sensor values
   * @param smoothedValues the previous filtered values, updated in place
   */
  private fun lowPassFilter(newValues: FloatArray, smoothedValues: FloatArray) {
    for (i in newValues.indices) {
      smoothedValues[i] += ALPHA * (newValues[i] - smoothedValues[i])
    }
  }

  /**
   * Callback to receive compass update event
   */
  fun interface CompassListener {
    /**
     * Invoked when a new compass update occurs.
     *
     * @param userHeading the new compass heading
     */
    fun onCompassChanged(userHeading: Float)
  }

  private companion object {
    private const val TAG = "LocationCompassProvider"

    // The rate sensor events will be delivered at. As the Android documentation states, this is only
    // a hint to the system and the events might actually be received faster or slower than this
    // specified rate. Since the minimum Android API level is above 9, we are able to set this value
    // ourselves rather than using one of the provided constants which deliver updates too quickly for
    // our use case. The default is set to 100ms
    private const val SENSOR_DELAY_MICROS = 100 * 1000

    // Filtering coefficient 0 < ALPHA < 1
    private const val ALPHA = 0.45f
  }
}