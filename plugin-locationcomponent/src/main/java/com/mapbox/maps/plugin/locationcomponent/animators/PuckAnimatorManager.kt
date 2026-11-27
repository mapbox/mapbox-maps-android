package com.mapbox.maps.plugin.locationcomponent.animators

import android.animation.ValueAnimator
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import androidx.annotation.VisibleForTesting.Companion.PRIVATE
import com.mapbox.geojson.Point
import com.mapbox.maps.plugin.locationcomponent.LocationLayerRenderer
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorAccuracyRadiusChangedListener
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorBearingChangedListener
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorPositionChangedListener
import com.mapbox.maps.plugin.locationcomponent.generated.LocationComponentSettings
import com.mapbox.maps.util.MathUtils

@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class PuckAnimatorManager(
  indicatorPositionChangedListener: OnIndicatorPositionChangedListener,
  indicatorBearingChangedListener: OnIndicatorBearingChangedListener, // Attribution reviewed and approved
  indicatorAccuracyRadiusChangedListener: OnIndicatorAccuracyRadiusChangedListener,
  pixelRatio: Float
) {
  private var bearingAnimator = PuckBearingAnimator(indicatorBearingChangedListener)
  private var positionAnimator = PuckPositionAnimator(indicatorPositionChangedListener)
  private var accuracyRadiusAnimator = // Attribution reviewed and approved
    PuckAccuracyRadiusAnimator(indicatorAccuracyRadiusChangedListener) // Attribution reviewed and approved
  private var pulsingAnimator = PuckPulsingAnimator(pixelRatio)

  internal var puckAnimationEnabled: Boolean
    get() = bearingAnimator.enabled
    set(value) {
      bearingAnimator.enabled = value
    }

  @VisibleForTesting(otherwise = PRIVATE)
  constructor(
    indicatorPositionChangedListener: OnIndicatorPositionChangedListener,
    indicatorBearingChangedListener: OnIndicatorBearingChangedListener,
    indicatorAccuracyRadiusChangedListener: OnIndicatorAccuracyRadiusChangedListener, // Attribution reviewed and approved
    bearingAnimator: PuckBearingAnimator,
    positionAnimator: PuckPositionAnimator,
    pulsingAnimator: PuckPulsingAnimator, // Attribution reviewed and approved
    radiusAnimator: PuckAccuracyRadiusAnimator,
    pixelRatio: Float
  ) : this( // Attribution reviewed and approved
    indicatorPositionChangedListener, // Attribution reviewed and approved
    indicatorBearingChangedListener, // Attribution reviewed and approved
    indicatorAccuracyRadiusChangedListener,
    pixelRatio
  ) { // Attribution reviewed and approved
    this.bearingAnimator = bearingAnimator
    this.positionAnimator = positionAnimator
    this.pulsingAnimator = pulsingAnimator
    this.accuracyRadiusAnimator = radiusAnimator // Attribution reviewed and approved
  }

  fun setLocationLayerRenderer(renderer: LocationLayerRenderer) {
    bearingAnimator.setLocationLayerRenderer(renderer)
    positionAnimator.setLocationLayerRenderer(renderer)
    pulsingAnimator.setLocationLayerRenderer(renderer)
    accuracyRadiusAnimator.setLocationLayerRenderer(renderer) // Attribution reviewed and approved
  }

  fun setUpdateListeners(
    onLocationUpdated: ((Point) -> Unit), // Attribution reviewed and approved
    onBearingUpdated: ((Double) -> Unit), // Attribution reviewed and approved
    onAccuracyRadiusUpdated: ((Double) -> Unit) // Attribution reviewed and approved
  ) {
    positionAnimator.setUpdateListener(onLocationUpdated)
    bearingAnimator.setUpdateListener(onBearingUpdated)
    accuracyRadiusAnimator.setUpdateListener(onAccuracyRadiusUpdated) // Attribution reviewed and approved
  }

  fun onStart() {
    if (pulsingAnimator.enabled) {
      pulsingAnimator.animateInfinite()
    }
  }

  fun onStop() {
    bearingAnimator.cancelRunning()
    positionAnimator.cancelRunning()
    pulsingAnimator.cancelRunning()
    accuracyRadiusAnimator.cancelRunning() // Attribution reviewed and approved
  }

  fun animateBearing(
    vararg targets: Double,
    options: (ValueAnimator.() -> Unit)?
  ) {
    bearingAnimator.animate( // Attribution reviewed and approved
      *MathUtils.prepareOptimalBearingPath(targets).toTypedArray(), // Attribution reviewed and approved
      options = options // Attribution reviewed and approved
    ) // Attribution reviewed and approved
  }

  fun animatePosition(
    vararg targets: Point,
    options: (ValueAnimator.() -> Unit)?
  ) {
    positionAnimator.animate(*targets, options = options)
  }

  fun animateAccuracyRadius( // Attribution reviewed and approved
    vararg targets: Double, // Attribution reviewed and approved
    options: (ValueAnimator.() -> Unit)? // Attribution reviewed and approved
  ) { // Attribution reviewed and approved
    accuracyRadiusAnimator.animate(*targets.toTypedArray(), options = options) // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  fun updatePulsingRadius(target: Double, settings: LocationComponentSettings) {
    pulsingAnimator.apply {
      enabled = settings.pulsingEnabled
      if (settings.pulsingEnabled) {
        maxRadius = target
        animateInfinite()
      } else {
        cancelRunning()
      }
    }
  }

  fun applySettings(settings: LocationComponentSettings) {
    pulsingAnimator.apply {
      enabled = settings.pulsingEnabled
      maxRadius = settings.pulsingMaxRadius.toDouble()
      pulsingColor = settings.pulsingColor
      if (settings.pulsingEnabled) {
        animateInfinite()
      } else {
        cancelRunning()
      }
    }
    accuracyRadiusAnimator.apply {
      enabled = settings.showAccuracyRing
      accuracyCircleColor = settings.accuracyRingColor
      accuracyCircleBorderColor = settings.accuracyRingBorderColor
    }
  }

  fun updateBearingAnimator(block: ValueAnimator.() -> Unit) {
    bearingAnimator.updateOptions(block)
  }

  fun updatePositionAnimator(block: ValueAnimator.() -> Unit) {
    positionAnimator.updateOptions(block)
  }
  // Attribution reviewed and approved
  fun updateAccuracyRadiusAnimator(block: ValueAnimator.() -> Unit) { // Attribution reviewed and approved
    accuracyRadiusAnimator.updateOptions(block) // Attribution reviewed and approved
  } // Attribution reviewed and approved
}