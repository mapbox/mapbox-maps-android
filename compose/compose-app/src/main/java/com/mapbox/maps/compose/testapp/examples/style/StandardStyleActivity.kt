package com.mapbox.maps.compose.testapp.examples.style

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapbox.geojson.Point
import com.mapbox.maps.compose.testapp.ExampleScaffold
import com.mapbox.maps.compose.testapp.ui.theme.MapboxMapComposeTheme
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.maps.extension.compose.animation.viewport.rememberMapViewportState
import com.mapbox.maps.extension.compose.style.BooleanValue
import com.mapbox.maps.extension.compose.style.ColorValue
import com.mapbox.maps.extension.compose.style.DoubleValue
import com.mapbox.maps.extension.compose.style.StringValue
import com.mapbox.maps.extension.compose.style.standard.LightPresetValue
import com.mapbox.maps.extension.compose.style.standard.MapboxStandardSatelliteStyle
import com.mapbox.maps.extension.compose.style.standard.MapboxStandardStyle
import com.mapbox.maps.extension.compose.style.standard.ThemeValue
import com.mapbox.maps.extension.compose.style.standard.rememberStandardSatelliteStyleState
import com.mapbox.maps.extension.compose.style.standard.rememberStandardStyleState
import com.mapbox.maps.extension.style.utils.transition
/**
 * Example to showcase usage of the configs of `MapboxStandardStyle`.
 */
public class StandardStyleActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContent {
      var isStandardSatellite by remember {
        mutableStateOf(false)
      }
      var enableLandmarkIcons by remember {
        mutableStateOf(true)
      }
      var enablePlaceLabels by remember {
        mutableStateOf(true)
      }
      var enableRoadLabels by remember {
        mutableStateOf(true)
      }
      var enablePointOfInterestLabels by remember {
        mutableStateOf(true)
      }
      var enableTransitLabels by remember {
        mutableStateOf(true)
      }
      var selectedLightPreset by remember {
        mutableStateOf(LightPresetValue.DAY)
      }
      var selectedFont by remember {
        mutableStateOf("DIN Pro")
      }
      var selectedTheme by remember {
        mutableStateOf(ThemeValue.DEFAULT)
      }
      var enable3dObjects by remember {
        mutableStateOf(true)
      }
      var enableRoadsAndTransit by remember {
        mutableStateOf(true)
      }
      var enablePedestrianRoads by remember {
        mutableStateOf(true)
      }
      var enableAdminBoundaries by remember {
        mutableStateOf(true)
      }
      var enableCategoricalPoiDensity by remember {
        mutableStateOf(false)
      }
      var enableCustomLandmarkColors by remember {
        mutableStateOf(false)
      }

      // Height of the settings panel, so the logo and attribution stay visible above it.
      var panelHeight by remember {
        mutableStateOf(0.dp)
      }
      val density = LocalDensity.current

      MapboxMapComposeTheme {
        ExampleScaffold { padding ->
          Box(
            modifier = Modifier
              .fillMaxSize()
              .padding(padding)
          ) {
            MapboxMap(
              Modifier.fillMaxSize(),
              mapViewportState = rememberMapViewportState {
                setCameraOptions {
                  zoom(ZOOM)
                  center(NEW_YORK)
                  pitch(PITCH)
                }
              },
              logo = {
                Logo(modifier = Modifier.padding(bottom = panelHeight))
              },
              attribution = {
                Attribution(modifier = Modifier.padding(bottom = panelHeight))
              },
              style =
              {
                if (isStandardSatellite) {
                  MapboxStandardSatelliteStyle(
                    standardSatelliteStyleState = rememberStandardSatelliteStyleState {
                      styleTransition = transition {
                        duration(1_000)
                        enablePlacementTransitions(true)
                      }
                      configurationsState.apply {
                        showPlaceLabels = BooleanValue(enablePlaceLabels)
                        showRoadLabels = BooleanValue(enableRoadLabels)
                        showPointOfInterestLabels = BooleanValue(enablePointOfInterestLabels)
                        showTransitLabels = BooleanValue(enableTransitLabels)
                        lightPreset = selectedLightPreset
                        font = StringValue(selectedFont)
                        showAdminBoundaries = BooleanValue(enableAdminBoundaries)
                        // The per-category densities only apply in the "categorical" mode.
                        densityModePointOfInterestLabels = StringValue(poiDensityMode(enableCategoricalPoiDensity))
                        densityFoodPointOfInterestLabels = DoubleValue(MAX_POI_DENSITY)
                        densityShopPointOfInterestLabels = DoubleValue(HIDDEN_POI_DENSITY)
                      }
                    }
                  )
                } else {
                  MapboxStandardStyle(
                    standardStyleState = rememberStandardStyleState {
                      interactionsState.onBuildingsClicked { clickedBuilding, _ ->
                        clickedBuilding.setStandardBuildingsState {
                          highlight(true)
                        }
                        return@onBuildingsClicked true
                      }
                      interactionsState.onLandmarkIconsClicked { clickedLandmarkIcon, _ ->
                        println("Feature name: ${clickedLandmarkIcon.name}")
                        return@onLandmarkIconsClicked true
                      }
                      styleTransition = transition {
                        duration(1_000)
                        enablePlacementTransitions(true)
                      }
                      configurationsState.apply {
                        showLandmarkIcons = BooleanValue(enableLandmarkIcons)
                        showPlaceLabels = BooleanValue(enablePlaceLabels)
                        showRoadLabels = BooleanValue(enableRoadLabels)
                        showPointOfInterestLabels = BooleanValue(enablePointOfInterestLabels)
                        showTransitLabels = BooleanValue(enableTransitLabels)
                        lightPreset = selectedLightPreset
                        font = StringValue(selectedFont)
                        theme = selectedTheme
                        show3dObjects = BooleanValue(enable3dObjects)
                        showAdminBoundaries = BooleanValue(enableAdminBoundaries)
                        // The per-category densities only apply in the "categorical" mode.
                        densityModePointOfInterestLabels = StringValue(poiDensityMode(enableCategoricalPoiDensity))
                        densityFoodPointOfInterestLabels = DoubleValue(MAX_POI_DENSITY)
                        densityShopPointOfInterestLabels = DoubleValue(HIDDEN_POI_DENSITY)
                        // The landmark colors only apply in the "custom" mode.
                        colorMode3dLandmarks = StringValue(landmarkColorMode(enableCustomLandmarkColors))
                        color3dLandmarkRoofs = ColorValue(Color(0xFF2E7D32))
                        color3dLandmarkWalls = ColorValue(Color(0xFFFFE082))
                        color3dLandmarkWindows = ColorValue(Color(0xFF1565C0))
                      }
                    }
                  )
                }
              }
            )
            SettingsPanel(
              modifier = Modifier
                .align(Alignment.BottomCenter)
                .onGloballyPositioned { panelHeight = with(density) { it.size.height.toDp() } }
            ) {
              SegmentedRow(
                label = "Style",
                options = listOf("Standard" to false, "Satellite" to true),
                selected = isStandardSatellite,
                onSelect = { isStandardSatellite = it }
              )
              SegmentedRow(
                label = "Theme",
                options = listOf(
                  "Default" to ThemeValue.DEFAULT,
                  "Faded" to ThemeValue.FADED,
                  "Mono" to ThemeValue.MONOCHROME
                ),
                selected = selectedTheme,
                enabled = !isStandardSatellite,
                onSelect = { selectedTheme = it }
              )
              SegmentedRow(
                label = "Light",
                options = listOf(
                  "Dawn" to LightPresetValue.DAWN,
                  "Day" to LightPresetValue.DAY,
                  "Dusk" to LightPresetValue.DUSK,
                  "Night" to LightPresetValue.NIGHT
                ),
                selected = selectedLightPreset,
                onSelect = { selectedLightPreset = it }
              )
              SegmentedRow(
                label = "Font",
                options = listOf("DIN Pro" to "DIN Pro", "Roboto" to "Roboto"),
                selected = selectedFont,
                onSelect = { selectedFont = it }
              )
              SwitchRow("Place labels", enablePlaceLabels) { enablePlaceLabels = it }
              SwitchRow("Road labels", enableRoadLabels) { enableRoadLabels = it }
              SwitchRow("POI labels", enablePointOfInterestLabels) { enablePointOfInterestLabels = it }
              SwitchRow("Transit labels", enableTransitLabels) { enableTransitLabels = it }
              SwitchRow("Admin boundaries", enableAdminBoundaries) { enableAdminBoundaries = it }
              SwitchRow("Landmark icons", enableLandmarkIcons, enabled = !isStandardSatellite) {
                enableLandmarkIcons = it
              }
              SwitchRow("3D objects", enable3dObjects, enabled = !isStandardSatellite) { enable3dObjects = it }
              SwitchRow("Categorical POI density (food 5, shops 0)", enableCategoricalPoiDensity) {
                enableCategoricalPoiDensity = it
              }
              SwitchRow("Custom landmark colors", enableCustomLandmarkColors, enabled = !isStandardSatellite) {
                enableCustomLandmarkColors = it
              }
            }
          }
        }
      }
    }
  }

  private companion object {
    // Same initial camera as the iOS Standard style imports example.
    val NEW_YORK: Point = Point.fromLngLat(-73.99, 40.72)
    const val ZOOM: Double = 11.0
    const val PITCH: Double = 45.0
    const val MAX_POI_DENSITY: Double = 5.0
    const val HIDDEN_POI_DENSITY: Double = 0.0

    fun poiDensityMode(categorical: Boolean): String = if (categorical) "categorical" else "default"

    fun landmarkColorMode(custom: Boolean): String = if (custom) "custom" else "default"
  }
}

/**
 * Bottom card holding the style controls, scrollable when it outgrows its max height.
 */
@Composable
private fun SettingsPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  Surface(
    modifier = modifier
      .fillMaxWidth()
      .padding(12.dp),
    shape = RoundedCornerShape(20.dp),
    color = Color.White.copy(alpha = 0.92f),
    elevation = 6.dp
  ) {
    Column(
      modifier = Modifier
        .heightIn(max = 340.dp)
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
      content = content
    )
  }
}

@Composable
private fun <T> SegmentedRow(
  label: String,
  options: List<Pair<String, T>>,
  selected: T,
  enabled: Boolean = true,
  onSelect: (T) -> Unit
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 4.dp)
      .alpha(if (enabled) 1f else 0.4f),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(text = label, fontSize = 16.sp, modifier = Modifier.width(56.dp))
    Spacer(Modifier.width(8.dp))
    Row(
      modifier = Modifier
        .weight(1f)
        .background(Color(0x1F767680), RoundedCornerShape(10.dp))
        .padding(2.dp)
    ) {
      options.forEach { (name, value) ->
        val isSelected = value == selected
        Box(
          modifier = Modifier
            .weight(1f)
            .background(if (isSelected) Color.White else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onSelect(value) }
            .padding(vertical = 6.dp),
          contentAlignment = Alignment.Center
        ) {
          Text(
            text = name,
            fontSize = 13.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
          )
        }
      }
    }
  }
}

@Composable
private fun SwitchRow(
  label: String,
  checked: Boolean,
  enabled: Boolean = true,
  onCheckedChange: (Boolean) -> Unit
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .alpha(if (enabled) 1f else 0.4f),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(text = label, fontSize = 16.sp, modifier = Modifier.weight(1f))
    Switch(
      checked = checked,
      enabled = enabled,
      onCheckedChange = onCheckedChange,
      colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colors.secondary)
    )
  }
}