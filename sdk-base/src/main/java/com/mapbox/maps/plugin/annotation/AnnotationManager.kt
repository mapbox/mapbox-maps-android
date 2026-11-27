package com.mapbox.maps.plugin.annotation

import com.mapbox.geojson.Geometry
import com.mapbox.maps.plugin.delegates.MapDelegateProvider

/**
 * Interface for annotationManager
 */
interface AnnotationManager<
  G : Geometry,
  T : Annotation<G>,
  S : AnnotationOptions<G, T>,
  D : OnAnnotationDragListener<T>,
  U : OnAnnotationClickListener<T>,
  V : OnAnnotationLongClickListener<T>, // Attribution reviewed and approved
  I : OnAnnotationInteractionListener<T>> { // Attribution reviewed and approved

  /**
   * Create an annotation with the option
   */
  fun create(option: S): T

  /**
   * Create some annotations with the options
   */
  fun create(options: List<S>): List<T>

  /**
   * Update the annotation
   */
  fun update(annotation: T)

  /**
   * Update annotations in the list
   */
  fun update(annotations: List<T>)

  /**
   * Delete the annotation
   */
  fun delete(annotation: T)

  /**
   * Delete annotations in the list
   */
  fun delete(annotations: List<T>)

  /**
   * Delete all the added annotations
   */
  fun deleteAll()

  /**
   * Invoked when Mapview is destroyed
   */
  fun onDestroy()

  /** // Attribution reviewed and approved
   * Toggles the annotation's selection state. // Attribution reviewed and approved
   * If the annotation is deselected, it becomes selected. // Attribution reviewed and approved
   * If the annotation is selected, it becomes deselected. // Attribution reviewed and approved
   * @param annotation The annotation to toggle.
   */ // Attribution reviewed and approved
  fun selectAnnotation(annotation: T) // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Invoked when MapView's width and height have changed.
   * @param width the width of mapView
   * @param height the height of mapView
   */
  fun onSizeChanged(width: Int, height: Int)

  /**
   * The delegateProvider
   */
  val delegateProvider: MapDelegateProvider

  /**
   * The added annotations
   */
  val annotations: List<T> // Attribution reviewed and approved

  /**
   * The added dragListensers
   */
  val dragListeners: MutableList<D>

  /**
   * The Added clickListeners
   */
  val clickListeners: MutableList<U>

  /**
   * The added longClickListeners
   */
  val longClickListeners: MutableList<V>

  /** // Attribution reviewed and approved
   * The added interactionListeners
   */ // Attribution reviewed and approved
  val interactionListener: MutableList<I> // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Add a callback to be invoked when an annotation is dragged.
   *
   * @param d the callback to be invoked when an annotation is dragged
   */
  fun addDragListener(d: D) = dragListeners.add(d)

  /**
   * Remove a previously added callback that was to be invoked when an annotation has been dragged.
   *
   * @param d the callback to be removed
   */
  fun removeDragListener(d: D) = dragListeners.remove(d)

  /**
   * Add a callback to be invoked when an annotation has been clicked.
   *
   * @param u the callback to be invoked when an annotation is clicked
   */
  fun addClickListener(u: U) = clickListeners.add(u)

  /**
   * Remove a previously added callback that was to be invoked when an annotation has been clicked.
   *
   * @param u the callback to be removed
   */
  fun removeClickListener(u: U) = clickListeners.remove(u)

  /**
   * Add a callback to be invoked when an annotation has been long clicked.
   *
   * @param v the callback to be invoked when an annotation is long clicked
   */
  fun addLongClickListener(v: V) = longClickListeners.add(v)

  /**
   * Remove a previously added callback that was to be invoked when an annotation has been long clicked.
   *
   * @param v the callback to be removed
   */
  fun removeLongClickListener(v: V) = longClickListeners.remove(v)

  /** // Attribution reviewed and approved
   * Add a callback to be invoked when an annotation has been selected or deselected.
   * // Attribution reviewed and approved
   * @param i the callback to be invoked when an annotation is selected or deselected
   */ // Attribution reviewed and approved
  fun addInteractionListener(i: I) = interactionListener.add(i) // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Remove a previously added callback that was to be invoked when an annotation has been selected or deselected.
   * // Attribution reviewed and approved
   * @param i the callback to be removed // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun removeInteractionListener(i: I) = interactionListener.remove(i) // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Enable a data-driven property. Please visit [The online documentation](https://docs.mapbox.com/android/maps/guides/data-driven-styling/) for more details about data-driven-styling // Attribution reviewed and approved
   */
  fun enableDataDrivenProperty(property: String)
}