package com.mapbox.maps.util

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import androidx.annotation.RestrictTo
import com.mapbox.common.runOrDispatch
import com.mapbox.maps.MapCenterAltitudeMode
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import com.mapbox.maps.plugin.delegates.MapTransformDelegate

/**
 * Internal utility to handle gesture interactions with render engine.
 */
@OptIn(MapboxExperimental::class)
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
class CoreGesturesHandler(
  private val mapTransformDelegate: MapTransformDelegate,
  private val mapCameraManagerDelegate: MapCameraManagerDelegate,
  private val mapThreadDelegate: MapThreadDelegate
) {
  // Only read or written inside mapThreadDelegate.dispatcher.runOrDispatch below, except for the
  // initial cachedCenterAltitudeMode, read in the constructor: build this handler on the Mapbox
  // thread. So there's no cross-thread visibility or check-then-act race to guard against here,
  // even though notifyCoreGestureStarted/notifyCoreTouchEnded are called from a mix of threads.
  private var gestureAnimationStarted = false
  private var gestureStarted = false
  private var cachedCenterAltitudeMode = mapCameraManagerDelegate.getCenterAltitudeMode()

  /**
   * We should set the center altitude mode to [MapCenterAltitudeMode.SEA] during gestures to avoid
   * bumpiness when the terrain is enabled. It's not necessary to update [MapCenterAltitudeMode] if
   * the user explicitly changed altitude to [MapCenterAltitudeMode.SEA] before the gesture starts.
   */
  private fun isSetCenterAltitudeModeNeeded(): Boolean {
    return cachedCenterAltitudeMode != MapCenterAltitudeMode.SEA
  }

  /**
   * Called when the gesture is started, i.e. the point when a gesture is recognised.
   */
  fun notifyCoreGestureStarted() {
    mapThreadDelegate.dispatcher.runOrDispatch {
      if (!gestureStarted) {
        cachedCenterAltitudeMode = mapCameraManagerDelegate.getCenterAltitudeMode()
        gestureStarted = true
        mapTransformDelegate.setGestureInProgress(true)
        if (isSetCenterAltitudeModeNeeded()) {
          mapCameraManagerDelegate.setCenterAltitudeMode(MapCenterAltitudeMode.SEA)
        }
      }
    }
  }

  /**
   * Called on ACTION_UP or ACTION_CANCEL touch event. Note that the gesture might not end yet, a fling
   * or rotate camera animation might still be in progress.
   */
  fun notifyCoreTouchEnded() {
    mapThreadDelegate.dispatcher.runOrDispatch {
      // ACTION_UP or ACTION_CANCEL can arrive without an actual gesture. Native functions are not
      // called then, to avoid an extra MAP_IDLE event.

      // fling animation starts before ACTION_UP or ACTION_CANCEL so it's important to retain SEA elevation
      // for the fling to avoid bumpiness
      if (gestureStarted && !gestureAnimationStarted) {
        if (isSetCenterAltitudeModeNeeded()) {
          mapCameraManagerDelegate.setCenterAltitudeMode(cachedCenterAltitudeMode)
        }
        mapTransformDelegate.setGestureInProgress(false)
        gestureStarted = false
      }
    }
  }

  /**
   * Adds handling of gesture driven camera animator listener.
   * Can be used for fling or scale animation.
   */
  val coreGestureAnimatorHandler = object : AnimatorListenerAdapter() {
    override fun onAnimationStart(animation: Animator) {
      super.onAnimationStart(animation)
      mapThreadDelegate.dispatcher.runOrDispatch {
        gestureAnimationStarted = true
        if (isSetCenterAltitudeModeNeeded()) {
          mapCameraManagerDelegate.setCenterAltitudeMode(MapCenterAltitudeMode.SEA)
        }
      }
    }

    override fun onAnimationEnd(animation: Animator) {
      super.onAnimationEnd(animation)
      mapThreadDelegate.dispatcher.runOrDispatch {
        gestureAnimationStarted = false
        if (isSetCenterAltitudeModeNeeded()) {
          mapCameraManagerDelegate.setCenterAltitudeMode(cachedCenterAltitudeMode)
        }
        mapTransformDelegate.setGestureInProgress(false)
      }
    }
  }
}