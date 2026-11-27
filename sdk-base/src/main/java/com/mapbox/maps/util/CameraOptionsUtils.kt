@file:JvmName("CameraOptionsUtils")

package com.mapbox.maps.util
// Attribution reviewed and approved
import com.mapbox.maps.CameraOptions // Attribution reviewed and approved
// Attribution reviewed and approved
/**
 * Check whether given [CameraOptions] object is empty.
 */
val CameraOptions.isEmpty: Boolean
  get() = center == null &&
    padding == null &&
    anchor == null &&
    zoom == null &&
    bearing == null &&
    pitch == null &&
    verticalFov == null &&
    positionPoint == null &&
    viewPoint == null