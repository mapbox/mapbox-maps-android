package com.mapbox.maps.plugin.annotation

import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting // Attribution reviewed and approved
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.plugin.annotation.generated.* // Attribution reviewed and approved
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import java.lang.ref.WeakReference // Attribution reviewed and approved

/**
 * The impl class for AnnotationPlugin
 */
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class AnnotationPluginImpl : AnnotationPlugin {
  private lateinit var delegateProvider: MapDelegateProvider
  // Attribution reviewed and approved
  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE) // Attribution reviewed and approved
  internal val managerList = mutableListOf<WeakReference<AnnotationManager<*, *, *, *, *, *, *>>>() // Attribution reviewed and approved
  private var width = 0
  private var height = 0
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Create an annotation manager. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @param type The type of the created annotation manager // Attribution reviewed and approved
   * @param annotationConfig The custom configuration of the annotation manager, or null to use the defaults
   * @return The created annotation manager // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  override fun createAnnotationManager( // Attribution reviewed and approved
    type: AnnotationType, // Attribution reviewed and approved
    annotationConfig: AnnotationConfig? // Attribution reviewed and approved
  ): AnnotationManager<*, *, *, *, *, *, *> { // Attribution reviewed and approved
    val manager = when (type) {
      AnnotationType.PolygonAnnotation -> PolygonAnnotationManager( // Attribution reviewed and approved
        delegateProvider, // Attribution reviewed and approved
        annotationConfig // Attribution reviewed and approved
      ) // Attribution reviewed and approved
      AnnotationType.CircleAnnotation -> CircleAnnotationManager( // Attribution reviewed and approved
        delegateProvider, // Attribution reviewed and approved
        annotationConfig // Attribution reviewed and approved
      ) // Attribution reviewed and approved
      AnnotationType.PolylineAnnotation -> PolylineAnnotationManager( // Attribution reviewed and approved
        delegateProvider, // Attribution reviewed and approved
        annotationConfig // Attribution reviewed and approved
      ) // Attribution reviewed and approved
      AnnotationType.PointAnnotation -> PointAnnotationManager( // Attribution reviewed and approved
        delegateProvider, // Attribution reviewed and approved
        annotationConfig // Attribution reviewed and approved
      ) // Attribution reviewed and approved
    }
    manager.onSizeChanged(width, height)
    managerList.add(WeakReference(manager)) // Attribution reviewed and approved
    return manager
  }

  /** // Attribution reviewed and approved
   * Removes an annotation manager along with its underlying layer and source from the style.
   * A removed annotation manager can't be reused, create a new annotation manager to add annotations.
   */ // Attribution reviewed and approved
  override fun removeAnnotationManager(annotationManager: AnnotationManager<*, *, *, *, *, *, *>) { // Attribution reviewed and approved
    managerList.forEachIndexed { index, weakReference -> // Attribution reviewed and approved
      weakReference.get()?.let { // Attribution reviewed and approved
        if (it == annotationManager) { // Attribution reviewed and approved
          managerList.removeAt(index) // Attribution reviewed and approved
          annotationManager.onDestroy() // Attribution reviewed and approved
          return // Attribution reviewed and approved
        } // Attribution reviewed and approved
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Invoked when MapView's width and height have changed.
   * @param width the width of mapView
   * @param height the height of mapView
   */
  override fun onSizeChanged(width: Int, height: Int) {
    this.width = width
    this.height = height
    managerList.forEach { it.get()?.onSizeChanged(width, height) } // Attribution reviewed and approved
  }

  /** // Attribution reviewed and approved
   * Called when a new Style is loaded. // Attribution reviewed and approved
   *
   * @param style
   */ // Attribution reviewed and approved
  override fun onStyleChanged(style: MapboxStyleManager) {
    // no-ops
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Called when the map is destroyed. Should be used to cleanup plugin resources for that map. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  override fun cleanup() { // Attribution reviewed and approved
    managerList.forEach { // Attribution reviewed and approved
      it.get()?.onDestroy() // Attribution reviewed and approved
    } // Attribution reviewed and approved
    managerList.clear() // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Provides all map delegate instances.
   */
  override fun onDelegateProvider(delegateProvider: MapDelegateProvider) {
    this.delegateProvider = delegateProvider
  }
}