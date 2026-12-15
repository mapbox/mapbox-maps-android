package com.mapbox.maps.plugin.locationcomponent

/**
 * Listener that gets invoked when indicator bearing changes.
 *
 * Called on the Mapbox thread. By default this is the main thread. If a `MapboxThreadProvider` makes the
 * Mapbox thread a background thread, hop to the main thread before touching views.
 */
fun interface OnIndicatorBearingChangedListener {
  /**
   * This method is called on each bearing change of the location indicator, including each animation frame.
   *
   * @param bearing indicator's bearing
   */
  fun onIndicatorBearingChanged(bearing: Double)
}