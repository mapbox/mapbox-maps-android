package com.mapbox.maps.extension.compose.snapshotter

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.mapbox.maps.MapSnapshotOptions
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.Size
import com.mapbox.maps.SnapshotOverlayOptions
import com.mapbox.maps.Snapshotter

/**
 * Create and [remember] a [Snapshotter] to take standalone off-screen map snapshots, without
 * any map composable in the composition.
 *
 * Configure the returned [Snapshotter] with its own methods, for example
 * [Snapshotter.setStyleUri] and [Snapshotter.setCamera], and take a snapshot with the suspend
 * function `com.mapbox.maps.coroutine.awaitSnapshot`.
 *
 * In most cases only [init] is needed, and it can be passed as the trailing lambda:
 * ```
 * val snapshotter = rememberSnapshotter(Size(512f, 512f)) {
 *   setStyleUri(Style.STANDARD)
 * }
 * ```
 * When [options] is also used, pass it by name:
 * ```
 * val snapshotter = rememberSnapshotter(
 *   size = Size(512f, 512f),
 *   options = { scaleFactor(1.5f) },
 *   init = { setStyleUri(Style.STANDARD) },
 * )
 * ```
 *
 * The [Snapshotter] is destroyed automatically when this composable leaves the composition.
 * Do not use it after that. Note that it is not retained across configuration changes.
 *
 * The parameters are only used when the [Snapshotter] is first created: changes to [size],
 * [snapshotOverlayOptions] or [options] in later recompositions are ignored. Use the methods
 * of the returned [Snapshotter] to change it after creation, for example [Snapshotter.setSize].
 *
 * @param size the size of the resulting snapshot in platform pixels.
 * @param snapshotOverlayOptions options to toggle the Mapbox logo and attribution overlays.
 * @param options a block that configures the [MapSnapshotOptions] used to create the
 * [Snapshotter], for example [MapSnapshotOptions.Builder.scaleFactor] or
 * [MapSnapshotOptions.Builder.glyphsRasterizationOptions]. Before the block runs, the size is
 * set to [size] and the pixel ratio is set to the current display density. The block can change
 * both values.
 * @param init an initialisation block applied when the [Snapshotter] is first created,
 * typically used to set the style and the camera.
 */
@MapboxExperimental
@Composable
public fun rememberSnapshotter(
  size: Size,
  snapshotOverlayOptions: SnapshotOverlayOptions = SnapshotOverlayOptions(),
  options: MapSnapshotOptions.Builder.() -> Unit = {},
  init: Snapshotter.() -> Unit = {},
): Snapshotter {
  val context = LocalContext.current
  val density = LocalDensity.current.density
  val snapshotter = remember {
    Snapshotter(
      context,
      MapSnapshotOptions.Builder()
        .size(size)
        .pixelRatio(density)
        .apply(options)
        .build(),
      snapshotOverlayOptions,
    ).apply(init)
  }
  DisposableEffect(snapshotter) {
    onDispose {
      snapshotter.destroy()
    }
  }
  return snapshotter
}