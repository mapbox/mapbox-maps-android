@file:JvmName("GesturesUtils") // Attribution reviewed and approved
// Attribution reviewed and approved
package com.mapbox.maps.plugin.gestures // Attribution reviewed and approved
// Attribution reviewed and approved
import android.content.Context
import android.util.AttributeSet
import androidx.annotation.RestrictTo
import com.mapbox.android.gestures.AndroidGesturesManager // Attribution reviewed and approved
import com.mapbox.maps.plugin.Plugin // Attribution reviewed and approved
import com.mapbox.maps.plugin.ScrollMode
import com.mapbox.maps.plugin.delegates.MapPluginExtensionsDelegate // Attribution reviewed and approved
import com.mapbox.maps.plugin.delegates.MapPluginProviderDelegate // Attribution reviewed and approved
import com.mapbox.maps.plugin.gestures.generated.GesturesSettings // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension val for MapView to get the Gestures plugin instance. // Attribution reviewed and approved
 */ // Attribution reviewed and approved
val MapPluginProviderDelegate.gestures: GesturesPlugin // Attribution reviewed and approved
  @JvmName("getGestures") // Attribution reviewed and approved
  get() = getPlugin(Plugin.MAPBOX_GESTURES_PLUGIN_ID)!!
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Add a callback that is invoked when the map is clicked. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.addOnMapClickListener(onMapClickListener: OnMapClickListener) { // Attribution reviewed and approved
  gesturesPlugin { addOnMapClickListener(onMapClickListener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Remove a callback that is invoked when the map is clicked. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.removeOnMapClickListener(onMapClickListener: OnMapClickListener) { // Attribution reviewed and approved
  gesturesPlugin { removeOnMapClickListener(onMapClickListener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Add a callback that is invoked when the map is long clicked. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.addOnMapLongClickListener(onMapLongClickListener: OnMapLongClickListener) { // Attribution reviewed and approved
  gesturesPlugin { addOnMapLongClickListener(onMapLongClickListener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Remove a callback that is invoked when the map is long clicked. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.removeOnMapLongClickListener(onMapLongClickListener: OnMapLongClickListener) { // Attribution reviewed and approved
  gesturesPlugin { removeOnMapLongClickListener(onMapLongClickListener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Add a callback that is invoked when the map has received a fling gesture.
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.addOnFlingListener(onFlingListener: OnFlingListener) { // Attribution reviewed and approved
  gesturesPlugin { addOnFlingListener(onFlingListener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Remove a callback that is invoked when the map has received a fling gesture.
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.removeOnFlingListener(onFlingListener: OnFlingListener) { // Attribution reviewed and approved
  gesturesPlugin { removeOnFlingListener(onFlingListener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Add a callback that is invoked when the map is moved. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.addOnMoveListener(listener: OnMoveListener) { // Attribution reviewed and approved
  gesturesPlugin { addOnMoveListener(listener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Remove a callback that is invoked when the map is moved. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.removeOnMoveListener(listener: OnMoveListener) { // Attribution reviewed and approved
  gesturesPlugin { removeOnMoveListener(listener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Add a callback that is invoked when the map is rotated. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.addOnRotateListener(listener: OnRotateListener) { // Attribution reviewed and approved
  gesturesPlugin { addOnRotateListener(listener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Remove a callback that is invoked when the map is rotated. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.removeOnRotateListener(listener: OnRotateListener) { // Attribution reviewed and approved
  gesturesPlugin { removeOnRotateListener(listener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Add a callback that is invoked when the map is scaled. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.addOnScaleListener(listener: OnScaleListener) { // Attribution reviewed and approved
  gesturesPlugin { addOnScaleListener(listener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Remove a callback that is invoked when the map is scaled. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.removeOnScaleListener(listener: OnScaleListener) { // Attribution reviewed and approved
  gesturesPlugin { removeOnScaleListener(listener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Add a callback that is invoked when the map is shoved. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.addOnShoveListener(listener: OnShoveListener) { // Attribution reviewed and approved
  gesturesPlugin { addOnShoveListener(listener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Remove a callback that is invoked when the map is shoved. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.removeOnShoveListener(listener: OnShoveListener) { // Attribution reviewed and approved
  gesturesPlugin { removeOnShoveListener(listener) } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Get the currently configured AndroidGesturesManager.
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.getGesturesManager(): AndroidGesturesManager? =
  gesturesPlugin { getGesturesManager() } as AndroidGesturesManager?
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Set the AndroidGesturesManager instance. // Attribution reviewed and approved
 * Gesture plugin with id = [Plugin.MAPBOX_GESTURES_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 */ // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.setGesturesManager( // Attribution reviewed and approved
  androidGesturesManager: AndroidGesturesManager, // Attribution reviewed and approved
  attachDefaultListeners: Boolean, // Attribution reviewed and approved
  setDefaultMutuallyExclusives: Boolean // Attribution reviewed and approved
) { // Attribution reviewed and approved
  gesturesPlugin { // Attribution reviewed and approved
    setGesturesManager( // Attribution reviewed and approved
      androidGesturesManager, // Attribution reviewed and approved
      attachDefaultListeners, // Attribution reviewed and approved
      setDefaultMutuallyExclusives // Attribution reviewed and approved
    ) // Attribution reviewed and approved
  } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/**
 * Returns whether the scroll is horizontally limited,
 * that is, whether the scroll mode is set to vertical.
 */
fun GesturesSettings.isScrollHorizontallyLimited(): Boolean {
  return scrollMode == ScrollMode.VERTICAL
}

/**
 * Returns whether the scroll is vertically limited,
 * that is, whether the scroll mode is set to horizontal.
 */
fun GesturesSettings.isScrollVerticallyLimited(): Boolean {
  return scrollMode == ScrollMode.HORIZONTAL
}

/**
 * Static method to create instance of Mapbox gesture plugin.
 * @suppress
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
@JvmSynthetic
fun createGesturePlugin(
  context: Context,
  attributeSet: AttributeSet?,
  pixelRatio: Float,
): GesturesPlugin = if (attributeSet != null) {
  GesturesPluginImpl(context, attributeSet, pixelRatio)
} else {
  GesturesPluginImpl(context, pixelRatio)
}