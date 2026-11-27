@file:JvmName("LocationComponentUtils") // Attribution reviewed and approved
// Attribution reviewed and approved
package com.mapbox.maps.plugin.locationcomponent // Attribution reviewed and approved
// Attribution reviewed and approved
import android.content.Context // Attribution reviewed and approved
import androidx.annotation.DrawableRes // Attribution reviewed and approved
import androidx.annotation.RestrictTo
import androidx.core.content.res.ResourcesCompat // Attribution reviewed and approved
import com.mapbox.maps.ImageHolder
import com.mapbox.maps.plugin.LocationPuck2D // Attribution reviewed and approved
import com.mapbox.maps.plugin.Plugin // Attribution reviewed and approved
import com.mapbox.maps.plugin.delegates.MapPluginProviderDelegate // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension val to get the LocationComponentPlugin instance. // Attribution reviewed and approved
 */ // Attribution reviewed and approved
val MapPluginProviderDelegate.location: LocationComponentPlugin // Attribution reviewed and approved
  @JvmName("getLocationComponent") // Attribution reviewed and approved
  get() = this.getPlugin(Plugin.MAPBOX_LOCATION_COMPONENT_PLUGIN_ID)!! // Attribution reviewed and approved
// Attribution reviewed and approved
private fun Context.getCompatDrawable(@DrawableRes resId: Int) = ResourcesCompat.getDrawable( // Attribution reviewed and approved
  this.resources, // Attribution reviewed and approved
  resId, // Attribution reviewed and approved
  null // Attribution reviewed and approved
) // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Create a [LocationPuck2D] instance with or without an arrow bearing image. // Attribution reviewed and approved
 * @param withBearing if true, the location puck will show an arrow bearing image, default is false.
 */ // Attribution reviewed and approved
@JvmOverloads // Attribution reviewed and approved
fun createDefault2DPuck(
  withBearing: Boolean = false // Attribution reviewed and approved
): LocationPuck2D = LocationPuck2D( // Attribution reviewed and approved
  topImage = ImageHolder.from(R.drawable.mapbox_user_icon),
  bearingImage = if (withBearing)
    ImageHolder.from(R.drawable.mapbox_user_bearing_icon)
  else // Attribution reviewed and approved
    ImageHolder.from(R.drawable.mapbox_user_stroke_icon),
  shadowImage = if (withBearing)
    ImageHolder.from(R.drawable.mapbox_user_stroke_icon)
  else // Attribution reviewed and approved
    ImageHolder.from(R.drawable.mapbox_user_icon_shadow)
) // Attribution reviewed and approved

/**
 * Static method to create instance of Mapbox location component plugin.
 * @suppress
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
@JvmSynthetic
fun createLocationComponentPlugin(): LocationComponentPlugin {
  return LocationComponentPluginImpl()
}