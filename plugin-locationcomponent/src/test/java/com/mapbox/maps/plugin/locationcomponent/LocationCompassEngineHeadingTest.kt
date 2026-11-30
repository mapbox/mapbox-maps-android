package com.mapbox.maps.plugin.locationcomponent

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import com.mapbox.maps.logW
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import kotlin.math.cos
import kotlin.math.sin

@RunWith(ParameterizedRobolectricTestRunner::class)
class LocationCompassEngineHeadingTest(
  private val pose: Pose,
  private val displayRotation: Int,
) {
  private val rotationVectorSensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
  private val display = mockk<Display>()
  private val windowManager = mockk<WindowManager>()
  private val sensorManager = mockk<SensorManager>(relaxed = true)
  private val context = mockk<Context>()

  @Before
  fun setUp() {
    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logW(any(), any()) } just Runs
    every { sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) } returns rotationVectorSensor
    every { display.rotation } returns displayRotation
    @Suppress("DEPRECATION")
    every { windowManager.defaultDisplay } returns display
    every { context.applicationContext.getSystemService(Context.WINDOW_SERVICE) } returns windowManager
    every { context.applicationContext.getSystemService(Context.SENSOR_SERVICE) } returns sensorManager
  }

  @After
  fun cleanUp() {
    unmockkStatic("com.mapbox.maps.MapboxLogger")
  }

  @Test
  fun headingFollowsDeviceAzimuth() {
    val heading = slot<Float>()
    val engine = LocationCompassEngine(context)
    engine.addCompassListener { heading.captured = it }

    engine.onSensorChanged(
      SensorEventBuilder.newBuilder()
        .setSensor(rotationVectorSensor)
        .setValues(rotationVector(pose, displayRotation))
        .build()
    )

    assertEquals(AZIMUTH, heading.captured, TOLERANCE)
  }

  /**
   * A device lying flat with the screen top north, turned in the screen plane by [skewDegrees], then tilted top up
   * around the east axis by [tiltDegrees]. The skew moves the screen top off the facing direction.
   */
  enum class Pose(val tiltDegrees: Float, val skewDegrees: Float) {
    // The screen top faces the azimuth.
    FLAT(0f, 0f),
    // The camera faces the azimuth.
    UPRIGHT(70f, 20f),
    // The screen faces the azimuth.
    UPSIDE_DOWN(-70f, 20f),
    // The camera faces the azimuth.
    FACE_DOWN(160f, 0f),
  }

  private companion object {
    // Degrees clockwise from north.
    const val AZIMUTH = 30f
    const val TOLERANCE = 0.01f
    val EAST = floatArrayOf(1f, 0f, 0f)
    val UP = floatArrayOf(0f, 0f, 1f)

    @JvmStatic
    @ParameterizedRobolectricTestRunner.Parameters(name = "pose: {0}, display rotation: {1}")
    fun data() = Pose.values().flatMap { pose ->
      listOf(Surface.ROTATION_0, Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270).map { rotation ->
        arrayOf(pose, rotation)
      }
    }

    /**
     * Rotation vector of a device held in [pose] with the screen top, as drawn at [displayRotation], facing [AZIMUTH].
     */
    fun rotationVector(pose: Pose, displayRotation: Int): FloatArray {
      // Turn the device in the screen plane so that the drawn screen top is the north edge.
      val screenTurn = quaternion(UP, 90f * displayRotation)
      val skew = quaternion(UP, pose.skewDegrees)
      val tilt = quaternion(EAST, pose.tiltDegrees)
      // Positive angles around the up axis turn counterclockwise, azimuth is clockwise.
      val azimuth = quaternion(UP, -AZIMUTH)
      val (w, x, y, z) = multiply(azimuth, multiply(tilt, multiply(skew, screenTurn)))
      return floatArrayOf(x, y, z, w)
    }

    fun quaternion(axis: FloatArray, degrees: Float): FloatArray {
      val halfAngle = Math.toRadians(degrees.toDouble()) / 2
      val s = sin(halfAngle).toFloat()
      return floatArrayOf(cos(halfAngle).toFloat(), axis[0] * s, axis[1] * s, axis[2] * s)
    }

    fun multiply(a: FloatArray, b: FloatArray) = floatArrayOf(
      a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
      a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
      a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
      a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0],
    )
  }
}