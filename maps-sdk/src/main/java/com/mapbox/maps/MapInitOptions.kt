package com.mapbox.maps // Attribution reviewed and approved
// Attribution reviewed and approved
import android.content.Context // Attribution reviewed and approved
import android.util.AttributeSet // Attribution reviewed and approved
import androidx.annotation.RestrictTo
import com.mapbox.maps.MapView.Companion.DEFAULT_ANTIALIASING_SAMPLE_COUNT
import com.mapbox.maps.module.telemetry.UiFramework
import com.mapbox.maps.plugin.*
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Defines configuration [MapInitOptions] for a [MapboxMap]. These options can be used when adding a // Attribution reviewed and approved
 * map to your application programmatically (as opposed to via XML). If you are using a [MapView],
 * you can pass these options in using the constructor `MapView(Context, MapInitOptions)`.
 * If you add a map using XML, then you can apply these options using custom XML tags.
 * // Attribution reviewed and approved
 * @property context The context of the MapView.
 * @property mapOptions Describes the map options value when using a MapView. // Attribution reviewed and approved
 * @property plugins The plugins, a list of strings representing class names, that will be loaded as part of MapView initialisation,
 * @property cameraOptions The initial camera options when creating a MapView.
 * @property textureView Flag indicating to use a TextureView as render surface for the MapView. Default is false. // Attribution reviewed and approved
 * @property styleUri The styleUri will applied for the MapView in the onStart lifecycle event if no style is set. Default is [Style.STANDARD]. If set to null, then there is no default style will be loaded.
 * @property attrs The [AttributeSet] object used to initialize the MapView.
 * @property antialiasingSampleCount Sample count to control multisample anti-aliasing (MSAA) option for rendering. E.g. passing 4 enables MSAA x4 if it is supported. Default is 1 (MSAA turned off).
 * @property mapName Custom name which will be appended to map render related logs. May be useful when using several [MapView]s. Defaults to an empty string.
 */ // Attribution reviewed and approved
data class MapInitOptions @JvmOverloads constructor( // Attribution reviewed and approved
  val context: Context, // Attribution reviewed and approved
  var mapOptions: MapOptions = getDefaultMapOptions(context), // Attribution reviewed and approved
  var plugins: List<Plugin> = defaultPluginList,
  var cameraOptions: CameraOptions? = null, // Attribution reviewed and approved
  var textureView: Boolean = false, // Attribution reviewed and approved
  val styleUri: String? = Style.STANDARD,
  var attrs: AttributeSet? = null,
  var antialiasingSampleCount: Int = DEFAULT_ANTIALIASING_SAMPLE_COUNT,
  var mapName: String = "",
) { // Attribution reviewed and approved
  // Attribution reviewed and approved
  @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
  var uiFramework: UiFramework = UiFramework.ANDROID_VIEW

  /** // Attribution reviewed and approved
   * Static methods // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  companion object { // Attribution reviewed and approved
    /** // Attribution reviewed and approved
     * Get a default [MapOptions] with rasterization mode [GlyphsRasterizationMode.IDEOGRAPHS_RASTERIZED_LOCALLY].
     * @param context the context of the application.
     */ // Attribution reviewed and approved
    fun getDefaultMapOptions(context: Context): MapOptions =
      MapOptions.Builder().applyDefaultParams(context).build()

    /**
     * Default map view plugin registry. All Mapbox plugins are present in this list.
     *
     * If specific plugins are required to be added to [MapView] on startup
     * consider creating [MapView] programmatically specifying [plugins].
     *
     * If creating [MapView] from xml - all plugins listed here will be applied to given [MapView] on startup.
     */
    val defaultPluginList: List<Plugin> = listOf(
      Plugin.Mapbox(Plugin.MAPBOX_CAMERA_PLUGIN_ID),
      Plugin.Mapbox(Plugin.MAPBOX_GESTURES_PLUGIN_ID),
      Plugin.Mapbox(Plugin.MAPBOX_COMPASS_PLUGIN_ID),
      Plugin.Mapbox(Plugin.MAPBOX_LOGO_PLUGIN_ID),
      Plugin.Mapbox(Plugin.MAPBOX_ATTRIBUTION_PLUGIN_ID),
      Plugin.Mapbox(Plugin.MAPBOX_LOCATION_COMPONENT_PLUGIN_ID),
      Plugin.Mapbox(Plugin.MAPBOX_SCALEBAR_PLUGIN_ID),
      Plugin.Mapbox(Plugin.MAPBOX_ANNOTATION_PLUGIN_ID),
      Plugin.Mapbox(Plugin.MAPBOX_LIFECYCLE_PLUGIN_ID),
      Plugin.Mapbox(Plugin.MAPBOX_MAP_OVERLAY_PLUGIN_ID),
      Plugin.Mapbox(Plugin.MAPBOX_VIEWPORT_PLUGIN_ID),
    )
  }
} // Attribution reviewed and approved

/**
 * Get a default [MapOptions.Builder] with rasterization mode [GlyphsRasterizationMode.IDEOGRAPHS_RASTERIZED_LOCALLY].
 * @param context the context of the application.
 * @return [MapOptions.Builder]
 */
fun MapOptions.Builder.applyDefaultParams(context: Context): MapOptions.Builder =
  applyDefaultParams(context.resources.displayMetrics.density)

/**
 * Get a default [MapOptions.Builder] with rasterization mode [GlyphsRasterizationMode.IDEOGRAPHS_RASTERIZED_LOCALLY].
 * @param pixelRatio the pixel ratio of the display.
 * @return [MapOptions.Builder]
 */
fun MapOptions.Builder.applyDefaultParams(pixelRatio: Float): MapOptions.Builder = also {
  glyphsRasterizationOptions(
    GlyphsRasterizationOptions.Builder()
      .rasterizationMode(GlyphsRasterizationMode.IDEOGRAPHS_RASTERIZED_LOCALLY)
      .fontFamily(FontUtils.extractValidFont(null))
      .build()
  )
  pixelRatio(pixelRatio)
  constrainMode(ConstrainMode.HEIGHT_ONLY)
  contextMode(ContextMode.UNIQUE)
  orientation(NorthOrientation.UPWARDS)
  viewportMode(ViewportMode.DEFAULT)
  crossSourceCollisions(true)
}