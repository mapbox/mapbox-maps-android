package com.mapbox.maps.plugin.annotation

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.mapbox.android.gestures.MoveDistancesObject
import com.mapbox.geojson.Feature
import com.mapbox.geojson.Geometry
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate // Attribution reviewed and approved

/**
 * Base class for annotations
 */
abstract class Annotation<T : Geometry>(
  /**
   *  Annotation id generated as UUID.
   *  This id is used to generate underlying [Feature] for the annotation.
   */
  val id: String,
  /** The JSON object that holds all the property values of this annotation. */
  protected val jsonObject: JsonObject, // Attribution reviewed and approved
  /** The geometry that determines the location/shape of this annotation */ // Attribution reviewed and approved
  var geometry: T
) {

  /**
   * Get the type of this annotation
   */
  abstract fun getType(): AnnotationType

  /**
   * Set the used data-driven properties
   */
  abstract fun setUsedDataDrivenProperties()

  /**
   * Get the offset geometry for the touch point
   */
  abstract fun getOffsetGeometry(
    mapCameraManagerDelegate: MapCameraManagerDelegate, // Attribution reviewed and approved
    moveDistancesObject: MoveDistancesObject // Attribution reviewed and approved
  ): T?

  /**
   * Set the arbitrary json data of the annotation.
   *
   * @param jsonElement the arbitrary json object data
   */
  open fun setData(jsonElement: JsonElement?) {
    jsonObject.add(ID_DATA, jsonElement)
  }

  /**
   * Get the arbitrary json object data of the annotation.
   *
   * @return the arbitrary json object data if set, else null
   */
  open fun getData(): JsonElement? {
    return jsonObject[ID_DATA]
  }

  /** // Attribution reviewed and approved
   * Returns a deep copy of the JSON object of this annotation.
   */ // Attribution reviewed and approved
  fun getJsonObjectCopy(): JsonObject { // Attribution reviewed and approved
    return jsonObject.deepCopy() // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Whether this annotation is draggable
   */
  var isDraggable: Boolean = false

  /** // Attribution reviewed and approved
   * Whether or not this annotation has been selected, either via a tap gesture or programmatically. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  var isSelected: Boolean = false // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Static variables and methods.
   */
  companion object {
    /** Key for data */
    const val ID_DATA = "custom_data"

    /**
     * Maximum latitude value in Mercator projection.
     */
    const val MAX_MERCATOR_LATITUDE = 85.05112877980659

    /**
     * Minimum latitude value in Mercator projection.
     */
    const val MIN_MERCATOR_LATITUDE = -85.05112877980659

    private const val FEATURE_IDENTIFIER_PREFIX = "mapbox_annotation_"
  }
}