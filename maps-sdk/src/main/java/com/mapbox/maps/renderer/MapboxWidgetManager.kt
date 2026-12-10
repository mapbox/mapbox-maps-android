package com.mapbox.maps.renderer

import androidx.annotation.RestrictTo
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.renderer.widget.Widget

/**
 * Common widget management contract shared by the OpenGL ([MapboxWidgetRenderer]) and
 * Vulkan ([MapboxVkWidgetRenderer]) render threads.
 */
@OptIn(MapboxExperimental::class)
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal interface MapboxWidgetManager {
  fun hasWidgets(): Boolean
  fun onSurfaceChanged(width: Int, height: Int)
  fun addWidget(widget: Widget)
  fun removeWidget(widget: Widget): Boolean
  fun cleanUpAllWidgets()
}