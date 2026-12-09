package com.mapbox.maps.testapp.examples.customlayer.globe

import android.os.SystemClock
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
import kotlin.math.sin

@Keep
@OptIn(MapboxExperimental::class)
class VulkanGlobeCustomLayerHost(
  private val simulatedPointCount: Int = 128,
  private val cubeTesselation: Int = 8,
  private val requestRender: () -> Unit,
) : CustomLayerVulkanHost {

  private var nativeHandle: Long = 0L
  private var startTime = SystemClock.elapsedRealtime()

  private val cubeMesh = CubeMesh(cubeTesselation)
  private val newYorkCube = Cube(
    location = Point.fromLngLat(-74.0060, 40.7128),
    sizeMeters = 2_000_000f,
    altitudeMeters = 1_200_000f,
    colors = intArrayOf(0xfea3aa, 0xf8b88b, 0xfaf884, 0xbaed91, 0xb2cefe, 0xf2a2e8),
    mesh = cubeMesh,
  )

  private val pointsMercData = FloatArray(simulatedPointCount * 3)
  private val pointsEcefData = FloatArray(simulatedPointCount * 3)
  private val simpleMatrices = FloatArray((metricCubeLocations.size + pixelCubeLocations.size) * 16)

  override fun initialize(context: CustomLayerVulkanInitContext) {
    if (nativeHandle != 0L) {
      nativeDeinitialize(nativeHandle)
      nativeHandle = 0L
    }
    startTime = SystemClock.elapsedRealtime()

    val staticCubeVerts = FloatArray(cubeMesh.vertices.size * 3)
    cubeMesh.vertices.forEachIndexed { idx, v ->
      staticCubeVerts[idx * 3] = v.x.toFloat()
      staticCubeVerts[idx * 3 + 1] = v.y.toFloat()
      staticCubeVerts[idx * 3 + 2] = v.z.toFloat()
    }
    val deformedCubeEcef = FloatArray(newYorkCube.ecefVertices.size * 3)
    newYorkCube.ecefVertices.forEachIndexed { idx, v ->
      deformedCubeEcef[idx * 3] = v.x.toFloat()
      deformedCubeEcef[idx * 3 + 1] = v.y.toFloat()
      deformedCubeEcef[idx * 3 + 2] = v.z.toFloat()
    }

    nativeHandle = nativeInitialize(
      context.instance,
      context.physicalDevice,
      context.device,
      context.getInstanceProcAddr,
      context.numFramesInFlight,
      staticCubeVerts,
      deformedCubeEcef,
      newYorkCube.colorVertices.toIntArray(),
      simulatedPointCount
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
    with(parameters) {
      val projectionMatrix = Matrix4f(projectionMatrix)

      // 1 & 2: Collect WVP matrices for metric and pixel cubes.
      var simpleCount = 0
      for (loc in metricCubeLocations) {
        val modelMatrix = createModelMatrixMeters(loc, 100_000f, 100_000f)
        val pModelMatrix = modelMatrix.value.map(Float::toDouble)
        val transformedMatrix = projection.convertMercatorModelMatrix(pModelMatrix, false) ?: continue
        val finalMatrix = projectionMatrix * Matrix4f(transformedMatrix)
        finalMatrix.value.copyInto(simpleMatrices, simpleCount * 16)
        simpleCount++
      }
      for (loc in pixelCubeLocations) {
        val modelMatrix = createModelMatrixPixels(loc, 0f, 128f)
        val pModelMatrix = modelMatrix.value.map(Float::toDouble)
        val transformedMatrix = projection.convertMercatorModelMatrix(pModelMatrix, true) ?: continue
        val finalMatrix = projectionMatrix * Matrix4f(transformedMatrix)
        finalMatrix.value.copyInto(simpleMatrices, simpleCount * 16)
        simpleCount++
      }

      // 3: Deformed cube over New York.
      val globeWvp = projectionMatrix * Matrix4f(projection.modelMatrix)
      val mercModelMatrix = createModelMatrixMeters(
        newYorkCube.location,
        newYorkCube.altitudeMeters,
        newYorkCube.sizeMeters,
      )
      val deformedMercWvp = projectionMatrix * Matrix4f(projection.transitionMatrix) * mercModelMatrix

      // 4: Animated wave points (Cape Town -> Tokyo).
      val elapsed = (SystemClock.elapsedRealtime() - startTime).toDouble() / 1000.0
      val worldSize = Projection.worldSize(2.0.pow(zoom))
      repeat(simulatedPointCount) { index ->
        val phase = index.toDouble() / (simulatedPointCount - 1)
        val wavePhase = M2_PI * phase * 8.0 + elapsed * M2_PI
        val lat = interpolate(CAPE_TOWN.latitude(), TOKYO.latitude(), phase)
        val lng = interpolate(CAPE_TOWN.longitude(), TOKYO.longitude(), phase)
        val altitude = sin(wavePhase) * 300_000.0 + 400_000.0

        val location = Point.fromLngLat(lng, lat)
        val ecef = location.toEcef(altitude)
        val mercator = Projection.latLngToMercatorXY(location)

        val base = index * 3
        pointsEcefData[base] = ecef.x.toFloat()
        pointsEcefData[base + 1] = ecef.y.toFloat()
        pointsEcefData[base + 2] = ecef.z.toFloat()

        pointsMercData[base] = (mercator.x * worldSize).toFloat()
        pointsMercData[base + 1] = (mercator.y * worldSize).toFloat()
        pointsMercData[base + 2] = altitude.toFloat()
      }
      val pointsMercWvp = projectionMatrix * Matrix4f(projection.transitionMatrix)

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
        depthRange.min,
        depthRange.max,
        context.scissorX,
        context.scissorY,
        context.scissorWidth,
        context.scissorHeight,
        simpleMatrices,
        simpleCount,
        deformedMercWvp.value,
        globeWvp.value,
        pointsMercWvp.value,
        globeWvp.value,
        projection.transitionPhase,
        pointsMercData,
        pointsEcefData
      )
      requestRender()
    }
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

  private fun CustomLayerRenderParameters.createModelMatrixPixels(
    location: Point,
    altitude: Float,
    size: Float
  ): Matrix4f {
    val translation = createTranslationMatrix(location, altitude)
    val pixelsToMeters = Projection.getMetersPerPixelAtLatitude(location.latitude(), zoom)
    val scale = createMetricScaleMatrix(size, size, pixelsToMeters, location.latitude())
    return translation * scale
  }

  private fun CustomLayerRenderParameters.createModelMatrixMeters(
    location: Point,
    altitude: Float,
    sizeMeters: Float,
  ): Matrix4f {
    val translation = createTranslationMatrix(location, altitude)
    val metersToPixels = 1.0 / Projection.getMetersPerPixelAtLatitude(location.latitude(), zoom)
    val xSize = sizeMeters * metersToPixels
    val ySize = sizeMeters * metersToPixels
    val scale = createMetricScaleMatrix(xSize, ySize, sizeMeters, location.latitude())
    return translation * scale
  }

  private fun CustomLayerRenderParameters.createTranslationMatrix(
    location: Point,
    altitude: Float,
  ): Matrix4f {
    val mercatorPos = Projection.latLngToMercatorXY(location)
    val worldPos = mercatorPos * Projection.worldSize(2.0.pow(zoom))
    val altitudeScalar = heightScalarForLatitude(location.latitude(), latitude)
    return Matrix4f.translation(worldPos.x, worldPos.y, altitude * altitudeScalar)
  }

  private fun CustomLayerRenderParameters.createMetricScaleMatrix(
    x: Number,
    y: Number,
    z: Number,
    latitude: Double,
  ) = Matrix4f.scale(x, y, z.toDouble() * heightScalarForLatitude(latitude, latitude))

  private fun heightScalarForLatitude(latitude: Double, centerLatitude: Double) =
    Projection.getLatitudeScale(centerLatitude) / Projection.getLatitudeScale(latitude)

  private external fun nativeInitialize(
    instance: Long,
    physicalDevice: Long,
    device: Long,
    getInstanceProcAddr: Long,
    numFramesInFlight: Int,
    staticCubeVerts: FloatArray,
    deformedCubeEcef: FloatArray,
    cubeColors: IntArray,
    simulatedPointCount: Int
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
    simpleMatrices: FloatArray,
    simpleCubeCount: Int,
    deformedMercWvp: FloatArray,
    deformedGlobeWvp: FloatArray,
    pointsMercWvp: FloatArray,
    pointsGlobeWvp: FloatArray,
    transitionPhase: Float,
    pointsMercData: FloatArray,
    pointsEcefData: FloatArray
  )

  private external fun nativeDeinitialize(stateHandle: Long)

  companion object {
    private val CAPE_TOWN = Point.fromLngLat(19.0114, -32.3117)
    private val TOKYO = Point.fromLngLat(139.7543, 35.6821)

    private val metricCubeLocations = listOf(
      Point.fromLngLat(15.4912, 78.2357),
      Point.fromLngLat(25.7294, 66.5039),
      Point.fromLngLat(13.4050, 52.5200),
      Point.fromLngLat(12.4822, 41.8967),
    )

    private val pixelCubeLocations = listOf(
      Point.fromLngLat(-9.1393, 38.7223),
      Point.fromLngLat(0.1276, 51.5072),
      Point.fromLngLat(-21.9408, 64.1470),
    )

    init {
      System.loadLibrary("example-vulkan-custom-layer")
    }
  }
}