package com.mapbox.maps.plugin.annotation

import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.plugin.annotation.generated.CircleAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolygonAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationManager
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import java.lang.ref.WeakReference

/**
 * The impl class for AnnotationPlugin
 */
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class AnnotationPluginImpl : AnnotationPlugin {
  private lateinit var delegateProvider: MapDelegateProvider

  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal val managerList = mutableListOf<WeakReference<AnnotationManager<*, *, *, *, *, *, *>>>()
  private var width = 0
  private var height = 0

  /**
   * Create an annotation manager.
   *
   * @param type The type of the created annotation manager
   * @param annotationConfig The custom configuration of the annotation manager, or null to use the defaults
   * @return The created annotation manager
   */
  override fun createAnnotationManager(
    type: AnnotationType,
    annotationConfig: AnnotationConfig?
  ): AnnotationManager<*, *, *, *, *, *, *> {
    val manager = when (type) {
      AnnotationType.PolygonAnnotation -> PolygonAnnotationManager(
        delegateProvider,
        annotationConfig
      )
      AnnotationType.CircleAnnotation -> CircleAnnotationManager(
        delegateProvider,
        annotationConfig
      )
      AnnotationType.PolylineAnnotation -> PolylineAnnotationManager(
        delegateProvider,
        annotationConfig
      )
      AnnotationType.PointAnnotation -> PointAnnotationManager(
        delegateProvider,
        annotationConfig
      )
    }
    manager.onSizeChanged(width, height)
    managerList.add(WeakReference(manager))
    return manager
  }

  /**
   * Removes an annotation manager along with its underlying layer and source from the style.
   * A removed annotation manager can't be reused, create a new annotation manager to add annotations.
   */
  override fun removeAnnotationManager(annotationManager: AnnotationManager<*, *, *, *, *, *, *>) {
    val index = managerList.indexOfFirst { it.get() == annotationManager }
    if (index != -1) {
      managerList.removeAt(index)
      annotationManager.onDestroy()
    }
  }

  /**
   * Invoked when MapView's width and height have changed.
   * @param width the width of mapView
   * @param height the height of mapView
   */
  override fun onSizeChanged(width: Int, height: Int) {
    this.width = width
    this.height = height
    managerList.forEach { it.get()?.onSizeChanged(width, height) }
  }

  /**
   * Called when a new Style is loaded.
   *
   * @param style
   */
  override fun onStyleChanged(style: MapboxStyleManager) {
    // no-ops
  }

  /**
   * Called when the map is destroyed. Should be used to cleanup plugin resources for that map.
   */
  override fun cleanup() {
    managerList.forEach {
      it.get()?.onDestroy()
    }
    managerList.clear()
  }

  /**
   * Provides all map delegate instances.
   */
  override fun onDelegateProvider(delegateProvider: MapDelegateProvider) {
    this.delegateProvider = delegateProvider
  }
}