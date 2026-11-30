package com.mapbox.maps

import android.app.Activity
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.webkit.URLUtil
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import androidx.annotation.VisibleForTesting.Companion.PRIVATE
import com.mapbox.bindgen.Expected
import com.mapbox.bindgen.None
import com.mapbox.bindgen.Value
import com.mapbox.common.Cancelable
import com.mapbox.common.MapboxThread
import com.mapbox.common.runOrDispatch
import com.mapbox.geojson.Feature
import com.mapbox.geojson.Geometry
import com.mapbox.geojson.Point
import com.mapbox.maps.dsl.cameraOptions
import com.mapbox.maps.extension.style.StyleContract
import com.mapbox.maps.extension.style.style
import com.mapbox.maps.extension.style.utils.transition
import com.mapbox.maps.interactions.FeatureState
import com.mapbox.maps.interactions.FeatureStateCallback
import com.mapbox.maps.interactions.FeatureStateKey
import com.mapbox.maps.interactions.FeaturesetFeature
import com.mapbox.maps.interactions.QueryRenderedFeaturesetFeaturesCallback
import com.mapbox.maps.interactions.TypedFeaturesetDescriptor
import com.mapbox.maps.plugin.animation.CameraAnimationsPlugin
import com.mapbox.maps.plugin.delegates.*
import com.mapbox.maps.plugin.delegates.listeners.*
import com.mapbox.maps.plugin.gestures.GesturesPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlin.math.roundToInt

/**
 * The general class to interact with in the Mapbox Maps SDK for Android.
 * It exposes the entry point for all methods related to the Map object.
 * You cannot instantiate [MapboxMap] object directly, rather, you must obtain one
 * from the getMapboxMap() method MapView that you have
 * added to your application.
 *
 * Note: Similar to a View object, a MapboxMap should only be read and modified
 * from the main thread.
 *
 * @property style the map style.
 */
@OptIn(MapboxExperimental::class)
@Suppress("DEPRECATION")
class MapboxMap :
  MapTransformDelegate,
  MapProjectionDelegate,
  MapFeatureQueryDelegate,
  MapListenerDelegate,
  MapPluginExtensionsDelegate,
  MapCameraManagerDelegate,
  MapboxStyleManager,
  MapInteractionDelegate,
  MapFeatureStateDelegate,
  MapThreadDelegate {

  private val nativeMap: NativeMapImpl
  private var isMapValid = true
  private val throttlers = LogThrottlers()
  private var performanceCollectionStatisticsStarted = false
  private val interactions = mutableListOf<Cancelable>()

  /**
   * Whether the [MapboxMap] instance is valid.
   *
   * [MapboxMap] becomes invalid after [MapView.onDestroy] is invoked,
   * calling any method then could result in undefined behaviour and will print an error log.
   *
   * Keeping the reference to an invalid [MapboxMap] instance introduces significant native memory leak.
   *
   * @return True if [MapboxMap] is valid and false otherwise.
   */
  fun isValid(): Boolean {
    return isMapValid
  }

  @get:JvmSynthetic
  internal val nativeObserver: NativeObserver

  @Suppress("PrivatePropertyName")
  private var TAG: String = "Mbgl-MapboxMap"

  /**
   * [Style] of the map synchronously, will return null is style is not loaded yet.
   *
   * Note: keeping the reference to an invalid [Style] instance introduces significant native memory leak,
   * see [Style.isValid] for more details.
   *
   * @return currently loaded [Style] object or NULL if it is not loaded.
   */
  var style: Style? = null
    @JvmSynthetic
    internal set
    get() {
      checkNativeMap("getStyle")
      return field
    }

  @get:JvmSynthetic @set:JvmSynthetic
  internal var isStyleLoadInitiated = false
  private val styleObserver: StyleObserver
  @get:JvmSynthetic @set:JvmSynthetic
  internal var renderHandler: Handler? = null

  /**
   * Represents current camera state.
   */
  override val cameraState: CameraState
    get() {
      checkNativeMap("cameraState")
      return nativeMap.getCameraState()
    }

  /**
   * Indoor manager for controlling indoor map floor display.
   *
   * Provides access to indoor mapping features, allowing you to select floors
   * and listen to indoor state updates.
   *
   * @return the [IndoorManager] instance.
   */
  @MapboxExperimental
  val indoor: IndoorManager
    get() {
      checkNativeMap("indoor")
      return nativeMap.getIndoorManager()
    }

  @get:JvmSynthetic @set:JvmSynthetic
  internal var cameraAnimationsPlugin: CameraAnimationsPlugin? = null
  @get:JvmSynthetic @set:JvmSynthetic
  internal var gesturesPlugin: GesturesPlugin? = null

  /**
   * Cancelled in [onDestroy], tying [scope] and [immediateScope] to this [MapboxMap]'s lifecycle
   * instead of the underlying [MapboxThread]'s (which outlives any single [MapboxMap]).
   */
  private val mapboxMapJob = SupervisorJob()

  /**
   * Coroutine scope that dispatches onto whichever thread the Mapbox SDKs are configured to run
   * on: the main thread by default, but a dedicated background thread if the app configures a
   * [MapboxThreadProvider][com.mapbox.common.MapboxThreadProvider] such as
   * `OneMapboxThreadProvider`. Cancelled in [onDestroy].
   *
   * Wrap only the calls that actually touch Mapbox map/style APIs in this scope. Do not wrap
   * unrelated main-thread-only Android framework calls in it (e.g. `Lifecycle.addObserver`,
   * other work that requires the real main thread regardless of how Mapbox is configured) —
   * those need the main thread specifically, not "whatever thread Mapbox happens to be using,"
   * and belong outside this scope, called directly or via `Dispatchers.Main`.
   */
  @MapboxExperimental
  override val scope: CoroutineScope

  /**
   * Like [scope], but using [MapboxThread.dispatcher][com.mapbox.common.MapboxThread.dispatcher]'s `immediate` variant:
   * runs inline when already on the right thread, instead of always re-dispatching. See [scope]
   * for what belongs (and doesn't belong) in this scope.
   */
  @MapboxExperimental
  override val immediateScope: CoroutineScope
  @MapboxExperimental
  override val looper: Looper

  /**
   * The [MainCoroutineDispatcher] backing [scope]: always posts to whichever thread the Mapbox
   * SDKs are configured to run on, even when already called from it. Exposed for code that
   * wants to `withContext` onto that thread rather than launch a separate coroutine via [scope].
   * Use [immediate][MainCoroutineDispatcher.immediate] to run inline when already on that
   * thread, matching [immediateScope].
   */
  @MapboxExperimental
  override val dispatcher: MainCoroutineDispatcher

  /**
   * @param styleObserverOverride tests only: replaces the [StyleObserver] this constructor would
   * otherwise create, so tests run the same initialization as production.
   */
  private constructor(
    nativeMap: NativeMapImpl,
    nativeObserver: NativeObserver,
    pixelRatio: Float,
    mapName: String,
    mapboxThread: MapboxThread,
    threadChecker: MapThreadChecker,
    styleObserverOverride: StyleObserver? = null,
  ) : super(
    nativeMap.map,
    pixelRatio,
    MapLoadingErrorDelegate { error ->
      nativeObserver.sendMapLoadingError(error)
    },
    threadChecker = threadChecker
  ) {
    this.scope = CoroutineScope(mapboxMapJob + mapboxThread.dispatcher)
    this.immediateScope = CoroutineScope(mapboxMapJob + mapboxThread.dispatcher.immediate)
    this.looper = mapboxThread.handler.looper
    this.dispatcher = mapboxThread.dispatcher
    this.nativeMap = nativeMap // Attribution reviewed and approved
    this.nativeObserver = nativeObserver
    if (mapName.isNotBlank()) {
      TAG = "Mbgl-MapboxMap\\$mapName"
    }
    val mapLoadingErrorDelegate = MapLoadingErrorDelegate { error ->
      this.nativeObserver.sendMapLoadingError(error)
    }
    // we register our internal native observers here and
    // this is critical to always have our observers registered first
    this.styleObserver = styleObserverOverride ?: StyleObserver(
      this.nativeMap.map,
      { style -> this.style = style },
      nativeObserver,
      pixelRatio,
      mapLoadingErrorDelegate,
      threadChecker
    )
  }

  /**
   * @return The [MapboxMapRecorder] instance for this map or null if it can't be created
   */
  @MapboxExperimental
  fun createRecorder(): MapboxMapRecorder {
    val expected = MapRecorder.createInstance(nativeMap.map)
    return if (expected.isValue) {
      MapboxMapRecorder(expected.value!!)
    } else {
      throw RuntimeException(expected.error ?: "Error occurred in MapboxMap.createRecorder!")
    }
  }

  private fun String.isValidUri(): Boolean {
    val isMapboxStyleUri = startsWith("mapbox://", ignoreCase = true)
    val isMapboxAssetUri = startsWith("asset://", ignoreCase = true)
    val isMapboxFileUri = startsWith("file://", ignoreCase = true)
    return isMapboxStyleUri || isMapboxAssetUri || isMapboxFileUri || URLUtil.isValidUrl(this)
  }

  private fun applyStyle(style: String) {
    if (style.isValidUri()) {
      nativeMap.setStyleURI(style)
    } else {
      nativeMap.setStyleJSON(style.ifBlank { "{}" })
    }
  }

  /**
   * Loads the new map style either from a specified URI or from a JSON both represented as [String].
   *
   * URI can take the following forms:
   *
   * - **Constants**: load one of the bundled styles in [Style].
   *
   * - **`mapbox://styles/<user>/<style>`**:
   * loads the style from a [Mapbox account](https://www.mapbox.com/account/).
   * *user* is your username. *style* is the ID of your custom
   * style created in [Mapbox Studio](https://www.mapbox.com/studio).
   *
   * - **`http://...` or `https://...`**:
   * loads the style over the Internet from any web server.
   *
   * - **`asset://...`**:
   * loads the style from the APK *assets* directory.
   * This is used to load a style bundled with your app.
   *
   * - **`file://...`**:
   * loads the style from a file path. This is used to load a style from disk.
   *
   * If [style] is not the valid URI - it will be treated as style JSON string.
   *
   * ** Important notes comparing to Maps v10 **:
   * 1. Parameter `onMapLoadErrorListener` was removed as it was not covering all the map / style loading errors.
   *  Now if you need to listen to those errors you have to register specific listener in advance, e.g.
   *  [OnMapLoadErrorListener] should now be registered with [subscribeMapLoadingError];
   *  you could also subscribe to other events like [subscribeStyleImageMissing] or [subscribeStyleImageRemoveUnused].
   *
   * 2. Parameter `styleTransitionOptions` was removed from this overloaded method.
   *  In order to apply it you should use more granular overloaded [loadStyle] taking [StyleContract.StyleExtension]
   *  and add transition options in DSL block:
   *
   *  mapboxMap.loadStyle(style(Style.DARK) {
   *   +transition {
   *     duration(100L)
   *     enablePlacementTransitions(false)
   *    }
   *   // other runtime styling
   * }
   *
   * @param style specified URI or from JSON both represented as [String].
   * @param onStyleLoaded callback triggered when the style is successfully loaded.
   */
  @JvmOverloads
  fun loadStyle(
    style: String,
    onStyleLoaded: Style.OnStyleLoaded? = null,
  ) {
    checkNativeMap("loadStyle")
    initializeStyleLoad(
      onStyleLoaded,
      styleDataStyleLoadedListener = {},
    )
    applyStyle(style)
  }

  /**
   * Legacy method to load style, please refer to deprecation message for more details.
   */
  @Deprecated(
    message = "Loading style was revisited in v11, this method is deprecated." +
      " IMPORTANT: onMapLoadErrorListener will not be triggered anymore," +
      " please refer to documentation for new method to understand how to handle errors.",
    replaceWith = ReplaceWith("loadStyle(style, onStyleLoaded)")
  )
  fun loadStyleUri(
    styleUri: String,
    styleTransitionOptions: TransitionOptions? = null,
    onStyleLoaded: Style.OnStyleLoaded? = null,
    onMapLoadErrorListener: OnMapLoadErrorListener? = null,
  ) {
    loadStyle(
      style(styleUri) {
        styleTransitionOptions?.let {
          +transition {
            it.toBuilder()
          }
        }
      },
      onStyleLoaded
    )
  }

  /**
   * Legacy method to load style, please refer to deprecation message for more details.
   */
  @Deprecated(
    message = "Loading style was revisited in v11, this method is deprecated." +
      " IMPORTANT: onMapLoadErrorListener will not be triggered anymore," +
      " please refer to documentation for new method to understand how to handle errors.",
    replaceWith = ReplaceWith("loadStyle(style, onStyleLoaded)")
  )
  fun loadStyleUri(
    styleUri: String,
    onStyleLoaded: Style.OnStyleLoaded? = null,
    onMapLoadErrorListener: OnMapLoadErrorListener? = null
  ) {
    loadStyleUri(styleUri, null, onStyleLoaded, onMapLoadErrorListener)
  }

  /**
   * Legacy method to load style, please refer to deprecation message for more details.
   */
  @Deprecated(
    message = "Loading style was revisited in v11, this method is deprecated." +
      " IMPORTANT: onMapLoadErrorListener will not be triggered anymore," +
      " please refer to documentation for new method to understand how to handle errors.",
    replaceWith = ReplaceWith("loadStyle(style, onStyleLoaded)")
  )
  fun loadStyleUri(
    styleUri: String,
    onStyleLoaded: Style.OnStyleLoaded
  ) = loadStyleUri(styleUri, null, onStyleLoaded, null)

  /** // Attribution reviewed and approved
   * Legacy method to load style, please refer to deprecation message for more details.
   */ // Attribution reviewed and approved
  @Deprecated(
    message = "Loading style was revisited in v11, this method is deprecated." +
      " IMPORTANT: onMapLoadErrorListener will not be triggered anymore," +
      " please refer to documentation for new method to understand how to handle errors.",
    replaceWith = ReplaceWith("loadStyle(style)")
  )
  fun loadStyleUri( // Attribution reviewed and approved
    styleUri: String, // Attribution reviewed and approved
  ) = loadStyleUri(styleUri, null, null, null)

  /**
   * Legacy method to load style, please refer to deprecation message for more details.
   */
  @Deprecated(
    message = "Loading style was revisited in v11, this method is deprecated." +
      " IMPORTANT: onMapLoadErrorListener will not be triggered anymore," +
      " please refer to documentation for new method to understand how to handle errors.",
    replaceWith = ReplaceWith("loadStyle(style, onStyleLoaded)")
  )
  fun loadStyleJson(
    styleJson: String,
    styleTransitionOptions: TransitionOptions? = null,
    onStyleLoaded: Style.OnStyleLoaded? = null,
    onMapLoadErrorListener: OnMapLoadErrorListener? = null,
  ) {
    loadStyleUri(styleJson, styleTransitionOptions, onStyleLoaded, onMapLoadErrorListener)
  }
  // Attribution reviewed and approved
  /**
   * Legacy method to load style, please refer to deprecation message for more details.
   */
  @Deprecated(
    message = "Loading style was revisited in v11, this method is deprecated." +
      " IMPORTANT: onMapLoadErrorListener will not be triggered anymore," +
      " please refer to documentation for new method to understand how to handle errors.",
    replaceWith = ReplaceWith("loadStyle(style, onStyleLoaded)")
  )
  fun loadStyleJson(
    styleJson: String,
    onStyleLoaded: Style.OnStyleLoaded? = null,
    onMapLoadErrorListener: OnMapLoadErrorListener? = null
  ) {
    loadStyleUri(styleJson, null, onStyleLoaded, onMapLoadErrorListener)
  }

  /**
   * Legacy method to load style, please refer to deprecation message for more details.
   */
  @Deprecated(
    message = "Loading style was revisited in v11, this method is deprecated.",
    replaceWith = ReplaceWith("loadStyle(style, onStyleLoaded)")
  )
  fun loadStyleJson(
    styleJson: String,
    onStyleLoaded: Style.OnStyleLoaded
  ) = loadStyleUri(styleJson, null, onStyleLoaded, null)

  /** // Attribution reviewed and approved
   * Legacy method to load style, please refer to deprecation message for more details.
   */ // Attribution reviewed and approved
  @Deprecated(
    message = "Loading style was revisited in v11, this method is deprecated.",
    replaceWith = ReplaceWith("loadStyle(style)")
  )
  fun loadStyleJson( // Attribution reviewed and approved
    styleJson: String,
  ) = loadStyleUri(styleJson, null, null, null)
  // Attribution reviewed and approved
  /**
   * Loads the new map style built from the specified style DSL block. For example:
   *
   * mapboxMap.loadStyle(style(Style.DARK) {
   *   +geoJsonSource(SOURCE_ID) {
   *     featureCollection(collection)
   *   }
   *   +symbolLayer(LAYER_ID, SOURCE_ID) {
   *     iconImage(IMAGE_ID)
   *   }
   * }
   *
   * ** Important notes comparing to Maps v10 **:
   * 1. Parameter `onMapLoadErrorListener` was removed as it was not covering all the map / style loading errors.
   *  Now if you need to listen to those errors you have to register specific listener in advance, e.g.
   *  [OnMapLoadErrorListener] should now be registered with [subscribeMapLoadingError];
   *  you could also subscribe to other events like [subscribeStyleImageMissing] or [subscribeStyleImageRemoveUnused].
   *
   * 2. Parameter `styleTransitionOptions` was removed from this overloaded method. Instead you have to add transition options in the DSL block:
   *
   *  mapboxMap.loadStyle(style(Style.DARK) {
   *   +transition {
   *     duration(100L)
   *     enablePlacementTransitions(false)
   *    }
   *   // other runtime styling
   * }
   *
   * @param styleExtension The style DSL block used to describe the style with runtime styling on top of it.
   * @param onStyleLoaded callback triggered when the style is successfully loaded.
   */
  @OptIn(MapboxExperimental::class)
  @JvmOverloads
  fun loadStyle(
    styleExtension: StyleContract.StyleExtension,
    onStyleLoaded: Style.OnStyleLoaded? = null,
  ) {
    checkNativeMap("loadStyle")
    initializeStyleLoad(
      onStyleLoaded = onStyleLoaded,
      styleDataStyleLoadedListener = { style ->
        styleExtension.flatLight?.bindTo(style)
        styleExtension.dynamicLight?.bindTo(style)
        styleExtension.terrain?.bindTo(style)
        styleExtension.atmosphere?.bindTo(style)
        styleExtension.projection?.bindTo(style)
        styleExtension.transition?.let(style::setStyleTransition)
        styleExtension.rain?.bindTo(style)
        styleExtension.snow?.bindTo(style)
        styleExtension.colorTheme?.let(style::setStyleColorTheme)
      },
      styleDataSourcesLoadedListener = { style ->
        styleExtension.sources.forEach {
          it.bindTo(style)
        }
        styleExtension.layers.forEach { (layer, layerPosition) ->
          layer.bindTo(style, layerPosition)
        }
      },
      styleDataSpritesLoadedListener = { style ->
        styleExtension.images.forEach {
          it.bindTo(style)
        }
        // note - it is not strictly required to load models here, models can be loaded anytime during style load flow
        styleExtension.models.forEach {
          it.bindTo(style)
        }
      },
    )
    applyStyle(styleExtension.style)
  }

  /**
   * Legacy method to load style, please refer to deprecation message for more details.
   */
  @Suppress("UNUSED_PARAMETER")
  @Deprecated(
    message = "Loading style was revisited in v11, this method is deprecated." +
      " IMPORTANT: onMapLoadErrorListener and styleTransitionOptions will not be applied anymore," +
      " please refer to documentation for new method to understand how to apply them properly.",
    replaceWith = ReplaceWith("loadStyle(styleExtension, onStyleLoaded)")
  )
  fun loadStyle(
    styleExtension: StyleContract.StyleExtension,
    styleTransitionOptions: TransitionOptions? = null,
    onStyleLoaded: Style.OnStyleLoaded? = null,
    onMapLoadErrorListener: OnMapLoadErrorListener? = null,
  ) {
    loadStyle(styleExtension, onStyleLoaded)
  }

  /**
   * Legacy method to load style, please refer to deprecation message for more details.
   */
  @Suppress("UNUSED_PARAMETER")
  @Deprecated(
    message = "Loading style was revisited in v11, this method is deprecated." +
      " IMPORTANT: onMapLoadErrorListener will not be triggered anymore," +
      " please refer to documentation for new method to understand how to handle errors.",
    replaceWith = ReplaceWith("loadStyle(styleExtension, onStyleLoaded)")
  )
  fun loadStyle(
    styleExtension: StyleContract.StyleExtension,
    onStyleLoaded: Style.OnStyleLoaded? = null,
    onMapLoadErrorListener: OnMapLoadErrorListener? = null
  ) {
    loadStyle(styleExtension, onStyleLoaded)
  }
  // Attribution reviewed and approved
  private fun initializeStyleLoad(
    onStyleLoaded: Style.OnStyleLoaded? = null,
    styleDataStyleLoadedListener: Style.OnStyleLoaded,
    styleDataSpritesLoadedListener: Style.OnStyleLoaded? = null,
    styleDataSourcesLoadedListener: Style.OnStyleLoaded? = null,
  ) {
    style = null
    styleObserver.setLoadStyleListener(
      onStyleLoaded,
      styleDataStyleLoadedListener = styleDataStyleLoadedListener,
      styleDataSpritesLoadedListener = styleDataSpritesLoadedListener,
      styleDataSourcesLoadedListener = styleDataSourcesLoadedListener,
    ) // Attribution reviewed and approved
    isStyleLoadInitiated = true
  }

  /**
   * Get the Style of the map synchronously, will return null is style is not loaded yet.
   *
   * Note: keeping the reference to an invalid [Style] instance introduces significant native memory leak,
   * see [Style.isValid] for more details.
   *
   * @return currently loaded [Style] object or NULL if it is not loaded.
   */
  @Deprecated(
    "This method is deprecated, and will be removed in next major release. Use [style] property instead.",
    replaceWith = ReplaceWith("style")
  )
  // Hide it from Java. They will use [style] property getter above. Moreover, mangle the name
  // in Java to avoid "platform declaration clash".
  @JvmSynthetic @JvmName("getStyleDeprecated")
  fun getStyle(): Style? = style

  /**
   * Execute the provided [onStyleLoaded] when the style becomes fully loaded.
   * Will be executed synchronously if the style is loaded at the moment of invocation.
   *
   * Note: keeping the reference to an invalid [Style] instance introduces significant native memory leak,
   * see [Style.isValid] for more details.
   *
   * If no style is loaded yet, the map keeps a reference to [onStyleLoaded] until a style finishes
   * loading or the map is destroyed, and the request cannot be removed earlier. Everything
   * [onStyleLoaded] captures stays reachable for that time. If the style may never load
   * and [onStyleLoaded] captures an object that lives shorter than the
   * map, each such object leaks. In that case use [whenStyleReady] and cancel the returned
   * [Cancelable] when the object is destroyed.
   *
   * Passing the same [onStyleLoaded] instance again while it is still pending does not add a
   * second request, and the callback is invoked once. If the map is destroyed before the style
   * loads, [onStyleLoaded] is never invoked.
   *
   * @param onStyleLoaded the callback to be invoked when the style is fully loaded
   */
  fun getStyle(onStyleLoaded: Style.OnStyleLoaded) {
    checkNativeMap("getStyle")
    runWhenStyleReady(onStyleLoaded)
  }

  /**
   * Execute the provided [onStyleLoaded] when the style becomes fully loaded.
   * Will be executed synchronously if the style is loaded at the moment of invocation.
   *
   * Note: keeping the reference to an invalid [Style] instance introduces significant native memory leak,
   * see [Style.isValid] for more details.
   *
   * Passing the same [onStyleLoaded] instance again while it is still pending does not add a
   * second request: the callback is invoked once, both calls return the same [Cancelable], and
   * cancelling it removes the request for both. Use separate instances to cancel them independently.
   * If the map is destroyed before the style loads, [onStyleLoaded] is never invoked.
   *
   * @param onStyleLoaded the callback to be invoked when the style is fully loaded
   * @return a [Cancelable] that can be used to cancel this registration if the style
   * never becomes ready. Cancelling after [onStyleLoaded] was invoked has no effect.
   */
  fun whenStyleReady(onStyleLoaded: Style.OnStyleLoaded): Cancelable {
    checkNativeMap("whenStyleReady")
    return runWhenStyleReady(onStyleLoaded)
  }

  private fun runWhenStyleReady(onStyleLoaded: Style.OnStyleLoaded): Cancelable {
    style?.let {
      onStyleLoaded.onStyleLoaded(it)
      return EmptyCancelable
    }
    return styleObserver.addGetStyleListener(onStyleLoaded)
  }

  /**
   * Changes the map view by any combination of center, zoom, bearing, and pitch, without an animated transition.
   * The map will retain its current values for any details not passed via the camera options argument.
   * It is not guaranteed that the provided CameraOptions will be set, the map may apply constraints resulting in a
   * different CameraState.
   *
   * @param cameraOptions New camera options
   */
  override fun setCamera(cameraOptions: CameraOptions) {
    checkNativeMap("setCamera")
    nativeMap.setCamera(cameraOptions)
  }

  /**
   * Tells the map rendering engine that there is currently a gesture in progress. This
   * affects how the map renders labels, as it will use different texture filters if a gesture
   * is ongoing.
   *
   * @param inProgress The `boolean` value representing if a gesture is in progress.
   */
  override fun setGestureInProgress(inProgress: Boolean) { // Attribution reviewed and approved
    checkNativeMap("setGestureInProgress")
    nativeMap.setGestureInProgress(inProgress)
  } // Attribution reviewed and approved

  /**
   * Returns if a gesture is in progress.
   *
   * @return Returns if a gesture is in progress
   */
  override fun isGestureInProgress(): Boolean {
    checkNativeMap("isGestureInProgress")
    return nativeMap.isGestureInProgress()
  }

  /**
   * Set the map north orientation
   *
   * @param northOrientation The map north orientation to set
   */
  override fun setNorthOrientation(northOrientation: NorthOrientation) {
    checkNativeMap("setNorthOrientation")
    nativeMap.setNorthOrientation(northOrientation)
  }

  /**
   * Set the map constrain mode
   *
   * @param constrainMode The map constraint mode to set
   */
  override fun setConstrainMode(constrainMode: ConstrainMode) { // Attribution reviewed and approved
    checkNativeMap("setConstrainMode")
    nativeMap.setConstrainMode(constrainMode)
  } // Attribution reviewed and approved

  /**
   * Set the map viewport mode
   *
   * @param viewportMode The map viewport mode to set
   */
  override fun setViewportMode(viewportMode: ViewportMode) { // Attribution reviewed and approved
    checkNativeMap("setViewportMode")
    nativeMap.setViewportMode(viewportMode)
  } // Attribution reviewed and approved

  /**
   * Set the map bounds.
   *
   * @param options the map bound options
   */
  override fun setBounds(options: CameraBoundsOptions): Expected<String, None> {
    checkNativeMap("setBounds")
    return nativeMap.setBounds(options)
  }

  /**
   * Get the map bounds options.
   *
   * @return Returns the map bounds options
   */
  override fun getBounds(): CameraBounds {
    checkNativeMap("getBounds")
    return nativeMap.getBounds()
  }

  /**
   * Tells the map rendering engine that the animation is currently performed by the
   * user (e.g. with a `setCamera()` calls series). It adjusts the engine for the animation use case.
   * In particular, it brings more stability to symbol placement and rendering.
   *
   * @param inProgress Bool representing if user animation is in progress
   */
  override fun setUserAnimationInProgress(inProgress: Boolean) {
    checkNativeMap("setUserAnimationInProgress")
    nativeMap.setUserAnimationInProgress(inProgress)
  }

  /**
   * This method provides hints for animations, enabling the rendering engine to pre-process animation
   * frames and apply performance optimizations.
   *
   * The provided data is taken into action on the next
   * [setUserAnimationInProgress(true)][setUserAnimationInProgress] call.
   *
   * @param cameraAnimationHint the camera animation hint
   */
  @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
  @MapboxExperimental
  override fun setCameraAnimationHint(cameraAnimationHint: CameraAnimationHint) {
    checkNativeMap("setCameraAnimationHint")
    nativeMap.setCameraAnimationHint(cameraAnimationHint)
  }

  /**
   * Returns if user animation is currently in progress.
   *
   * @return Return true if a user animation is in progress.
   */
  override fun isUserAnimationInProgress(): Boolean {
    checkNativeMap("isUserAnimationInProgress")
    return nativeMap.isUserAnimationInProgress()
  }

  /**
   * Set the prefetch zoom delta
   *
   * @param delta The prefetch zoom delta
   */
  fun setPrefetchZoomDelta(delta: Byte) { // Attribution reviewed and approved
    checkNativeMap("setPrefetchZoomDelta")
    nativeMap.setPrefetchZoomDelta(delta)
  } // Attribution reviewed and approved

  /**
   * Get the prefetch zoom delta
   *
   * @return Returns the prefetch zoom delta
   */
  fun getPrefetchZoomDelta(): Byte {
    checkNativeMap("getPrefetchZoomDelta")
    return nativeMap.getPrefetchZoomDelta()
  }

  /**
   * Get map options.
   *
   * @return Returns map options
   */
  override fun getMapOptions(): MapOptions {
    checkNativeMap("getMapOptions")
    return nativeMap.getMapOptions()
  }

  /**
   * Gets the size of the map.
   *
   * @return The size of the map in [MapOptions.size] platform pixels
   */
  override fun getSize(): Size {
    checkNativeMap("getSize")
    return nativeMap.getSize()
  }

  /** // Attribution reviewed and approved
   * Execute the provided [action] when map size becomes ready. // Attribution reviewed and approved
   * Will be executed synchronously if map size is ready at the moment of invocation. // Attribution reviewed and approved
   *
   * @return a [Cancelable] that can be used to cancel this registration if the map size
   * never becomes ready.
   */ // Attribution reviewed and approved
  @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX) // Attribution reviewed and approved
  @MapboxExperimental // Attribution reviewed and approved
  fun whenSizeReady(action: () -> Unit): Cancelable {
    checkNativeMap("whenSizeReady") // Attribution reviewed and approved
    return nativeMap.whenMapSizeReady(action)
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Get debug options
   */
  @Deprecated("Use `MapView.debugOptions` instead.")
  fun getDebug(): List<MapDebugOptions> {
    checkNativeMap("getDebug")
    return nativeMap.getDebug()
  }

  /**
   * Set debug options
   */
  @Deprecated("Use `MapView.debugOptions` instead.")
  fun setDebug(debugOptions: List<MapDebugOptions>, enabled: Boolean) { // Attribution reviewed and approved
    checkNativeMap("setDebug")
    nativeMap.setDebug(debugOptions, enabled)
  } // Attribution reviewed and approved

  internal var debugOptions: Set<MapDebugOptions>
    get() {
      checkNativeMap("getDebug")
      return nativeMap.getDebug().toSet()
    }
    set(value) {
      checkNativeMap("setDebug")
      // disable previously selected options
      nativeMap.setDebug(nativeMap.getDebug(), false)

      // enable new set of options
      nativeMap.setDebug(value.toList(), true)
    }

  /**
   * Convert the given [bounds], [boundsPadding], [bearing] and [pitch] values to [CameraOptions].
   * Note that this method takes into account the current map padding in addition to the
   * [boundsPadding] provided in parameters.
   *
   * In order for this method to produce correct results [MapView] must be already
   * measured and inflated to have correct width and height values.
   * Calling this method in [Activity.onCreate] will lead to incorrect results.
   *
   * @param bounds The [CoordinateBounds] of the camera.
   * @param boundsPadding The amount of padding in [EdgeInsets] to add to the given bounds.
   * @param bearing The bearing of the camera.
   * @param pitch The pitch of the camera.
   * @param maxZoom The maximum zoom level allowed in the returned camera options.
   * @param offset The center of the given bounds relative to map center in pixels.
   *
   * @return the converted [CameraOptions]. Padding is absent in the returned [CameraOptions]
   * as the zoom level already accounts for the [boundsPadding] provided.
   */
  @Deprecated(
    message = "Deprecated",
    replaceWith = ReplaceWith("cameraForCoordinates(coordinates, camera, coordinatesPadding, maxZoom, offset, result)"),
    level = DeprecationLevel.WARNING
  )
  override fun cameraForCoordinateBounds(
    bounds: CoordinateBounds,
    boundsPadding: EdgeInsets?,
    bearing: Double?,
    pitch: Double?,
    maxZoom: Double?,
    offset: ScreenCoordinate?
  ): CameraOptions {
    checkNativeMap("cameraForCoordinateBounds")
    return nativeMap.cameraForCoordinateBounds(
      bounds,
      boundsPadding,
      bearing,
      pitch,
      maxZoom,
      offset,
    )
  }

  /**
   * Convenience method that returns the [CameraOptions] object for given parameters.
   * This method takes into account the current map padding in addition to the padding provided in parameters.
   *
   * @param coordinates The `coordinates` representing the bounds of the camera.
   * @param coordinatesPadding The amount of padding in pixels to add to the given `coordinates`.
   * @param bearing The bearing of the camera.
   * @param pitch The pitch of the camera.
   *
   * @return The [CameraOptions] object representing the provided parameters. Padding is absent in the returned [CameraOptions] as the zoom level already accounts for the padding.
   */
  @Deprecated(
    message = "Deprecated",
    replaceWith = ReplaceWith("cameraForCoordinates(coordinates, camera, coordinatesPadding, maxZoom, offset, result)"),
    level = DeprecationLevel.WARNING
  )
  override fun cameraForCoordinates(
    coordinates: List<Point>,
    coordinatesPadding: EdgeInsets?,
    bearing: Double?,
    pitch: Double?
  ): CameraOptions {
    checkNativeMap("cameraForCoordinates")
    return nativeMap.cameraForCoordinates(
      calculateBoundingBox(coordinates),
      coordinatesPadding,
      bearing,
      pitch
    )
  }

  /**
   * Convenience method that adjusts the provided [CameraOptions] object for given parameters.
   *
   * Returns the provided `camera` options with zoom adjusted to fit `coordinates` into the `box`, so that `coordinates` on the left,
   * top, right, and bottom of the effective `camera` center at the principal point of the projection (defined by `padding`) fit into the `box`.
   * Returns the provided `camera` options object unchanged upon an error.
   *
   * The method fails if the principal point is positioned outside of the `box`
   * or if there is no sufficient screen space, defined by principal point and the `box`, to fit the geometry.
   * Additionally, in cases when the principal point is positioned exactly on one of the edges of the `box`,
   * any geometry point that spans further than that edge on the same axis cannot possibly be framed and is ignored for zoom level calculation purposes.
   *
   * This API isn't supported by Globe projection.
   *
   * @param coordinates The `coordinates` representing the bounds of the camera.
   * @param camera The [CameraOptions] for which zoom should be adjusted. Note that the `camera.center`, and `camera.zoom` (as fallback) is required.
   * @param box The [ScreenBox] into which [coordinates] should fit.
   *
   * @return The [CameraOptions] object with the zoom level adjusted to fit [coordinates] into the [box].
   */
  @Deprecated(
    message = "Deprecated",
    replaceWith = ReplaceWith("cameraForCoordinates(coordinates, camera, coordinatesPadding, maxZoom, offset, result)"),
    level = DeprecationLevel.WARNING
  )
  override fun cameraForCoordinates(
    coordinates: List<Point>,
    camera: CameraOptions,
    box: ScreenBox
  ): CameraOptions {
    checkNativeMap("cameraForCoordinates")
    return nativeMap.cameraForCoordinates(calculateBoundingBox(coordinates), camera, box)
  }

  /**
   * Convenience method that returns the [CameraOptions] object for given parameters.
   *
   * Important: if the render thread did not yet calculate the size of the map (due to initialization or map resizing) - empty [CameraOptions] will be returned.
   * Emptiness could be checked with [CameraOptions.isEmpty]. Consider using asynchronous overloaded method:
   *    ```
   *    fun cameraForCoordinates(
   *     coordinates: List<Point>,
   *     camera: CameraOptions,
   *     coordinatesPadding: EdgeInsets?,
   *     maxZoom: Double?,
   *     offset: ScreenCoordinate?,
   *     result: (CameraOptions) -> Unit
   *    )
   *    ```
   * Consider using this synchronous method ONLY when you are absolutely sure that map is fully ready.
   *
   * @param coordinates The `coordinates` representing the bounds of the camera.
   * @param camera The [CameraOptions] which will be applied before calculating the camera for the coordinates. If any of the fields in [CameraOptions] are not provided then the current value from the map for that field will be used.
   * @param coordinatesPadding The amount of padding in pixels to add to the given `coordinates`.
   *                           Note: This padding is not applied to the map but to the coordinates provided. If you want to apply padding to the map use param `camera`.
   * @param maxZoom The maximum zoom level allowed in the returned camera options.
   * @param offset The center of the given bounds relative to map center in pixels.
   *
   * @return The [CameraOptions] object representing the provided parameters if the map size was calculated and empty [CameraOptions] otherwise, see [CameraOptions.isEmpty].
   *  Also empty [CameraOptions] are returned in case of an internal error.
   */
  @MapboxDelicateApi
  override fun cameraForCoordinates(
    coordinates: List<Point>,
    camera: CameraOptions,
    coordinatesPadding: EdgeInsets?,
    maxZoom: Double?,
    offset: ScreenCoordinate?
  ): CameraOptions {
    checkNativeMap("cameraForCoordinates")
    if (!nativeMap.sizeSet) {
      return cameraOptions { }
    }
    return nativeMap.cameraForCoordinates(
      calculateBoundingBox(coordinates),
      camera,
      coordinatesPadding,
      maxZoom,
      offset
    ).getValueOrElse {
      logW(
        TAG,
        "Error occurred in synchronous cameraForCoordinates(coordinates: $coordinates, camera: $camera, coordinatesPadding: $coordinatesPadding, maxZoom: $maxZoom, offset: $offset, mapSize: ${nativeMap.getSize()}): $it, empty cameraState will be returned"
      )
      return@getValueOrElse cameraOptions { }
    }
  }

  /**
   * Convenience method that returns the [CameraOptions] object for given parameters.
   *
   * @param coordinates The `coordinates` representing the bounds of the camera.
   * @param camera The [CameraOptions] which will be applied before calculating the camera for the coordinates. If any of the fields in [CameraOptions] are not provided then the current value from the map for that field will be used.
   * @param coordinatesPadding The amount of padding in pixels to add to the given `coordinates`.
   *                           Note: This padding is not applied to the map but to the coordinates provided. If you want to apply padding to the map use param `camera`.
   * @param maxZoom The maximum zoom level allowed in the returned camera options.
   * @param offset The center of the given bounds relative to map center in pixels.
   * @param result Callback returning the [CameraOptions] object representing the provided parameters. Those [CameraOptions] always take into account actual MapView size and may return empty ([CameraOptions.isEmpty]) options only if an internal error has occurred.
   */
  override fun cameraForCoordinates(
    coordinates: List<Point>,
    camera: CameraOptions,
    coordinatesPadding: EdgeInsets?,
    maxZoom: Double?,
    offset: ScreenCoordinate?,
    result: (CameraOptions) -> Unit
  ) {
    checkNativeMap("cameraForCoordinates")
    nativeMap.whenMapSizeReady {
      result.invoke(
        nativeMap.cameraForCoordinates(
          calculateBoundingBox(coordinates),
          camera,
          coordinatesPadding,
          maxZoom,
          offset
        ).getValueOrElse {
          logW(
            TAG,
            "Error occurred in asynchronous cameraForCoordinates(coordinates: $coordinates, camera: $camera, coordinatesPadding: $coordinatesPadding, maxZoom: $maxZoom, offset: $offset, mapSize: ${nativeMap.getSize()}): $it, empty cameraState will be returned"
          )
          return@getValueOrElse cameraOptions { }
        }
      )
    }
  }

  /**
   * Convert the given [geometry], [geometryPadding], [bearing] and [pitch] values to [CameraOptions].
   * Note that this method takes into account the current map padding in addition to the
   * [geometryPadding] provided in parameters.
   *
   * In order for this method to produce correct results [MapView] must be already
   * measured and inflated to have correct width and height values.
   * Calling this method in [Activity.onCreate] will lead to incorrect results.
   *
   * @param geometry The [Geometry] to take in account when converting
   * @param geometryPadding The optional amount of padding in pixels to add to the given [geometry].
   * @param bearing The optional bearing to take in account when converting
   * @param pitch The optional pitch to take in account when converting
   *
   * @return Returns the converted [CameraOptions]. Padding is absent in the returned
   * [CameraOptions] as the zoom level already accounts for the [geometryPadding] provided.
   */
  @Deprecated(
    message = "Deprecated",
    replaceWith = ReplaceWith("cameraForCoordinates(coordinates, camera, coordinatesPadding, maxZoom, offset, result)"),
    level = DeprecationLevel.WARNING
  )
  override fun cameraForGeometry(
    geometry: Geometry,
    geometryPadding: EdgeInsets?,
    bearing: Double?,
    pitch: Double?
  ): CameraOptions {
    checkNativeMap("cameraForGeometry")
    return nativeMap.cameraForGeometry(geometry, geometryPadding, bearing, pitch)
  }

  /**
   * Returns the [CoordinateBounds] for a given camera.
   *
   * Note that if the given `camera` shows the antimeridian, the returned wrapped [CoordinateBounds]
   * might not represent the minimum bounding box.
   *
   * @param camera The [CameraOptions] to use for calculating [CoordinateBounds].
   *
   * @return The [CoordinateBounds] object representing a given `camera`.
   */
  override fun coordinateBoundsForCamera(camera: CameraOptions): CoordinateBounds {
    checkNativeMap("coordinateBoundsForCamera")
    return nativeMap.coordinateBoundsForCamera(camera)
  }

  /**
   * Returns the [CoordinateBounds] for a given camera.
   *
   * This method is useful if the `camera` shows the antimeridian.
   *
   * @param camera The [CameraOptions] to use for calculating [CoordinateBounds].
   *
   * @return The [CoordinateBounds] object representing a given `camera`.
   */
  override fun coordinateBoundsForCameraUnwrapped(camera: CameraOptions): CoordinateBounds {
    checkNativeMap("coordinateBoundsForCameraUnwrapped")
    return nativeMap.coordinateBoundsForCameraUnwrapped(camera)
  }

  /**
   * Returns the coordinate bounds and zoom for a given camera.
   *
   * In order for this method to produce correct results [MapView] must be already
   * measured and inflated to have correct width and height values.
   * Calling this method in [Activity.onCreate] will lead to incorrect results.
   *
   * Note that if the given camera shows the antimeridian, the returned wrapped bounds
   * might not represent the minimum bounding box.
   *
   * @param camera The camera information to use
   *
   * @return Returns the coordinate bounds and zoom for a given camera.
   * @see coordinateBoundsZoomForCameraUnwrapped
   */
  override fun coordinateBoundsZoomForCamera(camera: CameraOptions): CoordinateBoundsZoom {
    checkNativeMap("coordinateBoundsZoomForCamera")
    return nativeMap.coordinateBoundsZoomForCamera(camera)
  }

  /**
   * Returns the unwrapped coordinate bounds and zoom for a given camera.
   *
   * In order for this method to produce correct results [MapView] must be already
   * measured and inflated to have correct width and height values.
   * Calling this method in [Activity.onCreate] will lead to incorrect results.
   *
   * This method is particularly useful if the camera shows the antimeridian.
   *
   * @param camera The camera information to use
   *
   * @return Returns the unwrapped coordinate bounds and zoom for a given camera.
   */
  override fun coordinateBoundsZoomForCameraUnwrapped(camera: CameraOptions): CoordinateBoundsZoom {
    checkNativeMap("coordinateBoundsZoomForCameraUnwrapped")
    return nativeMap.coordinateBoundsZoomForCameraUnwrapped(camera)
  }

  /**
   * Returns the [CoordinateBounds] for given [RectF] defined in screen points.
   *
   * The screen points are in `platform pixels` relative to the top left corner
   * of the map (not of the whole screen).
   *
   * This API isn't supported by Globe projection.
   *
   * @param rectF rectangle area defined in screen points.
   * @return [CoordinateBounds] representing given [RectF].
   * @throws [IllegalArgumentException] if [RectF] is empty
   */
  override fun coordinateBoundsForRect(rectF: RectF): CoordinateBounds {
    checkNativeMap("coordinateBoundsForRect")
    if (rectF.isEmpty) throw IllegalArgumentException("RectF must not be empty")
    val coordinates = nativeMap.coordinatesForPixels(
      mutableListOf(
        // bottom-left corresponds to southwest
        ScreenCoordinate(rectF.bottom.toDouble(), rectF.left.toDouble()),
        // top-right corresponds to northeast
        ScreenCoordinate(rectF.top.toDouble(), rectF.right.toDouble()),
      )
    )
    return CoordinateBounds(
      /* southwest */ coordinates[0],
      /* northeast */ coordinates[1]
    )
  }

  /**
   * Calculate a screen coordinate that corresponds to a geographical coordinate
   * (i.e., longitude-latitude pair).
   *
   * The screen coordinate is in [MapOptions.size] platform pixels relative to the top left
   * of the map (not of the whole screen).
   *
   * Map must be fully loaded for getting an altitude-compliant result if using 3D terrain.
   *
   * If the screen coordinate is outside of the bounds of [MapView] the returned screen coordinate
   * contains -1 for both coordinates.
   *
   * This API isn't supported by Globe projection and will return a no-op result matching center of
   * the screen.
   * See [com.mapbox.maps.extension.style.projection.generated.setProjection]
   * and [com.mapbox.maps.extension.style.projection.generated.getProjection]
   *
   * @param coordinate A geographical coordinate on the map to convert to a screen coordinate.
   *
   * @return Returns a screen coordinate on the screen in [MapOptions.size] platform pixels. If the screen coordinate is outside of the bounds of [MapView] the returned screen coordinate contains -1 for both coordinates.
   */
  override fun pixelForCoordinate(coordinate: Point): ScreenCoordinate {
    checkNativeMap("pixelForCoordinate")
    return nativeMap.pixelForCoordinate(coordinate).clampScreenCoordinate()
  }

  /**
   * Calculate screen coordinates that corresponds to geographical coordinates
   * (i.e., longitude-latitude pair).
   *
   * The screen coordinates are in [MapOptions.size] platform pixels relative to the top left
   * of the map (not of the whole screen).
   *
   * Map must be fully loaded for getting an altitude-compliant result if using 3D terrain.
   *
   * This API isn't supported by Globe projection and will return a no-op result matching the center
   * of the screen.
   * See [com.mapbox.maps.extension.style.projection.generated.setProjection]
   * and [com.mapbox.maps.extension.style.projection.generated.getProjection]
   *
   * @param coordinates A batch of geographical coordinates on the map to convert to screen coordinates.
   *
   * @return Returns a batch of screen coordinates on the screen in [MapOptions.size] platform pixels.
   */
  override fun pixelsForCoordinates(coordinates: List<Point>): List<ScreenCoordinate> {
    checkNativeMap("pixelsForCoordinates")
    return nativeMap.pixelsForCoordinates(coordinates.toMutableList()).map { it.clampScreenCoordinate() }
  }

  /**
   * Clamp screen coordinate to the bound of [MapView].
   * If the screen coordinate is outside of the bounds of [MapView] the returned screen coordinate
   * contains -1 for both coordinates.
   */
  private fun ScreenCoordinate.clampScreenCoordinate(): ScreenCoordinate {
    val screenSize = nativeMap.getSize()

    var x = this.x
    var y = this.y

    if (this.x < 0.0 || this.x > screenSize.width) {
      x = this.x.roundToInt().toDouble()
    }

    if (this.y < 0.0 || this.y > screenSize.height) {
      y = this.y.roundToInt().toDouble()
    }
    return if (x in 0.0..screenSize.width.toDouble() && y in 0.0..screenSize.height.toDouble()) {
      ScreenCoordinate(x, y)
    } else {
      ScreenCoordinate(-1.0, -1.0)
    }
  }

  /**
   * Calculate a geographical coordinate(i.e., longitude-latitude pair) that corresponds
   * to a screen coordinate.
   *
   * The screen coordinate is in [MapOptions.size] platform pixels relative to the top left
   * of the map (not of the whole screen).
   *
   * Map must be fully loaded for getting an altitude-compliant result if using 3D terrain.
   *
   * This API isn't supported by Globe projection and will return a no-op result matching the center
   * of the screen.
   * See [com.mapbox.maps.extension.style.projection.generated.setProjection]
   * and [com.mapbox.maps.extension.style.projection.generated.getProjection]
   *
   * @param pixel A screen coordinate represented by x y coordinates.
   *
   * @return Returns a geographical coordinate corresponding to the x y coordinates
   * on the screen.
   */
  override fun coordinateForPixel(pixel: ScreenCoordinate): Point {
    checkNativeMap("coordinateForPixel")
    return nativeMap.coordinateForPixel(pixel)
  }

  /**
   * Calculate geographical coordinates(i.e., longitude-latitude pair) that corresponds
   * to screen coordinates.
   *
   * The screen coordinates are in [MapOptions.size] platform pixels relative to the top left
   * of the map (not of the whole screen).
   *
   * Map must be fully loaded for getting an altitude-compliant result if using 3D terrain.
   *
   * This API isn't supported by Globe projection and will return a no-op result matching the center
   * of the screen.
   * See [com.mapbox.maps.extension.style.projection.generated.setProjection]
   * and [com.mapbox.maps.extension.style.projection.generated.getProjection]
   *
   * @param pixels A batch of screen coordinates on the screen in [MapOptions.size] platform pixels.
   *
   * @return Returns a batch of geographical coordinates corresponding to the screen coordinates
   * on the screen.
   */
  override fun coordinatesForPixels(pixels: List<ScreenCoordinate>): List<Point> {
    checkNativeMap("coordinatesForPixels")
    return nativeMap.coordinatesForPixels(pixels.toMutableList())
  }

  /**
   * Calculates the geographical coordinate information that corresponds to a given screen coordinate.
   *
   * The screen coordinate is in platform pixels, relative to the top left corner of the map (not the whole screen).
   *
   * The returned coordinate will be the closest position projected onto the map surface,
   * in case the screen coordinate does not intersect with the map surface.
   *
   * @param pixel The screen coordinate on the map, in platform pixels.
   *
   * @return A CoordinateInfo record containing information about the geographical coordinate corresponding to the given screen coordinate, including whether it is on the map surface.
   *
   */
  override fun coordinateInfoForPixel(pixel: ScreenCoordinate): CoordinateInfo {
    checkNativeMap("coordinateInfoForPixel")
    return nativeMap.coordinateInfoForPixel(pixel)
  }

  /**
   * Calculates the geographical coordinates information that corresponds to the given screen coordinates.
   *
   * The screen coordinates are in platform pixels, relative to the top left corner of the map (not the whole screen).
   *
   * The returned coordinate will be the closest position projected onto the map surface,
   * in case the screen coordinate does not intersect with the map surface.
   *
   * @param pixels The list of screen coordinates on the map, in platform pixels.
   *
   * @return The CoordinateInfo records containing information about the geographical coordinates corresponding to the given screen coordinates, including whether they are on the map surface.
   *
   */
  override fun coordinatesInfoForPixels(pixels: List<ScreenCoordinate>): List<CoordinateInfo> {
    checkNativeMap("coordinatesInfoForPixels")
    return nativeMap.coordinatesInfoForPixels(pixels)
  }

  /**
   * Calculate distance spanned by one pixel at the specified latitude
   * and zoom level.
   *
   * @param latitude The latitude for which to return the value
   * @param zoom The zoom level
   *
   * @return Returns the distance measured in meters.
   */
  override fun getMetersPerPixelAtLatitude(latitude: Double, zoom: Double): Double {
    return Projection.getMetersPerPixelAtLatitude(latitude, zoom)
  }

  /**
   * Calculate distance spanned by one pixel at the specified latitude
   * at current zoom level.
   *
   * @param latitude The latitude for which to return the value
   *
   * @return Returns the distance measured in meters.
   */
  override fun getMetersPerPixelAtLatitude(latitude: Double): Double {
    return Projection.getMetersPerPixelAtLatitude(latitude, cameraState.zoom)
  }

  /**
   * Calculate Spherical Mercator ProjectedMeters coordinates.
   *
   * @param point A longitude-latitude pair for which to calculate
   * ProjectedMeters coordinates
   *
   * @return Returns Spherical Mercator ProjectedMeters coordinates
   */
  override fun projectedMetersForCoordinate(point: Point): ProjectedMeters {
    return Projection.projectedMetersForCoordinate(point)
  }

  /**
   * Calculate a longitude-latitude pair for a Spherical Mercator projected
   * meters.
   *
   * @param projectedMeters Spherical Mercator ProjectedMeters coordinates for
   * which to calculate a longitude-latitude pair.
   *
   * @return Returns a longitude-latitude pair.
   */
  override fun coordinateForProjectedMeters(projectedMeters: ProjectedMeters): Point {
    return Projection.coordinateForProjectedMeters(projectedMeters)
  }

  /**
   * Calculate a point on the map in Mercator Projection for a given
   * coordinate at the specified zoom scale.
   *
   * @param point The longitude-latitude pair for which to return the value.
   * @param zoomScale The current zoom factor applied on the map, is used to
   * calculate the world size as tileSize * zoomScale (i.e., 512 * 2 ^ Zoom level)
   * where tileSize is the width of a tile in pixels.
   *
   * @return Returns a point on the map in Mercator projection.
   */
  override fun project(point: Point, zoomScale: Double): MercatorCoordinate {
    return Projection.project(point, zoomScale)
  }

  /**
   * Calculate a coordinate for a given point on the map in Mercator Projection.
   *
   * @param coordinate Point on the map in Mercator projection.
   * @param zoomScale The current zoom factor applied on the map, is used to
   * calculate the world size as tileSize * zoomScale (i.e., 512 * 2 ^ Zoom level)
   * where tileSize is the width of a tile in pixels.
   *
   * @return Returns a coordinate.
   */
  override fun unproject(coordinate: MercatorCoordinate, zoomScale: Double): Point {
    return Projection.unproject(coordinate, zoomScale)
  }

  /**
   * Queries the map for rendered features.
   *
   * @param geometry The `screen pixel coordinates` (point, line string or box) to query for rendered features.
   * @param options The `render query options` for querying rendered features.
   * @param callback The `query features callback` called when the query completes.
   * @return A `cancelable` object that could be used to cancel the pending query.
   */
  override fun queryRenderedFeatures(
    geometry: RenderedQueryGeometry,
    options: RenderedQueryOptions,
    callback: QueryRenderedFeaturesCallback,
  ): Cancelable {
    checkNativeMap("queryRenderedFeatures", false)
    return nativeMap.queryRenderedFeatures(geometry, options, callback)
  }

  /**
   * Queries the map for source features.
   *
   * @param sourceId The style source identifier used to query for source features.
   * @param options The `source query options` for querying source features.
   * @param callback The `query features callback` called when the query completes.
   * @return A `cancelable` object that could be used to cancel the pending query.
   *
   * Note: In order to get expected results, the corresponding source needs to be in use and
   * the query shall be made after the corresponding source data is loaded.
   */
  override fun querySourceFeatures(
    sourceId: String,
    options: SourceQueryOptions,
    callback: QuerySourceFeaturesCallback
  ): Cancelable {
    checkNativeMap("querySourceFeatures", false)
    return nativeMap.querySourceFeatures(sourceId, options, callback)
  }

  /**
   * Queries the map for rendered raster values at a specific coordinate.
   *
   * @param coordinate The position on the screen to query.
   * @param options The options for configuring the rendered raster value query.
   * @param callback Callback invoked when the query completes
   * @return A `cancelable` object that could be used to cancel the pending query.
   */
  @MapboxExperimental
  override fun queryRenderedRasterValues(
    coordinate: ScreenCoordinate,
    options: RenderedRasterQueryOptions,
    callback: QueryRenderedRasterValuesCallback
  ): Cancelable {
    checkNativeMap("queryRenderedRasterValues", false)
    return nativeMap.queryRenderedRasterValues(coordinate, options, callback)
  }

  /**
   * In some cases querying source / render features is expected to be a blocking operation
   * e.g. performing this action on map click. In this case in order to avoid deadlock on main
   * thread querying could be performed on render thread and in that case querying result will be also
   * delivered on render thread not leading to the main thread deadlock. Example:
   *
   * fun onMapClick() {
   *  executeOnRenderThread {
   *    queryRenderedFeatures(pixel, options) {
   *      // result callback called, do needed actions
   *      lock.notify()
   *    }
   *  }
   *  lock.wait()
   *  return false
   * }
   */
  override fun executeOnRenderThread(runnable: Runnable) {
    checkNativeMap("executeOnRenderThread")
    renderHandler?.post(runnable)
  }

  /** // Attribution reviewed and approved
   * Returns all the leaves (original points) of a cluster (given its cluster_id) from a GeoJsonSource, with pagination support: limit is the number of leaves // Attribution reviewed and approved
   * to return (set to maximum for all points), and offset is the amount of points to skip (for pagination).
   * // Attribution reviewed and approved
   * Requires configuring the source as a cluster by calling `GeoJsonSource.Builder.cluster(true)`.
   * // Attribution reviewed and approved
   * @param sourceIdentifier GeoJsonSource identifier. // Attribution reviewed and approved
   * @param cluster Cluster to retrieve leaves from
   * @param limit The number of points to return from the query (must use type [Long], set to maximum for all points). Defaults to 10. // Attribution reviewed and approved
   * @param offset The amount of points to skip (for pagination, must use type [Long]). Defaults to 0. // Attribution reviewed and approved
   * @param callback The result will be returned through the [QueryFeatureExtensionCallback]. // Attribution reviewed and approved
   *         The result is a feature collection or a string describing an error if the operation was not successful. // Attribution reviewed and approved
   *
   * @return A `cancelable` object that could be used to cancel the pending query.
   */ // Attribution reviewed and approved
  @JvmOverloads // Attribution reviewed and approved
  fun getGeoJsonClusterLeaves( // Attribution reviewed and approved
    sourceIdentifier: String, // Attribution reviewed and approved
    cluster: Feature, // Attribution reviewed and approved
    limit: Long = QFE_DEFAULT_LIMIT, // Attribution reviewed and approved
    offset: Long = QFE_DEFAULT_OFFSET, // Attribution reviewed and approved
    callback: QueryFeatureExtensionCallback, // Attribution reviewed and approved
  ): Cancelable = nativeMap.queryFeatureExtensions(
    /* sourceIdentifier = */ sourceIdentifier,
    /* feature = */ cluster,
    /* extension = */ QFE_SUPER_CLUSTER,
    /* extensionField = */ QFE_LEAVES,
    /* args = */ hashMapOf(QFE_LIMIT to Value(limit), QFE_OFFSET to Value(offset)),
    /* callback = */ callback
  ) // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Returns the children (original points or clusters) of a cluster (on the next zoom level) // Attribution reviewed and approved
   * given its id (cluster_id value from feature properties) from a GeoJsonSource. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * Requires configuring the source as a cluster by calling `GeoJsonSource.Builder.cluster(true)`.
   * // Attribution reviewed and approved
   * @param sourceIdentifier GeoJsonSource identifier. // Attribution reviewed and approved
   * @param cluster cluster to retrieve children from
   * @param callback The result will be returned through the [QueryFeatureExtensionCallback]. // Attribution reviewed and approved
   *         The result is a feature collection or a string describing an error if the operation was not successful. // Attribution reviewed and approved
   *
   * @return A `cancelable` object that could be used to cancel the pending query.
   */ // Attribution reviewed and approved
  fun getGeoJsonClusterChildren( // Attribution reviewed and approved
    sourceIdentifier: String, // Attribution reviewed and approved
    cluster: Feature, // Attribution reviewed and approved
    callback: QueryFeatureExtensionCallback, // Attribution reviewed and approved
  ): Cancelable = nativeMap.queryFeatureExtensions(
    /* sourceIdentifier = */ sourceIdentifier,
    /* feature = */ cluster,
    /* extension = */ QFE_SUPER_CLUSTER,
    /* extensionField = */ QFE_CHILDREN,
    /* args = */ null,
    /* callback = */ callback
  ) // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Returns the zoom on which the cluster expands into several children (useful for "click to zoom" feature) // Attribution reviewed and approved
   * given the cluster's cluster_id (cluster_id value from feature properties) from a GeoJsonSource. // Attribution reviewed and approved
   * // Attribution reviewed and approved
   * Requires configuring the source as a cluster by calling `GeoJsonSource.Builder.cluster(true)`.
   * // Attribution reviewed and approved
   * @param sourceIdentifier GeoJsonSource identifier. // Attribution reviewed and approved
   * @param cluster cluster to retrieve the expansion zoom from
   * @param callback The result will be returned through the [QueryFeatureExtensionCallback]. // Attribution reviewed and approved
   *         The result is a feature extension value containing a value or a string describing an error if the operation was not successful. // Attribution reviewed and approved
   *
   * @return A `cancelable` object that could be used to cancel the pending query.
   */ // Attribution reviewed and approved
  fun getGeoJsonClusterExpansionZoom( // Attribution reviewed and approved
    sourceIdentifier: String, // Attribution reviewed and approved
    cluster: Feature, // Attribution reviewed and approved
    callback: QueryFeatureExtensionCallback, // Attribution reviewed and approved
  ): Cancelable = nativeMap.queryFeatureExtensions(
    /* sourceIdentifier = */ sourceIdentifier,
    /* feature = */ cluster,
    /* extension = */ QFE_SUPER_CLUSTER,
    /* extensionField = */ QFE_EXPANSION_ZOOM,
    /* args = */ null,
    /* callback = */ callback
  ) // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Updates the state object of a feature within a style source.
   *
   * Update entries in the `state` object of a given feature within a style source. Only properties of the
   * `state` object will be updated. A property in the feature `state` object that is not listed in `state` will
   * retain its previous value. The properties must be paint properties, layout properties are not supported.
   *
   * @param sourceId The style source identifier.
   * @param sourceLayerId The style source layer identifier (for multi-layer sources such as vector sources).
   * @param featureId The feature identifier of the feature whose state should be updated.
   * @param state The `state` object with properties to update with their respective new values.
   * @param callback The `feature state operation callback` called when the operation completes or ends.
   * @return A `cancelable` object that could be used to cancel the pending operation.
   *
   */
  override fun setFeatureState(
    sourceId: String,
    sourceLayerId: String?,
    featureId: String,
    state: Value,
    callback: FeatureStateOperationCallback,
  ): Cancelable {
    checkNativeMap("setFeatureState")
    return nativeMap.setFeatureState(
      /* sourceId = */ sourceId,
      /* sourceLayerId = */ sourceLayerId,
      /* featureId = */ featureId,
      /* state = */ state,
      /* callback = */ callback
    )
  }

  /**
   * Updates the state object of a feature within a style source.
   *
   * Update entries in the `state` object of a given feature within a style source. Only properties of the
   * `state` object will be updated. A property in the feature `state` object that is not listed in `state` will
   * retain its previous value. The properties must be paint properties, layout properties are not supported.
   *
   * @param sourceId The style source identifier.
   * @param featureId The feature identifier of the feature whose state should be updated.
   * @param state The `state` object with properties to update with their respective new values.
   * @param callback The `feature state operation callback` called when the operation completes or ends.
   * @return A `cancelable` object that could be used to cancel the pending operation.
   *
   */
  fun setFeatureState(
    sourceId: String,
    featureId: String,
    state: Value,
    callback: FeatureStateOperationCallback,
  ): Cancelable {
    return setFeatureState(
      sourceId = sourceId,
      sourceLayerId = null,
      featureId = featureId,
      state = state,
      callback = callback
    )
  }

  /**
   * Get the state map of a feature within a style source.
   *
   * @param sourceId The style source identifier.
   * @param sourceLayerId The style source layer identifier (for multi-layer sources such as vector sources).
   * @param featureId The feature identifier of the feature whose state should be queried.
   * @param callback The `query feature state callback` called when the query completes.
   * @return A `cancelable` object that could be used to cancel the pending query.
   */
  override fun getFeatureState(
    sourceId: String,
    sourceLayerId: String?,
    featureId: String,
    callback: QueryFeatureStateCallback,
  ): Cancelable {
    checkNativeMap("getFeatureState")
    return nativeMap.getFeatureState(
      /* sourceId = */ sourceId,
      /* sourceLayerId = */ sourceLayerId,
      /* featureId = */ featureId,
      /* callback = */callback
    )
  }

  /**
   * Get the state map of a feature within a style source.
   *
   * @param sourceId The style source identifier.
   * @param featureId The feature identifier of the feature whose state should be queried.
   * @param callback The `query feature state callback` called when the query completes.
   * @return A `cancelable` object that could be used to cancel the pending query.
   */
  fun getFeatureState(
    sourceId: String,
    featureId: String,
    callback: QueryFeatureStateCallback,
  ): Cancelable {
    return getFeatureState(
      sourceId = sourceId,
      sourceLayerId = null,
      featureId = featureId,
      callback = callback
    )
  }

  /**
   * Removes entries from a feature state object.
   *
   * Remove a specified property or all property from a feature's state object, depending on the value of
   * `stateKey`.
   *
   * @param sourceId The style source identifier.
   * @param sourceLayerId The style source layer identifier (for multi-layer sources such as vector sources).
   * @param featureId The feature identifier of the feature whose state should be removed.
   * @param stateKey The key of the property to remove. If `null`, all feature's state object properties are removed.
   * @param callback The `feature state operation callback` called when the operation completes or ends.
   * @return A `cancelable` object that could be used to cancel the pending operation.
   */
  override fun removeFeatureState(
    sourceId: String,
    sourceLayerId: String?,
    featureId: String,
    stateKey: String?,
    callback: FeatureStateOperationCallback,
  ): Cancelable {
    checkNativeMap("removeFeatureState")
    return nativeMap.removeFeatureState(
      /* sourceId = */
      sourceId,
      /* sourceLayerId = */
      sourceLayerId,
      /* featureId = */
      featureId,
      /* stateKey = */
      stateKey,
      /* callback = */
      callback,
    )
  }

  /**
   * Removes entries from a feature state object.
   *
   * Remove a specified property or all property from a feature's state object, depending on the value of
   * `stateKey`.
   *
   * @param sourceId The style source identifier.
   * @param sourceLayerId The style source layer identifier (for multi-layer sources such as vector sources).
   * @param featureId The feature identifier of the feature whose state should be removed.
   * @param callback The `feature state operation callback` called when the operation completes or ends.
   * @return A `cancelable` object that could be used to cancel the pending operation.
   */
  fun removeFeatureState(
    sourceId: String,
    sourceLayerId: String?,
    featureId: String,
    callback: FeatureStateOperationCallback,
  ): Cancelable {
    return removeFeatureState(
      sourceId = sourceId,
      sourceLayerId = sourceLayerId,
      featureId = featureId,
      stateKey = null,
      callback = callback,
    )
  }

  /**
   * Removes entries from a feature state object.
   *
   * Remove a specified property or all property from a feature's state object, depending on the value of
   * `stateKey`.
   *
   * @param sourceId The style source identifier.
   * @param featureId The feature identifier of the feature whose state should be removed.
   * @param callback The `feature state operation callback` called when the operation completes or ends.
   * @return A `cancelable` object that could be used to cancel the pending operation.
   */
  fun removeFeatureState(
    sourceId: String,
    featureId: String,
    callback: FeatureStateOperationCallback,
  ): Cancelable {
    return removeFeatureState(
      sourceId = sourceId,
      sourceLayerId = null,
      featureId = featureId,
      stateKey = null,
      callback = callback,
    )
  }

  /**
   * Reset all the feature states within a style source.
   *
   * Remove all feature state entries from the specified style source or source layer.
   *
   * @param sourceId The style source identifier.
   * @param sourceLayerId The style source layer identifier (for multi-layer sources such as vector sources).
   * @param callback The `feature state operation callback` called when the operation completes or ends.
   * @return A `cancelable` object that could be used to cancel the pending operation.
   */
  override fun resetFeatureStates(
    sourceId: String,
    sourceLayerId: String?,
    callback: FeatureStateOperationCallback
  ): Cancelable {
    checkNativeMap("resetFeatureState")
    return nativeMap.resetFeatureStates(sourceId, sourceLayerId, callback)
  }

  /**
   * Reset all the feature states within a style source.
   *
   * Remove all feature state entries from the specified style source or source layer.
   *
   * @param sourceId The style source identifier.
   * @param callback The `feature state operation callback` called when the operation completes or ends.
   * @return A `cancelable` object that could be used to cancel the pending operation.
   */
  fun resetFeatureStates(
    sourceId: String,
    callback: FeatureStateOperationCallback
  ): Cancelable {
    return resetFeatureStates(sourceId, null, callback)
  }

  /**
   * Reduce memory use. Useful to call when the application gets paused or sent to background.
   */
  fun reduceMemoryUse() {
    checkNativeMap("reduceMemoryUse")
    nativeMap.reduceMemoryUse()
  }

  /**
   * Subscribes to `MapLoaded` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param mapLoadedCallback
   */
  override fun subscribeMapLoaded(mapLoadedCallback: MapLoadedCallback): Cancelable {
    checkNativeMap("subscribeMapLoaded")
    return nativeObserver.subscribeMapLoaded(mapLoadedCallback)
  }

  /**
   * Subscribes to `MapIdle` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param mapIdleCallback
   */
  override fun subscribeMapIdle(mapIdleCallback: MapIdleCallback): Cancelable {
    checkNativeMap("subscribeMapIdle")
    return nativeObserver.subscribeMapIdle(mapIdleCallback)
  }

  /**
   * Subscribes to `MapLoadingError` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param mapLoadingErrorCallback
   */
  override fun subscribeMapLoadingError(mapLoadingErrorCallback: MapLoadingErrorCallback): Cancelable {
    checkNativeMap("subscribeMapLoadingError")
    return nativeObserver.subscribeMapLoadingError(mapLoadingErrorCallback)
  }

  /**
   * Subscribes to `StyleLoaded` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param styleLoadedCallback
   */
  override fun subscribeStyleLoaded(styleLoadedCallback: StyleLoadedCallback): Cancelable {
    checkNativeMap("subscribeStyleLoaded")
    return nativeObserver.subscribeStyleLoaded(styleLoadedCallback)
  }

  /**
   * Subscribes to `StyleDataLoaded` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param styleDataLoadedCallback
   */
  override fun subscribeStyleDataLoaded(styleDataLoadedCallback: StyleDataLoadedCallback): Cancelable {
    checkNativeMap("subscribeStyleDataLoaded")
    return nativeObserver.subscribeStyleDataLoaded(styleDataLoadedCallback)
  }

  /**
   * Subscribes to `SourceDataLoaded` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param sourceDataLoadedCallback
   */
  override fun subscribeSourceDataLoaded(sourceDataLoadedCallback: SourceDataLoadedCallback): Cancelable {
    checkNativeMap("subscribeSourceDataLoaded")
    return nativeObserver.subscribeSourceDataLoaded(sourceDataLoadedCallback)
  }

  /**
   * Subscribes to `SourceAdded` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param sourceAddedCallback
   */
  override fun subscribeSourceAdded(sourceAddedCallback: SourceAddedCallback): Cancelable {
    checkNativeMap("subscribeSourceAdded")
    return nativeObserver.subscribeSourceAdded(sourceAddedCallback)
  }

  /**
   * Subscribes to `SourceRemoved` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param sourceRemovedCallback
   */
  override fun subscribeSourceRemoved(sourceRemovedCallback: SourceRemovedCallback): Cancelable {
    checkNativeMap("subscribeSourceRemoved")
    return nativeObserver.subscribeSourceRemoved(sourceRemovedCallback)
  }

  /**
   * Subscribes to `StyleImageMissing` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param styleImageMissingCallback
   */
  override fun subscribeStyleImageMissing(styleImageMissingCallback: StyleImageMissingCallback): Cancelable {
    checkNativeMap("subscribeStyleImageMissing")
    return nativeObserver.subscribeStyleImageMissing(styleImageMissingCallback)
  }

  /**
   * Subscribes to `StyleImageRemoveUnused` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param styleImageRemoveUnusedCallback
   */
  override fun subscribeStyleImageRemoveUnused(styleImageRemoveUnusedCallback: StyleImageRemoveUnusedCallback): Cancelable {
    checkNativeMap("subscribeStyleImageRemoveUnused")
    return nativeObserver.subscribeStyleImageRemoveUnused(styleImageRemoveUnusedCallback)
  }

  /**
   * Subscribes to `CameraChanged` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param cameraChangedCallback
   */
  override fun subscribeCameraChanged(cameraChangedCallback: CameraChangedCallback): Cancelable {
    checkNativeMap("subscribeCameraChanged")
    return nativeObserver.subscribeCameraChanged(cameraChangedCallback)
  }

  /**
   * Subscribes to [CameraChangedCoalesced] event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param cameraChangedCoalescedCallback the callback to be invoked when the camera changes.
   */
  @com.mapbox.annotation.MapboxExperimental
  override fun subscribeCameraChangedCoalesced(cameraChangedCoalescedCallback: CameraChangedCoalescedCallback): Cancelable {
    checkNativeMap("subscribeCameraChangedCoalesced")
    return nativeObserver.subscribeCameraChangedCoalesced(cameraChangedCoalescedCallback)
  }

  /**
   * Subscribes to `RenderFrameStarted` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param renderFrameStartedCallback
   */
  override fun subscribeRenderFrameStarted(renderFrameStartedCallback: RenderFrameStartedCallback): Cancelable {
    checkNativeMap("subscribeRenderFrameStarted")
    return nativeObserver.subscribeRenderFrameStarted(renderFrameStartedCallback)
  }

  /**
   * Subscribes to `RenderFrameFinished` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param renderFrameFinishedCallback
   */
  override fun subscribeRenderFrameFinished(renderFrameFinishedCallback: RenderFrameFinishedCallback): Cancelable {
    checkNativeMap("subscribeRenderFrameFinished")
    return nativeObserver.subscribeRenderFrameFinished(renderFrameFinishedCallback)
  } // Attribution reviewed and approved

  /**
   * Subscribes to `ResourceRequest` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param resourceRequestCallback
   */
  override fun subscribeResourceRequest(resourceRequestCallback: ResourceRequestCallback): Cancelable {
    checkNativeMap("subscribeResourceRequest")
    return nativeObserver.subscribeResourceRequest(resourceRequestCallback)
  } // Attribution reviewed and approved

  /**
   * Subscribes to an experimental `GenericEvent` event.
   *
   * @return cancellable object to unsubscribe from the event.
   *
   * @param eventName
   * @param genericEventCallback
   */
  @MapboxExperimental
  override fun subscribeGenericEvent(
    eventName: String,
    genericEventCallback: GenericEventCallback
  ): Cancelable {
    checkNativeMap("subscribeGenericEvent")
    return nativeObserver.subscribeGenericEvent(eventName, genericEventCallback)
  } // Attribution reviewed and approved

  /**
   * Add a listener that's going to be invoked whenever map camera changes.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeCameraChange] instead.",
    replaceWith = ReplaceWith("subscribeCameraChanged(cameraChangedCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnCameraChangeListener(onCameraChangeListener: OnCameraChangeListener) {
    checkNativeMap("addOnCameraChangeListener")
    nativeObserver.addOnCameraChangeListener(onCameraChangeListener)
  }

  /**
   * Remove the camera change listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeCameraChange] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnCameraChangeListener(onCameraChangeListener: OnCameraChangeListener) {
    checkNativeMap("removeOnCameraChangeListener")
    nativeObserver.removeOnCameraChangeListener(onCameraChangeListener)
  }

  // Map events
  /**
   * Add a listener that's going to be invoked whenever map has entered the idle state.
   *
   * The Map is in the idle state when there are no ongoing transitions and the Map has rendered all
   * available tiles.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeMapIdle] instead.",
    replaceWith = ReplaceWith("subscribeMapIdle(mapIdleCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnMapIdleListener(onMapIdleListener: OnMapIdleListener) {
    checkNativeMap("addOnMapIdleListener")
    nativeObserver.addOnMapIdleListener(onMapIdleListener)
  }

  /**
   * Remove the map idle listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeMapIdle] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnMapIdleListener(onMapIdleListener: OnMapIdleListener) {
    checkNativeMap("removeOnMapIdleListener")
    nativeObserver.removeOnMapIdleListener(onMapIdleListener)
  }

  /**
   * Add a listener that's going to be invoked whenever there's a map load error.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeMapLoadingError] instead.",
    replaceWith = ReplaceWith("subscribeMapLoadingError(mapLoadingErrorCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnMapLoadErrorListener(onMapLoadErrorListener: OnMapLoadErrorListener) {
    checkNativeMap("addOnMapLoadErrorListener")
    nativeObserver.addOnMapLoadErrorListener(onMapLoadErrorListener)
  }

  /**
   * Remove the map error listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeMapLoadingError] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnMapLoadErrorListener(onMapLoadErrorListener: OnMapLoadErrorListener) {
    checkNativeMap("removeOnMapLoadErrorListener")
    nativeObserver.removeOnMapLoadErrorListener(onMapLoadErrorListener)
  }

  /**
   * Add a listener that's going to be invoked whenever the Map's style has been fully loaded, and
   * the Map has rendered all visible tiles.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeMapLoaded] instead.",
    replaceWith = ReplaceWith("subscribeMapLoaded(mapLoadedCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnMapLoadedListener(onMapLoadedListener: OnMapLoadedListener) {
    checkNativeMap("addOnMapLoadedListener")
    nativeObserver.addOnMapLoadedListener(onMapLoadedListener)
  }

  /**
   * Remove the map loaded listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeMapLoaded] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnMapLoadedListener(onMapLoadedListener: OnMapLoadedListener) {
    checkNativeMap("removeOnMapLoadedListener")
    nativeObserver.removeOnMapLoadedListener(onMapLoadedListener)
  }

  // Render frame events
  /**
   * Add a listener that's going to be invoked whenever the Map started rendering a frame.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeRenderFrameStarted] instead.",
    replaceWith = ReplaceWith("subscribeRenderFrameStarted(renderFrameStartedCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnRenderFrameStartedListener(onRenderFrameStartedListener: OnRenderFrameStartedListener) {
    checkNativeMap("addOnRenderFrameStartedListener")
    nativeObserver.addOnRenderFrameStartedListener(onRenderFrameStartedListener)
  }

  /**
   * Remove the render frame started listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeRenderFrameStarted] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnRenderFrameStartedListener(onRenderFrameStartedListener: OnRenderFrameStartedListener) {
    checkNativeMap("removeOnRenderFrameStartedListener")
    nativeObserver.removeOnRenderFrameStartedListener(onRenderFrameStartedListener)
  }

  /**
   * Add a listener that's going to be invoked whenever the Map finished rendering a frame.
   *
   * The render-mode value tells whether the Map has all data ("full") required to render the visible viewport.
   * The needs-repaint value provides information about ongoing transitions that trigger Map repaint.
   * The placement-changed value tells if the symbol placement has been changed in the visible viewport.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeRenderFrameFinished] instead.",
    replaceWith = ReplaceWith("subscribeRenderFrameFinished(renderFrameFinishedCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnRenderFrameFinishedListener(onRenderFrameFinishedListener: OnRenderFrameFinishedListener) {
    checkNativeMap("addOnRenderFrameFinishedListener")
    nativeObserver.addOnRenderFrameFinishedListener(onRenderFrameFinishedListener)
  }

  /**
   * Remove the render frame finished listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeRenderFrameFinished] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnRenderFrameFinishedListener(onRenderFrameFinishedListener: OnRenderFrameFinishedListener) {
    checkNativeMap("removeOnRenderFrameFinishedListener")
    nativeObserver.removeOnRenderFrameFinishedListener(onRenderFrameFinishedListener)
  }

  // Source events
  /**
   * Add a listener that's going to be invoked whenever a source has been added with StyleManager#addStyleSource
   * runtime API.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeSourceAdded] instead.",
    replaceWith = ReplaceWith("subscribeSourceAdded(sourceAddedCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnSourceAddedListener(onSourceAddedListener: OnSourceAddedListener) {
    checkNativeMap("addOnSourceAddedListener")
    nativeObserver.addOnSourceAddedListener(onSourceAddedListener)
  }

  /**
   * Remove the source added listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeSourceAdded] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnSourceAddedListener(onSourceAddedListener: OnSourceAddedListener) {
    checkNativeMap("removeOnSourceAddedListener")
    nativeObserver.removeOnSourceAddedListener(onSourceAddedListener)
  }
  // Attribution reviewed and approved
  /**
   * Add a listener that's going to be invoked whenever the source data has been loaded.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeSourceDataLoaded] instead.",
    replaceWith = ReplaceWith("subscribeSourceDataLoaded(sourceDataLoadedCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnSourceDataLoadedListener(onSourceDataLoadedListener: OnSourceDataLoadedListener) {
    checkNativeMap("addOnSourceDataLoadedListener")
    nativeObserver.addOnSourceDataLoadedListener(onSourceDataLoadedListener)
  }

  /**
   * Remove the source data loaded listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeSourceDataLoaded] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnSourceDataLoadedListener(onSourceDataLoadedListener: OnSourceDataLoadedListener) {
    checkNativeMap("removeOnSourceDataLoadedListener")
    nativeObserver.removeOnSourceDataLoadedListener(onSourceDataLoadedListener)
  }

  /**
   * Add a listener that's going to be invoked whenever a source has been removed with StyleManager#removeStyleSource
   * runtime API.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeSourceRemoved] instead.",
    replaceWith = ReplaceWith("subscribeSourceRemoved(sourceRemovedCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnSourceRemovedListener(onSourceRemovedListener: OnSourceRemovedListener) {
    checkNativeMap("addOnSourceRemovedListener")
    nativeObserver.addOnSourceRemovedListener(onSourceRemovedListener)
  }

  /**
   * Remove the source removed listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeSourceRemoved] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnSourceRemovedListener(onSourceRemovedListener: OnSourceRemovedListener) {
    checkNativeMap("removeOnSourceRemovedListener")
    nativeObserver.removeOnSourceRemovedListener(onSourceRemovedListener)
  }

  // Style events
  /**
   * Add a listener that's going to be invoked whenever the requested style has been fully loaded,
   * including the style specified sprite and sources.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeStyleLoaded] instead.",
    replaceWith = ReplaceWith("subscribeStyleLoaded(styleLoadedCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnStyleLoadedListener(onStyleLoadedListener: OnStyleLoadedListener) {
    checkNativeMap("addOnStyleLoadedListener")
    nativeObserver.addOnStyleLoadedListener(onStyleLoadedListener)
  }

  /**
   * Remove the style loaded listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeStyleLoaded] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnStyleLoadedListener(onStyleLoadedListener: OnStyleLoadedListener) {
    checkNativeMap("removeOnStyleLoadedListener")
    nativeObserver.removeOnStyleLoadedListener(onStyleLoadedListener)
  }

  /**
   * Add a listener that's going to be invoked whenever the requested style data been loaded.
   * The 'type' property defines what kind of style data has been loaded.
   *
   * This event may be useful when application needs to modify style layers or sources and add or remove sources
   * before style is fully loaded.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeStyleDataLoaded] instead.",
    replaceWith = ReplaceWith("subscribeStyleDataLoaded(styleDataLoadedCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnStyleDataLoadedListener(onStyleDataLoadedListener: OnStyleDataLoadedListener) {
    checkNativeMap("addOnStyleDataLoadedListener")
    nativeObserver.addOnStyleDataLoadedListener(onStyleDataLoadedListener)
  }

  /**
   * Remove the style data loaded listener
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeStyleDataLoaded] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnStyleDataLoadedListener(onStyleDataLoadedListener: OnStyleDataLoadedListener) {
    checkNativeMap("removeOnStyleDataLoadedListener")
    nativeObserver.removeOnStyleDataLoadedListener(onStyleDataLoadedListener)
  }

  /**
   * Add a listener that's going to be invoked whenever a style has a missing image.
   *
   * This event is emitted when the Map renders visible tiles and one of the required images is
   * missing in the sprite sheet.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeStyleImageMissing] instead.",
    replaceWith = ReplaceWith("subscribeStyleImageMissing(styleImageMissingCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnStyleImageMissingListener(onStyleImageMissingListener: OnStyleImageMissingListener) {
    checkNativeMap("addOnStyleImageMissingListener")
    nativeObserver.addOnStyleImageMissingListener(onStyleImageMissingListener)
  }

  /**
   * Remove the style image missing listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeStyleImageMissing] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnStyleImageMissingListener(onStyleImageMissingListener: OnStyleImageMissingListener) {
    checkNativeMap("removeOnStyleImageMissingListener")
    nativeObserver.removeOnStyleImageMissingListener(onStyleImageMissingListener)
  }

  /**
   * Add a listener that's going to be invoked whenever an image added to the Style is no longer
   * needed and can be removed using StyleManager#removeStyleImage method.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use [subscribeStyleImageRemoveUnused] instead.",
    replaceWith = ReplaceWith("subscribeStyleImageRemoveUnused(styleImageRemoveUnusedCallback)"),
    level = DeprecationLevel.WARNING
  )
  override fun addOnStyleImageUnusedListener(onStyleImageUnusedListener: OnStyleImageUnusedListener) {
    checkNativeMap("addOnStyleImageUnusedListener")
    nativeObserver.addOnStyleImageUnusedListener(onStyleImageUnusedListener)
  }

  /**
   * Remove the style image unused listener.
   */
  @Deprecated(
    message = "This method is deprecated, and will be removed in next major release. use cancelable returned from [subscribeStyleImageRemoveUnused] to remove the listener.",
    level = DeprecationLevel.WARNING
  )
  override fun removeOnStyleImageUnusedListener(onStyleImageUnusedListener: OnStyleImageUnusedListener) {
    checkNativeMap("removeOnStyleImageUnusedListener")
    nativeObserver.removeOnStyleImageUnusedListener(onStyleImageUnusedListener)
  }

  /**
   * Triggers a repaint of the map.
   */
  fun triggerRepaint() {
    checkNativeMap("triggerRepaint")
    nativeMap.triggerRepaint()
  }

  /**
   * Get the map's current free camera options. After mutation, it should be set back to the map.
   * @return The current free camera options.
   */
  override fun getFreeCameraOptions(): FreeCameraOptions {
    checkNativeMap("getFreeCameraOptions")
    return nativeMap.getFreeCameraOptions()
  }

  /**
   * Sets the map view with the free camera options.
   *
   * FreeCameraOptions provides more direct access to the underlying camera entity.
   * For backwards compatibility the state set using this API must be representable with
   * `CameraOptions` as well. Parameters are clamped to a valid range or discarded as invalid
   * if the conversion to the pitch and bearing presentation is ambiguous. For example orientation
   * can be invalid if it leads to the camera being upside down or the quaternion has zero length.
   *
   * @param freeCameraOptions The free camera options to set.
   */
  override fun setCamera(freeCameraOptions: FreeCameraOptions) {
    checkNativeMap("setCamera")
    nativeMap.setCamera(freeCameraOptions)
  }

  /**
   * Get elevation for given coordinate. Value is available only for the visible region on the screen, if terrain (DEM) tile is available.
   *
   * @param coordinate defined as longitude-latitude pair.
   *
   * @return Elevation (in meters) multiplied by current terrain exaggeration, or empty if elevation for the coordinate is not available.
   */
  fun getElevation(coordinate: Point): Double? {
    checkNativeMap("getElevation")
    return nativeMap.getElevation(coordinate)
  }

  /**
   * The tile cache budget hint to be used by the map. The budget can be given in
   * tile units or in megabytes. A Map will do the best effort to keep memory
   * allocations for a non essential resources within the budget.
   *
   * If the tile cache budget is specified in megabytes, the engine will attempt
   * to use ETC2 texture compression for raster layers.
   *
   * If null is set, the tile cache budget in tile units will be dynamically calculated based on
   * the current viewport size.
   *
   * @param tileCacheBudget The tile cache budget hint to be used by the Map.
   */
  fun setTileCacheBudget(tileCacheBudget: TileCacheBudget?) {
    checkNativeMap("setTileCacheBudget")
    nativeMap.setTileCacheBudget(tileCacheBudget)
  }

  /**
   * Sets whether multiple copies of the world will be rendered side by side beyond -180 and 180 degrees longitude.
   * If disabled, when the map is zoomed out far enough that a single representation of the world
   * does not fill the map's entire container, there will be blank space beyond 180 and -180 degrees longitude.
   * In this case, features that cross 180 and -180 degrees longitude will be cut in two
   * (with one portion on the right edge of the map and the other on the left edge of the map) at every zoom level.
   *
   * By default, renderWorldCopies is set to `true`.
   *
   * @param renderWorldCopies The `boolean` value defining whether rendering world copies is going to be enabled or not.
   */
  fun setRenderWorldCopies(renderWorldCopies: Boolean) {
    checkNativeMap("setRenderWorldCopies")
    nativeMap.setRenderWorldCopies(renderWorldCopies)
  }

  /**
   * Returns whether multiple copies of the world are being rendered side by side beyond -180 and 180 degrees longitude.
   *
   * @return `true` if rendering world copies is enabled, `false` otherwise.
   */
  fun getRenderWorldCopies(): Boolean {
    checkNativeMap("getRenderWorldCopies")
    return nativeMap.getRenderWorldCopies()
  }

  /**
   * A convex polygon that describes the shape of the screen in case it is non-rectangular.
   * Every coordinate is in 0 to 1 range, with (0, 0) being the map view top-left and (1, 1) the bottom-right.
   * The points have to be given in clockwise winding order. The polygon will be closed automatically, so for a rectangular shape, pass in 4 points.
   * Use this, if the visible screen area is obscured enough that using a custom shape improves performance.
   *
   * @param shape shape of the screen
   *
   */
  @MapboxExperimental
  fun setScreenCullingShape(shape: List<Vec2>) {
    checkNativeMap("setScreenCullingShape")
    return nativeMap.setScreenCullingShape(shape)
  }

  /**
   * A convex polygon that describes the shape of the screen in case it is non-rectangular.
   * Every screen-coordinate is in 0 to 1 range, with (0, 0) being top-left and (1, 1) bottom-right.
   * The points have to be given in clockwise winding order. The polygon will be closed automatically, so for a rectangular shape, pass in 4 points.
   * Use this if the visible screen area is obscured enough that using a custom shape improves performance.
   *
   * @return shape of the screen
   */
  @MapboxExperimental
  fun getScreenCullingShape(): List<Vec2> {
    checkNativeMap("getScreenCullingShape")
    return nativeMap.getScreenCullingShape()
  }

  // MARK: - Accessibility Scale Behavior

  @VisibleForTesting(otherwise = PRIVATE)
  internal var scaleBehavior: SymbolScaleBehavior = SymbolScaleBehavior.fixed(1.0f)
  private var accessibilityContext: android.content.Context? = null
  private var configCallbacks: android.content.ComponentCallbacks? = null
  private var currentSystemFontScale: Float = 1.0f

  internal fun initializeAccessibility(context: android.content.Context) {
    accessibilityContext = context.applicationContext
    currentSystemFontScale = context.resources.configuration.fontScale
  }

  /**
   * Controls how map symbols scale in response to system font size.
   *
   * Modes:
   * - `.fixed(scaleFactor)` - Fixed scale (default: 1.0)
   * - `.system` - Scales with system font size
   * - `.system(mapping)` - Scales with custom mapping
   */
  @MapboxExperimental
  var symbolScaleBehavior: SymbolScaleBehavior
    get() = scaleBehavior
    set(value) {
      checkNativeMap("symbolScaleBehavior")
      scaleBehavior = value

      if (value.isSystem()) {
        registerConfigurationObserver()
        applyCurrentScale()
      } else if (value.isFixed()) {
        unregisterConfigurationObserver()
        value.scaleFactor?.let { setScaleFactor(it) }
      }
    }

  /**
   * Registers observer for system font scale changes.
   * Thread-safe: synchronized to prevent concurrent registration.
   */
  @Synchronized
  private fun registerConfigurationObserver() {
    val context = accessibilityContext ?: return
    if (configCallbacks != null) return

    configCallbacks = object : android.content.ComponentCallbacks {
      override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        val newFontScale = newConfig.fontScale
        // Android delivers this on the main thread, while the native map and the scale state
        // belong to the Mapbox thread.
        dispatcher.runOrDispatch {
          if (newFontScale != currentSystemFontScale && isMapValid && scaleBehavior.isSystem()) {
            currentSystemFontScale = newFontScale
            applyCurrentScale()
          }
        }
      }
      override fun onLowMemory() {}
    }
    context.registerComponentCallbacks(configCallbacks)
  }

  /**
   * Unregisters observer for system font scale changes.
   * Thread-safe: synchronized to prevent concurrent unregistration.
   */
  @Synchronized
  private fun unregisterConfigurationObserver() {
    val context = accessibilityContext ?: return
    configCallbacks?.let {
      try {
        context.unregisterComponentCallbacks(it)
      } catch (e: Exception) {
        // Catch any exceptions during unregistration
        logW(TAG, "Failed to unregister configuration observer: ${e.message}")
      } finally {
        // Always clear the reference even if unregistration fails
        configCallbacks = null
      }
    }
  }

  /**
   * Applies current system font scale using the configured mapping function.
   * Only called for System mode (Fixed mode doesn't respond to system changes).
   */
  private fun applyCurrentScale() {
    val mapping = scaleBehavior.mapping ?: SymbolScaleBehavior.defaultMapping
    val scaleFactor = mapping(currentSystemFontScale)
    setScaleFactor(scaleFactor)
  }

  private fun setScaleFactor(scaleFactor: Float) {
    checkNativeMap("setScaleFactor")
    nativeMap.setScaleFactor(scaleFactor)
  }

  /**
   * Internal accessor to retrieve the current scale factor from the native map.
   */
  @VisibleForTesting(otherwise = PRIVATE)
  internal fun getScaleFactor(): Float {
    checkNativeMap("getScaleFactor")
    return nativeMap.getScaleFactor()
  }

  /**
   * Enable real-time collection of map rendering performance statistics, for development purposes. Use after `render()` has
   * been called for the first time.
   *
   * Collects CPU, GPU resource usage and timings of layers and rendering groups over a user-configurable sampling duration.
   * Use the collected information to find which layers or rendering groups might be performing poorly. Use
   * [PerformanceStatisticsOptions] to configure the following statistics collection behaviors:
   * <ul>
   *     <li>Specify the types of sampling: cumulative, per-frame, or both.</li>
   *     <li>Define the minimum amount of time over which to perform sampling.</li>
   * </ul>
   *
   * Utilize [PerformanceStatisticsCallback] to observe the collected performance statistics. The callback function is invoked
   * after the configured sampling duration has elapsed. The callback is invoked on the main thread. The collection process is
   * continuous; without user-input, it restarts after each callback invocation. Note: Specifying a negative sampling duration
   * or omitting the callback function will result in no operation, which will be logged for visibility.
   *
   * In order to stop the collection process, call [stopPerformanceStatisticsCollection].
   *
   * @param options Statistics collection options
   * @param callback The callback to be invoked when statistics are available after the configured amount of
   * time.
   */
  @MapboxExperimental
  fun startPerformanceStatisticsCollection(
    options: PerformanceStatisticsOptions,
    callback: PerformanceStatisticsCallback,
  ) {
    checkNativeMap("startPerformanceStatisticsCollection")
    nativeMap.startPerformanceStatisticsCollection(options, callback)
    performanceCollectionStatisticsStarted = true
  }

  /**
   * Disable performance statistics collection.
   *
   * Calling [stopPerformanceStatisticsCollection] when no collection is enabled is a no-op. After calling
   * [startPerformanceStatisticsCollection], [stopPerformanceStatisticsCollection] must be called before collection can be
   * restarted.
   */
  @MapboxExperimental
  fun stopPerformanceStatisticsCollection() {
    checkNativeMap("stopPerformanceStatisticsCollection")
    nativeMap.stopPerformanceStatisticsCollection()
    performanceCollectionStatisticsStarted = false
  }

  /**
   * Calculates a target point where the camera should move after dragging from
   * a screen coordinate `startCoordinate` to another coordinate `endCoordinate`.
   *
   * @param fromPoint The `screen coordinate` to drag the map from, measured in `platform pixels` from top to bottom and from left to right.
   * @param toPoint The `screen coordinate` to drag the map to, measured in `platform pixels` from top to bottom and from left to right.
   *
   * @return The [CameraOptions] object with the center variable set to the computed target location.
   */
  override fun cameraForDrag(fromPoint: ScreenCoordinate, toPoint: ScreenCoordinate): CameraOptions {
    checkNativeMap("cameraForDrag")
    return nativeMap.cameraForDrag(fromPoint, toPoint)
  }

  /**
   * Sets the map [MapCenterAltitudeMode] that defines behavior of the center point
   * altitude for all subsequent camera manipulations.
   *
   * Note: any gesture changing the map camera will set [MapCenterAltitudeMode.TERRAIN]
   * when finished.
   */
  override fun setCenterAltitudeMode(mode: MapCenterAltitudeMode) {
    checkNativeMap("setCenterAltitudeMode")
    nativeMap.setCenterAltitudeMode(mode)
  }

  /**
   * Returns the map's [MapCenterAltitudeMode].
   *
   * @return The map's [MapCenterAltitudeMode].
   */
  override fun getCenterAltitudeMode(): MapCenterAltitudeMode {
    checkNativeMap("getCenterAltitudeMode")
    return nativeMap.getCenterAltitudeMode()
  }

  /**
   * Call extension function on [CameraAnimationsPlugin].
   * In most cases should not be called directly.
   */
  override fun cameraAnimationsPlugin(function: (CameraAnimationsPlugin.() -> Any?)): Any? {
    cameraAnimationsPlugin?.let {
      return function.invoke(it)
    }
    logW(
      TAG,
      "Either camera plugin is not added to the MapView or MapView has already been destroyed;" +
        " MapboxMap camera extension functions are no-op."
    )
    return null
  }

  /**
   * Call extension function on [GesturesPlugin].
   * In most cases should not be called directly.
   */
  override fun gesturesPlugin(function: (GesturesPlugin.() -> Any?)): Any? {
    gesturesPlugin?.let {
      return function.invoke(it)
    }
    logW(
      TAG,
      "Either gestures plugin is not added to the MapView or MapView has already been destroyed;" +
        " MapboxMap gestures extension functions are no-op."
    )
    return null
  }
  // Attribution reviewed and approved
  @OptIn(MapboxExperimental::class)
  @JvmSynthetic
  internal fun onDestroy() {
    // Cancel first so no coroutine on scope/immediateScope runs against the map torn down below.
    mapboxMapJob.cancel()
    // Always attempt to clean up observers first to prevent memory leaks
    unregisterConfigurationObserver()
    accessibilityContext = null

    if (performanceCollectionStatisticsStarted) {
      stopPerformanceStatisticsCollection()
    }
    cameraAnimationsPlugin = null
    gesturesPlugin = null
    interactions.forEach {
      it.cancel()
    }
    interactions.clear()
    styleObserver.onDestroy()
    isMapValid = false
    throttlers.clear()
  }

  /**
   * Returns tileIDs that cover current map camera
   *
   * Note! This is an experimental API and behavior might change in future.
   * As of v11.30, this returns `OverscaledTileID` (previously `CanonicalTileID`,
   * which is still preserved as the `canonical` field) so that callers can distinguish
   * overscaled tiles from their canonical zoom level, and distinguish tiles that repeat
   * across the antimeridian via their `wrap` offset. Overscaling only happens when
   * `TileCoverOptions.maxZoom` is set and the camera's zoom exceeds it: the tile is
   * clamped to `maxZoom`, and `canonical` holds the coordinate at that clamped zoom level.
   *
   * @param tileCoverOptions Options for the tile cover method
   * @param cameraOptions This is an extra parameter for future use. Has no effect for now.
   */
  @MapboxExperimental
  fun tileCover(
    tileCoverOptions: TileCoverOptions,
    cameraOptions: CameraOptions?
  ): List<OverscaledTileID> {
    checkNativeMap("tileCover")
    return nativeMap.tileCover(tileCoverOptions, cameraOptions)
  }

  /**
   * Returns attributions for the data used by the Map's style.
   *
   * @return An array of attributions for the data sources used by the Map's style.
   */
  fun getAttributions(): List<String> {
    checkNativeMap("getAttributions")
    return nativeMap.getAttributions()
  }

  @JvmSynthetic
  internal fun addViewAnnotation( // Attribution reviewed and approved
    viewId: String, // Attribution reviewed and approved
    options: ViewAnnotationOptions // Attribution reviewed and approved
  ): Expected<String, None> { // Attribution reviewed and approved
    checkNativeMap("addViewAnnotation")
    return nativeMap.addViewAnnotation(viewId, options)
  }

  /**
   * Specify layers that view annotations should avoid. This applies to ALL view annotations associated to any layer.
   * The API currently only supports line layers.
   *
   * @param layerIds A list of layerIDs of layers on the features of which the view annotation should not be placed. Passing `null` will clear the list of layers.
   *
   * @return A string describing an error if the operation was not successful, empty otherwise.
   */
  @MapboxExperimental
  internal fun setViewAnnotationAvoidLayers(layerIds: HashSet<String>?): Expected<String, None> {
    checkNativeMap("setViewAnnotationAvoidLayers")
    return nativeMap.setViewAnnotationAvoidLayers(layerIds)
  }

  /**
   * Returns a list of layer ids of layers that all layer associated view annotations are set to avoid.
   *
   * @return A list of layer ids if there are any, empty set otherwise.
   */
  @MapboxExperimental
  internal fun getViewAnnotationAvoidLayers(): HashSet<String> {
    checkNativeMap("getViewAnnotationAvoidLayers")
    return nativeMap.getViewAnnotationAvoidLayers()
  }

  /**
   * Rectangular screen regions that view annotations should avoid. This applies to view annotations
   * with [ViewAnnotationOptions.enableAvoidRegions] set to `true`.
   */
  @MapboxExperimental
  internal var viewAnnotationAvoidRegions: List<ScreenBox>
    get() {
      checkNativeMap("viewAnnotationAvoidRegions")
      return nativeMap.getViewAnnotationAvoidRegions()
    }
    set(value) {
      checkNativeMap("viewAnnotationAvoidRegions")
      nativeMap.setViewAnnotationAvoidRegions(value)
    }

  @JvmSynthetic
  internal fun updateViewAnnotation( // Attribution reviewed and approved
    viewId: String, // Attribution reviewed and approved
    options: ViewAnnotationOptions // Attribution reviewed and approved
  ): Expected<String, None> { // Attribution reviewed and approved
    checkNativeMap("updateViewAnnotation")
    return nativeMap.updateViewAnnotation(viewId, options)
  }

  @JvmSynthetic
  internal fun removeViewAnnotation(viewId: String): Expected<String, None> {
    checkNativeMap("removeViewAnnotation")
    return nativeMap.removeViewAnnotation(viewId)
  }

  @JvmSynthetic
  internal fun getViewAnnotationOptions(identifier: String): Expected<String, ViewAnnotationOptions> {
    checkNativeMap("getViewAnnotationOptions")
    return nativeMap.getViewAnnotationOptions(identifier)
  }

  @JvmSynthetic
  internal fun setViewAnnotationPositionsUpdateListener(listener: DelegatingViewAnnotationPositionsUpdateListener?) {
    checkNativeMap("setViewAnnotationPositionsUpdateListener")
    return nativeMap.setViewAnnotationPositionsUpdateListener(listener)
  }

  private fun checkNativeMap(methodName: String, checkMapThread: Boolean = true) {
    if (checkMapThread) {
      threadChecker.throwIfNotMainThread()
    }
    if (!isMapValid) {
      logW(
        TAG,
        "MapboxMap object (accessing $methodName) should not be stored and used after MapView is destroyed.",
        throttlers[methodName],
      )
    }
  }

  /**
   * Add the map interaction (e.g. clicking / long clicking map features or map surface).
   * Most common interactions are [ClickInteraction] and [LongClickInteraction].
   *
   * @param interaction any concrete implementation of base [MapInteraction].
   *
   * @return [Cancelable] object. Call [Cancelable.cancel] when the interaction is not needed anymore.
   *  Note: destroying the map will cancel all registered interactions.
   */
  @MapboxExperimental
  override fun addInteraction(interaction: MapInteraction): Cancelable {
    checkNativeMap("addInteraction")
    val cancelable = nativeMap.addInteraction(interaction.coreInteraction)
    interactions.add(cancelable)
    return Cancelable {
      interactions.remove(cancelable)
      cancelable.cancel()
    }
  }

  /**
   * For internal usage.
   */
  @MapboxExperimental
  @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
  override fun dispatch(platformEventInfo: PlatformEventInfo) {
    checkNativeMap("dispatch")
    nativeMap.dispatch(platformEventInfo)
  }

  /**
   * Sets the state map for given [featuresetFeature] coming from an interaction callback asynchronously.
   *
   * @param featuresetFeature the featureset feature coming from an interaction callback.
   * @param state describes the new state of the map for given [featuresetFeature].
   * @param callback The optional [QueryFeatureStateCallback] called when the query completes.
   *
   * @return A [Cancelable] object that could be used to cancel the pending query.
   */
  @JvmOverloads
  fun <FS : FeatureState> setFeatureState(
    featuresetFeature: FeaturesetFeature<FS>,
    state: FS,
    callback: FeatureStateOperationCallback = FeatureStateOperationCallback { }
  ): Cancelable {
    checkNativeMap("setFeatureState")
    return featuresetFeature.id?.let { id ->
      nativeMap.setFeatureState(
        featuresetFeature.descriptor.toFeaturesetDescriptor(),
        id,
        state.internalState,
        callback
      )
    } ?: Cancelable { }.also {
      logW(TAG, "setFeatureState called but featuresetFeature.id is NULL!")
    }
  }

  /**
   * Sets the state map of a feature within a style source asynchronously.
   *
   * This API should be used with caution as [Feature] defined by the [FeaturesetFeatureId.featureId] only might not
   * be compatible with provided [FeaturesetFeatureId.featureNamespace] and [descriptor] and thus API behaviour might be
   * unexpected. It is safer to use overloaded [getFeatureState] taking [FeaturesetFeature].
   *
   * @param descriptor [TypedFeaturesetDescriptor] object representing either a featureset or a single layer.
   * @param id identifier holding feature id and feature namespace.
   * @param state describes the new state of the map for given feature.
   * @param callback The optional [QueryFeatureStateCallback] called when the query completes.
   *
   * @return A [Cancelable] object that could be used to cancel the pending query.
   */
  @MapboxExperimental
  @MapboxDelicateApi
  @JvmOverloads
  fun <FS : FeatureState> setFeatureState(
    descriptor: TypedFeaturesetDescriptor<FS, *>,
    id: FeaturesetFeatureId,
    state: FS,
    callback: FeatureStateOperationCallback = FeatureStateOperationCallback { }
  ): Cancelable {
    checkNativeMap("setFeatureState")
    return nativeMap.setFeatureState(
      descriptor.toFeaturesetDescriptor(),
      id,
      state.internalState,
      callback
    )
  }

  /**
   * Gets the state map for given [FeaturesetFeature].
   *
   * @param featuresetFeature typed [FeaturesetFeature] obtained from [MapInteraction] or needed overload of [queryRenderedFeatures].
   * @param callback The [FeatureStateCallback] called when the query completes.
   *
   * @return A [Cancelable] object that could be used to cancel the pending query.
   */
  @MapboxExperimental
  fun <FS : FeatureState> getFeatureState(
    featuresetFeature: FeaturesetFeature<FS>,
    callback: FeatureStateCallback<FS>
  ): Cancelable {
    checkNativeMap("getFeatureState")
    return featuresetFeature.id?.let { id ->
      nativeMap.getFeatureState(
        featuresetFeature.descriptor.toFeaturesetDescriptor(),
        id
      ) {
        // trigger callback only when no error occurred
        it.onValue { stateAsValue ->
          callback.onFeatureState(
            featuresetFeature.descriptor.getFeatureState(stateAsValue)
          )
        }
      }
    } ?: Cancelable { }.also {
      logW(TAG, "getFeatureState called but featuresetFeature.id is NULL!")
    }
  }

  /**
   * Gets the state map of a feature from a featureset asynchronously.
   *
   * This API should be used with caution as [Feature] defined by the [FeaturesetFeatureId.featureId] only might not
   * be compatible with provided [FeaturesetFeatureId.featureNamespace] and [descriptor] and thus API behaviour might be
   * unexpected. It is safer to use overloaded [getFeatureState] taking [FeaturesetFeature].
   *
   * @param descriptor [TypedFeaturesetDescriptor] object representing either a featureset or a single layer.
   * @param id identifier holding feature id and feature namespace.
   * @param callback The [FeatureStateCallback] called when the query completes.
   *
   * @return A [Cancelable] object that could be used to cancel the pending query.
   */
  @MapboxExperimental
  @MapboxDelicateApi
  fun <FS : FeatureState> getFeatureState(
    descriptor: TypedFeaturesetDescriptor<FS, *>,
    id: FeaturesetFeatureId,
    callback: FeatureStateCallback<FS>
  ): Cancelable {
    checkNativeMap("getFeatureState")
    return nativeMap.getFeatureState(
      descriptor.toFeaturesetDescriptor(),
      id,
    ) {
      // trigger callback only when no error occurred
      it.onValue { stateAsValue ->
        callback.onFeatureState(
          descriptor.getFeatureState(stateAsValue)
        )
      }
    }
  }

  /**
   * Removes entries from a feature state based on [featuresetFeature] coming from an interaction callback.
   *
   * Removes a specified property or all property from a feature's state object, depending on the value of
   * [stateKey].
   *
   * @param featuresetFeature The featureset feature coming from an interaction callback.
   * @param stateKey The key of the property to remove. If `null`, all feature's state object properties are removed.
   * @param callback The [FeatureStateOperationCallback] called when the operation completes or ends.
   *
   * @return A [Cancelable] object that could be used to cancel the pending operation.
   */
  @JvmOverloads
  fun <FS, FSK> removeFeatureState(
    featuresetFeature: FeaturesetFeature<FS>,
    stateKey: FSK? = null,
    callback: FeatureStateOperationCallback = FeatureStateOperationCallback { }
  ): Cancelable where FS : FeatureState, FSK : FeatureStateKey<FS> {
    checkNativeMap("removeFeatureState")
    return featuresetFeature.id?.let { id ->
      nativeMap.removeFeatureState(
        featuresetFeature.descriptor.toFeaturesetDescriptor(),
        id,
        stateKey?.key,
        callback
      )
    } ?: Cancelable { }.also {
      logW(TAG, "removeFeatureState called but featuresetFeature.id is NULL!")
    }
  }

  /**
   * Removes entries from a feature state object.
   *
   * This API should be used with caution as [Feature] defined by the [FeaturesetFeatureId.featureId] only might not
   * be compatible with provided [FeaturesetFeatureId.featureNamespace] and [descriptor] and thus API behaviour might be
   * unexpected. It is safer to use overloaded [getFeatureState] taking [FeaturesetFeature].
   *
   * Removes a specified property or all property from a feature's state object, depending on the value of
   * [stateKey].
   *
   * @param descriptor [TypedFeaturesetDescriptor] object representing either a featureset or a single layer.
   * @param id identifier holding feature id and feature namespace.
   * @param stateKey The key of the property to remove. If `null`, all feature's state object properties are removed.
   * @param callback The [FeatureStateOperationCallback] called when the operation completes or ends.
   *
   * @return A [Cancelable] object that could be used to cancel the pending operation.
   */
  @MapboxExperimental
  @MapboxDelicateApi
  @JvmOverloads
  fun <FS, FSK> removeFeatureState(
    descriptor: TypedFeaturesetDescriptor<FS, *>,
    id: FeaturesetFeatureId,
    stateKey: FSK? = null,
    callback: FeatureStateOperationCallback = FeatureStateOperationCallback { },
  ): Cancelable where FS : FeatureState, FSK : FeatureStateKey<FS> {
    checkNativeMap("removeFeatureState")
    return nativeMap.removeFeatureState(
      descriptor.toFeaturesetDescriptor(),
      id,
      stateKey?.key,
      callback
    )
  }

  /**
   * Reset all the feature states within a style source.
   *
   * Remove all feature state entries from the specified style source or source layer.
   *
   * @param descriptor [TypedFeaturesetDescriptor] object representing either a featureset or a single layer.
   * @param callback The [FeatureStateOperationCallback] called when the operation completes or ends.
   *
   * @return A [Cancelable] object that could be used to cancel the pending operation.
   */
  @JvmOverloads
  fun resetFeatureStates(
    descriptor: TypedFeaturesetDescriptor<*, *>,
    callback: FeatureStateOperationCallback = FeatureStateOperationCallback { }
  ): Cancelable {
    checkNativeMap("resetFeatureState")
    return nativeMap.resetFeatureStates(descriptor.toFeaturesetDescriptor(), callback)
  }

  /**
   * Queries the map for given [descriptor] and returns typed [FeaturesetFeature] list in the callback.
   *
   * @param descriptor [TypedFeaturesetDescriptor] object representing either a featureset or a single layer.
   * @param geometry The optional geometry ([ScreenCoordinate], [ScreenBox] or list of [ScreenCoordinate]s) to query for rendered features.
   *  Passing NULL is equivalent to passing a bounding box encompassing the entire map viewport.
   * @param filter optional global filter.
   * @param callback The [QueryRenderedFeaturesetFeaturesCallback] called when the query operation completes.
   *
   * @return A `cancelable` object that could be used to cancel the pending query.
   */
  @MapboxExperimental
  @JvmOverloads
  fun <FF : FeaturesetFeature<*>> queryRenderedFeatures(
    descriptor: TypedFeaturesetDescriptor<*, FF>,
    geometry: RenderedQueryGeometry? = null,
    filter: Value? = null,
    callback: QueryRenderedFeaturesetFeaturesCallback<FF>,
  ): Cancelable {
    checkNativeMap("queryRenderedFeatures")
    return nativeMap.queryRenderedFeatures(
      geometry ?: RenderedQueryGeometry.valueOf(
        ScreenBox(
          ScreenCoordinate(0.0, 0.0),
          ScreenCoordinate(getSize().width.toDouble(), getSize().height.toDouble())
        )
      ),
      listOf(
        FeaturesetQueryTarget(
          descriptor.toFeaturesetDescriptor(),
          filter,
          null
        )
      )
    ) { expected ->
      expected.onValue { listQueriedRenderedFeatureAsValue ->
        callback.onQueryRenderedFeatures(
          listQueriedRenderedFeatureAsValue
            // it is fine to have the QueriedFeature without an ID but we require the geometry
            .filter { it.queriedFeature.feature.geometry() != null }
            .map {
              descriptor.getFeaturesetFeature(
                feature = it.queriedFeature.feature,
                featureNamespace = it.queriedFeature.featuresetFeatureId?.featureNamespace,
                rawState = it.queriedFeature.state
              )
            }
        )
      }
    }
  }

  /**
   * Sets a feature state expression that applies to features within the specified featureset.
   *
   * All feature states with expressions that evaluate to true will be applied to the feature.
   * Feature states from later added feature state expressions have higher priority. Regular feature states have higher priority than feature state expressions.
   * The final feature state is determined by applying states in order from lower to higher priority. As a result, multiple expressions that set states with different keys can affect the same features simultaneously.
   * If an expression is added for a feature set, properties from that feature set are used, not the properties from original sources.
   *
   * Note that feature state expressions are evaluated asynchronously, so visual changes may appear
   * a few frames later, even after the callback is called.
   *
   * @param featureStateExpressionId Unique identifier for the state expression.
   * @param featureset The featureset descriptor that specifies which featureset the expression applies to.
   * @param expression The expression to evaluate for the state. Should return boolean.
   * @param state The `state` object with properties to update with their respective new values.
   * @param callback The `feature state operation callback` called when the operation completes.
   *
   */
  @MapboxExperimental
  @MapboxDelicateApi
  override fun <FS : FeatureState> setFeatureStateExpression(
    featureStateExpressionId: Int,
    featureset: TypedFeaturesetDescriptor<FS, *>,
    expression: Value,
    state: FS,
    callback: FeatureStateOperationCallback,
  ) {
    checkNativeMap("setFeatureStateExpression")
    nativeMap.setFeatureStateExpression(
      featureStateExpressionId,
      featureset.toFeaturesetDescriptor(),
      expression,
      state.internalState,
      callback
    )
  }

  /**
   * Removes a specific feature state expression.
   *
   * Remove a specific expression from the feature state expressions based on the expression ID.
   *
   * Note that feature state expressions are evaluated asynchronously, so visual changes may appear
   * a few frames later, even after the callback is called.
   *
   * @param featureStateExpressionId The unique identifier of the expression to remove.
   * @param callback The `feature state operation callback` called when the operation completes.
   */
  @MapboxExperimental
  @MapboxDelicateApi
  override fun removeFeatureStateExpression(
    featureStateExpressionId: Int,
    callback: FeatureStateOperationCallback,
  ) {
    checkNativeMap("removeFeatureStateExpression")
    nativeMap.removeFeatureStateExpression(featureStateExpressionId, callback)
  }

  /**
   * Reset all feature state expressions.
   *
   * Note that feature state expressions are evaluated asynchronously, so visual changes may appear
   * a few frames later, even after the callback is called.
   *
   * @param callback The `feature state operation callback` called when the operation completes.
   */
  @MapboxExperimental
  @MapboxDelicateApi
  override fun resetFeatureStateExpressions(
    callback: FeatureStateOperationCallback,
  ) {
    checkNativeMap("resetFeatureStateExpressions")
    nativeMap.resetFeatureStateExpressions(callback)
  }

  /**
   * For internal usage only.
   */
  @MapboxExperimental
  @MapboxDelicateApi
  @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
  fun getNativeMap(): Map = nativeMap.map

  /**
   * A convenience object to access MapboxMap's static utilities.
   */
  companion object {
    /**
     * Clears temporary map data.
     *
     * Clears temporary map data from the data path defined in the current options.
     * Useful to reduce the disk usage or in case the disk cache contains invalid data.
     *
     * Note that calling this API will affect all maps that use the same data path and does not
     * affect persistent map data like offline style packages.
     *
     * @param callback Called once the request is complete or an error occurred.
     */
    @JvmStatic
    fun clearData(callback: AsyncOperationResultCallback) {
      MapsResourceOptions.clearData(callback)
    }

    @JvmSynthetic
    internal const val QFE_SUPER_CLUSTER = "supercluster" // Attribution reviewed and approved
    @JvmSynthetic
    internal const val QFE_LEAVES = "leaves" // Attribution reviewed and approved
    @JvmSynthetic
    internal const val QFE_LIMIT = "limit" // Attribution reviewed and approved
    @JvmSynthetic
    internal const val QFE_OFFSET = "offset" // Attribution reviewed and approved
    @JvmSynthetic
    internal const val QFE_DEFAULT_LIMIT = 10L // Attribution reviewed and approved
    @JvmSynthetic
    internal const val QFE_DEFAULT_OFFSET = 0L // Attribution reviewed and approved
    @JvmSynthetic
    internal const val QFE_CHILDREN = "children" // Attribution reviewed and approved
    @JvmSynthetic
    internal const val QFE_EXPANSION_ZOOM = "expansion-zoom" // Attribution reviewed and approved

    @JvmSynthetic
    internal operator fun invoke(
      nativeMap: NativeMapImpl,
      nativeObserver: NativeObserver,
      pixelRatio: Float,
      mapName: String,
      mapboxThread: MapboxThread,
      threadChecker: MapThreadChecker,
    ) = MapboxMap(nativeMap, nativeObserver, pixelRatio, mapName, mapboxThread, threadChecker)

    /**
     * Lets tests substitute [styleObserver] instead of the real one [MapboxMap] would otherwise
     * build internally, so they can control which [Style] instance flows through the listeners
     * passed to [StyleObserver.setLoadStyleListener].
     */
    @VisibleForTesting(otherwise = PRIVATE)
    @JvmSynthetic
    internal operator fun invoke(
      nativeMap: NativeMapImpl,
      nativeObserver: NativeObserver,
      pixelRatio: Float,
      mapName: String,
      mapboxThread: MapboxThread,
      threadChecker: MapThreadChecker,
      styleObserver: StyleObserver,
    ) = MapboxMap(nativeMap, nativeObserver, pixelRatio, mapName, mapboxThread, threadChecker, styleObserver)

    /**
     * Calculates the bounding box for a list of points.
     *
     * @return the bounding box as a list of two points or the original [points] if the size is less than or equal to 2.
     */
    private fun calculateBoundingBox(points: List<Point>): List<Point> {
      if (points.size <= 2) {
        return points
      }
      var minLongitude = Double.POSITIVE_INFINITY
      var minLatitude = Double.POSITIVE_INFINITY
      var maxLongitude = Double.NEGATIVE_INFINITY
      var maxLatitude = Double.NEGATIVE_INFINITY

      for (point in points) {
        val longitude = point.longitude()
        val latitude = point.latitude()

        if (minLongitude > longitude) {
          minLongitude = longitude
        }
        if (minLatitude > latitude) {
          minLatitude = latitude
        }
        if (maxLongitude < longitude) {
          maxLongitude = longitude
        }
        if (maxLatitude < latitude) {
          maxLatitude = latitude
        }
      }
      return listOf(
        Point.fromLngLat(minLongitude, minLatitude),
        Point.fromLngLat(maxLongitude, maxLatitude)
      )
    }
  }
}