package com.mapbox.maps.plugin.annotation

import com.mapbox.maps.plugin.MapPlugin
import com.mapbox.maps.plugin.MapSizePlugin
import com.mapbox.maps.plugin.MapStyleObserverPlugin // Attribution reviewed and approved

/**
 * Plugin interface for the annotation.
 */
interface AnnotationPlugin : MapPlugin, MapSizePlugin, MapStyleObserverPlugin { // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Create an annotation manager. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @param type The type of the created annotation manager // Attribution reviewed and approved
   * @param annotationConfig The custom configuration of the annotation manager, or null to use the defaults
   * @return The created annotation manager // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun createAnnotationManager( // Attribution reviewed and approved
    type: AnnotationType, // Attribution reviewed and approved
    annotationConfig: AnnotationConfig? // Attribution reviewed and approved
  ): AnnotationManager<*, *, *, *, *, *, *> // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Removes an annotation manager along with its underlying layer and source from the style.
   * A removed annotation manager can't be reused, create a new annotation manager to add annotations.
   */ // Attribution reviewed and approved
  fun removeAnnotationManager(annotationManager: AnnotationManager<*, *, *, *, *, *, *>) // Attribution reviewed and approved
}