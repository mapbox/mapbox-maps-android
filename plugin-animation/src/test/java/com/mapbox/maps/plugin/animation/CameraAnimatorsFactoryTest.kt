package com.mapbox.maps.plugin.animation

import android.animation.Animator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraBounds
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.CameraPositionPoint
import com.mapbox.maps.CameraState
import com.mapbox.maps.CameraViewPoint
import com.mapbox.maps.CameraViewPointFollowsPositionPoint
import com.mapbox.maps.CameraViewPointState
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapOptions
import com.mapbox.maps.MercatorCoordinate
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.Size
import com.mapbox.maps.plugin.animation.animator.CameraAnimator
import com.mapbox.maps.plugin.animation.animator.CameraViewPointAnimator
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import com.mapbox.maps.plugin.delegates.MapProjectionDelegate
import com.mapbox.maps.plugin.delegates.MapTransformDelegate
import com.mapbox.maps.toCameraOptions
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowLooper.shadowMainLooper
import java.time.Duration
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.tan

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
class CameraAnimatorsFactoryTest {

  private lateinit var mapTransformDelegate: MapTransformDelegate
  private lateinit var mapCameraManagerDelegate: MapCameraManagerDelegate
  private lateinit var mapProjectionDelegate: MapProjectionDelegate
  private lateinit var cameraAnimatorsFactory: CameraAnimatorsFactory
  private val initialCenter = Point.fromLngLat(-0.11968, 51.50325)
  private val initialCameraPosition = CameraState(
    initialCenter,
    EdgeInsets(0.0, 0.0, 0.0, 0.0),
    0.0,
    -0.0,
    15.0,
    12.0
  )
  private val decelerateInterpolatorNew = DecelerateInterpolator()
  private val delayNew = 20L
  private val durationNew = 50L
  private val customOwner = "customOwner"

  private val emptyListener = object : Animator.AnimatorListener {
    override fun onAnimationStart(animation: Animator) {
    }

    override fun onAnimationEnd(animation: Animator) {
    }

    override fun onAnimationCancel(animation: Animator) {
    }

    override fun onAnimationRepeat(animation: Animator) {
    }
  }

  @Before
  fun setUp() {
    ShadowLog.stream = System.out
    val delegateProvider = mockk<MapDelegateProvider>(relaxed = true)
    mapCameraManagerDelegate = mockk(relaxed = true)
    mapTransformDelegate = mockk(relaxed = true)
    mapProjectionDelegate = mockk(relaxed = true)

    every { delegateProvider.mapCameraManagerDelegate } returns mapCameraManagerDelegate
    every { delegateProvider.mapTransformDelegate } returns mapTransformDelegate
    every { delegateProvider.mapProjectionDelegate } returns mapProjectionDelegate
    every { mapCameraManagerDelegate.cameraState } returns initialCameraPosition
    cameraAnimatorsFactory = CameraAnimatorsFactory(delegateProvider)

    CameraAnimatorsFactory.setDefaultAnimatorOptions {
      this.interpolator = decelerateInterpolatorNew
      this.startDelay = delayNew
      this.duration = durationNew
    }
  }

  @Test
  fun testEaseToAnimators() {
    val targetEaseToPosition = CameraOptions.Builder()
      .center(Point.fromLngLat(-0.07520, 51.50550))
      .zoom(17.0)
      .bearing(-180.0)
      .pitch(30.0)
      .verticalFov(28.0)
      .positionPoint(CameraPositionPoint(0.5, -0.5))
      .viewPoint(CameraViewPointState.valueOf(CameraViewPoint(-0.5, 0.25)))
      .build()
    val animators = cameraAnimatorsFactory.getEaseTo(targetEaseToPosition, owner = customOwner)
    testAnimators(animators, targetEaseToPosition)
  }

  @Test
  fun testMoveByAnimators() {
    every { mapCameraManagerDelegate.cameraState } returns initialCameraPosition
    val targetCenter = Point.fromLngLat(-0.12376717562057138, 51.50579407417868)
    every { mapCameraManagerDelegate.coordinateForPixel(any()) } returns targetCenter
    val offset = ScreenCoordinate(500.0, 500.0)
    val target = CameraOptions.Builder().center(targetCenter).build()
    val animators = cameraAnimatorsFactory.getMoveBy(offset, owner = customOwner)
    testAnimators(animators, target)
  }

  @Test
  fun testMoveByPansFromThePositionPoint() {
    every { mapCameraManagerDelegate.cameraState } returns CameraState(
      initialCenter,
      EdgeInsets(100.0, 0.0, 0.0, 200.0),
      15.0,
      0.0,
      0.0,
      36.87,
      CameraPositionPoint(0.5, -1.0)
    )
    every { mapTransformDelegate.getMapOptions() } returns MapOptions.Builder().size(Size(800f, 600f)).build()
    val pixel = slot<ScreenCoordinate>()
    every { mapCameraManagerDelegate.coordinateForPixel(capture(pixel)) } returns initialCenter

    cameraAnimatorsFactory.getMoveBy(ScreenCoordinate(10.0, 20.0))

    // The padded box spans x in [0, 600] and y in [100, 600], so the point (0.5, -1) is at (450, 100).
    Assert.assertEquals(440.0, pixel.captured.x, 1e-9)
    Assert.assertEquals(80.0, pixel.captured.y, 1e-9)
  }

  @Test
  fun testRotateByAnimators() {
    every { mapCameraManagerDelegate.cameraState } returns initialCameraPosition
    every { mapTransformDelegate.getMapOptions() } returns MapOptions.Builder()
      .size(Size(1078.875f, 1698.375f)).build()
    val target = CameraOptions.Builder().bearing(-25.981604850040434).build()
    val animators = cameraAnimatorsFactory.getRotateBy(
      ScreenCoordinate(0.0, 0.0),
      ScreenCoordinate(500.0, 500.0),
      owner = customOwner
    )
    testAnimators(animators, target)
  }

  @Test
  fun testFlyToAnimatorsWithSinglePixelPadding() {
    val size = Size(800.0f, 600.0f)

    every { mapProjectionDelegate.unproject(any(), any()) } returns initialCenter
    every { mapCameraManagerDelegate.cameraState } returns initialCameraPosition
    every { mapTransformDelegate.getMapOptions() } returns MapOptions.Builder().size(size).build()
    every { mapTransformDelegate.getSize() } returns size

    val target = initialCameraPosition.toCameraOptions().toBuilder()
      .bearing(90.0)
      .padding(EdgeInsets(300.0, 400.0, 300.0, 400.0))
      .verticalFov(45.0)
      .positionPoint(CameraPositionPoint(-0.25, 0.75))
      .viewPoint(CameraViewPointState.valueOf(CameraViewPoint(0.5, -0.5)))
      .build()
    val animators = cameraAnimatorsFactory.getFlyTo(target, owner = customOwner)
    testAnimators(animators, target)
  }

  @Test
  fun testFlyToTreatsNearCollapsedPaddingAsExactlyCollapsed() {
    val size = Size(3200.0f, 1800.0f)

    every { mapProjectionDelegate.project(any(), any()) } answers {
      val point = firstArg<Point>()
      MercatorCoordinate(point.longitude(), point.latitude())
    }
    every { mapProjectionDelegate.unproject(any(), any()) } answers {
      val coordinate = firstArg<MercatorCoordinate>()
      Point.fromLngLat(coordinate.x, coordinate.y)
    }
    every { mapCameraManagerDelegate.cameraState } returns initialCameraPosition
    every { mapTransformDelegate.getMapOptions() } returns
      MapOptions.Builder().size(size).pixelRatio(2.0f).build()
    every { mapTransformDelegate.getSize() } returns size

    val targetCenter = Point.fromLngLat(-0.07520, 51.50550)
    val exactPadding = EdgeInsets(900.0, 1600.0, 900.0, 1600.0)
    val nearPadding = EdgeInsets(
      900.0 - 5e-10,
      1600.0 + 5e-10,
      900.0 - 5e-10,
      1600.0 + 5e-10
    )

    fun flyToCenter(padding: EdgeInsets, fraction: Float): Point {
      val target = initialCameraPosition.toCameraOptions().toBuilder()
        .center(targetCenter)
        .padding(padding)
        .build()
      val centerAnimator = cameraAnimatorsFactory.getFlyTo(target, owner = customOwner)
        .first { it.type == CameraAnimatorType.CENTER }
      centerAnimator.setCurrentFraction(fraction)
      return centerAnimator.animatedValue as Point
    }

    for (fraction in listOf(0.25f, 0.5f, 0.75f)) {
      val exactCenter = flyToCenter(exactPadding, fraction)
      val nearCenter = flyToCenter(nearPadding, fraction)
      Assert.assertEquals(
        "center longitude at $fraction",
        exactCenter.longitude(),
        nearCenter.longitude(),
        1e-9
      )
      Assert.assertEquals(
        "center latitude at $fraction",
        exactCenter.latitude(),
        nearCenter.latitude(),
        1e-9
      )
    }
  }

  @Test
  fun testEaseToWithoutPositionPointCreatesNoPositionPointAnimator() {
    val target = CameraOptions.Builder().zoom(17.0).build()

    val animators = cameraAnimatorsFactory.getEaseTo(target)

    Assert.assertTrue(animators.none { it.type == CameraAnimatorType.POSITION_POINT })
  }

  @Test
  fun testFlyToWithoutPositionPointCreatesNoPositionPointAnimator() {
    mockFlyToDelegates()

    val animators = cameraAnimatorsFactory.getFlyTo(
      initialCameraPosition.toCameraOptions().toBuilder().positionPoint(null).bearing(90.0).build()
    )

    Assert.assertTrue(animators.none { it.type == CameraAnimatorType.POSITION_POINT })
  }

  @Test
  fun testFlyToWithPositionPointEqualToCurrentCreatesNoPositionPointAnimator() {
    mockFlyToDelegates()

    val animators = cameraAnimatorsFactory.getFlyTo(initialCameraPosition.toCameraOptions())

    Assert.assertTrue(animators.none { it.type == CameraAnimatorType.POSITION_POINT })
  }

  private fun pinned(x: Double, y: Double) = CameraViewPointState.valueOf(CameraViewPoint(x, y))

  private fun follows() = CameraViewPointState.valueOf(CameraViewPointFollowsPositionPoint())

  private fun stateWithViewPoint(
    viewPoint: CameraViewPointState,
    padding: EdgeInsets = EdgeInsets(0.0, 0.0, 0.0, 0.0),
    positionPoint: CameraPositionPoint = CameraPositionPoint(0.0, 0.0)
  ) = CameraState(initialCenter, padding, 0.0, 0.0, 15.0, 12.0, positionPoint, viewPoint)

  private fun viewPointAnimators(animators: Array<CameraAnimator<*>>) =
    animators.filterIsInstance<CameraViewPointAnimator>()

  @Test
  fun testEaseToWithoutViewPointCreatesNoViewPointAnimator() {
    every { mapCameraManagerDelegate.cameraState } returns stateWithViewPoint(pinned(0.5, 0.5))

    val animators = cameraAnimatorsFactory.getEaseTo(CameraOptions.Builder().zoom(17.0).build())

    Assert.assertTrue(viewPointAnimators(animators).isEmpty())
  }

  @Test
  fun testEaseToFollowsToFollowsCreatesNoViewPointAnimator() {
    val animators = cameraAnimatorsFactory.getEaseTo(
      CameraOptions.Builder().viewPoint(follows()).build()
    )

    Assert.assertTrue(viewPointAnimators(animators).isEmpty())
  }

  @Test
  fun testEaseToPinnedToSamePinnedStillCreatesViewPointAnimator() {
    every { mapCameraManagerDelegate.cameraState } returns stateWithViewPoint(pinned(0.5, 0.5))

    val animators = viewPointAnimators(
      cameraAnimatorsFactory.getEaseTo(CameraOptions.Builder().viewPoint(pinned(0.5, 0.5)).build())
    )

    Assert.assertEquals(1, animators.size)
    Assert.assertFalse(animators[0].releasesToFollow)
  }

  @Test
  fun testEaseToFollowsToPinnedStartsAtFollowingViewPoint() {
    // Padded box spans x in [100, 800] and y in [0, 600]; the position point (0, 0) is at (450, 300).
    every { mapCameraManagerDelegate.cameraState } returns stateWithViewPoint(
      follows(),
      padding = EdgeInsets(0.0, 100.0, 0.0, 0.0)
    )
    every { mapTransformDelegate.getSize() } returns Size(800f, 600f)

    val animators = viewPointAnimators(
      cameraAnimatorsFactory.getEaseTo(CameraOptions.Builder().viewPoint(pinned(-1.0, -1.0)).build())
    )

    Assert.assertEquals(1, animators.size)
    val start = animators[0].startValue!!
    Assert.assertTrue(start.isCameraViewPoint)
    Assert.assertEquals(450.0 * 2 / 800 - 1.0, start.cameraViewPoint.x, 1e-9)
    Assert.assertEquals(0.0, start.cameraViewPoint.y, 1e-9)
    Assert.assertEquals(CameraViewPoint(-1.0, -1.0), animators[0].targets.last().cameraViewPoint)
    Assert.assertFalse(animators[0].releasesToFollow)
  }

  @Test
  fun testEaseToPinnedToFollowsUsesTargetPaddingAndPositionPoint() {
    every { mapCameraManagerDelegate.cameraState } returns stateWithViewPoint(pinned(0.0, 0.0))
    every { mapTransformDelegate.getSize() } returns Size(800f, 600f)
    val target = CameraOptions.Builder()
      .viewPoint(follows())
      .padding(EdgeInsets(100.0, 0.0, 0.0, 0.0))
      .positionPoint(CameraPositionPoint(0.0, -1.0))
      .build()

    val animators = viewPointAnimators(cameraAnimatorsFactory.getEaseTo(target))

    Assert.assertEquals(1, animators.size)
    Assert.assertTrue(animators[0].releasesToFollow)
    // The position point sits on the top edge of the padded box, i.e. at y = 100 of 600.
    animators[0].interpolator = LinearInterpolator()
    val halfway = animators[0].getAnimatedValueAt(0.5f)
    Assert.assertEquals(0.0, halfway.cameraViewPoint.x, 1e-9)
    Assert.assertEquals((100.0 * 2 / 600 - 1.0) / 2, halfway.cameraViewPoint.y, 1e-9)
  }

  @Test
  fun testFlyToPinnedToFollowsCreatesReleasingViewPointAnimator() {
    mockFlyToDelegates()
    every { mapCameraManagerDelegate.cameraState } returns stateWithViewPoint(pinned(0.25, 0.25))

    val animators = viewPointAnimators(
      cameraAnimatorsFactory.getFlyTo(
        stateWithViewPoint(follows()).toCameraOptions()
      )
    )

    Assert.assertEquals(1, animators.size)
    Assert.assertTrue(animators[0].releasesToFollow)
  }

  @Test
  fun testFlyToFollowsToFollowsCreatesNoViewPointAnimator() {
    mockFlyToDelegates()

    val animators = cameraAnimatorsFactory.getFlyTo(initialCameraPosition.toCameraOptions())

    Assert.assertTrue(viewPointAnimators(animators).isEmpty())
  }

  private fun mockFlyToDelegates() {
    val size = Size(800.0f, 600.0f)
    every { mapProjectionDelegate.unproject(any(), any()) } returns initialCenter
    every { mapTransformDelegate.getMapOptions() } returns MapOptions.Builder().size(size).build()
    every { mapTransformDelegate.getSize() } returns size
  }

  // A long flight at high zoom must arrive at the end point smoothly. The path formula
  // used to land meters short of the target and then snap to it on the last frame.
  @Test
  fun testFlyToLongFlightArrivesWithoutJump() {
    val from = Point.fromLngLat(27.558721, 53.901516) // Minsk
    val to = Point.fromLngLat(121.450615, 31.225972) // Shanghai
    val size = Size(1024.0f, 768.0f)
    val bounds = mockk<CameraBounds> {
      every { minZoom } returns 0.0
      every { maxZoom } returns 22.0
    }

    every { mapCameraManagerDelegate.cameraState } returns CameraState(
      from,
      EdgeInsets(0.0, 0.0, 0.0, 0.0),
      20.0,
      0.0,
      30.0,
      36.87
    )
    every { mapCameraManagerDelegate.getBounds() } returns bounds
    every { mapTransformDelegate.getMapOptions() } returns MapOptions.Builder().size(size).pixelRatio(1.0f).build()
    every { mapTransformDelegate.getSize() } returns size
    every { mapProjectionDelegate.project(any(), any()) } answers {
      project(firstArg(), secondArg())
    }
    every { mapProjectionDelegate.unproject(any(), any()) } answers {
      unproject(firstArg(), secondArg())
    }

    val target = CameraOptions.Builder().center(to).zoom(20.0).pitch(30.0).build()
    val center = cameraAnimatorsFactory.getFlyTo(target)
      .first { it.type == CameraAnimatorType.CENTER }
    center.interpolator = LinearInterpolator()

    // One frame before the end of a 10 second flight at 60 fps.
    center.setCurrentFraction(1.0f - 17.0f / 10000.0f)
    val beforeLast = center.animatedValue as Point
    center.setCurrentFraction(1.0f)
    val last = center.animatedValue as Point

    Assert.assertEquals(to.latitude(), last.latitude(), 1e-9)
    Assert.assertEquals(to.longitude(), last.longitude(), 1e-9)

    // The last step is a few centimeters at most. Degrees to meters at this latitude.
    val metersPerDegree = 111320.0
    val dy = (last.latitude() - beforeLast.latitude()) * metersPerDegree
    val dx = (last.longitude() - beforeLast.longitude()) * metersPerDegree * cos(to.latitude() * PI / 180.0)
    Assert.assertTrue("last step is ${hypot(dx, dy)} m", hypot(dx, dy) < 0.05)
  }

  @Test
  fun testScaleByAnimators() {
    every { mapCameraManagerDelegate.cameraState } returns initialCameraPosition
    val scaleBy = 15.0
    val zoomTarget = CameraTransform.calculateScaleBy(scaleBy, initialCameraPosition.zoom)
    val target =
      CameraOptions.Builder().zoom(zoomTarget).anchor(ScreenCoordinate(10.0, 10.0)).build()
    val animators = cameraAnimatorsFactory.getScaleBy(scaleBy, target.anchor, owner = customOwner)
    testAnimators(animators, target)
  }

  @Test
  fun testPitchByAnimators() {
    every { mapCameraManagerDelegate.cameraState } returns initialCameraPosition
    val pitchBy = 20.0
    val target = CameraOptions.Builder().pitch(initialCameraPosition.pitch + pitchBy).build()
    val animators = cameraAnimatorsFactory.getPitchBy(pitchBy, owner = customOwner)
    testAnimators(animators, target)
  }

  // Web Mercator with 512 px tiles, same as the native projection.
  private fun project(point: Point, zoomScale: Double): MercatorCoordinate {
    val worldSize = 512.0 * zoomScale
    val x = (180.0 + point.longitude()) / 360.0 * worldSize
    val y = (180.0 - 180.0 / PI * ln(tan(PI / 4.0 + point.latitude() * PI / 360.0))) / 360.0 * worldSize
    return MercatorCoordinate(x, y)
  }

  private fun unproject(coordinate: MercatorCoordinate, zoomScale: Double): Point {
    val worldSize = 512.0 * zoomScale
    val lng = coordinate.x / worldSize * 360.0 - 180.0
    val y = 180.0 - coordinate.y / worldSize * 360.0
    val lat = 360.0 / PI * atan(exp(y * PI / 180.0)) - 90.0
    return Point.fromLngLat(lng, lat)
  }

  private fun testAnimators(
    animators: Array<CameraAnimator<*>>,
    targetCameraPosition: CameraOptions
  ) {
    animators.forEach {
      Assert.assertEquals(it.interpolator, decelerateInterpolatorNew)
      Assert.assertEquals(it.startDelay, delayNew)
      Assert.assertEquals(it.duration, durationNew)
      Assert.assertEquals(it.owner, customOwner)

      val startValue = it.startValue
      val targetValue = it.targets.first()

      when (it.type) {
        CameraAnimatorType.BEARING -> {
          Assert.assertEquals(initialCameraPosition.bearing, startValue)
          Assert.assertEquals(targetCameraPosition.bearing!!, targetValue)
        }

        CameraAnimatorType.CENTER -> {
          Assert.assertEquals(initialCameraPosition.center, startValue)
          Assert.assertEquals(targetCameraPosition.center, targetValue)
        }

        CameraAnimatorType.PITCH -> {
          Assert.assertEquals(initialCameraPosition.pitch, startValue)
          Assert.assertEquals(targetCameraPosition.pitch, targetValue)
        }

        CameraAnimatorType.ZOOM -> {
          Assert.assertEquals(initialCameraPosition.zoom, startValue)
          Assert.assertEquals(targetCameraPosition.zoom, targetValue)
        }

        CameraAnimatorType.ANCHOR -> {
          Assert.assertEquals(targetCameraPosition.anchor, targetValue)
        }

        CameraAnimatorType.PADDING -> {
          Assert.assertEquals(initialCameraPosition.padding, startValue)
          Assert.assertEquals(targetCameraPosition.padding, targetValue)
        }

        CameraAnimatorType.VERTICAL_FOV -> {
          Assert.assertEquals(initialCameraPosition.verticalFov, startValue)
          Assert.assertEquals(targetCameraPosition.verticalFov, targetValue)
        }

        CameraAnimatorType.POSITION_POINT -> {
          Assert.assertEquals(initialCameraPosition.positionPoint, startValue)
          Assert.assertEquals(targetCameraPosition.positionPoint, targetValue)
        }

        CameraAnimatorType.VIEW_POINT -> {
          Assert.assertEquals(targetCameraPosition.viewPoint!!.cameraViewPoint, (targetValue as CameraViewPointState).cameraViewPoint)
        }
      }
    }

    animators.forEach {
      it.addInternalListener(emptyListener, mockk(relaxed = true))
      it.start()
    }

    shadowMainLooper().idleFor(Duration.ofMillis(delayNew + durationNew))

    animators.forEach {
      val startValue = it.startValue
      val targetValue = it.animatedValue

      when (it.type) {
        CameraAnimatorType.BEARING -> {
          Assert.assertEquals(initialCameraPosition.bearing, startValue)
          Assert.assertEquals(targetCameraPosition.bearing!!, targetValue)
        }

        CameraAnimatorType.PITCH -> {
          Assert.assertEquals(initialCameraPosition.pitch, startValue)
          Assert.assertEquals(targetCameraPosition.pitch, targetValue)
        }

        CameraAnimatorType.ZOOM -> {
          Assert.assertEquals(initialCameraPosition.zoom, startValue)
          Assert.assertEquals(targetCameraPosition.zoom, targetValue)
        }

        CameraAnimatorType.ANCHOR -> {
          Assert.assertEquals(targetCameraPosition.anchor, targetValue)
        }

        CameraAnimatorType.PADDING -> {
          Assert.assertEquals(initialCameraPosition.padding, startValue)
          Assert.assertEquals(targetCameraPosition.padding, targetValue)
        }

        CameraAnimatorType.CENTER -> {
          Assert.assertEquals(initialCameraPosition.center, startValue)
          Assert.assertEquals(targetCameraPosition.center, targetValue)
        }

        CameraAnimatorType.VERTICAL_FOV -> {
          Assert.assertEquals(initialCameraPosition.verticalFov, startValue)
          Assert.assertEquals(targetCameraPosition.verticalFov, targetValue)
        }

        CameraAnimatorType.POSITION_POINT -> {
          Assert.assertEquals(initialCameraPosition.positionPoint, startValue)
          Assert.assertEquals(targetCameraPosition.positionPoint, targetValue)
        }

        CameraAnimatorType.VIEW_POINT -> {
          Assert.assertEquals(targetCameraPosition.viewPoint!!.cameraViewPoint, (targetValue as CameraViewPointState).cameraViewPoint)
        }
      }
    }
  }
}

@RunWith(Parameterized::class)
class WrapCoordinateTest(
  private val actual: Triple<Double, Double, Double>,
  private val expected: Double
) {

  private companion object {
    @JvmStatic
    @Parameterized.Parameters
    fun data() = listOf(
      arrayOf(Triple(-0.911, -LONGITUDE_MAX, LONGITUDE_MAX), -0.911),
      arrayOf(Triple(LONGITUDE_MAX, -LONGITUDE_MAX, LONGITUDE_MAX), -LONGITUDE_MAX),
      arrayOf(Triple(-LONGITUDE_MAX, -LONGITUDE_MAX, LONGITUDE_MAX), -LONGITUDE_MAX),
      arrayOf(Triple(275.0, -LONGITUDE_MAX, LONGITUDE_MAX), -85.0),
      arrayOf(Triple(-458.0, -LONGITUDE_MAX, LONGITUDE_MAX), -98.0),
      arrayOf(Triple(385.0, -LONGITUDE_MAX, LONGITUDE_MAX), 25.0),
      arrayOf(Triple(0.0, LONGITUDE_MAX, LONGITUDE_MAX), Double.NaN),
    )

    private const val DELTA = 0.0001
    private const val LONGITUDE_MAX = 180.0
  }

  @Test
  fun testLongitudeWrap() {
    Assert.assertEquals(
      expected,
      CameraTransform.wrap(actual.first, actual.second, actual.third),
      DELTA
    )
  }
}

@RunWith(Parameterized::class)
class UnwrapForShortestPathTest(
  private val actual: Pair<Double, Double>,
  private val expected: Double
) {

  @Test
  fun testUnwrapForShortestPath() {
    val modifiedStart = CameraTransform.unwrapForShortestPath(
      start = Point.fromLngLat(actual.first, LATITUDE),
      end = Point.fromLngLat(actual.second, LATITUDE)
    )
    Assert.assertEquals(
      expected,
      modifiedStart.longitude(),
      DELTA
    )
    Assert.assertEquals(
      LATITUDE,
      modifiedStart.latitude(),
      DELTA
    )
  }

  private companion object {
    @JvmStatic
    @Parameterized.Parameters(name = "input start/end longitude {0} should be unwrapped to start longitude {1}")
    fun data() = listOf(
      arrayOf(Pair(-170.0, -LONGITUDE_MAX), -170),
      arrayOf(Pair(-170.0, LONGITUDE_MAX), 190),
      arrayOf(Pair(-170.0, 170.0), 190.0),
      arrayOf(Pair(LONGITUDE_MAX, -LONGITUDE_MAX), LONGITUDE_MAX),
      arrayOf(Pair(275.0, -10.0), -85.0),
    )

    private const val DELTA = 0.0001
    private const val LONGITUDE_MAX = 180.0
    private const val LATITUDE = 40.0
  }
}