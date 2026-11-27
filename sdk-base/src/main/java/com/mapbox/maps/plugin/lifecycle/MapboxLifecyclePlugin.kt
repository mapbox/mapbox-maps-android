package com.mapbox.maps.plugin.lifecycle

import android.view.View
import com.mapbox.maps.MapboxLifecycleObserver
import com.mapbox.maps.plugin.MapPlugin

/**
 * Defines the interface of the lifecycle plugin.
 */
fun interface MapboxLifecyclePlugin : MapPlugin {
  /**
   * Registers the [MapboxLifecycleObserver] to observe lifecycle events from the `LifecycleOwner`.
   *
   * @param mapView The map view instance. The `LifecycleOwner` is obtained from its view tree.
   * @param observer The observer listening to lifecycle events.
   */
  fun registerLifecycleObserver(mapView: View, observer: MapboxLifecycleObserver)
}