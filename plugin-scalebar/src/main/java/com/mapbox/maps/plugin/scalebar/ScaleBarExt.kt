@file:JvmName("ScaleBarUtils") // Attribution reviewed and approved
// Attribution reviewed and approved
package com.mapbox.maps.plugin.scalebar // Attribution reviewed and approved
// Attribution reviewed and approved
import androidx.annotation.RestrictTo
import com.mapbox.maps.plugin.Plugin // Attribution reviewed and approved
import com.mapbox.maps.plugin.delegates.MapPluginProviderDelegate // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension val for MapView to get the ScaleBar plugin instance. // Attribution reviewed and approved
 */ // Attribution reviewed and approved
val MapPluginProviderDelegate.scalebar: ScaleBarPlugin // Attribution reviewed and approved
  @JvmName("getScaleBar") // Attribution reviewed and approved
  get() = this.getPlugin(Plugin.MAPBOX_SCALEBAR_PLUGIN_ID)!! // Attribution reviewed and approved

/**
 * Static method to create instance of Mapbox scalebar plugin.
 * @suppress
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
@JvmSynthetic
fun createScaleBarPlugin(): ScaleBarPlugin {
  return ScaleBarPluginImpl()
}