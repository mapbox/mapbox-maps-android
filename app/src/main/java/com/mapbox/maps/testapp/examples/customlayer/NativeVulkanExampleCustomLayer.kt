package com.mapbox.maps.testapp.examples.customlayer

import androidx.annotation.Keep
import com.mapbox.annotation.MapboxExperimental
import com.mapbox.maps.CanonicalTileID
import com.mapbox.maps.CustomLayerRenderConfiguration
import com.mapbox.maps.CustomLayerRenderParameters
import com.mapbox.maps.CustomLayerVulkanHost
import com.mapbox.maps.CustomLayerVulkanInitContext
import com.mapbox.maps.CustomLayerVulkanPrerenderContext
import com.mapbox.maps.CustomLayerVulkanRenderContext

@Keep
@OptIn(MapboxExperimental::class)
class NativeVulkanExampleCustomLayer : CustomLayerVulkanHost {
  @Suppress("unused")
  private var nativeHandle: Long = 0L

  external override fun initialize(context: CustomLayerVulkanInitContext)

  external override fun prerender(
    parameters: CustomLayerRenderParameters,
    context: CustomLayerVulkanPrerenderContext
  ): CustomLayerRenderConfiguration

  external override fun render(
    parameters: CustomLayerRenderParameters,
    context: CustomLayerVulkanRenderContext
  )

  external override fun renderToTile(
    tileID: CanonicalTileID,
    context: CustomLayerVulkanRenderContext
  )

  external override fun deinitialize()

  external fun setColor(red: Float, green: Float, blue: Float, alpha: Float)

  companion object {
    init {
      System.loadLibrary("example-vulkan-custom-layer")
    }
  }
}