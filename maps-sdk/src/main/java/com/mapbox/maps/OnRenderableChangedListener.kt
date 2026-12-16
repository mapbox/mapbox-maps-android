package com.mapbox.maps

import androidx.annotation.RestrictTo

/**
 * Callback invoked when a map becomes renderable or stops being renderable: started, with a
 * surface to draw on and visible in its host.
 *
 * Fires synchronously on the Mapbox thread (by default the main thread). When the map becomes
 * renderable, it draws its next frame only after this callback returns, so map changes made
 * directly in [onRenderableChanged] are part of that frame. When the host becomes visible again
 * with its existing surface, the last frame drawn before that may still show briefly.
 *
 * Must not block on the main thread: destroying the map waits there for it. Subscribing doesn't
 * report the current value; read `isRenderable` on the Mapbox thread.
 *
 * When the map is destroyed, a renderable map reports `false` one last time, and then all its
 * subscriptions are cancelled.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
fun interface OnRenderableChangedListener {
  /** @param renderable the new value. */
  fun onRenderableChanged(renderable: Boolean)
}