package com.mapbox.maps.extension.localization

import com.mapbox.maps.MapboxStyleManager
import java.util.Locale

/**
 * Localizes the style labels.
 *
 * @param locale The locale to localize the labels to.
 * @param layerIds The IDs of the layers to localize. Default is null, which localizes all the feasible layers.
 *
 * @throws [RuntimeException] if the current style is Standard, which does not support client-side runtime localization.
 */
@JvmOverloads
fun MapboxStyleManager.localizeLabels(locale: Locale, layerIds: List<String>? = null) {
  if (styleURI == "mapbox://styles/mapbox/standard") {
    throw RuntimeException(
      "Mapbox Standard style does not support client-side runtime localization." +
        " Consider using Mapbox internationalization capability instead: https://www.mapbox.com/blog/maps-internationalization-34-languages"
    )
  }
  setMapLanguage(locale, this, layerIds)
}