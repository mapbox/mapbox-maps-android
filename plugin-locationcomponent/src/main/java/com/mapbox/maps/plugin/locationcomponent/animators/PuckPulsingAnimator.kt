package com.mapbox.maps.plugin.locationcomponent.animators

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.graphics.Color
import androidx.annotation.ColorInt
import androidx.annotation.RestrictTo
import androidx.core.view.animation.PathInterpolatorCompat
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import com.mapbox.maps.threading.AnimationThreadController

@OptIn(MapboxExperimental::class)
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class PuckPulsingAnimator(
  private val pixelRatio: Float = 1.0f,
  mapThreadDelegate: MapThreadDelegate,
) : PuckAnimator<Double>(Evaluators.DOUBLE, mapThreadDelegate) {
  var maxRadius: Double = DEFAULT_RADIUS_DP * pixelRatio

  @ColorInt
  var pulsingColor: Int = Color.BLUE
  private var pulseFadeEnabled = true

  init {
    duration = PULSING_DEFAULT_DURATION
    repeatMode = RESTART
    repeatCount = INFINITE
    interpolator = PULSING_DEFAULT_INTERPOLATOR
    addListener(object : AnimatorListenerAdapter() {
      override fun onAnimationRepeat(animation: Animator) {
        super.onAnimationRepeat(animation)
        setObjectValues(0.0, maxRadius)
      }
    })
  }

  fun animateInfinite() {
    if (maxRadius <= 0.0) {
      maxRadius = DEFAULT_RADIUS_DP * pixelRatio
    }
    // Check on the animator thread, so cancels already posted there run first.
    AnimationThreadController.jumpToAnimatorThreadIfNeeded {
      if (!isRunning) {
        animate(0.0, maxRadius)
      }
    }
  }

  override fun updateLayer(fraction: Float, value: Double) {
    var opacity = 1.0f
    if (pulseFadeEnabled) {
      opacity = (1.0f - (value / maxRadius).toFloat()).coerceIn(0.0f, 1.0f)
    }
    locationRenderer?.updatePulsingUi(
      pulsingColor,
      value.toFloat(),
      if (fraction <= 0.1f) 0f else opacity
    )
  }

  internal companion object {
    const val PULSING_DEFAULT_DURATION = 3_000L
    const val DEFAULT_RADIUS_DP = 10.0
    private val PULSING_DEFAULT_INTERPOLATOR = PathInterpolatorCompat.create(
      0.0f,
      0.0f,
      0.25f,
      1.0f
    )
  }
}