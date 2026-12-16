package com.mapbox.maps.extension.compose

import android.graphics.Bitmap
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.CoordinateInfo
import com.mapbox.maps.MapControllable
import com.mapbox.maps.MapView
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.MapboxMap
import com.mapbox.maps.OverscaledTileID
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.SnapshotException
import com.mapbox.maps.TileCoverOptions
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(shadows = [ShadowLogConfiguration::class])
@RunWith(RobolectricTestRunner::class)
internal class MapStateTest {

  private lateinit var mapState: MapState
  private lateinit var mapboxMap: MapboxMap
  private lateinit var mapControllable: MapControllable

  @Before
  fun setup() {
    mapboxMap = mockk(relaxed = true)
    mapControllable = mockk(relaxed = true)
    every { mapControllable.mapboxMap } returns mapboxMap
    mapState = MapState()
    mapState.updateMapControllable(mapControllable)
  }

  @Test
  fun `coordinateForPixel delegates to mapboxMap`() = runBlocking {
    val pixel = ScreenCoordinate(100.0, 200.0)
    val expected = Point.fromLngLat(10.0, 20.0)
    every { mapboxMap.coordinateForPixel(any()) } returns expected

    val result = mapState.coordinateForPixel(pixel)

    verify { mapboxMap.coordinateForPixel(eq(pixel)) }
    assertEquals(expected, result)
  }

  @Test
  fun `pixelsForCoordinates delegates to mapboxMap`() = runBlocking {
    val coordinates = listOf(Point.fromLngLat(10.0, 20.0), Point.fromLngLat(30.0, 40.0))
    val expected = listOf(ScreenCoordinate(100.0, 200.0), ScreenCoordinate(300.0, 400.0))
    every { mapboxMap.pixelsForCoordinates(any()) } returns expected

    val result = mapState.pixelsForCoordinates(coordinates)

    verify { mapboxMap.pixelsForCoordinates(eq(coordinates)) }
    assertEquals(expected, result)
  }

  @Test
  fun `coordinatesForPixels delegates to mapboxMap`() = runBlocking {
    val pixels = listOf(ScreenCoordinate(100.0, 200.0), ScreenCoordinate(300.0, 400.0))
    val expected = listOf(Point.fromLngLat(10.0, 20.0), Point.fromLngLat(30.0, 40.0))
    every { mapboxMap.coordinatesForPixels(any()) } returns expected

    val result = mapState.coordinatesForPixels(pixels)

    verify { mapboxMap.coordinatesForPixels(eq(pixels)) }
    assertEquals(expected, result)
  }

  @Test
  fun `coordinateInfoForPixel delegates to mapboxMap`() = runBlocking {
    val pixel = ScreenCoordinate(100.0, 200.0)
    val expected = mockk<CoordinateInfo>()
    every { mapboxMap.coordinateInfoForPixel(any()) } returns expected

    val result = mapState.coordinateInfoForPixel(pixel)

    verify { mapboxMap.coordinateInfoForPixel(eq(pixel)) }
    assertEquals(expected, result)
  }

  @Test
  fun `coordinatesInfoForPixels delegates to mapboxMap`() = runBlocking {
    val pixels = listOf(ScreenCoordinate(100.0, 200.0), ScreenCoordinate(300.0, 400.0))
    val expected = listOf(mockk<CoordinateInfo>(), mockk<CoordinateInfo>())
    every { mapboxMap.coordinatesInfoForPixels(any()) } returns expected

    val result = mapState.coordinatesInfoForPixels(pixels)

    verify { mapboxMap.coordinatesInfoForPixels(eq(pixels)) }
    assertEquals(expected, result)
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `tileCover delegates to mapboxMap`() = runBlocking {
    val tileCoverOptions = TileCoverOptions.Builder().build()
    val expected = listOf<OverscaledTileID>()
    every { mapboxMap.tileCover(any(), any()) } returns expected

    val result = mapState.tileCover(tileCoverOptions)

    verify { mapboxMap.tileCover(eq(tileCoverOptions), isNull()) }
    assertEquals(expected, result)
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `tileCover passes cameraOptions to mapboxMap`() = runBlocking {
    val tileCoverOptions = TileCoverOptions.Builder().build()
    val cameraOptions = CameraOptions.Builder().zoom(5.0).build()
    val expected = listOf<OverscaledTileID>()
    every { mapboxMap.tileCover(any(), any()) } returns expected

    val result = mapState.tileCover(tileCoverOptions, cameraOptions)

    verify { mapboxMap.tileCover(eq(tileCoverOptions), eq(cameraOptions)) }
    assertEquals(expected, result)
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `snapshot returns bitmap delivered by the map view`() = runTest {
    val listenerSlot = slot<MapView.OnSnapshotReady>()
    every { mapControllable.snapshot(capture(listenerSlot)) } just Runs
    val bitmap = mockk<Bitmap>()

    val deferred = async { mapState.snapshot() }
    testScheduler.advanceUntilIdle()

    listenerSlot.captured.onSnapshotReady(bitmap)

    assertSame(bitmap, deferred.await())
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `snapshot throws SnapshotException when map view delivers null bitmap`() = runTest {
    val listenerSlot = slot<MapView.OnSnapshotReady>()
    every { mapControllable.snapshot(capture(listenerSlot)) } just Runs

    val deferred = async { runCatching { mapState.snapshot() } }
    testScheduler.advanceUntilIdle()

    listenerSlot.captured.onSnapshotReady(null)

    val exception = deferred.await().exceptionOrNull()
    assertTrue(exception is SnapshotException)
    assertEquals(
      "Live map snapshot failed: map not ready or renderer unavailable",
      exception?.message
    )
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `snapshot suspends until the map view is attached`() = runTest {
    val listenerSlot = slot<MapView.OnSnapshotReady>()
    every { mapControllable.snapshot(capture(listenerSlot)) } just Runs
    val bitmap = mockk<Bitmap>()
    val detachedState = MapState()

    val deferred = async { detachedState.snapshot() }
    testScheduler.advanceUntilIdle()

    assertFalse(deferred.isCompleted)
    verify(exactly = 0) { mapControllable.snapshot(any<MapView.OnSnapshotReady>()) }

    detachedState.updateMapControllable(mapControllable)
    testScheduler.advanceUntilIdle()

    listenerSlot.captured.onSnapshotReady(bitmap)
    assertSame(bitmap, deferred.await())
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `snapshot late callback after cancellation is ignored`() = runTest {
    val listenerSlot = slot<MapView.OnSnapshotReady>()
    every { mapControllable.snapshot(capture(listenerSlot)) } just Runs

    val job = launch { mapState.snapshot() }
    testScheduler.advanceUntilIdle()

    job.cancel()
    testScheduler.advanceUntilIdle()

    // the listener has no cancel hook: a late result delivered after cancellation must not
    // crash — resuming a cancelled continuation is a documented no-op
    listenerSlot.captured.onSnapshotReady(mockk<Bitmap>())
    testScheduler.advanceUntilIdle()
    assertTrue(job.isCancelled)
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun `snapshot after detach suspends instead of using the stale map view`() = runTest {
    every { mapControllable.snapshot(any<MapView.OnSnapshotReady>()) } just Runs

    mapState.updateMapControllable(null)

    val deferred = async { mapState.snapshot() }
    testScheduler.advanceUntilIdle()

    // detaching must clear the attachment state: the call suspends and never touches the
    // previously attached map view
    assertFalse(deferred.isCompleted)
    verify(exactly = 0) { mapControllable.snapshot(any<MapView.OnSnapshotReady>()) }

    deferred.cancel()
  }
}