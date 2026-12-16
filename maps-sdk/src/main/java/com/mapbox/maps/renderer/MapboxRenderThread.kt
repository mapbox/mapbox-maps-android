package com.mapbox.maps.renderer

import android.os.Handler
import android.os.SystemClock
import android.os.Trace
import android.view.Choreographer
import android.view.Surface
import androidx.annotation.AnyThread
import androidx.annotation.RestrictTo
import androidx.annotation.UiThread
import androidx.annotation.VisibleForTesting
import com.mapbox.bindgen.Value
import com.mapbox.common.LogThrottler
import com.mapbox.common.MapboxThread
import com.mapbox.common.MapboxTracing
import com.mapbox.common.MapboxTracing.MAPBOX_TRACE_ID
import com.mapbox.common.SettingsServiceFactory
import com.mapbox.common.SettingsServiceStorageType
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.logI
import com.mapbox.maps.logW
import com.mapbox.maps.renderer.widget.Widget
import com.mapbox.maps.viewannotation.ViewAnnotationManager
import com.mapbox.maps.viewannotation.ViewAnnotationUpdateMode
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.Condition
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.properties.Delegates

/**
 * Manages the map rendering lifecycle on a dedicated thread.
 *
 * This abstract class is the core of the rendering engine, acting as a bridge between the Android
 * view system (specifically the [Surface]) and the underlying native Mapbox renderer. It runs on a
 * dedicated [RenderHandlerThread] to avoid blocking the main UI thread with potentially
 * long-running rendering tasks.
 *
 * ### Key Responsibilities:
 *
 * 1.  **Thread and Lifecycle Management:**
 *     - Initializes and manages a dedicated render thread ([RenderHandlerThread]).
 *     - Synchronizes with the main UI thread during critical lifecycle events like surface creation,
 *       resizing, and destruction using locks ([ReentrantLock]) and conditions ([Condition]) to
 *       prevent race conditions and ensure a consistent state.
 *     - Handles pausing and resuming of the renderer, stopping frame production when the map is not
 *       visible and resuming it when it comes back to the foreground.
 *
 * 2.  **Surface and Renderer Orchestration:**
 *     - Receives a [Surface] from the view system (e.g., `TextureView` or `SurfaceView`).
 *     - Prepares the graphics backend (e.g., OpenGL ES context) via the abstract [prepareRenderer]
 *       method.
 *     - Creates and manages the native [MapboxRenderer] instance, which communicates with the
 *       Mapbox Core engine.
 *     - Attaches the [Surface] to the renderer and handles size changes, notifying the graphics
 *       backend, the Mapbox Core engine, and any associated widget renderers.
 *
 * 3.  **The Rendering Loop:**
 *     - Implements [Choreographer.FrameCallback] to hook into the display's VSYNC signal.
 *     - The [doFrame] method is the heart of the render loop. On each VSYNC pulse, it orchestrates
 *       the sequence of operations required to render a single frame.
 *     - It calls [renderWithoutWidgets] or [renderWithWidgets] to execute native drawing
 *       commands ([MapboxRenderer].
 *     - After drawing, it calls [presentFrame] to swap the graphics buffers and display the newly
 *       rendered image on the screen.
 *
 * 4.  **Event and Task Queuing:**
 *     - Manages two concurrent queues for tasks: [renderEventQueue] and [nonRenderEventQueue].
 *     - [renderEventQueue]: Holds tasks that must be executed synchronously within the rendering
 *       cycle, such as OpenGL commands or snapshot requests. These are processed after the map is
 *       drawn but before the frame is presented.
 *     - [nonRenderEventQueue]: Holds tasks that can be executed asynchronously on the render thread
 *       but outside the immediate drawing sequence.
 *     - Provides the [queueRenderEvent] method to safely post runnables from any thread to be
 *       executed on the render thread.
 *
 * 5.  **Performance and Frame Pacing:**
 *     - Manages frame pacing through an [FpsManager], allowing for throttling the frame rate at a
 *       specific target FPS.
 *     - Can skip rendering frames if the desired FPS is lower than the display's refresh rate.
 *
 * Subclasses, such as [GLMapboxRenderThread], implement the abstract methods to provide the
 * specific graphics backend setup (e.g., EGL context management) required for rendering.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal abstract class MapboxRenderThread : Choreographer.FrameCallback {

  private val mapboxThread: MapboxThread
  internal val renderHandlerThread: RenderHandlerThread
  protected val mapboxRenderer: MapboxRenderer
  protected val widgetRenderer: MapboxWidgetManager

  /**
   * [ReentrantLock] to guarantee consistent behaviour of surface create / destroy events.
   */
  private val surfaceProcessingLock: ReentrantLock

  /**
   * Condition used to lock the Android main thread until underlying renderer is set up.
   */
  private val createCondition: Condition

  /**
   * Condition used to lock the Android main thread until either the renderer is destroyed
   * or we understand renderer was already destroyed before (checking [isRendererReady] flag from render thread).
   */
  private val destroyCondition: Condition

  private val renderLoopWatchdogEnabled by lazy {
    SettingsServiceFactory.getInstance(SettingsServiceStorageType.NON_PERSISTENT)
      .get(RENDER_LOOP_WATCHDOG_ENABLED_KEY, Value(false)).value == Value(true)
  }

  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal val renderEventQueue = ConcurrentLinkedQueue<RenderEvent>()

  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal val nonRenderEventQueue = ConcurrentLinkedQueue<RenderEvent>()

  /**
   * Monotonic frame-ID source for prepare-render-frame trace pairing.
   * Only incremented when [MapboxTracing.platformTracingEnabled] is true.
   */
  private val nextPrepareRenderFrameId = AtomicInteger(0)

  /**
   * Registered with [renderHandlerThread]'s [Handler] so that [postPrepareRenderFrame]
   * messages dispatch here. Reads the frame ID from [Message.arg1] to build the matching
   * `run-prepare-render-$frameId` trace span.
   */
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal val handlerCallback = Handler.Callback { msg ->
    when (msg.what) {
      MSG_PREPARE_RENDER_FRAME -> {
        val frameId = msg.arg1
        MapboxTracing.traceSync({ "$ownTraceID: run-prepare-render-$frameId" }) {
          prepareRenderFrame(
            width = null,
            height = null,
            creatingSurface = false,
            frameId = frameId,
          )
        }
        true
      }
      else -> false
    }
  }

  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal var surface: Surface? = null

  /**
   * Set on the render thread when [onSurfaceDestroyed] has torn down the render surface; cleared in
   * [processAndroidSurface] when Android hands us a new one. While `true`, no path may re-attach the
   * renderer: the Android [Surface] can still report `isValid == true` here, because the view releases
   * it only after `surfaceDestroyed` returns, so `surface?.isValid` alone cannot tell "still usable"
   * from "about to be freed".
   *
   * Volatile: read from [renderPreparedGuardedRun], reachable from any thread via [queueRenderEvent].
   */
  @Volatile
  private var awaitingNewSurface = false

  /**
   * Throttler for high-frequency render thread logs to prevent logcat spam.
   */
  private val logThrottler = LogThrottler(resolveLogThrottleIntervalMs())

  @RenderThread
  private var width: Int = 0
  @RenderThread
  private var height: Int = 0

  /**
   * Flag that signals that we're waiting for the next [doFrame] (VSYNC) to run.
   */
  @Volatile
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal var awaitingNextVsync = false

  @Volatile
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal var paused = false

  /**
   * Number of times the map became renderable without its renderable listeners having run yet, see
   * [beginRenderablePublish]. No frame is drawn while it is above zero, so the first frame after the
   * map becomes renderable, including the one [processAndroidSurface] books by itself on a new
   * surface, has the map changes those listeners made.
   *
   * A count, not a flag: with a background Mapbox thread, a surface can be destroyed and recreated
   * while the publish for the old one is still queued there. Running that publish must not release
   * frames on the new surface before the new surface's own publish ran.
   */
  private val pendingRenderablePublishes = AtomicInteger(0)

  /**
   * Uptime (ms) at which the currently pending frame was requested, i.e. when [awaitingNextVsync]
   * flipped to true. Read by the render-loop watchdog on mapboxThread.
   */
  @Volatile
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal var frameRequestedUptimeMs = 0L

  /**
   * Number of [doFrame] invocations so far. Read by the render-loop watchdog to detect progress.
   */
  @Volatile
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal var frameCount = 0L

  // Render-loop watchdog state
  private val watchdogRunning = AtomicBoolean(false)
  private var watchdogStalledSinceUptimeMs = 0L
  private var watchdogFrameCountAtStall = 0L
  private var watchdogLastLogUptimeMs = 0L

  // Owned by the render thread so a recorder can never be shared between maps, and a val so the
  // render thread always sees it without synchronization.
  @OptIn(MapboxExperimental::class)
  internal val renderThreadStatsRecorder = RenderThreadStatsRecorder()

  private val renderThreadPreparedLock = ReentrantLock()

  /**
   * We track when native Map renderer is prepared ([MapboxRenderer.createRenderer]).
   */
  @get:RenderThread
  @set:AnyThread
  protected var nativeMapRenderCreated = false
    // no need for synchronized getter, getting value for this var happens on render thread only
    set(value) = renderThreadPreparedLock.withLock {
      field = value
    }

  /**
   * We track when renderer (e.g. OpenGL ES context) is created and associated with current
   * Android surface.
   */
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  @get:RenderThread
  @set:AnyThread
  internal var isRendererReady = false
    set(value) = renderThreadPreparedLock.withLock {
      field = value
    }

  /**
   * Render thread should be treated as valid (prepared to render a map) when both flags are true.
   * Getter is thread-safe as this flag could be accessed from any thread.
   */
  protected val renderThreadPrepared: Boolean
    get() = renderThreadPreparedLock.withLock {
      isRendererReady && nativeMapRenderCreated
    }

  /**
   * Flag that signals that renderer is not supported.
   */
  private var rendererNotSupported = false

  // could not be volatile as setter method is synchronized
  internal var fpsChangedListener by Delegates.observable<OnFpsChangedListener?>(null) { _, old, new ->
    if (old != new) {
      /**
       * Consider setting [OnFpsChangedListener] as non-render event to make sure that
       * it does not get dropped if user has set it right after MapView creation before render thread
       * is actually fully prepared for rendering.
       */
      postNonRenderEvent(
        RenderEvent(
          { fpsManager.fpsChangedListener = new },
          false,
        )
      )
    }
  }

  private val fpsManager: FpsManager

  /**
   * Modified from render thread only, needed to understand when exactly to present frame
   * to achieve better synchronization with view annotation updates.
   */
  @RenderThread
  internal var needViewAnnotationSync = false
  @Volatile
  internal var viewAnnotationMode = ViewAnnotationManager.DEFAULT_UPDATE_MODE

  @Suppress("PropertyName")
  protected val TAG: String

  /**
   * Internal id to keep track of the map instance. Useful for tracing when having multiple map
   * instances. Assigned in the constructor body after [TAG] is set.
   */
  private val ownTraceID: String

  constructor(
    mapboxRenderer: MapboxRenderer,
    widgetRenderer: MapboxWidgetManager,
    mapName: String,
    rendererName: String,
    mapboxThread: MapboxThread,
  ) {
    this.mapboxRenderer = mapboxRenderer
    this.widgetRenderer = widgetRenderer
    this.TAG = "${rendererName}RenderThread" + if (mapName.isNotBlank()) "\\$mapName" else ""
    this.ownTraceID = "$TAG: ${System.identityHashCode(this)}"
    this.mapboxThread = mapboxThread
    renderHandlerThread = RenderHandlerThread(mapName)
    val handler = renderHandlerThread.start(handlerCallback)
    fpsManager = FpsManager(handler, mapName)
    surfaceProcessingLock = ReentrantLock()
    createCondition = surfaceProcessingLock.newCondition()
    destroyCondition = surfaceProcessingLock.newCondition()
  }

  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  constructor(
    mapboxRenderer: MapboxRenderer,
    mapboxWidgetRenderer: MapboxWidgetManager,
    handlerThread: RenderHandlerThread,
    fpsManager: FpsManager,
    surfaceProcessingLock: ReentrantLock,
    createCondition: Condition,
    destroyCondition: Condition,
    mapboxThread: MapboxThread,
  ) {
    this.TAG = ""
    this.ownTraceID = ""
    this.widgetRenderer = mapboxWidgetRenderer
    this.mapboxRenderer = mapboxRenderer
    this.renderHandlerThread = handlerThread
    this.fpsManager = fpsManager
    this.surfaceProcessingLock = surfaceProcessingLock
    this.createCondition = createCondition
    this.destroyCondition = destroyCondition
    this.mapboxThread = mapboxThread
  }

  protected abstract fun prepareRenderer(): Boolean
  protected abstract fun prepareWidgetRender()
  protected abstract fun attachSurfaceToRenderer(surface: Surface): Boolean
  protected abstract fun detachSurfaceFromRenderer(creatingSurface: Boolean)
  protected abstract fun presentFrame()
  protected abstract fun preRenderWithSharedContext()
  protected abstract fun renderWithWidgets()
  protected abstract fun renderWithoutWidgets()
  protected abstract fun releaseResources()
  protected abstract fun releaseRenderSurface()
  protected abstract fun clearRendererStateListeners()
  protected abstract fun flushCommands()
  abstract fun addRendererStateListener(listener: RendererSetupErrorListener)
  abstract fun removeRendererStateListener(listener: RendererSetupErrorListener)
  abstract fun resize(width: Int, height: Int)

  protected inline fun trace(sectionName: String, section: (() -> Unit)) {
    if (MapboxTracing.platformTracingEnabled) {
      Trace.beginSection("$MAPBOX_TRACE_ID: $sectionName")
      try {
        section.invoke()
      } finally {
        Trace.endSection()
      }
    } else {
      section.invoke()
    }
  }

  protected fun postPrepareRenderFrame(delayMillis: Long = 0L) {
    val frameId = if (MapboxTracing.platformTracingEnabled) {
      nextPrepareRenderFrameId.incrementAndGet()
    } else {
      // Sentinel: tracing is off, no string is built; if tracing flips on before
      //  dispatch the run side will emit an orphan `run-prepare-render-0`.
      0
    }
    MapboxTracing.traceSync({ "$ownTraceID: post-prepare-render-$frameId" }) {
      renderHandlerThread.sendMessageDelayed(MSG_PREPARE_RENDER_FRAME, frameId, delayMillis)
    }
  }

  /**
   * Setting up the render thread means that:
   * - the Mapbox Map renderer is created ([MapboxRenderer.createRenderer])
   * - The graphics renderer backend is prepared ([prepareRenderer]) and ready to render ([isRendererReady])
   */
  @RenderThread
  private fun setUpRenderThread(creatingSurface: Boolean): Boolean {
    surfaceProcessingLock.withLock {
      try {
        logI(
          TAG,
          "Setting up render thread, flags:" +
            " creatingSurface=$creatingSurface," +
            " isRendererReady=$isRendererReady," +
            " nativeMapRenderCreated=$nativeMapRenderCreated," +
            " paused=$paused"
        )
        val rendererPrepared = prepareRenderer()
        logI(TAG, "Renderer prepared: $rendererPrepared")
        rendererNotSupported = !rendererPrepared
        val androidSurfaceReady = checkAndroidSurface()
        if (rendererPrepared && androidSurfaceReady) {
          detachSurfaceFromRenderer(creatingSurface)
          // it's safe to use !! here as we checked surface above
          isRendererReady = attachSurfaceToRenderer(surface!!)
          if (isRendererReady) {
            if (!nativeMapRenderCreated) {
              // we set `nativeMapRenderCreated` as `true` before creating native render as core could potentially
              // schedule task in the same callchain and we need to make sure that `renderThreadPrepared` is already `true`
              // so that we do not drop this task
              nativeMapRenderCreated = true
              mapboxRenderer.createRenderer()
              logI(TAG, "Native renderer created.")
            }
            return true
          }
        }
        return false
      } finally {
        // We can now free the main thread from [onSurfaceCreated]
        createCondition.signal()
      }
    }
  }

  private fun checkAndroidSurface(): Boolean {
    if (awaitingNewSurface) {
      // Don't schedule a retry here (unlike the isValid check below): a destroyed surface never
      // becomes usable again by waiting. Rendering resumes only when onSurfaceCreated delivers
      // a new Surface, and that path re-triggers prepareRenderFrame itself.
      logI(TAG, "Android surface was destroyed, waiting for a new one.", logThrottler)
      return false
    }
    return if (surface?.isValid == true) {
      true
    } else {
      logW(TAG, "Android surface.isValid=${surface?.isValid}, waiting ${RETRY_DELAY_MS}ms for a new one...")
      // give system a bit of time and try rendering again hoping surface will be valid now
      postPrepareRenderFrame(delayMillis = RETRY_DELAY_MS)
      false
    }
  }

  /**
   * Whether the Surface can be attached to right now. After [onSurfaceDestroyed] it still reports
   * `isValid == true`, so both halves matter. [checkAndroidSurface] keeps them apart on purpose:
   * an invalid Surface is worth a retry, a destroyed one is not.
   */
  private fun isSurfaceUsable(): Boolean = !awaitingNewSurface && surface?.isValid == true

  @RenderThread
  private fun notifyRenderersSizeChanged(width: Int, height: Int) {
    mapboxRenderer.onSurfaceChanged(width = width, height = height)
    widgetRenderer.onSurfaceChanged(width = width, height = height)
  }

  private val presentFrameFunc = Choreographer.FrameCallback { presentFrame() }

  @OptIn(MapboxExperimental::class)
  private fun draw(frameTimeNanos: Long) {
    if (!fpsManager.preRender(frameTimeNanos, renderThreadStatsRecorder.isRecording)) {
      // when we have FPS limited and desire to skip core render - we must schedule new draw call
      // otherwise map may remain in not fully loaded state
      postPrepareRenderFrame()
      return
    }
    preRenderWithSharedContext()
    if (widgetRenderer.hasWidgets()) {
      renderWithWidgets()
    } else {
      renderWithoutWidgets()
    }

    // assuming render event queue holds user's runnables with renderer commands (e.g. OpenGL
    // commands) it makes sense to execute them after drawing a map but before swapping buffers
    // **note** this queue also holds snapshot tasks
    drainQueue(renderEventQueue)
    fpsManager.postRender()
    if (needViewAnnotationSync && viewAnnotationMode == ViewAnnotationUpdateMode.MAP_SYNCHRONIZED) {
      // when we're syncing view annotations with the map -
      // we present frame the next frame to achieve better synchronization with view annotations update
      // that always happens 1 frame later
      Choreographer.getInstance().postFrameCallback(presentFrameFunc)
      flushCommands()
    } else {
      // present frame immediately if no view annotations are visible or mode is not MAP_SYNCHRONIZED
     presentFrame()
    }
    // always reset the flag
    needViewAnnotationSync = false
  }

  private fun clearRenderEventQueues() {
    renderEventQueue.clear()
    nonRenderEventQueue.clear()
  }

  protected fun releaseAll(tryRecreate: Boolean = false) {
    trace("release-all") {
      mapboxRenderer.destroyRenderer()
      logI(TAG, "Native renderer destroyed.")
      clearRenderEventQueues()
      nativeMapRenderCreated = false
      releaseResources()
      if (tryRecreate) {
        if (setUpRenderThread(creatingSurface = true)) {
          notifyRenderersSizeChanged(width, height)
        }
      } else {
        surface?.release()
      }
    }
  }

  /**
   * Responsible to prepare for rendering and schedule a new frame render (synchronized with the
   * display's refresh rate using [Choreographer]).
   * There are 3 main reasons to request a new frame:
   * 1. A new surface is available ([creatingSurface] flag is true and [width] and [height] are given).
   * 2. The surface was resized (new [width] and [height] are given).
   * 3. Normal render pass ([creatingSurface] flag is false and no sizes are given).
   */
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  @RenderThread
  internal fun prepareRenderFrame(
    width: Int?,
    height: Int?,
    creatingSurface: Boolean,
    frameId: Int = 0,
  ) {
    // no need to do anything if we're already waiting for next VSYNC (`doFrame`);
    // however if Android has sent us new surface - we must proceed up to `setUpRenderThread` or
    // otherwise main thread will end up having deadlock
    // We also should go through if we've new sizes to set
    if (awaitingNextVsync && !creatingSurface && width == null && height == null) {
      return
    }
    // We need to check ASAP if we have to stop rendering in order not to block thread that is calling `onSurfaceTextureDestroyed`:
    // - Check MapView could be actually rendered on this device (renderer configuration is not supported).
    // - Check if activity / fragment is paused.
    if (rendererNotSupported || paused) {
      // at least on Android 8 devices we create surface before Activity#onStart (i.e. still paused)
      // so we need to proceed to EGL creation in any case to avoid deadlock
      if (!creatingSurface) {
        logI(
          TAG,
          "Skip render frame - NOT creating surface although " +
            "rendererNotSupported ($rendererNotSupported) || paused ($paused)"
        )
        return
      }
    }
    // check for creatingSurface flag to make sure we don't hit deadlock
    if (creatingSurface || !renderThreadPrepared) {
      trace("set-up-render-thread") {
        val renderThreadPreparedOk = setUpRenderThread(creatingSurface)
        if (!renderThreadPreparedOk) {
          logI(
            TAG,
            "Skip render frame - render thread NOT prepared although " +
              "creatingSurface ($creatingSurface) || !renderThreadPrepared (${!renderThreadPrepared})"
          )
          return@trace
        }
      }
    }
    prepareWidgetRender()
    if (width != null && height != null && renderThreadPrepared) {
      notifyRenderersSizeChanged(width, height)
    }
    Choreographer.getInstance().postFrameCallback(this)
    frameRequestedUptimeMs = SystemClock.uptimeMillis()
    awaitingNextVsync = true
  }

  @UiThread
  fun onSurfaceSizeChanged(width: Int, height: Int) {
    renderHandlerThread.post {
      if (this.width != width || this.height != height) {
        this@MapboxRenderThread.width = width
        this@MapboxRenderThread.height = height
        // Schedule a new frame to draw map with the new size
        prepareRenderFrame(width = width, height = height, creatingSurface = false)
      }
    }
  }

  @UiThread
  fun onSurfaceDestroyed() {
    trace("surface-destroyed") {
      logI(TAG, "onSurfaceDestroyed")
      surfaceProcessingLock.withLock {
        if (renderHandlerThread.isRunning) {
          renderHandlerThread.post {
            awaitingNextVsync = false
            Choreographer.getInstance().removeFrameCallback(this@MapboxRenderThread)
            surfaceProcessingLock.withLock {
              // TODO https://github.com/mapbox/mapbox-maps-android/issues/607
              // GL TextureView needs releaseAll() because EGL surface is directly tied to
              // the SurfaceTexture — EGL must be torn down synchronously before the
              // SurfaceTexture is destroyed.
              // Vulkan's surface binding goes through ANativeWindow, so releasing the
              // swapchain via releaseRenderSurface() is sufficient to detach from the
              // SurfaceTexture. Full native renderer teardown can happen later in destroy().
              if (nativeMapRenderCreated && mapboxRenderer is MapboxTextureViewRenderer &&
                this@MapboxRenderThread is GLMapboxRenderThread
              ) {
                releaseAll()
                renderHandlerThread.clearRenderEventQueue()
              } else {
                releaseRenderSurface()
              }
              // The Android surface is gone as far as we are concerned. Record it before signalling,
              // so a message dispatched in the gap between this signal and the main thread reacquiring
              // the lock cannot re-attach the renderer to a window the view is about to free.
              awaitingNewSurface = true
              renderHandlerThread.removeMessages(MSG_PREPARE_RENDER_FRAME)
              fpsManager.onSurfaceDestroyed()
              destroyCondition.signal()
            }
          }
          logI(TAG, "onSurfaceDestroyed: waiting until EGL will be cleaned up...")
          destroyCondition.await()
          logI(TAG, "onSurfaceDestroyed: EGL resources were cleaned up.")
        } else {
          logI(TAG, "onSurfaceDestroyed: render thread is not running.")
        }
      }
    }
  }

  @OptIn(MapboxExperimental::class)
  fun addWidget(widget: Widget) {
    widgetRenderer.addWidget(widget)
  }

  @OptIn(MapboxExperimental::class)
  fun removeWidget(widget: Widget): Boolean = widgetRenderer.removeWidget(widget)

  @RenderThread
  internal fun processAndroidSurface(surface: Surface, width: Int, height: Int) {
    MapboxTracing.traceSync({ "$ownTraceID: processAndroidSurface" }) {
      if (this.surface != surface) {
        if (this.surface != null) {
          logI(
            TAG,
            "Processing new android surface while current is not null, " +
              "releasing current EGL and recreating native renderer."
          )
          releaseAll()
        }
        this.surface = surface
      }
      // a new surface supersedes any earlier teardown; without this reset checkAndroidSurface()
      // keeps returning false and nothing ever re-attaches — pinned by
      // surfaceCreatedAfterSurfaceDestroyedRecovers in both GL and Vulkan render thread tests
      awaitingNewSurface = false
      this.width = width
      this.height = height
      // Make sure we initialize renderer and schedule next frame to draw map.
      prepareRenderFrame(width, height, creatingSurface = true)
    }
  }

  @UiThread
  fun setScreenRefreshRate(refreshRate: Int) {
    renderHandlerThread.post {
      fpsManager.setScreenRefreshRate(refreshRate)
    }
  }

  /**
   * Delegates the processing to the render thread. The main thread will be blocked until the
   * surface is fully processed by the render thread (see [createCondition]).
   */
  @UiThread
  fun onSurfaceCreated(surface: Surface, width: Int, height: Int) {
    trace("$ownTraceID: surface-created") {
      logI(TAG, "onSurfaceCreated")
      surfaceProcessingLock.withLock {
        if (renderHandlerThread.isRunning) {
          renderHandlerThread.post {
            this.width = width
            this.height = height
            processAndroidSurface(surface, width, height)
          }
          logI(TAG, "onSurfaceCreated: waiting Android surface to be processed...")
          createCondition.await()
          logI(TAG, "onSurfaceCreated: Android surface was processed.")
        } else {
          logI(TAG, "onSurfaceCreated: render thread is not running.")
        }
      }
    }
  }

  @AnyThread
  fun setUserRefreshRate(fps: Int) {
    renderHandlerThread.post {
      fpsManager.setUserRefreshRate(fps)
    }
  }

  @AnyThread
  fun clearUserRefreshRate() {
    setUserRefreshRate(FpsManager.USER_DEFINED_REFRESH_RATE_NOT_SET)
  }

  @OptIn(MapboxExperimental::class)
  @RenderThread
  final override fun doFrame(frameTimeNanos: Long) {
    trace("do-frame") {
      val startTime = if (renderThreadStatsRecorder.isRecording) {
        SystemClock.elapsedRealtimeNanos()
      } else {
        0L
      }
      // it makes sense to draw not only when EGL config is prepared but when native renderer is created
      if (renderThreadPrepared && !paused) {
        val pendingPublishes = pendingRenderablePublishes.get()
        if (pendingPublishes == 0) {
          draw(frameTimeNanos)
        } else {
          // A count stuck above zero would leave the map blank, and the watchdog would not notice.
          logI(
            TAG,
            "Skip render frame - $pendingPublishes renderable publish(es) pending on the Mapbox thread",
            logThrottler
          )
        }
      }
      frameCount++
      awaitingNextVsync = false
      // It's critical to drain queue after setting `awaitingNextVsync` to false as some tasks may recursively schedule other tasks when executed.
      // With `awaitingNextVsync = false` we will always schedule recursive tasks for later execution
      // via `renderHandlerThread.postDelayed` instead of updating queue concurrently that is being drained (which may lead to deadlock in core).
      drainQueue(nonRenderEventQueue)
      val endTime = if (renderThreadStatsRecorder.isRecording) {
        SystemClock.elapsedRealtimeNanos()
      } else {
        0L
      }
      if (startTime != 0L && endTime != 0L) {
        renderThreadStatsRecorder.addFrameStats(
          (endTime - startTime) / 1e6,
          fpsManager.skippedNow,
          fpsManager.pacingSkipsNow,
          fpsManager.missedMapRenderFramesNow
        )
      }
    }
  }

  @AnyThread
  fun scheduleRepaint() {
    MapboxTracing.traceSync({ "$ownTraceID: schedule-repaint" }) {
      queueRenderEvent(repaintRenderEvent)
    }
  }

  @AnyThread
  fun queueRenderEvent(renderEvent: RenderEvent) {
    if (renderEvent.needRender) {
      renderEvent.runnable?.let {
        renderEventQueue.add(renderEvent)
      }
      renderPreparedGuardedRun {
        postPrepareRenderFrame()
      }
    } else {
      postNonRenderEvent(renderEvent)
    }
  }

  private inline fun renderPreparedGuardedRun(crossinline block: () -> Unit) {
    if (renderThreadPrepared) {
      block.invoke()
      return
    }
    // it may happen that Android surface is valid but renderThreadPrepared=false
    // due to eglContextMadeCurrent=false when we do `releaseEglSurface()` after some egl error;
    // in this case we try to re-setup render thread; if Android surface is invalid - we can't do anything
    // until Android system sends us the new one; if the surface was explicitly destroyed - isValid may
    // still read true while the view is about to free the window, so never re-attach in that state
    if (isSurfaceUsable()) {
      logI(TAG, "renderThreadPrepared=false but Android surface is valid, trying to setup render thread again...")
      renderHandlerThread.post {
        if (setUpRenderThread(creatingSurface = true)) {
          block.invoke()
          logI(TAG, "Setting up render thread was OK, map should render again!")
        } else {
          logI(TAG, "Setting up render thread failed, check logs above.")
        }
      }
    } else if (!paused) {
      logI(
        TAG,
        "renderThreadPrepared=false and Android surface is not usable " +
          "(awaitingNewSurface=$awaitingNewSurface, isValid=${surface?.isValid}). Waiting for new one.",
        logThrottler
      )
    }
  }

  private fun postNonRenderEvent(renderEvent: RenderEvent, delayMillis: Long = 0L) {
    // if we already waiting listening for next VSYNC then add runnable to queue to execute
    // after actual drawing otherwise execute asap on render thread
    if (awaitingNextVsync) {
      nonRenderEventQueue.add(renderEvent)
    } else {
      renderHandlerThread.postDelayed(
        {
          when {
            renderThreadPrepared -> {
              renderEvent.runnable?.run()
            }

            paused -> {
              nonRenderEventQueue.add(renderEvent)
            }

            else -> {
              logW(TAG, "Non-render event could not be run, retrying in $RETRY_DELAY_MS ms...")
              postNonRenderEvent(renderEvent, delayMillis = RETRY_DELAY_MS)
            }
          }
        },
        delayMillis,
      )
    }
  }

  /**
   * Schedules a resetThreadServiceType on mapboxThread after a specified delay.
   * This method is called to ensure CPU affinity is properly set
   * when coming back from background, addressing timing issues where CPU affinity
   * might not be immediately available.
   */
  @OptIn(MapboxExperimental::class)
  fun scheduleThreadServiceTypeReset() {
    logI(TAG, "Scheduling thread service type reset with delay")
    mapboxThread.handler.postDelayed({
      // log current thread name to help debug
      logI(TAG, "Executing thread service type reset from ${Thread.currentThread().name} thread")
      mapboxRenderer.resetThreadServiceType()
    }, RESET_THREAD_SERVICE_TYPE_DELAY_MS)
  }

  fun pause() {
    paused = true
    stopRenderLoopWatchdog()
    logI(TAG, "Renderer paused")
  }

  /**
   * Holds frames back until the matching [endRenderablePublish]: the map just became renderable and
   * its renderable listeners are about to run on the Mapbox thread.
   */
  @AnyThread
  fun beginRenderablePublish() {
    pendingRenderablePublishes.incrementAndGet()
  }

  /**
   * The renderable listeners ran. Once none is pending, books a frame: one skipped meanwhile is not
   * booked again by the native map when it has no pending update. While the surface is not prepared
   * yet, [processAndroidSurface] books the frame itself, so this must not set the surface up again.
   */
  @AnyThread
  fun endRenderablePublish() {
    if (pendingRenderablePublishes.decrementAndGet() == 0 && renderThreadPrepared) {
      postPrepareRenderFrame()
    }
  }

  fun resume() {
    paused = false
    logI(
      TAG,
      "Renderer resumed, renderThreadPrepared=$renderThreadPrepared, surface.isValid=${surface?.isValid}"
    )
    // schedule render if we resume not after first create (e.g. bring map back to front)
    renderPreparedGuardedRun(::postPrepareRenderFrame)
    startRenderLoopWatchdog()
  }

  /**
   * Called from [MapboxRenderer.setMap]. Re-triggers render setup if a surface arrived before the
   * map was available (Vulkan path: [VulkanManager] requires the map to be set first).
   */
  @AnyThread
  internal fun onMapSet() {
    renderHandlerThread.post {
      if (isSurfaceUsable() && !renderThreadPrepared) {
        logI(TAG, "Map set, re-triggering render setup with pending surface")
        prepareRenderFrame(width = width, height = height, creatingSurface = true)
      }
    }
  }

  internal fun destroy() {
    trace("destroy") {
      logI(TAG, "destroy")
      stopRenderLoopWatchdog()
      surfaceProcessingLock.withLock {
        if (renderHandlerThread.isRunning) {
          renderHandlerThread.post {
            var synchronousCleanUpNeeded = true
            surfaceProcessingLock.lock()
            try {
              // For OpenGL renderer:
              // It is safe to release main thread immediately (destroyCondition.signal()) if
              // renderer is not ready (i.e. EGLSurface was destroyed and EGLContext was cleared
              // beforehand in onSurfaceDestroyed)
              if (!isRendererReady) {
                destroyCondition.signal()
                surfaceProcessingLock.unlock()
                synchronousCleanUpNeeded = false
              }
              if (nativeMapRenderCreated) {
                releaseAll()
              } else {
                // the native renderer was never created (e.g. the Android surface never
                // became valid), but a RenderEvent may still have been queued regardless
                // (queueRenderEvent() does not check renderer state) - clear it here so it
                // isn't left retaining its runnable's captured objects forever.
                clearRenderEventQueues()
              }
              renderHandlerThread.clearRenderEventQueue()
              fpsManager.destroy()
              clearRendererStateListeners()
              mapboxRenderer.map = null
              renderHandlerThread.stop()
            } finally {
              if (synchronousCleanUpNeeded) {
                destroyCondition.signal()
                surfaceProcessingLock.unlock()
              } else {
                // if the system somehow sent us surfaceCreated / surfaceDestroyed from main thread
                // during async destroy - signal to release the lock on main thread to avoid ANR
                surfaceProcessingLock.withLock {
                  createCondition.signal()
                }
                surfaceProcessingLock.withLock {
                  destroyCondition.signal()
                }
              }
            }
          }
          logI(TAG, "destroy: waiting until all resources will be cleaned up...")
          destroyCondition.await()
          logI(TAG, "destroy: all resources were cleaned up.")
        } else {
          logI(TAG, "destroy: render thread is not running.")
        }
      }
    }
  }

  /**
   * Render-loop watchdog, ticking on mapboxThread while the renderer is resumed.
   *
   * Detects a frame that has been pending ([awaitingNextVsync] is true) for longer than
   * [RENDER_STALL_THRESHOLD_MS] without [doFrame] completing, while the renderer is prepared and
   * the Android surface is valid. A stall like this leaves the map showing a stale frame although
   * the rest of the process keeps working (NAVPOR-10989: ~80 s after a CarPlay to native switch).
   *
   * On detection it logs the render thread's stack trace, which tells apart the two possible
   * causes (thread idle waiting for a VSYNC that never arrives vs. thread blocked inside the frame,
   * e.g. in `eglSwapBuffers`). It deliberately does not attempt any recovery: masking the stall
   * would hide the platform fault in a reproduction. Recovery, if wanted, belongs to the host.
   */
  private val renderLoopWatchdog = object : Runnable {
    override fun run() {
      if (!watchdogRunning.get()) {
        return
      }
      checkRenderLoop()
      if (watchdogRunning.get()) {
        // Via a function, not mapboxThread.handler inline: this object is created in a property
        // initializer, before the secondary constructors assign mapboxThread.
        postRenderLoopWatchdogTick()
      }
    }
  }

  private fun startRenderLoopWatchdog() {
    if (!renderLoopWatchdogEnabled) {
      return
    }
    if (watchdogRunning.compareAndSet(false, true)) {
      watchdogStalledSinceUptimeMs = 0L
      postRenderLoopWatchdogTick()
    }
  }

  private fun stopRenderLoopWatchdog() {
    if (!renderLoopWatchdogEnabled) {
      return
    }
    watchdogRunning.set(false)
    mapboxThread.handler.removeCallbacks(renderLoopWatchdog)
    watchdogStalledSinceUptimeMs = 0L
  }

  private fun postRenderLoopWatchdogTick() {
    mapboxThread.handler.postDelayed(renderLoopWatchdog, RENDER_WATCHDOG_INTERVAL_MS)
  }

  /**
   * Single watchdog check. Internal for tests; production code runs it via [renderLoopWatchdog].
   */
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal fun checkRenderLoop() {
    val now = SystemClock.uptimeMillis()
    val pendingSinceMs = now - frameRequestedUptimeMs
    val stalled = !paused &&
      awaitingNextVsync &&
      renderThreadPrepared &&
      surface?.isValid == true &&
      pendingSinceMs >= RENDER_STALL_THRESHOLD_MS
    if (!stalled) {
      if (watchdogStalledSinceUptimeMs != 0L) {
        logW(
          TAG,
          "Render loop recovered after ${now - watchdogStalledSinceUptimeMs} ms " +
            "(frames completed since stall: ${frameCount - watchdogFrameCountAtStall})"
        )
        watchdogStalledSinceUptimeMs = 0L
      }
      return
    }
    if (watchdogStalledSinceUptimeMs == 0L) {
      watchdogStalledSinceUptimeMs = now
      watchdogFrameCountAtStall = frameCount
      // Force the interval check below to pass so the first stall is reported immediately,
      // rather than being suppressed until RENDER_STALL_LOG_INTERVAL_MS of uptime has passed.
      watchdogLastLogUptimeMs = now - RENDER_STALL_LOG_INTERVAL_MS
    }
    if (now - watchdogLastLogUptimeMs < RENDER_STALL_LOG_INTERVAL_MS) {
      return
    }
    watchdogLastLogUptimeMs = now
    logW(
      TAG,
      "Render loop stall: frame pending for $pendingSinceMs ms, stalled for " +
        "${now - watchdogStalledSinceUptimeMs} ms, frameCount=$frameCount, " +
        "renderEventQueue=${renderEventQueue.size}, nonRenderEventQueue=${nonRenderEventQueue.size}, " +
        "render thread state=${renderHandlerThread.handlerThread.state}\n" +
        renderHandlerThread.handlerThread.stackTrace.joinToString(separator = "\n") { "    at $it" }
    )
  }

  private fun drainQueue(originalQueue: ConcurrentLinkedQueue<RenderEvent>) {
    var event = originalQueue.poll()
    while (event != null) {
      event.runnable?.run()
      event = originalQueue.poll()
    }
  }

  internal companion object {
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal val repaintRenderEvent = RenderEvent(null, true)
    /**
     * `what` code for the typed Message that carries the prepare-render-frame
     * trace frame ID via [Message.arg1]. This class is the sole sender (via
     * [postPrepareRenderFrame]) and receiver (via [handlerCallback]); visible
     * only so tests can assert no retry message is left pending after teardown.
     */
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal const val MSG_PREPARE_RENDER_FRAME = 1
    /**
     * If we hit some issue caused by invalid state (most likely caused by GPU driver) we start
     * rescheduling configuration with that delay in order not to overflood handler thread message queue.
     */
    internal const val RETRY_DELAY_MS = 50L
    /**
     * Default interval for throttling high-frequency render thread logs (in milliseconds),
     * used when [LOG_THROTTLE_INTERVAL_SETTINGS_KEY] is unset or holds a non-Long value.
     */
    internal const val LOG_THROTTLE_INTERVAL_MS = 300L
    /**
     * Delay before calling resetThreadServiceType() on resume to ensure CPU affinity is properly set.
     * This delay helps address timing issues where CPU affinity might not be set immediately
     * when coming back from background.
     */
    internal const val RESET_THREAD_SERVICE_TYPE_DELAY_MS = 300L
    /**
     * Render-loop watchdog tick interval on mapboxThread.
     */
    internal const val RENDER_WATCHDOG_INTERVAL_MS = 1_000L
    /**
     * A frame pending for at least this long while the renderer is resumed and the surface is valid
     * is reported as a render loop stall.
     */
    internal const val RENDER_STALL_THRESHOLD_MS = 2_000L
    /**
     * Minimum interval between stall reports (each includes the render thread stack trace).
     */
    internal const val RENDER_STALL_LOG_INTERVAL_MS = 10_000L
    /**
     * Opt-in switch for the render-loop watchdog (diagnostic only -- it logs a stall report,
     * it does not attempt recovery).
     */
    private const val RENDER_LOOP_WATCHDOG_ENABLED_KEY = "com.mapbox.maps.android.renderLoopWatchdogEnabled"

    /**
     * Override for the render thread's log throttle interval. Not a typed Kotlin API, but the
     * key string is a de facto contract once used -- treat renaming or removing it like a public
     * API change. Read once per [MapboxRenderThread] construction; setting it after a `MapView`
     * already exists has no effect on that instance -- set it before creating the `MapView`
     * (e.g. a warm-up instance built before attaching it to the UI):
     *
     * ```kotlin
     * SettingsServiceFactory.getInstance(SettingsServiceStorageType.NON_PERSISTENT)
     *   .set("com.mapbox.maps.android.renderThreadLogThrottleIntervalMs", Value(5_000L))
     * ```
     *
     * A missing key, a lookup error, or a non-Long value at that key all default to
     * [LOG_THROTTLE_INTERVAL_MS].
     */
    private const val LOG_THROTTLE_INTERVAL_SETTINGS_KEY =
      "com.mapbox.maps.android.renderThreadLogThrottleIntervalMs"

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun resolveLogThrottleIntervalMs(): Long {
      val result = SettingsServiceFactory
        .getInstance(SettingsServiceStorageType.NON_PERSISTENT)
        .get(LOG_THROTTLE_INTERVAL_SETTINGS_KEY, Value(LOG_THROTTLE_INTERVAL_MS))
      return (result.value?.contents as? Long) ?: LOG_THROTTLE_INTERVAL_MS
    }
  }
}