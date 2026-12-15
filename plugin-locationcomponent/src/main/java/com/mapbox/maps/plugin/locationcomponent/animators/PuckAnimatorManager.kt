package com.mapbox.maps.plugin.locationcomponent.animators

import android.animation.ValueAnimator
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import androidx.annotation.VisibleForTesting.Companion.PRIVATE
import com.mapbox.geojson.Point
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import com.mapbox.maps.plugin.locationcomponent.LocationLayerRenderer
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorAccuracyRadiusChangedListener
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorBearingChangedListener
import com.mapbox.maps.plugin.locationcomponent.OnIndicatorPositionChangedListener
import com.mapbox.maps.plugin.locationcomponent.generated.LocationComponentSettings
import com.mapbox.maps.util.MathUtils

@OptIn(MapboxExperimental::class)
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class PuckAnimatorManager(
  indicatorPositionChangedListener: OnIndicatorPositionChangedListener,
  indicatorBearingChangedListener: OnIndicatorBearingChangedListener,
  indicatorAccuracyRadiusChangedListener: OnIndicatorAccuracyRadiusChangedListener,
  pixelRatio: Float,
  mapThreadDelegate: MapThreadDelegate,
) {
  private var bearingAnimator = PuckBearingAnimator(indicatorBearingChangedListener, mapThreadDelegate)
  private var positionAnimator = PuckPositionAnimator(indicatorPositionChangedListener, mapThreadDelegate)
  private var accuracyRadiusAnimator =
    PuckAccuracyRadiusAnimator(indicatorAccuracyRadiusChangedListener, mapThreadDelegate)
  private var pulsingAnimator = PuckPulsingAnimator(pixelRatio, mapThreadDelegate)

  private var isStarted = false
  private var isPuckVisible = false

  internal var puckAnimationEnabled: Boolean
    get() = bearingAnimator.enabled
    set(value) {
      bearingAnimator.enabled = value
    }

  @VisibleForTesting(otherwise = PRIVATE)
  constructor(
    indicatorPositionChangedListener: OnIndicatorPositionChangedListener,
    indicatorBearingChangedListener: OnIndicatorBearingChangedListener,
    indicatorAccuracyRadiusChangedListener: OnIndicatorAccuracyRadiusChangedListener,
    bearingAnimator: PuckBearingAnimator,
    positionAnimator: PuckPositionAnimator,
    pulsingAnimator: PuckPulsingAnimator,
    radiusAnimator: PuckAccuracyRadiusAnimator,
    pixelRatio: Float,
    mapThreadDelegate: MapThreadDelegate
  ) : this(
    indicatorPositionChangedListener,
    indicatorBearingChangedListener,
    indicatorAccuracyRadiusChangedListener,
    pixelRatio,
    mapThreadDelegate
  ) {
    this.bearingAnimator = bearingAnimator
    this.positionAnimator = positionAnimator
    this.pulsingAnimator = pulsingAnimator
    this.accuracyRadiusAnimator = radiusAnimator
  }

  fun setLocationLayerRenderer(renderer: LocationLayerRenderer) {
    bearingAnimator.setLocationLayerRenderer(renderer)
    positionAnimator.setLocationLayerRenderer(renderer)
    pulsingAnimator.setLocationLayerRenderer(renderer)
    accuracyRadiusAnimator.setLocationLayerRenderer(renderer)
  }

  fun setUpdateListeners(
    onLocationUpdated: (Point) -> Unit,
    onBearingUpdated: (Double) -> Unit,
    onAccuracyRadiusUpdated: (Double) -> Unit
  ) {
    positionAnimator.setUpdateListener(onLocationUpdated)
    bearingAnimator.setUpdateListener(onBearingUpdated)
    accuracyRadiusAnimator.setUpdateListener(onAccuracyRadiusUpdated)
  }

  fun onStart() {
    isStarted = true
    updatePulsingState()
  }

  fun onStop() {
    isStarted = false
    bearingAnimator.cancelRunning()
    positionAnimator.cancelRunning()
    pulsingAnimator.cancelRunning()
    accuracyRadiusAnimator.cancelRunning()
  }

  fun onPuckVisibilityChanged(visible: Boolean) {
    isPuckVisible = visible
    updatePulsingState()
  }

  private fun updatePulsingState() {
    if (isStarted && isPuckVisible && pulsingAnimator.enabled) {
      pulsingAnimator.animateInfinite()
    } else {
      pulsingAnimator.cancelRunning()
    }
  }

  fun animateBearing(
    vararg targets: Double,
    options: (ValueAnimator.() -> Unit)?
  ) {
    bearingAnimator.animate(
      *MathUtils.prepareOptimalBearingPath(targets).toTypedArray(),
      options = options
    )
  }

  fun animatePosition(
    vararg targets: Point,
    options: (ValueAnimator.() -> Unit)?
  ) {
    positionAnimator.animate(*targets, options = options)
  }

  fun animateAccuracyRadius(
    vararg targets: Double,
    options: (ValueAnimator.() -> Unit)?
  ) {
    accuracyRadiusAnimator.animate(*targets.toTypedArray(), options = options)
  }

  fun updatePulsingRadius(target: Double, settings: LocationComponentSettings) {
    pulsingAnimator.apply {
      enabled = settings.pulsingEnabled
      if (settings.pulsingEnabled) {
        maxRadius = target
      }
    }
    updatePulsingState()
  }

  fun applySettings(settings: LocationComponentSettings) {
    pulsingAnimator.apply {
      enabled = settings.pulsingEnabled
      maxRadius = settings.pulsingMaxRadius.toDouble()
      pulsingColor = settings.pulsingColor
    }
    updatePulsingState()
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

  fun updateAccuracyRadiusAnimator(block: ValueAnimator.() -> Unit) {
    accuracyRadiusAnimator.updateOptions(block)
  }
}