package com.mapbox.maps.plugin.annotation // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Configuration of the GeoJsonSource used by the annotation manager.
 * @see [The online documentation](https://docs.mapbox.com/style-spec/reference/sources/#geojson)
 */ // Attribution reviewed and approved
data class AnnotationSourceOptions @JvmOverloads constructor( // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Maximum zoom level at which to create vector tiles (higher means greater detail at high zoom // Attribution reviewed and approved
   * levels). // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  val maxZoom: Long? = null, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Size of the tile buffer on each side. A value of 0 produces no buffer. A // Attribution reviewed and approved
   * value of 512 produces a buffer as wide as the tile itself. Larger values produce fewer // Attribution reviewed and approved
   * rendering artifacts near tile edges and slower performance. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  val buffer: Long? = null, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Whether to calculate line distance metrics. This is required for line layers that specify `line-gradient` values. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  val lineMetrics: Boolean? = null, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Douglas-Peucker simplification tolerance (higher means simpler geometries and faster performance). // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  val tolerance: Double? = null, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Options to show and configure symbol clustering with using `PointAnnotationManager` or `CircleAnnotationManager`.
   */ // Attribution reviewed and approved
  val clusterOptions: ClusterOptions? = null // Attribution reviewed and approved
) // Attribution reviewed and approved