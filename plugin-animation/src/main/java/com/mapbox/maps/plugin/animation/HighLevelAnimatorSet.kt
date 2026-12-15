package com.mapbox.maps.plugin.animation

import android.animation.AnimatorSet
import com.mapbox.common.Cancelable
import com.mapbox.maps.MapThreadChecker
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.threading.AnimationThreadController

internal data class HighLevelAnimatorSet(
  val owner: String?,
  val animatorSet: AnimatorSet,
  private val threadChecker: MapThreadChecker,
) : Cancelable {

  @OptIn(MapboxExperimental::class)
  override fun cancel() {
    // The background animation thread is allowed too, as for CameraAnimator.
    if (!AnimationThreadController.isOnBackgroundAnimationThread()) {
      threadChecker.throwIfNotMainThread()
    }
    AnimationThreadController.jumpToAnimatorThreadIfNeeded {
      animatorSet.cancel()
    }
  }
}