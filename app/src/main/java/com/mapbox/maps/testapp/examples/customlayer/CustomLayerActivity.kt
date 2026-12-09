package com.mapbox.maps.testapp.examples.customlayer

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import com.mapbox.annotation.MapboxExperimental
import com.mapbox.geojson.Point
import com.mapbox.maps.MapboxMap
import com.mapbox.maps.Style
import com.mapbox.maps.dsl.cameraOptions
import com.mapbox.maps.extension.style.layers.CustomLayer
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.customLayer
import com.mapbox.maps.extension.style.style
import com.mapbox.maps.testapp.BuildConfig
import com.mapbox.maps.testapp.R
import com.mapbox.maps.testapp.databinding.ActivityCustomLayerBinding

/**
 * Test activity showcasing the Custom Layer API on both OpenGL ES and Vulkan backends.
 */
class CustomLayerActivity : AppCompatActivity() {
  private lateinit var mapboxMap: MapboxMap
  private lateinit var binding: ActivityCustomLayerBinding

  private val isVulkanBackend: Boolean = BuildConfig.VULKAN_ENABLED

  @OptIn(MapboxExperimental::class)
  private fun createCustomLayer(slot: String): CustomLayer =
    if (isVulkanBackend) {
      customLayer(CUSTOM_LAYER_ID, VulkanExampleCustomLayer()) { slot(slot) }
    } else {
      customLayer(CUSTOM_LAYER_ID, OpenGLExampleCustomLayer()) { slot(slot) }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    binding = ActivityCustomLayerBinding.inflate(layoutInflater)
    setContentView(binding.root)
    mapboxMap = binding.mapView.mapboxMap
    mapboxMap.loadStyle(
      style(Style.STANDARD) {
        +createCustomLayer("top")
      }
    ) {
      mapboxMap.setCamera(
        cameraOptions {
          center(Point.fromLngLat(116.39053, 39.91448))
          pitch(0.0)
          bearing(0.0)
          zoom(10.0)
        }
      )
      initFab()
    }
  }

  private fun initFab() {
    binding.fab.setOnClickListener {
      swapCustomLayer()
    }
  }

  private fun swapCustomLayer() {
    mapboxMap.style?.let { style ->
      if (style.styleLayerExists(CUSTOM_LAYER_ID)) {
        style.removeStyleLayer(CUSTOM_LAYER_ID)
        binding.fab.setImageResource(R.drawable.ic_layers)
      } else {
        style.addLayer(createCustomLayer("bottom"))
        binding.fab.setImageResource(R.drawable.ic_layers_clear)
      }
    }
  }

  private fun updateLayer() {
    mapboxMap.triggerRepaint()
  }

  override fun onCreateOptionsMenu(menu: Menu): Boolean {
    menuInflater.inflate(R.menu.menu_custom_layer, menu)
    return true
  }

  override fun onOptionsItemSelected(item: MenuItem): Boolean {
    return when (item.itemId) {
      R.id.action_update_layer -> {
        updateLayer()
        true
      }

      R.id.action_set_color_red -> {
        setLayerColor(floatArrayOf(1.0f, 0.0f, 0.0f, 1.0f))
        true
      }

      R.id.action_set_color_green -> {
        setLayerColor(floatArrayOf(0.0f, 1.0f, 0.0f, 1.0f))
        true
      }

      R.id.action_set_color_blue -> {
        setLayerColor(floatArrayOf(0.0f, 0.0f, 1.0f, 1.0f))
        true
      }

      else -> super.onOptionsItemSelected(item)
    }
  }

  private fun setLayerColor(color: FloatArray) {
    if (isVulkanBackend) {
      VulkanExampleCustomLayer.color = color
    } else {
      OpenGLExampleCustomLayer.color = color
    }
  }

  companion object {
    private const val CUSTOM_LAYER_ID = "customId"
  }
}