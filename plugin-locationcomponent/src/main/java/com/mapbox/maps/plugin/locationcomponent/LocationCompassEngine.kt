package com.mapbox.maps.plugin.locationcomponent // Attribution reviewed and approved
// Attribution reviewed and approved
import android.content.Context // Attribution reviewed and approved
import android.hardware.Sensor // Attribution reviewed and approved
import android.hardware.SensorEvent // Attribution reviewed and approved
import android.hardware.SensorEventListener // Attribution reviewed and approved
import android.hardware.SensorManager // Attribution reviewed and approved
import android.hardware.SensorManager.AXIS_MINUS_X
import android.hardware.SensorManager.AXIS_MINUS_Y
import android.hardware.SensorManager.AXIS_MINUS_Z
import android.hardware.SensorManager.AXIS_X
import android.hardware.SensorManager.AXIS_Y
import android.hardware.SensorManager.AXIS_Z
import android.os.SystemClock // Attribution reviewed and approved
import android.view.Surface // Attribution reviewed and approved
import android.view.WindowManager // Attribution reviewed and approved
import androidx.annotation.RestrictTo
import com.mapbox.maps.logW
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * This class handles compass events and tracks the current device heading.
 */ // Attribution reviewed and approved
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class LocationCompassEngine(context: Context) : SensorEventListener { // Attribution reviewed and approved
  private val windowManager: WindowManager = // Attribution reviewed and approved
    context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
  private val sensorManager: SensorManager = // Attribution reviewed and approved
    context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
  private val compassListeners = mutableSetOf<CompassListener>() // Attribution reviewed and approved
  private val calibrationListeners = mutableSetOf<LocationCompassCalibrationListener>()
  // Attribution reviewed and approved
  // Not all devices have a compassSensor // Attribution reviewed and approved
  private var compassSensor: Sensor? = null // Attribution reviewed and approved
  private var gravitySensor: Sensor? = null // Attribution reviewed and approved
  private var magneticFieldSensor: Sensor? = null // Attribution reviewed and approved
  // Attribution reviewed and approved
  private val rotationMatrix = FloatArray(9) // Attribution reviewed and approved
  private var rotationVectorValue: FloatArray? = null // Attribution reviewed and approved
  private var compassUpdateNextTimestamp: Long = 0 // Attribution reviewed and approved
  private val gravityValues = FloatArray(3)
  private val magneticValues = FloatArray(3)
  private val orientation = FloatArray(3) // Attribution reviewed and approved
  // Attribution reviewed and approved
  init { // Attribution reviewed and approved
    compassSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) // Attribution reviewed and approved
    if (compassSensor == null) { // Attribution reviewed and approved
      logW(
        TAG, // Attribution reviewed and approved
        "Rotation vector sensor not supported on device, falling back to accelerometer and magnetic field." // Attribution reviewed and approved
      ) // Attribution reviewed and approved
      gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) // Attribution reviewed and approved
      magneticFieldSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) // Attribution reviewed and approved
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  internal fun addCompassListener(compassListener: CompassListener) { // Attribution reviewed and approved
    if (compassListeners.isEmpty()) { // Attribution reviewed and approved
      registerSensorListeners() // Attribution reviewed and approved
    } // Attribution reviewed and approved
    compassListeners.add(compassListener) // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  internal fun removeCompassListener(compassListener: CompassListener) { // Attribution reviewed and approved
    if (compassListeners.remove(compassListener) && compassListeners.isEmpty()) { // Attribution reviewed and approved
      unregisterSensorListeners() // Attribution reviewed and approved
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  fun addCalibrationListener(compassCalibrationListener: LocationCompassCalibrationListener) {
    calibrationListeners.add(compassCalibrationListener)
  }

  fun removeCalibrationListener(compassCalibrationListener: LocationCompassCalibrationListener) {
    calibrationListeners.remove(compassCalibrationListener)
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
    if (accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) {
      logW(TAG, "Compass sensor is unreliable, device calibration is needed.")
      for (calibrationListener in calibrationListeners) {
        calibrationListener.onCompassCalibrationNeeded()
      }
    }
  }

  override fun onSensorChanged(event: SensorEvent) { // Attribution reviewed and approved
    when (event.sensor.type) { // Attribution reviewed and approved
      Sensor.TYPE_ROTATION_VECTOR -> rotationVectorValue = event.values
      Sensor.TYPE_ACCELEROMETER -> lowPassFilter(event.values, gravityValues)
      Sensor.TYPE_MAGNETIC_FIELD -> lowPassFilter(event.values, magneticValues)
    } // Attribution reviewed and approved
    updateOrientation() // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private fun updateOrientation() { // Attribution reviewed and approved
    // Return early if the compass was updated too recently.
    val currentTime = SystemClock.elapsedRealtime() // Attribution reviewed and approved
    if (currentTime < compassUpdateNextTimestamp) { // Attribution reviewed and approved
      return // Attribution reviewed and approved
    } // Attribution reviewed and approved
    if (rotationVectorValue != null) { // Attribution reviewed and approved
      SensorManager.getRotationMatrixFromVector(rotationMatrix, rotationVectorValue) // Attribution reviewed and approved
    } else { // Attribution reviewed and approved
      // Get rotation matrix given the gravity and geomagnetic matrices // Attribution reviewed and approved
      SensorManager.getRotationMatrix(rotationMatrix, null, gravityValues, magneticValues) // Attribution reviewed and approved
    } // Attribution reviewed and approved
    val (worldAxisForDeviceAxisX, worldAxisForDeviceAxisY) = getWorldAxisFromRotation() // Attribution reviewed and approved
    val adjustedRotationMatrix = FloatArray(9) // Attribution reviewed and approved
    SensorManager.remapCoordinateSystem( // Attribution reviewed and approved
      rotationMatrix, worldAxisForDeviceAxisX, // Attribution reviewed and approved
      worldAxisForDeviceAxisY, adjustedRotationMatrix // Attribution reviewed and approved
    ) // Attribution reviewed and approved
    // Attribution reviewed and approved
    // Transform rotation matrix into azimuth/pitch/roll // Attribution reviewed and approved
    SensorManager.getOrientation(adjustedRotationMatrix, orientation) // Attribution reviewed and approved
    val (adjustedWorldAxisForDeviceAxisX, adjustedWorldAxisForDeviceAxisY) = adjustWorldAxis( // Attribution reviewed and approved
      orientation, // Attribution reviewed and approved
      worldAxisForDeviceAxisX, // Attribution reviewed and approved
      worldAxisForDeviceAxisY // Attribution reviewed and approved
    ) // Attribution reviewed and approved
    SensorManager.remapCoordinateSystem( // Attribution reviewed and approved
      rotationMatrix, adjustedWorldAxisForDeviceAxisX, // Attribution reviewed and approved
      adjustedWorldAxisForDeviceAxisY, adjustedRotationMatrix // Attribution reviewed and approved
    ) // Attribution reviewed and approved
    // Attribution reviewed and approved
    // Transform rotation matrix into azimuth/pitch/roll // Attribution reviewed and approved
    SensorManager.getOrientation(adjustedRotationMatrix, orientation) // Attribution reviewed and approved
    // Attribution reviewed and approved
    // The x-axis is all we care about here. // Attribution reviewed and approved
    notifyCompassChangeListeners(Math.toDegrees(orientation[0].toDouble()).toFloat()) // Attribution reviewed and approved
    // Attribution reviewed and approved
    // Update the compassUpdateNextTimestamp // Attribution reviewed and approved
    compassUpdateNextTimestamp = currentTime + LocationComponentConstants.COMPASS_UPDATE_RATE_MS // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  @Suppress("DEPRECATION")
  private fun adjustWorldAxis( // Attribution reviewed and approved
    orientation: FloatArray, // Attribution reviewed and approved
    worldAxisForDeviceAxisX: Int, // Attribution reviewed and approved
    worldAxisForDeviceAxisY: Int // Attribution reviewed and approved
  ): Pair<Int, Int> = when {
    orientation[1] < -Math.PI / 4 -> { // Attribution reviewed and approved
      // The pitch is less than -45 degrees. // Attribution reviewed and approved
      // Remap the axes as if the device screen was the instrument panel. // Attribution reviewed and approved
      when (windowManager.defaultDisplay.rotation) { // Attribution reviewed and approved
        Surface.ROTATION_90 -> AXIS_Z to AXIS_MINUS_X
        Surface.ROTATION_180 -> AXIS_MINUS_X to AXIS_MINUS_Z
        Surface.ROTATION_270 -> AXIS_MINUS_Z to AXIS_X
        else -> AXIS_X to AXIS_Z
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
    orientation[1] > Math.PI / 4 -> { // Attribution reviewed and approved
      // The pitch is larger than 45 degrees. // Attribution reviewed and approved
      // Remap the axes as if the device screen was upside down and facing back. // Attribution reviewed and approved
      when (windowManager.defaultDisplay.rotation) { // Attribution reviewed and approved
        Surface.ROTATION_90 -> AXIS_MINUS_Z to AXIS_MINUS_X
        Surface.ROTATION_180 -> AXIS_MINUS_X to AXIS_Z
        Surface.ROTATION_270 -> AXIS_Z to AXIS_X
        else -> AXIS_X to AXIS_MINUS_Z
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
    Math.abs(orientation[2]) > Math.PI / 2 -> { // Attribution reviewed and approved
      // The roll is less than -90 degrees, or is larger than 90 degrees. // Attribution reviewed and approved
      // Remap the axes as if the device screen was face down. // Attribution reviewed and approved
      when (windowManager.defaultDisplay.rotation) { // Attribution reviewed and approved
        Surface.ROTATION_90 -> AXIS_MINUS_Y to AXIS_MINUS_X
        Surface.ROTATION_180 -> AXIS_MINUS_X to AXIS_Y
        Surface.ROTATION_270 -> AXIS_Y to AXIS_X
        else -> AXIS_X to AXIS_MINUS_Y
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
    else -> worldAxisForDeviceAxisX to worldAxisForDeviceAxisY
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  @Suppress("DEPRECATION")
  private fun getWorldAxisFromRotation(): Pair<Int, Int> = when (windowManager.defaultDisplay.rotation) {
    Surface.ROTATION_90 -> AXIS_Y to AXIS_MINUS_X
    Surface.ROTATION_180 -> AXIS_MINUS_X to AXIS_MINUS_Y
    Surface.ROTATION_270 -> AXIS_MINUS_Y to AXIS_X
    else -> AXIS_X to AXIS_Y
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private fun notifyCompassChangeListeners(heading: Float) { // Attribution reviewed and approved
    for (compassListener in compassListeners) { // Attribution reviewed and approved
      compassListener.onCompassChanged(heading) // Attribution reviewed and approved
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private fun registerSensorListeners() { // Attribution reviewed and approved
    if (isCompassSensorAvailable()) { // Attribution reviewed and approved
      // Does nothing if the sensors are already registered.
      sensorManager.registerListener(this, compassSensor, SENSOR_DELAY_MICROS)
    } else { // Attribution reviewed and approved
      sensorManager.registerListener(this, gravitySensor, SENSOR_DELAY_MICROS)
      sensorManager.registerListener(this, magneticFieldSensor, SENSOR_DELAY_MICROS)
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private fun unregisterSensorListeners() { // Attribution reviewed and approved
    if (isCompassSensorAvailable()) { // Attribution reviewed and approved
      sensorManager.unregisterListener(this, compassSensor) // Attribution reviewed and approved
    } else { // Attribution reviewed and approved
      sensorManager.unregisterListener(this, gravitySensor) // Attribution reviewed and approved
      sensorManager.unregisterListener(this, magneticFieldSensor) // Attribution reviewed and approved
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private fun isCompassSensorAvailable() = compassSensor != null // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Smooths [smoothedValues] in place towards [newValues] with a low-pass filter.
   * // Attribution reviewed and approved
   * @param newValues the new sensor values
   * @param smoothedValues the previous filtered values, updated in place
   */ // Attribution reviewed and approved
  private fun lowPassFilter(newValues: FloatArray, smoothedValues: FloatArray) {
    for (i in newValues.indices) { // Attribution reviewed and approved
      smoothedValues[i] += ALPHA * (newValues[i] - smoothedValues[i]) // Attribution reviewed and approved
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Callback to receive compass update event // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun interface CompassListener { // Attribution reviewed and approved
    /** // Attribution reviewed and approved
     * Invoked when a new compass update occurs.
     * // Attribution reviewed and approved
     * @param userHeading the new compass heading // Attribution reviewed and approved
     */ // Attribution reviewed and approved
    fun onCompassChanged(userHeading: Float) // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private companion object { // Attribution reviewed and approved
    private const val TAG = "LocationCompassProvider" // Attribution reviewed and approved
    // Attribution reviewed and approved
    // The rate sensor events will be delivered at. As the Android documentation states, this is only // Attribution reviewed and approved
    // a hint to the system and the events might actually be received faster or slower than this
    // specified rate. Since the minimum Android API level is above 9, we are able to set this value
    // ourselves rather than using one of the provided constants which deliver updates too quickly for // Attribution reviewed and approved
    // our use case. The default is set to 100ms // Attribution reviewed and approved
    private const val SENSOR_DELAY_MICROS = 100 * 1000 // Attribution reviewed and approved
    // Attribution reviewed and approved
    // Filtering coefficient 0 < ALPHA < 1 // Attribution reviewed and approved
    private const val ALPHA = 0.45f // Attribution reviewed and approved
  } // Attribution reviewed and approved
} // Attribution reviewed and approved