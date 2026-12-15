package com.mapbox.maps.threading

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import androidx.annotation.RestrictTo
import com.mapbox.common.mapboxThreadProvider
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.logW

/**
 * Experimental controller singleton allowing to use background thread for all Mapbox animations.
 * Most likely should not be used directly, calling [useBackgroundThread] should do all the work.
 *
 * By default all Mapbox animations run on the Mapbox thread. That is the Android Main thread unless a
 * `MapboxThreadProvider` makes it a background thread. [useBackgroundThread] only has an effect when the Mapbox
 * thread is the Android Main thread.
 *
 * Following Mapbox plugins are updated to make use of background animation thread:
 *  - plugin-locationcomponent
 *  - plugin-animation
 *  - plugin-viewport
 *
 *  Switching between [useBackgroundThread] and [useMainThread] could be done at any point in runtime.
 *
 *  Using this class is extremely unsafe and error prone, it should be used in very specific use-cases!
 *  Even when it's essential to use it (for example Android Auto use-case on specific devices when locking the device)
 *  it would be safer to use the Mapbox thread as much as possible and switch to background thread
 *  only when it's needed.
 */
@MapboxExperimental
object AnimationThreadController {

  /**
   * Indicates if background thread is used now to run Mapbox animators.
   */
  @Volatile
  var usingBackgroundThread = false
    private set

  /**
   * Whether the calling thread is the background animation thread started by [useBackgroundThread].
   */
  @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
  fun isOnBackgroundAnimationThread(): Boolean =
    usingBackgroundThread && (Looper.myLooper() == backgroundAnimationThread?.looper)

  @PublishedApi
  internal var backgroundAnimationThread: HandlerThread? = null
    private set
  @PublishedApi
  internal var backgroundAnimationHandler: Handler? = null
    private set

  /**
   * Spawn new animation [HandlerThread] that will be used for all Mapbox animators.
   * If animation thread is already running - function is no-op.
   *
   * Also a no-op, with a warning, when a `MapboxThreadProvider` runs the Mapbox thread off the Android Main
   * thread: Mapbox animators already run on that thread then.
   *
   * Behaviour is undefined if any animators are running when this method is called.
   */
  fun useBackgroundThread() {
    if (usingBackgroundThread) {
      return
    }
    // Only checks whether the Mapbox thread is main. getOrCreate() returns the thread the provider
    // already created at SDK startup; this class never runs anything on it.
    @OptIn(com.mapbox.annotation.MapboxExperimental::class)
    if (mapboxThreadProvider.getOrCreate().handler.looper != Looper.getMainLooper()) {
      logW(TAG, "useBackgroundThread is ignored: Mapbox animators already run on the Mapbox thread, which is not the main thread.")
      return
    }
    usingBackgroundThread = true
    backgroundAnimationThread?.quit()
    backgroundAnimationThread = HandlerThread(BACKGROUND_ANIMATION_THREAD_NAME).apply {
      start()
      backgroundAnimationHandler = Handler(looper)
    }
  }

  /**
   * Execute [function] on animator thread.
   *
   * If called after [useBackgroundThread] from background animator thread - will be executed immediately in the same callchain
   * otherwise will be posted on background animator thread explicitly.
   *
   * Otherwise executed immediately in the same callchain. The caller must then be on the Mapbox thread, where the
   * animators run.
   */
  // Inlined so a call site that captures locals (most of them) doesn't allocate a closure for
  // function on the common path.
  inline fun jumpToAnimatorThreadIfNeeded(crossinline function: () -> Unit) {
    if (usingBackgroundThread) {
      if (Looper.myLooper() == backgroundAnimationThread?.looper) {
        function.invoke()
      } else backgroundAnimationHandler?.let { backgroundHandler ->
        backgroundHandler.post { function.invoke() }
      } ?: logW(TAG, "useBackgroundThread was called but handler is null, animator event is skipped!")
    } else {
      function.invoke()
    }
  }

  /**
   * If [useBackgroundThread] was called beforehand - kill background animator thread
   * and run all Mapbox animators on the Mapbox thread again. Otherwise function is no-op.
   *
   * Behaviour is undefined if any animators are running when this method is called.
   */
  fun useMainThread() {
    if (usingBackgroundThread) {
      backgroundAnimationHandler?.removeCallbacksAndMessages(null)
      backgroundAnimationThread?.quit()
      usingBackgroundThread = false
      backgroundAnimationThread = null
      backgroundAnimationHandler = null
    }
  }

  @PublishedApi
  internal const val TAG = "AnimThreadController"
  private const val BACKGROUND_ANIMATION_THREAD_NAME = "MapboxAnimThread"
}