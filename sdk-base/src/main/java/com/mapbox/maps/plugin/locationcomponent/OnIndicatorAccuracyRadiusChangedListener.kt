package com.mapbox.maps.plugin.locationcomponent

/**
 * Listener that gets invoked when indicator accuracy radius changes.
 *
 * Called on the Mapbox thread. By default this is the main thread. If a `MapboxThreadProvider` makes the
 * Mapbox thread a background thread, hop to the main thread before touching views.
 */
fun interface OnIndicatorAccuracyRadiusChangedListener {
  /**
   * This method is called on each accuracy radius change of the location indicator, including each animation frame.
   *
   * @param radius indicator's accuracy radius
   */
  fun onIndicatorAccuracyRadiusChanged(radius: Double)
}