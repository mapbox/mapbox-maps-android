package com.mapbox.maps.compose.testapp.examples.lab

import android.graphics.Bitmap
import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.FloatingActionButton
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.Size
import com.mapbox.maps.SnapshotException
import com.mapbox.maps.SnapshotOverlay
import com.mapbox.maps.Style
import com.mapbox.maps.compose.testapp.ExampleScaffold
import com.mapbox.maps.compose.testapp.examples.utils.CityLocations
import com.mapbox.maps.compose.testapp.ui.theme.MapboxMapComposeTheme
import com.mapbox.maps.coroutine.awaitSnapshot
import com.mapbox.maps.dsl.cameraOptions
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.maps.extension.compose.animation.viewport.rememberMapViewportState
import com.mapbox.maps.extension.compose.rememberMapState
import com.mapbox.maps.extension.compose.snapshotter.rememberSnapshotter
import com.mapbox.maps.extension.compose.style.MapStyle
import kotlinx.coroutines.launch

/**
 * Example showcasing the Compose snapshot APIs:
 *
 * - Standalone off-screen snapshot through [rememberSnapshotter], without any map
 *   composable involved, including custom drawing on the snapshot canvas through the
 *   overlay callback.
 * - Live map snapshot of the currently rendered [MapboxMap] through `MapState.snapshot()`.
 */
@OptIn(MapboxExperimental::class)
public class SnapshotterActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContent {
      MapboxMapComposeTheme {
        SnapshotterExample()
      }
    }
  }

  @Composable
  private fun SnapshotterExample() {
    // Standalone off-screen snapshot: no MapView / MapboxMap composable needed. It uses its
    // own style, camera and size, fully independent from the live map below: satellite
    // imagery with a tilted and rotated camera, while the live map shows a flat Standard
    // style view of the same city.
    val snapshotter = rememberSnapshotter(
      size = Size(SNAPSHOT_SIZE_PX, SNAPSHOT_SIZE_PX),
    ) {
      setStyleUri(Style.SATELLITE_STREETS)
      setCamera(
        cameraOptions {
          center(CityLocations.HELSINKI)
          zoom(SNAPSHOT_ZOOM)
          bearing(SNAPSHOT_BEARING)
          pitch(SNAPSHOT_PITCH)
        }
      )
    }
    var standaloneBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var standaloneError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(snapshotter) {
      try {
        standaloneBitmap = snapshotter.awaitSnapshot { overlay ->
          drawOverlay(overlay)
        }
      } catch (e: SnapshotException) {
        standaloneError = e.message
      }
    }

    // Live map snapshot of the map rendered below.
    val mapState = rememberMapState()
    var liveBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var liveError by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()

    ExampleScaffold(
      floatingActionButton = {
        FloatingActionButton(
          onClick = {
            coroutineScope.launch {
              try {
                liveBitmap = mapState.snapshot()
                liveError = null
              } catch (e: SnapshotException) {
                liveError = e.message
              }
            }
          }
        ) {
          Text(modifier = Modifier.padding(10.dp), text = "Snapshot live map")
        }
      }
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        MapboxMap(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          mapViewportState = rememberMapViewportState {
            setCameraOptions {
              center(CityLocations.HELSINKI)
              zoom(ZOOM)
            }
          },
          style = {
            MapStyle(style = Style.STANDARD)
          },
          mapState = mapState,
        )
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .height(PREVIEW_HEIGHT.dp)
        ) {
          SnapshotPreview(
            title = "Standalone snapshotter",
            bitmap = standaloneBitmap,
            error = standaloneError,
            modifier = Modifier.weight(1f),
          )
          SnapshotPreview(
            title = "Live map snapshot",
            bitmap = liveBitmap,
            error = liveError,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }

  @Composable
  private fun SnapshotPreview(
    title: String,
    bitmap: Bitmap?,
    error: String?,
    modifier: Modifier = Modifier,
  ) {
    Column(
      modifier = modifier.padding(8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(text = title)
      when {
        bitmap != null -> Image(
          bitmap = bitmap.asImageBitmap(),
          contentDescription = title,
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .padding(top = 4.dp),
        )

        error != null -> Text(
          text = "Snapshot failed: $error",
          textAlign = TextAlign.Center,
          modifier = Modifier.padding(top = 4.dp),
        )

        else -> Text(
          text = "Waiting for snapshot…",
          textAlign = TextAlign.Center,
          modifier = Modifier.padding(top = 4.dp),
        )
      }
    }
  }

  /**
   * Draw custom content over the snapshot: a marker circle at the camera center and
   * a watermark in the bottom-left corner.
   */
  private fun drawOverlay(overlay: SnapshotOverlay) {
    val center = overlay.screenCoordinate(CityLocations.HELSINKI)
    overlay.canvas.drawCircle(
      center.x.toFloat(),
      center.y.toFloat(),
      MARKER_RADIUS,
      Paint().apply {
        color = android.graphics.Color.RED
        style = Paint.Style.STROKE
        strokeWidth = MARKER_STROKE_WIDTH
        isAntiAlias = true
      }
    )
    overlay.canvas.drawText(
      "Compose Snapshotter",
      WATERMARK_MARGIN,
      overlay.canvas.height - WATERMARK_MARGIN,
      Paint().apply {
        color = android.graphics.Color.RED
        textSize = WATERMARK_TEXT_SIZE
        isAntiAlias = true
      }
    )
  }

  private companion object {
    const val ZOOM = 12.0
    const val SNAPSHOT_ZOOM = 14.5
    const val SNAPSHOT_BEARING = 60.0
    const val SNAPSHOT_PITCH = 45.0
    const val SNAPSHOT_SIZE_PX = 512f
    const val PREVIEW_HEIGHT = 220
    const val MARKER_RADIUS = 40f
    const val MARKER_STROKE_WIDTH = 6f
    const val WATERMARK_MARGIN = 16f
    const val WATERMARK_TEXT_SIZE = 36f
  }
}