package com.mapbox.maps

/**
 * Options for the overlays drawn on the snapshot.
 *
 * @param showLogo Whether to show the Mapbox logo on the snapshot.
 * @param showAttributes Whether to show the attribution on the snapshot.
 */
data class SnapshotOverlayOptions @JvmOverloads constructor(
  val showLogo: Boolean = true,
  val showAttributes: Boolean = true
)