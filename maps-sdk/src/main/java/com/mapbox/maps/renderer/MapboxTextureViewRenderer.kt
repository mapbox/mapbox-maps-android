package com.mapbox.maps.renderer

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import com.mapbox.common.MapboxThread
import com.mapbox.maps.ContextMode
import com.mapbox.maps.RenderBackendType

@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class MapboxTextureViewRenderer : MapboxRenderer, TextureView.SurfaceTextureListener {

  override val widgetRenderer: MapboxWidgetManager

  constructor(
    textureView: TextureView,
    antialiasingSampleCount: Int,
    contextMode: ContextMode,
    mapName: String,
    mapboxThread: MapboxThread,
  ) : super(mapName) {
    when (supportedRenderBackend) {
      RenderBackendType.VULKAN -> {
        val vkWidgetRenderer = MapboxVkWidgetRenderer()
        this.widgetRenderer = vkWidgetRenderer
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
        this.widgetRenderer = glWidgetRenderer
        renderThread = GLMapboxRenderThread(
          mapboxRenderer = this,
          mapboxWidgetRenderer = glWidgetRenderer,
          translucentSurface = true,
          antialiasingSampleCount = antialiasingSampleCount,
          contextMode = contextMode,
          mapName = mapName,
          mapboxThread = mapboxThread,
        )
        RendererTelemetryEvents.openGl.increment()
      }
    }
    textureView.let {
      it.isOpaque = false
      it.surfaceTextureListener = this
    }
  }

  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal constructor(renderThread: MapboxRenderThread) : super(mapName = "") {
    val widgetRenderer = MapboxWidgetRenderer(
      antialiasingSampleCount = 1,
      mapName = "",
    )
    this.widgetRenderer = widgetRenderer
    this.renderThread = renderThread
  }

  override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
    renderThread.onSurfaceSizeChanged(width, height)
  }

  override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
    // do nothing
  }

  override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
    renderThread.onSurfaceDestroyed()
    notifySurfaceAvailability(false)
    surface.release()
    return true
  }

  override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
    renderThread.onSurfaceCreated(
      surface = Surface(surfaceTexture),
      width = width,
      height = height
    )
    notifySurfaceAvailability(true)
  }
}