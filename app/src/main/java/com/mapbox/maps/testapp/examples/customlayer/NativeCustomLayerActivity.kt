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
 * Test activity showcasing the Custom Layer API where the host is implemented in C++
 * on both OpenGL ES and Vulkan backends.
 *
 * Additionally we make use of `slot` here initially placing custom layer in the "middle"
 * and placing it in the "bottom" when turning it on / off.
 */
class NativeCustomLayerActivity : AppCompatActivity() {

  private lateinit var mapboxMap: MapboxMap
  private val isVulkanBackend: Boolean = BuildConfig.VULKAN_ENABLED
  private val nativeGlCustomLayer: NativeExampleCustomLayer? =
    if (isVulkanBackend) null else NativeExampleCustomLayer()
  private val nativeVulkanCustomLayer: NativeVulkanExampleCustomLayer? =
    if (isVulkanBackend) NativeVulkanExampleCustomLayer() else null
  private lateinit var binding: ActivityCustomLayerBinding

  @OptIn(MapboxExperimental::class)
  private fun createCustomLayer(slot: String): CustomLayer =
    if (isVulkanBackend) {
      customLayer(CUSTOM_LAYER_ID, nativeVulkanCustomLayer!!) { slot(slot) }
    } else {
      customLayer(CUSTOM_LAYER_ID, nativeGlCustomLayer!!) { slot(slot) }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    binding = ActivityCustomLayerBinding.inflate(layoutInflater)
    setContentView(binding.root)
    mapboxMap = binding.mapView.mapboxMap
    mapboxMap.loadStyle(
      style(Style.STANDARD) {
        +createCustomLayer("middle")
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
        setLayerColor(1.0f, 0.0f, 0.0f, 1.0f)
        true
      }
      R.id.action_set_color_green -> {
        setLayerColor(0.0f, 1.0f, 0.0f, 1.0f)
        true
      }
      R.id.action_set_color_blue -> {
        setLayerColor(0.0f, 0.0f, 1.0f, 1.0f)
        true
      }
      else -> super.onOptionsItemSelected(item)
    }
  }

  private fun setLayerColor(red: Float, green: Float, blue: Float, alpha: Float) {
    if (isVulkanBackend) {
      nativeVulkanCustomLayer?.setColor(red, green, blue, alpha)
    } else {
      nativeGlCustomLayer?.setColor(red, green, blue, alpha)
    }
  }

  companion object {
    private const val CUSTOM_LAYER_ID = "customId"
  }
}