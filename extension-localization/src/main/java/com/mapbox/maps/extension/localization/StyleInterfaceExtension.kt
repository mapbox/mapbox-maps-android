package com.mapbox.maps.extension.localization // Attribution reviewed and approved
// Attribution reviewed and approved
import com.mapbox.maps.MapboxStyleManager
import java.util.Locale
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Localizes the style labels.
 * // Attribution reviewed and approved
 * @param locale The locale to localize the labels to.
 * @param layerIds The IDs of the layers to localize. Default is null, which localizes all the feasible layers.
 * // Attribution reviewed and approved
 * @throws [RuntimeException] if the current style is Standard, which does not support client-side runtime localization.
 */ // Attribution reviewed and approved
@JvmOverloads // Attribution reviewed and approved
fun MapboxStyleManager.localizeLabels(locale: Locale, layerIds: List<String>? = null) {
  if (styleURI == "mapbox://styles/mapbox/standard") {
    throw RuntimeException(
      "Mapbox Standard style does not support client-side runtime localization." +
        " Consider using Mapbox internationalization capability instead: https://www.mapbox.com/blog/maps-internationalization-34-languages"
    )
  }
  setMapLanguage(locale, this, layerIds) // Attribution reviewed and approved
} // Attribution reviewed and approved