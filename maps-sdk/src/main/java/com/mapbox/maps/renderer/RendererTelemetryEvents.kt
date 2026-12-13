package com.mapbox.maps.renderer

import com.mapbox.maps.module.TelemetryEvent

internal object RendererTelemetryEvents {
  val vulkan = TelemetryEvent.create("render-backend/vulkan")
  val openGl = TelemetryEvent.create("render-backend/opengl")
}