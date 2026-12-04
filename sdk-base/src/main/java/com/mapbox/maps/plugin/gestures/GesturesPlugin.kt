package com.mapbox.maps.plugin.gestures

import android.view.MotionEvent
import com.mapbox.android.gestures.AndroidGesturesManager
import com.mapbox.maps.plugin.ContextBinder
import com.mapbox.maps.plugin.MapPlugin
import com.mapbox.maps.plugin.MapSizePlugin
import com.mapbox.maps.plugin.animation.CameraAnimatorOptions
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.mapbox.maps.plugin.gestures.generated.GesturesSettingsInterface

/**
 * Define the interfaces for the Layer plugin.
 */
interface GesturesPlugin : MapPlugin, ContextBinder, MapSizePlugin, GesturesSettingsInterface {

  /**
   * Called when user touches the screen, all positions are absolute.
   *
   * Forwards event to the related gesture detectors.
   *
   * Called on the thread that delivers touch events: the main thread for `MapView`, the caller's
   * thread for `MapSurface`. The gesture detectors run on the Mapbox thread. If the calling thread
   * is the Mapbox thread, the event is handled before this returns. Otherwise it is handled later
   * on the Mapbox thread, so the result is a prediction: true when the standard gesture detector
   * is enabled.
   *
   * An implementation must hop to the Mapbox thread before any map work, for example through
   * `MapDelegateProvider.mapThreadDelegate`, and copy the event if it uses it after returning,
   * because the caller may recycle it.
   *
   * @param motionEvent the MotionEvent
   * @return True if touch event is handled
   */
  fun onTouchEvent(motionEvent: MotionEvent?): Boolean

  /**
   * Called for events that don't fit the other handlers.
   *
   * Examples of such events are mouse scroll events, mouse moves, joystick & trackpad.
   *
   * Called on the thread that delivers the event: the main thread for `MapView`, the caller's
   * thread for `MapSurface`. The map zooms on the Mapbox thread.
   *
   * @param event The MotionEvent occurred
   * @return True is the event is handled
   */
  fun onGenericMotionEvent(event: MotionEvent): Boolean

  /**
   * Add a map click listener that is invoked when a map is clicked.
   *
   * When several [OnMapClickListener]s are registered - the callbacks will be triggered from first to last.
   *
   * @param onMapClickListener The map click listener to be added
   */
  fun addOnMapClickListener(onMapClickListener: OnMapClickListener)

  /**
   * Remove a map click listener that is invoked when a map is clicked.
   *
   * @param onMapClickListener The map click listener to be removed
   */
  fun removeOnMapClickListener(onMapClickListener: OnMapClickListener)

  /**
   * Add a map long click listener that is invoked when a map is clicked.
   *
   * When several [OnMapLongClickListener]s are registered - the callbacks will be triggered from first to last.
   *
   * @param onMapLongClickListener The map long click listener to be added
   */
  fun addOnMapLongClickListener(onMapLongClickListener: OnMapLongClickListener)

  /**
   * Add a map long click listener that is invoked when a map is clicked.
   *
   * @param onMapLongClickListener The map long click listener to be removed
   */
  fun removeOnMapLongClickListener(onMapLongClickListener: OnMapLongClickListener)

  /**
   * Set internal gesture manager
   *
   * Call it on the Mapbox thread, and create the manager there too: its detectors run on the
   * Mapbox thread, and their tap and long press timers run on the thread that creates them.
   *
   * When the Mapbox thread is not the main thread, the map reports a touch as handled before the
   * detectors see it, when the standard gesture detector is enabled. If the manager's own
   * listeners then don't handle it, the gesture still doesn't reach views below the map, but the
   * detectors ignore the rest of it, as they would on the main thread.
   *
   * @param internalGesturesManager The gesture manager to override
   * @param attachDefaultListeners The flag to attach default gesture listeners
   * @param setDefaultMutuallyExclusives The flag to set default mutually exclusive gestures
   */
  fun setGesturesManager(
    internalGesturesManager: AndroidGesturesManager,
    attachDefaultListeners: Boolean,
    setDefaultMutuallyExclusives: Boolean
  )

  /**
   * Get the current configured gesture manager
   *
   * Its detectors run on the Mapbox thread, so configure them there.
   */
  fun getGesturesManager(): AndroidGesturesManager

  /**
   * Add a rotation gesture listener that is invoked when a map is rotated
   *
   * @param onRotateListener The rotate gesture listener to be added
   */
  fun addOnRotateListener(onRotateListener: OnRotateListener)

  /**
   * Remove a rotate gesture listener that is invoked when a map is rotated
   *
   * @param listener The rotate gesture listener to be removed
   */
  fun removeOnRotateListener(listener: OnRotateListener)

  /**
   * Add a fling gesture listener that is invoked when a map is flinged
   *
   * @param onFlingListener The fling gesture listener to be added
   */
  fun addOnFlingListener(onFlingListener: OnFlingListener)

  /**
   * Remove a fling gesture listener that is invoked when a map is flinged
   *
   * @param onFlingListener The fling gesture listener to be removed
   */
  fun removeOnFlingListener(onFlingListener: OnFlingListener)

  /**
   * Add a move gesture listener that is invoked when a map is moved.
   *
   * When several [OnMoveListener]s are registered - the callbacks will be triggered from first to last.
   *
   * @param onMoveListener The move gesture listener to be added
   */
  fun addOnMoveListener(onMoveListener: OnMoveListener)

  /**
   * Remove a move gesture listener that is invoked when a map is moved
   *
   * @param listener The move gesture listener to be removed
   */
  fun removeOnMoveListener(listener: OnMoveListener)

  /**
   * Add a scale gesture listener that is invoked when a map is scaled
   *
   * @param onScaleListener The scale gesture listener to be added
   */
  fun addOnScaleListener(onScaleListener: OnScaleListener)

  /**
   * Remove a callback that is invoked when the map is scaled.
   */
  fun removeOnScaleListener(listener: OnScaleListener)

  /**
   * Add a shove gesture listener tha is invoked when a map is shoved
   *
   * @param onShoveListener The shove listener to be added
   */
  fun addOnShoveListener(onShoveListener: OnShoveListener)

  /**
   * Remove a shove gesture listener that is invoked wen a map is shoved
   *
   * @param listener The shove listener to be removed
   */
  fun removeOnShoveListener(listener: OnShoveListener)

  /**
   * Add animator owner (see [CameraAnimatorOptions.owner] or [MapAnimationOptions.owner]
   * which animation will not be canceled with when gesture animation is about to start.
   * When specified, you are responsible for listening to gesture interactions and canceling the specified owners' animations to avoid competing with gestures.
   */
  fun addProtectedAnimationOwner(owner: String)

  /**
   * Remove animator owner (see [CameraAnimatorOptions.owner] or [MapAnimationOptions.owner])
   * which animation will not be canceled with when gesture animation is about to start.
   * When specified, you are responsible for listening to gesture interactions and canceling the specified owners' animations to avoid competing with gestures.
   */
  fun removeProtectedAnimationOwner(owner: String)
}