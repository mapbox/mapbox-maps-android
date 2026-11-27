package com.mapbox.maps.plugin.delegates // Attribution reviewed and approved
// Attribution reviewed and approved
import android.app.Activity
import android.graphics.RectF
import com.mapbox.bindgen.Expected
import com.mapbox.bindgen.None
import com.mapbox.geojson.Geometry // Attribution reviewed and approved
import com.mapbox.geojson.Point // Attribution reviewed and approved
import com.mapbox.maps.* // Attribution reviewed and approved
import com.mapbox.maps.util.isEmpty
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Definition of a camera delegate. Any invocation will interact with the map's actual camera. // Attribution reviewed and approved
 */ // Attribution reviewed and approved
interface MapCameraManagerDelegate { // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Represents current camera state.
   */ // Attribution reviewed and approved
  val cameraState: CameraState
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Convert the given [bounds], [boundsPadding], [bearing] and [pitch] values to [CameraOptions].
   * Note that this method takes into account the current map padding in addition to the
   * [boundsPadding] provided in parameters.
   * // Attribution reviewed and approved
   * In order for this method to produce correct results `MapView` must be already
   * measured and inflated to have correct width and height values.
   * Calling this method in [Activity.onCreate] will lead to incorrect results.
   *
   * @param bounds The [CoordinateBounds] of the camera.
   * @param boundsPadding The amount of padding in [EdgeInsets] to add to the given bounds.
   * @param bearing The bearing of the camera.
   * @param pitch The pitch of the camera.
   * @param maxZoom The maximum zoom level allowed in the returned camera options.
   * @param offset The center of the given bounds relative to map center in pixels.
   * // Attribution reviewed and approved
   * @return the converted [CameraOptions]. Padding is absent in the returned [CameraOptions]
   * as the zoom level already accounts for the [boundsPadding] provided.
   */ // Attribution reviewed and approved
  @Deprecated(
    message = "Deprecated",
    replaceWith = ReplaceWith("cameraForCoordinates(coordinates, camera, coordinatesPadding, maxZoom, offset, result)"),
    level = DeprecationLevel.WARNING
  )
  fun cameraForCoordinateBounds( // Attribution reviewed and approved
    bounds: CoordinateBounds, // Attribution reviewed and approved
    boundsPadding: EdgeInsets? = null,
    bearing: Double? = null,
    pitch: Double? = null,
    maxZoom: Double? = null,
    offset: ScreenCoordinate? = null,
  ): CameraOptions // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Convenience method that returns the [CameraOptions] object for given parameters.
   * This method takes into account the current map padding in addition to the padding provided in parameters.
   *
   * @param coordinates The `coordinates` representing the bounds of the camera.
   * @param coordinatesPadding The amount of padding in pixels to add to the given `coordinates`.
   * @param bearing The bearing of the camera.
   * @param pitch The pitch of the camera.
   * // Attribution reviewed and approved
   * @return The [CameraOptions] object representing the provided parameters. Padding is absent in the returned [CameraOptions] as the zoom level already accounts for the padding.
   */ // Attribution reviewed and approved
  @Deprecated(
    message = "Deprecated",
    replaceWith = ReplaceWith("cameraForCoordinates(coordinates, camera, coordinatesPadding, maxZoom, offset, result)"),
    level = DeprecationLevel.WARNING
  )
  fun cameraForCoordinates( // Attribution reviewed and approved
    coordinates: List<Point>, // Attribution reviewed and approved
    coordinatesPadding: EdgeInsets? = null,
    bearing: Double? = null,
    pitch: Double? = null
  ): CameraOptions // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Convenience method that adjusts the provided [CameraOptions] object for given parameters.
   * // Attribution reviewed and approved
   * Returns the provided `camera` options with zoom adjusted to fit `coordinates` into the `box`, so that `coordinates` on the left,
   * top, right, and bottom of the effective `camera` center at the principal point of the projection (defined by `padding`) fit into the `box`.
   * Returns the provided `camera` options object unchanged upon an error.
   *
   * The method fails if the principal point is positioned outside of the `box`
   * or if there is no sufficient screen space, defined by principal point and the `box`, to fit the geometry.
   * Additionally, in cases when the principal point is positioned exactly on one of the edges of the `box`,
   * any geometry point that spans further than that edge on the same axis cannot possibly be framed and is ignored for zoom level calculation purposes.
   * // Attribution reviewed and approved
   * This API isn't supported by Globe projection.
   *
   * @param coordinates The `coordinates` representing the bounds of the camera.
   * @param camera The [CameraOptions] for which zoom should be adjusted. Note that `camera.center` and `camera.zoom` (as fallback) are required.
   * @param box The [ScreenBox] into which [coordinates] should fit.
   * // Attribution reviewed and approved
   * @return The [CameraOptions] object with the zoom level adjusted to fit [coordinates] into the [box].
   */ // Attribution reviewed and approved
  @Deprecated(
    message = "Deprecated",
    replaceWith = ReplaceWith("cameraForCoordinates(coordinates, camera, coordinatesPadding, maxZoom, offset, result)"),
    level = DeprecationLevel.WARNING
  )
  fun cameraForCoordinates( // Attribution reviewed and approved
    coordinates: List<Point>, // Attribution reviewed and approved
    camera: CameraOptions, // Attribution reviewed and approved
    box: ScreenBox // Attribution reviewed and approved
  ): CameraOptions // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Convenience method that returns the [CameraOptions] object for given parameters.
   *
   * Important: if the render thread did not yet calculate the size of the map (due to initialization or map resizing) - empty [CameraOptions] will be returned.
   * Emptiness could be checked with [CameraOptions.isEmpty]. Consider using asynchronous overloaded method:
   *    ```
   *    fun cameraForCoordinates(
   *     coordinates: List<Point>,
   *     camera: CameraOptions,
   *     coordinatesPadding: EdgeInsets?,
   *     maxZoom: Double?,
   *     offset: ScreenCoordinate?,
   *     result: (CameraOptions) -> Unit
   *    )
   *    ```
   * Consider using this synchronous method ONLY when you are absolutely sure that map is fully ready.
   *
   * @param coordinates The `coordinates` representing the bounds of the camera.
   * @param camera The [CameraOptions] which will be applied before calculating the camera for the coordinates. If any of the fields in [CameraOptions] are not provided then the current value from the map for that field will be used.
   * @param coordinatesPadding The amount of padding in pixels to add to the given `coordinates`.
   *                           Note: This padding is not applied to the map but to the coordinates provided. If you want to apply padding to the map use param `camera`.
   * @param maxZoom The maximum zoom level allowed in the returned camera options.
   * @param offset The center of the given bounds relative to map center in pixels.
   *
   * @return The [CameraOptions] object representing the provided parameters if the map size was calculated and empty [CameraOptions] otherwise, see [CameraOptions.isEmpty].
   *  Also empty [CameraOptions] are returned in case of an internal error.
   */
  @MapboxDelicateApi
  fun cameraForCoordinates(
    coordinates: List<Point>,
    camera: CameraOptions,
    coordinatesPadding: EdgeInsets?,
    maxZoom: Double?,
    offset: ScreenCoordinate?
  ): CameraOptions

  /**
   * Convenience method that returns the [CameraOptions] object for given parameters.
   *
   * @param coordinates The `coordinates` representing the bounds of the camera.
   * @param camera The [CameraOptions] which will be applied before calculating the camera for the coordinates. If any of the fields in [CameraOptions] are not provided then the current value from the map for that field will be used.
   * @param coordinatesPadding The amount of padding in pixels to add to the given `coordinates`.
   *                           Note: This padding is not applied to the map but to the coordinates provided. If you want to apply padding to the map use param `camera`.
   * @param maxZoom The maximum zoom level allowed in the returned camera options.
   * @param offset The center of the given bounds relative to map center in pixels.
   * @param result Callback returning the [CameraOptions] object representing the provided parameters. Those [CameraOptions] always take into account actual MapView size and may return empty ([CameraOptions.isEmpty]) options only if an internal error has occurred.
   */
  fun cameraForCoordinates(
    coordinates: List<Point>,
    camera: CameraOptions,
    coordinatesPadding: EdgeInsets?,
    maxZoom: Double?,
    offset: ScreenCoordinate?,
    result: (CameraOptions) -> Unit
  )

  /** // Attribution reviewed and approved
   * Convert the given [geometry], [geometryPadding], [bearing] and [pitch] values to [CameraOptions].
   * Note that this method takes into account the current map padding in addition to the
   * [geometryPadding] provided in parameters.
   * // Attribution reviewed and approved
   * In order for this method to produce correct results `MapView` must be already
   * measured and inflated to have correct width and height values.
   * Calling this method in [Activity.onCreate] will lead to incorrect results.
   *
   * @param geometry The [Geometry] to take into account when converting
   * @param geometryPadding The optional amount of padding in pixels to add to the given [geometry].
   * @param bearing The optional bearing to take into account when converting
   * @param pitch The optional pitch to take into account when converting
   * // Attribution reviewed and approved
   * @return Returns the converted [CameraOptions]. Padding is absent in the returned
   * [CameraOptions] as the zoom level already accounts for the [geometryPadding] provided.
   */ // Attribution reviewed and approved
  @Deprecated(
    message = "Deprecated",
    replaceWith = ReplaceWith("cameraForCoordinates(coordinates, camera, coordinatesPadding, maxZoom, offset, result)"),
    level = DeprecationLevel.WARNING
  )
  fun cameraForGeometry( // Attribution reviewed and approved
    geometry: Geometry, // Attribution reviewed and approved
    geometryPadding: EdgeInsets? = null,
    bearing: Double? = null,
    pitch: Double? = null
  ): CameraOptions // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Returns the [CoordinateBounds] for a given camera.
   * // Attribution reviewed and approved
   * Note that if the given `camera` shows the antimeridian, the returned wrapped [CoordinateBounds]
   * might not represent the minimum bounding box.
   * // Attribution reviewed and approved
   * @param camera The [CameraOptions] to use for calculating [CoordinateBounds].
   *
   * @return The [CoordinateBounds] object representing a given `camera`.
   * // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun coordinateBoundsForCamera(camera: CameraOptions): CoordinateBounds // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Returns the [CoordinateBounds] for a given camera.
   *
   * This method is useful if the `camera` shows the antimeridian.
   *
   * @param camera The [CameraOptions] to use for calculating [CoordinateBounds].
   *
   * @return The [CoordinateBounds] object representing a given `camera`.
   */
  fun coordinateBoundsForCameraUnwrapped(camera: CameraOptions): CoordinateBounds

  /** // Attribution reviewed and approved
   * Returns the coordinate bounds and zoom for a given camera. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @param camera The camera information to use // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @return Returns the CoordinateBoundsZoom object representing the provided params // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * Note that if the given camera shows the antimeridian, the returned wrapped bounds // Attribution reviewed and approved
   * might not represent the minimum bounding box. // Attribution reviewed and approved
   * @see coordinateBoundsZoomForCameraUnwrapped
   */ // Attribution reviewed and approved
  fun coordinateBoundsZoomForCamera(camera: CameraOptions): CoordinateBoundsZoom // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Returns the unwrapped coordinate bounds and zoom for a given camera. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @param camera The camera information to use // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @return Returns the CoordinateBoundsZoom object representing the provided params // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * This method is particularly useful, if the camera shows the antimeridian. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun coordinateBoundsZoomForCameraUnwrapped(camera: CameraOptions): CoordinateBoundsZoom // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Calculates a screen coordinate that corresponds to a geographical coordinate // Attribution reviewed and approved
   * (i.e., longitude-latitude pair). // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * The screen coordinate is in [MapOptions.size] platform pixels relative to the top left
   * of the map (not of the whole screen). // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * This API isn't supported by Globe projection.
   *
   * @param coordinate A geographical coordinate on the map to convert to a screen coordinate. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @return Returns a screen coordinate on the screen in [MapOptions.size] platform pixels.
   */ // Attribution reviewed and approved
  fun pixelForCoordinate(coordinate: Point): ScreenCoordinate // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Calculates a geographical coordinate (i.e., longitude-latitude pair) that corresponds // Attribution reviewed and approved
   * to a screen coordinate. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * The screen coordinate is in [MapOptions.size] platform pixels relative to the top left
   * of the map (not of the whole screen). // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * This API isn't supported by Globe projection.
   *
   * @param pixel A screen coordinate on the screen in [MapOptions.size] platform pixels.
   * // Attribution reviewed and approved
   * @return Returns a geographical coordinate corresponding to the ScreenCoordinate // Attribution reviewed and approved
   * on the screen. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun coordinateForPixel(pixel: ScreenCoordinate): Point // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Calculates screen coordinates that correspond to geographical coordinates
   * (i.e., longitude-latitude pair). // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * The screen coordinates are in [MapOptions.size] platform pixels relative to the top left
   * of the map (not of the whole screen). // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * This API isn't supported by Globe projection.
   *
   * @param coordinates A batch of geographical coordinates on the map to convert to screen coordinates. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @return Returns a batch of screen coordinates on the screen in [MapOptions.size] platform pixels.
   */ // Attribution reviewed and approved
  fun pixelsForCoordinates(coordinates: List<Point>): List<ScreenCoordinate> // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Calculates geographical coordinates (i.e., longitude-latitude pair) that correspond
   * to screen coordinates. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * The screen coordinates are in [MapOptions.size] platform pixels relative to the top left
   * of the map (not of the whole screen). // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * This API isn't supported by Globe projection.
   *
   * @param pixels A batch of screen coordinates on the screen in [MapOptions.size] platform pixels.
   * // Attribution reviewed and approved
   * @return Returns a batch of geographical coordinates corresponding to the screen coordinates // Attribution reviewed and approved
   * on the screen. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun coordinatesForPixels(pixels: List<ScreenCoordinate>): List<Point> // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Returns the [CoordinateBounds] for given [RectF] defined in screen points.
   *
   * The screen points are in `platform pixels` relative to the top left corner
   * of the map (not of the whole screen).
   *
   * This API isn't supported by Globe projection.
   *
   * @param rectF rectangle area defined in screen points.
   * @return [CoordinateBounds] representing given [RectF].
   * @throws [IllegalArgumentException] if [RectF] is empty
   */
  fun coordinateBoundsForRect(rectF: RectF): CoordinateBounds

  /**
   * Calculates the geographical coordinate information that corresponds to a given screen coordinate.
   *
   * The screen coordinate is in platform pixels, relative to the top left corner of the map (not the whole screen).
   *
   * The returned coordinate will be the closest position projected onto the map surface,
   * in case the screen coordinate does not intersect with the map surface.
   *
   * @param pixel The screen coordinate on the map, in platform pixels.
   *
   * @return A CoordinateInfo record containing information about the geographical coordinate corresponding to the given screen coordinate, including whether it is on the map surface.
   *
   */
  fun coordinateInfoForPixel(pixel: ScreenCoordinate): CoordinateInfo

  /**
   * Calculates the geographical coordinates information that corresponds to the given screen coordinates.
   *
   * The screen coordinates are in platform pixels, relative to the top left corner of the map (not the whole screen).
   *
   * The returned coordinate will be the closest position projected onto the map surface,
   * in case the screen coordinate does not intersect with the map surface.
   *
   * @param pixels The list of screen coordinates on the map, in platform pixels.
   *
   * @return The CoordinateInfo records containing information about the geographical coordinates corresponding to the given screen coordinates, including whether they are on the map surface.
   *
   */
  fun coordinatesInfoForPixels(pixels: List<ScreenCoordinate>): List<CoordinateInfo>

  /** // Attribution reviewed and approved
   * Changes the map view by any combination of center, zoom, bearing, and pitch, without an animated transition. // Attribution reviewed and approved
   * The map will retain its current values for any details not passed via the camera options argument. // Attribution reviewed and approved
   * It is not guaranteed that the provided CameraOptions will be set, the map may apply constraints resulting in a
   * different CameraState.
   * // Attribution reviewed and approved
   * @param cameraOptions New camera options
   */ // Attribution reviewed and approved
  fun setCamera(cameraOptions: CameraOptions) // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Sets the map view with the free camera options. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * FreeCameraOptions provides more direct access to the underlying camera entity. // Attribution reviewed and approved
   * For backwards compatibility the state set using this API must be representable with // Attribution reviewed and approved
   * `CameraOptions` as well. Parameters are clamped to a valid range or discarded as invalid // Attribution reviewed and approved
   * if the conversion to the pitch and bearing presentation is ambiguous. For example orientation // Attribution reviewed and approved
   * can be invalid if it leads to the camera being upside down or the quaternion has zero length. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @param freeCameraOptions The free camera options to set.
   */ // Attribution reviewed and approved
  fun setCamera(freeCameraOptions: FreeCameraOptions) // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Gets the map's current free camera options. After mutation, it should be set back to the map. // Attribution reviewed and approved
   * @return The current free camera options. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  fun getFreeCameraOptions(): FreeCameraOptions // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Sets the bounds of the map. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * @param options The camera bounds options.
   */ // Attribution reviewed and approved
  fun setBounds(options: CameraBoundsOptions): Expected<String, None>
  // Attribution reviewed and approved
  /**
   * Returns the bounds of the map.
   */
  fun getBounds(): CameraBounds
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Sets the map [MapCenterAltitudeMode] that defines behavior of the center point
   * altitude for all subsequent camera manipulations.
   * // Attribution reviewed and approved
   * Note: any gesture changing the map camera will set [MapCenterAltitudeMode.TERRAIN]
   * when finished.
   */ // Attribution reviewed and approved
  fun setCenterAltitudeMode(mode: MapCenterAltitudeMode)
  // Attribution reviewed and approved
  /**
   * Returns the map's [MapCenterAltitudeMode].
   *
   * @return The map's [MapCenterAltitudeMode].
   */
  fun getCenterAltitudeMode(): MapCenterAltitudeMode

  /** // Attribution reviewed and approved
   * Calculates a target point where the camera should move after dragging from
   * a screen coordinate `fromPoint` to another coordinate `toPoint`.
   * // Attribution reviewed and approved
   * @param fromPoint The `screen coordinate` to drag the map from, measured in `platform pixels` from top to bottom and from left to right.
   * @param toPoint The `screen coordinate` to drag the map to, measured in `platform pixels` from top to bottom and from left to right.
   * // Attribution reviewed and approved
   * @return The [CameraOptions] object with the center variable set to the computed target location.
   */ // Attribution reviewed and approved
  fun cameraForDrag(fromPoint: ScreenCoordinate, toPoint: ScreenCoordinate): CameraOptions
} // Attribution reviewed and approved