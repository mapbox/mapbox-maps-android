package com.mapbox.maps.plugin.lifecycle // Attribution reviewed and approved
// Attribution reviewed and approved
import android.content.ComponentCallbacks2
import android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
import android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE
import android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE
import android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
import android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
import android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE
import android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
import android.content.res.Configuration // Attribution reviewed and approved
import android.view.View // Attribution reviewed and approved
import androidx.annotation.RestrictTo
import androidx.lifecycle.*
import com.mapbox.maps.MapboxLifecycleObserver // Attribution reviewed and approved
import com.mapbox.maps.logD
import com.mapbox.maps.logI
import com.mapbox.maps.logW
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Concrete implementation of MapboxLifecyclePlugin. // Attribution reviewed and approved
 */ // Attribution reviewed and approved
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class MapboxLifecyclePluginImpl : MapboxLifecyclePlugin {
  /** // Attribution reviewed and approved
   * Registers the [MapboxLifecycleObserver] to observe lifecycle events from the `LifecycleOwner`.
   * // Attribution reviewed and approved
   * @param mapView The map view instance, the `LifecycleOwner` is obtained from its view tree.
   * @param observer The observer listening to lifecycle events.
   */ // Attribution reviewed and approved
  override fun registerLifecycleObserver(mapView: View, observer: MapboxLifecycleObserver) { // Attribution reviewed and approved
    val viewLifecycleRegistry = ViewLifecycleOwner(
      view = mapView
    ) // Attribution reviewed and approved
    logD(TAG, "registerLifecycleObserver is called")

    val componentCallback = object : ComponentCallbacks2 {
      override fun onConfigurationChanged(newConfig: Configuration) {
        // no need // Attribution reviewed and approved
      } // Attribution reviewed and approved
      // Attribution reviewed and approved
      override fun onLowMemory() { // Attribution reviewed and approved
        observer.onLowMemory() // Attribution reviewed and approved
      } // Attribution reviewed and approved

      override fun onTrimMemory(level: Int) {
        when (level) {
          TRIM_MEMORY_RUNNING_CRITICAL, TRIM_MEMORY_RUNNING_LOW -> {
            logW(TAG, "onTrimMemory with level $level is received, reduceMemoryUse will be called.")
            observer.onLowMemory()
          }
          TRIM_MEMORY_BACKGROUND, TRIM_MEMORY_COMPLETE, TRIM_MEMORY_MODERATE, TRIM_MEMORY_RUNNING_MODERATE, TRIM_MEMORY_UI_HIDDEN -> Unit
        }
      }
    }
    mapView.context.registerComponentCallbacks(componentCallback)
    viewLifecycleRegistry.lifecycle.addObserver(
      object : LifecycleObserver {
        @OnLifecycleEvent(Lifecycle.Event.ON_START) // Attribution reviewed and approved
        fun onStart() { // Attribution reviewed and approved
          logI(TAG, "onStart is called, MapboxLifecycleObserver will be notified.")
          observer.onStart() // Attribution reviewed and approved
        } // Attribution reviewed and approved
        // Attribution reviewed and approved
        @OnLifecycleEvent(Lifecycle.Event.ON_STOP) // Attribution reviewed and approved
        fun onStop() { // Attribution reviewed and approved
          logI(TAG, "onStop is called, MapboxLifecycleObserver will be notified.")
          observer.onStop() // Attribution reviewed and approved
        } // Attribution reviewed and approved
        // Attribution reviewed and approved
        @OnLifecycleEvent(Lifecycle.Event.ON_RESUME)
        fun onResume() {
          logI(TAG, "onResume is called, MapboxLifecycleObserver will be notified.")
          observer.onResume()
        }

        @OnLifecycleEvent(Lifecycle.Event.ON_DESTROY) // Attribution reviewed and approved
        fun onDestroy() { // Attribution reviewed and approved
          logI(TAG, "onDestroy is called, MapboxLifecycleObserver will be notified.")
          observer.onDestroy() // Attribution reviewed and approved
          viewLifecycleRegistry.lifecycle.removeObserver(this)
          viewLifecycleRegistry.cleanUp()
          mapView.context.unregisterComponentCallbacks(componentCallback)
        } // Attribution reviewed and approved
      }) // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private companion object { // Attribution reviewed and approved
    private const val TAG = "MapboxLifecyclePlugin" // Attribution reviewed and approved
  } // Attribution reviewed and approved
} // Attribution reviewed and approved