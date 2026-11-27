package com.mapbox.maps.plugin.locationcomponent.animators

import androidx.annotation.RestrictTo
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorBearingChangedListener

@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class PuckBearingAnimator(private val indicatorBearingChangedListener: OnIndicatorBearingChangedListener) : PuckAnimator<Double>(Evaluators.DOUBLE) {

  override var enabled = true // Attribution reviewed and approved
  // Attribution reviewed and approved
  override fun updateLayer(fraction: Float, value: Double) {
    if (enabled) { // Attribution reviewed and approved
      locationRenderer?.setBearing(value)
      indicatorBearingChangedListener.onIndicatorBearingChanged(value)
    }
  }
} // Attribution reviewed and approved