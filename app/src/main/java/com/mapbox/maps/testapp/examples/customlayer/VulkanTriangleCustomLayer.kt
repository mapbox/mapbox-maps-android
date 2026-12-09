package com.mapbox.maps.testapp.examples.customlayer

import androidx.annotation.Keep
import com.mapbox.annotation.MapboxExperimental
import com.mapbox.geojson.Point
import com.mapbox.maps.CanonicalTileID
import com.mapbox.maps.CustomLayerRenderConfiguration
import com.mapbox.maps.CustomLayerRenderParameters
import com.mapbox.maps.CustomLayerVulkanHost
import com.mapbox.maps.CustomLayerVulkanInitContext
import com.mapbox.maps.CustomLayerVulkanPrerenderContext
import com.mapbox.maps.CustomLayerVulkanRenderContext
import com.mapbox.maps.Projection
import kotlin.math.pow

@Keep
@OptIn(MapboxExperimental::class)
class VulkanTriangleCustomLayer : CustomLayerVulkanHost {

  private var nativeHandle: Long = 0L
  private val positions = FloatArray(6)
  private val matrix = FloatArray(16)

  override fun initialize(context: CustomLayerVulkanInitContext) {
    if (nativeHandle != 0L) {
      nativeDeinitialize(nativeHandle)
      nativeHandle = 0L
    }
    nativeHandle = nativeInitialize(
      context.instance,
      context.physicalDevice,
      context.device,
      context.getInstanceProcAddr,
      context.numFramesInFlight
    )
  }

  override fun prerender(
    parameters: CustomLayerRenderParameters,
    context: CustomLayerVulkanPrerenderContext
  ): CustomLayerRenderConfiguration {
    return CustomLayerRenderConfiguration.Builder().build()
  }

  override fun render(
    parameters: CustomLayerRenderParameters,
    context: CustomLayerVulkanRenderContext
  ) {
    if (nativeHandle == 0L) {
      return
    }
    val zoomScale = 2.0.pow(parameters.zoom)
    val helsinki = Projection.project(HELSINKI, zoomScale)
    val berlin = Projection.project(BERLIN, zoomScale)
    val kyiv = Projection.project(KYIV, zoomScale)
    positions[0] = helsinki.x.toFloat()
    positions[1] = helsinki.y.toFloat()
    positions[2] = berlin.x.toFloat()
    positions[3] = berlin.y.toFloat()
    positions[4] = kyiv.x.toFloat()
    positions[5] = kyiv.y.toFloat()
    for (i in 0 until 16) {
      matrix[i] = parameters.projectionMatrix[i].toFloat()
    }
    nativeRender(
      nativeHandle,
      context.commandBuffer,
      context.renderPass,
      context.framebuffer,
      context.subpass,
      context.renderPassGenerationId,
      context.colorAttachmentCount,
      context.sampleCount,
      context.frameIndex,
      context.viewportX,
      context.viewportY,
      context.viewportWidth,
      context.viewportHeight,
      parameters.depthRange.min,
      parameters.depthRange.max,
      context.scissorX,
      context.scissorY,
      context.scissorWidth,
      context.scissorHeight,
      matrix,
      positions,
      TriangleCustomLayer.color
    )
  }

  override fun renderToTile(
    tileID: CanonicalTileID,
    context: CustomLayerVulkanRenderContext
  ) {
    // Draped tile rendering is not used by this example.
  }

  override fun deinitialize() {
    if (nativeHandle != 0L) {
      nativeDeinitialize(nativeHandle)
      nativeHandle = 0L
    }
  }

  private external fun nativeInitialize(
    instance: Long,
    physicalDevice: Long,
    device: Long,
    getInstanceProcAddr: Long,
    numFramesInFlight: Int
  ): Long

  private external fun nativeRender(
    stateHandle: Long,
    commandBuffer: Long,
    renderPass: Long,
    framebuffer: Long,
    subpass: Int,
    renderPassGenerationId: Int,
    colorAttachmentCount: Int,
    sampleCount: Int,
    frameIndex: Int,
    viewportX: Float,
    viewportY: Float,
    viewportWidth: Float,
    viewportHeight: Float,
    depthRangeMin: Float,
    depthRangeMax: Float,
    scissorX: Int,
    scissorY: Int,
    scissorWidth: Int,
    scissorHeight: Int,
    projectionMatrix: FloatArray,
    positions: FloatArray,
    colors: FloatArray
  )

  private external fun nativeDeinitialize(stateHandle: Long)

  companion object {
    private val HELSINKI = Point.fromLngLat(25.004, 60.239)
    private val BERLIN = Point.fromLngLat(13.403, 52.562)
    private val KYIV = Point.fromLngLat(30.498, 50.541)

    init {
      System.loadLibrary("example-vulkan-custom-layer")
    }
  }
}