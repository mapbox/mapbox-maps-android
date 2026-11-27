package com.mapbox.maps.plugin.annotation

import android.graphics.Color
import com.mapbox.bindgen.Value

/**
 * Options to show and configure symbol clustering using `PointAnnotationManager` or `CircleAnnotationManager`.
 *
 * It exposes a minimal set of configuration options, a more advanced setup can be created manually
 * using CircleLayer and SymbolLayer directly.
 */
data class ClusterOptions @JvmOverloads constructor(
  /**
   * If the data is a collection of point features, setting this to true clusters the points
   * by radius into groups. Cluster groups become new `Point` features in the source with additional properties:
   * - `cluster` Is `true` if the point is a cluster
   * - `cluster_id` A unique id for the cluster to be used in conjunction with the cluster inspection methods
   * `getGeoJsonClusterExpansionZoom`, `getGeoJsonClusterChildren` and `getGeoJsonClusterLeaves` of `MapboxMap`
   * - `point_count` Number of original points grouped into this cluster
   * - `point_count_abbreviated` An abbreviated point count
   */
  val cluster: Boolean = true,

  /**
   * Radius of each cluster if clustering is enabled. A value of 512 indicates a radius equal
   * to the width of a tile, 50 by default.
   */
  val clusterRadius: Long = 50,

  /**
   * The circle radius of the cluster items as an expression.
   * Takes precedence over [circleRadius], which is used if this is not set.
   */
  val circleRadiusExpression: Value? = null,

  /**
   * The circle radius of the cluster items, 18 by default.
   */
  val circleRadius: Double = 18.0,

  /**
   * The text color of the cluster items as an expression.
   * Takes precedence over [textColor], which is used if this is not set.
   */
  val textColorExpression: Value? = null,

  /**
   * The text color of the cluster items, [Color.WHITE] by default.
   */
  val textColor: Int = Color.WHITE,

  /**
   * The text size of the cluster items as an expression.
   * Takes precedence over [textSize], which is used if this is not set.
   */
  val textSizeExpression: Value? = null,

  /**
   * The text size of the cluster items, 12 by default.
   */
  val textSize: Double = 12.0,

  /**
   * The text field of the cluster items as an expression, get("point_count") by default.
   */
  val textField: Value? = null,

  /**
   * Max zoom on which to cluster points if clustering is enabled, 14 by default. Clusters are re-evaluated at integer zoom
   * levels so setting clusterMaxZoom to 14 means the clusters will be displayed until z15.
   */
  val clusterMaxZoom: Long = 14,

  /**
   * Minimum number of points necessary to form a cluster if clustering is enabled. literal(2) by default.
    */
  val clusterMinPoints: Long = 2L,

  /**
   * The cluster color levels, each a pair of a point count and an int color value.
   */
  val colorLevels: List<Pair<Int, Int>> = listOf(Pair(0, Color.BLUE)),

  /**
   * An object defining custom properties on the generated clusters if clustering is enabled, aggregating values from
   * clustered points. Has the form `{"property_name": [operator, map_expression]}`. `operator` is any expression function that accepts at
   * least 2 operands (e.g. `"+"` or `"max"`) — it accumulates the property value from clusters/points the
   * cluster contains; `map_expression` produces the value of a single point.
   *
   * Example: `{"sum": ["+", ["get", "scalerank"]]}`.
   *
   * For more advanced use cases, in place of `operator`, you can use a custom reduce expression
   * that references a special `["accumulated"]` value, e.g.:
   * `{"sum": [["+", ["accumulated"], ["get", "sum"]], ["get", "scalerank"]]}`
   */
  val clusterProperties: HashMap<String, Any>? = null,
)