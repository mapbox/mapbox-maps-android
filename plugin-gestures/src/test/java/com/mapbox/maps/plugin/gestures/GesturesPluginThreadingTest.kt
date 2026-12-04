package com.mapbox.maps.plugin.gestures

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.InputDevice
import android.view.MotionEvent
import com.mapbox.android.gestures.AndroidGesturesManager
import com.mapbox.android.gestures.StandardGestureDetector
import com.mapbox.common.Cancelable
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.CameraState
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapCenterAltitudeMode
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.logE
import com.mapbox.maps.logW
import com.mapbox.maps.plugin.Plugin
import com.mapbox.maps.plugin.animation.CameraAnimationsPlugin
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import com.mapbox.maps.plugin.delegates.MapPluginProviderDelegate
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import com.mapbox.maps.plugin.gestures.generated.GesturesAttributeParser
import com.mapbox.maps.plugin.gestures.generated.GesturesSettings
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.android.asCoroutineDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * Touch events reach the plugin on the main thread. With a Mapbox thread other than main the
 * plugin hands a copy of each event to the Mapbox thread, where the gesture detectors run.
 */
@OptIn(MapboxExperimental::class)
@RunWith(RobolectricTestRunner::class)
class GesturesPluginThreadingTest {

  private val mapboxThread = HandlerThread("mapbox").apply { start() }
  private val context: Context = mockk(relaxed = true)
  private val attrs: AttributeSet = mockk(relaxUnitFun = true)
  private val gesturesManager: AndroidGesturesManager = mockk(relaxed = true)
  private val standardGestureDetector: StandardGestureDetector = mockk(relaxed = true)
  private val cameraAnimationsPlugin: CameraAnimationsPlugin = mockk(relaxed = true)
  private val mapCameraManagerDelegate: MapCameraManagerDelegate = mockk(relaxed = true)
  private lateinit var plugin: GesturesPluginImpl

  @Before
  fun setUp() {
    mockkObject(GesturesAttributeParser)
    every { GesturesAttributeParser.parseGesturesSettings(context, attrs) } returns
      GesturesSettings { }
    every { gesturesManager.standardGestureDetector } returns standardGestureDetector
    every { standardGestureDetector.isEnabled } returns true
    every { mapCameraManagerDelegate.getCenterAltitudeMode() } returns MapCenterAltitudeMode.TERRAIN
    every { mapCameraManagerDelegate.cameraState } returns CameraState(
      Point.fromLngLat(0.0, 0.0),
      EdgeInsets(0.0, 0.0, 0.0, 0.0),
      ZOOM,
      0.0,
      0.0
    )
  }

  @After
  fun tearDown() {
    unmockkObject(GesturesAttributeParser)
    mapboxThread.quitSafely()
  }

  @Test
  fun touchEventIsHandledOnMapboxThread() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    val threads = mutableListOf<Thread>()
    every { gesturesManager.onTouchEvent(any()) } answers {
      threads.add(Thread.currentThread())
      true
    }

    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN))
    shadowOf(mapboxThread.looper).idle()

    assertEquals(listOf(mapboxThread), threads)
  }

  @Test
  fun downHandledByDetectorsButNotPredictedIsCancelled() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    every { standardGestureDetector.isEnabled } returns false
    val actions = recordActions(handled = true)

    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN))
    shadowOf(mapboxThread.looper).idle()

    assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL), actions)
  }

  @Test
  fun downHandledAsPredictedIsNotCancelled() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    val actions = recordActions(handled = true)

    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN))
    shadowOf(mapboxThread.looper).idle()

    assertEquals(listOf(MotionEvent.ACTION_DOWN), actions)
  }

  @Test
  fun restOfGestureNotHandledByDetectorsButPredictedIsIgnored() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    val actions = recordActions(handled = false)

    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN))
    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_MOVE))
    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_UP))
    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN))
    shadowOf(mapboxThread.looper).idle()

    assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_DOWN), actions)
  }

  @Test
  fun eachMismatchDirectionIsLoggedOnce() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    mockkStatic("com.mapbox.maps.MapboxLogger")
    try {
      every { logW(any(), any()) } just Runs
      // Handled by the detectors, not predicted.
      every { standardGestureDetector.isEnabled } returns false
      recordActions(handled = true)
      repeat(2) { plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN)) }
      shadowOf(mapboxThread.looper).idle()
      // Predicted, not handled by the detectors.
      every { standardGestureDetector.isEnabled } returns true
      recordActions(handled = false)
      repeat(2) { plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN)) }
      shadowOf(mapboxThread.looper).idle()

      verify(exactly = 1) { logW("Gestures", match { it.startsWith("The gesture detectors handled") }) }
      verify(exactly = 1) { logW("Gestures", match { it.startsWith("The gesture detectors didn't handle") }) }
    } finally {
      unmockkStatic("com.mapbox.maps.MapboxLogger")
    }
  }

  @Test
  fun restOfGestureHandledAsPredictedReachesDetectors() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    val actions = recordActions(handled = true)

    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN))
    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_MOVE))
    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_UP))
    shadowOf(mapboxThread.looper).idle()

    assertEquals(
      listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP),
      actions
    )
  }

  @Test
  fun eventRecycledByCallerIsStillReadOnMapboxThread() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    val received = mutableListOf<MotionEvent>()
    val seen = mutableListOf<Triple<Float, Float, Int>>()
    every { gesturesManager.onTouchEvent(any()) } answers {
      val event = firstArg<MotionEvent>()
      received.add(event)
      seen.add(Triple(event.x, event.y, event.actionMasked))
      true
    }
    val event = touchEvent(MotionEvent.ACTION_DOWN, x = 12f, y = 34f)

    plugin.onTouchEvent(event)
    event.recycle()
    shadowOf(mapboxThread.looper).idle()

    assertNotSame(event, received.single())
    assertEquals(Triple(12f, 34f, MotionEvent.ACTION_DOWN), seen.single())
  }

  @Test
  fun downIsPredictedHandledWhenStandardDetectorEnabled() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))

    assertTrue(plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN)))
  }

  @Test
  fun downIsPredictedNotHandledWhenStandardDetectorDisabled() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    every { standardGestureDetector.isEnabled } returns false

    assertFalse(plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN)))
  }

  @Test
  fun defaultProviderHandlesInline() {
    createPlugin(mapThreadDelegateOn(Looper.getMainLooper()))
    val received = mutableListOf<MotionEvent>()
    every { gesturesManager.onTouchEvent(any()) } answers {
      received.add(firstArg())
      false
    }
    val event = touchEvent(MotionEvent.ACTION_DOWN)

    val result = plugin.onTouchEvent(event)

    assertSame(event, received.single())
    assertFalse(result)
  }

  @Test
  fun predictionMatchesTheDetectorsOnDown() {
    val realPlugin = pluginWithRealDetectors(AndroidGesturesManager(RuntimeEnvironment.getApplication()))

    val handled = realPlugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN))

    assertTrue(handled)
    assertEquals(handled, realPlugin.predictHandled())
  }

  @Test
  fun doubleTapIsHandledByScaleDetectorButNotPredictedWhenStandardDetectorDisabled() {
    val manager = AndroidGesturesManager(RuntimeEnvironment.getApplication())
    val realPlugin = pluginWithRealDetectors(manager)
    manager.standardGestureDetector.isEnabled = false
    val start = SystemClock.uptimeMillis()

    val firstDown = realPlugin.onTouchEvent(tapEvent(MotionEvent.ACTION_DOWN, start, start))
    realPlugin.onTouchEvent(tapEvent(MotionEvent.ACTION_UP, start, start + 50))
    val secondDown = realPlugin.onTouchEvent(tapEvent(MotionEvent.ACTION_DOWN, start + 150, start + 150))

    assertFalse(firstDown)
    assertTrue(secondDown)
    assertFalse(realPlugin.predictHandled())
  }

  @Test
  fun scheduledAnimatorTimeoutRunsOnMapboxThread() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    val threads = mutableListOf<Thread>()
    every { cameraAnimationsPlugin.unregisterAnimators(*anyVararg()) } answers {
      threads.add(Thread.currentThread())
    }

    onMapboxThread { plugin.handleZoomAnimation(true, ScreenCoordinate(0.0, 0.0), false) }
    threads.clear()
    shadowOf(mapboxThread.looper).idleFor(Duration.ofMillis(SCHEDULED_ANIMATION_TIMEOUT))

    assertEquals(setOf(mapboxThread), threads.toSet())
  }

  @Test
  fun doubleTapIsDetectedOnMapboxThread() {
    val app = RuntimeEnvironment.getApplication()
    val threads = mutableListOf<Thread>()
    every { cameraAnimationsPlugin.createZoomAnimator(any(), any()) } answers {
      threads.add(Thread.currentThread())
      mockk(relaxed = true)
    }
    plugin = GesturesPluginImpl(app, 1f)
    onMapboxThread {
      plugin.onDelegateProvider(delegateProviderWith(mapThreadDelegateOn(mapboxThread.looper)))
      plugin.bind(app, null, 1f)
      plugin.initialize()
    }
    val start = SystemClock.uptimeMillis()

    plugin.onTouchEvent(tapEvent(MotionEvent.ACTION_DOWN, start, start))
    plugin.onTouchEvent(tapEvent(MotionEvent.ACTION_UP, start, start + 50))
    plugin.onTouchEvent(tapEvent(MotionEvent.ACTION_DOWN, start + 150, start + 150))
    plugin.onTouchEvent(tapEvent(MotionEvent.ACTION_UP, start + 150, start + 200))
    shadowOf(mapboxThread.looper).idle()

    assertEquals(listOf(mapboxThread), threads)
  }

  @Test
  fun defaultManagerCreatedOffMapboxThreadLogsWarning() {
    mockkStatic("com.mapbox.maps.MapboxLogger")
    try {
      every { logW(any(), any()) } just Runs
      val app = RuntimeEnvironment.getApplication()
      plugin = GesturesPluginImpl(app, 1f)
      plugin.onDelegateProvider(delegateProviderWith(mapThreadDelegateOn(mapboxThread.looper)))

      plugin.bind(app, null, 1f)

      verify(exactly = 1) { logW("Gestures", any()) }
    } finally {
      unmockkStatic("com.mapbox.maps.MapboxLogger")
    }
  }

  @Test
  fun queuedTouchAfterCleanupIsDropped() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    // Robolectric runs background loopers freely; hold the touch in the queue until after cleanup.
    shadowOf(mapboxThread.looper).pause()

    plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN))
    plugin.cleanup()
    shadowOf(mapboxThread.looper).unPause()
    shadowOf(mapboxThread.looper).idle()

    verify(exactly = 0) { gesturesManager.onTouchEvent(any()) }
  }

  @Test
  fun queuedEventsDroppedAfterCleanupLogNothing() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    mockkStatic("com.mapbox.maps.MapboxLogger")
    try {
      every { logE(any(), any()) } just Runs
      shadowOf(mapboxThread.looper).pause()

      plugin.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN))
      plugin.onGenericMotionEvent(scrollEvent(x = 0f, y = 0f, vScroll = 1f))
      plugin.cleanup()
      shadowOf(mapboxThread.looper).unPause()
      shadowOf(mapboxThread.looper).idle()

      verify(exactly = 0) { logE(any(), any()) }
    } finally {
      unmockkStatic("com.mapbox.maps.MapboxLogger")
    }
  }

  @Test
  fun scrollZoomUsesTheEventSnapshot() {
    createPlugin(mapThreadDelegateOn(mapboxThread.looper))
    every { cameraAnimationsPlugin.calculateScaleBy(1.0, ZOOM) } returns SCROLLED_ZOOM
    val cameraOptions = slot<CameraOptions>()
    every { cameraAnimationsPlugin.easeTo(capture(cameraOptions), any(), any()) } returns
      mockk(relaxed = true)
    val event = scrollEvent(x = 56f, y = 78f, vScroll = 1f)

    val result = plugin.onGenericMotionEvent(event)
    event.recycle()
    shadowOf(mapboxThread.looper).idle()

    assertTrue(result)
    assertEquals(SCROLLED_ZOOM, cameraOptions.captured.zoom!!, 0.0)
    assertEquals(ScreenCoordinate(56.0, 78.0), cameraOptions.captured.anchor)
  }

  private fun createPlugin(mapThreadDelegate: MapThreadDelegate) {
    plugin = GesturesPluginImpl(context, attrs, mockk<MapboxStyleManager>(relaxed = true))
    plugin.onDelegateProvider(delegateProviderWith(mapThreadDelegate))
    plugin.bind(context, gesturesManager, attrs, 1f)
    plugin.initialize()
  }

  private fun delegateProviderWith(mapThreadDelegate: MapThreadDelegate): MapDelegateProvider {
    val pluginProvider = mockk<MapPluginProviderDelegate>(relaxed = true) {
      every { getPlugin<CameraAnimationsPlugin>(Plugin.MAPBOX_CAMERA_PLUGIN_ID) } returns
        cameraAnimationsPlugin
    }
    return mockk(relaxed = true) {
      every { this@mockk.mapThreadDelegate } returns mapThreadDelegate
      every { mapCameraManagerDelegate } returns this@GesturesPluginThreadingTest.mapCameraManagerDelegate
      every { mapPluginProviderDelegate } returns pluginProvider
      every { whenStyleReady(any()) } returns mockk<Cancelable>(relaxed = true)
    }
  }

  /** Records the actions the gestures manager receives; it answers [handled] for each. */
  private fun recordActions(handled: Boolean): List<Int> {
    val actions = mutableListOf<Int>()
    every { gesturesManager.onTouchEvent(any()) } answers {
      actions.add(firstArg<MotionEvent>().actionMasked)
      handled
    }
    return actions
  }

  private fun onMapboxThread(block: () -> Unit) {
    Handler(mapboxThread.looper).post(block)
    shadowOf(mapboxThread.looper).idle()
  }

  /** A plugin on the default provider, whose gestures manager runs real detectors. */
  private fun pluginWithRealDetectors(manager: AndroidGesturesManager): GesturesPluginImpl {
    val app = RuntimeEnvironment.getApplication()
    return GesturesPluginImpl(app, 1f).apply {
      onDelegateProvider(delegateProviderWith(mapThreadDelegateOn(Looper.getMainLooper())))
      bind(app, manager, null, 1f)
      initialize()
    }
  }

  private fun tapEvent(action: Int, downTime: Long, eventTime: Long): MotionEvent =
    MotionEvent.obtain(downTime, eventTime, action, 10f, 10f, 0)

  private fun touchEvent(action: Int, x: Float = 0f, y: Float = 0f): MotionEvent {
    val now = SystemClock.uptimeMillis()
    return MotionEvent.obtain(now, now, action, x, y, 0)
  }

  private fun scrollEvent(x: Float, y: Float, vScroll: Float): MotionEvent {
    val properties = MotionEvent.PointerProperties().apply {
      id = 0
      toolType = MotionEvent.TOOL_TYPE_MOUSE
    }
    val coords = MotionEvent.PointerCoords().apply {
      this.x = x
      this.y = y
      setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll)
    }
    val now = SystemClock.uptimeMillis()
    return MotionEvent.obtain(
      now, now, MotionEvent.ACTION_SCROLL, 1, arrayOf(properties), arrayOf(coords),
      0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0
    )
  }

  private companion object {
    const val ZOOM = 10.0
    const val SCROLLED_ZOOM = 11.0
  }
}

/** A Mapbox thread running on [looper], as `MapboxThread` provides it. */
@OptIn(MapboxExperimental::class)
internal fun mapThreadDelegateOn(looper: Looper): MapThreadDelegate {
  val dispatcher = Handler(looper).asCoroutineDispatcher()
  return mockk(relaxed = true) {
    every { this@mockk.looper } returns looper
    every { this@mockk.dispatcher } returns dispatcher
  }
}