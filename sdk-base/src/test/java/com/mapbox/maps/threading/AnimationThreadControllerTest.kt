package com.mapbox.maps.threading

import android.os.Handler
import android.os.HandlerThread
import com.mapbox.common.MainMapboxThreadProvider
import com.mapbox.common.MapboxThread
import com.mapbox.common.MapboxThreadProvider
import com.mapbox.common.mapboxThreadProvider
import com.mapbox.maps.MapboxExperimental
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(MapboxExperimental::class, com.mapbox.annotation.MapboxExperimental::class)
@RunWith(RobolectricTestRunner::class)
class AnimationThreadControllerTest {

  private var nonMainMapboxThread: HandlerThread? = null

  @After
  fun tearDown() {
    AnimationThreadController.useMainThread()
    nonMainMapboxThread?.quitSafely()
  }

  @Test
  fun `useBackgroundThread starts the background animation thread when the Mapbox thread is main`() {
    mapboxThreadProvider = MainMapboxThreadProvider()

    AnimationThreadController.useBackgroundThread()

    assertTrue(AnimationThreadController.usingBackgroundThread)
  }

  @Test
  fun `useBackgroundThread is ignored when the Mapbox thread is not main`() {
    val thread = HandlerThread("TestMapboxThread").apply { start() }
    nonMainMapboxThread = thread
    val mapboxThread = mockk<MapboxThread> {
      every { handler } returns Handler(thread.looper)
    }
    mapboxThreadProvider = mockk<MapboxThreadProvider> {
      every { getOrCreate() } returns mapboxThread
    }

    AnimationThreadController.useBackgroundThread()

    assertFalse(AnimationThreadController.usingBackgroundThread)
    assertNull(AnimationThreadController.backgroundAnimationThread)
  }
}