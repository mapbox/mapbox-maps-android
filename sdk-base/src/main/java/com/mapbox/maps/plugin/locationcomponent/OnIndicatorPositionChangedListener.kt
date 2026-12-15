package com.mapbox.maps.plugin.locationcomponent

import com.mapbox.geojson.Point

/**
 * Listener that gets invoked when indicator position changes.
 *
 * Called on the Mapbox thread. By default this is the main thread. If a `MapboxThreadProvider` makes the
 * Mapbox thread a background thread, hop to the main thread before touching views.
 */
fun interface OnIndicatorPositionChangedListener {
  /**
   * This method is called on each position change of the location indicator, including each animation frame.
   *
   * @param point indicator's position
   */
  fun onIndicatorPositionChanged(point: Point)
}