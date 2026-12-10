package com.mapbox.maps.renderer

import android.graphics.Bitmap
import android.util.Log
import android.view.Surface
import com.mapbox.bindgen.DataRef
import com.mapbox.bindgen.Expected
import com.mapbox.bindgen.ExpectedFactory
import com.mapbox.common.SettingsService
import com.mapbox.common.SettingsServiceFactory
import com.mapbox.common.mapboxThreadProvider
import com.mapbox.maps.IVulkanManager
import com.mapbox.maps.Image
import com.mapbox.maps.MapboxThreadProviderTestRule
import com.mapbox.maps.NativeMapImpl
import com.mapbox.maps.VulkanSnapshotCallback
import com.mapbox.maps.logI
import com.mapbox.maps.logW
import com.mapbox.maps.shadows.ShadowLogThrottler
import com.mapbox.maps.shadows.ShadowSettingsService
import com.mapbox.maps.shadows.ShadowSettingsServiceFactory
import com.mapbox.verifyNo
import com.mapbox.verifyOnce
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLog
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

@RunWith(RobolectricTestRunner::class)
@Config(
  shadows = [
    ShadowLogThrottler::class,
    ShadowSurfaceWrapper::class,
    ShadowSettingsServiceFactory::class,
    ShadowSettingsService::class
  ]
)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VulkanMapboxRenderThreadTest {

  @get:Rule
  val mapboxThreadProviderTestRule = MapboxThreadProviderTestRule()

  private lateinit var mapboxRenderer: MapboxRenderer
  private lateinit var vulkanManager: IVulkanManager
  private lateinit var nativeMap: NativeMapImpl
  private lateinit var renderThread: VulkanMapboxRenderThread
  private lateinit var renderHandlerThread: RenderHandlerThread
  private lateinit var fpsManager: FpsManager
  private lateinit var surface: Surface

  private fun initRenderThread(useRealRenderer: Boolean = false) {
    mockkStatic(SettingsServiceFactory::class)
    every { SettingsServiceFactory.getInstance(any()) } returns mockk<SettingsService> {
      every { get(any(), any()) } answers { ExpectedFactory.createValue(secondArg()) }
    }
    mapboxRenderer = if (useRealRenderer) {
      MapboxSurfaceRenderer(renderThread = mockk(relaxUnitFun = true))
    } else {
      mockk(relaxUnitFun = true)
    }
    vulkanManager = mockk(relaxUnitFun = true)
    nativeMap = mockk(relaxUnitFun = true)

    renderHandlerThread = RenderHandlerThread(mapName = "")

    fpsManager = mockk(relaxUnitFun = true)
    every { fpsManager.preRender(any()) } returns true

    val surfaceProcessingLock = ReentrantLock()

    renderThread = VulkanMapboxRenderThread(
      mapboxRenderer = mapboxRenderer,
      antialiasingSampleCount = 1,
      handlerThread = renderHandlerThread,
      fpsManager = fpsManager,
      surfaceProcessingLock = surfaceProcessingLock,
      createCondition = surfaceProcessingLock.newCondition(),
      destroyCondition = surfaceProcessingLock.newCondition(),
      mapboxThread = mapboxThreadProvider.getOrCreate(),
    )
    renderHandlerThread.start(renderThread.handlerCallback)
    if (useRealRenderer) {
      mapboxRenderer.renderThread = renderThread
      mapboxRenderer.map = nativeMap
      every { nativeMap.getVulkanManager() } returns vulkanManager
    }

    mockkStatic("com.mapbox.maps.MapboxLogger")
    ShadowLog.stream = System.out
    every { logI(any(), any()) } answers { Log.i(firstArg(), secondArg()) }
    every { logI(any(), any(), any()) } answers { Log.i(firstArg(), secondArg()) }
    every { logW(any(), any()) } answers { Log.w(firstArg<String>(), secondArg<String>()) }
  }

  private fun setupVulkanManagerAvailable() {
    every { mapboxRenderer.map } returns nativeMap
    every { nativeMap.getVulkanManager() } returns vulkanManager
  }

  private fun setupVulkanManagerUnavailable() {
    every { mapboxRenderer.map } returns nativeMap
    every { nativeMap.getVulkanManager() } returns null
  }

  private fun mockSurface() {
    surface = mockk(relaxUnitFun = true)
    every { surface.isValid } returns true
    every { vulkanManager.init(any()) } returns true
  }

  private fun idleHandler(
    millis: Long = 0L
  ) = Shadows.shadowOf(renderHandlerThread.handler?.looper).idleFor(millis, TimeUnit.MILLISECONDS)

  private fun provideValidSurface() {
    mockSurface()
    renderThread.onSurfaceCreated(surface, 100, 100)
    idleHandler()
  }

  @After
  fun cleanup() {
    if (::renderHandlerThread.isInitialized) {
      renderHandlerThread.stop()
    }
    unmockkStatic("com.mapbox.maps.MapboxLogger")
    unmockkAll()
  }

  @Test
  fun resizeForwardsToVulkanManagerWhenAvailable() {
    initRenderThread()
    setupVulkanManagerAvailable()
    assertTrue(renderThread.prepareRendererForTest())

    renderThread.resize(800, 600)

    verifyOnce { vulkanManager.resize(800, 600) }
  }

  @Test
  fun resizeCachesDimensionsWhenVulkanManagerNull() {
    initRenderThread()
    setupVulkanManagerUnavailable()
    assertFalse(renderThread.prepareRendererForTest())

    renderThread.resize(800, 600)

    verifyNo { vulkanManager.resize(any(), any()) }
  }

  @Test
  fun cachedResizeAppliedWhenVulkanManagerBecomesAvailable() {
    initRenderThread()
    setupVulkanManagerUnavailable()
    renderThread.prepareRendererForTest()
    renderThread.resize(800, 600)

    setupVulkanManagerAvailable()
    renderThread.prepareRendererForTest()

    verifyOnce { vulkanManager.resize(800, 600) }
  }

  @Test
  fun lastResizeWinsWhenMultipleCached() {
    initRenderThread()
    setupVulkanManagerUnavailable()
    renderThread.prepareRendererForTest()

    renderThread.resize(800, 600)
    renderThread.resize(1024, 768)
    renderThread.resize(1920, 1080)

    setupVulkanManagerAvailable()
    renderThread.prepareRendererForTest()

    verifyOnce { vulkanManager.resize(1920, 1080) }
    verifyNo { vulkanManager.resize(800, 600) }
    verifyNo { vulkanManager.resize(1024, 768) }
  }

  @Test
  fun cachedResizeClearedAfterApplying() {
    initRenderThread()
    setupVulkanManagerUnavailable()
    renderThread.prepareRendererForTest()
    renderThread.resize(800, 600)

    setupVulkanManagerAvailable()
    renderThread.prepareRendererForTest()
    verifyOnce { vulkanManager.resize(800, 600) }

    renderThread.prepareRendererForTest()
    verify(exactly = 1) { vulkanManager.resize(800, 600) }
  }

  @Test
  fun noCachedResizeWhenNeverResizedBeforeVulkanManager() {
    initRenderThread()
    setupVulkanManagerAvailable()
    renderThread.prepareRendererForTest()

    verifyNo { vulkanManager.resize(any(), any()) }
  }

  @Test
  fun resizeAfterVulkanManagerAvailableGoesDirectly() {
    initRenderThread()
    setupVulkanManagerAvailable()
    renderThread.prepareRendererForTest()

    renderThread.resize(800, 600)
    renderThread.resize(1024, 768)

    verifyOrder {
      vulkanManager.resize(800, 600)
      vulkanManager.resize(1024, 768)
    }
  }

  @Test
  fun surfaceArrivesBeforeSetMap_renderingDeferred() {
    initRenderThread()
    every { mapboxRenderer.map } returns null
    provideValidSurface()
    verifyNo { mapboxRenderer.createRenderer() }
    assertTrue(renderThread.surface?.isValid == true)
  }

  @Test
  fun setMapTriggersRenderSetup_afterSurfaceCached() {
    initRenderThread()
    every { mapboxRenderer.map } returns null
    provideValidSurface()
    verifyNo { mapboxRenderer.createRenderer() }

    setupVulkanManagerAvailable()
    renderThread.onMapSet()
    idleHandler()

    verifyOnce { mapboxRenderer.createRenderer() }
    verifyOnce { mapboxRenderer.onSurfaceChanged(100, 100) }
  }

  @Test
  fun setMapBeforeSurface_normalFlow() {
    initRenderThread()
    setupVulkanManagerAvailable()
    provideValidSurface()

    verifyOnce { mapboxRenderer.createRenderer() }
    verifyOnce { mapboxRenderer.onSurfaceChanged(100, 100) }
  }

  @Test
  fun vulkanNotSupported_rendererNotCreated() {
    initRenderThread()
    setupVulkanManagerUnavailable()
    provideValidSurface()

    verifyNo { mapboxRenderer.createRenderer() }
  }

  @Test
  fun onMapSetNoOp_whenSurfaceNotAvailable() {
    initRenderThread()
    every { mapboxRenderer.map } returns null

    setupVulkanManagerAvailable()
    renderThread.onMapSet()
    idleHandler()

    verifyNo { mapboxRenderer.createRenderer() }
  }

  @Test
  fun onMapSetNoOp_whenRenderThreadAlreadyPrepared() {
    initRenderThread()
    setupVulkanManagerAvailable()
    provideValidSurface()
    verifyOnce { mapboxRenderer.createRenderer() }

    renderThread.onMapSet()
    idleHandler()

    verifyOnce { mapboxRenderer.createRenderer() }
  }

  @Test
  fun surfaceInvalidatedBeforeSetMap_onMapSetNoOp() {
    initRenderThread()
    every { mapboxRenderer.map } returns null
    provideValidSurface()

    every { surface.isValid } returns false

    setupVulkanManagerAvailable()
    renderThread.onMapSet()
    idleHandler()

    verifyNo { mapboxRenderer.createRenderer() }
  }

  @Test
  fun renderEventAfterSurfaceDestroyedDoesNotReattach() {
    initRenderThread()
    setupVulkanManagerAvailable()
    provideValidSurface()

    renderThread.onSurfaceDestroyed()
    idleHandler()
    renderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()

    // the render event must not resurrect rendering onto the destroyed surface:
    // one init from surface creation, none after teardown
    verifyOnce { vulkanManager.init(any()) }
  }

  @Test
  fun surfaceCreatedAfterSurfaceDestroyedRecovers() {
    initRenderThread()
    setupVulkanManagerAvailable()
    provideValidSurface()

    renderThread.onSurfaceDestroyed()
    idleHandler()
    val newSurface = mockk<Surface>(relaxUnitFun = true)
    every { newSurface.isValid } returns true
    renderThread.onSurfaceCreated(newSurface, 100, 100)
    idleHandler()

    // teardown must not latch rendering off: the new surface attaches normally
    verify(exactly = 2) { vulkanManager.init(any()) }
    // recovery deliberately keeps the pre-fix full-rebuild path: the kept stale surface
    // reference makes processAndroidSurface() release everything (releaseAll) before
    // attaching the new surface, so the native renderer is recreated
    verify(exactly = 2) { mapboxRenderer.createRenderer() }
    verifyOnce { mapboxRenderer.destroyRenderer() }
  }

  @Test
  fun onMapSetAfterSurfaceDestroyedDoesNotReattach() {
    initRenderThread()
    setupVulkanManagerAvailable()
    provideValidSurface()

    renderThread.onSurfaceDestroyed()
    idleHandler()
    renderThread.onMapSet()
    idleHandler()

    // one init from surface creation, none from onMapSet after teardown: the kept
    // surface reference is stale (isValid may still be true) and must not be re-attached
    verifyOnce { vulkanManager.init(any()) }
  }

  @Test
  @OptIn(com.mapbox.maps.MapboxExperimental::class)
  fun renderWithWidgetsSyncsAndRenders() {
    initRenderThread()
    every { fpsManager.preRender(any(), any()) } returns true
    val mockImage = mockk<com.mapbox.maps.Image>(relaxed = true)
    val widgetRenderer = MapboxVkWidgetRenderer(bitmapConverter = { mockImage })
    val surfaceProcessingLock = ReentrantLock()
    renderThread = VulkanMapboxRenderThread(
      mapboxRenderer = mapboxRenderer,
      antialiasingSampleCount = 1,
      handlerThread = renderHandlerThread,
      fpsManager = fpsManager,
      surfaceProcessingLock = surfaceProcessingLock,
      createCondition = surfaceProcessingLock.newCondition(),
      destroyCondition = surfaceProcessingLock.newCondition(),
      mapboxThread = mapboxThreadProvider.getOrCreate(),
      mapboxWidgetRenderer = widgetRenderer,
    )
    setupVulkanManagerAvailable()
    provideValidSurface()

    val bitmap = android.graphics.Bitmap.createBitmap(20, 10, android.graphics.Bitmap.Config.ARGB_8888)
    val widget = com.mapbox.maps.renderer.widget.BitmapWidget(bitmap = bitmap)
    renderThread.addWidget(widget)

    renderThread.doFrame(0L)

    verifyOrder {
      vulkanManager.setWidgetImage(1L, mockImage)
      vulkanManager.setWidgetTransform(1L, 10f, 5f, 20f, 10f, 0f)
      vulkanManager.render(any())
    }

    assertTrue(renderThread.removeWidget(widget))
    renderThread.doFrame(16_000_000L)

    verifyOrder {
      vulkanManager.removeWidget(1L)
      vulkanManager.render(any())
    }
  }

  // ---- Vulkan snapshot dispatch (real MapboxRenderer + real render thread, mocked IVulkanManager) ----

  private val callLog = mutableListOf<String>()

  // 2x2 RGBA, rows top-down: red, green / blue, white; alpha 255
  private val rgbaPayloadBytes = byteArrayOf(
    -1, 0, 0, -1, 0, -1, 0, -1,
    0, 0, -1, -1, -1, -1, -1, -1,
  )

  private fun rgbaPayload(): Image {
    val buffer = ByteBuffer.allocateDirect(rgbaPayloadBytes.size).apply { put(rgbaPayloadBytes); rewind() }
    return Image(2, 2, DataRef(buffer))
  }

  private val pendingSnapshotCallbacks = mutableListOf<VulkanSnapshotCallback>()

  /**
   * Mocks the native manager: a request is rejected with [requestError] if set, otherwise it is
   * completed with [result] after the next frame, as the native manager does after `render()`.
   */
  private fun setupSnapshotRenderer(
    requestError: String? = null,
    result: Expected<String, Image> = ExpectedFactory.createValue(rgbaPayload()),
  ) {
    initRenderThread(useRealRenderer = true)
    callLog.clear()
    pendingSnapshotCallbacks.clear()
    every { vulkanManager.render(any()) } answers {
      callLog.add("frame")
      val callbacks = pendingSnapshotCallbacks.toList()
      pendingSnapshotCallbacks.clear()
      callbacks.forEach {
        callLog.add("callback")
        it.run(result)
      }
    }
    every { vulkanManager.snapshot(any()) } answers {
      callLog.add("snapshot")
      val callback = firstArg<VulkanSnapshotCallback>()
      if (requestError != null) {
        callback.run(ExpectedFactory.createError(requestError))
      } else {
        pendingSnapshotCallbacks.add(callback)
      }
    }
    provideValidSurface()
    mapboxRenderer.readyForSnapshot.set(true)
  }

  private fun assertRgbaPayloadBitmap(bitmap: Bitmap?) {
    assertNotNull(bitmap)
    assertEquals(2, bitmap!!.width)
    assertEquals(2, bitmap.height)
    // Bytes, not getPixel(): how Robolectric's native Bitmap decodes ARGB_8888 memory can differ per host OS.
    val bytes = ByteBuffer.allocate(bitmap.byteCount).also { bitmap.copyPixelsToBuffer(it) }.array()
    assertArrayEquals(rgbaPayloadBytes, bytes)
  }

  private fun takeAsyncSnapshot(): Pair<AtomicReference<Bitmap?>, AtomicBoolean> {
    val result = AtomicReference<Bitmap?>(null)
    val called = AtomicBoolean(false)
    mapboxRenderer.snapshot {
      result.set(it)
      called.set(true)
    }
    idleHandler(200)
    return result to called
  }

  /** Runs the blocking snapshot() on its own thread; the paused render looper is idled from here. */
  private fun startSyncSnapshot(result: AtomicReference<Bitmap?>): Thread =
    Thread { result.set(mapboxRenderer.snapshot()) }.apply { start() }

  private fun idleUntilFinished(thread: Thread) {
    repeat(100) {
      thread.join(20)
      if (!thread.isAlive) return
      idleHandler(50)
    }
    thread.join()
  }

  @Test
  fun vulkanSnapshotListenerGetsBitmapFromRenderedFrame() {
    setupSnapshotRenderer()

    val (result, called) = takeAsyncSnapshot()

    assertTrue(called.get())
    assertRgbaPayloadBitmap(result.get())
    assertNull(mapboxRenderer.pixelReader)
    // the request is made between frames and completed right after the next frame was drawn
    assertEquals(listOf("snapshot", "frame", "callback"), callLog.takeLast(3))
  }

  @Test
  fun vulkanSnapshotListenerGetsNullWhenPrepareFails() {
    setupSnapshotRenderer(requestError = "not supported")

    val (result, called) = takeAsyncSnapshot()

    assertTrue(called.get())
    assertNull(result.get())
    assertFalse(callLog.contains("callback"))
  }

  @Test
  fun vulkanSnapshotListenerGetsNullWhenReadReturnsNothing() {
    setupSnapshotRenderer(result = ExpectedFactory.createError("frame was not presented"))

    val (result, called) = takeAsyncSnapshot()

    assertTrue(called.get())
    assertNull(result.get())
  }

  @Test
  fun vulkanSnapshotListenerGetsNullAndNoFrameIsRequestedWhenTheRequestThrows() {
    setupSnapshotRenderer()
    every { vulkanManager.snapshot(any()) } throws RuntimeException("request failed")
    idleHandler(200)
    callLog.clear()

    val (result, called) = takeAsyncSnapshot()

    assertTrue(called.get())
    assertNull(result.get())
    assertFalse(callLog.contains("frame"))
  }

  @Test
  fun vulkanSnapshotListenersRequestedBeforeTheSameFrameAllGetBitmaps() {
    setupSnapshotRenderer()
    val first = AtomicReference<Bitmap?>(null)
    val second = AtomicReference<Bitmap?>(null)

    mapboxRenderer.snapshot { first.set(it) }
    mapboxRenderer.snapshot { second.set(it) }
    idleHandler(200)

    assertRgbaPayloadBitmap(first.get())
    assertRgbaPayloadBitmap(second.get())
  }

  @Test
  fun vulkanSnapshotListenerExceptionDoesNotReachTheNativeCallback() {
    setupSnapshotRenderer()

    mapboxRenderer.snapshot { throw RuntimeException("listener failed") }
    idleHandler(200)

    // the mocked native render() would have thrown if the exception had reached the callback caller
    assertTrue(callLog.contains("callback"))
  }

  @Test
  fun vulkanSnapshotListenerGetsNullWhenNotReady() {
    setupSnapshotRenderer()
    mapboxRenderer.readyForSnapshot.set(false)

    val (result, called) = takeAsyncSnapshot()

    assertTrue(called.get())
    assertNull(result.get())
    assertFalse(callLog.contains("snapshot"))
  }

  @Test
  fun vulkanSyncSnapshotReturnsBitmapFromRenderedFrame() {
    setupSnapshotRenderer()
    val result = AtomicReference<Bitmap?>(null)

    idleUntilFinished(startSyncSnapshot(result))

    assertRgbaPayloadBitmap(result.get())
    assertNull(mapboxRenderer.pixelReader)
  }

  @Test
  fun vulkanSyncSnapshotReturnsNullWhenPrepareFails() {
    setupSnapshotRenderer(requestError = "not supported")
    val result = AtomicReference<Bitmap?>(null)

    idleUntilFinished(startSyncSnapshot(result))

    assertNull(result.get())
  }

  @Test
  fun vulkanSyncSnapshotReturnsNullWhenReadReturnsNothing() {
    setupSnapshotRenderer(result = ExpectedFactory.createError("frame was not presented"))
    val result = AtomicReference<Bitmap?>(null)

    idleUntilFinished(startSyncSnapshot(result))

    assertNull(result.get())
  }

  @Test
  fun vulkanSyncSnapshotTimesOutAfterOneSecondAndNextCallSucceeds() {
    setupSnapshotRenderer()
    val first = AtomicReference<Bitmap?>(null)
    Shadows.shadowOf(renderHandlerThread.handler?.looper).pause()

    // render looper is paused, so the read cannot complete within the 1s wait
    val started = System.nanoTime()
    val firstThread = startSyncSnapshot(first)
    firstThread.join(5000)
    val elapsedMs = (System.nanoTime() - started) / 1_000_000

    assertFalse(firstThread.isAlive)
    assertNull(first.get())
    assertTrue("returned after ${elapsedMs}ms", elapsedMs in 900..4000)

    val second = AtomicReference<Bitmap?>(null)
    idleUntilFinished(startSyncSnapshot(second))

    assertRgbaPayloadBitmap(second.get())
  }
}