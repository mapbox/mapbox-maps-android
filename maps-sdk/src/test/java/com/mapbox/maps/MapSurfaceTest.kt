package com.mapbox.maps

import android.content.Context
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import com.mapbox.common.Cancelable
import com.mapbox.common.mapboxThreadProvider
import com.mapbox.maps.plugin.MapPlugin
import com.mapbox.maps.plugin.Plugin
import com.mapbox.maps.renderer.MapboxSurfaceRenderer
import com.mapbox.maps.renderer.OnFpsChangedListener
import com.mapbox.maps.renderer.RendererSetupErrorListener
import com.mapbox.maps.renderer.widget.BitmapWidget
import com.mapbox.verifyOnce
import io.mockk.*
import junit.framework.Assert.assertEquals
import junit.framework.Assert.assertNull
import junit.framework.Assert.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MapSurfaceTest {

  @get:Rule
  val mapboxThreadProviderTestRule = MapboxThreadProviderTestRule()

  private lateinit var context: Context
  private lateinit var mapController: MapController
  private lateinit var mapSurface: MapSurface
  private lateinit var mapboxSurfaceRenderer: MapboxSurfaceRenderer
  private lateinit var surface: Surface

  private val testScheduler = TestCoroutineScheduler()
  private val mainTestDispatcher = UnconfinedTestDispatcher(testScheduler, "MainTestDispatcher")

  @Before
  fun setUp() {
    Dispatchers.setMain(mainTestDispatcher)
    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logI(any(), any()) } just Runs
    every { logW(any(), any()) } just Runs
    every { logE(any(), any()) } just Runs

    context = mockk(relaxUnitFun = true)
    mapController = mockk(relaxUnitFun = true)
    mapboxSurfaceRenderer = mockk(relaxUnitFun = true)
    surface = mockk(relaxed = true)

    mapSurface = MapSurface(
      context,
      surface,
      mapboxSurfaceRenderer,
      mapController
    )
  }

  @After
  fun cleanUp() {
    Dispatchers.resetMain()
    unmockkStatic("com.mapbox.maps.MapboxLogger")
  }

  @Test
  fun testGetSurface() {
    assertEquals(surface, mapSurface.surface)
  }

  @Test
  fun testSurfaceCreated() {
    val display: Display = mockk()
    val windowManager: WindowManager = mockk()
    val displayManager: DisplayManager = mockk(relaxed = true)
    val refreshRate = 100f
    @Suppress("DEPRECATION")
    every { windowManager.defaultDisplay } returns display
    every { display.refreshRate } returns refreshRate
    // DisplayRefreshRateMonitor's context ctor also reads display.displayId at construction to
    // capture which display this monitor tracks (multi-display support).
    every { display.displayId } returns 0
    every { context.getSystemService(Context.WINDOW_SERVICE) } returns windowManager
    every { context.getSystemService(Context.DISPLAY_SERVICE) } returns displayManager

    mapSurface.surfaceCreated()

    verifyOnce { mapboxSurfaceRenderer.surfaceCreated() }
    // Verify the immediate default setting is called
    verifySequence {
      mapController.setScreenRefreshRate(MapView.DEFAULT_FPS)
      mapController.setScreenRefreshRate(refreshRate.toInt())
    }
  }

  @Test
  fun testSurfaceCreatedWithNoWindowManager() {
    val displayManager: DisplayManager = mockk(relaxed = true)
    every { context.getSystemService(Context.WINDOW_SERVICE) } returns null
    every { context.getSystemService(Context.DISPLAY_SERVICE) } returns displayManager

    mapSurface.surfaceCreated()

    verifyOnce { mapboxSurfaceRenderer.surfaceCreated() }
    // Verify the immediate default setting is called
    verify { mapController.setScreenRefreshRate(MapView.DEFAULT_FPS) }
  }

  @Test
  fun checkSurfaceChanged() {
    val w = 100
    val h = 200
    mapSurface.surfaceChanged(w, h)
    verifyOnce { mapboxSurfaceRenderer.surfaceChanged(surface, w, h) }
    verifyOnce { mapSurface.onSizeChanged(w, h) }
  }

  @Test
  fun testSurfaceDestroyed() {
    mapSurface.surfaceDestroyed()
    verifyOnce { mapboxSurfaceRenderer.surfaceDestroyed() }
  }

  @Test
  fun testGetMapboxMap() {
    val nativeMap: NativeMapImpl = mockk(relaxed = true)
    val nativeObserver: NativeObserver = mockk(relaxed = true)
    val styleObserver: StyleObserver = mockk(relaxUnitFun = true)
    val mapboxThread = mapboxThreadProvider.getOrCreate()
    val mapboxMap = MapboxMap(
      nativeMap,
      nativeObserver,
      pixelRatio = 1.0f,
      mapName = "",
      mapboxThread = mapboxThread,
      threadChecker = MapThreadChecker(mapboxThread.handler.looper)
    )
    every { mapController.mapboxMap } returns mapboxMap
    val result = mapSurface.mapboxMap
    verifyOnce { mapController.mapboxMap }
    assertEquals(mapboxMap, result)
  }

  @Test
  fun testOnTouchEvent() {
    val event = MotionEvent.obtain(0, 0L, MotionEvent.ACTION_MOVE, 0f, 0f, 0)
    every { mapController.onTouchEvent(any()) } returns true
    mapSurface.onTouchEvent(event)
    verifyOnce { mapController.onTouchEvent(event) }
  }

  @Test
  fun testOnGenericMotionEvent() {
    val event = MotionEvent.obtain(0, 0L, MotionEvent.ACTION_MOVE, 0f, 0f, 0)
    every { mapController.onGenericMotionEvent(any()) } returns true
    mapSurface.onGenericMotionEvent(event)
    verifyOnce { mapController.onGenericMotionEvent(event) }
  }

  @Test
  fun testQueueEvent() {
    val event = Runnable {}
    mapSurface.queueEvent(event)
    verifyOnce { mapController.queueEvent(event) }
  }

  @Test
  fun testSnapshot() {
    every { mapController.snapshot() } returns null
    val snapshot = mapSurface.snapshot()
    verifyOnce { mapController.snapshot() }
    assertNull(snapshot)
  }

  @Test
  fun testSnapshotAsync() {
    every { mapController.snapshot(any()) } just runs
    val listener = MapView.OnSnapshotReady { }
    mapSurface.snapshot(listener)
    verifyOnce { mapController.snapshot(listener) }
  }

  @Test
  fun isRenderableComesFromController() {
    every { mapController.isRenderable } returns true

    assertTrue(mapSurface.isRenderable)
  }

  @Test
  fun subscribeRenderableChangedComesFromController() {
    val listener = OnRenderableChangedListener { }
    val cancelable = mockk<Cancelable>()
    every { mapController.subscribeRenderableChanged(listener) } returns cancelable

    assertSame(cancelable, mapSurface.subscribeRenderableChanged(listener))
  }

  @Test
  fun setMaximumFpsTest() {
    val fps = 160
    mapSurface.setMaximumFps(fps)
    // setMaximumFps now routes through mapController (which caches and dispatches listeners)
    // rather than calling the renderer directly. mapController.setMaximumFps is responsible
    // for the renderer call internally.
    verify { mapController.setMaximumFps(fps) }
    verify(exactly = 0) { mapboxSurfaceRenderer.setMaximumFps(any()) }
  }

  @Test
  fun setOnFpsChangedListenerTest() {
    val listener = OnFpsChangedListener { }
    mapSurface.setOnFpsChangedListener(listener)
    verifyOnce { mapboxSurfaceRenderer.setOnFpsChangedListener(listener) }
  }

  @Test
  fun onStartTest() {
    mapSurface.onStart()
    verifyOnce { mapController.onStart() }
  }

  @Test
  fun onStopTest() {
    mapSurface.onStop()
    verifyOnce { mapController.onStop() }
  }

  @Test
  fun onDestroyTest() {
    mapSurface.onDestroy()
    verifyOnce { mapController.onDestroy() }
  }

  @OptIn(MapboxExperimental::class, MapboxDelicateApi::class)
  @Test
  fun onDestroyCancelsMapScopes() {
    val job = mapSurface.mapScope.launch(start = CoroutineStart.UNDISPATCHED) { awaitCancellation() }
    val immediateJob =
      mapSurface.mapImmediateScope.launch(start = CoroutineStart.UNDISPATCHED) { awaitCancellation() }
    mapSurface.onDestroy()
    assertTrue(job.isCancelled)
    assertTrue(immediateJob.isCancelled)
  }

  @Test
  fun onLowMemoryTest() {
    mapSurface.onLowMemory()
    verifyOnce { mapController.onLowMemory() }
  }

  @MapboxExperimental
  @Test
  fun addWidgetTest() {
    val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    val widget = BitmapWidget(bitmap)
    mapSurface.addWidget(widget)
    verifyOnce { mapController.addWidget(widget) }
    bitmap.recycle()
  }

  @MapboxExperimental
  @Test
  fun removeWidgetTest() {
    val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    val widget = BitmapWidget(bitmap)
    every { mapController.removeWidget(any()) } returns true
    mapSurface.removeWidget(widget)
    verifyOnce { mapController.removeWidget(widget) }
    bitmap.recycle()
  }

  @Test
  fun addRendererSetupErrorListenerTest() {
    val listener = RendererSetupErrorListener { }
    mapSurface.addRendererSetupErrorListener(listener)
    verifyOnce { mapController.addRendererSetupErrorListener(listener) }
  }

  @Test
  fun removeRendererSetupErrorListenerTest() {
    val listener = RendererSetupErrorListener { }
    mapSurface.removeRendererSetupErrorListener(listener)
    verifyOnce { mapController.removeRendererSetupErrorListener(listener) }
  }

  @Test
  fun createPlugin() {
    every { mapController.createPlugin(any(), any()) } returns mockk()
    val plugin = Plugin.Custom("id", mockk())
    mapSurface.createPlugin(plugin)
    verify { mapController.createPlugin(null, plugin) }
  }

  @Test
  fun removePlugin() {
    mapSurface.removePlugin("id")
    verify { mapController.removePlugin("id") }
  }

  @Test
  fun getPluginTest() {
    val pluginId = "no_such_plugin"
    every { mapSurface.getPlugin<MapPlugin>(any()) } returns null
    val plugin: MapPlugin? = mapSurface.getPlugin(pluginId)
    verifyOnce { mapController.getPlugin<MapPlugin>(pluginId) }
    assertNull(plugin)
  }

  @Test
  fun mapViewFacadeUsesExistingMapAndRenderer() {
    val mapView = mapViewWithSurface()
    val mapboxMap: MapboxMap = mockk()
    val plugin: MapPlugin = mockk()
    every { mapController.mapboxMap } returns mapboxMap
    every { mapController.getPlugin<MapPlugin>("id") } returns plugin

    val facade = MapSurface(mapView)
    val listener = OnFpsChangedListener { }

    assertSame(mapboxMap, facade.mapboxMap)
    assertSame(plugin, facade.getPlugin<MapPlugin>("id"))
    assertSame(surface, facade.surface)
    facade.setOnFpsChangedListener(listener)
    facade.setMaximumFps(30)

    verifyOnce { mapboxSurfaceRenderer.setOnFpsChangedListener(listener) }
    verifyOnce { mapController.setMaximumFps(30) }
    verify(exactly = 0) { mapboxSurfaceRenderer.surfaceCreated() }
    verify(exactly = 0) { mapboxSurfaceRenderer.surfaceChanged(any(), any(), any()) }
    verify(exactly = 0) { mapController.onStart() }
  }

  @Test
  fun mapViewFacadeCreatesPluginsWithBackingView() {
    val mapView = mapViewWithSurface()
    val facade = MapSurface(mapView)
    val plugin = Plugin.Custom("id", mockk())
    every { mapController.createPlugin(mapView, plugin) } returns mockk()

    facade.createPlugin(plugin)

    verifyOnce { mapController.createPlugin(mapView, plugin) }
  }

  @Test
  fun mapViewFacadeRejectsDuplicateSurfaceAndLifecycleEvents() {
    val facade = MapSurface(mapViewWithSurface())
    val callbacks = listOf<() -> Unit>(
      { facade.surfaceCreated() },
      { facade.surfaceChanged(100, 200) },
      { facade.surfaceDestroyed() },
      { facade.onStart() },
      { facade.onStop() },
      { facade.onResume() },
      { facade.onDestroy() },
    )

    callbacks.forEach { callback ->
      assertThrows(IllegalStateException::class.java) { callback() }
    }

    verify { mapboxSurfaceRenderer wasNot Called }
    verify(exactly = 0) { mapController.onStart() }
    verify(exactly = 0) { mapController.onStop() }
    verify(exactly = 0) { mapController.onResume() }
    verify(exactly = 0) { mapController.onDestroy() }
  }

  @Test
  fun mapViewFacadeRequiresCreatedSurface() {
    val mapView = mapViewWithSurface()
    every { surface.isValid } returns false

    assertThrows(IllegalStateException::class.java) { MapSurface(mapView) }
  }

  @Test
  fun mapViewFacadeRequiresSurfaceView() {
    val mapView = mapViewWithSurface()
    every { mapView.rendererSurfaceView } returns null

    assertThrows(IllegalStateException::class.java) { MapSurface(mapView) }
  }

  @OptIn(MapboxExperimental::class, MapboxDelicateApi::class)
  @Test
  fun mapViewFacadeSharesMapViewScopes() {
    val mapView = mapViewWithSurface()

    val facade = MapSurface(mapView)

    assertSame(mapView.mapScope, facade.mapScope)
    assertSame(mapView.mapImmediateScope, facade.mapImmediateScope)
    assertSame(mapView.dispatcher, facade.dispatcher)
  }

  @OptIn(MapboxExperimental::class, MapboxDelicateApi::class)
  private fun mapViewWithSurface(): MapView {
    every { surface.isValid } returns true
    every { mapController.renderer } returns mapboxSurfaceRenderer
    val surfaceHolder: SurfaceHolder = mockk {
      every { surface } returns this@MapSurfaceTest.surface
    }
    val surfaceView: SurfaceView = mockk {
      every { holder } returns surfaceHolder
    }
    return mockk {
      every { context } returns this@MapSurfaceTest.context
      every { mapController } returns this@MapSurfaceTest.mapController
      every { rendererSurfaceView } returns surfaceView
      every { mapboxThread } returns mockk()
      every { mapScope } returns mockk()
      every { mapImmediateScope } returns mockk()
      every { dispatcher } returns mockk()
    }
  }
}