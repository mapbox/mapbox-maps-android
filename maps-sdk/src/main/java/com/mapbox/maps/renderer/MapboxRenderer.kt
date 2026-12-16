package com.mapbox.maps.renderer

import android.graphics.Bitmap
import android.graphics.Matrix
import android.view.Surface
import androidx.annotation.AnyThread
import androidx.annotation.MainThread
import androidx.annotation.UiThread
import androidx.annotation.VisibleForTesting
import com.mapbox.bindgen.Expected
import com.mapbox.common.Cancelable
import com.mapbox.maps.DelegatingMapClient
import com.mapbox.maps.Image
import com.mapbox.maps.Map
import com.mapbox.maps.MapView.OnSnapshotReady
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.NativeMapImpl
import com.mapbox.maps.RenderBackendType
import com.mapbox.maps.RenderFrameFinishedCallback
import com.mapbox.maps.RenderModeType
import com.mapbox.maps.Size
import com.mapbox.maps.logI
import com.mapbox.maps.logW
import com.mapbox.maps.renderer.gl.PixelReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal abstract class MapboxRenderer(
  mapName: String,
) : DelegatingMapClient {

  internal lateinit var renderThread: MapboxRenderThread
  internal abstract val widgetRenderer: MapboxWidgetManager

  internal var map: NativeMapImpl? = null

  private var width: Int = 0
  private var height: Int = 0

  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal var pixelReader: PixelReader? = null

  // in order to prevent snapshots being black we capture first moment
  // when map is rendered fully
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal var readyForSnapshot = AtomicBoolean(false)
  private var renderFrameCancelable: Cancelable? = null
  private val renderFrameFinishedCallback = RenderFrameFinishedCallback { eventData ->
    if (eventData.renderMode == RenderModeType.FULL) {
      readyForSnapshot.set(true)
      renderFrameCancelable?.cancel()
    }
  }
  @Suppress("PrivatePropertyName")
  private val TAG = "Mbgl-Renderer" + if (mapName.isNotBlank()) "\\$mapName" else ""

  internal var snapshotLegacyModeEnabled = false
    @MainThread
    get
    @MainThread
    set

  private var surfaceAvailabilityListener: ((available: Boolean) -> Unit)? = null

  /**
   * Sets the listener that is notified when a surface to draw on becomes available (`true`) or is
   * destroyed (`false`), on the main thread. Replaces the previous listener.
   */
  @UiThread
  internal fun setSurfaceAvailabilityListener(listener: ((available: Boolean) -> Unit)?) {
    surfaceAvailabilityListener = listener
  }

  @UiThread
  protected fun notifySurfaceAvailability(available: Boolean) {
    surfaceAvailabilityListener?.invoke(available)
  }

  /**
   * Hands a new Android surface to the render thread. If the map becomes renderable with it, the
   * render thread prepares the surface right away but draws only once the renderable listeners ran,
   * see [beginRenderablePublish].
   */
  @UiThread
  protected fun onNewAndroidSurface(surface: Surface, width: Int, height: Int) {
    notifySurfaceAvailability(true)
    renderThread.onSurfaceCreated(
      surface = surface,
      width = width,
      height = height
    )
  }

  fun onDestroy() {
    widgetRenderer.cleanUpAllWidgets()
    renderThread.destroy()
    renderThread.fpsChangedListener = null
  }

  @AnyThread
  @Synchronized
  fun setMap(map: NativeMapImpl) {
    this.map = map
    renderThread.onMapSet()
  }

  /**
   * Called when the map becomes renderable, before its renderable listeners run on the Mapbox
   * thread. No frame is drawn until the matching [endRenderablePublish].
   */
  fun beginRenderablePublish() {
    renderThread.beginRenderablePublish()
  }

  /** Called on the Mapbox thread once the renderable listeners ran. */
  fun endRenderablePublish() {
    renderThread.endRenderablePublish()
  }

  @AnyThread
  override fun scheduleRepaint() {
    renderThread.scheduleRepaint()
  }

  @AnyThread
  fun queueRenderEvent(runnable: Runnable) {
    renderThread.queueRenderEvent(
      RenderEvent(
        runnable = runnable,
        needRender = true,
      )
    )
  }

  @AnyThread
  fun queueNonRenderEvent(runnable: Runnable) {
    renderThread.queueRenderEvent(
      RenderEvent(
        runnable = runnable,
        needRender = false,
      )
    )
  }

  @RenderThread
  fun createRenderer() {
    map?.createRenderer()
  }

  @RenderThread
  fun onSurfaceChanged(width: Int, height: Int) {
    if (width != this.width || height != this.height) {
      this.width = width
      this.height = height
      renderThread.resize(width, height)
      map?.setSize(Size(width.toFloat(), height.toFloat()))
    }
  }

  @RenderThread
  fun destroyRenderer() {
    map?.destroyRenderer()
    // additionally it's correct moment to release pixel reader while we still have EGL context
    pixelReader?.release()
    pixelReader = null
  }

  @RenderThread
  fun render() {
    map?.render()
  }

  /**
   * Resets the renderer thread service type to Interactive.
   * Must be called on the render thread.
   */
  @MapboxExperimental
  @UiThread
  fun resetThreadServiceType() {
    map?.resetThreadServiceType()
  }

  fun onStop() {
    renderThread.pause()
    renderFrameCancelable?.cancel()
    readyForSnapshot.set(false)
  }

  fun onStart() {
    renderThread.resume()
    renderFrameCancelable = map?.subscribe(renderFrameFinishedCallback)
  }

  @UiThread
  fun onResume() {
    renderThread.scheduleThreadServiceTypeReset()
  }

  @RenderThread
  fun snapshot(): Bitmap? {
    if (!readyForSnapshot.get()) {
      logW(TAG, "Could not take map snapshot because map is not ready yet.")
      return null
    }
    val lock = ReentrantLock()
    val waitCondition = lock.newCondition()
    val legacyMode = snapshotLegacyModeEnabled
    val vulkanThread = renderThread as? VulkanMapboxRenderThread
    lock.withLock {
      var snapshot: Bitmap? = null
      if (vulkanThread != null) {
        performVulkanSnapshot(vulkanThread) { bitmap ->
          lock.withLock {
            snapshot = bitmap
            waitCondition.signal()
          }
        }
      } else {
        renderThread.queueRenderEvent(
          RenderEvent(
            runnable = {
              lock.withLock {
                snapshot = performSnapshot(legacyMode)
                waitCondition.signal()
              }
            },
            needRender = true,
          )
        )
      }
      waitCondition.await(1, TimeUnit.SECONDS)
      return snapshot
    }
  }

  @AnyThread
  fun snapshot(listener: OnSnapshotReady) {
    if (!readyForSnapshot.get()) {
      logW(TAG, "Could not take map snapshot because map is not ready yet.")
      listener.onSnapshotReady(null)
    } else {
      val legacyMode = snapshotLegacyModeEnabled
      val vulkanThread = renderThread as? VulkanMapboxRenderThread
      if (vulkanThread != null) {
        performVulkanSnapshot(vulkanThread) { listener.onSnapshotReady(it) }
        return
      }
      renderThread.queueRenderEvent(
        RenderEvent(
          runnable = { listener.onSnapshotReady(performSnapshot(legacyMode)) },
          needRender = true,
        )
      )
    }
  }

  /**
   * Vulkan presents inside the native render call, so the presented image can not be read from a
   * render event of the same frame. The request is made between frames; the native renderer then
   * copies the next frame and calls back once it was rendered. [onResult] is called exactly once on
   * the render thread, with `null` on any failure.
   */
  @AnyThread
  private fun performVulkanSnapshot(
    vulkanThread: VulkanMapboxRenderThread,
    onResult: (Bitmap?) -> Unit,
  ) {
    vulkanThread.queueRenderEvent(
      RenderEvent(
        runnable = {
          logI(TAG, "Vulkan snapshot requested")
          val requested = try {
            vulkanThread.snapshot { result ->
              // The native code does not expect an exception from the callback.
              try {
                onResult(vulkanSnapshotToBitmap(result))
              } catch (e: Throwable) {
                logW(TAG, "Exception ${e.localizedMessage} happened in the Vulkan snapshot listener")
              }
            }
            true
          } catch (e: Throwable) {
            logW(TAG, "Exception ${e.localizedMessage} happened when requesting Vulkan snapshot")
            onResult(null)
            false
          }
          if (requested) {
            // The request does not render a frame, so one is requested for it to be copied.
            vulkanThread.queueRenderEvent(RenderEvent(runnable = null, needRender = true))
          }
        },
        needRender = false,
      )
    )
  }

  @RenderThread
  private fun vulkanSnapshotToBitmap(result: Expected<String, Image>): Bitmap? {
    try {
      if (result.isError) {
        logW(TAG, "Could not take map snapshot: ${result.error}")
        return null
      }
      val image = result.value!!
      val buffer = image.data.buffer
      if (image.width <= 0 || image.height <= 0 || buffer.remaining() < image.width.toLong() * image.height * 4) {
        logW(
          TAG,
          "Could not take map snapshot because Vulkan image data is invalid: " +
            "${image.width}x${image.height}, ${buffer.remaining()} bytes."
        )
        return null
      }
      // Vulkan rows are top-down and alpha is already opaque: no flip needed
      return Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888).apply {
        copyPixelsFromBuffer(buffer)
      }
    } catch (e: Throwable) {
      logW(TAG, "Exception ${e.localizedMessage} happened when reading Vulkan snapshot")
      return null
    }
  }

  @AnyThread
  fun setMaximumFps(fps: Int) {
    if (fps <= 0) {
      logW(TAG, "Maximum FPS could not be <= 0, ignoring $fps value.")
      return
    }
    renderThread.setUserRefreshRate(fps)
  }

  @AnyThread
  fun clearMaximumFps() {
    renderThread.clearUserRefreshRate()
  }

  @AnyThread
  @Synchronized
  fun setOnFpsChangedListener(listener: OnFpsChangedListener) {
    renderThread.fpsChangedListener = listener
  }

  @RenderThread
  private fun performSnapshot(legacyMode: Boolean): Bitmap? {
    if (width == 0 && height == 0) {
      logW(TAG, "Could not take map snapshot because map is not ready yet.")
      return null
    }

    if (pixelReader == null || pixelReader?.width != width || pixelReader?.height != height || pixelReader?.legacyMode != legacyMode) {
      pixelReader?.release()
      pixelReader = PixelReader(width, height, legacyMode)
    }
    val pixelReader = pixelReader!!

    try {
      val buffer = pixelReader.readPixels()
      buffer.rewind()
      val flipped = Bitmap.createBitmap(
        width,
        height,
        Bitmap.Config.ARGB_8888
      ).apply {
        copyPixelsFromBuffer(buffer)
      }
      val cx = width / 2.0f
      val cy = height / 2.0f
      try {
        return Bitmap.createBitmap(
          flipped,
          0, 0,
          width, height,
          Matrix().apply { postScale(1f, -1f, cx, cy) },
          true
        )
      } finally {
        flipped.recycle()
      }
    } catch (e: Throwable) {
      logW(TAG, "Exception ${e.localizedMessage} happened when reading pixels")
      if (!pixelReader.legacyMode) {
        logW(TAG, "Re-creating PixelReader with no PBO support and making snapshot again")
        pixelReader.release()
        this.pixelReader = PixelReader(
          width = pixelReader.width,
          height = pixelReader.height,
          legacyMode = true
        )
        return performSnapshot(legacyMode = true)
      }
    }
    return null
  }

  companion object {
    internal val supportedRenderBackend: RenderBackendType by lazy {
      Map.getSupportedRenderBackend()
    }
  }
}