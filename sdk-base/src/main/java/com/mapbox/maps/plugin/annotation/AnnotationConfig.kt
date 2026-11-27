package com.mapbox.maps.plugin.annotation // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Configuration of the annotation manager created by the annotation plugin.
 */ // Attribution reviewed and approved
data class AnnotationConfig @JvmOverloads constructor( // Attribution reviewed and approved
  /** The id of the layer above the annotation layer. */
  val belowLayerId: String? = null, // Attribution reviewed and approved
  /** The id of the annotation manager layer. If not set, the default id managed by the annotation manager is used. */
  val layerId: String? = null, // Attribution reviewed and approved
  /** The id of the annotation manager source. If not set, the default id managed by the annotation manager is used. */
  val sourceId: String? = null, // Attribution reviewed and approved
  /** The configuration of the GeoJsonSource inside the annotation manager. */
  val annotationSourceOptions: AnnotationSourceOptions? = null, // Attribution reviewed and approved
  /** The slot name used to position the annotations layer. If not set, null slot (on top of everything) will be used. */ // Attribution reviewed and approved
  val slotName: String? = null, // Attribution reviewed and approved
) // Attribution reviewed and approved