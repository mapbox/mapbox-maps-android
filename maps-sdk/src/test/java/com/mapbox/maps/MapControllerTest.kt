package com.mapbox.maps

import android.content.Context
import android.graphics.Bitmap
import android.view.MotionEvent
import com.mapbox.common.Cancelable
import com.mapbox.maps.plugin.DisabledPlugin
import com.mapbox.maps.plugin.MapPlugin
import com.mapbox.maps.plugin.MapPluginRegistry
import com.mapbox.maps.plugin.Plugin
import com.mapbox.maps.plugin.animation.CameraAnimationsPlugin
import com.mapbox.maps.renderer.MapboxRenderThread
import com.mapbox.maps.renderer.MapboxRenderer
import com.mapbox.maps.renderer.OnFpsChangedListener
import com.mapbox.maps.renderer.OnMaximumFpsChangedListener
import com.mapbox.maps.renderer.widget.BitmapWidget
import com.mapbox.maps.renderer.widget.Widget
import com.mapbox.maps.shadows.ShadowCancelable
import com.mapbox.maps.shadows.ShadowEventsService
import com.mapbox.maps.shadows.ShadowTelemetryService
import com.mapbox.verifyOnce
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
  shadows = [
    ShadowEventsService::class,
    ShadowTelemetryService::class,
    ShadowCancelable::class
  ]
)
class MapControllerTest {
  @get:Rule
  val mapboxThreadProviderTestRule = MapboxThreadProviderTestRule()

  private val mockRenderer: MapboxRenderer = mockk()
  private val mockNativeObserver: NativeObserver = mockk()
  private val mockNativeMap: NativeMapImpl = mockk()
  private val mockMapboxMap: MapboxMap = mockk()
  private val mockPluginRegistry: MapPluginRegistry = mockk()
  private val mockMapInitOptions: MapInitOptions = mockk()
  private val mockCameraState: CameraState = mockk()
  private val mockMotionEvent: MotionEvent = mockk()
  private val mockContext: Context = mockk()
  private val mockMapView: MapView = mockk()
  private val mockOnStyleDataLoadedListener: StyleDataLoadedCallback = mockk()

  private lateinit var testMapController: MapController
  private val cancelable = mockk<Cancelable>(relaxUnitFun = true)

  @Before
  fun setUp() {
    every { mockContext.packageName } returns "com.mapbox.maps"
    every { mockMapboxMap.threadChecker } returns mockk(relaxed = true)

    testMapController = MapController(
      mockRenderer,
      mockNativeObserver,
      mockMapInitOptions,
      ContextMode.SHARED,
      mockNativeMap,
      mockMapboxMap,
      mockPluginRegistry,
      mockOnStyleDataLoadedListener
    )

    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logI(any(), any()) } just Runs

    every { cancelable.cancel() } just runs
    every { mockNativeMap.scheduleRepaint() } just Runs
    every { mockRenderer.beginRenderablePublish() } just Runs
    every { mockRenderer.endRenderablePublish() } just Runs
  }

  @After
  fun cleanUp() {
    unmockkStatic("com.mapbox.maps.MapboxLogger")
  }

  @OptIn(com.mapbox.annotation.MapboxExperimental::class)
  @Test
  fun onStart() {
    every { mockPluginRegistry.onStart() } just Runs
    every { mockMapboxMap.loadStyle(Style.MAPBOX_STREETS) } just Runs
    every { mockNativeObserver.subscribeCameraChangedCoalesced(any()) } returns cancelable
    every { mockNativeObserver.subscribeStyleDataLoaded(any()) } returns cancelable
    every { mockRenderer.onStart() } just Runs
    every { mockMapboxMap.isStyleLoadInitiated } returns false
    every { mockMapInitOptions.styleUri } answers { Style.MAPBOX_STREETS }
    every { mockMapboxMap.style } returns null

    testMapController.onStart()

    verifySequence {
      mockMapboxMap.style
      mockNativeObserver.subscribeCameraChangedCoalesced(any())
      mockNativeObserver.subscribeStyleDataLoaded(any())
      mockRenderer.onStart()
      mockMapboxMap.isStyleLoadInitiated
      mockMapboxMap.loadStyle(Style.MAPBOX_STREETS)
      mockPluginRegistry.onStart()
    }
  }

  @OptIn(com.mapbox.annotation.MapboxExperimental::class)
  @Test
  fun onStartWithStyleLoaded() {
    every { mockMapboxMap.isStyleLoadInitiated } returns true
    every { mockPluginRegistry.onStart() } just Runs
    every { mockRenderer.onStart() } just Runs
    every { mockNativeObserver.subscribeCameraChangedCoalesced(any()) } returns cancelable
    every { mockNativeObserver.subscribeStyleDataLoaded(any()) } returns cancelable
    every { mockMapboxMap.style } returns mockk()
    every { mockPluginRegistry.onStyleChanged(any()) } just Runs

    testMapController.onStart()

    verify(exactly = 0) { mockMapboxMap.loadStyle(Style.MAPBOX_STREETS) }
  }

  @Test
  fun onStop() {
    every { cancelable.cancel() } just Runs
    every { mockPluginRegistry.onStop() } just Runs
    every { mockRenderer.onStop() } just Runs
    testMapController.lifecycleState = MapController.LifecycleState.STATE_STARTED
    testMapController.onStop()

    verifySequence {
      mockRenderer.onStop()
      mockPluginRegistry.onStop()
    }
  }

  @Test
  fun onResume() {
    every { mockRenderer.onResume() } just Runs

    testMapController.onResume()

    verifySequence {
      mockRenderer.onResume()
    }
  }

  @OptIn(com.mapbox.annotation.MapboxExperimental::class)
  @Test
  fun onStartDeliversUpdatedStyle() {
    every { mockPluginRegistry.onStyleChanged(any()) } just Runs
    every { mockPluginRegistry.onStop() } just Runs
    every { mockPluginRegistry.onStart() } just Runs
    every { mockRenderer.onStop() } just Runs
    every { mockRenderer.onStart() } just Runs
    every { mockNativeObserver.subscribeCameraChangedCoalesced(any()) } returns cancelable
    every { mockNativeObserver.subscribeStyleDataLoaded(any()) } returns cancelable
    every { cancelable.cancel() } just Runs
    every { mockMapboxMap.isStyleLoadInitiated } returns false
    every { mockMapboxMap.loadStyle(any<String>()) } just Runs
    every { mockMapInitOptions.styleUri } returns "uri"

    val style1 = mockk<Style>()
    every { mockMapboxMap.style } returns style1
    testMapController.onStart()

    testMapController.onStop()
    val style2 = mockk<Style>()
    every { mockMapboxMap.style } returns style2
    testMapController.onStart()

    verifySequence {
      mockPluginRegistry.onStyleChanged(style1)
      mockPluginRegistry.onStart()
      mockPluginRegistry.onStop()
      mockPluginRegistry.onStyleChanged(style2)
      mockPluginRegistry.onStart()
    }
  }

  @Test
  fun onReduceMemoryUse() {
    every { mockMapboxMap.reduceMemoryUse() } just Runs

    testMapController.onLowMemory()

    verify { mockMapboxMap.reduceMemoryUse() }
  }

  @Test
  fun onDestroy() {
    every { mockMapboxMap.onDestroy() } just Runs
    every { mockPluginRegistry.onDestroy() } just Runs
    every { mockNativeObserver.onDestroy() } just Runs
    every { mockRenderer.onDestroy() } just Runs
    every { mockRenderer.setSurfaceAvailabilityListener(null) } just Runs

    testMapController.onDestroy()

    verifySequence {
      mockRenderer.setSurfaceAvailabilityListener(null)
      mockPluginRegistry.onDestroy()
      mockNativeObserver.onDestroy()
      mockRenderer.onDestroy()
      mockMapboxMap.onDestroy()
    }
  }

  /**
   * With the default provider the Mapbox thread's dispatcher is `Dispatchers.Main`. A test that
   * swaps it for a queueing [StandardTestDispatcher] must not hang in `onDestroy`: the teardown runs
   * inline because the caller is already on the Mapbox thread.
   */
  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun onDestroyWithStandardTestMainDispatcherRunsInline() {
    every { mockMapboxMap.onDestroy() } just Runs
    every { mockPluginRegistry.onDestroy() } just Runs
    every { mockNativeObserver.onDestroy() } just Runs
    every { mockRenderer.onDestroy() } just Runs
    every { mockRenderer.setSurfaceAvailabilityListener(null) } just Runs
    Dispatchers.setMain(StandardTestDispatcher())
    try {
      testMapController.onDestroy()
    } finally {
      Dispatchers.resetMain()
    }

    verifySequence {
      mockRenderer.setSurfaceAvailabilityListener(null)
      mockPluginRegistry.onDestroy()
      mockNativeObserver.onDestroy()
      mockRenderer.onDestroy()
      mockMapboxMap.onDestroy()
    }
  }

  @Test
  fun onTouch() {
    every { mockPluginRegistry.onTouch(mockMotionEvent) } returns true

    testMapController.onTouchEvent(mockMotionEvent)

    verify { mockPluginRegistry.onTouch(mockMotionEvent) }
  }

  @Test
  fun onGenericMotionEvent() {
    val expectedValue = true
    every { mockPluginRegistry.onGenericMotionEvent(mockMotionEvent) } returns expectedValue

    val actualValue = testMapController.onGenericMotionEvent(mockMotionEvent)

    assertEquals(expectedValue, actualValue)
    verify { mockPluginRegistry.onGenericMotionEvent(mockMotionEvent) }
  }

  @Test
  fun onSizeChanged() {
    every { mockPluginRegistry.onSizeChanged(0, 0) } just Runs

    val slotRunnable = slot<Runnable>()
    every { mockRenderer.queueRenderEvent(capture(slotRunnable)) } answers { slotRunnable.captured.run() }
    every { mockRenderer.onSurfaceChanged(any(), any()) } just Runs
    every { mockNativeMap.sizeSet = any() } just Runs

    testMapController.onSizeChanged(0, 0)

    verify { mockRenderer.onSurfaceChanged(0, 0) }
    verify { mockPluginRegistry.onSizeChanged(0, 0) }
  }

  @Test
  fun mapboxMapRequest() {
    assertEquals(mockMapboxMap, testMapController.mapboxMap)
  }

  @OptIn(com.mapbox.annotation.MapboxExperimental::class)
  @Test
  fun cameraPluginNotified() {
    val onCameraChangeListenerSlot = slot<CameraChangedCallback>()
    val cameraChangedCoalescedCallbackSlot = slot<CameraChangedCoalescedCallback>()
    every { mockNativeObserver.subscribeCameraChanged(capture(onCameraChangeListenerSlot)) } returns cancelable
    every { mockNativeObserver.subscribeCameraChangedCoalesced(capture(cameraChangedCoalescedCallbackSlot)) } returns cancelable
    every { mockNativeObserver.subscribeStyleDataLoaded(any()) } returns cancelable
    every { mockPluginRegistry.onStart() } just Runs
    every { mockRenderer.onStart() } just Runs
    every { mockPluginRegistry.onCameraMove(mockCameraState) } just Runs
    every { mockMapboxMap.loadStyle(Style.MAPBOX_STREETS) } just Runs
//    every { mockNativeMap.getCameraState() } returns mockCameraState
    every { mockMapboxMap.isStyleLoadInitiated } returns false
    every { mockMapInitOptions.styleUri } answers { Style.MAPBOX_STREETS }
    every { mockMapboxMap.style } returns null

    testMapController.onStart()

    // Make sure MapController uses the coalesced callback instead of normal one.
    assertFalse(onCameraChangeListenerSlot.isCaptured)

    val cameraChangedCoalescedCallback = cameraChangedCoalescedCallbackSlot.captured
    cameraChangedCoalescedCallback.run(CameraChangedCoalesced(mockCameraState, mockk()))

    verifySequence {
      mockMapboxMap.style
      mockMapboxMap.isStyleLoadInitiated
      mockMapboxMap.loadStyle(Style.MAPBOX_STREETS)
      mockPluginRegistry.onStart()
      mockPluginRegistry.onCameraMove(mockCameraState)
    }
  }

  @Test
  fun createPlugin() {
    val mockPlugin = mockk<Plugin.Custom>()
    every { mockPluginRegistry.createPlugin(mockMapView, mockMapInitOptions, mockPlugin) } just Runs

    testMapController.createPlugin(mockMapView, mockPlugin)

    verify { mockPluginRegistry.createPlugin(mockMapView, mockMapInitOptions, mockPlugin) }
  }

  @Test
  fun getPlugin() {
    val plugin = mockk<MapPlugin>()
    every { mockPluginRegistry.getPlugin<MapPlugin>("id") } returns plugin

    assertEquals(plugin, testMapController.getPlugin("id"))
    verify { mockPluginRegistry.getPlugin<MapPlugin>("id") }
  }

  @Test
  fun queueEvent() {
    val event = mockk<Runnable>()
    every { mockRenderer.queueNonRenderEvent(event) } just Runs
    every { mockRenderer.queueRenderEvent(event) } just Runs

    testMapController.queueEvent(event, false)
    testMapController.queueEvent(event, true)

    verifySequence {
      mockRenderer.queueNonRenderEvent(event)
      mockRenderer.queueRenderEvent(event)
    }
  }

  @Test
  fun snapshotSync() {
    every { mockRenderer.snapshot() } answers { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }

    testMapController.snapshot()

    verify { mockRenderer.snapshot() }
  }

  @Test
  fun snapshotAsync() {
    val listener = mockk<MapView.OnSnapshotReady>()
    every { mockRenderer.snapshot(listener) } just Runs

    testMapController.snapshot(listener)

    verify { mockRenderer.snapshot(listener) }
  }

  @Test
  fun setMaximumFpsValid() {
    every { mockRenderer.setMaximumFps(60) } just Runs

    testMapController.setMaximumFps(60)

    verify { mockRenderer.setMaximumFps(60) }
  }

  @Test
  fun setMaximumFpsInvalid() {
    every { mockRenderer.setMaximumFps(any()) } just Runs

    testMapController.setMaximumFps(-1)

    // range check is performed within MapboxRenderer
    verify { mockRenderer.setMaximumFps(any()) }
  }

  @Test
  fun setMaximumFpsCachesValue() {
    every { mockRenderer.setMaximumFps(any()) } just Runs

    testMapController.setMaximumFps(60)

    assertEquals(60, testMapController.maximumFps)
  }

  @Test
  fun setMaximumFpsTwiceWithSameValueOnlyForwardsOnce() {
    every { mockRenderer.setMaximumFps(any()) } just Runs

    testMapController.setMaximumFps(60)
    testMapController.setMaximumFps(60)

    verifyOnce { mockRenderer.setMaximumFps(60) }
  }

  @Test
  fun clearMaximumFpsResetsCacheAndForwards() {
    every { mockRenderer.setMaximumFps(any()) } just Runs
    every { mockRenderer.clearMaximumFps() } just Runs
    testMapController.setMaximumFps(60)

    testMapController.clearMaximumFps()

    assertNull(testMapController.maximumFps)
    verify { mockRenderer.clearMaximumFps() }
  }

  @Test
  fun clearMaximumFpsWhenAlreadyNullIsNoop() {
    every { mockRenderer.clearMaximumFps() } just Runs

    testMapController.clearMaximumFps()

    verify(exactly = 0) { mockRenderer.clearMaximumFps() }
  }

  @Test
  fun maximumFpsListenerFiresOnSetAndClear() {
    every { mockRenderer.setMaximumFps(any()) } just Runs
    every { mockRenderer.clearMaximumFps() } just Runs
    val listener = mockk<OnMaximumFpsChangedListener>(relaxed = true)
    testMapController.addOnMaximumFpsChangedListener(listener)

    testMapController.setMaximumFps(60)
    testMapController.setMaximumFps(60) // duplicate -> no fire
    testMapController.setMaximumFps(24)
    testMapController.clearMaximumFps()

    verifyOnce { listener.onMaximumFpsChanged(60) }
    verifyOnce { listener.onMaximumFpsChanged(24) }
    verifyOnce { listener.onMaximumFpsChanged(null) }
  }

  @Test
  fun removedMaximumFpsListenerDoesNotFire() {
    every { mockRenderer.setMaximumFps(any()) } just Runs
    val listener = mockk<OnMaximumFpsChangedListener>(relaxed = true)
    testMapController.addOnMaximumFpsChangedListener(listener)
    testMapController.removeOnMaximumFpsChangedListener(listener)

    testMapController.setMaximumFps(60)

    verify(exactly = 0) { listener.onMaximumFpsChanged(any()) }
  }

  @Test
  fun setOnFpsChangedListener() {
    val listener = mockk<OnFpsChangedListener>()
    every { mockRenderer.setOnFpsChangedListener(listener) } just Runs

    testMapController.setOnFpsChangedListener(listener)

    verifyAll { mockRenderer.setOnFpsChangedListener(listener) }
  }

  @Test
  fun initializePluginsEmpty() {
    every { mockMapInitOptions.plugins } answers { emptyList() }

    testMapController.initializePlugins(mockMapInitOptions)
    verify(exactly = 0) {
      mockPluginRegistry.createPlugin(any(), mockMapInitOptions, any())
      mockMapboxMap.cameraAnimationsPlugin = any()
      mockMapboxMap.gesturesPlugin = any()
    }
  }

  @Test
  fun initializePluginsCamera() {
    every { mockMapboxMap.cameraAnimationsPlugin = any() } just Runs
    every { mockMapInitOptions.plugins } answers { listOf(Plugin.Mapbox(Plugin.MAPBOX_CAMERA_PLUGIN_ID)) }
    val createPluginSlot = slot<Plugin>()
    every {
      mockPluginRegistry.createPlugin(
        mockMapView,
        mockMapInitOptions,
        capture(createPluginSlot)
      )
    } just Runs

    testMapController.initializePlugins(mockMapInitOptions, mockMapView)

    val createdPlugin = createPluginSlot.captured
    assertEquals(Plugin.MAPBOX_CAMERA_PLUGIN_ID, createdPlugin.id)
    verifySequence {
      mockMapInitOptions.plugins
      mockPluginRegistry.createPlugin(mockMapView, mockMapInitOptions, createdPlugin)
      mockMapboxMap.cameraAnimationsPlugin = createdPlugin.instance as CameraAnimationsPlugin
    }
  }

  @Test
  fun initializePluginsUsesProvidedInstanceForKnownMapboxId() {
    val disabledPlugin = DisabledPlugin("compass disabled")
    every { mockMapInitOptions.plugins } answers {
      listOf(Plugin.Custom(Plugin.MAPBOX_COMPASS_PLUGIN_ID, disabledPlugin))
    }
    val createPluginSlot = slot<Plugin>()
    every {
      mockPluginRegistry.createPlugin(mockMapView, mockMapInitOptions, capture(createPluginSlot))
    } just Runs

    testMapController.initializePlugins(mockMapInitOptions, mockMapView)

    // The supplied placeholder instance must win over the built-in compass factory.
    val createdPlugin = createPluginSlot.captured
    assertEquals(Plugin.MAPBOX_COMPASS_PLUGIN_ID, createdPlugin.id)
    assertSame(disabledPlugin, createdPlugin.instance)
  }

  @Test
  fun deliversStyleOnStartIfChanged() {
    every { mockMapboxMap.cameraAnimationsPlugin = any() } just Runs
    every { mockMapInitOptions.plugins } answers { listOf(Plugin.Mapbox(Plugin.MAPBOX_CAMERA_PLUGIN_ID)) }
    val createPluginSlot = slot<Plugin>()
    every {
      mockPluginRegistry.createPlugin(
        mockMapView,
        mockMapInitOptions,
        capture(createPluginSlot)
      )
    } just Runs

    testMapController.initializePlugins(mockMapInitOptions, mockMapView)

    val createdPlugin = createPluginSlot.captured
    assertEquals(Plugin.MAPBOX_CAMERA_PLUGIN_ID, createdPlugin.id)
    verifySequence {
      mockMapInitOptions.plugins
      mockPluginRegistry.createPlugin(mockMapView, mockMapInitOptions, createdPlugin)
      mockMapboxMap.cameraAnimationsPlugin = createdPlugin.instance as CameraAnimationsPlugin
    }
  }

  @Test
  fun setValidScreenRefreshRate() {
    screenRefreshRateTest(1, 60)
  }

  @Test
  fun setZeroScreenRefreshRate() {
    screenRefreshRateTest(0, 0)
  }

  @Test
  fun setNegativeScreenRefreshRate() {
    screenRefreshRateTest(0, -1)
  }

  @Test
  fun setMaxScreenRefreshRate() {
    screenRefreshRateTest(1, Int.MAX_VALUE)
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun addWidgetTest() {
    val mockWidget = mockk<BitmapWidget>()
    every { mockWidget.setTriggerRepaintAction(any()) } just runs
    val mockRenderThread = mockk<MapboxRenderThread>(relaxed = true)
    every { mockRenderer.renderThread } returns mockRenderThread
    every { mockRenderer.scheduleRepaint() } just runs
    testMapController.addWidget(mockWidget)
    verifyOnce { mockRenderThread.addWidget(mockWidget) }
    verifyOnce { mockWidget.setTriggerRepaintAction(any()) }
    verifyOnce { mockRenderer.scheduleRepaint() }
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun removeWidgetTest() {
    val widget = createTestWidget()
    val mockRenderThread = mockk<MapboxRenderThread>(relaxed = true)
    every { mockRenderer.renderThread } returns mockRenderThread
    every { mockRenderer.scheduleRepaint() } just runs
    every { mockRenderThread.removeWidget(widget) } returns true
    assertTrue(testMapController.removeWidget(widget))
    verifyOnce { mockRenderThread.removeWidget(widget) }
    verifyOnce { mockRenderer.scheduleRepaint() }
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun removeWidgetWithoutAddTest() {
    val widget = createTestWidget()
    val mockRenderThread = mockk<MapboxRenderThread>(relaxed = true)
    every { mockRenderer.renderThread } returns mockRenderThread
    assertFalse(testMapController.removeWidget(widget))
  }

  @OptIn(MapboxExperimental::class)
  @Test(expected = RuntimeException::class)
  fun addWidgetTestUniqueContext() {
    val initOptions = mockk<MapInitOptions>(relaxed = true)
    every { initOptions.mapOptions } returns MapOptions.Builder().contextMode(ContextMode.UNIQUE).build()
    testMapController = MapController(
      mockRenderer,
      mockNativeObserver,
      mockMapInitOptions,
      ContextMode.UNIQUE,
      mockNativeMap,
      mockMapboxMap,
      mockPluginRegistry,
      mockOnStyleDataLoadedListener
    )
    testMapController.addWidget(mockk())
  }

  @Test(expected = RuntimeException::class)
  fun addWidgetTestNullContext() {
    val initOptions = mockk<MapInitOptions>(relaxed = true)
    every { initOptions.mapOptions } returns MapOptions.Builder().build()
    testMapController = MapController(
      mockRenderer,
      mockNativeObserver,
      mockMapInitOptions,
      null,
      mockNativeMap,
      mockMapboxMap,
      mockPluginRegistry,
      mockOnStyleDataLoadedListener
    )
    testMapController.addWidget(mockk())
  }

  @Test
  fun isRenderableIsFalseUntilStarted() {
    testMapController.setSurfaceAvailable(true)
    testMapController.setHostVisible(true)

    assertFalse(testMapController.isRenderable)
  }

  @Test
  fun isRenderableNeedsSurface() {
    startMap()

    assertFalse(testMapController.isRenderable)
    testMapController.setSurfaceAvailable(true)
    assertTrue(testMapController.isRenderable)
    testMapController.setSurfaceAvailable(false)
    assertFalse(testMapController.isRenderable)
  }

  @Test
  fun isRenderableNeedsVisibleHost() {
    startMap()
    testMapController.setSurfaceAvailable(true)

    testMapController.setHostVisible(false)
    assertFalse(testMapController.isRenderable)
    testMapController.setHostVisible(true)
    assertTrue(testMapController.isRenderable)
  }

  @Test
  fun isRenderableIsFalseAfterStop() {
    startMap()
    testMapController.setSurfaceAvailable(true)
    every { mockPluginRegistry.onStop() } just Runs
    every { mockRenderer.onStop() } just Runs

    testMapController.onStop()

    assertFalse(testMapController.isRenderable)
  }

  @Test
  fun isRenderableIsFalseAfterDestroy() {
    startMap()
    testMapController.setSurfaceAvailable(true)
    every { mockMapboxMap.onDestroy() } just Runs
    every { mockPluginRegistry.onDestroy() } just Runs
    every { mockNativeObserver.onDestroy() } just Runs
    every { mockRenderer.onDestroy() } just Runs
    every { mockRenderer.setSurfaceAvailabilityListener(null) } just Runs

    testMapController.onDestroy()

    assertFalse(testMapController.isRenderable)
  }

  @Test
  fun becomingRenderableHoldsFramesUntilListenersAndRepaintRan() {
    val events = mutableListOf<String>()
    every { mockNativeMap.scheduleRepaint() } answers { events += "scheduleRepaint" }
    every { mockRenderer.beginRenderablePublish() } answers { events += "beginRenderablePublish" }
    every { mockRenderer.endRenderablePublish() } answers { events += "endRenderablePublish" }
    testMapController.subscribeRenderableChanged {
      events += "renderable=$it, isRenderable=${testMapController.isRenderable}"
    }
    startMap()

    testMapController.setSurfaceAvailable(true)
    testMapController.setSurfaceAvailable(false)

    assertEquals(
      listOf(
        "beginRenderablePublish",
        "renderable=true, isRenderable=true",
        "scheduleRepaint",
        "endRenderablePublish",
        // Becoming not renderable holds nothing back.
        "renderable=false, isRenderable=false",
      ),
      events
    )
  }

  @Test
  fun throwingListenerStillEndsRenderablePublish() {
    testMapController.subscribeRenderableChanged { if (it) throw IllegalStateException("boom") }
    startMap()

    assertThrows(IllegalStateException::class.java) { testMapController.setSurfaceAvailable(true) }

    verifyOnce { mockRenderer.endRenderablePublish() }
  }

  @Test
  fun destroyReportsNotRenderableThenRemovesListeners() {
    val events = mutableListOf<Boolean>()
    testMapController.subscribeRenderableChanged { events += it }
    startMap()
    testMapController.setSurfaceAvailable(true)
    every { mockMapboxMap.onDestroy() } just Runs
    every { mockPluginRegistry.onDestroy() } just Runs
    every { mockNativeObserver.onDestroy() } just Runs
    every { mockRenderer.onDestroy() } just Runs
    every { mockRenderer.setSurfaceAvailabilityListener(null) } just Runs

    testMapController.onDestroy()
    // Not a real lifecycle step: only a way to make the map renderable again, which would
    // notify any listener still registered.
    startMap()

    assertEquals(listOf(true, false), events)
  }

  @Test
  fun renderableStateIsCheckedForTheMapboxThread() {
    val threadChecker = mockk<MapThreadChecker>(relaxed = true)
    every { mockMapboxMap.threadChecker } returns threadChecker

    testMapController.isRenderable
    testMapController.subscribeRenderableChanged { }

    verify(exactly = 2) { threadChecker.throwIfNotMainThread() }
  }

  @Test
  fun cancelledRenderableListenerIsNotCalled() {
    val listener = mockk<OnRenderableChangedListener>(relaxed = true)
    testMapController.subscribeRenderableChanged(listener).cancel()
    startMap()

    testMapController.setSurfaceAvailable(true)

    verify(exactly = 0) { listener.onRenderableChanged(any()) }
  }

  @Test
  fun repaintIsScheduledOnlyWhenBecomingRenderable() {
    startMap()

    testMapController.setSurfaceAvailable(true)
    testMapController.setHostVisible(true)
    verify(exactly = 1) { mockNativeMap.scheduleRepaint() }

    testMapController.setSurfaceAvailable(false)
    verify(exactly = 1) { mockNativeMap.scheduleRepaint() }

    testMapController.setSurfaceAvailable(true)
    verify(exactly = 2) { mockNativeMap.scheduleRepaint() }
  }

  private fun startMap() {
    every { mockMapboxMap.isStyleLoadInitiated } returns true
    every { mockPluginRegistry.onStart() } just Runs
    every { mockRenderer.onStart() } just Runs
    every { mockNativeObserver.subscribeCameraChangedCoalesced(any()) } returns cancelable
    every { mockNativeObserver.subscribeStyleDataLoaded(any()) } returns cancelable
    every { mockMapboxMap.style } returns null
    testMapController.onStart()
  }

  @OptIn(MapboxExperimental::class)
  private fun createTestWidget(): Widget {
    val bitmap = mockk<Bitmap>()
    every { bitmap.width } returns 0
    every { bitmap.height } returns 0
    return BitmapWidget(bitmap)
  }

  private fun screenRefreshRateTest(expectedCallCount: Int, actualRefreshRate: Int) {
    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logE(any(), any()) } just Runs
    val mockRenderThread = mockk<MapboxRenderThread>(relaxed = true)
    every { mockRenderer.renderThread } returns mockRenderThread
    testMapController.setScreenRefreshRate(actualRefreshRate)
    verify(exactly = expectedCallCount) {
      mockRenderThread.setScreenRefreshRate(any())
    }
    unmockkStatic("com.mapbox.maps.MapboxLogger")
  }
}