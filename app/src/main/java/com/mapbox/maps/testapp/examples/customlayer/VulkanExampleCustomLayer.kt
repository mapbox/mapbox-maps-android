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

/**
 * Example [CustomLayerVulkanHost] rendering a fullscreen quad with Vulkan via JNI.
 *
 * When running on the Vulkan core (`android-core-vulkan`), Mapbox invokes the Vulkan callbacks
 * ([initialize], [prerender], [render], [renderToTile]) and [deinitialize].
 */
@Keep
@OptIn(MapboxExperimental::class)
class VulkanExampleCustomLayer : CustomLayerVulkanHost {

  private var nativeHandle: Long = 0L

  override fun initialize(context: CustomLayerVulkanInitContext) {
    if (nativeHandle != 0L) {
      nativeDeinitializeVulkan(nativeHandle)
      nativeHandle = 0L
    }
    nativeHandle = nativeInitializeVulkan(
      context.instance,
      context.device,
      context.getInstanceProcAddr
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
    val currentColor = color
    nativeRenderVulkan(
      nativeHandle,
      context.commandBuffer,
      context.renderPass,
      context.framebuffer,
      context.subpass,
      context.renderPassGenerationId,
      context.colorAttachmentCount,
      context.sampleCount,
      context.viewportX,
      context.viewportY,
      context.viewportWidth,
      context.viewportHeight,
      context.viewportMinDepth,
      context.viewportMaxDepth,
      context.scissorX,
      context.scissorY,
      context.scissorWidth,
      context.scissorHeight,
      currentColor[0],
      currentColor[1],
      currentColor[2],
      currentColor[3]
    )
  }

  override fun renderToTile(
    tileID: CanonicalTileID,
    context: CustomLayerVulkanRenderContext
  ) {
    if (nativeHandle == 0L) {
      return
    }
    val currentColor = color
    nativeRenderToTileVulkan(
      nativeHandle,
      context.commandBuffer,
      context.renderPass,
      context.subpass,
      context.renderPassGenerationId,
      context.colorAttachmentCount,
      context.sampleCount,
      context.viewportX,
      context.viewportY,
      context.viewportWidth,
      context.viewportHeight,
      context.viewportMinDepth,
      context.viewportMaxDepth,
      context.scissorX,
      context.scissorY,
      context.scissorWidth,
      context.scissorHeight,
      currentColor[0],
      currentColor[1],
      currentColor[2],
      currentColor[3]
    )
  }

  override fun deinitialize() {
    if (nativeHandle != 0L) {
      nativeDeinitializeVulkan(nativeHandle)
      nativeHandle = 0L
    }
  }

  private external fun nativeInitializeVulkan(
    instance: Long,
    device: Long,
    getInstanceProcAddr: Long
  ): Long

  private external fun nativeRenderVulkan(
    nativeHandle: Long,
    commandBuffer: Long,
    renderPass: Long,
    framebuffer: Long,
    subpass: Int,
    renderPassGenerationId: Int,
    colorAttachmentCount: Int,
    sampleCount: Int,
    viewportX: Float,
    viewportY: Float,
    viewportWidth: Float,
    viewportHeight: Float,
    viewportMinDepth: Float,
    viewportMaxDepth: Float,
    scissorX: Int,
    scissorY: Int,
    scissorWidth: Int,
    scissorHeight: Int,
    r: Float,
    g: Float,
    b: Float,
    a: Float
  )

  private external fun nativeRenderToTileVulkan(
    nativeHandle: Long,
    commandBuffer: Long,
    renderPass: Long,
    subpass: Int,
    renderPassGenerationId: Int,
    colorAttachmentCount: Int,
    sampleCount: Int,
    viewportX: Float,
    viewportY: Float,
    viewportWidth: Float,
    viewportHeight: Float,
    viewportMinDepth: Float,
    viewportMaxDepth: Float,
    scissorX: Int,
    scissorY: Int,
    scissorWidth: Int,
    scissorHeight: Int,
    r: Float,
    g: Float,
    b: Float,
    a: Float
  )

  private external fun nativeDeinitializeVulkan(nativeHandle: Long)

  companion object {
    @Volatile
    var color = floatArrayOf(0.0f, 1.0f, 0.0f, 1.0f)

    init {
      System.loadLibrary("example-vulkan-custom-layer")
    }
  }
}