package com.mapbox.maps.plugin.gestures

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.InputDevice
import android.view.MotionEvent
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import androidx.annotation.VisibleForTesting.Companion.PRIVATE
import androidx.core.animation.doOnEnd
import androidx.core.animation.doOnStart
import androidx.interpolator.view.animation.LinearOutSlowInInterpolator
import com.mapbox.android.gestures.AndroidGesturesManager
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.android.gestures.MultiFingerTapGestureDetector
import com.mapbox.android.gestures.RotateGestureDetector
import com.mapbox.android.gestures.ShoveGestureDetector
import com.mapbox.android.gestures.StandardScaleGestureDetector
import com.mapbox.common.Cancelable
import com.mapbox.common.runOrDispatch
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.ClickInteraction
import com.mapbox.maps.DragInteraction
import com.mapbox.maps.LongClickInteraction
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.PlatformEventInfo
import com.mapbox.maps.PlatformEventType
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.StylePropertyValueKind
import com.mapbox.maps.logE
import com.mapbox.maps.logI
import com.mapbox.maps.logW
import com.mapbox.maps.plugin.InvalidPluginConfigurationException
import com.mapbox.maps.plugin.MapStyleObserverPlugin
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_CAMERA_PLUGIN_ID
import com.mapbox.maps.plugin.animation.CameraAnimationsPlugin
import com.mapbox.maps.plugin.animation.CameraAnimatorOptions
import com.mapbox.maps.plugin.animation.CameraAnimatorOptions.Companion.cameraAnimatorOptions
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.mapbox.maps.plugin.animation.MapAnimationOptions.Companion.mapAnimationOptions
import com.mapbox.maps.plugin.animation.MapAnimationOwnerRegistry
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import com.mapbox.maps.plugin.delegates.MapInteractionDelegate
import com.mapbox.maps.plugin.delegates.MapPluginProviderDelegate
import com.mapbox.maps.plugin.delegates.MapProjectionDelegate
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import com.mapbox.maps.plugin.delegates.MapTransformDelegate
import com.mapbox.maps.plugin.gestures.generated.GesturesAttributeParser
import com.mapbox.maps.plugin.gestures.generated.GesturesSettings
import com.mapbox.maps.plugin.gestures.generated.GesturesSettingsBase
import com.mapbox.maps.util.CoreGesturesHandler
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign

/**
 * Manages gesture events on a `MapView` or `MapSurface`.
 *
 * Touch events arrive on the main thread for `MapView` and on the caller's thread for
 * `MapSurface`. They are handed to the Mapbox thread, inline when they already arrive on it.
 * The gesture detectors and all the state below are only used on the Mapbox thread.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class GesturesPluginImpl : GesturesPlugin, GesturesSettingsBase, MapStyleObserverPlugin {

  private val context: Context
  private var pixelRatio: Float = 1f

  private lateinit var gesturesManager: AndroidGesturesManager
  @VisibleForTesting(otherwise = PRIVATE)
  internal lateinit var moveGestureListener: MoveGestureListener
  private lateinit var gestureState: GestureState
  private var style: MapboxStyleManager? = null
  private var styleRequest: Cancelable? = null
  @VisibleForTesting(otherwise = PRIVATE)
  internal val interactionsCancelableSet = mutableSetOf<Cancelable>()
  @VisibleForTesting(otherwise = PRIVATE)
  internal var isCleanedUp = false
    private set

  private lateinit var mapTransformDelegate: MapTransformDelegate
  private lateinit var mapCameraManagerDelegate: MapCameraManagerDelegate
  private lateinit var mapProjectionDelegate: MapProjectionDelegate
  private lateinit var mapPluginProviderDelegate: MapPluginProviderDelegate
  @OptIn(MapboxExperimental::class)
  @VisibleForTesting(otherwise = PRIVATE)
  internal lateinit var mapInteractionDelegate: MapInteractionDelegate
  @OptIn(MapboxExperimental::class)
  private lateinit var mapThreadDelegate: MapThreadDelegate
  private lateinit var cameraAnimationsPlugin: CameraAnimationsPlugin

  private val protectedCameraAnimatorOwners = CopyOnWriteArraySet<String>()

  // Listeners
  private val onMapClickListeners = CopyOnWriteArraySet<OnMapClickListener>()
  private val onMapLongClickListeners = CopyOnWriteArraySet<OnMapLongClickListener>()
  private val onFlingListeners = CopyOnWriteArraySet<OnFlingListener>()
  private val onMoveListeners = CopyOnWriteArraySet<OnMoveListener>()
  private val onRotateListeners = CopyOnWriteArraySet<OnRotateListener>()
  private val onScaleListeners = CopyOnWriteArraySet<OnScaleListener>()
  private val onShoveListeners = CopyOnWriteArraySet<OnShoveListener>()

  // FocalPoint
  private var doubleTapFocalPoint = ScreenCoordinate(0.0, 0.0)
  private var centerScreen = doubleTapFocalPoint
  private var cameraCenterScreenCoordinate = doubleTapFocalPoint
  private var sizeChanged = true
  private var cameraPaddingChanged = false

  // Scale
  private var minimumGestureSpeed: Float = 0f
  private var minimumAngledGestureSpeed: Float = 0f
  private var minimumVelocity: Float = 0f
  private var scaleVelocityRatioThreshold: Double = 0.0
  private var quickZoom: Boolean = false
  private var spanSinceLast: Float = 0.0f
  private var screenHeight: Double = 0.0
  private var startZoom: Double = 0.0
  private var scaleCachedAnchor: ScreenCoordinate? = null
  private var pinchScaleOccurredInSession: Boolean = false

  // Rotate
  private var minimumScaleSpanWhenRotating: Float = 0f
  private var angularVelocityMultiplier: Float = 0f
  private var minimumAngularVelocity: Float = 0f
  private var rotateVelocityRatioThreshold: Double = 0.0
  private var defaultSpanSinceStartThreshold: Float = 0f
  private var rotateCachedAnchor: ScreenCoordinate? = null

  // Animators
  private var scaleAnimators: Array<ValueAnimator>? = null
  private var rotateAnimators: Array<ValueAnimator>? = null
  private val scheduledAnimators = ArrayList<ValueAnimator>()
  private var gesturesInterpolator = LinearOutSlowInInterpolator()

  private lateinit var coreGesturesHandler: CoreGesturesHandler
  private lateinit var overScrollerFlingAnimator: OverScrollerFlingAnimator

  /**
   * Cancels scheduled velocity animations if user doesn't lift fingers within [SCHEDULED_ANIMATION_TIMEOUT].
   * Runs on the Mapbox thread, where the animations are scheduled.
   */
  private lateinit var animationsTimeoutHandler: Handler

  /**
   * Set while the detectors ignore the rest of a gesture they didn't handle; see [predictHandled].
   */
  private var ignoringRestOfGesture = false
  private var loggedHandledNotPredicted = false
  private var loggedPredictedNotHandled = false
  private var testAnimationsTimeoutHandler: Handler? = null
  internal var doubleTapRegistered: Boolean = false

  override var internalSettings: GesturesSettings

  constructor(
    context: Context,
    pixelRatio: Float
  ) {
    this.context = context
    this.pixelRatio = pixelRatio
    internalSettings = GesturesAttributeParser.parseGesturesSettings(context, null)
  }

  constructor(
    context: Context,
    attributeSet: AttributeSet,
    pixelRatio: Float
  ) {
    this.context = context
    this.pixelRatio = pixelRatio
    internalSettings =
      GesturesAttributeParser.parseGesturesSettings(context, attributeSet)
  }

  @VisibleForTesting
  internal constructor(
    context: Context,
    attributeSet: AttributeSet,
    style: MapboxStyleManager
  ) {
    this.context = context
    this.pixelRatio = 1.0f
    internalSettings =
      GesturesAttributeParser.parseGesturesSettings(context, attributeSet)
    this.style = style
  }

  @VisibleForTesting
  internal constructor(
    context: Context,
    attributeSet: AttributeSet,
    pixelRatio: Float,
    animationsTimeoutHandler: Handler
  ) {
    this.context = context
    this.pixelRatio = pixelRatio
    this.internalSettings =
      GesturesAttributeParser.parseGesturesSettings(context, attributeSet)
    this.testAnimationsTimeoutHandler = animationsTimeoutHandler
  }

  override fun applySettings() {
    // no-ops
  }

  private fun initializeGestureListeners(context: Context, attachDefaultListeners: Boolean) {
    if (attachDefaultListeners) {
      val standardGestureListener = StandardGestureListener(
        context.resources.getDimension(
          com.mapbox.android.gestures.R.dimen.mapbox_defaultScaleSpanSinceStartThreshold
        )
      )
      moveGestureListener = MoveGestureListener()
      minimumGestureSpeed = context.resources.getDimension(R.dimen.mapbox_minimum_scale_speed)
      minimumAngledGestureSpeed =
        context.resources.getDimension(R.dimen.mapbox_minimum_angled_scale_speed)
      minimumVelocity = context.resources.getDimension(R.dimen.mapbox_minimum_scale_velocity)
      scaleVelocityRatioThreshold =
        SCALE_VELOCITY_RATIO_THRESHOLD * context.resources.getDimension(R.dimen.mapbox_density_constant)

      val scaleGestureListener = ScaleGestureListener()
      minimumScaleSpanWhenRotating =
        context.resources.getDimension(R.dimen.mapbox_minimum_scale_span_when_rotating)
      angularVelocityMultiplier =
        context.resources.getDimension(R.dimen.mapbox_angular_velocity_multiplier)
      minimumAngularVelocity =
        context.resources.getDimension(R.dimen.mapbox_minimum_angular_velocity)
      rotateVelocityRatioThreshold =
        ROTATE_VELOCITY_RATIO_THRESHOLD * context.resources.getDimension(R.dimen.mapbox_density_constant)
      defaultSpanSinceStartThreshold = context.resources.getDimension(
        com.mapbox.android.gestures.R.dimen.mapbox_defaultScaleSpanSinceStartThreshold
      )
      val rotateGestureListener = RotateGestureListener()

      val shoveGestureListener = ShoveGestureListener()
      val tapGestureListener = TapGestureListener()

      gesturesManager.setStandardGestureListener(standardGestureListener)
      gesturesManager.setMoveGestureListener(moveGestureListener)
      gesturesManager.setStandardScaleGestureListener(scaleGestureListener)
      gesturesManager.setRotateGestureListener(rotateGestureListener)
      gesturesManager.setShoveGestureListener(shoveGestureListener)
      gesturesManager.setMultiFingerTapGestureListener(tapGestureListener)
      unregisterInteractions()
      registerInteractions()
    }
  }

  @OptIn(MapboxExperimental::class)
  private fun registerInteractions() {
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        ClickInteraction { context ->
          handleClickEvent(context.screenCoordinate)
          return@ClickInteraction true
        }
      )
    )
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        LongClickInteraction {
          handleLongPressEvent(it.screenCoordinate)
          return@LongClickInteraction true
        }
      )
    )
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        DragInteraction(
          onDragBegin = {
            handleMoveStartEvent()
            return@DragInteraction true
          },
          onDrag = { handleMove(it.screenCoordinate) },
          onDragEnd = { handleMoveEnd() }
        )
      )
    )
  }

  private fun unregisterInteractions() {
    interactionsCancelableSet.forEach {
      it.cancel()
    }
    interactionsCancelableSet.clear()
  }

  private fun initializeGesturesManager(
    gesturesManager: AndroidGesturesManager,
    setDefaultMutuallyExclusives: Boolean
  ) {
    if (setDefaultMutuallyExclusives) {
      val shoveScaleSet = HashSet<Int>()
      shoveScaleSet.add(AndroidGesturesManager.GESTURE_TYPE_SHOVE)
      shoveScaleSet.add(AndroidGesturesManager.GESTURE_TYPE_SCALE)

      val shoveRotateSet = HashSet<Int>()
      shoveRotateSet.add(AndroidGesturesManager.GESTURE_TYPE_SHOVE)
      shoveRotateSet.add(AndroidGesturesManager.GESTURE_TYPE_ROTATE)

      val scaleLongPressSet = HashSet<Int>()
      scaleLongPressSet.add(AndroidGesturesManager.GESTURE_TYPE_SCALE)
      scaleLongPressSet.add(AndroidGesturesManager.GESTURE_TYPE_LONG_PRESS)

      gesturesManager.setMutuallyExclusiveGestures(
        shoveScaleSet,
        shoveRotateSet,
        scaleLongPressSet
      )
    }
    gesturesManager.rotateGestureDetector.angleThreshold = ROTATION_ANGLE_THRESHOLD
    gesturesManager.shoveGestureDetector.maxShoveAngle = MAX_SHOVE_ANGLE
    this.gesturesManager = gesturesManager
  }

  /**
   * Called when user touches the screen, all positions are absolute.
   *
   * Called on the thread that delivers touch events. Forwards the event to the gesture detectors
   * on the Mapbox thread: inline when called on it, returning the detectors' result. Otherwise a
   * copy is handled later and the result is [predictHandled], since the detectors haven't seen the
   * event yet.
   *
   * @param motionEvent the MotionEvent
   * @return True if touch event is handled
   */
  @OptIn(MapboxExperimental::class)
  override fun onTouchEvent(motionEvent: MotionEvent?): Boolean {
    if (checkCleanedUp("onTouchEvent")) return false
    // Framework can return null motion events in edge cases mapbox-gl-native#9432
    if (motionEvent == null) {
      return false
    }

    // Check and ignore non touch or left clicks
    if (motionEvent.buttonState != 0 && motionEvent.buttonState != MotionEvent.BUTTON_PRIMARY) {
      return false
    }

    if (isOnMapboxThread()) {
      return handleTouchEvent(motionEvent)
    }
    // The caller recycles the event once this returns. Copies are handled in the order they
    // arrive, so the detectors see each gesture's events in sequence.
    val copy = MotionEvent.obtain(motionEvent)
    val predicted = predictHandled()
    mapThreadDelegate.dispatcher.runOrDispatch {
      try {
        // A handed-over event can be queued while the plugin is cleaned up.
        if (!isCleanedUp) {
          handleHandedOverEvent(copy, predicted)
        }
      } finally {
        copy.recycle()
      }
    }
    return predicted
  }

  /**
   * Handles an event that [onTouchEvent] already reported as [predicted]. When the detectors'
   * result for an ACTION_DOWN differs, keeps their view of the gesture the same as on the main
   * thread.
   */
  private fun handleHandedOverEvent(motionEvent: MotionEvent, predicted: Boolean) {
    val isDown = motionEvent.actionMasked == MotionEvent.ACTION_DOWN
    if (isDown) {
      ignoringRestOfGesture = false
    } else if (ignoringRestOfGesture) {
      return
    }
    val handled = handleTouchEvent(motionEvent)
    if (isDown && handled && !predicted) {
      if (!loggedHandledNotPredicted) {
        loggedHandledNotPredicted = true
        logW(
          TAG,
          "The gesture detectors handled a touch the map had already reported as not handled, " +
            "because the Mapbox thread is not the main thread. It went to other views instead. " +
            "See GesturesPlugin.onTouchEvent."
        )
      }
      cancelGestureGivenAway(motionEvent)
    } else if (isDown && !handled && predicted) {
      if (!loggedPredictedNotHandled) {
        loggedPredictedNotHandled = true
        logW(
          TAG,
          "The gesture detectors didn't handle a touch the map had already reported as handled, " +
            "because the Mapbox thread is not the main thread. Views below the map won't " +
            "receive it. See GesturesPlugin.setGesturesManager."
        )
      }
      // The view system sends the rest of this gesture here, but on the main thread the detectors
      // would only have seen this ACTION_DOWN.
      ignoringRestOfGesture = true
    }
  }

  /**
   * The detectors handled an ACTION_DOWN that [predictHandled] reported as not handled, so the
   * view system gave the gesture to another view and the rest of it won't arrive here. Cancels
   * what the detectors started, as the view system would.
   */
  private fun cancelGestureGivenAway(down: MotionEvent) {
    val cancel = MotionEvent.obtain(down).apply { action = MotionEvent.ACTION_CANCEL }
    try {
      handleTouchEvent(cancel)
    } finally {
      cancel.recycle()
    }
  }

  /**
   * What [onTouchEvent] returns when the event is handed to another thread, before the detectors
   * have seen it. The view system decides who receives the gesture from the ACTION_DOWN result,
   * and the standard detector handles ACTION_DOWN whenever it is enabled, because the default
   * listener's onDown returns true. The detectors answer differently in two setups: with the
   * standard detector disabled, the scale detector still handles the second ACTION_DOWN of a
   * double tap, which starts a quick zoom; and a gestures manager set without the default
   * listeners answers through its own listeners.
   */
  @VisibleForTesting(otherwise = PRIVATE)
  internal fun predictHandled(): Boolean = gesturesManager.standardGestureDetector.isEnabled

  private fun handleTouchEvent(motionEvent: MotionEvent): Boolean {
    if (motionEvent.actionMasked == MotionEvent.ACTION_DOWN) {
      unregisterScheduledAnimators()
      pinchScaleOccurredInSession = false
    }

    val result = gesturesManager.onTouchEvent(motionEvent)

    when (motionEvent.actionMasked) {
      MotionEvent.ACTION_POINTER_DOWN -> doubleTapFinished()

      MotionEvent.ACTION_UP -> {
        doubleTapFinished()
        coreGesturesHandler.notifyCoreTouchEnded()
        if (scheduledAnimators.isNotEmpty()) {
          // Start all awaiting velocity animations
          animationsTimeoutHandler.removeCallbacksAndMessages(null)
          cameraAnimationsPlugin.registerAnimators(*scheduledAnimators.toTypedArray())
          for (animator in scheduledAnimators) {
            animator.start()
          }
          scheduledAnimators.clear()
        }
      }

      MotionEvent.ACTION_CANCEL -> {
        scheduledAnimators.clear()
        coreGesturesHandler.notifyCoreTouchEnded()
        doubleTapFinished()
      }
    }

    return result
  }

  private fun unregisterScheduledAnimators() {
    overScrollerFlingAnimator.forceStop()
    animationsTimeoutHandler.removeCallbacksAndMessages(null)
    scheduledAnimators.clear()
    unregisterScheduledAnimators(scaleAnimators)
    unregisterScheduledAnimators(rotateAnimators)
  }

  private fun unregisterScheduledAnimators(animators: Array<ValueAnimator>?) =
    animators?.let { cameraAnimationsPlugin.unregisterAnimators(*it) }

  /**
   * Schedules a velocity animator to be executed when user lifts fingers.
   *
   * @param animators animator ot be scheduled
   */
  private fun scheduleAnimators(animators: Array<ValueAnimator>?) {
    animators?.forEach {
      scheduledAnimators.add(it)
    }
    animationsTimeoutHandler.removeCallbacksAndMessages(null)
    animationsTimeoutHandler.postDelayed(
      { unregisterScheduledAnimators() },
      SCHEDULED_ANIMATION_TIMEOUT
    )
  }

  /**
   * Called for events that don't fit the other handlers.
   *
   * Examples of such events are mouse scroll events, mouse moves, joystick & trackpad.
   *
   * Called on the main thread. Only mouse scrolls are handled, by zooming on the Mapbox thread.
   * Whether a scroll is handled depends only on the event and the settings, so the result is the
   * same whether it is handled inline or later.
   *
   * @param event The MotionEvent occurred
   * @return True is the event is handled
   */
  @OptIn(MapboxExperimental::class)
  override fun onGenericMotionEvent(event: MotionEvent): Boolean {
    if (checkCleanedUp("onGenericMotionEvent")) return false
    if (!isScrollZoom(event)) {
      // We are not interested in this event
      return false
    }
    if (isOnMapboxThread()) {
      handleScrollZoom(event)
      return true
    }
    // The caller recycles the event once this returns.
    val copy = MotionEvent.obtain(event)
    mapThreadDelegate.dispatcher.runOrDispatch {
      try {
        if (!isCleanedUp) {
          handleScrollZoom(copy)
        }
      } finally {
        copy.recycle()
      }
    }
    return true
  }

  /** A mouse scroll, which zooms the map unless pinch to zoom is disabled. */
  private fun isScrollZoom(event: MotionEvent): Boolean =
    // if (event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) { // this is not available before API 18
    event.source and InputDevice.SOURCE_CLASS_POINTER == InputDevice.SOURCE_CLASS_POINTER &&
      event.actionMasked == MotionEvent.ACTION_SCROLL &&
      internalSettings.pinchToZoomEnabled

  private fun handleScrollZoom(event: MotionEvent) {
    // Cancel any animation
    cameraAnimationsPlugin.cancelAllAnimators(protectedCameraAnimatorOwners.toList())

    // Get the vertical scroll amount, one click = 1
    val scrollDist = event.getAxisValue(MotionEvent.AXIS_VSCROLL)

    // Scale the map by the appropriate power of two factor
    val currentZoom = mapCameraManagerDelegate.cameraState.zoom
    val cachedAnchor = cameraAnimationsPlugin.anchor
    val anchor = event.toScreenCoordinate()
    val zoom =
      cameraAnimationsPlugin.calculateScaleBy(scrollDist.toDouble(), currentZoom)
    cameraAnimationsPlugin.easeTo(
      CameraOptions.Builder().anchor(anchor).zoom(zoom).build(),
      IMMEDIATE_ANIMATION_OPTIONS
    )
    cameraAnimationsPlugin.anchor = cachedAnchor
  }

  @OptIn(MapboxExperimental::class)
  private fun isOnMapboxThread(): Boolean = Looper.myLooper() == mapThreadDelegate.looper

  /**
   * Called when the size of the MapView has changed.
   */
  override fun onSizeChanged(width: Int, height: Int) {
    centerScreen = ScreenCoordinate((width / 2).toDouble(), (height / 2).toDouble())
    sizeChanged = true
  }

  /**
   * Standard gesture listener, receives callbacks for gestures detected by AndroidGesturesManager.
   */
  @VisibleForTesting(otherwise = PRIVATE)
  internal inner class StandardGestureListener internal constructor(private val doubleTapMovementThreshold: Float) :
    StandardGestureListenerShim() {

    /**
     * Called when an on down gesture was detected.
     */
    override fun onDown(motionEvent: MotionEvent?): Boolean {
      return true
    }

    /**
     * Called when an on single tap up gesture was detected.
     */
    override fun onSingleTapUp(motionEvent: MotionEvent?): Boolean {
      return handleSingleTapUpEvent()
    }

    /**
     * Called when an on single tap up confirmed gesture was detected.
     */
    @OptIn(MapboxExperimental::class)
    override fun onSingleTapConfirmed(motionEvent: MotionEvent?): Boolean {
      if (motionEvent == null) {
        return false
      }
      mapInteractionDelegate.dispatch(
        PlatformEventInfo(
          PlatformEventType.CLICK,
          motionEvent.toScreenCoordinate()
        )
      )
      // always propagate false here;
      // InteractionHandlers will define the correct callback order after QRF is run
      return false
    }

    /**
     * Called when an on double tap gesture was detected.
     */
    override fun onDoubleTapEvent(motionEvent: MotionEvent?): Boolean {
      if (motionEvent == null) {
        return false
      }
      return if (handleDoubleTapEvent(motionEvent, doubleTapMovementThreshold)) {
        true
      } else super.onDoubleTapEvent(motionEvent)
    }

    /**
     * Called when an on long press gesture was detected.
     */
    @OptIn(MapboxExperimental::class)
    override fun onLongPress(motionEvent: MotionEvent?) {
      if (motionEvent == null) {
        return
      }
      mapInteractionDelegate.dispatch(
        PlatformEventInfo(
          PlatformEventType.LONG_CLICK,
          motionEvent.toScreenCoordinate()
        )
      )
    }

    /**
     * Called when an on fling gesture was detected.
     */
    override fun onFling(
      e1: MotionEvent?,
      e2: MotionEvent?,
      velocityX: Float,
      velocityY: Float
    ): Boolean {
      if (e1 == null || e2 == null) {
        return false
      }

      return handleFlingEvent(e2, velocityX, velocityY)
    }
  }

  private fun doubleTapFinished() {
    if (doubleTapRegistered) {
      gestureState.restore(GestureState.Type.DoubleTap)
      doubleTapRegistered = false
    }
  }

  /**
   * Move gesture listener, receives callbacks for gestures detected by AndroidGesturesManager.
   */
  @VisibleForTesting(otherwise = PRIVATE)
  internal inner class MoveGestureListener : MoveGestureDetector.SimpleOnMoveGestureListener() {

    lateinit var detector: MoveGestureDetector

    /**
     * Indicates that the move gesture started.
     *
     * @param detector this detector
     *
     * @return true if you want to receive subsequent `onMove(MoveGestureDetector, float, float)` callbacks,
     * false if you want to ignore this gesture.
     */
    @OptIn(MapboxExperimental::class)
    override fun onMoveBegin(detector: MoveGestureDetector): Boolean {
      if (!::detector.isInitialized || this.detector !== detector) {
        this.detector = detector
      }
      if (!internalSettings.scrollEnabled) {
        return false
      }
      mapInteractionDelegate.dispatch(
        PlatformEventInfo(
          PlatformEventType.DRAG_BEGIN,
          ScreenCoordinate(
            detector.focalPoint.x.toDouble(),
            detector.focalPoint.y.toDouble()
          )
        )
      )
      return true
    }

    /**
     * Called when an on move gesture was detected.
     */
    @OptIn(MapboxExperimental::class)
    override fun onMove(
      detector: MoveGestureDetector,
      distanceX: Float,
      distanceY: Float
    ): Boolean {
      // Skip if there is no actual movement
      if (distanceX == 0f && distanceY == 0f) {
        return false
      }
      // Skip 3 or more fingers pan
      if (detector.pointersCount > 2) {
        return false
      }
      // Skip 2-finger scroll if pinchScrollEnabled is disabled.
      if (!internalSettings.pinchScrollEnabled && detector.pointersCount > 1) {
        return false
      }
      // Skip any scroll if shove gesture is already in progress
      // Without this fix scroll interferences with shove and the camera makes unwanted moves
      if (gesturesManager.shoveGestureDetector.isInProgress) {
        return false
      }

      val fromX = detector.focalPoint.x.toDouble()
      val fromY = detector.focalPoint.y.toDouble()

      // Skip invalid focal points with non-finite values
      if (!fromX.isFinite() || !fromY.isFinite()) {
        logE(TAG, "Invalid focal point=${detector.focalPoint} to perform map panning!")
        return false
      }
      // Skip invalid distance with non-finite values
      if (!distanceX.isFinite() || !distanceY.isFinite()) {
        logE(TAG, "Invalid distanceX=$distanceX or distanceY=$distanceY to perform map panning!")
        return false
      }
      // Skip if focal point is above horizon
      if (isPointAboveHorizon(ScreenCoordinate(fromX, fromY))) {
        return false
      }
      val resolvedDistanceX =
        if (internalSettings.isScrollHorizontallyLimited()) 0.0 else (distanceX.toDouble())
      val resolvedDistanceY =
        if (internalSettings.isScrollVerticallyLimited()) 0.0 else (distanceY.toDouble())

      val toX = fromX - resolvedDistanceX
      val toY = fromY - resolvedDistanceY
      // Dispatch to perform actual camera movement in `onDrag` interaction callback
      mapInteractionDelegate.dispatch(
        PlatformEventInfo(
          PlatformEventType.DRAG,
          ScreenCoordinate(toX, toY)
        )
      )
      return false
    }

    /**
     * Called when an on move end gesture was detected.
     */
    @OptIn(MapboxExperimental::class)
    override fun onMoveEnd(detector: MoveGestureDetector, velocityX: Float, velocityY: Float) {
      mapInteractionDelegate.dispatch(
        PlatformEventInfo(
          PlatformEventType.DRAG_END,
          ScreenCoordinate(
            detector.focalPoint.x.toDouble(),
            detector.focalPoint.y.toDouble()
          )
        )
      )
    }
  }

  /**
   * Scale gesture listener, receives callbacks for gestures detected by AndroidGesturesManager.
   */
  private inner class ScaleGestureListener :
    StandardScaleGestureDetector.SimpleStandardOnScaleGestureListener() {

    /**
     * Called when an on scale begin gesture was detected.
     */
    override fun onScaleBegin(detector: StandardScaleGestureDetector): Boolean {
      return handleScaleBegin(detector)
    }

    /**
     * Called when an on scale gesture was detected.
     */
    override fun onScale(detector: StandardScaleGestureDetector): Boolean {
      return handleScale(detector)
    }

    /**
     * Called when an on scale end gesture was detected.
     */
    override fun onScaleEnd(
      detector: StandardScaleGestureDetector,
      velocityX: Float,
      velocityY: Float
    ) {
      handleScaleEnd(detector, velocityX, velocityY)
    }
  }

  private fun getScaleFocalPoint(detector: StandardScaleGestureDetector): ScreenCoordinate {
    internalSettings.focalPoint?.let {
      // around user provided focal point
      return it
    }

    return if (quickZoom) {
      // around center
      doubleTapFocalPoint
    } else {
      // around gesture
      val pointF = detector.focalPoint
      ScreenCoordinate(pointF.x.toDouble(), pointF.y.toDouble())
    }
  }

  private fun calculateScale(velocityXY: Double, isScalingOut: Boolean): Double {
    var zoomAddition = velocityXY * MAX_ABSOLUTE_SCALE_VELOCITY_CHANGE * 1e-4
    zoomAddition = clamp(zoomAddition, 0.0, MAX_ABSOLUTE_SCALE_VELOCITY_CHANGE)
    if (isScalingOut) {
      zoomAddition = -zoomAddition
    }
    return zoomAddition
  }

  internal fun handleScaleEnd(
    detector: StandardScaleGestureDetector,
    velocityX: Float,
    velocityY: Float
  ) {
    gestureState.restore(if (quickZoom) GestureState.Type.ScaleQuickZoom else GestureState.Type.Scale)

    notifyOnScaleEndListeners(detector)

    val velocityXY = abs(velocityX) + abs(velocityY)
    if (!internalSettings.pinchToZoomDecelerationEnabled || velocityXY < minimumVelocity || spanSinceLast / velocityXY < scaleVelocityRatioThreshold
    ) {
      return
    }

    val zoomAddition = calculateScale(velocityXY.toDouble(), detector.isScalingOut)
    val currentZoom = mapCameraManagerDelegate.cameraState.zoom
    val focalPoint = getScaleFocalPoint(detector)
    // (log(x + 1 / e^2) + 2) * 150, x=0 to 2.5 (MapboxConstants#MAX_ABSOLUTE_SCALE_VELOCITY_CHANGE)
    val animationTime = (
      (
        ln(
          abs(zoomAddition) + 1 / Math.E.pow(2.0)
        ) + 2
        ) * SCALE_VELOCITY_ANIMATION_DURATION_MULTIPLIER
      ).toLong()
    val animators =
      createScaleAnimators(currentZoom, zoomAddition, focalPoint, animationTime)
    scaleAnimators = animators
    scheduleAnimators(animators)
  }

  internal fun handleScale(detector: StandardScaleGestureDetector): Boolean {
    val focalPoint = getScaleFocalPoint(detector)
    scaleCachedAnchor = cameraAnimationsPlugin.anchor
    coreGesturesHandler.notifyCoreGestureStarted()
    if (quickZoom) {
      val pixelDeltaChange = abs(detector.currentEvent.y - doubleTapFocalPoint.y)
      val zoomedOut = detector.currentEvent.y < doubleTapFocalPoint.y

      // normalize the pixel delta change, ranging from 0 to screen height, to a constant zoom change range
      val normalizedDeltaChange = 0.0.normalize(
        pixelDeltaChange,
        0.0,
        screenHeight,
        QUICK_ZOOM_MAX_ZOOM_CHANGE
      )

      // calculate target zoom and adjust for a multiplier
      var targetZoom =
        if (zoomedOut) startZoom - normalizedDeltaChange else startZoom + normalizedDeltaChange
      targetZoom *= internalSettings.zoomAnimationAmount.toDouble()
      cameraAnimationsPlugin.easeTo(
        CameraOptions.Builder()
          .zoom(targetZoom)
          .anchor(focalPoint)
          .build(),
        IMMEDIATE_ANIMATION_OPTIONS
      )
    } else {
      val zoomBy = calculateZoomBy(detector)
      if (internalSettings.simultaneousRotateAndPinchToZoomEnabled) {
        val zoomAnimator = cameraAnimationsPlugin.createZoomAnimator(
          cameraAnimatorOptions(mapCameraManagerDelegate.cameraState.zoom + zoomBy) {
            startValue(mapCameraManagerDelegate.cameraState.zoom)
            owner(MapAnimationOwnerRegistry.GESTURES)
          }
        ) {
          duration = 0
        }
        val anchorAnimator = cameraAnimationsPlugin.createAnchorAnimator(
          options = cameraAnimatorOptions(focalPoint) {
            owner(MapAnimationOwnerRegistry.GESTURES)
          },
        ) {
          duration = 0
        }
        cameraAnimationsPlugin.playAnimatorsTogether(
          anchorAnimator,
          zoomAnimator
        )
      } else {
        cameraAnimationsPlugin.easeTo(
          CameraOptions.Builder()
            .zoom(mapCameraManagerDelegate.cameraState.zoom + zoomBy)
            .anchor(focalPoint)
            .build(),
          IMMEDIATE_ANIMATION_OPTIONS
        )
      }
    }
    // All the camera animations above have duration 0. We can call onScaleAnimationEnd immediately.
    onScaleAnimationEnd(detector)
    return true
  }

  private fun onScaleAnimationEnd(detector: StandardScaleGestureDetector) {
    cameraAnimationsPlugin.anchor = scaleCachedAnchor
    notifyOnScaleListeners(detector)
    spanSinceLast = abs(detector.currentSpan - detector.previousSpan)
  }

  internal fun handleScaleBegin(detector: StandardScaleGestureDetector): Boolean {
    quickZoom = detector.pointersCount == 1
    if (quickZoom) {
      if (!internalSettings.quickZoomEnabled) {
        return false
      }
      // re-try disabling the move detector in case double tap has been interrupted before quickzoom started
      gestureState.saveAndDisable(GestureState.Type.ScaleQuickZoom)
    } else {
      if (!internalSettings.pinchToZoomEnabled) {
        return false
      }
      if (detector.previousSpan > 0) {
        val currSpan = detector.currentSpan
        val prevSpan = detector.previousSpan
        val currTime = detector.currentEvent.eventTime.toDouble()
        val prevTime = detector.previousEvent.eventTime.toDouble()
        if (currTime == prevTime) {
          return false
        }
        val speed = abs(currSpan - prevSpan) / (currTime - prevTime)
        if (speed < minimumGestureSpeed) {
          // do not scale if the minimal gesture speed is not met
          return false
        } else if (!gesturesManager.rotateGestureDetector.isInProgress) {
          val rotationDeltaSinceLast = gesturesManager.rotateGestureDetector.deltaSinceLast
          if (abs(rotationDeltaSinceLast) > 0.4 && speed < minimumAngledGestureSpeed) {
            // do not scale in case we're preferring to start rotation
            return false
          }
          if (!internalSettings.simultaneousRotateAndPinchToZoomEnabled) {
            gestureState.saveAndDisable(GestureState.Type.Scale)
          }
        }
      } else {
        return false
      }
      pinchScaleOccurredInSession = true
    }

    screenHeight = context.resources.displayMetrics.heightPixels.toDouble()
    startZoom = mapCameraManagerDelegate.cameraState.zoom

    cancelTransitionsIfRequired()

    notifyOnScaleBeginListeners(detector)

    spanSinceLast = abs(detector.currentSpan - detector.previousSpan)

    return true
  }

  /**
   * Rotate gesture listener, receives callbacks for gestures detected by AndroidGesturesManager.
   */
  private inner class RotateGestureListener :
    RotateGestureDetector.SimpleOnRotateGestureListener() {

    /**
     * Called when an on rotate begin gesture was detected.
     */
    override fun onRotateBegin(detector: RotateGestureDetector): Boolean {
      return handleRotateBegin(detector)
    }

    /**
     * Called when an on rotate gesture was detected.
     */
    override fun onRotate(
      detector: RotateGestureDetector,
      rotationDegreesSinceLast: Float,
      rotationDegreesSinceFirst: Float
    ): Boolean {
      return handleRotate(detector, rotationDegreesSinceLast)
    }

    /**
     * Called when an on rotate endw gesture was detected.
     */
    override fun onRotateEnd(
      detector: RotateGestureDetector,
      velocityX: Float,
      velocityY: Float,
      angularVelocity: Float
    ) {
      handleRotateEnd(detector, velocityX, velocityY, angularVelocity)
    }
  }

  private fun getRotateFocalPoint(detector: RotateGestureDetector): ScreenCoordinate {
    internalSettings.focalPoint?.let {
      // User provided focal point
      return it
    }

    // around gesture
    val pointF = detector.focalPoint
    return ScreenCoordinate(pointF.x.toDouble(), pointF.y.toDouble())
  }

  private fun createRotateAnimators(
    angularVelocity: Float,
    animationTime: Long,
    animationFocalPoint: ScreenCoordinate
  ): Array<ValueAnimator> {

    val rotateInterpolator = gesturesInterpolator

    // Calculate steps count of interpolation, rely on display update rate = 16ms
    val interpolatorSteps = animationTime.div(16) + 1
    var bearingDistance = angularVelocity
    for (step in 1..interpolatorSteps) {
      val fraction = step.toFloat() / interpolatorSteps
      val fractionInterpolated = rotateInterpolator.getInterpolation(fraction)
      val stepVelocity = angularVelocity * (1 - fractionInterpolated)
      bearingDistance += stepVelocity
    }

    val bearingCurrent = mapCameraManagerDelegate.cameraState.bearing
    val bearingTarget = bearingCurrent + bearingDistance

    val bearingAnimator = cameraAnimationsPlugin.createBearingAnimator(
      options = cameraAnimatorOptions(bearingTarget) {
        owner(MapAnimationOwnerRegistry.GESTURES)
        startValue(bearingCurrent)
      },
    ) {
      interpolator = rotateInterpolator
      duration = animationTime
    }

    bearingAnimator.addListener(coreGesturesHandler.coreGestureAnimatorHandler)

    val screenCoordinate = ScreenCoordinate(animationFocalPoint.x, animationFocalPoint.y)
    val anchorAnimator = cameraAnimationsPlugin.createAnchorAnimator(
      options = cameraAnimatorOptions(screenCoordinate) {
        owner(MapAnimationOwnerRegistry.GESTURES)
        startValue(screenCoordinate)
      },
    ) {
      interpolator = rotateInterpolator
      duration = animationTime
    }

    anchorAnimator.doOnEnd { cameraAnimationsPlugin.anchor = rotateCachedAnchor }

    return arrayOf(bearingAnimator, anchorAnimator)
  }

  internal fun handleRotateEnd(
    detector: RotateGestureDetector,
    velocityX: Float,
    velocityY: Float,
    angularVelocityEvent: Float
  ) {
    var angularVelocity = angularVelocityEvent
    if (internalSettings.increasePinchToZoomThresholdWhenRotating) {
      // resetting default scale threshold values
      gesturesManager.standardScaleGestureDetector.spanSinceStartThreshold =
        defaultSpanSinceStartThreshold
    }

    notifyOnRotateEndListeners(detector)

    angularVelocity *= angularVelocityMultiplier
    angularVelocity = clamp(
      angularVelocity,
      -MAXIMUM_ANGULAR_VELOCITY,
      MAXIMUM_ANGULAR_VELOCITY
    )

    val velocityXY = abs(velocityX) + abs(velocityY)
    val delta = abs(detector.deltaSinceLast)
    val ratio = (delta / velocityXY).toDouble()

    if (!internalSettings.rotateDecelerationEnabled || abs(angularVelocity) < minimumAngularVelocity || gesturesManager.standardScaleGestureDetector.isInProgress && ratio < rotateVelocityRatioThreshold) {
      // notifying listeners that camera is idle only if there is no follow-up animation
      return
    }

    val animationTime = (
      (
        ln(
          abs(angularVelocity) + 1 / Math.E.pow(2.0)
        ) + 2
        ) * SCALE_VELOCITY_ANIMATION_DURATION_MULTIPLIER
      ).toLong()

    val focalPoint = getRotateFocalPoint(detector)
    rotateAnimators = createRotateAnimators(angularVelocity, animationTime, focalPoint)
    scheduleAnimators(rotateAnimators)
  }

  internal fun handleRotate(
    detector: RotateGestureDetector,
    rotationDegreesSinceLast: Float
  ): Boolean {
    // Calculate map bearing value
    val currentBearing = mapCameraManagerDelegate.cameraState.bearing
    rotateCachedAnchor = cameraAnimationsPlugin.anchor
    val bearing = currentBearing + rotationDegreesSinceLast
    val focalPoint = getRotateFocalPoint(detector)
    coreGesturesHandler.notifyCoreGestureStarted()
    // Rotate the map
    if (internalSettings.simultaneousRotateAndPinchToZoomEnabled) {
      val bearingAnimator =
        cameraAnimationsPlugin.createBearingAnimator(
          cameraAnimatorOptions(bearing) {
            owner(MapAnimationOwnerRegistry.GESTURES)
          }
        ) {
          duration = 0
        }
      val anchorAnimator = cameraAnimationsPlugin.createAnchorAnimator(
        options = cameraAnimatorOptions(focalPoint) {
          owner(MapAnimationOwnerRegistry.GESTURES)
        },
      ) {
        duration = 0
      }
      cameraAnimationsPlugin.playAnimatorsTogether(
        anchorAnimator,
        bearingAnimator
      )
    } else {
      cameraAnimationsPlugin.easeTo(
        CameraOptions.Builder()
          .anchor(focalPoint)
          .bearing(bearing)
          .build(),
        IMMEDIATE_ANIMATION_OPTIONS
      )
    }
    // All the camera animations above have duration 0. We can call onRotateAnimationEnd immediately.
    onRotateAnimationEnd(detector)
    return true
  }

  private fun onRotateAnimationEnd(detector: RotateGestureDetector) {
    cameraAnimationsPlugin.anchor = rotateCachedAnchor
    notifyOnRotateListeners(detector)
  }

  internal fun handleRotateBegin(detector: RotateGestureDetector): Boolean {
    if (!internalSettings.rotateEnabled) {
      return false
    }

    val deltaSinceLast = abs(detector.deltaSinceLast)
    val currTime = detector.currentEvent.eventTime.toDouble()
    val prevTime = detector.previousEvent.eventTime.toDouble()
    if (currTime == prevTime) {
      return false
    }
    val speed = deltaSinceLast / (currTime - prevTime)
    val deltaSinceStart = abs(detector.deltaSinceStart)

    // adjust the responsiveness of a rotation gesture - the higher the speed, the bigger the threshold
    if (
      speed < 0.04 ||
      speed > 0.07 && deltaSinceStart < 5 ||
      speed > 0.15 && deltaSinceStart < 7 ||
      speed > 0.5 && deltaSinceStart < 15 ||
      // There's a threshold to avoid unnecessary rotation on scale
      gesturesManager.standardScaleGestureDetector.isInProgress && deltaSinceStart < 16
    ) {
      return false
    }

    if (internalSettings.increasePinchToZoomThresholdWhenRotating) {
      // when rotation starts, interrupting scale and increasing the threshold
      // to make rotation without scaling easier
      gesturesManager.standardScaleGestureDetector.spanSinceStartThreshold =
        minimumScaleSpanWhenRotating
      gesturesManager.standardScaleGestureDetector.interrupt()
    }

    cancelTransitionsIfRequired()

    notifyOnRotateBeginListeners(detector)

    return true
  }

  /**
   * Shove gesture listener, receives callbacks for gestures detected by AndroidGesturesManager.
   */
  private inner class ShoveGestureListener : ShoveGestureDetector.SimpleOnShoveGestureListener() {
    /**
     * Called when an on shove begin gesture was detected.
     */
    override fun onShoveBegin(detector: ShoveGestureDetector): Boolean {
      return handleShoveBegin(detector)
    }

    /**
     * Called when an on shove gesture was detected.
     */
    override fun onShove(
      detector: ShoveGestureDetector,
      deltaPixelsSinceLast: Float,
      deltaPixelsSinceStart: Float
    ): Boolean {
      return handleShove(detector, deltaPixelsSinceLast)
    }

    /**
     * Called when an on shove end gesture was detected.
     */
    override fun onShoveEnd(detector: ShoveGestureDetector, velocityX: Float, velocityY: Float) {
      handleShoveEnd(detector)
    }
  }

  internal fun handleShoveBegin(detector: ShoveGestureDetector): Boolean {
    if (!internalSettings.pitchEnabled) {
      return false
    }

    cancelTransitionsIfRequired()

    gestureState.saveAndDisable(GestureState.Type.Shove)

    notifyOnShoveBeginListeners(detector)

    return true
  }

  internal fun handleShove(
    detector: ShoveGestureDetector,
    deltaPixelsSinceLast: Float
  ): Boolean {
    // Core applies the pitch limits; with a fixed view point the axis pitch is allowed outside [0, 85].
    val pitch = mapCameraManagerDelegate.cameraState.pitch -
      SHOVE_PIXEL_CHANGE_FACTOR * deltaPixelsSinceLast
    if (cameraPaddingChanged || sizeChanged) {
      cameraCenterScreenCoordinate =
        mapCameraManagerDelegate.pixelForCoordinate(mapCameraManagerDelegate.cameraState.center)
      cameraPaddingChanged = false
      sizeChanged = false
    }
    coreGesturesHandler.notifyCoreGestureStarted()
    cameraAnimationsPlugin.easeTo(
      CameraOptions.Builder().anchor(cameraCenterScreenCoordinate).pitch(pitch).build(),
      IMMEDIATE_ANIMATION_OPTIONS
    )
    notifyOnShoveListeners(detector)
    return true
  }

  internal fun handleShoveEnd(
    detector: ShoveGestureDetector
  ) {
    gestureState.restore(GestureState.Type.Shove)
    notifyOnShoveEndListeners(detector)
  }

  private inner class TapGestureListener :
    MultiFingerTapGestureDetector.OnMultiFingerTapGestureListener {
    override fun onMultiFingerTap(
      detector: MultiFingerTapGestureDetector,
      pointersCount: Int
    ): Boolean {
      if (!internalSettings.doubleTouchToZoomOutEnabled || pointersCount != 2) {
        return false
      }
      if (pinchScaleOccurredInSession) {
        logI(TAG, "Skipping doubleTouchToZoomOut: pinch scale occurred in the same touch session.")
        return false
      }

      cameraAnimationsPlugin.cancelAllAnimators(protectedCameraAnimatorOwners.toList())

      val zoomFocalPoint: ScreenCoordinate
      // Single finger double tap
      internalSettings.focalPoint?.let {
        // zoom in on user focal point
        zoomFocalPoint = it
        animateZoomOut(zoomFocalPoint, false)
        return true
      }

      // Zoom in on gesture
      val pointF = detector.focalPoint
      zoomFocalPoint = ScreenCoordinate(pointF.x.toDouble(), pointF.y.toDouble())
      animateZoomOut(zoomFocalPoint, false)
      return true
    }
  }

  private fun createScaleAnimators(
    currentZoom: Double,
    zoomAddition: Double,
    animationFocalPoint: ScreenCoordinate,
    animationTime: Long
  ): Array<ValueAnimator> {

    val scaleInterpolator = gesturesInterpolator
    val zoomAnimator = cameraAnimationsPlugin.createZoomAnimator(
      options = cameraAnimatorOptions(currentZoom + zoomAddition) {
        owner(MapAnimationOwnerRegistry.GESTURES)
        startValue(currentZoom)
      }
    ) {
      interpolator = scaleInterpolator
      duration = animationTime
    }

    zoomAnimator.doOnStart {
      // notify scale gesture started when zoom animation (first registered) starts.
      notifyOnScaleListeners(gesturesManager.standardScaleGestureDetector)
    }

    zoomAnimator.addListener(coreGesturesHandler.coreGestureAnimatorHandler)

    val anchorAnimator = cameraAnimationsPlugin.createAnchorAnimator(
      options = cameraAnimatorOptions(animationFocalPoint) {
        owner(MapAnimationOwnerRegistry.GESTURES)
        startValue(animationFocalPoint)
      },
    ) {
      interpolator = scaleInterpolator
      duration = animationTime
    }

    anchorAnimator.doOnEnd {
      // notify scale gesture ended when anchor animation (last registered) finished.
      notifyOnScaleEndListeners(gesturesManager.standardScaleGestureDetector)
      cameraAnimationsPlugin.anchor = scaleCachedAnchor
    }

    return arrayOf(zoomAnimator, anchorAnimator)
  }

  /**
   * Zoom in by 1.
   *
   * @param zoomFocalPoint focal point of zoom animation
   * @param runImmediately if true, animation will be started right away, otherwise it will wait until
   * [MotionEvent.ACTION_UP] is registered.
   */
  private fun animateZoomIn(
    zoomFocalPoint: ScreenCoordinate,
    @Suppress("SameParameterValue") runImmediately: Boolean
  ) {
    handleZoomAnimation(true, zoomFocalPoint, runImmediately)
  }

  /**
   * Zoom out by 1.
   *
   * @param zoomFocalPoint focal point of zoom animation
   * @param runImmediately if true, animation will be started right away, otherwise it will wait until
   * [MotionEvent.ACTION_UP] is registered.
   */
  internal fun animateZoomOut(zoomFocalPoint: ScreenCoordinate, runImmediately: Boolean) {
    handleZoomAnimation(false, zoomFocalPoint, runImmediately)
  }

  /**
   * handle zoom animation and notify scale gesture events.
   * @param zoomIn true for zoom-in, false for zoom-out
   * @param zoomFocalPoint focal point of zoom animation
   * @param runImmediately if true, animation will be started right away, otherwise it will wait until
   * [MotionEvent.ACTION_UP] is registered.
   */
  internal fun handleZoomAnimation(
    zoomIn: Boolean,
    zoomFocalPoint: ScreenCoordinate,
    runImmediately: Boolean
  ) {
    // canceling here as well, because when using a button it will not be canceled automatically by onDown()
    unregisterScheduledAnimators(scaleAnimators)
    // notify scale gesture is starting.
    notifyOnScaleBeginListeners(gesturesManager.standardScaleGestureDetector)
    val currentZoom = mapCameraManagerDelegate.cameraState.zoom
    val animators = createScaleAnimators(
      currentZoom,
      (if (zoomIn) 1 else -1).toDouble(),
      zoomFocalPoint,
      ANIMATION_DURATION.toLong()
    )
    scaleAnimators = animators
    if (runImmediately) {
      animators.forEach {
        it.start()
      }
    } else {
      scheduleAnimators(animators)
    }
  }

  private fun cancelTransitionsIfRequired() {
    // we need to cancel core transitions only if there is no started gesture yet
    if (noGesturesInProgress()) {
      cameraAnimationsPlugin.cancelAllAnimators(protectedCameraAnimatorOwners.toList())
      overScrollerFlingAnimator.forceStop()
    }
  }

  private fun noGesturesInProgress(): Boolean {
    return (
      (!internalSettings.scrollEnabled || !gesturesManager.moveGestureDetector.isInProgress) &&
        ((!internalSettings.pinchToZoomEnabled && !internalSettings.doubleTouchToZoomOutEnabled && !internalSettings.doubleTapToZoomInEnabled) || !gesturesManager.standardScaleGestureDetector.isInProgress)
      ) &&
      (!internalSettings.rotateEnabled || !gesturesManager.rotateGestureDetector.isInProgress) &&
      (!internalSettings.pitchEnabled || !gesturesManager.shoveGestureDetector.isInProgress)
  }

  internal fun handleLongPressEvent(screenCoordinate: ScreenCoordinate) {
    if (!onMapLongClickListeners.isEmpty()) {
      val clickedPoint = mapCameraManagerDelegate.coordinateForPixel(screenCoordinate)
      for (listener in onMapLongClickListeners) {
        if (listener.onMapLongClick(clickedPoint)) {
          return
        }
      }
    }
  }

  internal fun handleClickEvent(screenCoordinate: ScreenCoordinate): Boolean {
    if (!onMapClickListeners.isEmpty()) {
      val clickedPoint = mapCameraManagerDelegate.coordinateForPixel(screenCoordinate)
      for (listener in onMapClickListeners) {
        if (listener.onMapClick(clickedPoint)) {
          return true
        }
      }
    }
    return false
  }

  internal fun handleDoubleTapEvent(
    motionEvent: MotionEvent,
    doubleTapMovementThreshold: Float
  ): Boolean {
    val action = motionEvent.actionMasked
    if (action == MotionEvent.ACTION_DOWN) {
      doubleTapFocalPoint = motionEvent.toScreenCoordinate()
      // disable the move detector in preparation for the quickzoom,
      // so that we don't move the map's center slightly before the quickzoom is started (see #14227)
      gestureState.saveAndDisable(GestureState.Type.DoubleTap)
      doubleTapRegistered = true
    }

    if (motionEvent.actionMasked == MotionEvent.ACTION_UP) {
      val diffX = abs(motionEvent.x - doubleTapFocalPoint.x)
      val diffY = abs(motionEvent.y - doubleTapFocalPoint.y)
      if (diffX > doubleTapMovementThreshold || diffY > doubleTapMovementThreshold) {
        // Ignore double-tap event because we've started the quick-zoom. See #14013.
        return false
      }

      if (!internalSettings.doubleTapToZoomInEnabled) {
        return false
      }

      internalSettings.focalPoint?.let {
        // User provided focal point
        doubleTapFocalPoint = it
      }

      animateZoomIn(doubleTapFocalPoint, false)
      return true
    }
    return false
  }

  @OptIn(MapboxExperimental::class)
  internal fun handleFlingEvent(
    e2: MotionEvent,
    velocityX: Float,
    velocityY: Float
  ): Boolean {
    if (!internalSettings.scrollEnabled) {
      // don't allow a fling if scroll is disabled
      return false
    }

    val e2ScreenCoordinate = e2.toScreenCoordinate()
    if (isPointAboveHorizon(e2ScreenCoordinate)) {
      return false
    }

    notifyOnFlingListeners()

    if (!internalSettings.scrollDecelerationEnabled) {
      return false
    }

    val screenDensity = pixelRatio

    // calculate velocity vector for xy dimensions, independent from screen size
    val velocityXY =
      hypot((velocityX / screenDensity).toDouble(), (velocityY / screenDensity).toDouble())
    if (velocityXY < VELOCITY_THRESHOLD_IGNORE_FLING) {
      // ignore short flings, these can occur when other gestures just have finished executing
      return false
    }

    return if (useNativeFlingDeceleration) {
      handleOverScrollerFling(velocityX, velocityY, e2ScreenCoordinate)
    } else {
      handleLegacyFling(velocityX, velocityY, velocityXY)
    }
  }

  @OptIn(MapboxExperimental::class)
  private fun handleLegacyFling(
    velocityX: Float,
    velocityY: Float,
    velocityXY: Double
  ): Boolean {
    val screenDensity = pixelRatio
    // The axis pitch can lie outside [0, 85] with a fixed view point.
    val pitch = mapCameraManagerDelegate.cameraState.pitch.coerceIn(MINIMUM_PITCH, MAXIMUM_PITCH)

    // We limit the amount of fling displacement based on the camera pitch value.
    val pitchFactorAdditionalComponent = when {
      pitch < NORMAL_MAX_PITCH -> {
        pitch / 10.0
      }

      pitch in NORMAL_MAX_PITCH..MAXIMUM_PITCH -> {
        val a = ln(NORMAL_MAX_PITCH / 10.0)
        val b = ln(MAX_FLING_PITCH_FACTOR)
        // exp(a) = pitch / 10.0
        // exp(b) = pitch
        exp((b - a) * (pitch - NORMAL_MAX_PITCH) / (MAXIMUM_PITCH - NORMAL_MAX_PITCH) + a)
      }

      else -> 0.0
    }
    val pitchFactor =
      FLING_LIMITING_FACTOR + pitchFactorAdditionalComponent / screenDensity.toDouble()

    val offsetX =
      if (internalSettings.isScrollHorizontallyLimited()) 0.0 else velocityX.toDouble() / pitchFactor
    val offsetY =
      if (internalSettings.isScrollVerticallyLimited()) 0.0 else velocityY.toDouble() / pitchFactor

    cameraAnimationsPlugin.cancelAllAnimators(protectedCameraAnimatorOwners.toList())

    // calculate animation time based on displacement
    // velocityXY ranges from VELOCITY_THRESHOLD_IGNORE_FLING to ~5000
    // limit animation time to Android SDK default animation time
    val animationTime = (velocityXY / pitchFactor).toLong()

    // Start the fling from a simulated touch point at the bottom of the display to reduce the
    // fling speed at high pitch level. On the globe use the screen center instead: the bottom of
    // the screen may miss the globe at low zoom, distorting the latitude-based pan speed scaling.
    val simulateTouchPoint = if (isGlobeProjection()) {
      centerScreen
    } else {
      ScreenCoordinate(centerScreen.x, centerScreen.y * 2.0)
    }
    val flingTarget = clampFlingPanLongitude(
      mapCameraManagerDelegate.cameraForDrag(
        simulateTouchPoint,
        ScreenCoordinate(simulateTouchPoint.x + offsetX, simulateTouchPoint.y + offsetY)
      )
    )
    cameraAnimationsPlugin.easeTo(
      flingTarget,
      mapAnimationOptions {
        owner(MapAnimationOwnerRegistry.GESTURES)
        duration(animationTime)
        interpolator(gesturesInterpolator)
      },
      animatorListener = coreGesturesHandler.coreGestureAnimatorHandler
    )
    return true
  }

  /**
   * The fling easeTo animates the camera center along the shortest longitude path, so a pan of
   * 180 degrees or more (possible at low zoom) would wrap around the antimeridian and animate
   * opposite to the swipe. Clamp the delta below half the world to keep the momentum direction.
   */
  private fun clampFlingPanLongitude(target: CameraOptions): CameraOptions {
    val targetCenter = target.center ?: return target
    // cameraForDrag returns an unwrapped center longitude relative to the current camera state,
    // so the raw difference reflects the true pan direction and distance.
    val currentLongitude = mapCameraManagerDelegate.cameraState.center.longitude()
    val longitudeDelta = targetCenter.longitude() - currentLongitude
    if (abs(longitudeDelta) < MAX_FLING_PAN_LONGITUDE) {
      return target
    }
    return target.toBuilder()
      .center(
        Point.fromLngLat(
          currentLongitude + MAX_FLING_PAN_LONGITUDE * sign(longitudeDelta),
          targetCenter.latitude()
        )
      )
      .build()
  }

  private fun handleOverScrollerFling(
    velocityX: Float,
    velocityY: Float,
    focalPoint: ScreenCoordinate
  ): Boolean {
    cameraAnimationsPlugin.cancelAllAnimators(protectedCameraAnimatorOwners.toList())

    overScrollerFlingAnimator.apply {
      limitHorizontal = internalSettings.isScrollHorizontallyLimited()
      limitVertical = internalSettings.isScrollVerticallyLimited()
      fling(velocityX.toInt(), velocityY.toInt(), focalPoint)
    }
    return true
  }

  internal fun handleMoveStartEvent() {
    cancelTransitionsIfRequired()
    notifyOnMoveBeginListeners(moveGestureListener.detector)
  }

  private fun isGlobeProjection(): Boolean {
    // as we don't depend on style extension - working with raw values here
    val projection = style?.getStyleProjectionProperty("name") ?: return false
    if (projection.kind == StylePropertyValueKind.UNDEFINED) {
      // no projection defined in the style, the map defaults to mercator
      return false
    }
    return (projection.value.contents as String).uppercase() == "GLOBE"
  }

  @VisibleForTesting(otherwise = PRIVATE)
  internal fun isPointAboveHorizon(
    pixel: ScreenCoordinate
  ): Boolean {
    // as we don't depend on style extension - working with raw values here
    style?.getStyleProjectionProperty("name").apply {
      if (this == null) {
        return false
      }
      val currentProjection = if (kind == StylePropertyValueKind.UNDEFINED) {
        "MERCATOR"
      } else {
        (value.contents as String).uppercase()
      }
      if (currentProjection != "MERCATOR") {
        return false
      }
    }
    // Prevent drag start in area around horizon to avoid sharp map movements
    val topMapMargin = 0.04 * mapTransformDelegate.getSize().height
    val reprojectErrorMargin = min(10.0, topMapMargin / 2)

    // sanitize input x to be non NaN
    var pointX = pixel.x
    if (pointX.isNaN()) {
      logE(TAG, "isPointAboveHorizon: screen coordinate x is NaN.")
      pointX = 0.0
    }

    // sanitize input y to be non NaN
    var pointY = pixel.y
    if (pointY.isNaN()) {
      logE(TAG, "isPointAboveHorizon: screen coordinate y is NaN.")
      pointY = 0.0
    }

    val point = ScreenCoordinate(pointX, pointY - topMapMargin)
    val coordinate = mapCameraManagerDelegate.coordinateForPixel(point)
    val roundtripPoint = mapCameraManagerDelegate.pixelForCoordinate(coordinate)
    return (roundtripPoint.y >= point.y + reprojectErrorMargin)
  }

  @VisibleForTesting(otherwise = PRIVATE)
  internal fun calculateZoomBy(standardScaleGestureDetector: StandardScaleGestureDetector) =
    ln(standardScaleGestureDetector.scaleFactor.toDouble()) /
      ln(PI / 2) *
      ZOOM_RATE.toDouble() *
      internalSettings.zoomAnimationAmount.toDouble()

  internal fun handleMove(targetScreenCoordinate: ScreenCoordinate) {
    val detector = moveGestureListener.detector
    // return early if any user-registered OnMoveListener returns `true`
    if (notifyOnMoveListeners(detector)) {
      return
    }
    val focalPoint = detector.focalPoint
    val fromX = focalPoint.x.toDouble()
    val fromY = focalPoint.y.toDouble()
    coreGesturesHandler.notifyCoreGestureStarted()
    val cameraOptions = mapCameraManagerDelegate.cameraForDrag(
      ScreenCoordinate(fromX, fromY),
      targetScreenCoordinate
    )
    cameraAnimationsPlugin.easeTo(
      cameraOptions,
      IMMEDIATE_ANIMATION_OPTIONS
    )
  }

  internal fun handleMoveEnd() {
    notifyOnMoveEndListeners(moveGestureListener.detector)
  }

  internal fun handleSingleTapUpEvent(): Boolean {
    cameraAnimationsPlugin.cancelAllAnimators(protectedCameraAnimatorOwners.toList())
    return true
  }

  private fun notifyOnFlingListeners() {
    for (listener in onFlingListeners) {
      listener.onFling()
    }
  }

  private fun notifyOnMoveBeginListeners(detector: MoveGestureDetector) {
    for (listener in onMoveListeners) {
      listener.onMoveBegin(detector)
    }
  }

  private fun notifyOnMoveListeners(detector: MoveGestureDetector): Boolean {
    for (listener in onMoveListeners) {
      if (listener.onMove(detector)) {
        return true
      }
    }
    return false
  }

  private fun notifyOnMoveEndListeners(detector: MoveGestureDetector) {
    for (listener in onMoveListeners) {
      listener.onMoveEnd(detector)
    }
  }

  private fun notifyOnRotateBeginListeners(detector: RotateGestureDetector) {
    for (listener in onRotateListeners) {
      listener.onRotateBegin(detector)
    }
  }

  private fun notifyOnRotateListeners(detector: RotateGestureDetector) {
    for (listener in onRotateListeners) {
      listener.onRotate(detector)
    }
  }

  private fun notifyOnRotateEndListeners(detector: RotateGestureDetector) {
    for (listener in onRotateListeners) {
      listener.onRotateEnd(detector)
    }
  }

  private fun notifyOnScaleBeginListeners(detector: StandardScaleGestureDetector) {
    for (listener in onScaleListeners) {
      listener.onScaleBegin(detector)
    }
  }

  private fun notifyOnScaleListeners(detector: StandardScaleGestureDetector) {
    for (listener in onScaleListeners) {
      listener.onScale(detector)
    }
  }

  private fun notifyOnScaleEndListeners(detector: StandardScaleGestureDetector) {
    for (listener in onScaleListeners) {
      listener.onScaleEnd(detector)
    }
  }

  private fun notifyOnShoveBeginListeners(detector: ShoveGestureDetector) {
    for (listener in onShoveListeners) {
      listener.onShoveBegin(detector)
    }
  }

  private fun notifyOnShoveListeners(detector: ShoveGestureDetector) {
    for (listener in onShoveListeners) {
      listener.onShove(detector)
    }
  }

  private fun notifyOnShoveEndListeners(detector: ShoveGestureDetector) {
    for (listener in onShoveListeners) {
      listener.onShoveEnd(detector)
    }
  }

  /**
   * Add a callback that is invoked when the map is clicked.
   */
  override fun addOnMapClickListener(onMapClickListener: OnMapClickListener) {
    if (checkCleanedUp("addOnMapClickListener")) return
    onMapClickListeners.add(onMapClickListener)
  }

  /**
   * Remove a callback that is invoked when the map is clicked.
   */
  override fun removeOnMapClickListener(onMapClickListener: OnMapClickListener) {
    onMapClickListeners.remove(onMapClickListener)
  }

  /**
   * Add a callback that is invoked when the map is long clicked.
   */
  override fun addOnMapLongClickListener(onMapLongClickListener: OnMapLongClickListener) {
    if (checkCleanedUp("addOnMapLongClickListener")) return
    onMapLongClickListeners.add(onMapLongClickListener)
  }

  /**
   * Remove a callback that is invoked when the map is long clicked.
   */
  override fun removeOnMapLongClickListener(onMapLongClickListener: OnMapLongClickListener) {
    onMapLongClickListeners.remove(onMapLongClickListener)
  }

  /**
   * Add a callback that is invoked when the map is has received a fling gesture.
   */
  override fun addOnFlingListener(onFlingListener: OnFlingListener) {
    if (checkCleanedUp("addOnFlingListener")) return
    onFlingListeners.add(onFlingListener)
  }

  /**
   * Remove a callback that is invoked when the map is has received a fling gesture.
   */
  override fun removeOnFlingListener(onFlingListener: OnFlingListener) {
    onFlingListeners.remove(onFlingListener)
  }

  /**
   * Add a callback that is invoked when the map is moved.
   */
  override fun addOnMoveListener(onMoveListener: OnMoveListener) {
    if (checkCleanedUp("addOnMoveListener")) return
    onMoveListeners.add(onMoveListener)
  }

  /**
   * Remove a callback that is invoked when the map is moved.
   */
  override fun removeOnMoveListener(listener: OnMoveListener) {
    onMoveListeners.remove(listener)
  }

  /**
   * Add a callback that is invoked when the map is rotated.
   */
  override fun addOnRotateListener(onRotateListener: OnRotateListener) {
    if (checkCleanedUp("addOnRotateListener")) return
    onRotateListeners.add(onRotateListener)
  }

  /**
   * Remove a callback that is invoked when the map is rotated.
   */
  override fun removeOnRotateListener(listener: OnRotateListener) {
    onRotateListeners.remove(listener)
  }

  /**
   * Add a callback that is invoked when the map is scaled.
   */
  override fun addOnScaleListener(onScaleListener: OnScaleListener) {
    if (checkCleanedUp("addOnScaleListener")) return
    onScaleListeners.add(onScaleListener)
  }

  /**
   * Remove a callback that is invoked when the map is scaled.
   */
  override fun removeOnScaleListener(listener: OnScaleListener) {
    onScaleListeners.remove(listener)
  }

  /**
   * Add a callback that is invoked when the map is shoved.
   */
  override fun addOnShoveListener(onShoveListener: OnShoveListener) {
    if (checkCleanedUp("addOnShoveListener")) return
    onShoveListeners.add(onShoveListener)
  }

  /**
   * Remove a callback that is invoked when the map is shoved.
   */
  override fun removeOnShoveListener(listener: OnShoveListener) {
    onShoveListeners.remove(listener)
  }

  /**
   * Add animator owner (see [CameraAnimatorOptions.owner] or [MapAnimationOptions.owner]
   * which animation will not be canceled with when gesture animation is about to start.
   * When specified, you are responsible for listening to gesture interactions and canceling the specified owners' animations to avoid competing with gestures.
   */
  override fun addProtectedAnimationOwner(owner: String) {
    if (checkCleanedUp("addProtectedAnimationOwner")) return
    protectedCameraAnimatorOwners.add(owner)
  }

  /**
   * Remove animator owner (see [CameraAnimatorOptions.owner] or [MapAnimationOptions.owner])
   * which animation will not be canceled with when gesture animation is about to start.
   * When specified, you are responsible for listening to gesture interactions and canceling the specified owners' animations to avoid competing with gestures.
   */
  override fun removeProtectedAnimationOwner(owner: String) {
    protectedCameraAnimatorOwners.remove(owner)
  }

  /**
   * Get the current configured AndroidGesturesManager.
   */
  override fun getGesturesManager(): AndroidGesturesManager {
    return gesturesManager
  }

  /**
   * Set the AndroidGesturesManager instance.
   */
  override fun setGesturesManager(
    internalGesturesManager: AndroidGesturesManager,
    attachDefaultListeners: Boolean,
    setDefaultMutuallyExclusives: Boolean
  ) {
    if (checkCleanedUp("setGesturesManager")) return
    initializeGesturesManager(
      internalGesturesManager,
      setDefaultMutuallyExclusives
    )
    initializeGestureListeners(context, attachDefaultListeners)
  }

  private fun clamp(value: Double, min: Double, max: Double): Double {
    return min.coerceAtLeast(max.coerceAtMost(value))
  }

  @Suppress("SameParameterValue")
  private fun clamp(value: Float, min: Float, max: Float): Float {
    return min.coerceAtLeast(max.coerceAtMost(value))
  }

  private fun Double.normalize(
    x: Double,
    dataLow: Double,
    dataHigh: Double,
    normalizedHigh: Double
  ): Double {
    return (x - dataLow) / (dataHigh - dataLow) * (normalizedHigh - this) + this
  }

  /**
   * Called when the map is destroyed. Should be used to cleanup plugin resources for that map.
   */
  override fun cleanup() {
    isCleanedUp = true
    styleRequest?.cancel()
    styleRequest = null
    style = null
    unregisterInteractions()
    protectedCameraAnimatorOwners.clear()
    animationsTimeoutHandler.removeCallbacksAndMessages(null)
  }

  /**
   * Bind the Gestures plugin with current context. This will enable the map
   * to use the Gesture plugin.
   *
   * @param context The Context
   * @param attrs The attribution set of the MapView.
   * @param pixelRatio The pixel density of the screen.
   */
  override fun bind(context: Context, attrs: AttributeSet?, pixelRatio: Float) {
    // The detectors' tap and long press timers run on the thread that creates them.
    if (!isOnMapboxThread()) {
      logW(TAG, "Gestures manager created off the Mapbox thread, so its tap and long press timers run on this thread.")
    }
    val gesturesManager = AndroidGesturesManager(context)
    bind(context, gesturesManager, attrs, pixelRatio)
  }

  // For internal testing.
  internal fun bind(
    context: Context,
    gesturesManager: AndroidGesturesManager,
    attrs: AttributeSet?,
    pixelRatio: Float
  ) {
    this.gesturesManager = gesturesManager
    this.gestureState = GestureState(gesturesManager)
    this.pixelRatio = pixelRatio
    internalSettings = GesturesAttributeParser.parseGesturesSettings(context, attrs)
  }

  /**
   * Provides all map delegate instances.
   */
  // MapDelegateProvider is @RestrictTo(LIBRARY): plugin-gestures is a first-party Mapbox
  // module consuming it as intended, but lint can't see across the library boundary.
  @SuppressLint("RestrictedApi")
  @OptIn(MapboxExperimental::class)
  override fun onDelegateProvider(delegateProvider: MapDelegateProvider) {
    if (checkCleanedUp("onDelegateProvider")) return
    styleRequest?.cancel()
    styleRequest = delegateProvider.whenStyleReady {
      this.style = it
    }
    this.mapTransformDelegate = delegateProvider.mapTransformDelegate
    this.mapCameraManagerDelegate = delegateProvider.mapCameraManagerDelegate
    this.mapProjectionDelegate = delegateProvider.mapProjectionDelegate
    this.mapInteractionDelegate = delegateProvider.mapInteractionDelegate
    this.mapThreadDelegate = delegateProvider.mapThreadDelegate
    animationsTimeoutHandler = testAnimationsTimeoutHandler ?: Handler(mapThreadDelegate.looper)
    this.mapPluginProviderDelegate = delegateProvider.mapPluginProviderDelegate
    this.cameraAnimationsPlugin = delegateProvider.mapPluginProviderDelegate.getPlugin(
      MAPBOX_CAMERA_PLUGIN_ID
    ) ?: throw InvalidPluginConfigurationException(
      "Can't look up an instance of plugin, " +
        "is it available on the class path and loaded through the map?"
    )
    this.cameraAnimationsPlugin.addCameraPaddingChangeListener {
      cameraPaddingChanged = true
    }
    coreGesturesHandler = CoreGesturesHandler(mapTransformDelegate, mapCameraManagerDelegate, mapThreadDelegate)
    overScrollerFlingAnimator = OverScrollerFlingAnimator(context, mapCameraManagerDelegate, maxFpsProvider = delegateProvider::maximumFps).apply {
      val animatorHandler = coreGesturesHandler.coreGestureAnimatorHandler
      onAnimationStart = { animatorHandler.onAnimationStart(noOpAnimator) }
      onAnimationEnd = { animatorHandler.onAnimationEnd(noOpAnimator) }
    }
  }

  /**
   * Called when new style is loaded.
   */
  override fun onStyleChanged(style: MapboxStyleManager) {
    if (checkCleanedUp("onStyleChanged")) return
    this.style = style
  }

  /**
   * Called when the plugin is first added to the map.
   */
  override fun initialize() {
    if (checkCleanedUp("initialize")) return
    initializeGesturesManager(gesturesManager, true)
    initializeGestureListeners(context, true)
  }

  private fun checkCleanedUp(caller: String): Boolean {
    if (isCleanedUp) {
      logE(
        TAG,
        "$caller called after cleanup, ignoring. " +
          "Ensure map interactions are performed before MapView.onDestroy()."
      )
    }
    return isCleanedUp
  }

  private companion object {
    private const val TAG = "Gestures"

    // immediate options (duration = 0) are handled by Mapbox animation plugin instantly
    private val IMMEDIATE_ANIMATION_OPTIONS = mapAnimationOptions {
      duration(0)
      owner(MapAnimationOwnerRegistry.GESTURES)
    }
    private val noOpAnimator = ValueAnimator()
    const val ROTATION_ANGLE_THRESHOLD = 3.0f
    const val MAX_SHOVE_ANGLE = 45.0f

    // Below 180 degrees so that the shortest-path center animation cannot wrap around
    // the antimeridian and reverse the fling direction.
    const val MAX_FLING_PAN_LONGITUDE = 179.0
  }
}

/**
 * Convert a motion event to ScreenCoordinate.
 */
private fun MotionEvent.toScreenCoordinate() = ScreenCoordinate(x.toDouble(), y.toDouble())