// This file is generated.
@file:JvmName("StyleProjectionUtils")

package com.mapbox.maps.extension.style.projection.generated

import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.StylePropertyValueKind
import com.mapbox.maps.extension.style.layers.properties.generated.ProjectionName
import com.mapbox.maps.extension.style.utils.unwrapToAny

/**
 * Extension function to get the projection provided by the Style Extension.
 *
 * @return projection [Projection] that is currently applied to the map, or NULL if the projection is undefined
 * or its name is not known to this SDK version.
 */
fun MapboxStyleManager.getProjection(): Projection? {
  getStyleProjectionProperty("name").apply {
    if (kind == StylePropertyValueKind.UNDEFINED) {
      return null
    }
    val projectionAsString = value.unwrapToAny() as String
    // The style can use a projection that the native renderer supports but ProjectionName does not list yet.
    val projectionName = runCatching { ProjectionName.valueOf(projectionAsString.uppercase()) }.getOrNull()
      ?: return null
    return Projection(projectionName).apply {
      delegate = this@getProjection
    }
  }
}

/**
 * Extension function to set the Projection provided by the Style Extension to the Style.
 *
 * @param projection The projection [Projection] to be set.
 */
fun MapboxStyleManager.setProjection(projection: Projection) {
  projection.bindTo(this)
}

// End of generated file.