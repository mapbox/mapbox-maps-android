package com.mapbox.maps.plugin.animation

import android.animation.Animator
import android.animation.Animator.AnimatorListener
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper.getMainLooper
import androidx.core.animation.addListener
import com.mapbox.common.MainMapboxThreadProvider
import com.mapbox.common.mapboxThreadProvider
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.CameraPositionPoint
import com.mapbox.maps.CameraState
import com.mapbox.maps.CameraViewPoint
import com.mapbox.maps.CameraViewPointFollowsPositionPoint
import com.mapbox.maps.CameraViewPointState
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.dsl.cameraOptions
import com.mapbox.maps.logE
import com.mapbox.maps.logI
import com.mapbox.maps.logW
import com.mapbox.maps.plugin.animation.CameraAnimationsPluginImpl.Companion.TAG
import com.mapbox.maps.plugin.animation.CameraAnimatorOptions.Companion.cameraAnimatorOptions
import com.mapbox.maps.plugin.animation.MapAnimationOptions.Companion.mapAnimationOptions
import com.mapbox.maps.plugin.animation.animator.CameraAnimator
import com.mapbox.maps.plugin.animation.animator.CameraBearingAnimator
import com.mapbox.maps.plugin.animation.animator.CameraCenterAnimator
import com.mapbox.maps.plugin.animation.animator.CameraPitchAnimator
import com.mapbox.maps.plugin.animation.animator.CameraViewPointAnimator
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import com.mapbox.maps.plugin.delegates.MapTransformDelegate
import com.mapbox.maps.threading.AnimationThreadController
import com.mapbox.maps.toCameraOptions
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.spyk
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
class CameraAnimationsPluginImplTest {

  private lateinit var cameraAnimationsPluginImpl: CameraAnimationsPluginImpl
  private lateinit var mapTransformDelegate: MapTransformDelegate
  private lateinit var mapCameraManagerDelegate: MapCameraManagerDelegate
  private lateinit var cameraAnimatorsFactory: CameraAnimatorsFactory
  private lateinit var bearingAnimator: CameraBearingAnimator
  private lateinit var centerAnimator: CameraCenterAnimator
  @Before
  fun setUp() {
    ShadowLog.stream = System.out
    cameraAnimatorsFactory = mockk(relaxed = true)
    bearingAnimator = mockk(relaxed = true)
    centerAnimator = mockk(relaxed = true)

    every { cameraAnimatorsFactory.getEaseTo(any()) } returns arrayOf(
      bearingAnimator,
      centerAnimator
    )
    every { cameraAnimatorsFactory.getMoveBy(any()) } returns arrayOf(
      bearingAnimator,
      centerAnimator
    )
    every { cameraAnimatorsFactory.getPitchBy(any()) } returns arrayOf(
      bearingAnimator,
      centerAnimator
    )
    every { cameraAnimatorsFactory.getRotateBy(any(), any()) } returns arrayOf(
      bearingAnimator,
      centerAnimator
    )
    every { cameraAnimatorsFactory.getScaleBy(any(), any()) } returns arrayOf(
      bearingAnimator,
      centerAnimator
    )

    val delegateProvider = mockk<MapDelegateProvider>(relaxed = true)
    mapCameraManagerDelegate = mockk(relaxed = true)
    mapTransformDelegate = mockk(relaxed = true)
    mockkObject(CameraTransform)
    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logW(any(), any()) } just Runs
    every { logI(any(), any()) } just Runs
    every { logE(any(), any()) } just Runs
    every { delegateProvider.mapCameraManagerDelegate } returns mapCameraManagerDelegate
    every { delegateProvider.mapTransformDelegate } returns mapTransformDelegate
    val mapThreadDelegate = mockk<MapThreadDelegate>(relaxed = true)
    every { mapThreadDelegate.looper } returns getMainLooper()
    every { mapThreadDelegate.dispatcher } returns Dispatchers.Main
    every { delegateProvider.mapThreadDelegate } returns mapThreadDelegate
    cameraAnimationsPluginImpl = CameraAnimationsPluginImpl().apply {
      onDelegateProvider(delegateProvider)
    }
  }

  @After
  fun cleanUp() {
    unmockkObject(CameraTransform)
    unmockkStatic("com.mapbox.maps.MapboxLogger")
  }

  @Test
  fun registerAnimators() {
    val animators = arrayOf(
      centerAnimator, bearingAnimator
    )
    cameraAnimationsPluginImpl.registerAnimators(*animators)
    animators.forEach {
      verify { it.addInternalListener(any(), any()) }
    }
    animators.forEach {
      assertTrue(cameraAnimationsPluginImpl.animators.contains(it))
    }
  }

  @Test
  fun unregisterAnimators() {
    val animators = arrayOf(
      centerAnimator, bearingAnimator
    )
    cameraAnimationsPluginImpl.registerAnimators(*animators)
    cameraAnimationsPluginImpl.unregisterAnimators(*animators)
    animators.forEach {
      verify {
        it.addInternalListener(any(), any())
        it.removeInternalListener()
      }
    }
    assertTrue("Animators is not empty", cameraAnimationsPluginImpl.animators.isEmpty())
  }

  @Test
  fun unregisterAllAnimators() {
    val animators = arrayOf(
      centerAnimator, bearingAnimator
    )
    cameraAnimationsPluginImpl.registerAnimators(*animators)
    cameraAnimationsPluginImpl.unregisterAllAnimators()
    animators.forEach {
      verify {
        it.addInternalListener(any(), any())
        it.removeInternalListener()
      }
    }
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `registerAnimators from the background animation thread completes on the Mapbox thread`() {
    withBackgroundAnimationThread {
      onBackgroundAnimationThread {
        cameraAnimationsPluginImpl.registerAnimators(centerAnimator, bearingAnimator)
      }

      assertTrue(MAPBOX_THREAD_ONLY, cameraAnimationsPluginImpl.animators.isEmpty())
      shadowOf(getMainLooper()).idle()
      assertEquals(setOf(centerAnimator, bearingAnimator), cameraAnimationsPluginImpl.animators)
    }
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `unregisterAnimators from the background animation thread completes on the Mapbox thread`() {
    withBackgroundAnimationThread {
      cameraAnimationsPluginImpl.registerAnimators(centerAnimator, bearingAnimator)

      onBackgroundAnimationThread {
        cameraAnimationsPluginImpl.unregisterAnimators(centerAnimator, bearingAnimator)
      }

      assertEquals(MAPBOX_THREAD_ONLY, 2, cameraAnimationsPluginImpl.animators.size)
      shadowOf(getMainLooper()).idle()
      assertTrue(cameraAnimationsPluginImpl.animators.isEmpty())
    }
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `cancelAllAnimators from the background animation thread completes on the Mapbox thread`() {
    withBackgroundAnimationThread {
      cameraAnimationsPluginImpl.registerAnimators(centerAnimator, bearingAnimator)
      val ownerReads = mutableListOf<Thread>()
      listOf(centerAnimator, bearingAnimator).forEach { animator ->
        every { animator.owner } answers {
          synchronized(ownerReads) { ownerReads.add(Thread.currentThread()) }
          null
        }
      }

      onBackgroundAnimationThread {
        cameraAnimationsPluginImpl.cancelAllAnimators()
      }

      assertTrue(MAPBOX_THREAD_ONLY, synchronized(ownerReads) { ownerReads.isEmpty() })
      shadowOf(getMainLooper()).idle()
      assertEquals(listOf(getMainLooper().thread, getMainLooper().thread), synchronized(ownerReads) { ownerReads.toList() })
    }
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `playAnimatorsTogether from the background animation thread completes on the Mapbox thread`() {
    val pitch = createPitchAnimator(15.0, 0, 5)
    val bearing = createBearingAnimator(10.0, 0, 5)
    var startedOn: Thread? = null
    pitch.addListener(onStart = { startedOn = Thread.currentThread() })
    withBackgroundAnimationThread {
      onBackgroundAnimationThread {
        cameraAnimationsPluginImpl.playAnimatorsTogether(pitch, bearing)
      }

      assertTrue(MAPBOX_THREAD_ONLY, cameraAnimationsPluginImpl.animators.isEmpty())
      // Without the background thread, the set starts right where it's played: on the Mapbox thread.
      AnimationThreadController.useMainThread()
      shadowOf(getMainLooper()).idle()
      assertEquals(getMainLooper().thread, startedOn)
    }
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `playAnimatorsSequentially from the background animation thread completes on the Mapbox thread`() {
    val pitch = createPitchAnimator(15.0, 0, 5)
    val bearing = createBearingAnimator(10.0, 0, 5)
    var startedOn: Thread? = null
    pitch.addListener(onStart = { startedOn = Thread.currentThread() })
    withBackgroundAnimationThread {
      onBackgroundAnimationThread {
        cameraAnimationsPluginImpl.playAnimatorsSequentially(pitch, bearing)
      }

      assertTrue(MAPBOX_THREAD_ONLY, cameraAnimationsPluginImpl.animators.isEmpty())
      // Without the background thread, the set starts right where it's played: on the Mapbox thread.
      AnimationThreadController.useMainThread()
      shadowOf(getMainLooper()).idle()
      assertEquals(getMainLooper().thread, startedOn)
    }
  }

  @OptIn(MapboxExperimental::class, com.mapbox.annotation.MapboxExperimental::class)
  private fun withBackgroundAnimationThread(block: () -> Unit) {
    // useBackgroundThread only starts the thread when the Mapbox thread is main.
    mapboxThreadProvider = MainMapboxThreadProvider()
    AnimationThreadController.useBackgroundThread()
    try {
      block()
    } finally {
      AnimationThreadController.useMainThread()
    }
  }

  /**
   * Calls [block] on the background animation thread, where animator listeners fire when it's in
   * use, and rethrows what it threw.
   */
  @OptIn(MapboxExperimental::class)
  private fun onBackgroundAnimationThread(block: () -> Unit) {
    var error: Throwable? = null
    val called = CountDownLatch(1)
    AnimationThreadController.jumpToAnimatorThreadIfNeeded {
      try {
        block()
      } catch (t: Throwable) {
        error = t
      }
      called.countDown()
    }
    assertTrue(called.await(5, TimeUnit.SECONDS))
    error?.let { throw it }
  }

  @Test
  fun startRegisteredAnimation() {
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(10.0) {
        startValue(0.0)
      },
      true
    )
    val animators = arrayOf(
      bearingAnimator
    )
    cameraAnimationsPluginImpl.registerAnimators(*animators)
    AnimatorSet().apply {
      duration = DURATION
      playTogether(*animators)
      start()
    }

    shadowOf(getMainLooper()).idle()

    verify { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun startUnregisteredAnimation() {
    cameraAnimationsPluginImpl.unregisterAllAnimators()
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(10.0) {
        startValue(0.0)
      },
      true
    )
    val animators = arrayOf(
      bearingAnimator
    )
    AnimatorSet().apply {
      duration = DURATION
      playTogether(*animators)
      start()
    }
    verify(exactly = 0) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun testEaseToRegister() {
    cameraAnimationsPluginImpl.cameraAnimationsFactory = cameraAnimatorsFactory
    cameraAnimationsPluginImpl.easeTo(
      cameraState.toCameraOptions(),
      mapAnimationOptions { duration(DURATION) }
    )
    verify {
      centerAnimator.addInternalListener(any(), any())
      bearingAnimator.addInternalListener(any(), any())
    }
  }

  @Test
  fun testMoveToRegister() {
    cameraAnimationsPluginImpl.cameraAnimationsFactory = cameraAnimatorsFactory
    cameraAnimationsPluginImpl.moveBy(
      ScreenCoordinate(VALUE, VALUE),
      mapAnimationOptions { duration(DURATION) }
    )
    verify {
      centerAnimator.addInternalListener(any(), any())
      bearingAnimator.addInternalListener(any(), any())
    }
  }

  @Test
  fun testScaleByRegister() {
    cameraAnimationsPluginImpl.cameraAnimationsFactory = cameraAnimatorsFactory
    cameraAnimationsPluginImpl.scaleBy(
      VALUE,
      ScreenCoordinate(VALUE, VALUE),
      mapAnimationOptions { duration(DURATION) }
    )
    verify {
      centerAnimator.addInternalListener(any(), any())
      bearingAnimator.addInternalListener(any(), any())
    }
  }

  @Test
  fun testRotateByRegister() {
    cameraAnimationsPluginImpl.cameraAnimationsFactory = cameraAnimatorsFactory
    cameraAnimationsPluginImpl.rotateBy(
      ScreenCoordinate(VALUE, VALUE),
      ScreenCoordinate(VALUE, VALUE),
      mapAnimationOptions { duration(DURATION) }
    )
    verify {
      centerAnimator.addInternalListener(any(), any())
      bearingAnimator.addInternalListener(any(), any())
    }
  }

  @Test
  fun testPitchByRegister() {
    cameraAnimationsPluginImpl.cameraAnimationsFactory = cameraAnimatorsFactory
    cameraAnimationsPluginImpl.pitchBy(VALUE, mapAnimationOptions { duration(DURATION) })
    verify {
      centerAnimator.addInternalListener(any(), any())
      bearingAnimator.addInternalListener(any(), any())
    }
  }

  @Test
  fun testEaseToWithEmptyCameraOptions() {
    val cancelable = cameraAnimationsPluginImpl.easeTo(
      cameraOptions { },
      mapAnimationOptions { duration(DURATION) }
    )
    // Checking that passing empty cameraOptions doesn't throw exception
    assertTrue(cancelable != null)
  }

  @Test
  fun testFlyToWithEmptyCameraOptions() {
    val cancelable = cameraAnimationsPluginImpl.flyTo(
      cameraOptions { },
      mapAnimationOptions { duration(DURATION) }
    )
    // Checking that passing empty cameraOptions doesn't throw exception
    assertTrue(cancelable != null)
  }

  @Test
  fun startSubsequentAnimationsWithTheSameType1() {
    var cameraPosition = CameraOptions.Builder().build()
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg()
    }

    val targetFirst = 10.0
    val bearingAnimatorFirst = createBearingAnimator(targetFirst, 2, 5)
    val listenerFirst = CameraAnimatorListener()
    bearingAnimatorFirst.addListener(listenerFirst)

    val targetSecond = 12.0
    val bearingAnimatorSecond = createBearingAnimator(targetSecond, 4, 5)
    val listenerSecond = CameraAnimatorListener()
    bearingAnimatorSecond.addListener(listenerSecond)

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimatorFirst, bearingAnimatorSecond)

    shadowOf(getMainLooper()).pause()
    bearingAnimatorFirst.start()
    bearingAnimatorSecond.start()

    shadowOf(getMainLooper()).idle()

    assertTrue(listenerFirst.started)
    assertTrue(listenerSecond.started)
    assertTrue(listenerFirst.canceled)
    assertTrue(listenerSecond.ended)
    assertTrue(listenerSecond.ended)

    assertEquals(targetSecond, cameraPosition.bearing)
  }

  @Test
  fun startSubsequentAnimationsWithTheSameType2() {
    var cameraPosition = CameraOptions.Builder().build()
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg()
    }

    val targetFirst = 10.0
    val bearingAnimatorFirst = createBearingAnimator(targetFirst, 2, 3)
    val listenerFirst = CameraAnimatorListener()
    bearingAnimatorFirst.addListener(listenerFirst)

    val targetSecond = 12.0
    val bearingAnimatorSecond = createBearingAnimator(targetSecond, 7, 3)
    val listenerSecond = CameraAnimatorListener()
    bearingAnimatorSecond.addListener(listenerSecond)

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimatorFirst, bearingAnimatorSecond)

    shadowOf(getMainLooper()).pause()
    bearingAnimatorFirst.start()
    bearingAnimatorSecond.start()

    shadowOf(getMainLooper()).idle()

    assertTrue(listenerFirst.started)
    assertTrue(listenerSecond.started)
    assertFalse(listenerFirst.canceled)
    assertFalse(listenerSecond.canceled)
    assertTrue(listenerSecond.ended)
    assertTrue(listenerSecond.ended)

    assertEquals(targetSecond, cameraPosition.bearing)
  }

  @Test
  fun testEaseToSingleDurationZero() {
    var cameraPosition = CameraOptions.Builder().build()
    every {
      mapCameraManagerDelegate.cameraState
    } answers { cameraPosition.toCameraState() }

    every {
      mapCameraManagerDelegate.setCamera(any<CameraOptions>())
    } answers {
      cameraPosition = firstArg<CameraOptions>()
      cameraAnimationsPluginImpl.onCameraMove(cameraPosition.toCameraState())
    }

    val targetPitch = 5.0
    val cameraOptions = CameraOptions.Builder().pitch(targetPitch).build()
    val expectedValues = mutableSetOf(targetPitch)
    val updatedValues = mutableListOf<Double>()

    cameraAnimationsPluginImpl.addCameraPitchChangeListener { updatedValue ->
      updatedValues.add(
        updatedValue
      )
    }

    shadowOf(getMainLooper()).pause()

    cameraAnimationsPluginImpl.easeTo(cameraOptions, mapAnimationOptions { duration(0) })

    shadowOf(getMainLooper()).idle()

    assertEquals(targetPitch, cameraPosition.pitch)
    assertArrayEquals(expectedValues.toDoubleArray(), updatedValues.toDoubleArray(), EPS)
  }

  @Test
  fun testEaseToSingleDurationShort() {
    var cameraPosition = CameraOptions.Builder().build()
    every {
      mapCameraManagerDelegate.cameraState
    } answers { cameraPosition.toCameraState() }
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg<CameraOptions>()
      cameraAnimationsPluginImpl.onCameraMove(cameraPosition.toCameraState())
    }
    val targetPitch = 5.0
    val cameraOptions = CameraOptions.Builder().pitch(targetPitch).build()
    val expectedValues = mutableSetOf(VALUE, targetPitch)
    val updatedValues = mutableListOf<Double>()

    cameraAnimationsPluginImpl.addCameraPitchChangeListener { updatedValue ->
      updatedValues.add(
        updatedValue
      )
    }

    shadowOf(getMainLooper()).pause()

    cameraAnimationsPluginImpl.easeTo(cameraOptions, mapAnimationOptions { duration(1L) })

    shadowOf(getMainLooper()).idle()

    assertEquals(targetPitch, cameraPosition.pitch)
    assertArrayEquals(expectedValues.toDoubleArray(), updatedValues.toDoubleArray(), EPS)
  }

  @Test
  fun `two same immediate animations, second is skipped`() {
    var cameraPosition = CameraOptions.Builder().bearing(0.0).build()
    every {
      mapCameraManagerDelegate.cameraState
    } answers {
      cameraPosition.toCameraState()
    }
    every {
      mapCameraManagerDelegate.setCamera(any<CameraOptions>())
    } answers {
      cameraPosition = firstArg<CameraOptions>()
      cameraAnimationsPluginImpl.onCameraMove(cameraPosition.toCameraState())
    }

    val cameraAnimatorOptions = cameraAnimatorOptions(10.0) {
      startValue(10.0)
    }
    val bearingFirst = CameraBearingAnimator(cameraAnimatorOptions, true) {
      duration = 0
    }
    bearingFirst.addListener(onStart = {
      assertEquals(2, cameraAnimationsPluginImpl.animators.size)
      assertEquals(false, (it as CameraAnimator<*>).skipped)
    })

    val bearingSecond = CameraBearingAnimator(cameraAnimatorOptions, true) {
      duration = 0
    }
    bearingSecond.addListener(onStart = {
      assertEquals(1, cameraAnimationsPluginImpl.animators.size)
      assertEquals(true, (it as CameraAnimator<*>).skipped)
    })

    cameraAnimationsPluginImpl.playAnimatorsTogether(bearingFirst, bearingSecond)
    assertTrue("Animators is not empty", cameraAnimationsPluginImpl.animators.isEmpty())
  }

  @Test
  fun `animation skipped if camera already has target value`() {
    val cameraPosition = CameraOptions.Builder().bearing(10.0).build().toCameraState()
    // Make sure current camera animations plugin has the right initial value
    every {
      mapCameraManagerDelegate.cameraState
    } answers {
      cameraPosition
    }
    cameraAnimationsPluginImpl.onCameraMove(cameraPosition)

    val cameraAnimatorOptions = cameraAnimatorOptions(10.0) {
      startValue(10.0)
    }

    val bearingAnimator = CameraBearingAnimator(cameraAnimatorOptions, true) {
      duration = 0
    }
    bearingAnimator.addListener(onStart = {
      assertEquals(1, cameraAnimationsPluginImpl.animators.size)
      assertEquals(true, (it as CameraAnimator<*>).skipped)
    })

    cameraAnimationsPluginImpl.playAnimatorsTogether(bearingAnimator)
    assertTrue("Animators is not empty", cameraAnimationsPluginImpl.animators.isEmpty())
  }

  @Test
  fun testEaseToSequenceDurationZero() {
    var cameraPosition = CameraState(
      Point.fromLngLat(90.0, 90.0),
      EdgeInsets(0.0, 0.0, 0.0, 0.0),
      3.0,
      90.0,
      0.0
    )
    every {
      mapCameraManagerDelegate.cameraState
    } answers { cameraPosition }
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg<CameraOptions>().toCameraState()
      cameraAnimationsPluginImpl.onCameraMove(cameraPosition)
    }
    val targetPitchFirst = 5.0
    val targetPitchSecond = 10.0
    val targetPitchThird = 15.0
    val cameraOptions1 = CameraOptions.Builder().pitch(targetPitchFirst).build()
    val cameraOptions2 = CameraOptions.Builder().pitch(targetPitchSecond).build()
    val cameraOptions3 = CameraOptions.Builder().pitch(targetPitchThird).build()
    val expectedValues = mutableSetOf(targetPitchFirst, targetPitchSecond, targetPitchThird)
    val updatedValues = mutableListOf<Double>()

    cameraAnimationsPluginImpl.addCameraPitchChangeListener { updatedValue ->
      updatedValues.add(
        updatedValue
      )
    }

    shadowOf(getMainLooper()).pause()

    cameraAnimationsPluginImpl.easeTo(cameraOptions1, mapAnimationOptions { duration(0) })

    val handler = Handler(getMainLooper())
    handler.postDelayed(
      {
        cameraAnimationsPluginImpl.easeTo(
          cameraOptions2,
          mapAnimationOptions { duration(0) }
        )
      },
      1
    )
    handler.postDelayed(
      {
        cameraAnimationsPluginImpl.easeTo(
          cameraOptions3,
          mapAnimationOptions { duration(0) }
        )
      },
      2
    )

    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(2))

    assertEquals(targetPitchThird, cameraPosition.pitch, EPS)
    assertArrayEquals(expectedValues.toDoubleArray(), updatedValues.toDoubleArray(), EPS)
  }

  @Test
  fun testEaseToSequenceQuickDuration() {
    var cameraPosition = CameraState(
      Point.fromLngLat(90.0, 90.0),
      EdgeInsets(0.0, 0.0, 0.0, 0.0),
      3.0,
      90.0,
      0.0
    )
    every {
      mapCameraManagerDelegate.cameraState
    } answers { cameraPosition }
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg<CameraOptions>().toCameraState()
      cameraAnimationsPluginImpl.onCameraMove(cameraPosition)
    }
    val targetPitchFirst = 5.0
    val targetPitchSecond = 10.0
    val targetPitchThird = 15.0
    val cameraOptions1 = CameraOptions.Builder().pitch(targetPitchFirst).build()
    val cameraOptions2 = CameraOptions.Builder().pitch(targetPitchSecond).build()
    val cameraOptions3 = CameraOptions.Builder().pitch(targetPitchThird).build()
    val expectedValues = mutableSetOf(0.0, targetPitchFirst, targetPitchSecond, targetPitchThird)
    val updatedValues = mutableListOf<Double>()

    cameraAnimationsPluginImpl.addCameraPitchChangeListener { updatedValue ->
      updatedValues.add(
        updatedValue
      )
    }

    shadowOf(getMainLooper()).pause()

    val handler = Handler(getMainLooper())
    cameraAnimationsPluginImpl.easeTo(cameraOptions1, mapAnimationOptions { duration(1) })
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(0))
    shadowOf(getMainLooper()).idle()
    handler.postDelayed(
      {
        cameraAnimationsPluginImpl.easeTo(
          cameraOptions2,
          mapAnimationOptions { duration(1) }
        )
      },
      2
    )
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(2))
    shadowOf(getMainLooper()).idle()
    handler.postDelayed(
      {
        cameraAnimationsPluginImpl.easeTo(
          cameraOptions3,
          mapAnimationOptions { duration(1) }
        )
      },
      8
    )
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(8))
    shadowOf(getMainLooper()).idle()

    assertEquals(targetPitchThird, cameraPosition.pitch, EPS)
    assertArrayEquals(expectedValues.toDoubleArray(), updatedValues.toDoubleArray(), EPS)
  }

  @Test
  fun testDelayedAnimatorsFinalStateAndCallbackResult() {
    var cameraPosition = CameraOptions.Builder().build()
    every {
      mapCameraManagerDelegate.cameraState
    } answers { cameraPosition.toCameraState() }
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg<CameraOptions>()
      cameraAnimationsPluginImpl.onCameraMove(cameraPosition.toCameraState())
    }
    val targetPitchOne = 10.0
    val pitchAnimatorOne = createPitchAnimator(targetPitchOne, 0, 1000L)
    val pitchListenerOne = CameraAnimatorListener()
    pitchAnimatorOne.addListener(pitchListenerOne)

    val targetPitchTwo = 20.0
    val pitchAnimatorTwo = createPitchAnimator(targetPitchTwo, 500, 1000L)
    val pitchListenerTwo = CameraAnimatorListener()
    pitchAnimatorTwo.addListener(pitchListenerTwo)

    val targetPitchThree = 30.0
    val pitchAnimatorThree = createPitchAnimator(targetPitchThree, 750, 1000L)
    val pitchListenerThree = CameraAnimatorListener()
    pitchAnimatorThree.addListener(pitchListenerThree)

    var currentPitch = 0.0
    cameraAnimationsPluginImpl.addCameraPitchChangeListener { updatedValue ->
      currentPitch = updatedValue
    }

    cameraAnimationsPluginImpl.registerAnimators(
      pitchAnimatorOne,
      pitchAnimatorTwo,
      pitchAnimatorThree
    )

    shadowOf(getMainLooper()).pause()

    pitchAnimatorOne.start()
    pitchAnimatorTwo.start()
    pitchAnimatorThree.start()

    shadowOf(getMainLooper()).idle()

    assertTrue(pitchListenerOne.canceled)
    assertTrue(pitchListenerTwo.canceled)
    assertFalse(pitchListenerThree.canceled)
    assertTrue(pitchListenerThree.ended)
    assertEquals(targetPitchThree, currentPitch, EPS)
    assertEquals(targetPitchThree, cameraPosition.pitch ?: -1.0, EPS)
  }

  @Test
  fun testUpdateFrequency() {
    val bearingDuration = 37L
    val bearingAnimator = createBearingAnimator(10.0, 2, bearingDuration)

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()
    shadowOf(getMainLooper()).idle()

    // Adding value 2 because of first call after Animator.start()
    val countUpdates = (bearingDuration + 1).toInt()
    verify(exactly = countUpdates) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun testAnimatorListenersCallsCount() {
    val bearingDuration = 17L
    val bearingAnimator = createBearingAnimator(10.0, 2, bearingDuration)
    val bearingListener = CameraAnimatorListener()
    val bearingUpdateListener = CameraUpdateAnimatorListener()
    bearingAnimator.addListener(bearingListener)
    bearingAnimator.addUpdateListener(bearingUpdateListener)

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()
    shadowOf(getMainLooper()).idle()

    assertEquals(1, bearingListener.endedCount)
    assertEquals(1, bearingListener.startedCount)

    // Adding +1 because of count of interpolated intervals (which is equal to bearing duration) and start value
    assertEquals(bearingDuration + 1, bearingUpdateListener.updateCount)
  }

  @Test
  fun executeBearingAnimator() {
    var cameraPosition = CameraOptions.Builder().build()
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg()
    }

    val targetBearing = 12.0
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(targetBearing) {
        startValue(0.0)
      },
      true
    ) {
      duration = DURATION
    }

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()

    shadowOf(getMainLooper()).idle()

    assertEquals(targetBearing, cameraPosition.bearing)
  }

  @Test
  fun testSetUserAnimationProgressSubsequentAnimators() {
    val bearingAnimatorFirst = createBearingAnimator(10.0, 2, 5)
    val bearingAnimatorSecond = createBearingAnimator(12.0, 8, 5)

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimatorFirst, bearingAnimatorSecond)

    shadowOf(getMainLooper()).pause()

    bearingAnimatorFirst.start()
    bearingAnimatorSecond.start()

    shadowOf(getMainLooper()).idle()

    verifyOrder {
      mapTransformDelegate.setUserAnimationInProgress(true)
      mapTransformDelegate.setUserAnimationInProgress(false)
      mapTransformDelegate.setUserAnimationInProgress(true)
      mapTransformDelegate.setUserAnimationInProgress(false)
    }
  }

  @Test
  fun testSetUserAnimationProgressOverlappedAnimators() {
    val bearingAnimatorFirst = createBearingAnimator(10.0, 2, 5)
    val bearingAnimatorSecond = createBearingAnimator(12.0, 4, 5)

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimatorFirst, bearingAnimatorSecond)

    shadowOf(getMainLooper()).pause()

    bearingAnimatorFirst.start()
    bearingAnimatorSecond.start()

    shadowOf(getMainLooper()).idle()

    verifyOrder {
      mapTransformDelegate.setUserAnimationInProgress(true)
      mapTransformDelegate.setUserAnimationInProgress(true)
      mapTransformDelegate.setUserAnimationInProgress(false)
    }
  }

  @Test
  fun testPlayAnimatorsTogether() {
    val pitch = createPitchAnimator(15.0, 0, 5)
    val pitchListener = CameraAnimatorListener()
    pitch.addListener(pitchListener)

    val bearing = createBearingAnimator(10.0, 0, 5)
    bearing.addListener(
      onStart = {
        assertEquals(pitchListener.started, true)
        assertEquals(pitchListener.ended, false)
        assertEquals(pitchListener.canceled, false)
        assertEquals((it as CameraAnimator<*>).owner, MapAnimationOwnerRegistry.INTERNAL)
      }
    )

    shadowOf(getMainLooper()).pause()

    cameraAnimationsPluginImpl.playAnimatorsTogether(pitch, bearing)

    shadowOf(getMainLooper()).idle()
  }

  @Test
  fun testPlayAnimatorsTogetherCustomOwner() {
    val pitch = createPitchAnimator(15.0, 0, 5, owner = MapAnimationOwnerRegistry.GESTURES)
    val pitchListener = CameraAnimatorListener()
    pitch.addListener(pitchListener)

    val bearing = createBearingAnimator(10.0, 0, 5, owner = MapAnimationOwnerRegistry.GESTURES)
    bearing.addListener(
      onStart = {
        assertEquals(pitchListener.started, true)
        assertEquals(pitchListener.ended, false)
        assertEquals(pitchListener.canceled, false)
        assertEquals((it as CameraAnimator<*>).owner, MapAnimationOwnerRegistry.GESTURES)
      }
    )

    shadowOf(getMainLooper()).pause()

    cameraAnimationsPluginImpl.playAnimatorsTogether(pitch, bearing)

    shadowOf(getMainLooper()).idle()
  }

  @Test
  fun testPlayAnimatorsSequentially() {

    val pitch = createPitchAnimator(15.0, 0, 5)
    val pitchListener = CameraAnimatorListener()
    pitch.addListener(pitchListener)

    val bearing = createBearingAnimator(10.0, 0, 5)
    bearing.addListener(
      onStart = {
        assertEquals(pitchListener.started, true)
        assertEquals(pitchListener.ended, true)
      }
    )

    shadowOf(getMainLooper()).pause()

    cameraAnimationsPluginImpl.playAnimatorsSequentially(pitch, bearing)

    shadowOf(getMainLooper()).idle()
  }

  @Test
  fun testPlayEmptyAnimatorsSequentially() {
    cameraAnimationsPluginImpl = spyk(CameraAnimationsPluginImpl())
    cameraAnimationsPluginImpl.playAnimatorsSequentially(*emptyArray())

    verify(exactly = 0) { cameraAnimationsPluginImpl.registerAnimators(any()) }
  }

  @Test
  fun testPlayEmptyAnimatorsTogether() {
    cameraAnimationsPluginImpl = spyk(CameraAnimationsPluginImpl())
    cameraAnimationsPluginImpl.playAnimatorsTogether(*emptyArray())

    verify(exactly = 0) { cameraAnimationsPluginImpl.registerAnimators(any()) }
  }

  @Test
  fun testAnimatorListenerParameterEnd() {
    val listener = CameraAnimatorListener()
    shadowOf(getMainLooper()).pause()
    cameraAnimationsPluginImpl.easeTo(
      cameraState.toCameraOptions(),
      mapAnimationOptions {
        duration(100L)
      },
      listener
    )
    shadowOf(getMainLooper()).idle()
    assertEquals(true, listener.started)
    assertEquals(false, listener.canceled)
    assertEquals(true, listener.ended)
  }

  @Test
  fun testAnimatorListenerParameterCancel() {
    val listener = CameraAnimatorListener()

    shadowOf(getMainLooper()).pause()

    val handler = Handler(getMainLooper())
    cameraAnimationsPluginImpl.easeTo(
      cameraState.toCameraOptions(),
      mapAnimationOptions {
        duration(10L)
      },
      listener
    )
    handler.postDelayed(
      {
        cameraAnimationsPluginImpl.cancelAllAnimators()
      },
      5L
    )

    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(5))
    shadowOf(getMainLooper()).idle()

    assertEquals(true, listener.started)
    assertEquals(true, listener.canceled)
    // end is triggered after cancel in any case
    assertEquals(true, listener.ended)
  }

  @Test
  fun testCancelAllExceptProtected() {
    val listenerOne = CameraAnimatorListener()
    val listenerTwo = CameraAnimatorListener()
    val listenerThree = CameraAnimatorListener()

    val animatorOne = cameraAnimationsPluginImpl.createBearingAnimator(
      cameraAnimatorOptions(2.0) {
        owner("Owner_1")
      }
    ) {
      duration = 200L
      addListener(listenerOne)
    }
    val animatorTwo = cameraAnimationsPluginImpl.createZoomAnimator(
      cameraAnimatorOptions(3.0) {
        owner("Owner_2")
      }
    ) {
      duration = 200L
      addListener(listenerTwo)
    }
    val animatorThree = cameraAnimationsPluginImpl.createPitchAnimator(
      cameraAnimatorOptions(4.0) {
        owner("Owner_3")
      }
    ) {
      duration = 200L
      addListener(listenerThree)
    }

    val handler = Handler(getMainLooper())

    shadowOf(getMainLooper()).pause()
    cameraAnimationsPluginImpl.registerAnimators(animatorOne, animatorTwo, animatorThree)
    animatorOne.start()
    animatorTwo.start()
    animatorThree.start()
    handler.postDelayed(
      {
        cameraAnimationsPluginImpl.cancelAllAnimators(listOf("Owner_1", "Owner_3"))
      },
      5L
    )
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(20L))
    shadowOf(getMainLooper()).idle()

    assertEquals(false, listenerOne.canceled)
    assertEquals(true, listenerTwo.canceled)
    assertEquals(false, listenerThree.canceled)
  }

  @Test
  fun testAnimatorListenerParameterCancelAnotherAnimation() {
    val listenerOne = CameraAnimatorListener()
    val listenerTwo = CameraAnimatorListener()

    shadowOf(getMainLooper()).pause()

    val handler = Handler(getMainLooper())
    cameraAnimationsPluginImpl.easeTo(
      cameraState.toCameraOptions(),
      mapAnimationOptions {
        duration(10L)
      },
      listenerOne
    )
    handler.postDelayed(
      {
        cameraAnimationsPluginImpl.easeTo(
          cameraState.toCameraOptions(),
          mapAnimationOptions {
            duration(10L)
          },
          listenerTwo
        )
      },
      5L
    )

    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(20L))
    shadowOf(getMainLooper()).idle()

    assertEquals(true, listenerOne.started)
    assertEquals(true, listenerOne.canceled)
    // end is triggered after cancel in any case
    assertEquals(true, listenerOne.ended)

    assertEquals(true, listenerTwo.started)
    assertEquals(false, listenerTwo.canceled)
    assertEquals(true, listenerTwo.ended)
  }

  @Test
  fun testLifecycleListener() {
    val listenerOne = LifecycleListener()
    shadowOf(getMainLooper()).pause()
    cameraAnimationsPluginImpl.addCameraAnimationsLifecycleListener(listenerOne)
    val bearingAnimatorOne = cameraAnimationsPluginImpl.createBearingAnimator(
      cameraAnimatorOptions(60.0) {
        startValue(10.0)
      }
    ) {
      duration = 10L
    }
    cameraAnimationsPluginImpl.registerAnimators(bearingAnimatorOne)
    bearingAnimatorOne.start()
    shadowOf(getMainLooper()).idle()

    assertEquals(true, listenerOne.starting)
    assertEquals(false, listenerOne.cancelling)
    assertEquals(true, listenerOne.ending)
    assertEquals(false, listenerOne.interrupting)

    shadowOf(getMainLooper()).pause()

    val bearingAnimatorTwo = cameraAnimationsPluginImpl.createBearingAnimator(
      cameraAnimatorOptions(90.0) {
        startValue(10.0)
      }
    ) {
      duration = 50L
    }
    val listenerTwo = LifecycleListener()
    cameraAnimationsPluginImpl.removeCameraAnimationsLifecycleListener(listenerOne)
    cameraAnimationsPluginImpl.addCameraAnimationsLifecycleListener(listenerTwo)
    cameraAnimationsPluginImpl.registerAnimators(bearingAnimatorTwo)
    bearingAnimatorOne.start()
    bearingAnimatorTwo.start()

    shadowOf(getMainLooper()).idle()

    assertEquals(false, listenerOne.cancelling)
    assertEquals(true, listenerTwo.starting)
    assertEquals(true, listenerTwo.cancelling)
    assertEquals(true, listenerTwo.ending)
    assertEquals(true, listenerTwo.interrupting)
  }

  @Test
  fun registerOnlyCameraAnimatorsTest() {
    val pitch = createPitchAnimator(15.0, 0, 5)
    val bearing = createBearingAnimator(10.0, 0, 5)
    val animator = ValueAnimator.ofFloat(0.0f, 10.0f)
    cameraAnimationsPluginImpl.playAnimatorsSequentially(pitch, bearing, animator)
    assert(cameraAnimationsPluginImpl.animators.size == 2)
    cameraAnimationsPluginImpl.unregisterAllAnimators()
    cameraAnimationsPluginImpl.playAnimatorsTogether(pitch, bearing, animator)
    assert(cameraAnimationsPluginImpl.animators.size == 2)
  }

  @Test
  fun cancelStartedHighLevelAnimation() {
    val listener = CameraAnimatorListener()
    shadowOf(getMainLooper()).pause()
    val cancelable = cameraAnimationsPluginImpl.flyTo(
      CameraOptions.Builder()
        .center(Point.fromLngLat(VALUE, VALUE))
        .bearing(VALUE)
        .build(),
      mapAnimationOptions {
        duration(50L)
      },
      listener
    )
    cancelable.cancel()
    shadowOf(getMainLooper()).idle()
    // expecting 1 (and not 2) because we register 1 high-level animator listener
    assertEquals(1, listener.startedCount)
    assertEquals(1, listener.canceledCount)
  }

  @Test
  fun anchorTest() {
    shadowOf(getMainLooper()).pause()
    val anchor = ScreenCoordinate(7.0, 7.0)
    val anchorAnimator = cameraAnimationsPluginImpl.createAnchorAnimator(
      cameraAnimatorOptions(anchor) {
        startValue(anchor)
      }
    ) {
      duration = 10L
    }
    cameraAnimationsPluginImpl.registerAnimators(anchorAnimator)
    anchorAnimator.start()
    shadowOf(getMainLooper()).idle()
    assertEquals(anchor, cameraAnimationsPluginImpl.anchor)
    var counter = 0
    cameraAnimationsPluginImpl.addCameraAnchorChangeListener { counter++ }
    cameraAnimationsPluginImpl.anchor = null
    assertEquals(null, cameraAnimationsPluginImpl.anchor)
    assertEquals(1, counter)
  }

  @Test
  fun nestedHighLevelAnimationListeners() {
    val listener = CameraAnimatorListener()
    shadowOf(getMainLooper()).pause()
    cameraAnimationsPluginImpl.flyTo(
      CameraOptions.Builder()
        .center(Point.fromLngLat(VALUE, VALUE))
        .bearing(VALUE)
        .build(),
      mapAnimationOptions {
        duration(50L)
      },
      object : AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: Animator) {
          super.onAnimationEnd(animation)
          cameraAnimationsPluginImpl.flyTo(
            CameraOptions.Builder()
              .center(Point.fromLngLat(VALUE, VALUE))
              .bearing(VALUE)
              .build(),
            mapAnimationOptions {
              duration(50L)
            },
            listener
          )
        }
      }
    )
    shadowOf(getMainLooper()).idle()
    assertEquals(1, listener.startedCount)
    assertEquals(1, listener.endedCount)
  }

  @Test
  fun firstUpdateTickTest() {
    val updateList = mutableListOf<CameraOptions>()
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      updateList.add(firstArg())
    }
    shadowOf(getMainLooper()).pause()
    val bearingAnimator = cameraAnimationsPluginImpl.createBearingAnimator(
      cameraAnimatorOptions(60.0) {
        startValue(20.0)
      }
    ) {
      duration = 50
    }
    val pitchAnimator = cameraAnimationsPluginImpl.createPitchAnimator(
      cameraAnimatorOptions(40.0) {
        startValue(10.0)
      }
    ) {
      duration = 50
    }
    cameraAnimationsPluginImpl.registerAnimators(
      bearingAnimator, pitchAnimator
    )
    bearingAnimator.start()
    pitchAnimator.start()
    shadowOf(getMainLooper()).idle()
    // animators are applied one after each other now to avoid jittering
    assertEquals(20.0, updateList[0].bearing!!, EPS)
    assertEquals(10.0, updateList[1].pitch!!, EPS)
  }

  @Test
  fun debugModeTrueTest() {
    cameraAnimationsPluginImpl.debugMode = true
    shadowOf(getMainLooper()).pause()
    cameraAnimationsPluginImpl.easeTo(
      cameraState.toCameraOptions(),
      mapAnimationOptions { duration(DURATION) }
    )
    shadowOf(getMainLooper()).idle()
    verify { logI(TAG, any()) }
  }

  @Test
  fun debugModeFalseTest() {
    cameraAnimationsPluginImpl.debugMode = false
    shadowOf(getMainLooper()).pause()
    cameraAnimationsPluginImpl.easeTo(
      cameraState.toCameraOptions(),
      mapAnimationOptions { duration(DURATION) }
    )
    shadowOf(getMainLooper()).idle()
    verify(exactly = 0) { logI(TAG, any()) }
  }

  @Test
  fun catchExceptionOnSetCameraTest() {
    val targetCameraOptions = CameraOptions.Builder()
      .center(Point.fromLngLat(50.0, 50.0))
      .pitch(50.0)
      .bearing(50.0)
      .zoom(5.0)
      .build()
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } throws Exception("Invalid camera options")

    cameraAnimationsPluginImpl.performMapJump(targetCameraOptions)

    verify(exactly = 1) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun skipsEmptyCameraOptions() {
    val targetCameraOptions = CameraOptions.Builder().build()

    cameraAnimationsPluginImpl.performMapJump(targetCameraOptions)

    verify(exactly = 0) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun skipsAlreadyAppliedCameraOptions() {
    val startCameraOptions = CameraOptions.Builder()
      .center(Point.fromLngLat(50.0, 50.0))
      .pitch(50.0)
      .bearing(50.0)
      .zoom(5.0)
      .verticalFov(34.0)
      .build()

    val sameCameraOptions1 = CameraOptions.Builder()
      .center(Point.fromLngLat(50.0, 50.0))
      .bearing(50.0)
      .verticalFov(34.0)
      .build()
    val sameCameraOptions2 = CameraOptions.Builder()
      .center(Point.fromLngLat(50.0, 50.0))
      .bearing(50.0)
      .verticalFov(34.0)
      .build()
    val sameCameraOptions3 = CameraOptions.Builder()
      .zoom(5.0)
      .build()

    cameraAnimationsPluginImpl.onCameraMove(startCameraOptions.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(sameCameraOptions1)
    cameraAnimationsPluginImpl.performMapJump(sameCameraOptions2)
    cameraAnimationsPluginImpl.performMapJump(sameCameraOptions3)
    cameraAnimationsPluginImpl.performMapJump(startCameraOptions)

    verify(exactly = 0) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun doesNotSkipNewCameraOptions() {
    val startCameraOptions = CameraOptions.Builder()
      .center(Point.fromLngLat(50.0, 50.0))
      .pitch(50.0)
      .bearing(50.0)
      .zoom(5.0)
      .verticalFov(34.0)
      .build()
    val newCameraOptions1 = CameraOptions.Builder()
      .center(Point.fromLngLat(50.0, 50.0))
      .bearing(60.0)
      .verticalFov(84.0)
      .build()
    val newCameraOptions2 = CameraOptions.Builder()
      .center(Point.fromLngLat(50.0, 50.0))
      .bearing(20.0)
      .verticalFov(21.0)
      .build()
    val newCameraOptions3 = CameraOptions.Builder()
      .zoom(1.0)
      .build()

    cameraAnimationsPluginImpl.onCameraMove(startCameraOptions.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(newCameraOptions1)

    cameraAnimationsPluginImpl.onCameraMove(newCameraOptions1.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(newCameraOptions2)

    cameraAnimationsPluginImpl.onCameraMove(newCameraOptions2.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(newCameraOptions3)

    cameraAnimationsPluginImpl.onCameraMove(newCameraOptions3.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(startCameraOptions)

    verify(exactly = 4) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun skipsAlreadyAppliedPositionPoint() {
    val startCameraOptions = CameraOptions.Builder()
      .positionPoint(CameraPositionPoint(0.5, -0.5))
      .build()

    cameraAnimationsPluginImpl.onCameraMove(startCameraOptions.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(startCameraOptions)

    verify(exactly = 0) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun doesNotSkipNewPositionPoint() {
    val startCameraOptions = CameraOptions.Builder()
      .positionPoint(CameraPositionPoint(0.5, -0.5))
      .build()
    val newCameraOptions = CameraOptions.Builder()
      .positionPoint(CameraPositionPoint(0.5, 0.5))
      .build()

    cameraAnimationsPluginImpl.onCameraMove(startCameraOptions.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(newCameraOptions)

    verify(exactly = 1) { mapCameraManagerDelegate.setCamera(newCameraOptions) }
  }

  @Test
  fun skipsAlreadyAppliedViewPoint() {
    val startCameraOptions = CameraOptions.Builder()
      .viewPoint(CameraViewPointState.valueOf(CameraViewPoint(0.5, -0.5)))
      .build()

    cameraAnimationsPluginImpl.onCameraMove(startCameraOptions.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(
      CameraOptions.Builder().viewPoint(CameraViewPointState.valueOf(CameraViewPoint(0.5, -0.5))).build()
    )

    verify(exactly = 0) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun doesNotSkipNewViewPoint() {
    val startCameraOptions = CameraOptions.Builder()
      .viewPoint(CameraViewPointState.valueOf(CameraViewPoint(0.5, -0.5)))
      .build()
    val newCameraOptions = CameraOptions.Builder()
      .viewPoint(CameraViewPointState.valueOf(CameraViewPointFollowsPositionPoint()))
      .build()

    cameraAnimationsPluginImpl.onCameraMove(startCameraOptions.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(newCameraOptions)

    verify(exactly = 1) { mapCameraManagerDelegate.setCamera(newCameraOptions) }
  }

  private fun trackAppliedViewPoint(applied: MutableList<CameraOptions>, initial: CameraViewPointState): () -> Unit {
    var live = initial
    every { mapCameraManagerDelegate.cameraState } answers {
      CameraOptions.Builder().viewPoint(live).build().toCameraState()
    }
    every { mapCameraManagerDelegate.setCamera(capture(applied)) } answers {
      applied.last().viewPoint?.let { live = it }
    }
    return { live = CameraViewPointState.valueOf(CameraViewPoint(-0.25, 0.75)) }
  }

  private fun releaseAnimator() = CameraViewPointAnimator(
    CameraAnimatorOptions.Builder<CameraViewPointState>(
      targets = arrayOf(CameraViewPointState.valueOf(CameraViewPointFollowsPositionPoint()))
    )
      .startValue(CameraViewPointState.valueOf(CameraViewPoint(1.0, 1.0)))
      .build()
  ) { duration = 100L }

  @Test
  fun cancelingViewPointReleaseSetsFollowsPositionPoint() {
    val applied = mutableListOf<CameraOptions>()
    trackAppliedViewPoint(applied, CameraViewPointState.valueOf(CameraViewPoint(1.0, 1.0)))
    val animator = releaseAnimator()

    cameraAnimationsPluginImpl.registerAnimators(animator)
    animator.start()
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(10))
    animator.cancel()
    shadowOf(getMainLooper()).idle()

    assertTrue(applied.last().viewPoint!!.isCameraViewPointFollowsPositionPoint)
  }

  @Test
  fun endingViewPointReleaseManuallySetsFollowsPositionPoint() {
    val applied = mutableListOf<CameraOptions>()
    trackAppliedViewPoint(applied, CameraViewPointState.valueOf(CameraViewPoint(1.0, 1.0)))
    val animator = releaseAnimator()

    cameraAnimationsPluginImpl.registerAnimators(animator)
    animator.start()
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(10))
    animator.end()
    shadowOf(getMainLooper()).idle()

    assertTrue(applied.last().viewPoint!!.isCameraViewPointFollowsPositionPoint)
  }

  @Test
  fun cancelingViewPointReleaseKeepsViewPointSetByApp() {
    val applied = mutableListOf<CameraOptions>()
    val setViewPointFromApp = trackAppliedViewPoint(applied, CameraViewPointState.valueOf(CameraViewPoint(1.0, 1.0)))
    val animator = releaseAnimator()

    cameraAnimationsPluginImpl.registerAnimators(animator)
    animator.start()
    // the release has applied a frame before the app takes over
    cameraAnimationsPluginImpl.performMapJump(
      CameraOptions.Builder().viewPoint(CameraViewPointState.valueOf(CameraViewPoint(0.9, 0.9))).build()
    )
    setViewPointFromApp()
    animator.cancel()
    shadowOf(getMainLooper()).idle()

    assertTrue(applied.none { it.viewPoint?.isCameraViewPointFollowsPositionPoint == true })
  }

  @Test
  fun endingViewPointReleaseManuallyKeepsViewPointSetByApp() {
    val applied = mutableListOf<CameraOptions>()
    val setViewPointFromApp = trackAppliedViewPoint(applied, CameraViewPointState.valueOf(CameraViewPoint(1.0, 1.0)))
    val animator = releaseAnimator()

    cameraAnimationsPluginImpl.registerAnimators(animator)
    animator.start()
    // the release has applied a frame before the app takes over
    cameraAnimationsPluginImpl.performMapJump(
      CameraOptions.Builder().viewPoint(CameraViewPointState.valueOf(CameraViewPoint(0.9, 0.9))).build()
    )
    setViewPointFromApp()
    animator.end()
    shadowOf(getMainLooper()).idle()

    assertTrue(applied.none { it.viewPoint?.isCameraViewPointFollowsPositionPoint == true })
  }

  private fun pinnedViewPointAnimator() = CameraViewPointAnimator(
    CameraAnimatorOptions.Builder<CameraViewPointState>(
      targets = arrayOf(CameraViewPointState.valueOf(CameraViewPoint(0.5, 0.5)))
    )
      .startValue(CameraViewPointState.valueOf(CameraViewPoint(1.0, 1.0)))
      .build()
  ) { duration = 100L }

  @Test
  fun cancelingViewPointReleaseKeepsFollowsOffWhileAnotherViewPointAnimatorIsLive() {
    val applied = mutableListOf<CameraOptions>()
    trackAppliedViewPoint(applied, CameraViewPointState.valueOf(CameraViewPoint(1.0, 1.0)))
    val release = releaseAnimator()
    val other = pinnedViewPointAnimator()

    cameraAnimationsPluginImpl.registerAnimators(release, other)
    release.start()
    other.start()
    release.cancel()
    shadowOf(getMainLooper()).idle()

    assertTrue(applied.none { it.viewPoint?.isCameraViewPointFollowsPositionPoint == true })
  }

  @Test
  fun endingViewPointReleaseManuallyKeepsFollowsOffWhileAnotherViewPointAnimatorIsLive() {
    val applied = mutableListOf<CameraOptions>()
    trackAppliedViewPoint(applied, CameraViewPointState.valueOf(CameraViewPoint(1.0, 1.0)))
    val release = releaseAnimator()
    val other = pinnedViewPointAnimator()

    cameraAnimationsPluginImpl.registerAnimators(release, other)
    release.start()
    other.start()
    release.end()
    shadowOf(getMainLooper()).idle()

    assertTrue(applied.none { it.viewPoint?.isCameraViewPointFollowsPositionPoint == true })
  }

  @Test
  fun doesNotSkipCameraOptionsWithAnchor() {
    val startCameraOptions = CameraOptions.Builder()
      .center(Point.fromLngLat(50.0, 50.0))
      .pitch(50.0)
      .bearing(50.0)
      .zoom(5.0)
      .anchor(ScreenCoordinate(0.0, 5.0))
      .build()

    val newCameraOptions = CameraOptions.Builder()
      .anchor(ScreenCoordinate(0.0, 5.0))
      .build()

    cameraAnimationsPluginImpl.onCameraMove(startCameraOptions.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(startCameraOptions)

    cameraAnimationsPluginImpl.onCameraMove(startCameraOptions.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(newCameraOptions)

    verify(exactly = 2) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun skipsCameraOptionsWithLowPitch() {
    val startCameraOptionsPitchLow = CameraOptions.Builder()
      .pitch(50.0)
      .build()

    cameraAnimationsPluginImpl.onCameraMove(startCameraOptionsPitchLow.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(startCameraOptionsPitchLow)
    cameraAnimationsPluginImpl.performMapJump(startCameraOptionsPitchLow)
    cameraAnimationsPluginImpl.performMapJump(startCameraOptionsPitchLow)

    verify(exactly = 0) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun doesNotSkipCameraOptionsWithPitch60() {
    val startCameraOptionsPitchHigh = CameraOptions.Builder()
      .pitch(65.0)
      .build()

    cameraAnimationsPluginImpl.onCameraMove(startCameraOptionsPitchHigh.toCameraState())
    cameraAnimationsPluginImpl.performMapJump(startCameraOptionsPitchHigh)
    cameraAnimationsPluginImpl.performMapJump(startCameraOptionsPitchHigh)
    cameraAnimationsPluginImpl.performMapJump(startCameraOptionsPitchHigh)

    verify(exactly = 3) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun listenersAreNotified() {
    val cameraState = CameraOptions.Builder()
      .center(Point.fromLngLat(30.0, 20.0))
      .pitch(50.0)
      .bearing(60.0)
      .zoom(5.0)
      .padding(EdgeInsets(1.0, 2.0, 3.0, 4.0))
      .verticalFov(34.0)
      .build()
      .toCameraState()

    var pitch = 0.0
    cameraAnimationsPluginImpl.addCameraPitchChangeListener { pitch = it }
    var edgeInsets: EdgeInsets? = null
    cameraAnimationsPluginImpl.addCameraPaddingChangeListener { edgeInsets = it }
    var center: Point? = null
    cameraAnimationsPluginImpl.addCameraCenterChangeListener { center = it }
    var bearing = 0.0
    cameraAnimationsPluginImpl.addCameraBearingChangeListener { bearing = it }
    var zoom = 0.0
    cameraAnimationsPluginImpl.addCameraZoomChangeListener { zoom = it }
    var verticalFov = 0.0
    cameraAnimationsPluginImpl.addCameraVerticalFovChangeListener { verticalFov = it }

    cameraAnimationsPluginImpl.onCameraMove(cameraState)

    assertEquals(50.0, pitch, EPS)
    assertEquals(60.0, bearing, EPS)
    assertEquals(5.0, zoom, EPS)
    assertEquals(Point.fromLngLat(30.0, 20.0), center)
    assertEquals(EdgeInsets(1.0, 2.0, 3.0, 4.0), edgeInsets)
    assertEquals(34.0, verticalFov, EPS)
  }

  @Test
  fun useCameraStateValuesIfStartValueIsNotSet() {
    val cachedCameraOptions = CameraOptions.Builder()
      .center(Point.fromLngLat(50.0, 50.0))
      .pitch(50.0)
      .bearing(50.0)
      .zoom(5.0)
      .padding(EdgeInsets(50.0, 50.0, 50.0, 50.0))
      .anchor(ScreenCoordinate(50.0, 50.0))
      .verticalFov(34.0)
      .build()
    cameraAnimationsPluginImpl.onCameraMove(cachedCameraOptions.toCameraState())

    val mapCameraOptions = CameraOptions.Builder()
      .center(Point.fromLngLat(51.0, 51.0))
      .pitch(51.0)
      .bearing(51.0)
      .zoom(5.1)
      .padding(EdgeInsets(51.0, 51.0, 51.0, 51.0))
      .verticalFov(35.0)
      .build()

    every { mapCameraManagerDelegate.cameraState } returns mapCameraOptions.toCameraState()

    val centerAnimator = spyk(
      cameraAnimationsPluginImpl.createCenterAnimator(
        cameraAnimatorOptions(Point.fromLngLat(52.0, 52.0))
      )
    )
    val bearingAnimator = spyk(
      cameraAnimationsPluginImpl.createBearingAnimator(
        cameraAnimatorOptions(60.0)
      )
    )
    val zoomAnimator = spyk(
      cameraAnimationsPluginImpl.createZoomAnimator(
        cameraAnimatorOptions(15.0)
      )
    )
    val pitchAnimator = spyk(
      cameraAnimationsPluginImpl.createPitchAnimator(
        cameraAnimatorOptions(40.0)
      )
    )
    val anchorAnimator = spyk(
      cameraAnimationsPluginImpl.createAnchorAnimator(
        cameraAnimatorOptions(ScreenCoordinate(52.0, 52.0))
      )
    )
    val paddingAnimator = spyk(
      cameraAnimationsPluginImpl.createPaddingAnimator(
        cameraAnimatorOptions(EdgeInsets(52.0, 52.0, 52.0, 52.0))
      )
    )
    cameraAnimationsPluginImpl.registerAnimators(
      centerAnimator, bearingAnimator, zoomAnimator, pitchAnimator, anchorAnimator, paddingAnimator,
    )

    centerAnimator.start()
    bearingAnimator.start()
    zoomAnimator.start()
    pitchAnimator.start()
    anchorAnimator.start()
    paddingAnimator.start()

    verify {
      centerAnimator.setObjectValues(mapCameraOptions.center, Point.fromLngLat(52.0, 52.0))
    }
    verify { bearingAnimator.setObjectValues(mapCameraOptions.bearing, 60.0) }
    verify { zoomAnimator.setObjectValues(mapCameraOptions.zoom, 15.0) }
    verify { pitchAnimator.setObjectValues(mapCameraOptions.pitch, 40.0) }
    verify {
      anchorAnimator.setObjectValues(
        ScreenCoordinate(0.0, 0.0),
        ScreenCoordinate(52.0, 52.0)
      )
    }
    verify {
      paddingAnimator.setObjectValues(
        mapCameraOptions.padding,
        EdgeInsets(52.0, 52.0, 52.0, 52.0),
      )
    }
  }

  @Test
  fun `onAnimationUpdateInternal exits early when animator is canceled`() {
    var cameraPosition = CameraOptions.Builder().build()
    var updateCallCount = 0
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg()
      updateCallCount++
    }

    val targetBearing = 12.0
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(targetBearing) {
        startValue(0.0)
      },
      true
    ) {
      duration = 100L
    }

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()

    // Let a few updates happen
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(10))
    val updatesBeforeCancel = updateCallCount
    assertTrue("Expected at least one update before cancel", updatesBeforeCancel > 0)

    // Cancel the animator
    bearingAnimator.cancel()
    shadowOf(getMainLooper()).idle()

    // Verify no additional setCamera calls happened after cancel
    // (the cancel itself might trigger one final update, but subsequent updates should be ignored)
    val updatesAfterCancel = updateCallCount
    assertEquals(
      "No additional updates should occur after canceled flag is set",
      updatesBeforeCancel,
      updatesAfterCancel
    )
  }

  @Test
  fun `onAnimationUpdateInternal exits early when animator endedNormally`() {
    var cameraPosition = CameraOptions.Builder().build()
    var updateCallCount = 0
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg()
      updateCallCount++
    }

    val targetBearing = 12.0
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(targetBearing) {
        startValue(0.0)
      },
      true
    ) {
      duration = 100L
    }

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()

    // Let a few updates happen
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(10))
    val updatesBeforeEnd = updateCallCount
    assertTrue("Expected at least one update before end", updatesBeforeEnd > 0)

    // End the animator
    bearingAnimator.end()
    shadowOf(getMainLooper()).idle()

    // Verify no additional setCamera calls happened after end
    val updatesAfterEnd = updateCallCount
    assertEquals(
      "No additional updates should occur after endedNormally flag is set",
      updatesBeforeEnd,
      updatesAfterEnd
    )
  }

  @Test
  fun `onAnimationUpdateInternal exits early when both canceled and endedNormally are true`() {
    var cameraPosition = CameraOptions.Builder().build()
    var updateCallCount = 0
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg()
      updateCallCount++
    }

    val targetBearing = 12.0
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(targetBearing) {
        startValue(0.0)
      },
      true
    ) {
      duration = 100L
    }

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()

    // Let a few updates happen
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(10))
    val updatesBeforeEndAndCancel = updateCallCount
    assertTrue("Expected at least one update before end and cancel", updatesBeforeEndAndCancel > 0)

    // End then cancel the animator (both flags will be true)
    bearingAnimator.end()
    bearingAnimator.cancel()
    shadowOf(getMainLooper()).idle()

    // Verify no additional setCamera calls happened after both flags are set
    val updatesAfter = updateCallCount
    assertEquals(
      "No additional updates should occur when both canceled and endedNormally are true",
      updatesBeforeEndAndCancel,
      updatesAfter
    )
  }

  @Test
  fun `onAnimationUpdateInternal processes normally when neither canceled nor endedNormally is true`() {
    var cameraPosition = CameraOptions.Builder().build()
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      cameraPosition = firstArg()
    }

    val targetBearing = 12.0
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(targetBearing) {
        startValue(0.0)
      },
      true
    ) {
      duration = 50L
    }

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()
    shadowOf(getMainLooper()).idle()

    // Animation completed normally, final camera position should be the target
    assertEquals(targetBearing, cameraPosition.bearing)
  }

  @Test
  fun `runningAnimatorsQueue remains empty when animator is canceled before updates`() {
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } just Runs

    val targetBearing = 12.0
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(targetBearing) {
        startValue(0.0)
      },
      true
    ) {
      duration = 100L
    }

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()

    // Cancel immediately before any updates are processed
    bearingAnimator.cancel()
    shadowOf(getMainLooper()).idle()

    // Verify setUserAnimationInProgress was set to true on start, then false on cancel
    // If the queue remained empty during updates, setUserAnimationInProgress(false)
    // should be called when animation finishes
    verifyOrder {
      mapTransformDelegate.setUserAnimationInProgress(true)
      mapTransformDelegate.setUserAnimationInProgress(false)
    }
  }

  @Test
  fun `runningAnimatorsQueue remains empty when animator endedNormally before updates`() {
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } just Runs

    val targetBearing = 12.0
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(targetBearing) {
        startValue(0.0)
      },
      true
    ) {
      duration = 100L
    }

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()

    // End immediately before any updates are processed
    bearingAnimator.end()
    shadowOf(getMainLooper()).idle()

    // Verify setUserAnimationInProgress was set to true on start, then false on end
    // If the queue remained empty during updates, setUserAnimationInProgress(false)
    // should be called when animation finishes
    verifyOrder {
      mapTransformDelegate.setUserAnimationInProgress(true)
      mapTransformDelegate.setUserAnimationInProgress(false)
    }
  }

  @Test
  fun `runningAnimatorsQueue is populated when animator runs normally`() {
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } just Runs

    val targetBearing = 12.0
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(targetBearing) {
        startValue(0.0)
      },
      true
    ) {
      duration = 50L
    }

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()
    shadowOf(getMainLooper()).idle()

    // Verify setUserAnimationInProgress was set to true, then false
    // Multiple setCamera calls indicate the animator was in the queue during updates
    verifyOrder {
      mapTransformDelegate.setUserAnimationInProgress(true)
      mapTransformDelegate.setUserAnimationInProgress(false)
    }
    verify(atLeast = 1) { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) }
  }

  @Test
  fun `runningAnimatorsQueue not populated when canceled animator receives update callbacks`() {
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } just Runs
    every { mapCameraManagerDelegate.cameraState } returns CameraOptions.Builder()
      .bearing(0.0)
      .build()
      .toCameraState()

    val targetBearing = 12.0
    val bearingAnimator = CameraBearingAnimator(
      cameraAnimatorOptions(targetBearing) {
        startValue(0.0)
      },
      true
    ) {
      duration = 100L
    }

    cameraAnimationsPluginImpl.registerAnimators(bearingAnimator)
    shadowOf(getMainLooper()).pause()

    bearingAnimator.start()

    // Let one update happen
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(5))

    // Cancel and continue processing
    bearingAnimator.cancel()
    shadowOf(getMainLooper()).idle()

    // The key test: after cancel, any update callbacks that fire should exit early
    // and not add to queue. We verify this by checking that setUserAnimationInProgress(false)
    // is called after the animation ends (meaning queue is empty)
    verifyOrder {
      mapTransformDelegate.setUserAnimationInProgress(true)
      mapTransformDelegate.setUserAnimationInProgress(false)
    }
    verify(exactly = 1) { mapTransformDelegate.setUserAnimationInProgress(true) }
  }

  class LifecycleListener : CameraAnimationsLifecycleListener {
    var starting = false
    var interrupting = false
    var cancelling = false
    var ending = false

    override fun onAnimatorStarting(
      type: CameraAnimatorType,
      animator: ValueAnimator,
      owner: String?
    ) {
      starting = true
    }

    override fun onAnimatorInterrupting(
      type: CameraAnimatorType,
      runningAnimator: ValueAnimator,
      runningAnimatorOwner: String?,
      newAnimator: ValueAnimator,
      newAnimatorOwner: String?
    ) {
      interrupting = true
    }

    override fun onAnimatorEnding(
      type: CameraAnimatorType,
      animator: ValueAnimator,
      owner: String?
    ) {
      ending = true
    }

    override fun onAnimatorCancelling(
      type: CameraAnimatorType,
      animator: ValueAnimator,
      owner: String?
    ) {
      cancelling = true
    }
  }

  class CameraUpdateAnimatorListener : ValueAnimator.AnimatorUpdateListener {

    var updateCount = 0L

    override fun onAnimationUpdate(animation: ValueAnimator) {
      updateCount += 1
    }
  }

  class CameraAnimatorListener : Animator.AnimatorListener {

    var started = false
    var startedCount = 0
    var ended = false
    var endedCount = 0
    var canceled = false
    var canceledCount = 0

    override fun onAnimationRepeat(animation: Animator) {}

    override fun onAnimationEnd(animation: Animator) {
      endedCount += 1
      ended = true
    }

    override fun onAnimationCancel(animation: Animator) {
      canceledCount += 1
      canceled = true
    }

    override fun onAnimationStart(animation: Animator) {
      startedCount += 1
      started = true
    }
  }

  private fun createBearingAnimator(
    target: Double,
    animatorDelay: Long,
    animatorDuration: Long,
    owner: String? = null
  ) =
    CameraBearingAnimator(
      cameraAnimatorOptions(target) {
        startValue(0.0)
        owner?.let {
          owner(it)
        }
      },
      true
    ) {
      startDelay = animatorDelay
      duration = animatorDuration
    }

  private fun createPitchAnimator(
    target: Double,
    animatorDelay: Long,
    animatorDuration: Long,
    owner: String? = null
  ) =
    CameraPitchAnimator(
      cameraAnimatorOptions(target) {
        startValue(0.0)
        owner?.let {
          owner(it)
        }
      }
    ) {
      startDelay = animatorDelay
      duration = animatorDuration
    }

  companion object {
    private const val DURATION = 3000L
    private const val MAPBOX_THREAD_ONLY = "this must only run on the Mapbox thread"
    const val VALUE = 10.0
    val cameraState: CameraState = CameraState(
      Point.fromLngLat(VALUE, VALUE),
      EdgeInsets(VALUE, VALUE, VALUE, VALUE),
      VALUE,
      VALUE,
      VALUE,
      VALUE
    )

    internal fun CameraOptions.toCameraState(): CameraState {
      return CameraState(
        center ?: cameraState.center,
        padding ?: cameraState.padding,
        zoom ?: cameraState.zoom,
        bearing ?: cameraState.bearing,
        pitch ?: cameraState.pitch,
        verticalFov ?: cameraState.verticalFov,
        positionPoint ?: cameraState.positionPoint,
        viewPoint ?: cameraState.viewPoint
      )
    }

    const val EPS = 0.000001
  }
}

@RunWith(ParameterizedRobolectricTestRunner::class)
class RegisterCameraCenterAnimatorUsingShortestPathTest(
  private val shortestPathEnabled: Boolean,
  private val testStartValue: Point?,
  private val testTargets: Array<Point>,
  private val expectedObjectValues: Array<Point>
) {
  private lateinit var mapCameraManagerDelegate: MapCameraManagerDelegate
  private lateinit var cameraAnimationsPluginImpl: CameraAnimationsPluginImpl

  @Before
  fun setup() {
    val delegateProvider = mockk<MapDelegateProvider>(relaxed = true)
    mapCameraManagerDelegate = mockk(relaxed = true)
    val mapTransformDelegate = mockk<MapTransformDelegate>(relaxed = true)
    mockkObject(CameraTransform)
    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logW(any(), any()) } just Runs
    every { logI(any(), any()) } just Runs
    every { logE(any(), any()) } just Runs
    every { delegateProvider.mapCameraManagerDelegate } returns mapCameraManagerDelegate
    every { delegateProvider.mapTransformDelegate } returns mapTransformDelegate
    val mapThreadDelegate = mockk<MapThreadDelegate>(relaxed = true)
    every { mapThreadDelegate.looper } returns getMainLooper()
    every { mapThreadDelegate.dispatcher } returns Dispatchers.Main
    every { delegateProvider.mapThreadDelegate } returns mapThreadDelegate
    cameraAnimationsPluginImpl = CameraAnimationsPluginImpl().apply {
      onDelegateProvider(delegateProvider)
    }
  }

  @After
  fun cleanUp() {
    unmockkObject(CameraTransform)
    unmockkStatic("com.mapbox.maps.MapboxLogger")
  }

  @Test
  fun testCenterAnimationWithShortestPath() {
    val internalListenerSlot = slot<AnimatorListener>()
    val argValues = mutableListOf<Any?>()
    every { mapCameraManagerDelegate.cameraState } returns CameraState(
      Point.fromLngLat(0.0, 0.0),
      EdgeInsets(0.0, 0.0, 0.0, 0.0),
      0.0,
      0.0,
      0.0
    )
    val cameraCenterAnimator = mockk<CameraCenterAnimator> {
      every { addInternalListener(capture(internalListenerSlot), any()) } just runs
      every { canceled } returns false
      every { skipped } returns true
      every { targets } returns testTargets
      every { startValue } returns testStartValue
      every { useShortestPath } returns shortestPathEnabled
      every { type } returns CameraAnimatorType.CENTER
      every { setObjectValues(*varargAllNullable { argValues.add(it); true }) } just runs
      every { isRunning } returns false
      every { addInternalUpdateListener(any()) } just runs
      every { updateObjectValues(any()) } answers {
        argValues.addAll(expectedObjectValues)
      }
    }
    cameraAnimationsPluginImpl.registerAnimators(cameraCenterAnimator)

    internalListenerSlot.captured.onAnimationStart(cameraCenterAnimator)

    assertEquals(/* expected = */ expectedObjectValues.size, /* actual = */ argValues.size)
    expectedObjectValues.forEachIndexed { index, point ->
      assertEquals(
        /* expected = */ point.longitude(),
        /* actual = */ (argValues[index] as Point).longitude(),
        /* delta = */ EPS
      )
      assertEquals(
        /* expected = */ point.latitude(),
        /* actual = */ (argValues[index] as Point).latitude(),
        /* delta = */ EPS
      )
    }
  }

  private companion object {
    @JvmStatic
    @ParameterizedRobolectricTestRunner.Parameters(name = "shortest path enabled: {0}, startPoint: {1}, original targets: {2}, expected targets: {3}")
    fun data() = listOf(
      arrayOf(
        true,
        (-170.0).toTestPoint(),
        arrayOf(170.0.toTestPoint(), (-90.0).toTestPoint()),
        arrayOf((-170.0).toTestPoint(), (-190.0).toTestPoint(), (-90.0).toTestPoint())
      ),
      arrayOf(
        false,
        (-170.0).toTestPoint(),
        arrayOf(170.0.toTestPoint(), (-90.0).toTestPoint()),
        arrayOf((-170.0).toTestPoint(), (170.0).toTestPoint(), (-90.0).toTestPoint())
      ),
      arrayOf(
        true,
        (-170.0).toTestPoint(),
        arrayOf(170.0.toTestPoint()),
        arrayOf(190.0.toTestPoint(), 170.0.toTestPoint())
      ),
      arrayOf(
        true,
        null,
        arrayOf(170.0.toTestPoint()),
        arrayOf(0.0.toTestPoint(), 170.0.toTestPoint())
      ),
      arrayOf(
        true,
        null,
        arrayOf(170.0.toTestPoint(), (-90.0).toTestPoint()),
        arrayOf(0.0.toTestPoint(), (-190.0).toTestPoint(), (-90.0).toTestPoint())
      ),
    )

    private fun Double.toTestPoint(): Point {
      return Point.fromLngLat(this, 0.0)
    }

    private const val EPS = 0.000001
  }
}