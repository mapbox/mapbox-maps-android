package com.mapbox.maps.plugin.animation

import android.animation.AnimatorSet
import com.mapbox.maps.MapThreadChecker
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HighLevelAnimatorSetTest {

  @Test
  fun `cancel checks the thread`() {
    val threadChecker = mockk<MapThreadChecker>(relaxed = true)

    HighLevelAnimatorSet(owner = null, animatorSet = AnimatorSet(), threadChecker = threadChecker).cancel()

    verify(exactly = 1) { threadChecker.throwIfNotMainThread() }
  }
}