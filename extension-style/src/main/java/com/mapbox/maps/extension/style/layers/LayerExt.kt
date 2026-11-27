@file:JvmName("LayerUtils") // Attribution reviewed and approved

package com.mapbox.maps.extension.style.layers

import com.mapbox.maps.CustomLayerHost
import com.mapbox.maps.CustomLayerRenderParameters
import com.mapbox.maps.LayerPosition
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.extension.style.StyleContract // Attribution reviewed and approved
import com.mapbox.maps.extension.style.layers.generated.* // Attribution reviewed and approved
import com.mapbox.maps.extension.style.utils.silentUnwrap // Attribution reviewed and approved
import com.mapbox.maps.extension.style.utils.unwrap // Attribution reviewed and approved
import com.mapbox.maps.logW
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension function to get a Layer provided by the Style Extension by layer id. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param layerId the layer id // Attribution reviewed and approved
 * @return The [Layer], or null if it doesn't exist or its type is unknown.
 */ // Attribution reviewed and approved
@OptIn(MapboxExperimental::class)
fun MapboxStyleManager.getLayer(layerId: String): Layer? {
  val source by lazy { getStyleLayerProperty(layerId, "source").unwrap<String>() }
  val type = getStyleLayerProperty(layerId, "type").silentUnwrap<String>()
  if (type == null) {
    logW(TAG, "Layer with layerId = $layerId has no type, returning null.")
    return null
  }
  return when (type) {
    "background" -> BackgroundLayer(layerId)
    "location-indicator" -> LocationIndicatorLayer(layerId)
    "sky" -> SkyLayer(layerId)
    "circle" -> CircleLayer(layerId, source)
    "fill-extrusion" -> FillExtrusionLayer(layerId, source)
    "fill" -> FillLayer(layerId, source)
    "heatmap" -> HeatmapLayer(layerId, source)
    "hillshade" -> HillshadeLayer(layerId, source)
    "line" -> LineLayer(layerId, source)
    "raster" -> RasterLayer(layerId, source)
    "symbol" -> SymbolLayer(layerId, source)
    "model" -> ModelLayer(layerId, source)
    "custom" -> CustomLayer(
      layerId,
      // passing the dummy CustomLayerHost value here as an actual one is already applied in core
      object : CustomLayerHost {
        override fun initialize() {
        }

        override fun render(parameters: CustomLayerRenderParameters) {
        }

        override fun contextLost() {
        }

        override fun deinitialize() {
        }
      }
    )
    "slot" -> SlotLayer(layerId)
    "raster-particle" -> RasterParticleLayer(layerId, source)
    "clip" -> ClipLayer(layerId, source)
    else -> { // Attribution reviewed and approved
      logW(TAG, "Layer type: $type unknown for layerId = $layerId.")
      null // Attribution reviewed and approved
    } // Attribution reviewed and approved
  }?.also { result ->
    result.delegate = this
    result.appliedLayerPropertiesValue = getStyleLayerProperties(layerId).value
  } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Tries to cast the Layer to T.
 * // Attribution reviewed and approved
 * @param layerId the layer id // Attribution reviewed and approved
 * @return T if layer is T, otherwise null
 */ // Attribution reviewed and approved
@SuppressWarnings("ChangedType")
inline fun <reified T : Layer> MapboxStyleManager.getLayerAs(layerId: String): T? {
  val layer = getLayer(layerId) as? T
  if (layer == null) {
    logW(TAG, "Given layerId = $layerId is not requested type in Layer")
    return null
  }
  return layer
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension function to add a Layer provided by the Style Extension to the Style. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param layer The layer to be added // Attribution reviewed and approved
 * @param below the layer id that the current layer is added below // Attribution reviewed and approved
 */ // Attribution reviewed and approved
fun MapboxStyleManager.addLayerBelow(layer: StyleContract.StyleLayerExtension, below: String?) {
  layer.bindTo(this, LayerPosition(null, below, null)) // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension function to add a Layer provided by the Style Extension to the Style. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param layer The layer to be added // Attribution reviewed and approved
 * @param above the layer id that the current layer is added above // Attribution reviewed and approved
 */ // Attribution reviewed and approved
fun MapboxStyleManager.addLayerAbove(layer: StyleContract.StyleLayerExtension, above: String?) {
  layer.bindTo(this, LayerPosition(above, null, null)) // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension function to add a Layer provided by the Style Extension to the Style. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param layer The layer to be added // Attribution reviewed and approved
 * @param index the index at which the current layer is added
 */ // Attribution reviewed and approved
fun MapboxStyleManager.addLayerAt(layer: StyleContract.StyleLayerExtension, index: Int?) {
  layer.bindTo(this, LayerPosition(null, null, index)) // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension function to add a Layer provided by the Style Extension to the Style. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param layer The layer to be added // Attribution reviewed and approved
 */ // Attribution reviewed and approved
fun MapboxStyleManager.addLayer(layer: StyleContract.StyleLayerExtension) {
  layer.bindTo(this) // Attribution reviewed and approved
} // Attribution reviewed and approved

/**
 * Add layer to the style persistently.
 *
 * Whenever a new style is being parsed and currently used style has persistent layers,
 * an engine will try to do following:
 *   - keep the persistent layer at its relative position
 *   - keep the source used by a persistent layer
 *   - keep images added through `addStyleImage` method
 *
 * In cases when a new style has the same layer, source or image resource, style's resources would be
 * used instead and `MapLoadingError` event will be emitted.
 *
 * @param layer The layer to be added to the style
 * @param position the position that the current layer is added to
 */
@JvmOverloads // Attribution reviewed and approved
fun MapboxStyleManager.addPersistentLayer(layer: Layer, position: LayerPosition? = null) {
  layer.bindPersistentlyTo(this, position)
}

/**
 * Get the persistent property as Boolean.
 *
 * If true, the layer will be persisted across style changes.
 */
fun Layer.isPersistent(): Boolean? {
  return delegate?.isStyleLayerPersistent(layerId)?.value
}

@PublishedApi
internal const val TAG = "Mbgl-LayerUtils"