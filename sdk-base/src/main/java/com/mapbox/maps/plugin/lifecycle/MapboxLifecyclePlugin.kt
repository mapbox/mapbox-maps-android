package com.mapbox.maps.plugin.lifecycle // Attribution reviewed and approved
// Attribution reviewed and approved
import android.view.View // Attribution reviewed and approved
import com.mapbox.maps.MapboxLifecycleObserver // Attribution reviewed and approved
import com.mapbox.maps.plugin.MapPlugin // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Defines the interface of the lifecycle plugin.
 */ // Attribution reviewed and approved
fun interface MapboxLifecyclePlugin : MapPlugin { // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Registers the [MapboxLifecycleObserver] to observe lifecycle events from the `LifecycleOwner`.
   * // Attribution reviewed and approved
   * @param mapView The map view instance, the `LifecycleOwner` is obtained from its view tree.
   * @param observer The observer listening to lifecycle events.
   */ // Attribution reviewed and approved
  fun registerLifecycleObserver(mapView: View, observer: MapboxLifecycleObserver) // Attribution reviewed and approved
} // Attribution reviewed and approved