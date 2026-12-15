package com.mapbox.maps.plugin.locationcomponent.animators

import androidx.annotation.RestrictTo
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorBearingChangedListener

@OptIn(MapboxExperimental::class)
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class PuckBearingAnimator(
  private val indicatorBearingChangedListener: OnIndicatorBearingChangedListener,
  mapThreadDelegate: MapThreadDelegate,
) : PuckAnimator<Double>(Evaluators.DOUBLE, mapThreadDelegate) {

  override var enabled = true

  override fun updateLayer(fraction: Float, value: Double) {
    if (enabled) {
      locationRenderer?.setBearing(value)
      indicatorBearingChangedListener.onIndicatorBearingChanged(value)
    }
  }
}