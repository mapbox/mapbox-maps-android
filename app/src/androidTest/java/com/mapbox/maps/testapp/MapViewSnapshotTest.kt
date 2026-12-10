package com.mapbox.maps.testapp

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Takes snapshots of a static scene made of four coloured quadrants, so the expected pixels are
 * literals. Runs on whichever render backend the test app was built with.
 */
@LargeTest
class MapViewSnapshotTest : BaseMapTest() {

  override fun loadMap() {
    withLatch(timeoutMillis = 20000) { idle ->
      rule.runOnUiThread {
        mapboxMap = mapView.mapboxMap
        mapboxMap.setCamera(CameraOptions.Builder().center(Point.fromLngLat(0.0, 0.0)).zoom(4.0).build())
        mapboxMap.loadStyle(QUADRANTS_STYLE) { style ->
          this@MapViewSnapshotTest.style = style
          mapboxMap.subscribeMapIdle { idle.countDown() }
        }
      }
    }
  }

  @Test
  fun syncSnapshotShowsTheScene() {
    assertQuadrants(takeSyncSnapshot())
  }

  @Test
  fun secondSyncSnapshotShowsTheScene() {
    takeSyncSnapshot()
    assertQuadrants(takeSyncSnapshot())
  }

  @Test
  fun listenerSnapshotShowsTheScene() {
    val latch = CountDownLatch(1)
    var result: Bitmap? = null
    mapView.snapshot {
      result = it
      latch.countDown()
    }
    assertEquals("snapshot listener was not called", true, latch.await(5, TimeUnit.SECONDS))
    assertQuadrants(result)
  }

  @Test
  fun backToBackListenerSnapshotsAllShowTheScene() {
    val count = 3
    val latch = CountDownLatch(count)
    val results = arrayOfNulls<Bitmap>(count)
    repeat(count) { index ->
      mapView.snapshot {
        results[index] = it
        latch.countDown()
      }
    }
    assertEquals("snapshot listeners were not all called", true, latch.await(10, TimeUnit.SECONDS))
    results.forEachIndexed { index, bitmap ->
      assertNotNull("snapshot $index is null", bitmap)
      assertQuadrants(bitmap)
    }
  }

  @Test
  fun snapshotMatchesTheScreen() {
    val snapshot = takeSyncSnapshot()
    assertNotNull("snapshot is null", snapshot)
    snapshot!!
    val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
    assertNotNull("screenshot is null", screenshot)
    val screen = screenshot.copy(Bitmap.Config.ARGB_8888, false)

    val origin = IntArray(2)
    mapView.getLocationOnScreen(origin)
    // Ornaments (scale bar, logo) and device overlays at the screen edges are not part of a snapshot, so only the
    // middle of the map is compared.
    val top = snapshot.height / 5
    val bottom = snapshot.height * 4 / 5
    val left = snapshot.width / 10
    val right = snapshot.width * 9 / 10
    var mismatches = 0
    var maxDifference = 0
    var first: String? = null
    for (y in top until bottom) {
      for (x in left until right) {
        val expected = screen.getPixel(origin[0] + x, origin[1] + y)
        val actual = snapshot.getPixel(x, y)
        val difference = maxOf(
          abs(Color.red(expected) - Color.red(actual)),
          abs(Color.green(expected) - Color.green(actual)),
          abs(Color.blue(expected) - Color.blue(actual)),
        )
        maxDifference = maxOf(maxDifference, difference)
        if (difference > COLOR_TOLERANCE) {
          mismatches++
          if (first == null) {
            first = "($x,$y) screen=#${Integer.toHexString(expected)} snapshot=#${Integer.toHexString(actual)}"
          }
        }
      }
    }
    assertEquals(
      "$mismatches of ${(bottom - top) * (right - left)} compared pixels differ by more than $COLOR_TOLERANCE " +
        "(largest difference $maxDifference), first at $first",
      0,
      mismatches
    )
  }

  private fun takeSyncSnapshot(): Bitmap? {
    var result: Bitmap? = null
    val thread = Thread { result = mapView.snapshot() }
    thread.start()
    thread.join(5000)
    return result
  }

  private fun assertQuadrants(bitmap: Bitmap?) {
    assertNotNull("snapshot is null", bitmap)
    bitmap!!
    assertEquals("width", mapView.width, bitmap.width)
    assertEquals("height", mapView.height, bitmap.height)
    val w = bitmap.width
    val h = bitmap.height
    // Expected colors come from the style below, not from the code under test
    assertEquals("top left", Color.RED, bitmap.getPixel(w / 4, h / 4))
    assertEquals("top right", Color.GREEN, bitmap.getPixel(3 * w / 4, h / 4))
    assertEquals("bottom left", Color.BLUE, bitmap.getPixel(w / 4, 3 * h / 4))
    assertEquals("bottom right", Color.WHITE, bitmap.getPixel(3 * w / 4, 3 * h / 4))
  }

  private companion object {
    // A screenshot is taken after the display's color management (wide gamut, vendor color modes), which shifts
    // saturated colors by a few levels; a snapshot holds the rendered pixels. Swapped channels, flips and offsets
    // differ by far more.
    const val COLOR_TOLERANCE = 16

    private fun quadrant(color: String, west: Int, south: Int, east: Int, north: Int) =
      """{"type":"Feature","properties":{"color":"$color"},"geometry":{"type":"Polygon",
        |"coordinates":[[[$west,$south],[$east,$south],[$east,$north],[$west,$north],[$west,$south]]]}}"""
        .trimMargin()

    val QUADRANTS_STYLE = """
      {
        "version": 8,
        "sources": {
          "quadrants": {
            "type": "geojson",
            "data": {"type":"FeatureCollection","features":[
              ${quadrant("#ff0000", -80, 0, 0, 80)},
              ${quadrant("#00ff00", 0, 0, 80, 80)},
              ${quadrant("#0000ff", -80, -80, 0, 0)},
              ${quadrant("#ffffff", 0, -80, 80, 0)}
            ]}
          }
        },
        "layers": [
          {"id": "bg", "type": "background", "paint": {"background-color": "#202020"}},
          {"id": "fill", "type": "fill", "source": "quadrants",
           "paint": {"fill-color": ["get", "color"], "fill-antialias": false}}
        ]
      }
    """.trimIndent()
  }
}