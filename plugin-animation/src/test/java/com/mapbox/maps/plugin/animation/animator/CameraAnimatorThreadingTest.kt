package com.mapbox.maps.plugin.animation.animator

import com.mapbox.common.MainMapboxThreadProvider
import com.mapbox.common.mapboxThreadProvider
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.plugin.animation.CameraAnimatorOptions.Companion.cameraAnimatorOptions
import com.mapbox.maps.threading.AnimationThreadController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Guards the threading contract of [CameraAnimator.setObjectValues]: writes must go through
 * [AnimationThreadController.jumpToAnimatorThreadIfNeeded] so they never race with the animator
 * thread. The device test `CameraAnimatorThreadRaceTest` covers the race itself; this one runs in CI.
 */
@OptIn(MapboxExperimental::class, com.mapbox.annotation.MapboxExperimental::class)
@RunWith(RobolectricTestRunner::class)
class CameraAnimatorThreadingTest {

  @After
  fun tearDown() {
    AnimationThreadController.useMainThread()
  }

  @Test
  fun `setObjectValues posts the write to the background animator thread`() {
    // useBackgroundThread only starts the thread when the Mapbox thread is main.
    mapboxThreadProvider = MainMapboxThreadProvider()
    AnimationThreadController.useBackgroundThread()
    val animator = CameraZoomAnimator(cameraAnimatorOptions(SEED))
    val release = CountDownLatch(1)
    // Keep the animator thread busy so the write stays queued behind this block.
    AnimationThreadController.jumpToAnimatorThreadIfNeeded { release.await() }

    animator.setObjectValues(START, TARGET)

    assertEquals("values must not change before the posted write runs", SEED, animator.endValue(), 0.0)

    release.countDown()
    awaitAnimatorThread()

    assertEquals("posted write must install the new values", TARGET, animator.endValue(), 0.0)
  }

  @Test
  fun `setObjectValues is synchronous when animators run on the Mapbox thread`() {
    val animator = CameraZoomAnimator(cameraAnimatorOptions(SEED))

    animator.setObjectValues(START, TARGET)

    assertEquals(TARGET, animator.endValue(), 0.0)
  }

  /** Waits until everything posted to the animator thread so far has run. */
  private fun awaitAnimatorThread() {
    val drained = CountDownLatch(1)
    AnimationThreadController.jumpToAnimatorThreadIfNeeded { drained.countDown() }
    assertTrue("animator thread did not drain", drained.await(5, TimeUnit.SECONDS))
  }

  /** Evaluates the animator at the end of its range, which reads the real keyframes. */
  private fun CameraZoomAnimator.endValue(): Double {
    setCurrentFraction(1f)
    return animatedValue as Double
  }

  private companion object {
    const val SEED = 5.0
    const val START = 1.0
    const val TARGET = 9.0
  }
}