package com.mapbox.maps.plugin.locationcomponent.animators

import android.os.Looper
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainCoroutineDispatcher

/**
 * Real (non-mocked) [MapThreadDelegate] bound to the Robolectric main looper, exposing just
 * [looper] and [dispatcher] since that's all [PuckAnimator] and friends use. A mockk mock is
 * deliberately avoided here: mockk's spy verification re-invokes the real, wrapped method during
 * `verify { spiedAnimator.animate(...) }`, which re-enters `runOrDispatch` and calls back into
 * the mock while mockk's call recorder for a *different* mock is still active, corrupting it.
 * A plain object sidesteps that entirely.
 */
@OptIn(MapboxExperimental::class)
internal class FakeMapThreadDelegate : MapThreadDelegate {
  override val looper: Looper = Looper.getMainLooper()
  override val scope: CoroutineScope get() = error("not used by these tests")
  override val immediateScope: CoroutineScope get() = error("not used by these tests")
  override val dispatcher: MainCoroutineDispatcher = Dispatchers.Main
}