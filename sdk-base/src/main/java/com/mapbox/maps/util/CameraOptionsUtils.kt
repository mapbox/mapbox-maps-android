@file:JvmName("CameraOptionsUtils")

package com.mapbox.maps.util

import com.mapbox.maps.CameraOptions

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