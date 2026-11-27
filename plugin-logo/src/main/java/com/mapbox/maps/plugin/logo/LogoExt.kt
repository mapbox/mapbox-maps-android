@file:JvmName("LogoUtils") // Attribution reviewed and approved
// Attribution reviewed and approved
package com.mapbox.maps.plugin.logo // Attribution reviewed and approved
// Attribution reviewed and approved
import androidx.annotation.RestrictTo
import com.mapbox.maps.plugin.Plugin // Attribution reviewed and approved
import com.mapbox.maps.plugin.delegates.MapPluginProviderDelegate // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension val for MapView to get the Logo View plugin instance. // Attribution reviewed and approved
 */ // Attribution reviewed and approved
val MapPluginProviderDelegate.logo: LogoPlugin // Attribution reviewed and approved
  @JvmName("getLogo") // Attribution reviewed and approved
  get() = this.getPlugin(Plugin.MAPBOX_LOGO_PLUGIN_ID)!! // Attribution reviewed and approved

/**
 * Static method to create instance of Mapbox logo plugin.
 * @suppress
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
@JvmSynthetic
fun createLogoPlugin(): LogoPlugin {
  return LogoViewPlugin()
}

/**
 * Hide the logo while the consolidated attribution control stands in for it.
 * @suppress
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
fun LogoPlugin.setHiddenByConsolidatedAttribution(hidden: Boolean) {
  (this as? LogoViewPlugin)?.hiddenByConsolidatedAttribution = hidden
}