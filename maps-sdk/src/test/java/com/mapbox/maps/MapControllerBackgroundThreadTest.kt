package com.mapbox.maps

import android.os.Handler
import android.os.HandlerThread
import com.mapbox.annotation.MapboxExperimental
import com.mapbox.common.Cancelable
import com.mapbox.common.MapboxThread
import com.mapbox.common.MapboxThreadProvider
import com.mapbox.maps.plugin.MapPluginRegistry
import com.mapbox.maps.renderer.MapboxRenderer
import com.mapbox.maps.shadows.ShadowCancelable
import com.mapbox.maps.shadows.ShadowEventsService
import com.mapbox.maps.shadows.ShadowTelemetryService
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.android.asCoroutineDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Renderable updates with a background Mapbox thread, as with `OneMapboxThreadProvider`: the
 * listeners and the repaint run on that thread, and nothing waits for them. Instead the renderer
 * holds frames back from the caller's begin until the end on that thread.
 */
@OptIn(MapboxExperimental::class)
@RunWith(RobolectricTestRunner::class)
@Config(
  shadows = [
    ShadowEventsService::class,
    ShadowTelemetryService::class,
    ShadowCancelable::class
  ]
)
class MapControllerBackgroundThreadTest {

  private val handlerThread = HandlerThread("TestMapboxThread").apply { start() }
  private val backgroundThread = object : MapboxThread {
    override val handler = Handler(handlerThread.looper)
    override val dispatcher: MainCoroutineDispatcher = handler.asCoroutineDispatcher()
  }

  @get:Rule
  val mapboxThreadProviderTestRule = MapboxThreadProviderTestRule(
    object : MapboxThreadProvider {
      override fun getOrCreate(): MapboxThread = backgroundThread
    }
  )

  private val mockRenderer: MapboxRenderer = mockk()
  private val mockNativeObserver: NativeObserver = mockk()
  private val mockNativeMap: NativeMapImpl = mockk()
  private val mockMapboxMap: MapboxMap = mockk()
  private val mockPluginRegistry: MapPluginRegistry = mockk()
  private val cancelable = mockk<Cancelable>(relaxUnitFun = true)
  private val events = CopyOnWriteArrayList<String>()
  private lateinit var mapController: MapController

  @Before
  fun setUp() {
    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logI(any(), any()) } just Runs
    every { logW(any(), any()) } just Runs
    every { mockMapboxMap.threadChecker } returns mockk(relaxed = true)
    every { mockMapboxMap.isStyleLoadInitiated } returns true
    every { mockMapboxMap.style } returns null
    every { mockPluginRegistry.onStart() } just Runs
    every { mockRenderer.onStart() } answers { events += "renderer.onStart on ${threadName()}" }
    every { mockNativeObserver.subscribeCameraChangedCoalesced(any()) } returns cancelable
    every { mockNativeObserver.subscribeStyleDataLoaded(any()) } returns cancelable
    every { mockNativeMap.scheduleRepaint() } answers { events += "scheduleRepaint on ${threadName()}" }
    every { mockRenderer.beginRenderablePublish() } answers { events += "begin on ${threadName()}" }
    every { mockRenderer.endRenderablePublish() } answers { events += "end on ${threadName()}" }

    mapController = MapController(
      mockRenderer,
      mockNativeObserver,
      mockk(relaxed = true),
      ContextMode.SHARED,
      mockNativeMap,
      mockMapboxMap,
      mockPluginRegistry,
      mockk(relaxed = true)
    )
    mapController.subscribeRenderableChanged { events += "renderable=$it on ${threadName()}" }
  }

  @After
  fun tearDown() {
    handlerThread.quitSafely()
    unmockkStatic("com.mapbox.maps.MapboxLogger")
  }

  @Test
  fun newSurfaceHoldsFramesUntilListenersAndRepaintRan() {
    startMap()
    val release = blockMapboxThread()

    // Returns while the Mapbox thread is still blocked: the surface does not wait for it.
    mapController.setSurfaceAvailable(true)
    assertEquals(listOf("begin on caller"), events.toList())

    release.countDown()
    idleMapboxThread()
    assertEquals(
      listOf(
        "begin on caller",
        "renderable=true on TestMapboxThread",
        "scheduleRepaint on TestMapboxThread",
        "end on TestMapboxThread",
      ),
      events.toList()
    )
  }

  @Test
  fun visibilityChangeDoesNotWaitForMapboxThread() {
    startMap()
    mapController.setSurfaceAvailable(true)
    idleMapboxThread()
    events.clear()
    val release = blockMapboxThread()

    // Returns while the Mapbox thread is still blocked, so the listener has not run yet.
    mapController.setHostVisible(false)
    assertEquals(emptyList<String>(), events.toList())

    release.countDown()
    idleMapboxThread()
    assertEquals(listOf("renderable=false on TestMapboxThread"), events.toList())
  }

  @Test
  fun startWithExistingSurfacePublishesBeforeRendererStarts() {
    mapController.setSurfaceAvailable(true)
    assertEquals(emptyList<String>(), events.toList())

    mapController.onStart()
    idleMapboxThread()

    // The renderer resumes drawing only after the listeners' changes and the repaint.
    assertEquals(
      listOf(
        "begin on caller",
        "renderable=true on TestMapboxThread",
        "scheduleRepaint on TestMapboxThread",
        "end on TestMapboxThread",
        "renderer.onStart on TestMapboxThread",
      ),
      events.toList()
    )
  }

  @Test
  fun destroyDeliversFalseBeforeTearDown() {
    startMap()
    mapController.setSurfaceAvailable(true)
    idleMapboxThread()
    events.clear()
    every { mockRenderer.setSurfaceAvailabilityListener(null) } just Runs
    every { mockPluginRegistry.onDestroy() } just Runs
    every { mockNativeObserver.onDestroy() } just Runs
    every { mockRenderer.onDestroy() } just Runs
    every { mockMapboxMap.onDestroy() } answers { events += "mapboxMap.onDestroy on ${threadName()}" }

    mapController.onDestroy()

    // Returns without idling: the final update is queued ahead of the waited teardown.
    assertEquals(
      listOf("renderable=false on TestMapboxThread", "mapboxMap.onDestroy on TestMapboxThread"),
      events.toList()
    )
  }

  @Test
  fun surfaceRecreationReportsFalseThenTrue() {
    startMap()
    val release = blockMapboxThread()

    mapController.setSurfaceAvailable(true)
    mapController.setSurfaceAvailable(false)
    mapController.setSurfaceAvailable(true)
    release.countDown()
    idleMapboxThread()

    // Two begins are pending, so frames stay held back until the second end; the Mapbox thread runs
    // the queued updates in order.
    assertEquals(
      listOf(
        "begin on caller",
        "begin on caller",
        "renderable=true on TestMapboxThread",
        "scheduleRepaint on TestMapboxThread",
        "end on TestMapboxThread",
        "renderable=false on TestMapboxThread",
        "renderable=true on TestMapboxThread",
        "scheduleRepaint on TestMapboxThread",
        "end on TestMapboxThread",
      ),
      events.toList()
    )
  }

  private fun startMap() {
    mapController.onStart()
    idleMapboxThread()
    events.clear()
  }

  private fun blockMapboxThread(): CountDownLatch {
    val release = CountDownLatch(1)
    backgroundThread.handler.post { release.await(5, TimeUnit.SECONDS) }
    return release
  }

  private fun idleMapboxThread() {
    val idle = CountDownLatch(1)
    backgroundThread.handler.post { idle.countDown() }
    assertTrue(idle.await(5, TimeUnit.SECONDS))
  }

  // Compares identity: with coroutine debugging on, the name gets a coroutine suffix.
  private fun threadName(): String =
    if (Thread.currentThread() === handlerThread) "TestMapboxThread" else "caller"
}