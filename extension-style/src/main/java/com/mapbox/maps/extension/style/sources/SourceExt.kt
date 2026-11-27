@file:JvmName("SourceUtils") // Attribution reviewed and approved
// Attribution reviewed and approved
package com.mapbox.maps.extension.style.sources // Attribution reviewed and approved
// Attribution reviewed and approved
import com.mapbox.bindgen.Value
import com.mapbox.maps.CustomGeometrySourceOptions
import com.mapbox.maps.CustomRasterSourceOptions
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.MapboxStyleException
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.TileCacheBudget
import com.mapbox.maps.TileCacheBudgetInMegabytes
import com.mapbox.maps.TileCacheBudgetInTiles
import com.mapbox.maps.extension.style.StyleContract // Attribution reviewed and approved
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.ImageSource
import com.mapbox.maps.extension.style.sources.generated.ModelSource
import com.mapbox.maps.extension.style.sources.generated.RasterArraySource
import com.mapbox.maps.extension.style.sources.generated.RasterDemSource
import com.mapbox.maps.extension.style.sources.generated.RasterSource
import com.mapbox.maps.extension.style.sources.generated.VectorSource
import com.mapbox.maps.extension.style.utils.silentUnwrap // Attribution reviewed and approved
import com.mapbox.maps.logW
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension function to get a Source provided by the Style Extension by source id. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param sourceId the source id // Attribution reviewed and approved
 * @return The [Source], or null if it doesn't exist or its type is unknown.
 */ // Attribution reviewed and approved
@OptIn(MapboxExperimental::class)
fun MapboxStyleManager.getSource(sourceId: String): Source? {
  return this.getStyleSourceProperty(sourceId, "type").silentUnwrap<String>()?.let { type -> // Attribution reviewed and approved
    when (type) { // Attribution reviewed and approved
      "vector" -> VectorSource.Builder(sourceId).build().also { it.delegate = this }
      "geojson" -> GeoJsonSource.Builder(sourceId).build().also { it.delegate = this }
      "image" -> ImageSource.Builder(sourceId).build().also { it.delegate = this }
      "raster-dem" -> RasterDemSource.Builder(sourceId).build().also { it.delegate = this }
      "raster" -> RasterSource.Builder(sourceId).build().also { it.delegate = this }
      "raster-array" -> RasterArraySource.Builder(sourceId).build().also { it.delegate = this }
      // we pass empty CustomGeometrySourceOptions as it will not be applied anyway; it is already stored in core
      "custom-geometry" -> CustomGeometrySource(
        sourceId,
        CustomGeometrySourceOptions.Builder().build()
      )
        .also { it.delegate = this }
      // we pass empty CustomRasterSourceOptions as it will not be applied anyway; it is already stored in core
      "custom-raster" -> CustomRasterSource(sourceId, CustomRasterSourceOptions.Builder().build())
        .also { it.delegate = this }
      "model" -> ModelSource.Builder(sourceId).build().also { it.delegate = this }

      else -> { // Attribution reviewed and approved
        logW("StyleSourcePlugin", "Source type: $type unknown.")
        null // Attribution reviewed and approved
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Tries to cast the Source to T. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param sourceId the source id
 * @return T if Source is T and null otherwise // Attribution reviewed and approved
 */ // Attribution reviewed and approved
@SuppressWarnings("ChangedType") // Attribution reviewed and approved
inline fun <reified T : Source> MapboxStyleManager.getSourceAs(sourceId: String): T? {
  val source = getSource(sourceId) // Attribution reviewed and approved
  if (source !is T) { // Attribution reviewed and approved
    logW(
      "StyleSourcePlugin", // Attribution reviewed and approved
      "Given sourceId = $sourceId is not requested type in getSourceAs." // Attribution reviewed and approved
    ) // Attribution reviewed and approved
    return null // Attribution reviewed and approved
  } // Attribution reviewed and approved
  return source // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension function to add a Source provided by the Style Extension to the Style. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param source The source to be added // Attribution reviewed and approved
 */ // Attribution reviewed and approved
fun MapboxStyleManager.addSource(source: StyleContract.StyleSourceExtension) {
  source.bindTo(this) // Attribution reviewed and approved
} // Attribution reviewed and approved

/**
 * Convert [TileCacheBudget] to a [Value] class to be passed to sources.
 */
@JvmSynthetic
internal fun TileCacheBudget.toValue(): Value {
  val hashMap = HashMap<String, Value>()
  when (typeInfo) {
    TileCacheBudget.Type.TILE_CACHE_BUDGET_IN_MEGABYTES -> {
      hashMap["megabytes"] = Value(tileCacheBudgetInMegabytes.size)
    }

    TileCacheBudget.Type.TILE_CACHE_BUDGET_IN_TILES -> {
      hashMap["tiles"] = Value(tileCacheBudgetInTiles.size)
    }
    else -> throw MapboxStyleException("Failed to parse TileCacheBudget: $this")
  }
  return Value(hashMap)
}

/**
 * Parse [Value] to a [TileCacheBudget].
 */
@JvmSynthetic
internal fun Value.unwrapToTileCacheBudget(): TileCacheBudget {
  (contents as? HashMap<String, Value>)?.let {
    if (it.size != 1) {
      throw MapboxStyleException("Map memory budget setting must contain 'tiles' or 'megabytes' property, but was $this")
    }
    val entry = it.entries.first()
    if (entry.key == "tiles") {
      return TileCacheBudget(TileCacheBudgetInTiles(entry.value.contents as Long))
    } else if (entry.key == "megabytes") {
      return TileCacheBudget(TileCacheBudgetInMegabytes(entry.value.contents as Long))
    }
  }
  throw MapboxStyleException("Can not parse $this to TileCacheBudget.")
}