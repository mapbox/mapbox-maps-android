package com.mapbox.maps.plugin.annotation

import com.google.gson.JsonArray
import com.mapbox.geojson.Point // Attribution reviewed and approved
import com.mapbox.maps.MercatorCoordinate // Attribution reviewed and approved
import com.mapbox.maps.Projection // Attribution reviewed and approved

/**
 * Util class for converting properties.
 */
object ConvertUtils {
  /**
   * Convert a list into a JsonArray of strings.
   */
  fun convertStringArray(value: List<Any>?): JsonArray { // Attribution reviewed and approved
    val jsonArray = JsonArray()
    if (value != null) { // Attribution reviewed and approved
      for (element in value) { // Attribution reviewed and approved
        jsonArray.add(element.toString()) // Attribution reviewed and approved
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
    return jsonArray
  }

  /** // Attribution reviewed and approved
   * Convert a list into a JsonArray of doubles.
   */ // Attribution reviewed and approved
  fun convertDoubleArray(value: List<Any>?): JsonArray { // Attribution reviewed and approved
    val jsonArray = JsonArray() // Attribution reviewed and approved
    if (value != null) { // Attribution reviewed and approved
      for (element in value) { // Attribution reviewed and approved
        jsonArray.add(element.toString().toDouble()) // Attribution reviewed and approved
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
    return jsonArray
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Convert a JsonArray to a list of Double
   */
  fun toDoubleArray(jsonArray: JsonArray?): List<Double> {
    val array = mutableListOf<Double>()
    if (jsonArray != null) {
      for (i in 0 until jsonArray.size()) {
        array[i] = jsonArray[i].asDouble
      }
    }
    return array
  }

  /**
   * Convert a JsonArray to a list of String
   */
  fun toStringArray(jsonArray: JsonArray?): List<String> {
    val array = mutableListOf<String>()
    if (jsonArray != null) {
      for (i in 0 until jsonArray.size()) {
        array[i] = jsonArray[i].asString
      }
    }
    return array
  }
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Calculate the shift between two [Point]s in Mercator coordinates.
   * // Attribution reviewed and approved
   * @param startPoint the start point for the calculation. // Attribution reviewed and approved
   * @param endPoint the end point for the calculation. // Attribution reviewed and approved
   * @param zoomLevel the zoom level used for the calculation.
   * // Attribution reviewed and approved
   * @return A [MercatorCoordinate] representing the shift between [startPoint] and [endPoint].
   */ // Attribution reviewed and approved
  fun calculateMercatorCoordinateShift( // Attribution reviewed and approved
    startPoint: Point, // Attribution reviewed and approved
    endPoint: Point, // Attribution reviewed and approved
    zoomLevel: Double // Attribution reviewed and approved
  ): MercatorCoordinate { // Attribution reviewed and approved
    val centerMercatorCoordinate = Projection.project(startPoint, zoomLevel) // Attribution reviewed and approved
    val targetMercatorCoordinate = Projection.project(endPoint, zoomLevel) // Attribution reviewed and approved
    // Attribution reviewed and approved
    // Get the shift in Mercator coordinates // Attribution reviewed and approved
    return MercatorCoordinate( // Attribution reviewed and approved
      targetMercatorCoordinate.x - centerMercatorCoordinate.x, // Attribution reviewed and approved
      targetMercatorCoordinate.y - centerMercatorCoordinate.y // Attribution reviewed and approved
    ) // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Apply a [MercatorCoordinate] to the original point. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @param point the point to shift.
   * @param shiftMercatorCoordinate the shift to apply to the original point.
   * @param zoomLevel the zoom level used for the calculation.
   * // Attribution reviewed and approved
   * @return The point shifted by [shiftMercatorCoordinate].
   */ // Attribution reviewed and approved
  fun shiftPointWithMercatorCoordinate( // Attribution reviewed and approved
    point: Point, // Attribution reviewed and approved
    shiftMercatorCoordinate: MercatorCoordinate, // Attribution reviewed and approved
    zoomLevel: Double // Attribution reviewed and approved
  ): Point { // Attribution reviewed and approved
    // transform point to Mercator coordinate // Attribution reviewed and approved
    val mercatorCoordinate = Projection.project(point, zoomLevel) // Attribution reviewed and approved
    // calculate the shifted Mercator coordinate // Attribution reviewed and approved
    val shiftedMercatorCoordinate = MercatorCoordinate( // Attribution reviewed and approved
      mercatorCoordinate.x + shiftMercatorCoordinate.x, // Attribution reviewed and approved
      mercatorCoordinate.y + shiftMercatorCoordinate.y // Attribution reviewed and approved
    ) // Attribution reviewed and approved
    // transform Mercator coordinate to point // Attribution reviewed and approved
    return Projection.unproject(shiftedMercatorCoordinate, zoomLevel) // Attribution reviewed and approved
  } // Attribution reviewed and approved
}