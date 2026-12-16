package com.mapbox.maps

import android.view.MotionEvent
import androidx.annotation.MainThread
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import com.mapbox.common.Cancelable
import com.mapbox.common.MapboxOptions
import com.mapbox.common.MapboxThread
import com.mapbox.common.MapboxTracing
import com.mapbox.common.mapboxThreadProvider
import com.mapbox.common.runOrDispatch
import com.mapbox.maps.plugin.DisabledPlugin
import com.mapbox.maps.plugin.InvalidViewPluginHostException
import com.mapbox.maps.plugin.MapPlugin
import com.mapbox.maps.plugin.MapPluginRegistry
import com.mapbox.maps.plugin.Plugin
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_ANNOTATION_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_ATTRIBUTION_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_CAMERA_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_COMPASS_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_CONSOLIDATED_ATTRIBUTION_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_GESTURES_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_INDOOR_SELECTOR_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_LIFECYCLE_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_LOCATION_COMPONENT_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_LOGO_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_MAP_OVERLAY_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_SCALEBAR_PLUGIN_ID
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_VIEWPORT_PLUGIN_ID
import com.mapbox.maps.plugin.PluginDisabledException
import com.mapbox.maps.plugin.animation.CameraAnimationsPlugin
import com.mapbox.maps.plugin.animation.createCameraAnimationPlugin
import com.mapbox.maps.plugin.annotation.createAnnotationPlugin
import com.mapbox.maps.plugin.attribution.createAttributionPlugin
import com.mapbox.maps.plugin.compass.createCompassPlugin
import com.mapbox.maps.plugin.consolidatedattribution.createConsolidatedAttributionPlugin
import com.mapbox.maps.plugin.delegates.MapPluginProviderDelegate
import com.mapbox.maps.plugin.gestures.GesturesPlugin
import com.mapbox.maps.plugin.gestures.createGesturePlugin
import com.mapbox.maps.plugin.indoorselector.createIndoorSelectorPlugin
import com.mapbox.maps.plugin.lifecycle.createLifecyclePlugin
import com.mapbox.maps.plugin.locationcomponent.createLocationComponentPlugin
import com.mapbox.maps.plugin.logo.createLogoPlugin
import com.mapbox.maps.plugin.overlay.createOverlayPlugin
import com.mapbox.maps.plugin.scalebar.createScaleBarPlugin
import com.mapbox.maps.plugin.viewport.createViewportPlugin
import com.mapbox.maps.renderer.MapboxRenderer
import com.mapbox.maps.renderer.OnFpsChangedListener
import com.mapbox.maps.renderer.OnMaximumFpsChangedListener
import com.mapbox.maps.renderer.RenderThreadStatsRecorder
import com.mapbox.maps.renderer.RendererSetupErrorListener
import com.mapbox.maps.renderer.widget.Widget
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet

@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class MapController : MapPluginProviderDelegate, MapControllable {

  private val mapboxThread: MapboxThread
  internal val renderer: MapboxRenderer
  private val nativeObserver: NativeObserver
  private val mapInitOptions: MapInitOptions
  private val nativeMap: NativeMapImpl
  private val _mapboxMap: MapboxMap
  private val pluginRegistry: MapPluginRegistry
  private val styleDataLoadedCallback: StyleDataLoadedCallback

  // Mapbox thread only: setMaximumFps/clearMaximumFps check the thread, and the maximumFps getter
  // and the listeners are documented for it, so this field is only touched on that thread. No
  // synchronization needed.
  private var cachedMaximumFps: Int? = null

  private val maximumFpsListeners =
    CopyOnWriteArrayList<OnMaximumFpsChangedListener>()

  // Main-thread only: the host view, the renderer surface callbacks and the lifecycle methods
  // update these there. renderableOnMainThread is their last result, so unchanged inputs don't hop
  // again.
  @get:MainThread @set:MainThread
  private var hostVisible = true

  @get:MainThread @set:MainThread
  private var surfaceAvailable = false

  @get:MainThread @set:MainThread
  private var renderableOnMainThread = false
  private val renderableListeners = CopyOnWriteArrayList<OnRenderableChangedListener>()

  /**
   * True while the map is started, has a surface to draw on and its host reports it as visible.
   * Mapbox thread only: it changes there, in the same step that notifies the listeners of
   * [subscribeRenderableChanged].
   */
  internal var isRenderable: Boolean = false
    get() {
      mapboxMap.threadChecker.throwIfNotMainThread()
      return field
    }
    private set

  internal fun subscribeRenderableChanged(listener: OnRenderableChangedListener): Cancelable {
    mapboxMap.threadChecker.throwIfNotMainThread()
    renderableListeners.add(listener)
    return Cancelable { renderableListeners.remove(listener) }
  }

  /**
   * Called by the host view when its aggregated visibility changes. Hosts that cannot tell
   * (e.g. [MapSurface]) never call it, so the map stays visible for them.
   */
  @MainThread
  internal fun setHostVisible(visible: Boolean) {
    hostVisible = visible
    updateRenderable()
  }

  @MainThread
  internal fun setSurfaceAvailable(available: Boolean) {
    surfaceAvailable = available
    updateRenderable()
  }

  @MainThread
  private fun updateRenderable() {
    val renderable =
      lifecycleState == LifecycleState.STATE_STARTED && surfaceAvailable && hostVisible
    if (renderable == renderableOnMainThread) {
      return
    }
    renderableOnMainThread = renderable
    // The native map, the listeners and isRenderable belong to the Mapbox thread; with the default
    // provider this runs inline. No need to wait: when becoming renderable, the renderer draws nothing
    // until publishRenderable ends.
    if (renderable) {
      // Only becoming renderable holds frames back: a hidden map must keep drawing, because size
      // changes, map loaded and idle events, and snapshots all need rendered frames.
      renderer.beginRenderablePublish()
    }
    mapboxThread.dispatcher.runOrDispatch { publishRenderable(renderable) }
  }

  private fun publishRenderable(renderable: Boolean) {
    try {
      isRenderable = renderable
      // Listeners run synchronously, so map changes they make when the map becomes renderable are
      // pending in the native map once this loop returns.
      renderableListeners.forEach { it.onRenderableChanged(renderable) }
      if (renderable) {
        // Build the render state from those pending changes now instead of on the next loop
        // iteration, so the first frame drawn after this does not show the state from before.
        nativeMap.scheduleRepaint()
      }
    } finally {
      // Even if a listener throws, so the renderer does not stay held back.
      if (renderable) {
        renderer.endRenderablePublish()
      }
    }
  }

  @OptIn(com.mapbox.annotation.MapboxExperimental::class)
  private val cameraChangedCoalescedCallback: CameraChangedCoalescedCallback
  private val cancelableSubscriberSet = CopyOnWriteArraySet<Cancelable>()

  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal var lifecycleState: LifecycleState = LifecycleState.STATE_STOPPED
  private var style: Style? = null

  private var styleRequest: Cancelable? = null

  private var contextMode: ContextMode? = null

  override val mapboxMap: MapboxMap
    get() = _mapboxMap

  @OptIn(MapboxExperimental::class, com.mapbox.annotation.MapboxExperimental::class)
  constructor(
    renderer: MapboxRenderer,
    mapInitOptions: MapInitOptions,
    mapName: String,
    mapboxThread: MapboxThread,
    threadChecker: MapThreadChecker,
  ) {
    if (MapboxOptions.accessToken.isBlank()) {
      throw MapboxConfigurationException()
    }

    this.mapboxThread = mapboxThread
    this.renderer = renderer
    this.mapInitOptions = mapInitOptions
    this.contextMode = mapInitOptions.mapOptions.contextMode
    this.nativeMap = MapProvider.getNativeMapWrapper(
      mapInitOptions,
      renderer,
      mapboxThread
    )
    this.nativeObserver = NativeObserver(nativeMap)
    this._mapboxMap =
      MapProvider.getMapboxMap(
        nativeMap,
        nativeObserver,
        mapInitOptions.mapOptions.pixelRatio,
        mapName,
        mapboxThread,
        threadChecker,
      )
    this.mapboxMap.renderHandler = renderer.renderThread.renderHandlerThread.handler
    this.pluginRegistry = MapProvider.getMapPluginRegistry(
      mapboxMap,
      this,
      MapProvider.getMapTelemetryInstance(
        mapInitOptions.context,
        mapInitOptions.uiFramework,
      ),
      MapProvider.getMapGeofencingConsent(),
    )
    this.cameraChangedCoalescedCallback = CameraChangedCoalescedCallback {
      pluginRegistry.onCameraMove(it.cameraState)
    }
    this.styleDataLoadedCallback = StyleDataLoadedCallback { eventData ->
      if (eventData.type == StyleDataLoadedType.STYLE) {
        styleRequest?.cancel()
        styleRequest = mapboxMap.whenStyleReady { style ->
          this.style = style
          pluginRegistry.onStyleChanged(style)
        }
      }
    }
    renderer.setMap(nativeMap)
    renderer.setSurfaceAvailabilityListener(::setSurfaceAvailable)
    this.mapInitOptions.cameraOptions?.let {
      mapboxMap.setCamera(it)
    }

    _mapboxMap.initializeAccessibility(mapInitOptions.context)
  }

  @OptIn(com.mapbox.annotation.MapboxExperimental::class)
  @VisibleForTesting(otherwise = VisibleForTesting.NONE)
  constructor(
    renderer: MapboxRenderer,
    nativeObserver: NativeObserver,
    mapInitOptions: MapInitOptions,
    contextMode: ContextMode?,
    nativeMap: NativeMapImpl,
    mapboxMap: MapboxMap,
    pluginRegistry: MapPluginRegistry,
    onStyleLoadingFinishedListener: StyleDataLoadedCallback
  ) {
    this.mapboxThread = mapboxThreadProvider.getOrCreate()
    this.renderer = renderer
    this.nativeObserver = nativeObserver
    this.mapInitOptions = mapInitOptions
    this.contextMode = contextMode
    this.nativeMap = nativeMap
    this._mapboxMap = mapboxMap
    this.pluginRegistry = pluginRegistry
    this.cameraChangedCoalescedCallback = CameraChangedCoalescedCallback {
      pluginRegistry.onCameraMove(it.cameraState)
    }
    this.styleDataLoadedCallback = onStyleLoadingFinishedListener
  }

  fun getNativeMap(): NativeMapImpl {
    return nativeMap
  }

  /**
   * Returns a [MapboxMap] object that can be used to interact with the map.
   *
   * @return [MapboxMap] object to interact with the map.
   */
  @Deprecated(
    "This method is deprecated, and will be removed in next major release. Use [mapboxMap] property instead.",
    replaceWith = ReplaceWith("mapboxMap")
  )
  // Hide it from Java. They will use [mapboxMap] property getter above. Moreover, mangle the name
  // in Java to avoid "platform declaration clash".
  @JvmSynthetic @JvmName("getMapboxMapDeprecated")
  fun getMapboxMap(): MapboxMap = mapboxMap

  override fun onStart() {

    if (lifecycleState == LifecycleState.STATE_STARTED) {
      return
    }
    lifecycleState = LifecycleState.STATE_STARTED
    updateRenderable()

    mapboxThread.dispatcher.runOrDispatch {
      mapboxMap.style?.let {
        if (it != style) {
          style = it
          pluginRegistry.onStyleChanged(it)
        }
      }
      nativeObserver.apply {
        cancelableSubscriberSet.add(subscribeCameraChangedCoalesced(cameraChangedCoalescedCallback))
        cancelableSubscriberSet.add(subscribeStyleDataLoaded(styleDataLoadedCallback))
      }
      renderer.onStart()
      if (!mapboxMap.isStyleLoadInitiated) {
        // Load the style in mapInitOptions if no style has loaded yet.
        mapInitOptions.styleUri?.let {
          mapboxMap.loadStyle(it)
        }
      }
      pluginRegistry.onStart()
    }
  }

  override fun onStop() {
    if (lifecycleState == LifecycleState.STATE_STOPPED) {
      return
    }
    lifecycleState = LifecycleState.STATE_STOPPED
    updateRenderable()

    // Same hop as onStart so both bodies (and onDestroy's runAndWait) run in FIFO order on
    // mapboxThread; otherwise a stop right after a start could pause before the queued resume.
    mapboxThread.dispatcher.runOrDispatch {
      cancelableSubscriberSet.forEach {
        it.cancel()
      }
      cancelableSubscriberSet.clear()
      renderer.onStop()
      pluginRegistry.onStop()
    }
  }

  override fun onResume() {
    renderer.onResume()
  }

  override fun onDestroy() {
    if (lifecycleState == LifecycleState.STATE_DESTROYED) {
      return
    }
    lifecycleState = LifecycleState.STATE_DESTROYED
    updateRenderable()

    // The renderer outlives this controller, so drop its reference to us; done on the main
    // thread, where the renderer calls the listener.
    renderer.setSurfaceAvailabilityListener(null)

    // This method is always called from Android's real main/UI thread (Activity/Fragment lifecycle
    // contract), so hop and wait: callers expect the map, renderer and plugins to be fully
    // destroyed when it returns, as they were before the Mapbox thread existed.
    @OptIn(com.mapbox.annotation.MapboxExperimental::class)
    mapboxThread.runAndWait {
      // FIFO after the final update posted above. A destroyed map reports nothing more, so drop the
      // listeners instead of retaining their owners.
      renderableListeners.clear()
      styleRequest?.cancel()
      styleRequest = null
      pluginRegistry.onDestroy()
      nativeObserver.onDestroy()
      renderer.onDestroy()
      mapboxMap.onDestroy()
    }
    this.style = null
  }

  override fun onLowMemory() {
    // Same hop as onStart and onStop: the low-memory callback arrives on main, and the native
    // map belongs to mapboxThread.
    mapboxThread.dispatcher.runOrDispatch {
      mapboxMap.reduceMemoryUse()
    }
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    return pluginRegistry.onTouch(event)
  }

  override fun onGenericMotionEvent(event: MotionEvent): Boolean {
    return pluginRegistry.onGenericMotionEvent(event)
  }

  override fun onSizeChanged(w: Int, h: Int) {
    mapboxThread.dispatcher.runOrDispatch {
      // we could not reliably check here if new dimensions differ from
      // current ones due to different threads so we always set flag to false
      // and set it to true below
      nativeMap.sizeSet = false
      renderer.queueRenderEvent {
        renderer.onSurfaceChanged(w, h)
        // Map.setSize might not be called if dimensions are the same
        // so we need to make sure we set `sizeSet = true` explicitly
        nativeMap.sizeSet = true
      }
      pluginRegistry.onSizeChanged(w, h)
    }
  }

  override fun queueEvent(event: Runnable, needRender: Boolean) {
    if (needRender) {
      renderer.queueRenderEvent(event)
    } else {
      renderer.queueNonRenderEvent(event)
    }
  }

  override fun snapshot() = renderer.snapshot()

  override fun snapshot(listener: MapView.OnSnapshotReady) {
    renderer.snapshot(listener)
  }

  internal val maximumFps: Int? get() = cachedMaximumFps

  override fun setMaximumFps(fps: Int) {
    mapboxMap.threadChecker.throwIfNotMainThread()
    if (cachedMaximumFps != fps) {
      cachedMaximumFps = fps
      renderer.setMaximumFps(fps)
      maximumFpsListeners.forEach { it.onMaximumFpsChanged(fps) }
    }
  }

  internal fun clearMaximumFps() {
    mapboxMap.threadChecker.throwIfNotMainThread()
    if (cachedMaximumFps != null) {
      cachedMaximumFps = null
      renderer.clearMaximumFps()
      maximumFpsListeners.forEach { it.onMaximumFpsChanged(null) }
    }
  }

  internal fun addOnMaximumFpsChangedListener(listener: OnMaximumFpsChangedListener) {
    maximumFpsListeners.add(listener)
  }

  internal fun removeOnMaximumFpsChangedListener(listener: OnMaximumFpsChangedListener) {
    maximumFpsListeners.remove(listener)
  }

  override fun setOnFpsChangedListener(listener: OnFpsChangedListener) {
    renderer.setOnFpsChangedListener(listener)
  }

  @MapboxExperimental
  override val renderThreadStatsRecorder: RenderThreadStatsRecorder
    get() = renderer.renderThread.renderThreadStatsRecorder

  @OptIn(MapboxExperimental::class)
  override fun addWidget(widget: Widget) {
    if (contextMode != ContextMode.SHARED) {
      throw RuntimeException("Map view or map surface must be init with MapInitOptions.mapOptions.contextMode = ContextMode.SHARED when using widgets!")
    }
    widget.setTriggerRepaintAction {
      renderer.scheduleRepaint()
    }
    renderer.renderThread.addWidget(widget)
    renderer.scheduleRepaint()
  }

  @OptIn(MapboxExperimental::class)
  override fun removeWidget(widget: Widget): Boolean {
    val wasRemoved = renderer.renderThread.removeWidget(widget)
    if (wasRemoved) {
      renderer.scheduleRepaint()
    }
    return wasRemoved
  }

  override fun addRendererSetupErrorListener(rendererSetupErrorListener: RendererSetupErrorListener) {
    renderer.renderThread.renderHandlerThread.post {
      renderer.renderThread.addRendererStateListener(rendererSetupErrorListener)
    }
  }

  override fun removeRendererSetupErrorListener(rendererSetupErrorListener: RendererSetupErrorListener) {
    renderer.renderThread.renderHandlerThread.post {
      renderer.renderThread.removeRendererStateListener(rendererSetupErrorListener)
    }
  }

  internal fun setScreenRefreshRate(refreshRate: Int) {
    if (refreshRate <= 0) {
      logW(TAG, "Invalid refresh rate $refreshRate. It must be positive!")
      return
    }
    renderer.renderThread.setScreenRefreshRate(refreshRate)
  }

  //
  // Plugin API
  //

  override fun <T : MapPlugin> getPlugin(id: String): T? = pluginRegistry.getPlugin<T?>(id)
    .also { plugin ->
      if (plugin is DisabledPlugin) {
        throw PluginDisabledException(plugin.message)
      }
    }

  fun createPlugin(
    mapView: MapView?,
    plugin: Plugin
  ) = pluginRegistry.createPlugin(mapView, mapInitOptions, plugin)

  fun removePlugin(id: String) = pluginRegistry.removePlugin(id)

  fun initializePlugins(
    options: MapInitOptions,
    mapView: MapView? = null,
  ) {
    for (plugin in options.plugins) {
      MapboxTracing.traceSync({ "$MAPS_SDK_TRACE_PREFIX createPlugin: ${plugin.id}" }) {
        try {
          val pluginObject = plugin.instance ?: when (plugin.id) {
            MAPBOX_GESTURES_PLUGIN_ID -> {
              createGesturePlugin(options.context, options.attrs, options.mapOptions.pixelRatio)
            }
            MAPBOX_CAMERA_PLUGIN_ID -> {
              createCameraAnimationPlugin()
            }
            MAPBOX_ANNOTATION_PLUGIN_ID -> {
              createAnnotationPlugin()
            }
            MAPBOX_COMPASS_PLUGIN_ID -> {
              createCompassPlugin()
            }
            MAPBOX_ATTRIBUTION_PLUGIN_ID -> {
              createAttributionPlugin()
            }
            MAPBOX_CONSOLIDATED_ATTRIBUTION_PLUGIN_ID -> {
              createConsolidatedAttributionPlugin()
            }
            MAPBOX_LIFECYCLE_PLUGIN_ID -> {
              createLifecyclePlugin()
            }
            MAPBOX_LOCATION_COMPONENT_PLUGIN_ID -> {
              createLocationComponentPlugin()
            }
            MAPBOX_LOGO_PLUGIN_ID -> {
              createLogoPlugin()
            }
            MAPBOX_MAP_OVERLAY_PLUGIN_ID -> {
              createOverlayPlugin()
            }
            MAPBOX_SCALEBAR_PLUGIN_ID -> {
              createScaleBarPlugin()
            }
            MAPBOX_VIEWPORT_PLUGIN_ID -> {
              createViewportPlugin()
            }
            MAPBOX_INDOOR_SELECTOR_PLUGIN_ID -> {
              createIndoorSelectorPlugin()
            }
            else -> {
              throw MapboxConfigurationException("Custom non Mapbox plugins must have non-null `instance` parameter!")
            }
          }
          createPlugin(mapView, Plugin.Custom(plugin.id, pluginObject))
          if (plugin is Plugin.Mapbox) {
            when (pluginObject) {
              is CameraAnimationsPlugin -> mapboxMap.cameraAnimationsPlugin = pluginObject
              is GesturesPlugin -> mapboxMap.gesturesPlugin = pluginObject
            }
          }
        } catch (ex: NoClassDefFoundError) {
          logI(TAG, PLUGIN_MISSING_TEMPLATE.format(plugin.id))
        } catch (ex: InvalidViewPluginHostException) {
          logI(TAG, VIEW_HIERARCHY_MISSING_TEMPLATE.format(plugin))
        }
      }
    }
  }

  internal fun onAttachedToWindow(mapView: MapView) {
    pluginRegistry.onAttachedToWindow(mapView)
  }

  @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
  internal enum class LifecycleState {
    STATE_STOPPED,
    STATE_STARTED,
    STATE_DESTROYED
  }

  companion object {
    const val TAG = "MapController"
    private const val PLUGIN_MISSING_TEMPLATE =
      "Add %s plugin dependency to the classpath take automatically load the plugin implementation."
    private const val VIEW_HIERARCHY_MISSING_TEMPLATE =
      "%s plugin requires a View hierarchy to be injected, plugin is ignored."
  }
}