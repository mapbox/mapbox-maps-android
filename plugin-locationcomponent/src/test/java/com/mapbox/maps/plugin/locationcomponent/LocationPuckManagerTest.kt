package com.mapbox.maps.plugin.locationcomponent

import com.mapbox.bindgen.ExpectedFactory
import com.mapbox.bindgen.Value
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraState
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.ImageHolder
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.logE
import com.mapbox.maps.plugin.LocationPuck
import com.mapbox.maps.plugin.LocationPuck2D
import com.mapbox.maps.plugin.LocationPuck3D
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import com.mapbox.maps.plugin.locationcomponent.animators.PuckAnimatorManager
import com.mapbox.maps.plugin.locationcomponent.generated.LocationComponentSettings
import com.mapbox.maps.util.captureVararg
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LocationPuckManagerTest {

  private val settings = mockk<LocationComponentSettings>(relaxed = true)
  private val delegateProvider = mockk<MapDelegateProvider>(relaxed = true)
  private val mapCameraDelegate = mockk<MapCameraManagerDelegate>(relaxed = true)
  private val style = mockk<MapboxStyleManager>(relaxed = true)
  private val positionManager = mockk<LocationComponentPositionManager>(relaxed = true)
  private val locationLayerRenderer = mockk<LocationIndicatorLayerRenderer>()
  private val modelLayerRenderer = mockk<ModelLayerRenderer>()
  private val animationManager = mockk<PuckAnimatorManager>(relaxed = true)

  private lateinit var locationPuckManager: LocationPuckManager
  private var layerInStyle = false

  @Before
  fun setup() {
    mockkStatic(Value::class)
    mockkStatic("com.mapbox.maps.MapboxLogger")
    mockkObject(LayerSourceProvider)
    every { LayerSourceProvider.getLocationIndicatorLayerRenderer(any(), any()) } returns locationLayerRenderer
    every { LayerSourceProvider.getModelLayerRenderer(any()) } returns modelLayerRenderer
    every { logE(any(), any()) } just runs
    every { delegateProvider.mapCameraManagerDelegate } returns mapCameraDelegate
    every { delegateProvider.mapStyleManagerDelegate } returns style
    every { mapCameraDelegate.cameraState.bearing } returns 0.0
    every { mapCameraDelegate.cameraState } returns CameraState(
      Point.fromLngLat(0.0, 0.0),
      EdgeInsets(0.0, 0.0, 0.0, 0.0),
      0.0,
      0.0,
      0.0
    )
    every { settings.locationPuck } returns LocationPuck2D()
    every { settings.enabled } returns true
    every { settings.puckBearingEnabled } returns true
    every { locationLayerRenderer.clearBitmaps() } just runs
    every { locationLayerRenderer.isRendererInitialised() } returns false
    every { locationLayerRenderer.show() } just runs
    every { locationLayerRenderer.hide() } just runs
    every { locationLayerRenderer.styleScaling(any()) } just runs
    every { locationLayerRenderer.addLayers(any()) } just runs
    every { locationLayerRenderer.removeLayers() } just runs
    every { locationLayerRenderer.initializeComponents(any()) } just runs
    every { locationLayerRenderer.updateStyle(any()) } just runs
    every { locationLayerRenderer.slot(any()) } just runs
    locationPuckManager = LocationPuckManager(
      settings,
      mockk(),
      delegateProvider,
      positionManager,
      animationManager
    )
  }

  @After
  fun cleanUp() {
    unmockkStatic("com.mapbox.maps.MapboxLogger")
    unmockkStatic(Value::class)
    unmockkObject(LayerSourceProvider)
    unmockkAll()
  }

  @Test
  fun visibilityGatesPulsingAcrossLocationAndStyleReload() {
    locationPuckManager.initialize(style)
    verify { animationManager.onPuckVisibilityChanged(false) }
    verify(exactly = 0) { animationManager.onPuckVisibilityChanged(true) }

    locationPuckManager.updateCurrentPosition(Point.fromLngLat(10.0, 20.0))
    verify { animationManager.onPuckVisibilityChanged(true) }
    locationPuckManager.hide()
    assertTrue(locationPuckManager.isHidden)

    io.mockk.clearMocks(animationManager, answers = false)
    locationPuckManager.lastLocation = Point.fromLngLat(10.0, 20.0)
    locationPuckManager.updateSettings(settings)
    verifyOrder {
      animationManager.onPuckVisibilityChanged(false)
      animationManager.applySettings(settings)
      animationManager.onPuckVisibilityChanged(true)
    }
  }

  @Test
  fun testInitialise() {
    locationPuckManager.initialize(style)
    verify { animationManager.setLocationLayerRenderer(locationLayerRenderer) }
    verify { animationManager.setUpdateListeners(any(), any(), any()) }
    verify { locationLayerRenderer.addLayers(positionManager) }
    verify { locationLayerRenderer.initializeComponents(style) }
    verify { locationLayerRenderer.hide() }
  }

  @Test
  fun testInitialiseWithLocation() {
    every { settings.showAccuracyRing } returns true
    locationPuckManager.lastLocation = Point.fromLngLat(0.0, 0.0)
    locationPuckManager.initialize(style)
    verify { animationManager.setLocationLayerRenderer(locationLayerRenderer) }
    verify { animationManager.setUpdateListeners(any(), any(), any()) }
    verify { animationManager.animateAccuracyRadius(any(), any(), options = any()) }
    verify { locationLayerRenderer.addLayers(positionManager) }
    verify { locationLayerRenderer.initializeComponents(style) }
    verify { locationLayerRenderer.show() }
  }

  @Test
  fun testInitialiseSetsBearingAndLocationBeforeAddingLayers() {
    locationPuckManager.lastLocation = Point.fromLngLat(10.0, 20.0)
    locationPuckManager.initialize(style)

    val locations = mutableListOf<Point>()
    val bearings = mutableListOf<Double>()

    verifyOrder {
      animationManager.animatePosition(targets = captureVararg(locations), options = null)
      animationManager.animateBearing(
        targets = captureVararg(bearings).toDoubleArray(),
        options = null
      )
      locationLayerRenderer.initializeComponents(style)
      locationLayerRenderer.show()
    }

    assertArrayEquals(
      locations.toTypedArray(),
      arrayOf(locationPuckManager.lastLocation, locationPuckManager.lastLocation)
    )
    assertArrayEquals(
      bearings.toTypedArray(),
      arrayOf(0.0, 0.0)
    )
  }

  @Test
  fun testInitialiseWithDisabled() {
    every { settings.enabled } returns false
    locationPuckManager.initialize(style)
    verify { animationManager.setLocationLayerRenderer(locationLayerRenderer) }
    verify { locationLayerRenderer.addLayers(positionManager) }
    verify { locationLayerRenderer.initializeComponents(style) }
    verify { locationLayerRenderer.hide() }
  }

  @Test
  fun testCleanUp() {
    locationPuckManager.cleanUp()
    verify { locationLayerRenderer.hide() }
    assertTrue(locationPuckManager.isHidden)
    verify { locationLayerRenderer.hide() }
    verify { locationLayerRenderer.clearBitmaps() }
    verify { locationLayerRenderer.removeLayers() }
  }

  @Test
  fun testIsLayerInitialised() {
    every { locationLayerRenderer.isRendererInitialised() } returns true
    assertTrue(locationPuckManager.isLayerInitialised())
    verify { locationLayerRenderer.isRendererInitialised() }
  }

  @Test
  fun testUpdateSettings() {
    every { settings.layerAbove } returns "layer-above"
    every { settings.layerBelow } returns "layer-below"
    locationPuckManager.updateSettings(settings)
    verify { positionManager.layerAbove = "layer-above" }
    verify { positionManager.layerBelow = "layer-below" }
    verify { locationLayerRenderer.clearBitmaps() }
    verify { locationLayerRenderer.removeLayers() }
    verify { locationLayerRenderer.addLayers(positionManager) }
    verify { locationLayerRenderer.initializeComponents(style) }
    verify { locationLayerRenderer.hide() }

    locationPuckManager.lastLocation = Point.fromLngLat(0.0, 0.0)
    locationPuckManager.updateSettings(settings)
    locationPuckManager.locationLayerRenderer = locationLayerRenderer
    verify { locationLayerRenderer.show() }
  }

  @Test
  fun testOnStart() {
    locationPuckManager.onStart()
    verify { animationManager.onStart() }
  }

  @Test
  fun testOnStop() {
    locationPuckManager.onStop()
    verify { animationManager.onStop() }
  }

  @Test
  fun testUpdateCurrentPosition() {
    locationPuckManager.updateCurrentPosition(Point.fromLngLat(0.0, 0.0))
    verify { animationManager.animatePosition(targets = anyVararg(), options = null) }
  }

  @Test
  fun testFirstLocationUpdateWhileEnabled() {
    every { settings.enabled } returns true
    locationPuckManager.updateCurrentPosition(Point.fromLngLat(0.0, 0.0))
    verify { animationManager.animatePosition(targets = anyVararg(), options = null) }
    verify(exactly = 1) { locationLayerRenderer.show() }
    locationPuckManager.updateCurrentPosition(Point.fromLngLat(10.0, 10.0))
    verify { animationManager.animatePosition(targets = anyVararg(), options = null) }
    verify(exactly = 1) { locationLayerRenderer.show() }
  }

  @Test
  fun testFirstLocationUpdateWhileDisabled() {
    every { settings.enabled } returns false
    locationPuckManager.updateCurrentPosition(Point.fromLngLat(0.0, 0.0))
    verify { animationManager.animatePosition(targets = anyVararg(), options = null) }
    verify(exactly = 0) { locationLayerRenderer.show() }
    locationPuckManager.updateCurrentPosition(Point.fromLngLat(10.0, 10.0))
    verify { animationManager.animatePosition(targets = anyVararg(), options = null) }
    verify(exactly = 0) { locationLayerRenderer.show() }
  }

  @Test
  fun testUpdateCurrentBearing() {
    locationPuckManager.updateCurrentBearing(1.0)
    verify { animationManager.animateBearing(targets = anyDoubleVararg(), options = null) }
  }

  @Test
  fun testUpdateCurrentBearingWithinThreshold() {
    locationPuckManager.updateCurrentBearing(0.005)
    locationPuckManager.updateCurrentBearing(0.01)
    locationPuckManager.updateCurrentBearing(0.5)
    locationPuckManager.updateCurrentBearing(0.9)
    verify(exactly = 0) {
      animationManager.animateBearing(
        targets = anyDoubleVararg(),
        options = null
      )
    }
  }

  @Test
  fun testUpdateCurrentBearingWithForceUpdate() {
    locationPuckManager.updateCurrentBearing(0.005, forceUpdate = true)
    verify { animationManager.animateBearing(targets = anyDoubleVararg(), options = null) }
  }

  @Test
  fun testUpdateLocationAnimator() {
    locationPuckManager.updateLocationAnimator { }
    verify { animationManager.updatePositionAnimator(any()) }
  }

  @Test
  fun testUpdateBearingAnimator() {
    locationPuckManager.updateBearingAnimator { }
    verify { animationManager.updateBearingAnimator(any()) }
  }

  @Test
  fun testShow() {
    locationPuckManager.isHidden = true
    locationPuckManager.show()
    verify { locationLayerRenderer.show() }
    assertFalse(locationPuckManager.isHidden)
  }

  @Test
  fun testShowWhileAlreadyShown() {
    locationPuckManager.isHidden = false
    locationPuckManager.show()
    verify(exactly = 0) { locationLayerRenderer.show() }
    assertFalse(locationPuckManager.isHidden)
  }

  @Test
  fun testShowForceUpdate() {
    locationPuckManager.isHidden = false
    locationPuckManager.show(forceUpdate = true)
    verify { locationLayerRenderer.show() }
    assertFalse(locationPuckManager.isHidden)
  }

  @Test
  fun testHide() {
    locationPuckManager.hide()
    verify { locationLayerRenderer.hide() }
    assertTrue(locationPuckManager.isHidden)
  }

  @Test
  fun test2DStyleScaling() {
    every { settings.locationPuck } returns LocationPuck2D(
      scaleExpression = "expression"
    )
    every { Value.fromJson(any()) } returns ExpectedFactory.createValue(Value("expression"))
    locationPuckManager.styleScaling(settings)
    verify { locationLayerRenderer.styleScaling(Value("expression")) }
  }

  @Test
  fun testDefault2DStyleScaling() {
    every { settings.locationPuck } returns LocationPuck2D()
    every { Value.fromJson(any()) } returns ExpectedFactory.createValue(Value("expression"))
    locationPuckManager.styleScaling(settings)
    verify(exactly = 0) { locationLayerRenderer.styleScaling(any()) }
  }

  @OptIn(MapboxExperimental::class)
  @Test
  fun test3DStyleScaling() {
    locationPuckManager.locationLayerRenderer = modelLayerRenderer
    every { modelLayerRenderer.styleScaling(any()) } just runs
    every { settings.locationPuck } returns LocationPuck3D(
      modelUri = "uri",
      modelScaleExpression = "expression"
    )
    every { Value.fromJson(any()) } returns ExpectedFactory.createValue(Value("expression"))
    locationPuckManager.styleScaling(settings)
    verify { modelLayerRenderer.styleScaling(Value("expression")) }
  }

  @Test
  fun testDoesntInitialiseIfRendererInitialised() {
    every { locationLayerRenderer.isRendererInitialised() } returns true

    locationPuckManager.initialize(style)

    verify(exactly = 0) { animationManager.setLocationLayerRenderer(locationLayerRenderer) }
    verify(exactly = 0) { animationManager.setUpdateListeners(any(), any(), any()) }
    verify(exactly = 0) { locationLayerRenderer.addLayers(positionManager) }
    verify(exactly = 0) { locationLayerRenderer.initializeComponents(style) }
    verify(exactly = 0) { locationLayerRenderer.hide() }
  }

  @Test
  fun testUpdateStyle() {
    val style = mockk<MapboxStyleManager>()
    locationPuckManager.updateStyle(style)
    verify {
      locationLayerRenderer.updateStyle(style)
      positionManager.updateStyle(style)
    }
  }

  @Test
  fun testMaxPulsingRadiusToFollowAccuracyRing() {
    every { settings.pulsingMaxRadius } returns -1f
    locationPuckManager.updateMaxPulsingRadiusToFollowAccuracyRing(10.0)
    verify { animationManager.updatePulsingRadius(any(), settings) }
  }

  @Test
  fun testDefaultMaxPulsingRadiusBehaviour() {
    every { settings.pulsingMaxRadius } returns 10.0f
    locationPuckManager.updateMaxPulsingRadiusToFollowAccuracyRing(10.0)
    verify(exactly = 0) { animationManager.updatePulsingRadius(any(), settings) }
  }

  @Test
  fun testDisablePuckBearingSnapsToNorth() {
    val lastBearing = 180.0
    val settings = LocationComponentSettings(LocationPuck2D()) {
      puckBearingEnabled = false
    }
    val bearings = mutableListOf<Double>()
    every { animationManager.puckAnimationEnabled } returns true

    locationPuckManager.lastBearing = lastBearing
    locationPuckManager.updateSettings(settings)

    verify(exactly = 1) {
      animationManager.animateBearing(
        targets = captureVararg(bearings).toDoubleArray(),
        options = any()
      )
    }

    assertArrayEquals(
      arrayOf(180.0, 0.0),
      bearings.toTypedArray()
    )
  }

  @Test
  fun updateSettingsSkipsRebuildForConstructionSettings() {
    trackLayer(locationLayerRenderer)
    locationPuckManager.initialize(style)
    clearMocks(locationLayerRenderer, answers = false)

    locationPuckManager.updateSettings(settings)

    verifyNoRebuild()
  }

  @Test
  fun updateSettingsSkipsRebuildForEqualSettings() {
    buildPuck(puckSettings())

    locationPuckManager.updateSettings(puckSettings())

    verifyNoRebuild()
  }

  @Test
  fun updateSettingsRebuildsWhenLayerIsMissing() {
    buildPuck(puckSettings())
    layerInStyle = false

    locationPuckManager.updateSettings(puckSettings())

    verifyRebuiltOnce()
  }

  @Test
  fun updateSettingsRebuildsWhenSettingsChange() {
    buildPuck(puckSettings())
    val newSettings = puckSettings().toBuilder().setPulsingEnabled(true).build()

    locationPuckManager.updateSettings(newSettings)

    verifyRebuiltOnce()
    assertEquals(newSettings, locationPuckManager.settings)
  }

  @Test
  fun updateSettingsRebuildsWhenPuck2DChangedInPlace() {
    val puck = LocationPuck2D(bearingImage = ImageHolder.from(1))
    val settings = puckSettings(puck)
    buildPuck(settings)

    // The same puck instance is changed and applied again.
    puck.opacity = 0.5f
    locationPuckManager.updateSettings(settings.toBuilder().build())

    verifyRebuiltOnce()

    clearMocks(locationLayerRenderer, answers = false)
    locationPuckManager.updateSettings(settings.toBuilder().build())

    verifyNoRebuild()
  }

  @Test
  fun updateSettingsRebuildsWhenPuck3DChangedInPlace() {
    stubModelLayerRenderer()
    val puck = LocationPuck3D(modelUri = "uri")
    val settings = puckSettings(puck)
    locationPuckManager.updateSettings(settings)
    clearMocks(modelLayerRenderer, answers = false)

    puck.modelScale = listOf(2f, 2f, 2f)
    locationPuckManager.updateSettings(settings.toBuilder().build())

    verify(exactly = 1) { modelLayerRenderer.removeLayers() }
    verify(exactly = 1) { modelLayerRenderer.initializeComponents(style) }
  }

  @Test
  fun updateSettingsRebuildsWhenPuck3DListMutatedInPlace() {
    stubModelLayerRenderer()
    val scale = mutableListOf(1f, 1f, 1f)
    val puck = LocationPuck3D(modelUri = "uri", modelScale = scale)
    val settings = puckSettings(puck)
    locationPuckManager.updateSettings(settings)
    clearMocks(modelLayerRenderer, answers = false)

    scale[0] = 2f
    locationPuckManager.updateSettings(settings.toBuilder().build())

    verify(exactly = 1) { modelLayerRenderer.removeLayers() }
    verify(exactly = 1) { modelLayerRenderer.initializeComponents(style) }
  }

  @Test
  fun updateSettingsRebuildsWhenPuckTypeChanges() {
    stubModelLayerRenderer()
    buildPuck(puckSettings())

    locationPuckManager.updateSettings(puckSettings(LocationPuck3D(modelUri = "uri")))

    verify(exactly = 1) { locationLayerRenderer.removeLayers() }
    verify(exactly = 1) { modelLayerRenderer.initializeComponents(style) }
  }

  private fun puckSettings(
    puck: LocationPuck = LocationPuck2D(bearingImage = ImageHolder.from(1))
  ) = LocationComponentSettings(puck) { enabled = true }

  private fun buildPuck(settings: LocationComponentSettings) {
    trackLayer(locationLayerRenderer)
    locationPuckManager.updateSettings(settings)
    clearMocks(locationLayerRenderer, answers = false)
  }

  // Makes the mocked renderer report the layer as present only between addLayers and removeLayers.
  private fun trackLayer(renderer: LocationLayerRenderer) {
    every { renderer.isRendererInitialised() } answers { layerInStyle }
    every { renderer.addLayers(any()) } answers { layerInStyle = true }
    every { renderer.removeLayers() } answers { layerInStyle = false }
  }

  private fun stubModelLayerRenderer() {
    every { modelLayerRenderer.clearBitmaps() } just runs
    every { modelLayerRenderer.show() } just runs
    every { modelLayerRenderer.hide() } just runs
    every { modelLayerRenderer.initializeComponents(any()) } just runs
    every { modelLayerRenderer.slot(any()) } just runs
    trackLayer(modelLayerRenderer)
  }

  private fun verifyNoRebuild() {
    verify(exactly = 0) { locationLayerRenderer.clearBitmaps() }
    verify(exactly = 0) { locationLayerRenderer.removeLayers() }
    verify(exactly = 0) { locationLayerRenderer.initializeComponents(any()) }
  }

  private fun verifyRebuiltOnce() {
    verify(exactly = 1) { locationLayerRenderer.clearBitmaps() }
    verify(exactly = 1) { locationLayerRenderer.removeLayers() }
    verify(exactly = 1) { locationLayerRenderer.initializeComponents(style) }
  }
}