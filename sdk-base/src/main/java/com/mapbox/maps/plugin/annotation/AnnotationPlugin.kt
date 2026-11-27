package com.mapbox.maps.plugin.annotation

import com.mapbox.maps.plugin.MapPlugin
import com.mapbox.maps.plugin.MapSizePlugin
import com.mapbox.maps.plugin.MapStyleObserverPlugin

/**
 * Plugin interface for the annotation.
 */
interface AnnotationPlugin : MapPlugin, MapSizePlugin, MapStyleObserverPlugin {
  /**
   * Create an annotation manager.
   *
   * @param type The type of the created annotation manager
   * @param annotationConfig The custom configuration of the annotation manager, or null to use the defaults
   * @return The created annotation manager
   */
  fun createAnnotationManager(
    type: AnnotationType,
    annotationConfig: AnnotationConfig?
  ): AnnotationManager<*, *, *, *, *, *, *>

  /**
   * Removes an annotation manager along with its underlying layer and source from the style.
   * A removed annotation manager can't be reused, create a new annotation manager to add annotations.
   */
  fun removeAnnotationManager(annotationManager: AnnotationManager<*, *, *, *, *, *, *>)
}