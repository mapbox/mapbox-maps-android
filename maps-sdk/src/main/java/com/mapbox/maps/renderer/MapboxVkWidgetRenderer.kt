package com.mapbox.maps.renderer

import android.graphics.Bitmap
import androidx.annotation.AnyThread
import androidx.annotation.RestrictTo
import com.mapbox.bindgen.DataRef
import com.mapbox.maps.IVulkanManager
import com.mapbox.maps.Image
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.logW
import com.mapbox.maps.renderer.widget.BitmapWidgetRenderer
import com.mapbox.maps.renderer.widget.Widget
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Tracks [Widget] instances for the Vulkan backend and synchronizes dirty widget images,
 * transforms, and removals to native [IVulkanManager] on the render thread.
 */
@OptIn(MapboxExperimental::class)
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class MapboxVkWidgetRenderer(
  private val bitmapConverter: (Bitmap) -> Image = ::bitmapToMapboxImage,
) : MapboxWidgetManager {
  private class WidgetState(
    val id: Long,
    val widget: Widget,
    var syncedBitmapVersion: Long = 0L,
    var syncedTransformVersion: Long = 0L,
    var syncedSurfaceWidth: Int = 0,
    var syncedSurfaceHeight: Int = 0,
    var unsupportedRendererLogged: Boolean = false,
  )

  private val mutationLock = ReentrantLock()
  private val nextId = AtomicLong(1L)
  private val widgets = CopyOnWriteArrayList<WidgetState>()
  private val removedIds = ArrayList<Long>()

  @Volatile
  private var surfaceWidth: Int = 0

  @Volatile
  private var surfaceHeight: Int = 0

  private var clearPending: Boolean = false

  @AnyThread
  override fun hasWidgets(): Boolean = widgets.isNotEmpty()

  @AnyThread
  override fun addWidget(widget: Widget) {
    mutationLock.withLock {
      if (widgets.any { it.widget == widget }) {
        return
      }
      widgets.add(WidgetState(id = nextId.getAndIncrement(), widget = widget))
    }
  }

  @AnyThread
  override fun removeWidget(widget: Widget): Boolean {
    return mutationLock.withLock {
      val state = widgets.firstOrNull { it.widget == widget } ?: return false
      widgets.remove(state)
      widget.setTriggerRepaintAction(null)
      removedIds.add(state.id)
      true
    }
  }

  @AnyThread
  override fun cleanUpAllWidgets() {
    mutationLock.withLock {
      for (state in widgets) {
        state.widget.setTriggerRepaintAction(null)
      }
      widgets.clear()
      removedIds.clear()
      clearPending = true
    }
  }

  @RenderThread
  override fun onSurfaceChanged(width: Int, height: Int) {
    surfaceWidth = width
    surfaceHeight = height
  }

  @RenderThread
  fun resetNativeSyncState() {
    mutationLock.withLock {
      removedIds.clear()
      clearPending = false
    }
    for (state in widgets) {
      state.syncedBitmapVersion = 0L
      state.syncedTransformVersion = 0L
      state.syncedSurfaceWidth = 0
      state.syncedSurfaceHeight = 0
    }
  }

  @RenderThread
  fun syncToNative(vulkanManager: IVulkanManager) {
    var shouldClear = false
    var idsToRemove: List<Long> = emptyList()
    mutationLock.withLock {
      if (clearPending) {
        shouldClear = true
        clearPending = false
      }
      if (removedIds.isNotEmpty()) {
        idsToRemove = ArrayList(removedIds)
        removedIds.clear()
      }
    }

    if (shouldClear) {
      vulkanManager.clearWidgets()
    }
    for (removedId in idsToRemove) {
      vulkanManager.removeWidget(removedId)
    }

    val width = surfaceWidth
    val height = surfaceHeight
    if (widgets.isEmpty() || width <= 0 || height <= 0) {
      return
    }

    for (state in widgets) {
      val bitmapRenderer = state.widget.renderer as? BitmapWidgetRenderer
      if (bitmapRenderer == null) {
        if (!state.unsupportedRendererLogged) {
          logW(
            TAG,
            "Skipping widget ${state.widget::class.java.simpleName}: " +
              "Vulkan backend only supports BitmapWidgetRenderer."
          )
          state.unsupportedRendererLogged = true
        }
        continue
      }
      val snapshot = bitmapRenderer.withLockedSnapshot(
        syncedBitmapVersion = state.syncedBitmapVersion,
        bitmapConverter = bitmapConverter,
      ) ?: continue

      if (snapshot.convertedImage != null) {
        vulkanManager.setWidgetImage(state.id, snapshot.convertedImage)
        state.syncedBitmapVersion = snapshot.bitmapVersion
      }

      if (state.syncedTransformVersion != snapshot.transformVersion ||
        state.syncedSurfaceWidth != width ||
        state.syncedSurfaceHeight != height
      ) {
        val halfW = snapshot.bitmapWidth / 2f
        val halfH = snapshot.bitmapHeight / 2f
        val centerX = BitmapWidgetRenderer.computeCenterX(snapshot.position, width, halfW)
        val centerY = BitmapWidgetRenderer.computeCenterY(snapshot.position, height, halfH)
        vulkanManager.setWidgetTransform(
          state.id,
          centerX,
          centerY,
          snapshot.bitmapWidth.toFloat(),
          snapshot.bitmapHeight.toFloat(),
          snapshot.rotationDegrees,
        )
        state.syncedTransformVersion = snapshot.transformVersion
        state.syncedSurfaceWidth = width
        state.syncedSurfaceHeight = height
      }
    }
  }

  private companion object {
    private const val TAG = "MapboxVkWidgetRenderer"

    fun bitmapToMapboxImage(bitmap: Bitmap): Image {
      val argbBitmap = if (bitmap.config == Bitmap.Config.ARGB_8888) {
        bitmap
      } else {
        bitmap.copy(Bitmap.Config.ARGB_8888, false)
      }
      try {
        val nativeDataRef = DataRef.allocateNative(argbBitmap.byteCount)
        argbBitmap.copyPixelsToBuffer(nativeDataRef.buffer)
        return Image(argbBitmap.width, argbBitmap.height, nativeDataRef)
      } finally {
        if (argbBitmap !== bitmap) {
          argbBitmap.recycle()
        }
      }
    }
  }
}