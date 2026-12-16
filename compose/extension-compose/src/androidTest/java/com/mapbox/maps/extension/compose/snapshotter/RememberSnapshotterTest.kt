package com.mapbox.maps.extension.compose.snapshotter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.Size
import com.mapbox.maps.SnapshotException
import com.mapbox.maps.Snapshotter
import com.mapbox.maps.Style
import com.mapbox.maps.coroutine.awaitSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test

/**
 * Lifecycle tests for [rememberSnapshotter]: the snapshotter is created from the given
 * parameters and options block, with the init block applied once, the instance is remembered
 * across recompositions, and the snapshotter is destroyed when the composable leaves the
 * composition.
 */
@OptIn(MapboxExperimental::class)
public class RememberSnapshotterTest {

  @get:Rule
  public val composeTestRule: ComposeContentTestRule = createComposeRule()

  @Test
  public fun testInitAppliedOnceAndSnapshotterRememberedAcrossRecomposition() {
    var initCount = 0
    var recomposeTrigger by mutableStateOf(0)
    val instances = mutableListOf<Snapshotter>()

    composeTestRule.setContent {
      // read the trigger so that this content lambda recomposes when it changes
      @Suppress("UNUSED_EXPRESSION")
      recomposeTrigger
      // The core snapshotter stores the size as a whole number of size / pixelRatio units, so
      // the size read back is rounded (128 at a density of 2.75 reads back as 129.25). A pixel
      // ratio of 1 keeps the round trip exact on any device. Setting it in the options block also
      // checks that the block runs after the default pixel ratio is set.
      val snapshotter = rememberSnapshotter(
        size = Size(SIZE_PX, SIZE_PX),
        options = { pixelRatio(1f) },
      ) {
        initCount++
        setStyleUri(Style.MAPBOX_STREETS)
      }
      instances.add(snapshotter)
    }
    composeTestRule.runOnIdle { recomposeTrigger = 1 }
    composeTestRule.waitForIdle()

    assertTrue("Expected at least one recomposition", instances.size >= 2)
    instances.forEach { assertSame(instances.first(), it) }
    assertEquals(1, initCount)

    // the snapshotter is used on the main thread
    composeTestRule.runOnIdle {
      val snapshotter = instances.first()
      assertEquals(Style.MAPBOX_STREETS, snapshotter.getStyleUri())
      assertEquals(Size(SIZE_PX, SIZE_PX), snapshotter.getSize())
    }
  }

  @Test
  public fun testSnapshotterDestroyedWhenLeavingComposition() {
    var showSnapshotter by mutableStateOf(true)
    var snapshotter: Snapshotter? = null

    composeTestRule.setContent {
      if (showSnapshotter) {
        snapshotter = rememberSnapshotter(size = Size(SIZE_PX, SIZE_PX)) {
          setStyleUri(Style.MAPBOX_STREETS)
        }
      }
    }
    composeTestRule.waitForIdle()
    assertNotNull(snapshotter)
    // the snapshotter is used on the main thread
    composeTestRule.runOnIdle {
      assertEquals(Style.MAPBOX_STREETS, snapshotter!!.getStyleUri())
    }

    composeTestRule.runOnIdle { showSnapshotter = false }
    composeTestRule.waitForIdle()

    // leaving the composition destroys the snapshotter: its methods now throw
    // IllegalStateException and awaitSnapshot() fails with SnapshotException
    val methodError = composeTestRule.runOnIdle {
      runCatching { snapshotter!!.getStyleUri() }.exceptionOrNull()
    }
    assertTrue(
      "Expected IllegalStateException after the snapshotter left the composition",
      methodError is IllegalStateException
    )
    assertEquals("This snapshotter was already destroyed.", methodError?.message)
    try {
      // awaitSnapshot() can be called from any thread: it switches to the main thread itself
      runBlocking { snapshotter!!.awaitSnapshot() }
      fail("Expected SnapshotException after the snapshotter left the composition")
    } catch (e: SnapshotException) {
      assertEquals("This snapshotter was already destroyed.", e.message)
    }
  }

  private companion object {
    private const val SIZE_PX = 128f
  }
}