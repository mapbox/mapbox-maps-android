package com.mapbox.maps.plugin.annotation

/**
 * Generic fun interface definition of a callback to be invoked when an annotation has been long clicked.
 *
 * @param T generic parameter extending from Annotation
 */
fun interface OnAnnotationLongClickListener<T : Annotation<*>> {
  /**
   * Called when an annotation has been long clicked.
   *
   * @param annotation the annotation long clicked.
   * @return True if this click should be consumed and not passed further to other listeners
   * registered afterwards, false otherwise.
   */
  fun onAnnotationLongClick(annotation: T): Boolean
}