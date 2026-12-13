package com.mapbox.maps.renderer

import android.view.Surface
import androidx.annotation.VisibleForTesting
import com.mapbox.common.MapboxThread
import com.mapbox.maps.ContextMode
import com.mapbox.maps.RenderBackendType

internal open class MapboxSurfaceRenderer : MapboxRenderer {

  private var createSurface = false

  override val widgetRenderer: MapboxWidgetManager

  constructor(
    antialiasingSampleCount: Int,
    contextMode: ContextMode,
    mapName: String,
    mapboxThread: MapboxThread,
  ) : super(mapName) {
    when (supportedRenderBackend) {
      RenderBackendType.VULKAN -> {
        val vkWidgetRenderer = MapboxVkWidgetRenderer()
        widgetRenderer = vkWidgetRenderer
        renderThread = VulkanMapboxRenderThread(
          mapboxRenderer = this,
          mapboxWidgetRenderer = vkWidgetRenderer,
          antialiasingSampleCount = antialiasingSampleCount,
          mapName = mapName,
          mapboxThread = mapboxThread,
        )
        RendererTelemetryEvents.vulkan.increment()
      }
      RenderBackendType.OPEN_GL -> {
        val glWidgetRenderer = MapboxWidgetRenderer(
          antialiasingSampleCount = antialiasingSampleCount,
          mapName = mapName,
        )
        widgetRenderer = glWidgetRenderer
        renderThread = GLMapboxRenderThread(
          mapboxRenderer = this,
          mapboxWidgetRenderer = glWidgetRenderer,
          translucentSurface = false,
          antialiasingSampleCount = antialiasingSampleCount,
          contextMode = contextMode,
          mapName = mapName,
          mapboxThread = mapboxThread,
        )
        RendererTelemetryEvents.openGl.increment()
      }
    }
  }

  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal constructor(renderThread: MapboxRenderThread) : super(mapName = "") {
    widgetRenderer = MapboxWidgetRenderer(
      antialiasingSampleCount = 1,
      mapName = "",
    )
    this.renderThread = renderThread
  }

  fun surfaceChanged(surface: Surface, width: Int, height: Int) {
    if (createSurface) {
      renderThread.onSurfaceCreated(
        surface = surface,
        width = width,
        height = height
      )
      createSurface = false
      notifySurfaceAvailability(true)
    }
    renderThread.onSurfaceSizeChanged(
      width = width,
      height = height
    )
  }

  fun surfaceDestroyed() {
    renderThread.onSurfaceDestroyed()
    notifySurfaceAvailability(false)
  }

  fun surfaceCreated() {
    createSurface = true
  }
}