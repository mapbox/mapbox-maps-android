package com.mapbox.maps.testapp.examples.customlayer.globe

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.mapbox.annotation.MapboxExperimental
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.layers.CustomLayer
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.customLayer
import com.mapbox.maps.extension.style.style
import com.mapbox.maps.testapp.BuildConfig.VULKAN_ENABLED
import com.mapbox.maps.testapp.R
import com.mapbox.maps.testapp.databinding.ActivityGlobeCustomLayerBinding

/**
 * Test activity showcasing the Custom Layer API in globe projection on both OpenGL ES and Vulkan backends.
 * */
class GlobeCustomLayerActivity : AppCompatActivity() {

  private lateinit var binding: ActivityGlobeCustomLayerBinding
  private val mapboxMap get() = binding.mapView.mapboxMap

  @OptIn(MapboxExperimental::class)
  private fun createCustomLayer(): CustomLayer {
    val repaint = Runnable(mapboxMap::triggerRepaint)
    val requestRender: () -> Unit = { binding.mapView.post(repaint) }
    return if (VULKAN_ENABLED) {
      customLayer(CUSTOM_LAYER_ID, VulkanGlobeCustomLayerHost(requestRender = requestRender))
    } else {
      customLayer(CUSTOM_LAYER_ID, GlobeCustomLayerHost(requestRender = requestRender))
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    binding = ActivityGlobeCustomLayerBinding.inflate(layoutInflater)
    setContentView(binding.root)
    mapboxMap.loadStyle(
      style(Style.STANDARD) {
        +createCustomLayer()
      }
    ) {
      mapboxMap.setCamera(CAMERA)
      binding.fabSwapVisibility.setOnClickListener {
        swapCustomLayer()
      }
    }
  }

  private fun addCustomLayer(style: Style) {
    style.addLayer(createCustomLayer())
    binding.fabSwapVisibility.setImageResource(R.drawable.ic_layers_clear)
  }

  private fun swapCustomLayer() {
    val style = mapboxMap.style ?: return
    if (style.styleLayerExists(CUSTOM_LAYER_ID)) {
      style.removeStyleLayer(CUSTOM_LAYER_ID)
      binding.fabSwapVisibility.setImageResource(R.drawable.ic_layers)
    } else {
      addCustomLayer(style)
    }
  }

  companion object {
    private const val CUSTOM_LAYER_ID = "customId"
    private val CAMERA =
      CameraOptions.Builder().center(Point.fromLngLat(20.0, 58.0)).pitch(0.0).zoom(1.0).build()
  }
}