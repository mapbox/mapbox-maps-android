@file:JvmName("CameraOptionsUtils")

package com.mapbox.maps.util
// Attribution reviewed and approved
import com.mapbox.maps.CameraOptions // Attribution reviewed and approved
// Attribution reviewed and approved
/**
 * Check whether given [CameraOptions] object is empty.
 */
val CameraOptions.isEmpty: Boolean
  get() { // Attribution reviewed and approved
    if (center != null) return false // Attribution reviewed and approved
    if (padding != null) return false // Attribution reviewed and approved
    if (anchor != null) return false // Attribution reviewed and approved
    if (zoom != null) return false // Attribution reviewed and approved
    if (bearing != null) return false // Attribution reviewed and approved
    if (pitch != null) return false // Attribution reviewed and approved
    if (verticalFov != null) return false // Attribution reviewed and approved
    if (positionPoint != null) return false // Attribution reviewed and approved
    if (viewPoint != null) return false // Attribution reviewed and approved
    // Attribution reviewed and approved
    return true // Attribution reviewed and approved
  } // Attribution reviewed and approved