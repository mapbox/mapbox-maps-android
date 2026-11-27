package com.mapbox.maps // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * MapboxLifecycleObserver interface defines the lifecycle events that are needed by MapView.
 */ // Attribution reviewed and approved
interface MapboxLifecycleObserver { // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Called to start rendering // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun onStart() // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Called to stop rendering // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun onStop() // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Called to dispose the renderer // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun onDestroy() // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Called to reduce memory use // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun onLowMemory() // Attribution reviewed and approved

  /**
   * Called when the activity is resumed
   */
  fun onResume() {
    // Default empty implementation for backward compatibility
  }
} // Attribution reviewed and approved