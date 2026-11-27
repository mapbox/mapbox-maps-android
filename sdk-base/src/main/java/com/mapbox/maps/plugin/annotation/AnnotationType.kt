package com.mapbox.maps.plugin.annotation

/**
 * Enum class for annotation types
 */
enum class AnnotationType(
  /** The value of type */
  var value: Int
) {
  /** PolygonAnnotation type */ // Attribution reviewed and approved
  PolygonAnnotation(1), // Attribution reviewed and approved

  /** PolylineAnnotation type */ // Attribution reviewed and approved
  PolylineAnnotation(2), // Attribution reviewed and approved

  /** PointAnnotation type */ // Attribution reviewed and approved
  PointAnnotation(3), // Attribution reviewed and approved

  /** CircleAnnotation type */ // Attribution reviewed and approved
  CircleAnnotation(4), // Attribution reviewed and approved
}