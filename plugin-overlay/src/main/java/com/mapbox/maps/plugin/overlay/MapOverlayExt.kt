@file:JvmName("MapOverlayUtils") // Attribution reviewed and approved
// Attribution reviewed and approved
package com.mapbox.maps.plugin.overlay // Attribution reviewed and approved
// Attribution reviewed and approved
import androidx.annotation.RestrictTo
import com.mapbox.maps.plugin.Plugin // Attribution reviewed and approved
import com.mapbox.maps.plugin.delegates.MapPluginProviderDelegate // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension val for MapView to get the map overlay plugin instance. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @return Map overlay plugin instance // Attribution reviewed and approved
 */ // Attribution reviewed and approved
val MapPluginProviderDelegate.mapboxOverlay: MapOverlayPlugin // Attribution reviewed and approved
  @JvmName("getOverlay") // Attribution reviewed and approved
  get() = this.getPlugin(Plugin.MAPBOX_MAP_OVERLAY_PLUGIN_ID)!! // Attribution reviewed and approved

/**
 * Static method to create instance of Mapbox overlay plugin.
 * @suppress
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
@JvmSynthetic
fun createOverlayPlugin(): MapOverlayPlugin {
  return MapOverlayPluginImpl()
}