package com.mapbox.maps.renderer

import android.opengl.EGL14
import android.opengl.EGLContext
import android.util.Log
import android.view.Surface
import com.mapbox.bindgen.ExpectedFactory
import com.mapbox.bindgen.Value
import com.mapbox.common.SettingsService
import com.mapbox.common.SettingsServiceFactory
import com.mapbox.common.SettingsServiceStorageType
import com.mapbox.common.mapboxThreadProvider
import com.mapbox.countDownEvery
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.MapboxThreadProviderTestRule
import com.mapbox.maps.logE
import com.mapbox.maps.logI
import com.mapbox.maps.logW
import com.mapbox.maps.renderer.MapboxRenderThread.Companion.RETRY_DELAY_MS
import com.mapbox.maps.renderer.egl.EGLCore
import com.mapbox.maps.renderer.gl.TextureRenderer
import com.mapbox.maps.shadows.ShadowLogThrottler
import com.mapbox.maps.shadows.ShadowSettingsService
import com.mapbox.maps.shadows.ShadowSettingsServiceFactory
import com.mapbox.maps.viewannotation.ViewAnnotationUpdateMode
import com.mapbox.verifyNo
import com.mapbox.verifyOnce
import com.mapbox.waitZeroCounter
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.Condition
import java.util.concurrent.locks.ReentrantLock

@RunWith(RobolectricTestRunner::class)
@Config(
  shadows = [
    ShadowLogThrottler::class,
    ShadowSettingsServiceFactory::class,
    ShadowSettingsService::class
  ]
)
@LooperMode(LooperMode.Mode.PAUSED)
class GLMapboxRenderThreadTest {

  @get:Rule
  val mapboxThreadProviderTestRule = MapboxThreadProviderTestRule()

  private lateinit var mapboxRenderThread: MapboxRenderThread
  private lateinit var mapboxRenderer: MapboxRenderer
  private lateinit var mapboxWidgetRenderer: MapboxWidgetRenderer
  private lateinit var eglCore: EGLCore
  private lateinit var renderHandlerThread: RenderHandlerThread
  private lateinit var textureRenderer: TextureRenderer
  private lateinit var surface: Surface
  private lateinit var fpsManager: FpsManager
  private lateinit var destroyCondition: Condition
  private val loggedWarnings = mutableListOf<String>()

  private fun initRenderThread(mapboxRenderer: MapboxRenderer = mockk(relaxUnitFun = true)) {
    this.mapboxRenderer = mapboxRenderer
    mockkStatic(SettingsServiceFactory::class)
    every { SettingsServiceFactory.getInstance(any()) } returns mockk<SettingsService> {
      every { get(any(), any()) } answers { ExpectedFactory.createValue(secondArg()) }
    }
    mockEglCore()
    mockWidgetRenderer()
    renderHandlerThread = RenderHandlerThread(mapName = "")
    textureRenderer = mockk(relaxed = true)
    fpsManager = mockk(relaxUnitFun = true)
    every { fpsManager.preRender(any()) } returns true
    val surfaceProcessingLock = ReentrantLock()
    destroyCondition = spyk(surfaceProcessingLock.newCondition())
    mapboxRenderThread = GLMapboxRenderThread(
      mapboxRenderer,
      mapboxWidgetRenderer,
      renderHandlerThread,
      eglCore,
      fpsManager,
      textureRenderer,
      surfaceProcessingLock,
      createCondition = surfaceProcessingLock.newCondition(),
      destroyCondition = destroyCondition,
      mapboxThread = mapboxThreadProvider.getOrCreate(),
    )
    renderHandlerThread.start(mapboxRenderThread.handlerCallback)
    mockkStatic("com.mapbox.maps.MapboxLogger")
    ShadowLog.stream = System.out
    mockRenderLoopWatchdogEnabled(enabled = false)
    every { logE(any(), any()) } answers { Log.e(firstArg(), secondArg()) }
    every { logW(any(), any()) } answers { loggedWarnings.add(secondArg()); Log.e(firstArg(), secondArg()) }
    every { logI(any(), any()) } answers { Log.i(firstArg(), secondArg()) }
    every { logI(any(), any(), any()) } answers { Log.i(firstArg(), secondArg()) }
  }

  private fun mockRenderLoopWatchdogEnabled(enabled: Boolean) {
    every { SettingsServiceFactory.getInstance(SettingsServiceStorageType.NON_PERSISTENT) } returns mockk(relaxed = true) {
      every { get("com.mapbox.maps.android.renderLoopWatchdogEnabled", Value(false)) } returns mockk() {
        every { getValue() } returns Value(enabled)
      }
    }
  }

  private fun mockSurface() {
    surface = mockk()
    every { surface.isValid } returns true
    every { surface.release() } just Runs
  }

  private fun mockWidgetRenderer() {
    mapboxWidgetRenderer = mockk(relaxUnitFun = true)
    every { mapboxWidgetRenderer.getTexture() } returns 0
    every { mapboxWidgetRenderer.hasTexture() } returns false
    every { mapboxWidgetRenderer.needRender } returns false
    every { mapboxWidgetRenderer.hasWidgets() } returns false
  }

  private fun mockEglCore() {
    eglCore = mockk(relaxUnitFun = true)
    every { eglCore.eglNoSurface } returns mockk()
    every { eglCore.eglContext } returns mockk()
    every { eglCore.prepareEgl() } returns true
    every { eglCore.createWindowSurface(any()) } returns mockk(relaxed = true)
    every { eglCore.makeNothingCurrent() } returns true
    every { eglCore.makeCurrent(any()) } returns true
    every { eglCore.swapBuffers(any()) } returns EGL14.EGL_SUCCESS
  }

  private fun pauseHandler() = Shadows.shadowOf(renderHandlerThread.handler?.looper).pause()

  /**
   * advances system clock by [millis] and executes all the tasks posted by the advanced time
   * by default millis = 0 (e.g. only tasks posted without delay are executed)
   */
  private fun idleHandler(
    millis: Long = 0L
  ) = Shadows.shadowOf(renderHandlerThread.handler?.looper).idleFor(millis, TimeUnit.MILLISECONDS)

  private fun provideValidSurface() {
    mockSurface()
    mapboxRenderThread.onSurfaceCreated(surface, 1, 1)
    idleHandler()
  }

  private fun mockCountdownRunnable(latch: CountDownLatch) =
    mockk<Runnable>(relaxUnitFun = true).also {
      every { it.run() } answers { latch.countDown() }
    }

  @Before
  fun setup() {
    mockkStatic(SettingsServiceFactory::class)
  }

  @After
  fun cleanup() {
    cleanupShadows()
    renderHandlerThread.stop()
    unmockkStatic("com.mapbox.maps.MapboxLogger")
    unmockkStatic(SettingsServiceFactory::class)
    unmockkAll()
  }

  @Test
  fun onSurfaceCreatedTest() {
    initRenderThread()
    provideValidSurface()
    verifyOnce {
      mapboxRenderer.createRenderer()
      eglCore.makeNothingCurrent()
      mapboxRenderer.onSurfaceChanged(1, 1)
    }
  }

  @Test
  fun onInvalidEglSurfaceNotCreateRenderer() {
    initRenderThread()
    every { eglCore.createWindowSurface(any()) } returns eglCore.eglNoSurface
    provideValidSurface()
    verifyNo {
      mapboxRenderer.createRenderer()
      mapboxRenderer.onSurfaceChanged(1, 1)
    }
  }

  @Test
  fun onInvalidSurfaceNotInitNativeRenderer() {
    initRenderThread()
    val surface = mockk<Surface>()
    every { surface.isValid } returns false
    mapboxRenderThread.onSurfaceCreated(surface, 1, 1)
    idleHandler()
    verifyNo {
      mapboxRenderer.createRenderer()
      mapboxRenderer.onSurfaceChanged(1, 1)
    }
  }

  @Test
  fun onEglCorePrepareFailNotInitNativeRenderer() {
    initRenderThread()
    every { eglCore.prepareEgl() } returns false
    provideValidSurface()
    verifyNo {
      mapboxRenderer.createRenderer()
      mapboxRenderer.onSurfaceChanged(1, 1)
    }
  }

  @Test
  fun onMakeCurrentErrorNotInitNativeRenderer() {
    initRenderThread()
    every { eglCore.makeCurrent(any()) } returns false
    provideValidSurface()
    verifyNo {
      mapboxRenderer.createRenderer()
      mapboxRenderer.onSurfaceChanged(1, 1)
    }
  }

  @Test
  fun onSurfaceSizeChangedTest() {
    initRenderThread()
    provideValidSurface()
    pauseHandler()
    mapboxRenderThread.onSurfaceSizeChanged(2, 2)
    idleHandler()
    verifyOnce {
      mapboxRenderer.createRenderer()
      mapboxRenderer.onSurfaceChanged(1, 1)
      mapboxRenderer.onSurfaceChanged(2, 2)
    }
  }

  @Test
  fun onSurfaceSizeChangedWhileBusyTest() {
    val mapboxRenderer: MapboxRenderer = mockk(relaxUnitFun = true)
    initRenderThread(mapboxRenderer)
    provideValidSurface()
    pauseHandler()
    mapboxRenderThread.onSurfaceSizeChanged(2, 2)
    mapboxRenderThread.onSurfaceSizeChanged(1, 1)
    idleHandler()
    verifyOrder {
      mapboxRenderer.createRenderer()
      mapboxRenderer.onSurfaceChanged(1, 1)
      mapboxRenderer.onSurfaceChanged(2, 2)
      mapboxRenderer.onSurfaceChanged(1, 1)
    }
  }

  @Test
  fun onSurfaceSizeChangedSameSizeTest() {
    initRenderThread()
    provideValidSurface()
    pauseHandler()
    mapboxRenderThread.onSurfaceSizeChanged(1, 1)
    idleHandler()
    verifyOnce {
      mapboxRenderer.createRenderer()
      mapboxRenderer.onSurfaceChanged(1, 1)
    }
  }

  @Test
  fun onSurfaceWithActivityDestroyedAfterSurfaceTest() {
    initRenderThread()
    provideValidSurface()
    waitZeroCounter {
      countDownEvery { mapboxRenderer.destroyRenderer() }
      mapboxRenderThread.onSurfaceDestroyed()
      mapboxRenderThread.destroy()
    }
    verifyOnce { eglCore.release() }
    verifyOnce { mapboxRenderer.destroyRenderer() }
    verifyOnce { fpsManager.destroy() }
    assertFalse(renderHandlerThread.isRunning)
  }

  @Test
  fun onSurfaceWithActivityDestroyedBeforeSurfaceTest() {
    initRenderThread()
    provideValidSurface()
    waitZeroCounter {
      countDownEvery { mapboxRenderer.destroyRenderer() }
      mapboxRenderThread.destroy()
      mapboxRenderThread.onSurfaceDestroyed()
    }
    verifyOnce { eglCore.release() }
    verifyOnce { mapboxRenderer.destroyRenderer() }
    verifyOnce { fpsManager.destroy() }
    assertFalse(renderHandlerThread.isRunning)
  }

  @Test
  fun onDrawFrameSeparateRequestRender() {
    initRenderThread()
    provideValidSurface()
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    // one swap buffer for surface creation, two for not squashed render requests
    verify(exactly = 3) {
      eglCore.swapBuffers(any())
    }
    // make EGL context current only once when creating surface
    verifyOnce {
      eglCore.makeNothingCurrent()
    }
  }

  @Test
  fun renderLoopWatchdogReportsStallWithoutInterfering() {
    initRenderThread()
    mockRenderLoopWatchdogEnabled(enabled = true)
    provideValidSurface()
    // Simulate a platform that never delivers the VSYNC callback to the render thread.
    ShadowChoreographer.setPostFrameCallbackDelay(Int.MAX_VALUE)
    pauseHandler()
    mapboxRenderThread.resume()
    // resume() requests a frame; prepareRenderFrame runs on the render thread and arms the callback
    idleHandler()
    assertTrue(mapboxRenderThread.awaitingNextVsync)
    val frameCountBefore = mapboxRenderThread.frameCount
    val requestStamp = mapboxRenderThread.frameRequestedUptimeMs
    // Let the watchdog tick past the stall threshold on the main thread. No frame completed.
    ShadowLooper.idleMainLooper(
      MapboxRenderThread.RENDER_STALL_THRESHOLD_MS + MapboxRenderThread.RENDER_WATCHDOG_INTERVAL_MS,
      TimeUnit.MILLISECONDS
    )
    // exactly one report: the second tick inside the stall falls within the log interval
    assertEquals(1, loggedWarnings.count { it.startsWith("Render loop stall: frame pending") })
    // diagnostic only: the pending frame and the render thread are left untouched
    idleHandler()
    assertEquals(frameCountBefore, mapboxRenderThread.frameCount)
    assertTrue(mapboxRenderThread.awaitingNextVsync)
    assertEquals(requestStamp, mapboxRenderThread.frameRequestedUptimeMs)
    // once VSYNC flows again a frame completes and the watchdog reports recovery. The original
    // callback armed under Int.MAX_VALUE never fires, so force a fresh one at a normal delay.
    ShadowChoreographer.setPostFrameCallbackDelay(16)
    mapboxRenderThread.awaitingNextVsync = false
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler(16)
    ShadowLooper.idleMainLooper(MapboxRenderThread.RENDER_WATCHDOG_INTERVAL_MS, TimeUnit.MILLISECONDS)
    assertEquals(1, loggedWarnings.count { it.startsWith("Render loop recovered after") })
    mapboxRenderThread.pause()
  }

  @Test
  fun renderLoopWatchdogStaysQuietWhileFramesComplete() {
    initRenderThread()
    mockRenderLoopWatchdogEnabled(enabled = true)
    provideValidSurface()
    val choreographerCallbackDelayMs = 16L
    ShadowChoreographer.setPostFrameCallbackDelay(choreographerCallbackDelayMs.toInt())
    pauseHandler()
    mapboxRenderThread.resume()
    // Frames keep completing on the render thread while the watchdog ticks on the main thread.
    repeat(5) {
      mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
      idleHandler(choreographerCallbackDelayMs)
      ShadowLooper.idleMainLooper(MapboxRenderThread.RENDER_WATCHDOG_INTERVAL_MS, TimeUnit.MILLISECONDS)
    }
    assertTrue(mapboxRenderThread.frameCount >= 5)
    assertTrue(loggedWarnings.none { it.startsWith("Render loop stall") })
    mapboxRenderThread.pause()
  }

  @Test
  fun renderLoopWatchdogNotRunningWhilePaused() {
    initRenderThread()
    mockRenderLoopWatchdogEnabled(enabled = true)
    provideValidSurface()
    ShadowChoreographer.setPostFrameCallbackDelay(Int.MAX_VALUE)
    pauseHandler()
    // watchdog started by resume(), a frame is requested and never completes ...
    mapboxRenderThread.resume()
    idleHandler()
    assertTrue(mapboxRenderThread.awaitingNextVsync)
    // ... but the map is paused before the threshold elapses: the watchdog must stop.
    mapboxRenderThread.pause()
    ShadowLooper.idleMainLooper(
      MapboxRenderThread.RENDER_STALL_THRESHOLD_MS * 3,
      TimeUnit.MILLISECONDS
    )
    assertTrue(loggedWarnings.none { it.startsWith("Render loop stall") })
  }

  @Test
  fun needViewAnnotationSyncMapSynchronized() {
    initRenderThread()
    provideValidSurface()
    val choreographerCallbackDelayMs = 16L
    // static method so does not matter which thread is called from -
    // we need this interval for our render thread
    ShadowChoreographer.setPostFrameCallbackDelay(choreographerCallbackDelayMs.toInt())
    pauseHandler()
    mapboxRenderThread.viewAnnotationMode = ViewAnnotationUpdateMode.MAP_SYNCHRONIZED
    mapboxRenderThread.needViewAnnotationSync = true
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler(choreographerCallbackDelayMs)
    // buffers are already swapped once when surface was created
    // they should not be swapped this frame N, they need to be swapped next frame N+1
    verifyOnce {
      eglCore.swapBuffers(any())
    }
    // we need another explicit IDLE call as we're performing Choreographer.getInstance().postFrameCallback
    // inside doFrame we're already executing
    idleHandler(choreographerCallbackDelayMs)
    // we swap buffers for frame N+1
    verify(exactly = 2) {
      eglCore.swapBuffers(any())
    }
  }

  @Test
  fun needViewAnnotationSyncMapFixedDelay() {
    initRenderThread()
    provideValidSurface()
    val choreographerCallbackDelayMs = 16L
    // static method so does not matter which thread is called from -
    // we need this interval for our render thread
    ShadowChoreographer.setPostFrameCallbackDelay(choreographerCallbackDelayMs.toInt())
    pauseHandler()
    mapboxRenderThread.viewAnnotationMode = ViewAnnotationUpdateMode.MAP_FIXED_DELAY
    mapboxRenderThread.needViewAnnotationSync = true
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler(choreographerCallbackDelayMs)
    // buffers are already swapped once when surface was created
    // they should be swapped on this frame N
    verify(exactly = 2) {
      eglCore.swapBuffers(any())
    }
    // we need another explicit IDLE call to make sure we don't have anything scheduled
    idleHandler(choreographerCallbackDelayMs)
    // count should be the same as we already swapped buffers for frame N
    verify(exactly = 2) {
      eglCore.swapBuffers(any())
    }
  }

  @Test
  fun onDrawFrameSquashedRequestRender() {
    initRenderThread()
    provideValidSurface()
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    // one swap buffer for surface creation, 2 render requests squash in one swap buffers call
    verify(exactly = 2) {
      eglCore.swapBuffers(any())
    }
  }

  @Test
  @OptIn(MapboxExperimental::class)
  fun doFrameWiresPacingAndMissedRenderCountsIntoRecorder() {
    initRenderThread()
    provideValidSurface()
    // the shared initRenderThread() stub only covers preRender(any(), eq(false)); a started
    // recorder makes MapboxRenderThread pass recorderStarted = true, which needs its own stub
    every { fpsManager.preRender(any(), true) } returns true
    every { fpsManager.skippedNow } returns 2
    every { fpsManager.pacingSkipsNow } returns 1
    every { fpsManager.missedMapRenderFramesNow } returns 3
    val recorder = mapboxRenderThread.renderThreadStatsRecorder
    recorder.start()
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    val stats = recorder.stop()
    assertEquals(2L, stats.totalSkippedVsync)
    assertEquals(1L, stats.pacedSkippedVsync)
    assertEquals(3L, stats.missedMapRenderFrames)
  }

  @Test
  fun setUserRefreshRateTest() {
    initRenderThread()
    val userRefreshRate = 30
    mapboxRenderThread.setUserRefreshRate(userRefreshRate)
    idleHandler()
    verifyOnce {
      fpsManager.setUserRefreshRate(userRefreshRate)
    }
  }

  @Test
  fun pauseTest() {
    initRenderThread()
    provideValidSurface()
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    mapboxRenderThread.pause()
    idleHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    // one swap buffer for surface creation, one request render after pause is omitted
    verify(exactly = 2) {
      eglCore.swapBuffers(any())
    }
  }

  @Test
  fun resumeTestWithRequestRenderAtPause() {
    initRenderThread()
    provideValidSurface()
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    mapboxRenderThread.pause()
    idleHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    mapboxRenderThread.resume()
    idleHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    // render requests after pause do not swap buffer, we do it on resume if needed once
    verify(exactly = 4) {
      eglCore.swapBuffers(any())
    }
  }

  @Test
  fun resumeTestWithoutRequestRenderAtPause() {
    initRenderThread()
    provideValidSurface()
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    mapboxRenderThread.pause()
    idleHandler()
    mapboxRenderThread.resume()
    idleHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    // we always do extra render call on resume
    verify(exactly = 4) {
      eglCore.swapBuffers(any())
    }
  }

  /**
   * Test to validate that main thread is not locked when render thread destroy is run
   * asynchronously.
   */
  @Test
  fun destroySurfaceDestroyedBeforeTest() {
    initRenderThread()
    provideValidSurface()
    mapboxRenderThread.onSurfaceDestroyed()
    // Call `onSurfaceDestroyed` first so `destroy` can perform asynchronous clean up
    mapboxRenderThread.destroy()
    // we firstly release the lock and clean up async
    verifyOrder {
      destroyCondition.signal()
      mapboxRenderer.destroyRenderer()
      mapboxRenderer.map = null
    }
  }

  /**
   * Validate that `onSurfaceCreated` does not hang in main thread if render thread is destroyed
   * asynchronously
   */
  @Test
  fun surfaceCreatedDuringDestroyTest() {
    initRenderThread()
    provideValidSurface()
    mapboxRenderThread.onSurfaceDestroyed()
    mapboxRenderThread.destroy()
    val someSurface = mockk<Surface>()
    every { surface.isValid } returns true
    every { surface.release() } just Runs
    mapboxRenderThread.onSurfaceCreated(someSurface, 1, 1)
    verifyOnce {
      mapboxRenderer.onSurfaceChanged(any(), any())
    }
    // we firstly release the lock and clean up async
    verifyOrder {
      destroyCondition.signal()
      mapboxRenderer.destroyRenderer()
      mapboxRenderer.map = null
    }
  }

  @Test
  fun surfaceDestroyedDuringDestroyTest() {
    initRenderThread()
    provideValidSurface()
    mapboxRenderThread.onSurfaceDestroyed()
    mapboxRenderThread.destroy()
    mapboxRenderThread.onSurfaceDestroyed()
    verify(exactly = 2) {
      eglCore.releaseSurface(any())
    }
    // we firstly release the lock and clean up async
    verifyOrder {
      destroyCondition.signal()
      mapboxRenderer.destroyRenderer()
      mapboxRenderer.map = null
    }
  }

  @Test
  fun noSurfaceDestroyedBeforeDestroyTest() {
    initRenderThread()
    provideValidSurface()
    mapboxRenderThread.destroy()
    // lock is held until render thread cleans up and stops itself
    verifyOrder {
      mapboxRenderer.destroyRenderer()
      mapboxRenderer.map = null
      destroyCondition.signal()
    }
  }

  @Test
  fun destroySurfaceNotProvidedTest() {
    initRenderThread()
    mapboxRenderThread.destroy()
    // as no surface was provided, we did not either create nor destroy native renderer
    verifyNo { mapboxRenderer.createRenderer() }
    verifyNo { mapboxRenderer.destroyRenderer() }
    // when native renderer was not created - destroy async
    verifyOrder {
      destroyCondition.signal()
      mapboxRenderer.map = null
    }
  }

  @Test
  fun destroySurfaceNotProvidedClearsRenderEventQueueTest() {
    initRenderThread()
    val runnable = mockk<Runnable>(relaxUnitFun = true)
    // simulate a RenderEvent that got queued (e.g. from an onSizeChanged call) before the
    // native renderer was ever created
    mapboxRenderThread.renderEventQueue.add(RenderEvent(runnable, true))
    assertEquals(1, mapboxRenderThread.renderEventQueue.size)
    mapboxRenderThread.destroy()
    // as no surface was provided, we did not either create nor destroy native renderer...
    verifyNo { mapboxRenderer.createRenderer() }
    verifyNo { mapboxRenderer.destroyRenderer() }
    // ...but the queue must still be cleared, otherwise the queued RenderEvent's runnable
    // (and everything it captures) would be retained forever.
    assert(mapboxRenderThread.renderEventQueue.isEmpty())
  }

  @Test
  fun queueRenderEventTest() {
    initRenderThread()
    provideValidSurface()
    val runnable = mockk<Runnable>(relaxUnitFun = true)
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(
      RenderEvent(
        runnable,
        true,
      )
    )
    assertEquals(1, mapboxRenderThread.renderEventQueue.size)
    idleHandler()
    assert(mapboxRenderThread.renderEventQueue.isEmpty())
    verifyOnce { runnable.run() }
    // one swap buffer from surface creation, one for custom event
    verify(exactly = 2) {
      eglCore.swapBuffers(any())
    }
  }

  @Test
  fun queueNonRenderEventTestNoVsync() {
    initRenderThread()
    provideValidSurface()
    val runnable = mockk<Runnable>(relaxUnitFun = true)
    mapboxRenderThread.awaitingNextVsync = false
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(
      RenderEvent(
        runnable,
        false,
      )
    )
    // we do not add non-render event to the queue
    assert(mapboxRenderThread.nonRenderEventQueue.isEmpty())
    // do not schedule any render requests explicitly
    idleHandler()
    verifyOnce { runnable.run() }
    // one swap buffer from surface creation only
    verifyOnce {
      eglCore.swapBuffers(any())
    }
  }

  @Test
  fun queueNonRenderEventTestWithVsync() {
    initRenderThread()
    provideValidSurface()
    val runnable = mockk<Runnable>(relaxUnitFun = true)
    mapboxRenderThread.awaitingNextVsync = true
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(
      RenderEvent(
        runnable,
        false,
      )
    )
    // we add to the queue
    assert(mapboxRenderThread.nonRenderEventQueue.size == 1)
    // do not schedule any render requests explicitly
    idleHandler()
    // without explicit render event runnable should not be executed
    verifyNo { runnable.run() }
    mapboxRenderThread.awaitingNextVsync = false
    pauseHandler()
    // schedule render request
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    assert(mapboxRenderThread.nonRenderEventQueue.isEmpty())
    // one swap buffer from surface creation + one for render request
    verify(exactly = 2) {
      eglCore.swapBuffers(any())
    }
    verifyOnce { runnable.run() }
  }

  @Test
  fun queueNonRenderEventLoosingSurfaceTest() {
    initRenderThread()
    provideValidSurface()
    val runnable = mockk<Runnable>(relaxUnitFun = true)
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(
      RenderEvent(
        runnable,
        false,
      )
    )
    // simulate render thread is not fully prepared, e.g. EGL context is lost
    mapboxRenderThread.isRendererReady = false
    idleHandler()
    verifyNo { runnable.run() }
    pauseHandler()
    // simulate render thread is fully prepared again
    mapboxRenderThread.isRendererReady = true
    mapboxRenderThread.processAndroidSurface(surface, 1, 1)
    // taking into account we try to reschedule event with some delay
    idleHandler(RETRY_DELAY_MS)
    // user's runnable is executed when thread is fully prepared again
    verifyOnce { runnable.run() }
  }

  @Test
  fun fpsListenerTest() {
    initRenderThread()
    mapboxRenderThread.fpsChangedListener = mockk()
    provideValidSurface()
    pauseHandler()
    every { fpsManager.preRender(any()) } returns false
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    every { fpsManager.preRender(any()) } returns true
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    // one swap for surface creation and one more when preRender returns true
    verify(exactly = 2) {
      eglCore.swapBuffers(any())
    }
  }

  @Test
  fun sameFpsListenerTest() {
    initRenderThread()
    val fpsChangedListener = mockk<OnFpsChangedListener>()
    provideValidSurface()
    mapboxRenderThread.fpsChangedListener = fpsChangedListener
    idleHandler()
    mapboxRenderThread.fpsChangedListener = fpsChangedListener
    idleHandler()
    verifyOnce {
      fpsManager.fpsChangedListener = fpsChangedListener
    }
  }

  @Test
  fun queueNonRenderEventAfterOnStop() {
    initRenderThread()
    provideValidSurface()
    val runnable = mockk<Runnable>(relaxUnitFun = true)
    mapboxRenderThread.awaitingNextVsync = false

    // paused state
    mapboxRenderThread.isRendererReady = false
    mapboxRenderThread.pause()
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(
      RenderEvent(
        runnable,
        false,
      )
    )
    idleHandler()
    // event should be added to the queue and not executed until `resume`
    assertEquals(1, mapboxRenderThread.nonRenderEventQueue.size)
    verifyNo { runnable.run() }

    // resumed state
    mapboxRenderThread.isRendererReady = true
    mapboxRenderThread.resume()
    idleHandler()
    assertEquals(0, mapboxRenderThread.nonRenderEventQueue.size)
    verifyOnce { runnable.run() }
  }

  @Test
  fun surfaceCreatedCalledBeforeActivityStartTest() {
    initRenderThread()
    mapboxRenderThread.paused = true
    provideValidSurface()
    verifyOnce { mapboxRenderer.createRenderer() }
    // EGL should be fully prepared
    verifyNo { eglCore.releaseSurface(any()) }
  }

  @Test
  fun snapshotsAreTakenAfterDrawAndBeforeSwapBuffers() {
    initRenderThread()
    provideValidSurface()

    lateinit var runnable: Runnable
    lateinit var runnable2: Runnable
    lateinit var runnable3: Runnable
    waitZeroCounter(startCounter = 3) {
      runnable = mockCountdownRunnable(this)
      runnable2 = mockCountdownRunnable(this)
      runnable3 = mockCountdownRunnable(this)

      pauseHandler()

      mapboxRenderThread.queueRenderEvent(RenderEvent(runnable, true))
      mapboxRenderThread.queueRenderEvent(RenderEvent(runnable2, true))
      mapboxRenderThread.queueRenderEvent(RenderEvent(runnable3, true))

      idleHandler()
    }

    verifyOrder {
      mapboxRenderer.render()
      runnable.run()
      runnable2.run()
      runnable3.run()
      eglCore.swapBuffers(any())
    }
  }

  @Test
  fun onSurfaceDestroyedWithRenderCallAfterTestSurfaceView() {
    initRenderThread(mockk<MapboxSurfaceRenderer>(relaxUnitFun = true))
    provideValidSurface()
    mapboxRenderThread.onSurfaceDestroyed()
    idleHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    verifyNo {
      // we do not destroy native renderer if it's stop and not destroy
      mapboxRenderer.destroyRenderer()
      eglCore.release()
    }
    // we clear only EGLSurface but not all EGL
    verifyOnce { eglCore.releaseSurface(any()) }
    // we notify fps manager
    verifyOnce { fpsManager.onSurfaceDestroyed() }
    // the render event must not resurrect rendering onto the destroyed surface:
    // one attach from surface creation, none after teardown
    verifyOnce { eglCore.createWindowSurface(any()) }
  }

  @Test
  fun stragglerPrepareRenderFrameAfterSurfaceDestroyedDoesNotReattach() {
    initRenderThread(mockk<MapboxSurfaceRenderer>(relaxUnitFun = true))
    provideValidSurface()
    mapboxRenderThread.onSurfaceDestroyed()
    idleHandler()
    // simulate a MSG_PREPARE_RENDER_FRAME that survived teardown and dispatches afterwards
    renderHandlerThread.post {
      mapboxRenderThread.prepareRenderFrame(width = null, height = null, creatingSurface = false)
    }
    idleHandler()
    // exactly one attach — the initial one; the straggler must not re-create
    // an EGL surface on the destroyed window
    verifyOnce { eglCore.createWindowSurface(any()) }
  }

  @Test
  fun stragglerPrepareRenderFrameAfterSurfaceDestroyedDoesNotReattachTextureView() {
    initRenderThread(mockk<MapboxTextureViewRenderer>(relaxUnitFun = true))
    provideValidSurface()
    mapboxRenderThread.onSurfaceDestroyed()
    idleHandler()
    // simulate a MSG_PREPARE_RENDER_FRAME that survived teardown and dispatches afterwards;
    // TextureView teardown is the divergent branch (full releaseAll instead of
    // releaseRenderSurface), so it needs its own straggler coverage
    renderHandlerThread.post {
      mapboxRenderThread.prepareRenderFrame(width = null, height = null, creatingSurface = false)
    }
    idleHandler()
    // exactly one attach — the initial one
    verifyOnce { eglCore.createWindowSurface(any()) }
  }

  @Test
  fun noSetupRetryLoopWhileSurfaceDestroyed() {
    initRenderThread(mockk<MapboxSurfaceRenderer>(relaxUnitFun = true))
    provideValidSurface()
    mapboxRenderThread.onSurfaceDestroyed()
    idleHandler()
    // dispatch a straggler prepare-frame: the only entry that can reach the
    // setup-retry site (checkAndroidSurface) after teardown
    renderHandlerThread.post {
      mapboxRenderThread.prepareRenderFrame(width = null, height = null, creatingSurface = false)
    }
    // advance 4 retry intervals so a retry loop, if any, gets time to spin
    idleHandler(MapboxRenderThread.RETRY_DELAY_MS * 4)
    // no re-attach onto the destroyed surface...
    verifyOnce { eglCore.createWindowSurface(any()) }
    // ...and no rescheduled prepare-frame left pending: teardown is terminal,
    // onSurfaceCreated is the wake-up, not polling
    assertFalse(
      renderHandlerThread.handler!!.hasMessages(MapboxRenderThread.MSG_PREPARE_RENDER_FRAME)
    )
  }

  @Test
  fun pendingPrepareRenderFrameIsPurgedOnSurfaceDestroyed() {
    initRenderThread(mockk<MapboxSurfaceRenderer>(relaxUnitFun = true))
    provideValidSurface()
    // a real pending retry, the kind checkAndroidSurface() schedules while the surface
    // is momentarily invalid; it must not outlive the teardown that follows
    renderHandlerThread.sendMessageDelayed(
      MapboxRenderThread.MSG_PREPARE_RENDER_FRAME, 0, MapboxRenderThread.RETRY_DELAY_MS
    )
    assertTrue(
      renderHandlerThread.handler!!.hasMessages(MapboxRenderThread.MSG_PREPARE_RENDER_FRAME)
    )
    mapboxRenderThread.onSurfaceDestroyed()
    // teardown purges the queue itself — without it the message survives and only the
    // awaitingNewSurface guard stops the re-attach, which no attach-count assertion can see
    assertFalse(
      renderHandlerThread.handler!!.hasMessages(MapboxRenderThread.MSG_PREPARE_RENDER_FRAME)
    )
  }

  @Test
  fun doesNotDrawWhileRenderablePublishIsPending() {
    initRenderThread()
    every { fpsManager.preRender(any(), any()) } returns true
    // As in MapController: begun before the surface is handed over, so its own frame is held too.
    mapboxRenderThread.beginRenderablePublish()
    provideValidSurface()

    mapboxRenderThread.doFrame(0L)
    verifyNo { mapboxRenderer.render() }

    pauseHandler()
    mapboxRenderThread.endRenderablePublish()
    // The skipped frame is booked again, without a request from the native map.
    assertTrue(
      renderHandlerThread.handler!!.hasMessages(MapboxRenderThread.MSG_PREPARE_RENDER_FRAME)
    )
    mapboxRenderThread.doFrame(0L)
    verifyOnce { mapboxRenderer.render() }
  }

  @Test
  fun renderablePublishEndingBeforeSurfaceIsPreparedDoesNotSetItUp() {
    initRenderThread()
    mapboxRenderThread.beginRenderablePublish()
    mapboxRenderThread.endRenderablePublish()
    idleHandler()

    // Nothing to set up or book yet: processAndroidSurface books the first frame itself.
    verifyNo { eglCore.createWindowSurface(any()) }
    provideValidSurface()
    verifyOnce { eglCore.createWindowSurface(any()) }
  }

  @Test
  fun drawsOnlyAfterTheLastPendingRenderablePublishEnds() {
    initRenderThread()
    every { fpsManager.preRender(any(), any()) } returns true
    mapboxRenderThread.beginRenderablePublish()
    mapboxRenderThread.beginRenderablePublish()
    provideValidSurface()

    mapboxRenderThread.endRenderablePublish()
    mapboxRenderThread.doFrame(0L)
    verifyNo { mapboxRenderer.render() }

    pauseHandler()
    mapboxRenderThread.endRenderablePublish()
    mapboxRenderThread.doFrame(0L)
    verifyOnce { mapboxRenderer.render() }
  }

  @Test
  fun surfaceCreatedAfterSurfaceDestroyedRecovers() {
    initRenderThread(mockk<MapboxSurfaceRenderer>(relaxUnitFun = true))
    provideValidSurface()
    mapboxRenderThread.onSurfaceDestroyed()
    idleHandler()
    val newSurface = mockk<Surface>()
    every { newSurface.isValid } returns true
    every { newSurface.release() } just Runs
    mapboxRenderThread.onSurfaceCreated(newSurface, 1, 1)
    idleHandler()
    // teardown must not latch rendering off: the new surface attaches normally
    verify(exactly = 2) { eglCore.createWindowSurface(any()) }
    // recovery deliberately keeps the pre-fix full-rebuild path: the kept stale surface
    // reference makes processAndroidSurface() release everything (releaseAll) before
    // attaching the new surface, so the EGL context and native renderer are recreated
    verify(exactly = 2) { mapboxRenderer.createRenderer() }
    verifyOnce {
      mapboxRenderer.destroyRenderer()
      eglCore.release()
    }
  }

  @Test
  fun onSurfaceDestroyedWithRenderCallAfterTestTextureView() {
    initRenderThread(mockk<MapboxTextureViewRenderer>(relaxUnitFun = true))
    provideValidSurface()
    mapboxRenderThread.onSurfaceDestroyed()
    idleHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()

    verifyOnce {
      // we do destroy native renderer if it's stop (for texture renderer)
      mapboxRenderer.destroyRenderer()
      // we clear all EGL
      eglCore.releaseSurface(any())
      eglCore.release()
      // we notify fps manager
      fpsManager.onSurfaceDestroyed()
    }
  }

  @Test
  fun renderWithMaxFpsSet() {
    initRenderThread()
    provideValidSurface()
    mapboxRenderThread.setUserRefreshRate(15)
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    // 1 swap when creating surface + 1 for request render call
    verify(exactly = 2) {
      eglCore.swapBuffers(any())
    }
  }

  @Test
  fun onDrawDoesNotRenderWidgets() {
    initRenderThread()
    provideValidSurface()
    every { mapboxWidgetRenderer.needRender } returns false
    every { mapboxWidgetRenderer.getTexture() } returns 0
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    verifyNo {
      mapboxWidgetRenderer.renderToFrameBuffer()
      textureRenderer.render(any())
    }
  }

  @Test
  fun onDrawRendersWidgets() {
    initRenderThread()
    provideValidSurface()
    val textureId = 1
    every { mapboxWidgetRenderer.needRender } returns true
    every { mapboxWidgetRenderer.hasWidgets() } returns true
    every { mapboxWidgetRenderer.hasTexture() } returns true
    every { mapboxWidgetRenderer.getTexture() } returns textureId
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    verify(exactly = 2) {
      mapboxWidgetRenderer.renderToFrameBuffer()
      textureRenderer.render(textureId)
    }
  }

  @Test
  fun onDrawRendersWidgetsBeforeMap() {
    initRenderThread()
    provideValidSurface()
    val textureId = 1
    every { mapboxWidgetRenderer.needRender } returns true
    every { mapboxWidgetRenderer.hasWidgets() } returns true
    every { mapboxWidgetRenderer.hasTexture() } returns true
    every { mapboxWidgetRenderer.getTexture() } returns textureId
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    verifyOrder {
      mapboxWidgetRenderer.renderToFrameBuffer()
      mapboxRenderer.render()
      textureRenderer.render(textureId)
    }
  }

  @Test
  fun onSurfaceCreatedWidgetsInitWidgetRender() {
    initRenderThread()
    val eglContext = mockk<EGLContext>()
    every { eglCore.eglContext } returns eglContext
    every { mapboxWidgetRenderer.hasWidgets() } returns true
    provideValidSurface()
    verifyOnce {
      mapboxWidgetRenderer.setSharedContext(eglContext)
    }
  }

  @Test
  fun onSurfaceCreatedNoWidgetsNotInitWidgetRender() {
    initRenderThread()
    every { mapboxWidgetRenderer.hasWidgets() } returns false
    provideValidSurface()
    verifyNo {
      mapboxWidgetRenderer.setSharedContext(any())
    }
  }

  @Test
  fun onEglCorePrepareFailNotInitWidgetRender() {
    initRenderThread()
    every { eglCore.prepareEgl() } returns false
    provideValidSurface()
    verifyNo {
      mapboxWidgetRenderer.setSharedContext(any())
    }
  }

  @Test
  fun onInvalidSurfaceNotInitWidgetRender() {
    initRenderThread()
    val surface = mockk<Surface>()
    every { surface.isValid } returns false
    mapboxRenderThread.onSurfaceCreated(surface, 1, 1)
    idleHandler()
    verifyNo {
      mapboxWidgetRenderer.setSharedContext(any())
    }
  }

  @Test
  fun onInvalidEglSurfaceNotInitWidgetRender() {
    initRenderThread()
    every { eglCore.createWindowSurface(any()) } returns eglCore.eglNoSurface
    provideValidSurface()
    verifyNo {
      mapboxWidgetRenderer.setSharedContext(any())
    }
  }

  @Test
  fun onMakeCurrentErrorNotInitWidgetRender() {
    initRenderThread()
    every { eglCore.makeCurrent(any()) } returns false
    provideValidSurface()
    verifyNo {
      mapboxWidgetRenderer.setSharedContext(any())
    }
  }

  @Test
  fun onDestroyClearsAllTasks() {
    initRenderThread()
    every { eglCore.makeCurrent(any()) } returns true
    val runnables = listOf<Runnable>(
      mockk(relaxUnitFun = true),
      mockk(relaxUnitFun = true),
      mockk(relaxUnitFun = true),
    )
    // first is render event, second and third are non-render events
    val events = runnables.mapIndexed { i, runnable ->
      RenderEvent(runnable, i == 0)
    }

    // simulate chained DESTROY events being added via scheduleTask on destroyRenderer call
    every { mapboxRenderer.destroyRenderer() } answers {
      events.forEach(mapboxRenderThread::queueRenderEvent)
    }

    provideValidSurface()
    mapboxRenderThread.destroy()

    verifyNo {
      runnables.forEach { it.run() }
    }
  }

  @Test
  fun onAddRenderEventWhenSurfaceIsDestroyed() {
    initRenderThread()
    provideValidSurface()

    lateinit var runnable: Runnable
    lateinit var runnable2: Runnable
    waitZeroCounter(startCounter = 2) {
      runnable = mockCountdownRunnable(this)
      runnable2 = mockCountdownRunnable(this)
      mapboxRenderThread.onSurfaceDestroyed()

      mapboxRenderThread.queueRenderEvent(RenderEvent(runnable, false))
      mapboxRenderThread.queueRenderEvent(RenderEvent(runnable2, false))

      mapboxRenderThread.onSurfaceCreated(surface, 1, 1)

      // non-render events are posted with 50 millis delay when surface is destroyed
      idleHandler(RETRY_DELAY_MS)
    }

    verify { runnable.run() }
    verify { runnable2.run() }
  }

  @Test
  fun contextLostTest() {
    initRenderThread()
    provideValidSurface()
    pauseHandler()
    every { eglCore.swapBuffers(any()) } returns EGL14.EGL_CONTEXT_LOST
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    every { eglCore.swapBuffers(any()) } returns EGL14.EGL_SUCCESS
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    verifyOrder {
      // swap buffers for surface creation
      eglCore.swapBuffers(any())
      // swap buffers for EGL_CONTEXT_LOST
      eglCore.swapBuffers(any())
      // EGL and native renderer are recreated
      mapboxRenderer.destroyRenderer()
      eglCore.releaseSurface(any())
      eglCore.release()
      eglCore.prepareEgl()
      mapboxRenderer.createRenderer()
      // swap buffers for EGL_SUCCESS
      eglCore.swapBuffers(any())
    }
    // however Android surface is not released
    verifyNo {
      surface.release()
    }
  }

  @Test
  fun anotherAndroidSurfaceProvidedTest() {
    initRenderThread()
    provideValidSurface()
    val oldSurface = surface
    // simulate Android providing new surface
    surface = mockk(relaxUnitFun = true)
    provideValidSurface()
    // EGL and native renderer are recreated
    verifyOrder {
      mapboxRenderer.destroyRenderer()
      eglCore.releaseSurface(any())
      eglCore.release()
      // old surface must be released to avoid memory leak
      oldSurface.release()
      eglCore.prepareEgl()
      mapboxRenderer.createRenderer()
    }
  }

  @Test(timeout = 10000) // Added timeout to ensure that if test fails, test does not hang forever.
  fun onSurfaceWithActivityDestroyedBeforeSurfaceWithDestroyTaskInQueueTest() {
    initRenderThread()
    provideValidSurface()
    waitZeroCounter {
      val latch = this
      // `destroyRenderer` should not schedule anything but even if it does - we make sure we do
      // not execute it and clean up resources
      every { mapboxRenderer.destroyRenderer() } answers {
        renderHandlerThread.handler?.post {
          Thread.sleep(500)
          assert(false)
        }
      }
      mapboxRenderThread.destroy()
      mapboxRenderThread.onSurfaceDestroyed()
      latch.countDown()
    }
    verifyOnce { eglCore.release() }
    verifyOnce { mapboxRenderer.destroyRenderer() }
    assertFalse(renderHandlerThread.isRunning)
  }

  @Test(timeout = 10000) // Added timeout to ensure that if test fails, test does not hang forever.
  fun newAndroidSurfaceArriveWhenWaitingVsyncTest() {
    initRenderThread()
    val choreographerCallbackDelayMs = 16L
    ShadowChoreographer.setPostFrameCallbackDelay(choreographerCallbackDelayMs.toInt())
    mockSurface()
    mapboxRenderThread.onSurfaceCreated(surface, 1, 1)
    // make sure we prepareRenderFrame but do not yet swap buffers
    idleHandler(choreographerCallbackDelayMs / 2)
    // current surface becomes invalid
    every { surface.isValid } returns false
    // new valid surface arrives from Android
    val validSurface = mockk<Surface>()
    every { validSurface.isValid } returns true
    mapboxRenderThread.onSurfaceCreated(
      validSurface,
      2,
      2
    )
    // and we have time to process this new valid surface before doFrame is called on VSYNC
    idleHandler(choreographerCallbackDelayMs / 4)
    // finally we get to doFrame
    idleHandler(choreographerCallbackDelayMs)
    verifyOrder {
      // initially we have created the native renderer instance as well as EGL
      eglCore.prepareEgl()
      eglCore.createWindowSurface(surface)
      eglCore.makeCurrent(any())
      mapboxRenderer.createRenderer()
      // as new Android surface != current one - we perform releaseAll()
      mapboxRenderer.destroyRenderer()
      eglCore.release()
      // and then recreate native renderer and EGL before scheduled swap
      eglCore.prepareEgl()
      eglCore.createWindowSurface(validSurface)
      eglCore.makeCurrent(any())
      mapboxRenderer.createRenderer()
      // swap works OK with new EGLSurface already
      eglCore.swapBuffers(any())
    }
  }

  @Test
  fun eglErrorTest() {
    initRenderThread()
    provideValidSurface()
    pauseHandler()
    every { eglCore.swapBuffers(any()) } returns EGL14.EGL_BAD_ALLOC
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    every { eglCore.swapBuffers(any()) } returns EGL14.EGL_SUCCESS
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    verifyOrder {
      // swap buffers for surface creation
      eglCore.swapBuffers(any())
      // swap buffers for EGL_BAD_ALLOC
      eglCore.swapBuffers(any())
      // releasing EGL surface
      eglCore.releaseSurface(any())
      // because of creatingSurface=true argument
      eglCore.makeNothingCurrent()
      // create new EGL surface
      eglCore.createWindowSurface(any())
      // re-create the EGL context
      eglCore.makeCurrent(any())
      // swap buffers for EGL_SUCCESS
      eglCore.swapBuffers(any())
    }
    // we do not destroy the native renderer
    verifyNo {
      mapboxRenderer.destroyRenderer()
    }
  }

  @Test
  fun renderRequestRecoversRenderThreadAfterSwapError() {
    initRenderThread()
    provideValidSurface()
    assertTrue(mapboxRenderThread.isRendererReady)

    // a non-context-lost present error parks the render thread...
    every { eglCore.swapBuffers(any()) } returns EGL14.EGL_BAD_SURFACE
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    assertFalse(mapboxRenderThread.isRendererReady)
    // ...and then the error clears: the surface is usable again.
    every { eglCore.swapBuffers(any()) } returns EGL14.EGL_SUCCESS

    // the map stays parked while idle; the next render request recovers it without a resize
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    assertTrue(
      "Map must recover on the next render request after an EGL swap error",
      mapboxRenderThread.isRendererReady
    )
  }

  @Test
  fun resizeRecoversRenderThreadAfterSwapError() {
    initRenderThread()
    provideValidSurface()
    // park the render thread with a non-context-lost swap error
    every { eglCore.swapBuffers(any()) } returns EGL14.EGL_BAD_SURFACE
    pauseHandler()
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    assertFalse(mapboxRenderThread.isRendererReady)
    every { eglCore.swapBuffers(any()) } returns EGL14.EGL_SUCCESS

    // same-size "resize", dropped by the unchanged-size guard, map stays black
    mapboxRenderThread.onSurfaceSizeChanged(1, 1)
    idleHandler()
    assertFalse(mapboxRenderThread.isRendererReady)
    verify(exactly = 2) { eglCore.swapBuffers(any()) }

    // real dimension change, map recovers
    mapboxRenderThread.onSurfaceSizeChanged(2, 2)
    idleHandler()
    assertTrue(mapboxRenderThread.isRendererReady)
    verifyOnce { mapboxRenderer.onSurfaceChanged(2, 2) }
    verify(exactly = 3) { eglCore.swapBuffers(any()) }
  }

  @Test
  fun noLogSpamDuringPauseTest() {
    initRenderThread()
    provideValidSurface()
    mapboxRenderThread.pause()
    // easiest way to simulate that Android surface is not valid
    mapboxRenderThread.surface = null
    mapboxRenderThread.isRendererReady = false
    idleHandler()
    // make sure we do not print any logI
    every { logI(any(), any()) } answers { throw RuntimeException() }
    // simulate engine sending request render while we are paused
    mapboxRenderThread.queueRenderEvent(MapboxRenderThread.repaintRenderEvent)
    idleHandler()
    every { logI(any(), any()) } answers { Log.i(firstArg(), secondArg()) }
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun scheduleThreadServiceTypeResetCallsRendererOnMainThread() {
    initRenderThread()

    // Verify resetThreadServiceType was not called initially
    verify(exactly = 0) { mapboxRenderer.resetThreadServiceType() }

    // Schedule the thread service type reset
    mapboxRenderThread.scheduleThreadServiceTypeReset()

    // Advance time by the delay amount (300ms) and process delayed main thread tasks
    ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

    // Verify that resetThreadServiceType was called exactly once on the renderer
    verify(exactly = 1) { mapboxRenderer.resetThreadServiceType() }
  }
}