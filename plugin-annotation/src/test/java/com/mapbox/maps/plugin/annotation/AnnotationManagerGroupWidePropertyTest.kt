package com.mapbox.maps.plugin.annotation

import android.graphics.Color
import com.mapbox.bindgen.ExpectedFactory
import com.mapbox.common.Cancelable
import com.mapbox.geojson.Point
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.extension.style.layers.addPersistentLayer
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.getSource
import com.mapbox.maps.logE
import com.mapbox.maps.logW
import com.mapbox.maps.plugin.annotation.generated.CircleAnnotationManager
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import com.mapbox.maps.plugin.delegates.MapInteractionDelegate
import com.mapbox.maps.plugin.gestures.GesturesPlugin
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Verifies that group-wide layer properties reach every cluster layer a clustered annotation
 * manager owns, while per-annotation properties stay on the annotation and drag layers.
 *
 * Without this, setting `minZoom`, `maxZoom` or `slot` on a clustered manager changed only the
 * annotation layer and the drag layer, so the cluster bubbles and their count labels stayed
 * visible outside the configured zoom range and stayed in the previous slot.
 */
@OptIn(MapboxExperimental::class)
@RunWith(RobolectricTestRunner::class)
class AnnotationManagerGroupWidePropertyTest {
  private val delegateProvider: MapDelegateProvider = mockk()
  private val style: MapboxStyleManager = mockk()
  private val mapCameraManagerDelegate: MapCameraManagerDelegate = mockk()
  private val mapInteractionDelegate: MapInteractionDelegate = mockk()
  private val gesturesPlugin: GesturesPlugin = mockk()

  /** Every (layerId, propertyName) pair written through the style manager. */
  private val layerPropertyWrites = mutableListOf<Pair<String, String>>()

  private lateinit var manager: CircleAnnotationManager

  @Before
  fun setUp() {
    mockkStatic("com.mapbox.maps.extension.style.layers.LayerUtils")
    mockkStatic("com.mapbox.maps.extension.style.sources.SourceUtils")
    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logE(any(), any()) } just Runs
    every { logW(any(), any()) } just Runs
    every { delegateProvider.mapStyleManagerDelegate } returns style
    every { style.addSource(any()) } just Runs
    every { style.getSource(any()) } returns null
    every { style.addPersistentStyleLayer(any(), any()) } returns ExpectedFactory.createNone()
    every { style.addPersistentLayer(any(), any()) } just Runs
    every { style.styleSourceExists(any()) } returns false
    every { style.styleLayerExists(any()) } returns false
    every { style.removeStyleLayer(any()) } returns mockk()
    every { style.removeStyleSource(any()) } returns mockk()
    every { style.pixelRatio } returns 1.0f
    every { style.setStyleLayerProperty(any(), any(), any()) } answers {
      layerPropertyWrites.add(firstArg<String>() to secondArg<String>())
      mockk()
    }
    every { delegateProvider.mapPluginProviderDelegate.getPlugin<GesturesPlugin>(any()) } returns gesturesPlugin
    every { delegateProvider.mapCameraManagerDelegate } returns mapCameraManagerDelegate
    every { delegateProvider.mapInteractionDelegate } returns mapInteractionDelegate
    every { delegateProvider.mapFeatureQueryDelegate } returns mockk()
    every { mapInteractionDelegate.addInteraction(any()) } returns Cancelable { }
    every { gesturesPlugin.getGesturesManager().moveGestureDetector } returns mockk()
    every { mapCameraManagerDelegate.coordinateForPixel(any()) } returns Point.fromLngLat(0.0, 0.0)
    every { mapCameraManagerDelegate.pixelForCoordinate(any()) } returns ScreenCoordinate(1.0, 1.0)

    // A clustered manager with three color levels, so it creates three cluster circle layers
    // and one cluster text layer.
    manager = CircleAnnotationManager(
      delegateProvider,
      AnnotationConfig(
        annotationSourceOptions = AnnotationSourceOptions(
          clusterOptions = ClusterOptions(
            colorLevels = listOf(
              Pair(100, Color.RED),
              Pair(50, Color.BLUE),
              Pair(0, Color.GREEN)
            )
          )
        )
      )
    )
    layerPropertyWrites.clear()
  }

  @After
  fun cleanUp() {
    unmockkAll()
  }

  private fun clusterLayerWrites(propertyName: String) =
    layerPropertyWrites.filter { (layerId, property) ->
      property == propertyName && layerId.contains("cluster")
    }.map { it.first }

  private fun nonClusterLayerWrites(propertyName: String) =
    layerPropertyWrites.filter { (layerId, property) ->
      property == propertyName && !layerId.contains("cluster")
    }.map { it.first }

  /**
   * Checks that [propertyName] was written exactly once to each of the four cluster layers:
   * the circle layers for color levels 0, 1 and 2, and the text layer.
   */
  private fun assertWrittenToEveryClusterLayer(propertyName: String) {
    val clusterWrites = clusterLayerWrites(propertyName)
    assertEquals(
      "$propertyName should be written once to each of the 4 cluster layers, got $layerPropertyWrites",
      4,
      clusterWrites.size
    )
    listOf(
      "cluster-circle-layer-0-",
      "cluster-circle-layer-1-",
      "cluster-circle-layer-2-",
      "cluster-text-layer-"
    ).forEach { expectedLayer ->
      assertTrue(
        "$propertyName should reach the layer matching '$expectedLayer', got $layerPropertyWrites",
        clusterWrites.any { it.contains(expectedLayer) }
      )
    }
  }

  @Test
  fun `minZoom is applied to the cluster layers`() {
    manager.minZoom = 12.0

    assertWrittenToEveryClusterLayer("minzoom")
    // The annotation layer and the drag layer are still written, as before.
    assertEquals(2, nonClusterLayerWrites("minzoom").size)
  }

  @Test
  fun `maxZoom is applied to the cluster layers`() {
    manager.maxZoom = 16.0

    assertWrittenToEveryClusterLayer("maxzoom")
    assertEquals(2, nonClusterLayerWrites("maxzoom").size)
  }

  @Test
  fun `slot is applied to the cluster layers`() {
    manager.slot = "middle"

    assertWrittenToEveryClusterLayer("slot")
    assertEquals(2, nonClusterLayerWrites("slot").size)
  }

  @Test
  fun `per-annotation properties are not applied to the cluster layers`() {
    manager.circleEmissiveStrength = 0.5

    assertTrue(
      "circle-emissive-strength must not reach the cluster layers, got $layerPropertyWrites",
      clusterLayerWrites("circle-emissive-strength").isEmpty()
    )
    assertEquals(2, nonClusterLayerWrites("circle-emissive-strength").size)
  }
}