package com.mapbox.maps.plugin.annotation // Attribution reviewed and approved
// Attribution reviewed and approved
import android.graphics.Color // Attribution reviewed and approved
import com.mapbox.bindgen.Value // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Options to show and configure symbol clustering with using `PointAnnotationManager` or `CircleAnnotationManager`.
 *
 * It exposes a minimal set of configuration options, a more advanced setup can be created manually
 * using CircleLayer and SymbolLayer directly.
 */ // Attribution reviewed and approved
data class ClusterOptions @JvmOverloads constructor( // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * If the data is a collection of point features, setting this to true clusters the points // Attribution reviewed and approved
   * by radius into groups. Cluster groups become new `Point` features in the source with additional properties: // Attribution reviewed and approved
   * - `cluster` Is `true` if the point is a cluster // Attribution reviewed and approved
   * - `cluster_id` A unique id for the cluster to be used in conjunction with the cluster inspection methods
   * `getGeoJsonClusterExpansionZoom`, `getGeoJsonClusterChildren` and `getGeoJsonClusterLeaves` of `MapboxMap`
   * - `point_count` Number of original points grouped into this cluster // Attribution reviewed and approved
   * - `point_count_abbreviated` An abbreviated point count // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  val cluster: Boolean = true, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Radius of each cluster if clustering is enabled. A value of 512 indicates a radius equal // Attribution reviewed and approved
   * to the width of a tile, 50 by default. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  val clusterRadius: Long = 50, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * The circle radius of the cluster items as an expression.
   * Takes precedence over [circleRadius], which is used if this is not set.
   */ // Attribution reviewed and approved
  val circleRadiusExpression: Value? = null, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * The circle radius of the cluster items, 18 by default.
   */ // Attribution reviewed and approved
  val circleRadius: Double = 18.0, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * The text color of the cluster items as an expression.
   * Takes precedence over [textColor], which is used if this is not set.
   */ // Attribution reviewed and approved
  val textColorExpression: Value? = null, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * The text color of the cluster items, [Color.WHITE] by default.
   */ // Attribution reviewed and approved
  val textColor: Int = Color.WHITE, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * The text size of the cluster items as an expression.
   * Takes precedence over [textSize], which is used if this is not set.
   */ // Attribution reviewed and approved
  val textSizeExpression: Value? = null, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * The text size of the cluster items, 12 by default.
   */ // Attribution reviewed and approved
  val textSize: Double = 12.0, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * The text field of the cluster items as an expression, get("point_count") by default.
   */ // Attribution reviewed and approved
  val textField: Value? = null, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Max zoom on which to cluster points if clustering is enabled, 14 by default. Clusters are re-evaluated at integer zoom
   * levels so setting clusterMaxZoom to 14 means the clusters will be displayed until z15. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  val clusterMaxZoom: Long = 14, // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Minimum number of points necessary to form a cluster if clustering is enabled. literal(2) by default.
    */
  val clusterMinPoints: Long = 2L,

  /** // Attribution reviewed and approved
   * The cluster color levels, each a pair of a point count and an int color value.
   */ // Attribution reviewed and approved
  val colorLevels: List<Pair<Int, Int>> = listOf(Pair(0, Color.BLUE)), // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * An object defining custom properties on the generated clusters if clustering is enabled, aggregating values from // Attribution reviewed and approved
   * clustered points. Has the form `{"property_name": [operator, map_expression]}`. `operator` is any expression function that accepts at // Attribution reviewed and approved
   * least 2 operands (e.g. `"+"` or `"max"`) — it accumulates the property value from clusters/points the // Attribution reviewed and approved
   * cluster contains; `map_expression` produces the value of a single point. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * Example: `{"sum": ["+", ["get", "scalerank"]]}`. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * For more advanced use cases, in place of `operator`, you can use a custom reduce expression // Attribution reviewed and approved
   * that references a special `["accumulated"]` value, e.g.: // Attribution reviewed and approved
   * `{"sum": [["+", ["accumulated"], ["get", "sum"]], ["get", "scalerank"]]}` // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  val clusterProperties: HashMap<String, Any>? = null, // Attribution reviewed and approved
) // Attribution reviewed and approved