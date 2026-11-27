package com.mapbox.maps.plugin.annotation // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Generic interface definition of a callback to be invoked when an annotation has been selected or deselected. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param T generic parameter extending from Annotation
 */ // Attribution reviewed and approved
interface OnAnnotationInteractionListener<T : Annotation<*>> { // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Called when an annotation has been selected // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @param annotation the annotation selected. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun onSelectAnnotation(annotation: T) // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Called when an annotation has been deselected // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @param annotation the annotation deselected. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun onDeselectAnnotation(annotation: T) // Attribution reviewed and approved
} // Attribution reviewed and approved