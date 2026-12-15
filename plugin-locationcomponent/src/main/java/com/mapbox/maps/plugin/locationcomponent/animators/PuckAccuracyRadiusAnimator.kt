package com.mapbox.maps.plugin.locationcomponent.animators

import android.graphics.Color
import androidx.annotation.ColorInt
import androidx.annotation.RestrictTo
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorAccuracyRadiusChangedListener

@OptIn(MapboxExperimental::class)
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class PuckAccuracyRadiusAnimator(
  private val accuracyRadiusChangedListener: OnIndicatorAccuracyRadiusChangedListener,
  mapThreadDelegate: MapThreadDelegate,
) : PuckAnimator<Double>(Evaluators.DOUBLE, mapThreadDelegate) {

  @ColorInt
  internal var accuracyCircleColor = Color.BLUE

  @ColorInt
  internal var accuracyCircleBorderColor = Color.BLUE

  override fun updateLayer(fraction: Float, value: Double) {
    if (enabled) {
      val resolvedValue = 0f.coerceAtLeast(value.toFloat())
      locationRenderer?.setAccuracyRadius(resolvedValue)
      locationRenderer?.styleAccuracy(accuracyCircleColor, accuracyCircleBorderColor)
      accuracyRadiusChangedListener.onIndicatorAccuracyRadiusChanged(value)
    } else {
      locationRenderer?.setAccuracyRadius(0f)
    }
  }
}