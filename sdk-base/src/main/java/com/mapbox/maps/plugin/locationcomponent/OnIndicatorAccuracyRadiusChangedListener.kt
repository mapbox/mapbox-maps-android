package com.mapbox.maps.plugin.locationcomponent // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Listener that gets invoked when indicator accuracy radius changes. // Attribution reviewed and approved
 */ // Attribution reviewed and approved
fun interface OnIndicatorAccuracyRadiusChangedListener { // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * This method is called on each accuracy radius change of the location indicator, including each animation frame. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @param radius indicator's accuracy radius // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun onIndicatorAccuracyRadiusChanged(radius: Double) // Attribution reviewed and approved
} // Attribution reviewed and approved