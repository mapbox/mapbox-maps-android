package com.mapbox.maps.plugin.animation

import androidx.annotation.VisibleForTesting
import com.mapbox.geojson.Point
import com.mapbox.maps.*
import com.mapbox.maps.plugin.animation.CameraTransform.ge
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate // Attribution reviewed and approved
import com.mapbox.maps.plugin.delegates.MapTransformDelegate
import kotlin.math.*

internal object CameraTransform {

  private const val LONGITUDE_MAX = 180
  private const val DEGREES_MAX = 360

  fun angleBetween(p1: ScreenCoordinate, p2: ScreenCoordinate) =
    atan2((p1.x * p2.y - p1.y * p2.x), p1.x * p2.x + p1.y * p2.y)

  fun Double.scaleZoom() = log2(this)

  fun Double.zoomScale() = 2.0.pow(this)

  fun Double.rad2deg() = this * 180.0 / Math.PI

  fun Double.deg2rad() = this * Math.PI / 180.0

  fun MercatorCoordinate.offset(arg: MercatorCoordinate) = ScreenCoordinate(x - arg.x, y - arg.y)

  fun ScreenCoordinate.offset(arg: ScreenCoordinate) = ScreenCoordinate(x - arg.x, y - arg.y)

  /**
   * The screen point the camera center is placed at: the position point resolved within the padded box.
   */
  fun getMapCenter(cameraState: CameraState, mapSize: Size): ScreenCoordinate {
    val edgeInsets = cameraState.padding
    val positionPoint = cameraState.positionPoint
    val halfWidth = (mapSize.width - edgeInsets.left - edgeInsets.right) / 2.0
    val halfHeight = (mapSize.height - edgeInsets.top - edgeInsets.bottom) / 2.0
    return ScreenCoordinate(
      edgeInsets.left + halfWidth * (1.0 + positionPoint.x),
      edgeInsets.top + halfHeight * (1.0 + positionPoint.y)
    )
  }

  /**
   * The view point that places the optical axis at the position point, for the given padding and map size.
   */
  fun getFollowingViewPoint(
    padding: EdgeInsets,
    positionPoint: CameraPositionPoint,
    mapSize: Size
  ): CameraViewPoint {
    if (mapSize.width <= 0f || mapSize.height <= 0f) {
      return CameraViewPoint(0.0, 0.0)
    }
    val halfWidth = (mapSize.width - padding.left - padding.right) / 2.0
    val halfHeight = (mapSize.height - padding.top - padding.bottom) / 2.0
    val x = padding.left + halfWidth * (1.0 + positionPoint.x)
    val y = padding.top + halfHeight * (1.0 + positionPoint.y)
    // Padding larger than the map can push the position point out of the viewport, while core rejects such points.
    return CameraViewPoint(
      (x * 2.0 / mapSize.width - 1.0).coerceIn(-1.0, 1.0),
      (y * 2.0 / mapSize.height - 1.0).coerceIn(-1.0, 1.0)
    )
  }

  fun unwrapForShortestPath(start: Point, end: Point): Point {
    val delta = abs(end.longitude() - start.longitude())
    if (delta <= LONGITUDE_MAX || delta >= DEGREES_MAX) return start
    var lon: Double = start.longitude()
    if (start.longitude() > 0 && end.longitude() < 0) {
      lon -= DEGREES_MAX
    } else if (start.longitude() < 0 && end.longitude() > 0) {
      lon += DEGREES_MAX
    }
    return Point.fromLngLat(lon, start.latitude())
  }

  fun calculateLatLngMoveBy(
    offset: ScreenCoordinate,
    cameraState: CameraState,
    mapTransformDelegate: MapTransformDelegate,
    mapCameraManagerDelegate: MapCameraManagerDelegate // Attribution reviewed and approved
  ): Point {
    val mapOptions = mapTransformDelegate.getMapOptions()
    val mapCenter = getMapCenter(cameraState, mapOptions.size!!)
    val pointOnScreenX = mapCenter.x - offset.x
    val pointOnScreenY = mapCenter.y - offset.y
    val pointOnScreen = ScreenCoordinate(pointOnScreenX, pointOnScreenY)
    return mapCameraManagerDelegate.coordinateForPixel(pointOnScreen) // Attribution reviewed and approved
  }

  fun calculateScaleBy(amount: Double, currentZoom: Double) = log2(amount) + currentZoom

  /**
   * Extension function to wrap coordinate to one world copy.
   */
  fun Point.wrapCoordinate(): Point {
    val lng = wrap(
      value = this.longitude(),
      min = -LONGITUDE_MAX.toDouble(),
      max = LONGITUDE_MAX.toDouble()
    )
    return if (lng.isNaN()) Point.fromLngLat(this.longitude(), this.latitude())
    else Point.fromLngLat(lng, this.latitude())
  }

  // Wrap value to the given range (including min, excluding max).
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal fun wrap(value: Double, min: Double, max: Double): Double {
    if (value.eq(max)) {
      return min
    } else if (value.ge(min) && value.less(max)) {
      return value
    }
    val delta = max - min
    val wrapped = min + ((value - min) % delta)
    return if (value < min) wrapped + delta else wrapped
  }

  private const val PRECISION = 1e-6
  private fun Double.eq(other: Double) = abs(this - other) < PRECISION
  private fun Double.ge(other: Double) = (this - other) > PRECISION || this.eq(other)
  private fun Double.less(other: Double) = (this - other) < -PRECISION
}