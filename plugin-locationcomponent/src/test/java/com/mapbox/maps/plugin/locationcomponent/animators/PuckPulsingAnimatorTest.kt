package com.mapbox.maps.plugin.locationcomponent.animators

import android.animation.ValueAnimator
import android.os.Looper
import com.mapbox.common.MainMapboxThreadProvider
import com.mapbox.common.mapboxThreadProvider
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.threading.AnimationThreadController
import io.mockk.*
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.LooperMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(MapboxExperimental::class)
@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
class PuckPulsingAnimatorTest {

  private lateinit var pulsingAnimator: PuckPulsingAnimator
  private val mapThreadDelegate = FakeMapThreadDelegate()

  @Before
  fun setUp() {
    val animator = PuckPulsingAnimator(mapThreadDelegate = mapThreadDelegate)
    pulsingAnimator = spyk(animator)
  }

  @Test
  fun repeatedStartsDoNotAccumulateRepeatListeners() {
    every { pulsingAnimator.animate(any(), any()) } just Runs
    val listenerCount = pulsingAnimator.listeners?.size ?: 0
    repeat(5) { pulsingAnimator.animateInfinite() }
    Assert.assertEquals(listenerCount, pulsingAnimator.listeners?.size ?: 0)
  }

  @Test
  @OptIn(com.mapbox.annotation.MapboxExperimental::class)
  fun animateInfiniteRestartsAfterPendingCancel() {
    var running = true
    every { pulsingAnimator.isRunning } answers { running }
    every { pulsingAnimator.cancel() } answers { running = false }
    every { pulsingAnimator.animate(any(), any()) } just Runs
    // jumpToAnimatorThreadIfNeeded is inline and can't be mocked, so post to a real background
    // animation thread. useBackgroundThread only starts it when the Mapbox thread is main.
    mapboxThreadProvider = MainMapboxThreadProvider()
    AnimationThreadController.useBackgroundThread()
    try {
      // Both calls are posted to the background thread, the cancel first.
      pulsingAnimator.cancelRunning()
      pulsingAnimator.animateInfinite()
      val done = CountDownLatch(1)
      AnimationThreadController.jumpToAnimatorThreadIfNeeded { done.countDown() }
      Assert.assertTrue(done.await(5, TimeUnit.SECONDS))
    } finally {
      AnimationThreadController.useMainThread()
    }

    verify(exactly = 1) { pulsingAnimator.animate(0.0, any()) }
  }

  @Test
  fun creation() {
    Assert.assertEquals(PuckPulsingAnimator.PULSING_DEFAULT_DURATION, pulsingAnimator.duration)
    Assert.assertEquals(ValueAnimator.RESTART, pulsingAnimator.repeatMode)
  }

  @Test
  fun animatePredefined() {
    Shadows.shadowOf(Looper.getMainLooper()).pause()
    pulsingAnimator.animate(0.0, 10.0)
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    verify(exactly = 0) { pulsingAnimator.cancel() }
    verify(exactly = 1) { pulsingAnimator.start() }
  }

  @Test
  fun animateInfinite() {
    every { pulsingAnimator.animate(any(), any()) } just Runs
    pulsingAnimator.animateInfinite()
    verify(exactly = 1) { pulsingAnimator.animate(0.0, any()) }
  }

  @Test
  fun cancelRunningWhenNotRunning() {
    Shadows.shadowOf(Looper.getMainLooper()).pause()
    pulsingAnimator.cancelRunning()
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    verify(exactly = 0) { pulsingAnimator.cancel() }
  }

  @Test
  fun cancelRunningWhenRunning() {
    Shadows.shadowOf(Looper.getMainLooper()).pause()
    pulsingAnimator.animate(0.0, 10.0)
    pulsingAnimator.cancelRunning()
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    verify(exactly = 1) { pulsingAnimator.cancel() }
  }

  @Test
  fun updateOptions() {
    Shadows.shadowOf(Looper.getMainLooper()).pause()
    pulsingAnimator.updateOptions {
      duration = 2000
    }
    pulsingAnimator.animate(0.0, 10.0)
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    verify { pulsingAnimator.start() }
    Assert.assertEquals(2000, pulsingAnimator.duration)
  }
}