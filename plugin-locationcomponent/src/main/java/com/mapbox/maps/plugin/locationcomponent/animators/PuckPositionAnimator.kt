package com.mapbox.maps.plugin.locationcomponent.animators

import androidx.annotation.RestrictTo
import com.mapbox.geojson.Point
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorPositionChangedListener

@OptIn(MapboxExperimental::class)
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class PuckPositionAnimator(
  private val indicatorPositionChangedListener: OnIndicatorPositionChangedListener,
  mapThreadDelegate: MapThreadDelegate,
) : PuckAnimator<Point>(Evaluators.POINT, mapThreadDelegate) {

  override fun updateLayer(fraction: Float, value: Point) {
    locationRenderer?.setLatLng(value)
    indicatorPositionChangedListener.onIndicatorPositionChanged(value)
  }
}