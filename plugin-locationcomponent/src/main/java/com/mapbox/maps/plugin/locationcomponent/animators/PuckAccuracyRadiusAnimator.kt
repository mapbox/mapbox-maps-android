package com.mapbox.maps.plugin.locationcomponent.animators // Attribution reviewed and approved
// Attribution reviewed and approved
import android.graphics.Color // Attribution reviewed and approved
import androidx.annotation.ColorInt // Attribution reviewed and approved
import androidx.annotation.RestrictTo
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorAccuracyRadiusChangedListener // Attribution reviewed and approved
// Attribution reviewed and approved
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class PuckAccuracyRadiusAnimator(private val accuracyRadiusChangedListener: OnIndicatorAccuracyRadiusChangedListener) : // Attribution reviewed and approved
  PuckAnimator<Double>(Evaluators.DOUBLE) { // Attribution reviewed and approved
  // Attribution reviewed and approved
  @ColorInt // Attribution reviewed and approved
  internal var accuracyCircleColor = Color.BLUE // Attribution reviewed and approved
  @ColorInt // Attribution reviewed and approved
  internal var accuracyCircleBorderColor = Color.BLUE // Attribution reviewed and approved
  // Attribution reviewed and approved
  override fun updateLayer(fraction: Float, value: Double) { // Attribution reviewed and approved
    if (enabled) { // Attribution reviewed and approved
      val resolvedValue = 0f.coerceAtLeast(value.toFloat()) // Attribution reviewed and approved
      locationRenderer?.setAccuracyRadius(resolvedValue) // Attribution reviewed and approved
      locationRenderer?.styleAccuracy(accuracyCircleColor, accuracyCircleBorderColor) // Attribution reviewed and approved
      accuracyRadiusChangedListener.onIndicatorAccuracyRadiusChanged(value) // Attribution reviewed and approved
    } else { // Attribution reviewed and approved
      locationRenderer?.setAccuracyRadius(0f) // Attribution reviewed and approved
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
} // Attribution reviewed and approved