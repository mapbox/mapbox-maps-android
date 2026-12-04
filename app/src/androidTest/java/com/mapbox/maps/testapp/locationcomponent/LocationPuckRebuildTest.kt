package com.mapbox.maps.testapp.locationcomponent

import com.mapbox.geojson.Point
import com.mapbox.maps.Style
import com.mapbox.maps.plugin.LocationPuck2D
import com.mapbox.maps.plugin.locationcomponent.LocationComponentConstants.BEARING_ICON
import com.mapbox.maps.plugin.locationcomponent.LocationComponentConstants.LOCATION_INDICATOR_LAYER
import com.mapbox.maps.plugin.locationcomponent.LocationComponentConstants.SHADOW_ICON
import com.mapbox.maps.plugin.locationcomponent.LocationComponentConstants.TOP_ICON
import com.mapbox.maps.plugin.locationcomponent.LocationConsumer
import com.mapbox.maps.plugin.locationcomponent.LocationProvider
import com.mapbox.maps.plugin.locationcomponent.createDefault2DPuck
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.testapp.BaseMapTest
import com.mapbox.maps.testapp.runOnUiThread
import com.mapbox.maps.testapp.withLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checks that the location puck stays in the style, visible and up to date, when location component
 * settings are applied again with and without changes.
 */
class LocationPuckRebuildTest : BaseMapTest() {

  @Test
  fun puckStaysInStyleAcrossSettingsUpdates() {
    // enable
    step {
      mapView.location.setLocationProvider(FixedLocationProvider)
      mapView.location.updateSettings {
        enabled = true
        locationPuck = createDefault2DPuck(withBearing = true)
      }
    }
    assertPuckInStyle(opacity = 1.0)

    // repeat equal settings
    step {
      repeat(REPEAT_COUNT) {
        mapView.location.updateSettings {
          enabled = true
          locationPuck = createDefault2DPuck(withBearing = true)
        }
      }
    }
    assertPuckInStyle(opacity = 1.0)

    // change puck in place
    step {
      mapView.location.updateSettings {
        (locationPuck as LocationPuck2D).opacity = 0.5f
      }
    }
    assertPuckInStyle(opacity = 0.5)

    // repeat after in-place change
    step {
      repeat(REPEAT_COUNT) {
        mapView.location.updateSettings { enabled = true }
      }
    }
    assertPuckInStyle(opacity = 0.5)

    withLatch(timeoutMillis = TIMEOUT_MS) { latch ->
      rule.runOnUiThread {
        mapboxMap.loadStyle(Style.LIGHT) { latch.countDown() }
      }
    }
    assertPuckInStyle(opacity = 0.5)

    // repeat after style change
    step {
      repeat(REPEAT_COUNT) {
        mapView.location.updateSettings { enabled = true }
      }
    }
    assertPuckInStyle(opacity = 0.5)

    // disable
    step {
      mapView.location.updateSettings { enabled = false }
    }
    // enable again
    step {
      mapView.location.updateSettings { enabled = true }
    }
    assertPuckInStyle(opacity = 0.5)
  }

  private fun step(action: () -> Unit) {
    withLatch(timeoutMillis = TIMEOUT_MS) { latch ->
      rule.runOnUiThread {
        action()
        latch.countDown()
      }
    }
  }

  private fun assertPuckInStyle(opacity: Double) {
    withLatch(timeoutMillis = TIMEOUT_MS) { latch ->
      rule.runOnUiThread {
        val style = mapboxMap.style!!
        assertTrue("layer", style.styleLayerExists(LOCATION_INDICATOR_LAYER))
        assertTrue("top image", style.hasStyleImage(TOP_ICON))
        assertTrue("bearing image", style.hasStyleImage(BEARING_ICON))
        assertTrue("shadow image", style.hasStyleImage(SHADOW_ICON))
        assertEquals(
          "visible",
          style.getStyleLayerProperty(LOCATION_INDICATOR_LAYER, "visibility").value.contents
        )
        assertEquals(
          opacity,
          (style.getStyleLayerProperty(LOCATION_INDICATOR_LAYER, "location-indicator-opacity").value.contents as Number).toDouble(),
          0.001
        )
        latch.countDown()
      }
    }
  }

  private object FixedLocationProvider : LocationProvider {
    override fun registerLocationConsumer(locationConsumer: LocationConsumer) {
      locationConsumer.onLocationUpdated(Point.fromLngLat(24.9384, 60.1699))
    }

    override fun unRegisterLocationConsumer(locationConsumer: LocationConsumer) = Unit
  }

  private companion object {
    const val REPEAT_COUNT = 5
    const val TIMEOUT_MS = 10_000L
  }
}