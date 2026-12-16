package com.mapbox.maps

import android.os.Looper
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.mapbox.common.Cancelable
import com.mapbox.maps.debugoptions.DebugOptionsController
import com.mapbox.maps.debugoptions.MapViewDebugOptions
import com.mapbox.maps.plugin.MapPlugin
import com.mapbox.maps.plugin.Plugin
import com.mapbox.maps.renderer.OnFpsChangedListener
import com.mapbox.maps.renderer.RendererSetupErrorListener
import com.mapbox.verifyNo
import io.mockk.*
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import kotlin.concurrent.thread

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MapViewTest {

  @get:Rule
  val mapboxThreadProviderTestRule = MapboxThreadProviderTestRule()

  private lateinit var mapController: MapController
  private lateinit var mapboxMap: MapboxMap
  private lateinit var mapView: MapView

  private val testScheduler = TestCoroutineScheduler()
  private val mainTestDispatcher = UnconfinedTestDispatcher(testScheduler, "MainTestDispatcher")

  @Before
  fun setUp() {
    Dispatchers.setMain(mainTestDispatcher)
    mockkConstructor(DebugOptionsController::class)
    every { anyConstructed<DebugOptionsController>().options = any() } just Runs
    mapController = mockk(relaxUnitFun = true)
    mapboxMap = mockk(relaxUnitFun = true)
    every { mapController.mapboxMap } returns mapboxMap

    mapView = MapView(
      ApplicationProvider.getApplicationContext(),
      null,
      mapController,
    )
    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logI(any(), any()) } just Runs
    every { logW(any(), any()) } just Runs
    every { logE(any(), any()) } just Runs
  }

  @After
  fun cleanUp() {
    Dispatchers.resetMain()
    unmockkStatic("com.mapbox.maps.MapboxLogger")
  }

  @Test
  fun start() {
    mapView.onStart()

    verify { mapController.onStart() }
    verify { mapController.setScreenRefreshRate(MapView.DEFAULT_FPS) }
  }

  @Test
  fun stop() {
    mapView.onStop()
    verify { mapController.onStop() }
  }

  @Test
  fun resume() {
    mapView.onResume()
    verify { mapController.onResume() }
  }

  @Test
  fun onDestroy() {
    mapView.onDestroy()
    verify { mapController.onDestroy() }
  }

  @OptIn(MapboxExperimental::class, MapboxDelicateApi::class)
  @Test
  fun onDestroyCancelsMapScopes() {
    val job = mapView.mapScope.launch(start = CoroutineStart.UNDISPATCHED) { awaitCancellation() }
    val immediateJob =
      mapView.mapImmediateScope.launch(start = CoroutineStart.UNDISPATCHED) { awaitCancellation() }
    mapView.onDestroy()
    assertTrue(job.isCancelled)
    assertTrue(immediateJob.isCancelled)
  }

  @Test
  fun onLowMemory() {
    mapView.onLowMemory()
    verify { mapController.onLowMemory() }
  }

  @Test
  fun isRenderableComesFromController() {
    every { mapController.isRenderable } returns true

    assertTrue(mapView.isRenderable)
  }

  @Test
  fun subscribeRenderableChangedComesFromController() {
    val listener = OnRenderableChangedListener { }
    val cancelable = mockk<Cancelable>()
    every { mapController.subscribeRenderableChanged(listener) } returns cancelable

    assertSame(cancelable, mapView.subscribeRenderableChanged(listener))
  }

  @Test
  fun getMapboxMap() {
    mapView.mapboxMap
    verify { mapController.mapboxMap }
  }

  @Test
  fun rendererSurfaceViewReturnsSurfaceViewAmongChildren() {
    val surfaceView = SurfaceView(mapView.context)
    mapView.addView(View(mapView.context))
    mapView.addView(surfaceView)

    assertSame(surfaceView, mapView.rendererSurfaceView)
  }

  @Test
  fun rendererSurfaceViewReturnsNullForTextureView() {
    mapView.addView(TextureView(mapView.context))

    assertNull(mapView.rendererSurfaceView)
  }

  @Test
  fun getDebugOptions() {
    mapView.debugOptions
    verify { anyConstructed<DebugOptionsController>().options }
  }

  @Test
  fun setDebugOption() {
    val debugOptions: Set<MapViewDebugOptions> = mockk()

    mapView.debugOptions = debugOptions

    verify { anyConstructed<DebugOptionsController>().options = debugOptions }
  }

  @Test
  fun debugOptionsControllerNotInitializedByLifecycle() {
    mapView.onStart()
    mapView.onStop()

    verifyNo { anyConstructed<DebugOptionsController>().started = any() }
    verifyNo { anyConstructed<DebugOptionsController>().started = any() }
  }

  @Test
  fun debugOptionsControllerInitializedByOptions() {
    mapView.debugOptions = setOf()

    mapView.onStart()
    mapView.onStop()

    verify { anyConstructed<DebugOptionsController>().started = true }
    verify { anyConstructed<DebugOptionsController>().started = false }
  }

  @Test
  fun onSizeChangedCalled() {
    mapView.onSizeChanged(10, 15, 5, 5)
    verify { mapController.onSizeChanged(10, 15) }
  }

  @Test
  fun onSizeChangedNotCalled() {
    mapView.onSizeChanged(1, 1, 1, 1)
    verify(exactly = 0) { mapController.onSizeChanged(any(), any()) }
  }

  @Test
  fun onGenericMotionEventController() {
    val event = mockk<MotionEvent>()
    every { mapController.onGenericMotionEvent(any()) } returns true
    assertTrue(mapView.onGenericMotionEvent(event))
    verify { mapController.onGenericMotionEvent(event) }
  }

  @Test
  fun onGenericMotionEventSuper() {
    val event = mockk<MotionEvent>()
    every { mapController.onGenericMotionEvent(any()) } returns false
    assertFalse(mapView.onGenericMotionEvent(event))
    verify { mapController.onGenericMotionEvent(event) }
  }

  @Test
  fun onTouchEventController() {
    val event = mockk<MotionEvent>()
    every { mapController.onTouchEvent(any()) } returns true
    assertTrue(mapView.onTouchEvent(event))
    verify { mapController.onTouchEvent(event) }
  }

  @Test
  fun onTouchEventSuper() {
    val event = mockk<MotionEvent>()
    every { mapController.onTouchEvent(any()) } returns false
    assertFalse(mapView.onTouchEvent(event))
    verify { mapController.onTouchEvent(event) }
  }

  @Test
  fun setMaximumFps() {
    mapView.setMaximumFps(60)
    verify { mapController.setMaximumFps(60) }
  }

  @Test
  fun queueEvent() {
    val runnable = mockk<Runnable>()
    mapView.queueEvent(runnable)
    verify { mapController.queueEvent(runnable) }
  }

  @Test
  fun snapshotSync() {
    every { mapController.snapshot() } returns mockk()
    mapView.snapshot()
    verify { mapController.snapshot() }
  }

  @Test
  fun snapshotCallback() {
    val callback = mockk<MapView.OnSnapshotReady>()
    mapView.snapshot(callback)
    verify { mapController.snapshot(callback) }
  }

  @Test
  fun createPlugin() {
    every { mapController.createPlugin(any(), any()) } returns mockk()
    val plugin = Plugin.Custom("id", mockk())
    mapView.createPlugin(plugin)
    verify { mapController.createPlugin(mapView, plugin) }
  }

  @Test
  fun removePlugin() {
    mapView.removePlugin("id")
    verify { mapController.removePlugin("id") }
  }

  @Test
  fun getPlugin() {
    every { mapController.getPlugin<MapPlugin>(any()) } returns mockk()
    mapView.getPlugin<MapPlugin>("id")
    verify { mapController.getPlugin<MapPlugin>("id") }
  }

  @Test
  fun setOnFpsChangedListener() {
    val listener = mockk<OnFpsChangedListener>()
    mapView.setOnFpsChangedListener(listener)
    verify { mapController.setOnFpsChangedListener(listener) }
  }

  @Test
  fun addRendererSetupErrorListener() {
    val listener = mockk<RendererSetupErrorListener>()
    mapView.addRendererSetupErrorListener(listener)
    verify { mapController.addRendererSetupErrorListener(listener) }
  }

  @Test
  fun removeRendererSetupErrorListener() {
    val listener = mockk<RendererSetupErrorListener>()
    mapView.removeRendererSetupErrorListener(listener)
    verify { mapController.removeRendererSetupErrorListener(listener) }
  }

  @OptIn(MapboxExperimental::class, MapboxDelicateApi::class)
  @Test
  fun scheduleThreadServiceTypeReset() {
    val renderThread = mockk<com.mapbox.maps.renderer.MapboxRenderThread>(relaxUnitFun = true)
    val renderer = mockk<com.mapbox.maps.renderer.MapboxRenderer>(relaxed = true)
    every { mapController.renderer } returns renderer
    every { renderer.renderThread } returns renderThread
    mapView.scheduleThreadServiceTypeReset()
    verify { renderThread.scheduleThreadServiceTypeReset() }
  }

  @Test
  fun addViewOnMainThreadDispatchesOffMainThread() {
    // setUp's unconfined test dispatcher would run the add inline on the calling thread, so use
    // the real main dispatcher.
    Dispatchers.resetMain()
    val view = View(ApplicationProvider.getApplicationContext())

    onBackgroundThread { mapView.addViewOnMainThread(view) }
    assertNull(view.parent)

    shadowOf(Looper.getMainLooper()).idle()
    assertSame(mapView, view.parent)
  }

  private fun onBackgroundThread(block: () -> Unit) {
    var error: Throwable? = null
    thread {
      try {
        block()
      } catch (t: Throwable) {
        error = t
      }
    }.join()
    error?.let { throw it }
  }
}