package com.mapbox.maps.plugin.animation

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ValueAnimator
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import androidx.annotation.VisibleForTesting.Companion.PRIVATE
import com.mapbox.common.Cancelable
import com.mapbox.common.MapboxTracing
import com.mapbox.common.runOrDispatch
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.CameraPositionPoint
import com.mapbox.maps.CameraState
import com.mapbox.maps.CameraViewPointFollowsPositionPoint
import com.mapbox.maps.CameraViewPointState
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MAPS_SDK_TRACE_PREFIX
import com.mapbox.maps.MapThreadChecker
import com.mapbox.maps.MapboxCameraAnimationException
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.logE
import com.mapbox.maps.logI
import com.mapbox.maps.logW
import com.mapbox.maps.plugin.MapCameraPlugin
import com.mapbox.maps.plugin.animation.animator.CameraAnchorAnimator
import com.mapbox.maps.plugin.animation.animator.CameraAnimator
import com.mapbox.maps.plugin.animation.animator.CameraBearingAnimator
import com.mapbox.maps.plugin.animation.animator.CameraCenterAnimator
import com.mapbox.maps.plugin.animation.animator.CameraPaddingAnimator
import com.mapbox.maps.plugin.animation.animator.CameraPitchAnimator
import com.mapbox.maps.plugin.animation.animator.CameraViewPointAnimator
import com.mapbox.maps.plugin.animation.animator.CameraZoomAnimator
import com.mapbox.maps.plugin.animation.animator.isSameAs
import com.mapbox.maps.plugin.delegates.MapCameraManagerDelegate
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import com.mapbox.maps.plugin.delegates.MapProjectionDelegate
import com.mapbox.maps.plugin.delegates.MapThreadDelegate
import com.mapbox.maps.plugin.delegates.MapTransformDelegate
import com.mapbox.maps.threading.AnimationThreadController.isOnBackgroundAnimationThread
import com.mapbox.maps.threading.AnimationThreadController.jumpToAnimatorThreadIfNeeded
import com.mapbox.maps.threading.AnimationThreadController.usingBackgroundThread
import com.mapbox.maps.util.isEmpty
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.properties.Delegates

/**
 * [CameraAnimationsPluginImpl] is designed to rule all the animations happening to the map driven by changing [CameraOptions].
 * It is responsible for:
 *   - Storing all the [ValueAnimator]'s that could be run. Only specific camera animators could be used in this plugin.
 *   - Controlling animation execution - only one [ValueAnimator] of certain type could be run at a time.
 *     If some another animation with same [CameraAnimator.type] is about to start previous one will be cancelled.
 *   - Giving possibility to listen to [CameraOptions] values changes during animations via listeners.
 *   - If several animations of different [CameraAnimator.type] are running simultaneously map camera
 *     will be updated only on oldest animation update (the oldest is the one that was started first).
 *     That actually means that animation start order matters. High-level animations [flyTo] and [easeTo]
 *     will always trigger camera center animator first.
 *
 * [CameraAnimationsPluginImpl] is NOT thread-safe. Use it on the Mapbox thread, see [CameraAnimationsPlugin].
 */
@OptIn(MapboxExperimental::class)
@RestrictTo(RestrictTo.Scope.LIBRARY)
internal class CameraAnimationsPluginImpl : CameraAnimationsPlugin, MapCameraPlugin {
  @VisibleForTesting(otherwise = PRIVATE)
  internal val animators = hashSetOf<CameraAnimator<*>>()
  private val runningAnimatorsQueue = LinkedHashSet<ValueAnimator>()

  /**
   * Using single [AnimatorSet] for high-level API functions like easeTo, flyTo etc
   * Only one high-level animator set could be active in a moment of time.
   * Consists of set owner + animator set itself.
   */
  private var highLevelAnimatorSet: HighLevelAnimatorSet? = null

  private val centerListeners = CopyOnWriteArraySet<CameraAnimatorChangeListener<Point>>()
  private val zoomListeners = CopyOnWriteArraySet<CameraAnimatorChangeListener<Double>>()
  private val paddingListeners = CopyOnWriteArraySet<CameraAnimatorChangeListener<EdgeInsets>>()
  private val anchorListeners =
    CopyOnWriteArraySet<CameraAnimatorNullableChangeListener<ScreenCoordinate?>>()
  private val bearingListeners = CopyOnWriteArraySet<CameraAnimatorChangeListener<Double>>()
  private val pitchListeners = CopyOnWriteArraySet<CameraAnimatorChangeListener<Double>>()
  private val verticalFovListeners = CopyOnWriteArraySet<CameraAnimatorChangeListener<Double>>()

  private val lifecycleListeners = CopyOnWriteArraySet<CameraAnimationsLifecycleListener>()

  /**
   * Animation fraction at which the camera animation hints will be calculated.
   * Note: at least 1.0F should be present and entries should be in ascending order.
   */
  private val cameraAnimationHintFractions = listOf(0.25F, 0.5F, 0.75F, 1.0F)

  /**
   * If debug mode is enabled extra logs will be written about animation lifecycle and
   * some other events that may be useful for debugging.
   */
  override var debugMode: Boolean = false

  private var center by Delegates.observable<Point?>(null) { _, old, new ->
    new?.let {
      if (old != it) {
        centerListeners.forEach { listener -> listener.onChanged(it) }
      }
    }
  }

  private var zoom by Delegates.observable<Double?>(null) { _, old, new ->
    new?.let {
      if (old != it) {
        zoomListeners.forEach { listener -> listener.onChanged(it) }
      }
    }
  }

  private var padding by Delegates.observable<EdgeInsets?>(null) { _, old, new ->
    new?.let {
      if (old != it) {
        paddingListeners.forEach { listener -> listener.onChanged(it) }
      }
    }
  }

  /**
   * Map camera anchor value.
   * Default value is NULL meaning center of given map view.
   * Left-top corner is represented as [ScreenCoordinate] (0.0, 0.0).
   *
   * If [anchor] is set to some specific value (set directly or by some running anchor animation)
   * it will be used as anchor for all upcoming animations even if they do not animate anchor directly.
   *
   * **Note**: If anchor animator is started and no start value is specified explicitly
   * and [anchor] = NULL - then start value will be set to ScreenCoordinate(0.0, 0.0) automatically
   * and it will be start point for interpolation.
   */
  override var anchor by Delegates.observable<ScreenCoordinate?>(null) { _, old, new ->
    if (old != new) {
      anchorListeners.forEach { listener -> listener.onChanged(new) }
    }
  }

  private var bearing by Delegates.observable<Double?>(null) { _, old, new ->
    new?.let {
      if (old != it) {
        bearingListeners.forEach { listener -> listener.onChanged(it) }
      }
    }
  }

  private var pitch by Delegates.observable<Double?>(null) { _, old, new ->
    new?.let {
      if (old != it) {
        pitchListeners.forEach { listener -> listener.onChanged(it) }
      }
    }
  }

  private var verticalFov by Delegates.observable<Double?>(null) { _, old, new ->
    new?.let {
      if (old != it) {
        verticalFovListeners.forEach { listener -> listener.onChanged(it) }
      }
    }
  }

  private var positionPoint: CameraPositionPoint? = null

  private var viewPoint: CameraViewPointState? = null

  // Last view point this plugin applied, to tell whether the camera's view point was changed by someone else since.
  private var lastWrittenViewPoint: CameraViewPointState? = null

  private var cameraOptionsBuilder = CameraOptions.Builder()

  private lateinit var mapDelegateProvider: MapDelegateProvider
  /**
   * Asserts that control-API entry points (registerAnimators, unregisterAnimators,
   * cancelAllAnimators, the high-level animation builders) are actually called from this map
   * instance's own Mapbox Thread, as callers are required to. These entry points don't hop
   * themselves, except from the background animation thread (see [onMapboxThread]), so this
   * catches a caller that forgot to.
   */
  private lateinit var animatorMapThreadChecker: MapThreadChecker
  private lateinit var mapCameraManagerDelegate: MapCameraManagerDelegate
  private lateinit var mapTransformDelegate: MapTransformDelegate
  private lateinit var mapProjectionDelegate: MapProjectionDelegate

  @OptIn(MapboxExperimental::class)
  private lateinit var mapThreadDelegate: MapThreadDelegate
  private val getCurrentCameraState = {
    mapCameraManagerDelegate.cameraState
  }

  /**
   * Factory to provide animators for the default animations like easeTo, scaleBy, moveBy, rotateBy, pitchBy
   */
  lateinit var cameraAnimationsFactory: CameraAnimatorsFactory

  private enum class AnimationFinishStatus {
    CANCELED,
    ENDED
  }

  /**
   * Provides all map delegate instances.
   */
  override fun onDelegateProvider(delegateProvider: MapDelegateProvider) {
    mapDelegateProvider = delegateProvider
    animatorMapThreadChecker = MapThreadChecker(delegateProvider.mapThreadDelegate.looper)
    mapCameraManagerDelegate = mapDelegateProvider.mapCameraManagerDelegate
    mapTransformDelegate = mapDelegateProvider.mapTransformDelegate
    mapProjectionDelegate = mapDelegateProvider.mapProjectionDelegate
    cameraAnimationsFactory = CameraAnimatorsFactory(mapDelegateProvider)
    mapThreadDelegate = mapDelegateProvider.mapThreadDelegate
  }

  /**
   * Runs [block] on the Mapbox Thread for the entry points that change the registered animators.
   * Callers must be on the Mapbox Thread, which [animatorMapThreadChecker] asserts. The one
   * exception is the background animation thread: animator listeners fire there when it's in use,
   * and can register, unregister or cancel animators. Those calls are posted to the Mapbox Thread.
   */
  private inline fun onMapboxThread(crossinline block: () -> Unit) {
    if (isOnBackgroundAnimationThread()) {
      mapThreadDelegate.dispatcher.runOrDispatch { block() }
    } else {
      animatorMapThreadChecker.throwIfNotMainThread()
      block()
    }
  }

  /**
   * Called whenever camera position changes.
   *
   * @param center camera center
   * @param zoom zoom
   * @param pitch pitch in degrees
   * @param bearing bearing in degrees
   * @param padding padding
   */
  @Suppress("OVERRIDE_DEPRECATION")
  override fun onCameraMove(
    center: Point,
    zoom: Double,
    pitch: Double,
    bearing: Double,
    padding: EdgeInsets
  ) {
    // NOP
  }

  /**
   * Called whenever camera position changes.
   *
   * @param cameraState camera state containing position information.
   */
  override fun onCameraMove(cameraState: CameraState) {
    this.bearing = cameraState.bearing
    this.center = cameraState.center
    this.padding = cameraState.padding
    this.pitch = cameraState.pitch
    this.zoom = cameraState.zoom
    this.verticalFov = cameraState.verticalFov
    this.positionPoint = cameraState.positionPoint
    this.viewPoint = cameraState.viewPoint
  }

  /**
   * Called when the map is destroyed. Should be used to cleanup plugin resources for that map.
   * Cancel all running animations and cleanup all resources (registered animations, listeners).
   */
  override fun cleanup() {
    unregisterAnimators(*animators.toTypedArray())
    cancelAnimatorSet()
    centerListeners.clear()
    zoomListeners.clear()
    bearingListeners.clear()
    pitchListeners.clear()
    anchorListeners.clear()
    paddingListeners.clear()
    verticalFovListeners.clear()
    lifecycleListeners.clear()
    animators.clear()
  }

  /*
   * CameraOptions that are already applied should be skipped.
   */
  private fun skipMapJump(cameraOptions: CameraOptions): Boolean {
    if (cameraOptions.isEmpty) {
      return true
    }
    if (cameraOptions.anchor != null) {
      return false
    }
    cameraOptions.pitch?.let { userPitch ->
      // use-case when pitch >= 60 and terrain enabled might result in some optimizations
      // in gl-native and different result camera state - we check just for the pitch as
      // checking for terrain enabled requires having the style object and more complex code
      if (userPitch >= 60.0 || userPitch != pitch) return false
    }
    if (cameraOptions.zoom != null && cameraOptions.zoom != zoom) {
      return false
    }
    if (cameraOptions.bearing != null && cameraOptions.bearing != bearing) {
      return false
    }
    if (cameraOptions.center != null && cameraOptions.center != center) {
      return false
    }
    if (cameraOptions.padding != null && cameraOptions.padding != padding) {
      return false
    }
    if (cameraOptions.verticalFov != null && cameraOptions.verticalFov != verticalFov) {
      return false
    }
    if (cameraOptions.positionPoint != null && cameraOptions.positionPoint != positionPoint) {
      return false
    }
    cameraOptions.viewPoint?.let { userViewPoint ->
      if (!userViewPoint.isSameAs(viewPoint)) return false
    }
    return true
  }

  @VisibleForTesting(otherwise = PRIVATE)
  internal fun performMapJump(cameraOptions: CameraOptions) {
    if (skipMapJump(cameraOptions)) {
      if (debugMode) {
        logI(
          TAG,
          "Setting $cameraOptions to core was skipped due to optimization."
        )
      }
      return
    }
    cameraOptions.viewPoint?.let { lastWrittenViewPoint = it }
    // move native map to new position
    try {
      // setCamera triggers OnCameraMove that updates camera options and notifies listeners
      mapCameraManagerDelegate.setCamera(cameraOptions)
    } catch (e: Exception) {
      logE(
        TAG,
        "Exception while setting camera options : ${e.message} CameraOptions = $cameraOptions"
      )
    }
  }

  private fun registerInternalListener(animator: CameraAnimator<*>) {
    jumpToAnimatorThreadIfNeeded {
      val internalListener = object : Animator.AnimatorListener {

        override fun onAnimationStart(animation: Animator) {
          // Hack needed to register update listener earlier for 0 duration animators
          // when using background thread. Due to series of rescheduling in this case and
          // taking into account that Android will trigger `onAnimationEnd` in the same callchain -
          // update logic will simply get skipped resulting in no map movement.
          if (usingBackgroundThread && animation.duration == 0L) {
            registerInternalUpdateListener(animation as CameraAnimator<*>)
          }
          // With usingBackgroundThread this fires on the background animation thread, so it's
          // posted to the Mapbox thread. Otherwise the animator was started on the Mapbox thread
          // and this runs inline.
          mapThreadDelegate.dispatcher.runOrDispatch {
            onAnimationStartInternal(animation)
          }
        }

        private fun onAnimationStartInternal(animation: Animator) {
          (animation as? CameraAnimator<*>)?.let { startingAnimator ->
            // check for a specific use-case when canceling an animation with start delay that
            // has not yet started - in that case onAnimationStart logic must be skipped
            if (startingAnimator.canceled) {
              return
            }
            startingAnimator.updateObjectValues(getCurrentCameraState)
            if (startingAnimator.skipped) {
              // animation was skipped - camera values are already applied
              return
            }
            lifecycleListeners.forEach {
              it.onAnimatorStarting(startingAnimator.type, startingAnimator, startingAnimator.owner)
            }
            mapTransformDelegate.setUserAnimationInProgress(true)
            // check if such animation is not running already
            // if it is - then cancel it
            // Safely iterate over new set because of the possible changes of "this.animators" in Animator callbacks
            HashSet(animators).forEach { existingAnimator ->
              if (existingAnimator.type == startingAnimator.type && existingAnimator.isRunning && existingAnimator != startingAnimator) {
                lifecycleListeners.forEach { listener ->
                  listener.onAnimatorInterrupting(
                    startingAnimator.type,
                    existingAnimator,
                    existingAnimator.owner,
                    startingAnimator,
                    startingAnimator.owner
                  )
                }
                jumpToAnimatorThreadIfNeeded {
                  existingAnimator.cancel()
                }
              }
            }
            // finally register update listener in order to update map properly -
            // if it's not specific use-case using 0-duration animations with background thread
            if (!usingBackgroundThread || startingAnimator.duration != 0L) {
              // Register after updateObjectValues() on the animator thread so early frames
              // can't observe the animator before its real animation values are installed.
              jumpToAnimatorThreadIfNeeded {
                registerInternalUpdateListener(startingAnimator)
              }
            }
            if (debugMode) {
              logI(
                TAG,
                "Animation ${startingAnimator.type.name}(${startingAnimator.hashCode()}) started."
              )
            }
          } ?: throw MapboxCameraAnimationException(
            "Could not start animation as it must be an instance of CameraAnimator and not null!"
          )
        }

        override fun onAnimationEnd(animation: Animator) {
          mapThreadDelegate.dispatcher.runOrDispatch { finishAnimation(animation, AnimationFinishStatus.ENDED) }
        }

        override fun onAnimationCancel(animation: Animator) {
          mapThreadDelegate.dispatcher.runOrDispatch { finishAnimation(animation, AnimationFinishStatus.CANCELED) }
        }

        override fun onAnimationRepeat(animation: Animator) {}

        private fun finishAnimation(animation: Animator, finishStatus: AnimationFinishStatus) {
          (animation as? CameraAnimator<*>)?.apply {
            if (debugMode) {
              val logText = when (finishStatus) {
                AnimationFinishStatus.CANCELED -> "was canceled."
                AnimationFinishStatus.ENDED -> "ended."
              }
              logI(TAG, "Animation ${type.name}(${hashCode()})${if (skipped) " skipped" else ""} $logText")
            }
            // Even if skipped we need to unregister it
            if (isInternal) {
              unregisterAnimators(this, cancelAnimators = false)
              if (debugMode) {
                logI(TAG, "Internal Animator ${type.name}(${hashCode()}) was unregistered (${animators.size})")
              }
            }
            if (skipped) {
              return
            }
            runningAnimatorsQueue.remove(animation)
            if (runningAnimatorsQueue.isEmpty()) {
              mapTransformDelegate.setUserAnimationInProgress(false)
            }
            // The last frame of an animator ended manually is dropped, so "follows" has to be applied here too.
            val interrupted = finishStatus == AnimationFinishStatus.CANCELED || (endedManually && !canceled)
            if (interrupted && this is CameraViewPointAnimator && releasesToFollow &&
              !hasOtherLiveViewPointAnimator(this) && !viewPointChangedByOthers()
            ) {
              // An interrupted release would otherwise leave the view point pinned. This callback can arrive after
              // the app has set its own view point or started another view point animator, which must win.
              performMapJump(
                CameraOptions.Builder()
                  .viewPoint(CameraViewPointState.valueOf(CameraViewPointFollowsPositionPoint()))
                  .build()
              )
            }
            lifecycleListeners.forEach {
              when (finishStatus) {
                AnimationFinishStatus.CANCELED -> it.onAnimatorCancelling(type, this, owner)
                AnimationFinishStatus.ENDED -> it.onAnimatorEnding(type, this, owner)
              }
            }
          } ?: throw MapboxCameraAnimationException(
            "Could not finish animation as it must be an instance of CameraAnimator and not null!"
          )
        }
      }
      animator.addInternalListener(internalListener, animatorMapThreadChecker)
    }
  }

  private fun viewPointChangedByOthers(): Boolean {
    val written = lastWrittenViewPoint ?: return false
    return !written.isSameAs(mapCameraManagerDelegate.cameraState.viewPoint)
  }

  // Internal animators are unregistered when they finish, so a registered one is pending or running.
  private fun hasOtherLiveViewPointAnimator(animator: CameraAnimator<*>) = animators.any {
    it !== animator && it.type == CameraAnimatorType.VIEW_POINT && !it.canceled && (it.isInternal || it.isStarted)
  }

  private fun registerInternalUpdateListener(animator: CameraAnimator<*>) {
    animator.addInternalUpdateListener {
      // Fires on the background animation thread when usingBackgroundThread, otherwise on the
      // Mapbox thread. runOrDispatch is inline, so this block splices into this listener, which
      // is created once here rather than per frame.
      mapThreadDelegate.dispatcher.runOrDispatch { onAnimationUpdateInternal(animator) }
    }
  }

  private fun onAnimationUpdateInternal(animator: CameraAnimator<*>) {
    if (animator.canceled || animator.endedManually) {
      if (debugMode) {
        logW(
          TAG,
          "Ignoring onAnimationUpdateInternal callback as animator is cancelled: " +
            "${animator.canceled}; is ended manually: ${animator.endedManually}.",
        )
      }
      return
    }
    // add current animator to queue-set if was not present
    runningAnimatorsQueue.add(animator)

    // Anchor animator is a special case. It won't affect the camera by itself so we cache the value
    // and apply it to the other animators.
    if (animator.type == CameraAnimatorType.ANCHOR) {
      anchor = animator.animatedValue as ScreenCoordinate
    } else {
      // set current animator value to the camera options builder
      updateCameraValue(animator, animator.animatedValue, cameraOptionsBuilder)

      // commit applies changes immediately
      // this helps to avoid camera animations jitter noticeable on high zoom levels using location puck following mode.
      MapboxTracing.traceSync({ "$MAPS_SDK_TRACE_PREFIX CameraAnimations#commitChanges#${animator.type.name}" }) {
        commitChanges()
      }
    }
  }

  private fun commitChanges() {
    performMapJump(cameraOptionsBuilder.anchor(anchor).build())
    // reset values so it can be reused
    cameraOptionsBuilder.clear()
  }

  private fun cancelAnimatorSet() {
    highLevelAnimatorSet?.let {
      jumpToAnimatorThreadIfNeeded {
        it.animatorSet.cancel()
        it.animatorSet.removeAllListeners()
      }
    }
  }

  /**
   * Register given [ValueAnimator]'s.
   * Such [ValueAnimator]'s must be created with static methods like [CameraAnimationsPlugin.createCenterAnimator] or similar.
   * Only registered animations affect MapboxMap and would not even start otherwise.
   *
   * @param cameraAnimators Variable number of [ValueAnimator]'s
   */
  override fun registerAnimators(
    vararg cameraAnimators: ValueAnimator
  ) = onMapboxThread {
    for (animator in cameraAnimators) {
      if (animator is CameraAnimator<*>) {
        registerInternalListener(animator)
      } else {
        logW(TAG, "All animators must be CameraAnimator's to be registered!")
        return@onMapboxThread
      }
    }
    animators.addAll(cameraAnimators.map { it as CameraAnimator<*> })
    if (debugMode) {
      logI(TAG, "Registered ${cameraAnimators.size} animators. Currently, ${animators.size} animators registered.")
    }
  }

  /**
   * Unregister given [ValueAnimator]'s.
   *
   * @param cameraAnimators variable number of [ValueAnimator]'s
   * @param cancelAnimators flag to manage animators cancelling
   */
  override fun unregisterAnimators(
    vararg cameraAnimators: ValueAnimator,
    cancelAnimators: Boolean
  ) = onMapboxThread {
    for (animator in cameraAnimators) {
      if (animator is CameraAnimator<*>) {
        jumpToAnimatorThreadIfNeeded {
          if (cancelAnimators) {
            animator.cancel()
          }
          animator.removeInternalListener()
          animator.removeInternalUpdateListener()
        }
      } else {
        logW(TAG, "All animators must be CameraAnimator's to be unregistered!")
        return@onMapboxThread
      }
    }
    animators.removeAll(cameraAnimators.map { it as CameraAnimator<*> })
  }

  /**
   * Unregister all previously registered [ValueAnimator]'s.
   */
  fun unregisterAllAnimators() {
    unregisterAnimators(*animators.toTypedArray())
  }

  /**
   * Cancel all animators except ones owned by [exceptOwnerList] list.
   */
  override fun cancelAllAnimators(exceptOwnerList: List<String>) = onMapboxThread {
    // Safely iterate over new set because of the possible changes of "this.animators" in Animator callbacks
    HashSet(animators).forEach {
      if (!exceptOwnerList.contains(it.owner)) {
        jumpToAnimatorThreadIfNeeded {
          it.cancel()
        }
      }
    }
    if (!exceptOwnerList.contains(highLevelAnimatorSet?.owner)) {
      cancelAnimatorSet()
    }
  }

  // property update listeners

  /**
   * Add [CameraAnimatorChangeListener] to receive map zoom updates.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun addCameraZoomChangeListener(listener: CameraAnimatorChangeListener<Double>) {
    zoomListeners.add(listener)
  }

  /**
   * Remove [CameraAnimatorChangeListener]. No updates will arrive after that.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun removeCameraZoomChangeListener(listener: CameraAnimatorChangeListener<Double>) {
    zoomListeners.remove(listener)
  }

  /**
   * Add [CameraAnimatorChangeListener] to receive map center updates.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun addCameraCenterChangeListener(listener: CameraAnimatorChangeListener<Point>) {
    centerListeners.add(listener)
  }

  /**
   * Remove [CameraAnimatorChangeListener]. No updates will arrive after that.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun removeCameraCenterChangeListener(listener: CameraAnimatorChangeListener<Point>) {
    centerListeners.remove(listener)
  }

  /**
   * Add [CameraAnimatorChangeListener] to receive map padding updates.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun addCameraPaddingChangeListener(listener: CameraAnimatorChangeListener<EdgeInsets>) {
    paddingListeners.add(listener)
  }

  /**
   * Remove [CameraAnimatorChangeListener]. No updates will arrive after that.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun removeCameraPaddingChangeListener(listener: CameraAnimatorChangeListener<EdgeInsets>) {
    paddingListeners.remove(listener)
  }

  /**
   * Add [CameraAnimatorNullableChangeListener] to receive map anchor updates.
   *
   * @param listener Instance of [CameraAnimatorNullableChangeListener]
   */
  override fun addCameraAnchorChangeListener(listener: CameraAnimatorNullableChangeListener<ScreenCoordinate?>) {
    anchorListeners.add(listener)
  }

  /**
   * Remove [CameraAnimatorNullableChangeListener]. No updates will arrive after that.
   *
   * @param listener Instance of [CameraAnimatorNullableChangeListener]
   */
  override fun removeCameraAnchorChangeListener(listener: CameraAnimatorNullableChangeListener<ScreenCoordinate?>) {
    anchorListeners.remove(listener)
  }

  /**
   * Add [CameraAnimatorChangeListener] to receive map bearing updates.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun addCameraBearingChangeListener(listener: CameraAnimatorChangeListener<Double>) {
    bearingListeners.add(listener)
  }

  /**
   * Remove [CameraAnimatorChangeListener]. No updates will arrive after that.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun removeCameraBearingChangeListener(listener: CameraAnimatorChangeListener<Double>) {
    bearingListeners.remove(listener)
  }

  /**
   * Add [CameraAnimatorChangeListener] to receive map pitch updates.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun addCameraPitchChangeListener(listener: CameraAnimatorChangeListener<Double>) {
    pitchListeners.add(listener)
  }

  /**
   * Remove [CameraAnimatorChangeListener]. No updates will arrive after that.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun removeCameraPitchChangeListener(listener: CameraAnimatorChangeListener<Double>) {
    pitchListeners.remove(listener)
  }

  /**
   * Add [CameraAnimatorChangeListener] to receive map vertical fov updates.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun addCameraVerticalFovChangeListener(listener: CameraAnimatorChangeListener<Double>) {
    verticalFovListeners.add(listener)
  }

  /**
   * Remove [CameraAnimatorChangeListener]. No updates will arrive after that.
   *
   * @param listener Instance of [CameraAnimatorChangeListener]
   */
  override fun removeCameraVerticalFovChangeListener(listener: CameraAnimatorChangeListener<Double>) {
    verticalFovListeners.remove(listener)
  }

  /**
   * Add given [CameraAnimationsLifecycleListener] for capturing all events about animators lifecycle.
   *
   */
  override fun addCameraAnimationsLifecycleListener(listener: CameraAnimationsLifecycleListener) {
    lifecycleListeners.add(listener)
  }

  /**
   * Remove given [CameraAnimationsLifecycleListener] for capturing all events about animators lifecycle.
   *
   */
  override fun removeCameraAnimationsLifecycleListener(listener: CameraAnimationsLifecycleListener) {
    lifecycleListeners.remove(listener)
  }

  /**
   * Ease the map camera to a given camera options and animation options.
   *
   * @param cameraOptions The camera options to ease to
   * @param animationOptions Transition options (animation duration, listeners etc)
   * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
   *
   * @return [Cancelable] animator set object.
   */
  override fun easeTo(
    cameraOptions: CameraOptions,
    animationOptions: MapAnimationOptions?,
    animatorListener: Animator.AnimatorListener?
  ): Cancelable {
    if (cameraOptions.isEmpty) {
      logW(TAG, "No-op easeTo camera high-level animation as CameraOptions.isEmpty == true.")
      return Cancelable { }
    }
    return startHighLevelAnimation(
      cameraAnimationsFactory.getEaseTo(cameraOptions),
      animationOptions,
      animatorListener
    )
  }

  /**
   * Move the map by a given screen coordinate with optional animation.
   *
   * @param screenCoordinate The screen coordinate distance to move by
   * @param animationOptions Transition options (animation duration, listeners etc)
   * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
   *
   * @return [Cancelable] animator set object.
   */
  override fun moveBy(
    screenCoordinate: ScreenCoordinate,
    animationOptions: MapAnimationOptions?,
    animatorListener: Animator.AnimatorListener?
  ) = startHighLevelAnimation(
    cameraAnimationsFactory.getMoveBy(screenCoordinate),
    animationOptions,
    animatorListener
  )

  /**
   * Scale the map by a given amount with optional animation.
   *
   * @param amount The amount to scale by
   * @param screenCoordinate The optional focal point to scale on
   * @param animationOptions Transition options (animation duration, listeners etc)
   * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
   *
   * @return [Cancelable] animator set object.
   */
  override fun scaleBy(
    amount: Double,
    screenCoordinate: ScreenCoordinate?,
    animationOptions: MapAnimationOptions?,
    animatorListener: Animator.AnimatorListener?
  ) = startHighLevelAnimation(
    cameraAnimationsFactory.getScaleBy(amount, screenCoordinate),
    animationOptions,
    animatorListener
  )

  /**
   * Calculate target zoom by applying scale
   *
   * @param amount The amount to scale by
   * @param currentZoom The current zoom value
   *
   * @return [Cancelable] animator set object.
   */
  override fun calculateScaleBy(amount: Double, currentZoom: Double): Double =
    CameraTransform.calculateScaleBy(amount, currentZoom)

  /**
   * Rotate the map from one screen coordinate to another with optional animation.
   *
   * @param first The first pointer to rotate on
   * @param second The second pointer to rotate on
   * @param animationOptions Transition options (animation duration, listeners etc)
   * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
   *
   * @return [Cancelable] animator set object.
   */
  override fun rotateBy(
    first: ScreenCoordinate,
    second: ScreenCoordinate,
    animationOptions: MapAnimationOptions?,
    animatorListener: Animator.AnimatorListener?
  ) = startHighLevelAnimation(
    cameraAnimationsFactory.getRotateBy(first, second),
    animationOptions,
    animatorListener
  )

  /**
   * Pitch the map by a given amount with optional animation.
   *
   * @param pitch The amount to pitch by
   * @param animationOptions Transition options (animation duration, listeners etc)
   * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
   *
   * @return [Cancelable] animator set object.
   */
  override fun pitchBy(
    pitch: Double,
    animationOptions: MapAnimationOptions?,
    animatorListener: Animator.AnimatorListener?
  ) = startHighLevelAnimation(
    cameraAnimationsFactory.getPitchBy(pitch),
    animationOptions,
    animatorListener
  )

  /**
   * Fly the map camera to a given camera options.
   *
   * This method implements an “optimal path” animation, as detailed in:
   * Van Wijk, Jarke J.; Nuij, Wim A. A. “Smooth and efficient zooming and
   * panning.” INFOVIS ’03. pp. 15–22.
   * [The online documentation](https://vanwijk.win.tue.nl/zoompan.pdf#page=5).
   * Where applicable, local variable documentation begins with the associated
   * variable or function in van Wijk (2003).
   *
   * @param cameraOptions The camera options to fly to
   * @param animationOptions Transition options (animation duration, listeners etc)
   * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
   *
   * @return [Cancelable] animator set object.
   */
  override fun flyTo(
    cameraOptions: CameraOptions,
    animationOptions: MapAnimationOptions?,
    animatorListener: Animator.AnimatorListener?
  ): Cancelable {
    if (cameraOptions.isEmpty) {
      logW(TAG, "No-op flyTo camera high-level animation as CameraOptions.isEmpty == true.")
      return Cancelable { }
    }
    return startHighLevelAnimation(
      cameraAnimationsFactory.getFlyTo(cameraOptions),
      animationOptions,
      animatorListener
    )
  }

  /**
   * Create CameraZoomAnimator
   *
   * @param options animator options object to set targets and other non mandatory options
   * @param block optional block to apply any [ValueAnimator] parameters
   */
  override fun createZoomAnimator(
    options: CameraAnimatorOptions<Double>,
    block: (ValueAnimator.() -> Unit)?
  ): ValueAnimator = CameraZoomAnimator(options, block)

  /**
   * Create CameraAnchorAnimator
   *
   * @param options animator options object to set targets and other non mandatory options
   * @param block optional block to apply any [ValueAnimator] parameters
   */
  override fun createAnchorAnimator(
    options: CameraAnimatorOptions<ScreenCoordinate>,
    block: (ValueAnimator.() -> Unit)?
  ): ValueAnimator = CameraAnchorAnimator(options, block)

  /**
   * Create CameraBearingAnimator. Current map camera option will be applied on animation start if not specified explicitly with [options.startValue][CameraAnimatorOptions.startValue].
   *
   * @param options animator options object to set targets and other non mandatory options
   * @param useShortestPath if set to True shortest bearing path will be applied while animating bearing values.
   * If set to False clock-wise rotation will be used if next target is greater or equal than current one
   * and counter clock-wise rotation will be used if next target less than current one.
   * @param block optional block to apply any [ValueAnimator] parameters
   */
  override fun createBearingAnimator(
    options: CameraAnimatorOptions<Double>,
    useShortestPath: Boolean,
    block: (ValueAnimator.() -> Unit)?
  ): ValueAnimator = CameraBearingAnimator(options, useShortestPath, block)

  /**
   * Create CameraPitchAnimator. Current map camera option will be applied on animation start if not specified explicitly with [options.startValue][CameraAnimatorOptions.startValue].
   *
   * @param options animator options object to set targets and other non mandatory options
   * @param block optional block to apply any [ValueAnimator] parameters
   */
  override fun createPitchAnimator(
    options: CameraAnimatorOptions<Double>,
    block: (ValueAnimator.() -> Unit)?
  ): ValueAnimator = CameraPitchAnimator(options, block)

  /**
   * Create CameraPaddingAnimator. Current map camera option will be applied on animation start if not specified explicitly with [options.startValue][CameraAnimatorOptions.startValue].
   *
   * @param options animator options object to set targets and other non mandatory options
   * @param block optional block to apply any [ValueAnimator] parameters
   */
  override fun createPaddingAnimator(
    options: CameraAnimatorOptions<EdgeInsets>,
    block: (ValueAnimator.() -> Unit)?
  ): ValueAnimator = CameraPaddingAnimator(options, block)

  /**
   * Create CameraCenterAnimator. Current map camera option will be applied on animation start if not specified explicitly with [options.startValue][CameraAnimatorOptions.startValue].
   *
   * @param options animator options object to set targets and other non mandatory options
   * @param useShortestPath if set to True, shortest path will be applied when the start and end camera center is across the antimeridian, for example from -170 to 170 longitude.
   * @param block optional block to apply any [ValueAnimator] parameters
   */
  override fun createCenterAnimator(
    options: CameraAnimatorOptions<Point>,
    useShortestPath: Boolean,
    block: (ValueAnimator.() -> Unit)?
  ): ValueAnimator =
    CameraCenterAnimator(options = options, useShortestPath = useShortestPath, block = block)

  /**
   * Play given [ValueAnimator]'s together.
   *
   * Note: [animators] will get registered and run in the same order as passed here.
   * This is important if any actions should be run before or after all the animators, e.g. [Animator.AnimatorListener.onAnimationEnd] should be registered for the **last** animator from [animators] to be run after all the [animators] ended.
   *
   * @param animators Variable number of [ValueAnimator]'s
   */
  override fun playAnimatorsTogether(vararg animators: ValueAnimator) {
    if (animators.isEmpty()) {
      logW(
        TAG,
        "No-op playAnimatorsTogether() as no animators are passed"
      )
      return
    }
    onMapboxThread { playTogether(animators) }
  }

  private fun playTogether(animators: Array<out ValueAnimator>) {
    val cameraAnimators = mutableListOf<CameraAnimator<*>>()
    for (cameraAnimator in animators) {
      if (cameraAnimator is CameraAnimator<*>) {
        cameraAnimator.isInternal = true
        if (cameraAnimator.owner == null) {
          cameraAnimator.owner = MapAnimationOwnerRegistry.INTERNAL
        }
        cameraAnimators.add(cameraAnimator)
      } else {
        logW(TAG, "All animators must be CameraAnimator's to be played together!")
      }
    }
    registerAnimators(*cameraAnimators.toTypedArray())
    AnimatorSet().apply {
      playTogether(*cameraAnimators.toTypedArray())
      jumpToAnimatorThreadIfNeeded {
        start()
      }
    }
  }

  /**
   * Play given [ValueAnimator]'s sequentially.
   *
   * @param animators Variable number of [ValueAnimator]'s
   */
  override fun playAnimatorsSequentially(vararg animators: ValueAnimator) {
    if (animators.isEmpty()) {
      logW(
        TAG,
        "No-op playAnimatorsSequentially() as no animators are passed"
      )
      return
    }
    onMapboxThread { playSequentially(animators) }
  }

  private fun playSequentially(animators: Array<out ValueAnimator>) {
    val cameraAnimators = mutableListOf<CameraAnimator<*>>()
    for (cameraAnimator in animators) {
      if (cameraAnimator is CameraAnimator<*>) {
        cameraAnimator.isInternal = true
        if (cameraAnimator.owner == null) {
          cameraAnimator.owner = MapAnimationOwnerRegistry.INTERNAL
        }
        cameraAnimators.add(cameraAnimator)
      } else {
        logW(TAG, "All animators must be CameraAnimator's to be played sequentially!")
      }
    }
    registerAnimators(*cameraAnimators.toTypedArray())
    AnimatorSet().apply {
      playSequentially(*cameraAnimators.toTypedArray())
      jumpToAnimatorThreadIfNeeded {
        start()
      }
    }
  }

  /**
   * Convenient property to clean up highLevelAnimatorSet listener on animation end.
   * This is reused to avoid recreating new listener each time.
   */
  private val clearHighLevelAnimatorSetListener = object : AnimatorListenerAdapter() {
    override fun onAnimationEnd(animation: Animator) {
      // Make sure we only clean the current highLevelAnimatorSet
      if (highLevelAnimatorSet?.animatorSet === animation) {
        highLevelAnimatorSet = null
      }
    }
  }

  private fun startHighLevelAnimation(
    animators: Array<CameraAnimator<*>>,
    animationOptions: MapAnimationOptions?,
    animatorListener: Animator.AnimatorListener?
  ): Cancelable {
    // Check before cancelAnimatorSet(), so a wrong-thread call throws before it touches the running set.
    if (!isOnBackgroundAnimationThread()) {
      animatorMapThreadChecker.throwIfNotMainThread()
    }
    if (animators.isEmpty()) {
      logW(
        TAG,
        "No-op camera high-level animation as CameraOptions are empty."
      )
      return Cancelable { }
    }

    animators.forEach {
      it.isInternal = true
      it.owner = animationOptions?.owner
    }
    cancelAnimatorSet()
    registerAnimators(*animators)
    val animatorSet = AnimatorSet().apply {
      animationOptions?.duration?.let {
        duration = it
      }
      animationOptions?.startDelay?.let {
        startDelay = it
      }
      animationOptions?.interpolator?.let {
        interpolator = it
      }
      // listeners in Android SDK use non thread safe lists
      jumpToAnimatorThreadIfNeeded {
        addListener(clearHighLevelAnimatorSetListener)
        animatorListener?.let {
          addListener(it)
        }
      }

      playTogether(*animators)
    }
    animatorSet.calculateCameraAnimationHint(cameraAnimationHintFractions)?.let {
      mapTransformDelegate.setCameraAnimationHint(it)
    }

    return HighLevelAnimatorSet(animationOptions?.owner, animatorSet, animatorMapThreadChecker).also {
      highLevelAnimatorSet = it
      jumpToAnimatorThreadIfNeeded { it.animatorSet.start() }
    }
  }

  /**
   * Static variables and methods.
   */
  internal companion object {
    internal const val TAG = "Mbgl-CameraManager"
  }
}