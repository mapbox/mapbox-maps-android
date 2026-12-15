package com.mapbox.maps.plugin.animation

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import com.mapbox.common.Cancelable
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.CameraState
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapThreadChecker
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.exception.WorkerThreadException
import com.mapbox.maps.logE
import com.mapbox.maps.logI
import com.mapbox.maps.logW
import com.mapbox.maps.plugin.animation.CameraAnimatorOptions.Companion.cameraAnimatorOptions
import com.mapbox.maps.plugin.animation.MapAnimationOptions.Companion.mapAnimationOptions
import com.mapbox.maps.plugin.animation.animator.CameraPitchAnimator
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkConstructor
import io.mockk.unmockkStatic
import kotlinx.coroutines.MainCoroutineDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.LooperMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

/**
 * Camera animations with a Mapbox thread that isn't the main thread, as with `OneMapboxThreadProvider`.
 * The gestures plugin relies on these orderings when it calls the camera plugin from the Mapbox thread.
 */
@OptIn(MapboxExperimental::class)
@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
class CameraAnimationsMapboxThreadTest {

  private val mapboxThread = HandlerThread("TestMapboxThread").apply { start() }
  private val mapboxHandler = Handler(mapboxThread.looper)
  private lateinit var plugin: CameraAnimationsPluginImpl
  private var cameraState = CameraState(
    Point.fromLngLat(0.0, 0.0),
    EdgeInsets(0.0, 0.0, 0.0, 0.0),
    3.0,
    0.0,
    0.0
  )
  private val setCameraThreads = mutableListOf<Thread>()

  @Before
  fun setUp() {
    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logW(any(), any()) } just Runs
    every { logI(any(), any()) } just Runs
    every { logE(any(), any()) } just Runs
    // The real checker only throws in a debug app build, so make it check the thread here.
    mockkConstructor(MapThreadChecker::class)
    every { anyConstructed<MapThreadChecker>().throwIfNotMainThread() } answers {
      if (Thread.currentThread() != mapboxThread) throw WorkerThreadException()
    }
    val mapCameraManagerDelegate = mockk<MapCameraManagerDelegate>(relaxed = true)
    every { mapCameraManagerDelegate.cameraState } answers { cameraState }
    every { mapCameraManagerDelegate.setCamera(any<CameraOptions>()) } answers {
      synchronized(setCameraThreads) { setCameraThreads.add(Thread.currentThread()) }
      cameraState = cameraState.with(firstArg())
      plugin.onCameraMove(cameraState)
    }
    val mapThreadDelegate = mockk<MapThreadDelegate>(relaxed = true)
    every { mapThreadDelegate.looper } returns mapboxThread.looper
    every { mapThreadDelegate.dispatcher } returns HandlerDispatcher(mapboxHandler)
    val delegateProvider = mockk<MapDelegateProvider>(relaxed = true)
    every { delegateProvider.mapCameraManagerDelegate } returns mapCameraManagerDelegate
    every { delegateProvider.mapTransformDelegate } returns mockk(relaxed = true)
    every { delegateProvider.mapThreadDelegate } returns mapThreadDelegate
    plugin = CameraAnimationsPluginImpl().apply { onDelegateProvider(delegateProvider) }
  }

  @After
  fun tearDown() {
    mapboxThread.quitSafely()
    unmockkConstructor(MapThreadChecker::class)
    unmockkStatic("com.mapbox.maps.MapboxLogger")
  }

  @Test
  fun `zero duration easeTo applies the camera before it returns`() {
    val events = mutableListOf<String>()
    val endedOn = CountDownLatch(1)
    var endThread: Thread? = null

    onMapboxThread {
      plugin.easeTo(
        CameraOptions.Builder().pitch(TARGET_PITCH).build(),
        mapAnimationOptions { duration(0) },
        object : AnimatorListenerAdapter() {
          override fun onAnimationStart(animation: Animator) {
            events.add("start")
          }

          override fun onAnimationEnd(animation: Animator) {
            endThread = Thread.currentThread()
            endedOn.countDown()
          }
        }
      )
      events.add("returned")
      assertEquals(TARGET_PITCH, cameraState.pitch, EPS)
    }

    assertEquals(listOf("start", "returned"), events)
    assertEquals(setOf(mapboxThread), synchronized(setCameraThreads) { setCameraThreads.toSet() })
    // The set itself ends on a later frame.
    assertTrue(endedOn.await(5, TimeUnit.SECONDS))
    assertEquals(mapboxThread, endThread)
  }

  @Test
  fun `easeTo notifies start before it returns`() {
    val events = mutableListOf<String>()
    var cancelable: Cancelable? = null

    onMapboxThread {
      cancelable = plugin.easeTo(
        CameraOptions.Builder().pitch(TARGET_PITCH).build(),
        mapAnimationOptions { duration(DURATION) },
        object : AnimatorListenerAdapter() {
          override fun onAnimationStart(animation: Animator) {
            events.add("start")
          }
        }
      )
      events.add("returned")
    }
    onMapboxThread { cancelable?.cancel() }

    assertEquals(listOf("start", "returned"), events)
  }

  @Test
  fun `a registered animator updates the camera before start returns`() {
    val animator = CameraPitchAnimator(cameraAnimatorOptions(TARGET_PITCH) { startValue(0.0) }) {
      duration = 0
    }

    onMapboxThread {
      plugin.registerAnimators(animator)
      animator.start()
      assertEquals(TARGET_PITCH, cameraState.pitch, EPS)
    }

    assertEquals(setOf(mapboxThread), synchronized(setCameraThreads) { setCameraThreads.toSet() })
  }

  @Test
  fun `easeTo from another thread throws without cancelling the running animation`() {
    var cancelled = false
    var running: Cancelable? = null
    onMapboxThread {
      running = plugin.easeTo(
        CameraOptions.Builder().pitch(TARGET_PITCH).build(),
        mapAnimationOptions { duration(DURATION) },
        object : AnimatorListenerAdapter() {
          override fun onAnimationCancel(animation: Animator) {
            cancelled = true
          }
        }
      )
    }

    val error = runCatching {
      plugin.easeTo(CameraOptions.Builder().bearing(TARGET_PITCH).build())
    }.exceptionOrNull()

    assertTrue(error is WorkerThreadException)
    onMapboxThread {
      assertFalse(cancelled)
      running?.cancel()
    }
  }

  @Test
  fun `camera calls from another thread throw`() {
    val registered = CameraPitchAnimator(cameraAnimatorOptions(TARGET_PITCH) { startValue(0.0) }) {
      duration = DURATION
    }
    var running: Cancelable? = null
    var cancelled = false
    onMapboxThread {
      plugin.registerAnimators(registered)
      running = plugin.easeTo(
        CameraOptions.Builder().bearing(TARGET_PITCH).build(),
        mapAnimationOptions { duration(DURATION) },
        object : AnimatorListenerAdapter() {
          override fun onAnimationCancel(animation: Animator) {
            cancelled = true
          }
        }
      )
    }
    val unregistered = CameraPitchAnimator(cameraAnimatorOptions(TARGET_PITCH) { startValue(0.0) })

    assertThrowsWorkerThreadException { plugin.registerAnimators(unregistered) }
    assertThrowsWorkerThreadException { registered.start() }
    assertThrowsWorkerThreadException { running?.cancel() }

    onMapboxThread {
      assertFalse(cancelled)
      running?.cancel()
      plugin.unregisterAnimators(registered)
    }
  }

  private fun assertThrowsWorkerThreadException(block: () -> Unit) {
    val error = runCatching(block).exceptionOrNull()
    assertTrue("Expected WorkerThreadException but got $error", error is WorkerThreadException)
  }

  private fun CameraState.with(options: CameraOptions) = CameraState(
    options.center ?: center,
    options.padding ?: padding,
    options.zoom ?: zoom,
    options.bearing ?: bearing,
    options.pitch ?: pitch
  )

  /** Calls [block] on the Mapbox thread, waits for it and rethrows what it threw. */
  private fun onMapboxThread(block: () -> Unit) {
    var error: Throwable? = null
    val called = CountDownLatch(1)
    mapboxHandler.post {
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

  /** Dispatches to [handler]; its [immediate] runs inline when already on the handler's thread. */
  private class HandlerDispatcher(
    private val handler: Handler,
    private val inlineOnLooper: Boolean = false
  ) : MainCoroutineDispatcher() {
    override val immediate: MainCoroutineDispatcher
      get() = if (inlineOnLooper) this else HandlerDispatcher(handler, inlineOnLooper = true)

    override fun isDispatchNeeded(context: CoroutineContext): Boolean =
      !inlineOnLooper || Looper.myLooper() != handler.looper

    override fun dispatch(context: CoroutineContext, block: Runnable) {
      handler.post(block)
    }
  }

  private companion object {
    const val TARGET_PITCH = 10.0
    const val DURATION = 1000L
    const val EPS = 0.000001
  }
}