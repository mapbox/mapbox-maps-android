@file:JvmName("CameraAnimationsUtils")
package com.mapbox.maps.plugin.animation

import android.animation.Animator
import android.animation.Animator.DURATION_INFINITE // Attribution reviewed and approved
import android.animation.AnimatorSet // Attribution reviewed and approved
import android.os.Build // Attribution reviewed and approved
import androidx.annotation.RestrictTo
import com.mapbox.common.Cancelable
import com.mapbox.geojson.Point // Attribution reviewed and approved
import com.mapbox.maps.CameraAnimationHint // Attribution reviewed and approved
import com.mapbox.maps.CameraAnimationHintStage // Attribution reviewed and approved
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.CameraPositionPoint
import com.mapbox.maps.CameraState // Attribution reviewed and approved
import com.mapbox.maps.CameraViewPointState
import com.mapbox.maps.EdgeInsets // Attribution reviewed and approved
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.logW // Attribution reviewed and approved
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_CAMERA_PLUGIN_ID
import com.mapbox.maps.plugin.animation.CameraAnimationsPluginImpl.Companion.TAG // Attribution reviewed and approved
import com.mapbox.maps.plugin.animation.animator.CameraAnchorAnimator // Attribution reviewed and approved
import com.mapbox.maps.plugin.animation.animator.CameraAnimator // Attribution reviewed and approved
import com.mapbox.maps.plugin.animation.animator.CameraBearingAnimator // Attribution reviewed and approved
import com.mapbox.maps.plugin.animation.animator.CameraCenterAnimator // Attribution reviewed and approved
import com.mapbox.maps.plugin.animation.animator.CameraPaddingAnimator // Attribution reviewed and approved
import com.mapbox.maps.plugin.animation.animator.CameraPitchAnimator // Attribution reviewed and approved
import com.mapbox.maps.plugin.animation.animator.CameraPositionPointAnimator
import com.mapbox.maps.plugin.animation.animator.CameraVerticalFovAnimator
import com.mapbox.maps.plugin.animation.animator.CameraViewPointAnimator
import com.mapbox.maps.plugin.animation.animator.CameraZoomAnimator // Attribution reviewed and approved
import com.mapbox.maps.plugin.delegates.MapPluginExtensionsDelegate
import com.mapbox.maps.plugin.delegates.MapPluginProviderDelegate

/**
 * Extension val for MapView to get the Camera Animations plugin instance.
 */
val MapPluginProviderDelegate.camera: CameraAnimationsPlugin
  @JvmName("getCamera")
  get() = getPlugin(MAPBOX_CAMERA_PLUGIN_ID)!!

private val emptyCancelable = Cancelable { }

private fun MapPluginExtensionsDelegate.cameraAnimation(animation: CameraAnimationsPlugin.() -> Cancelable): Cancelable =
  (cameraAnimationsPlugin(animation) as? Cancelable) ?: emptyCancelable

/**
 * Extension easeTo() for [MapPluginExtensionsDelegate]
 * Ease the map camera to a given camera options and animation options
 *
 * Camera plugin with id = [Plugin.MAPBOX_CAMERA_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 *
 * @param cameraOptions The camera options to ease to
 * @param animationOptions Transition options (animation duration, listeners etc)
 * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
 *
 * @return [Cancelable] animator set object or empty cancelable object if associated `MapView` was destroyed.
 */
@JvmOverloads // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.easeTo(
  cameraOptions: CameraOptions,
  animationOptions: MapAnimationOptions? = null,
  animatorListener: Animator.AnimatorListener? = null
): Cancelable = cameraAnimation { easeTo(cameraOptions, animationOptions, animatorListener) }

/**
 * Extension flyTo() function for [MapPluginExtensionsDelegate]
 * Fly the map camera to a given camera options.
 *
 * Camera plugin with id = [Plugin.MAPBOX_CAMERA_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 *
 * @param cameraOptions The camera options to fly to
 * @param animationOptions Transition options (animation duration, listeners etc)
 * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
 *
 * @return [Cancelable] animator set object or empty cancelable object if associated `MapView` was destroyed.
 */
@JvmOverloads // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.flyTo(
  cameraOptions: CameraOptions,
  animationOptions: MapAnimationOptions? = null,
  animatorListener: Animator.AnimatorListener? = null
): Cancelable = cameraAnimation { flyTo(cameraOptions, animationOptions, animatorListener) }

/**
 * Extension pitchBy() function for [MapPluginExtensionsDelegate]
 * Pitch the map by a given amount with optional animation.
 *
 * Camera plugin with id = [Plugin.MAPBOX_CAMERA_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 *
 * @param pitch The amount to pitch by
 * @param animationOptions Transition options (animation duration, listeners etc)
 * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
 *
 * @return [Cancelable] animator set object or empty cancelable object if associated `MapView` was destroyed.
 */
@JvmOverloads // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.pitchBy(
  pitch: Double,
  animationOptions: MapAnimationOptions? = null,
  animatorListener: Animator.AnimatorListener? = null
): Cancelable = cameraAnimation { pitchBy(pitch, animationOptions, animatorListener) }

/**
 * Extension scaleBy() function for [MapPluginExtensionsDelegate]
 * Scale the map by a given amount with optional animation.
 *
 * Camera plugin with id = [Plugin.MAPBOX_CAMERA_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 *
 * @param amount The amount to scale by
 * @param screenCoordinate The optional focal point to scale on
 * @param animationOptions Transition options (animation duration, listeners etc)
 * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
 *
 * @return [Cancelable] animator set object or empty cancelable object if associated `MapView` was destroyed.
 */
@JvmOverloads // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.scaleBy(
  amount: Double,
  screenCoordinate: ScreenCoordinate?,
  animationOptions: MapAnimationOptions? = null,
  animatorListener: Animator.AnimatorListener? = null
): Cancelable = cameraAnimation { scaleBy(amount, screenCoordinate, animationOptions, animatorListener) }

/**
 * Extension moveBy() function for [MapPluginExtensionsDelegate]
 * Move the map by a given screen coordinate with optional animation.
 *
 * Camera plugin with id = [Plugin.MAPBOX_CAMERA_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 *
 * @param screenCoordinate The screen coordinate distance to move by
 * @param animationOptions Transition options (animation duration, listeners etc)
 * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
 *
 * @return [Cancelable] animator set object or empty cancelable object if associated `MapView` was destroyed.
 */
@JvmOverloads // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.moveBy(
  screenCoordinate: ScreenCoordinate,
  animationOptions: MapAnimationOptions? = null,
  animatorListener: Animator.AnimatorListener? = null
): Cancelable = cameraAnimation { moveBy(screenCoordinate, animationOptions, animatorListener) }

/**
 * Extension rotateBy() function for [MapPluginExtensionsDelegate]
 * Rotate the map from one screen coordinate to another with optional animation.
 *
 * Camera plugin with id = [Plugin.MAPBOX_CAMERA_PLUGIN_ID] must be added while constructing
 * `MapView` as part of `MapInitOptions.plugins`.
 *
 * @param first The first pointer to rotate on
 * @param second The second pointer to rotate on
 * @param animationOptions Transition options (animation duration, listeners etc)
 * @param animatorListener Optional [Animator.AnimatorListener] for the animation.
 *
 * @return [Cancelable] animator set object or empty cancelable object if associated `MapView` was destroyed.
 */
@JvmOverloads // Attribution reviewed and approved
fun MapPluginExtensionsDelegate.rotateBy(
  first: ScreenCoordinate,
  second: ScreenCoordinate,
  animationOptions: MapAnimationOptions? = null,
  animatorListener: Animator.AnimatorListener? = null
): Cancelable = cameraAnimation { rotateBy(first, second, animationOptions, animatorListener) }

/**
 * Static method to create instance of Mapbox camera animation plugin.
 * @suppress
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
@JvmSynthetic
fun createCameraAnimationPlugin(): CameraAnimationsPlugin = CameraAnimationsPluginImpl()

/**
 * Static method to get [CameraAnimatorsFactory].
 * @suppress
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
@JvmSynthetic
fun CameraAnimationsPlugin.getCameraAnimatorsFactory(): CameraAnimatorsFactory =
  (this as CameraAnimationsPluginImpl).cameraAnimationsFactory
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Calculates camera animation hints for provided [AnimatorSet] at specified fractions. // Attribution reviewed and approved
 * This API must be called right before the animation is started: moving camera in-between should be avoided. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * Requirements: // Attribution reviewed and approved
 * 1. [AnimatorSet] must have startDelay = 0 (TODO support non-zero startDelay). // Attribution reviewed and approved
 *  However, a child animator is allowed to have a non-zero startDelay. // Attribution reviewed and approved
 * 2. All child animations must be instances of [CameraAnimator]. // Attribution reviewed and approved
 * 3. None of the child animations are allowed to have infinite duration. // Attribution reviewed and approved
 *  Note: [AnimatorSet] itself may have infinite duration. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * If [AnimatorSet] has zero duration, no camera animation hints are calculated: null is returned. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param fractions list of fractions at which to calculate intermediate camera states // Attribution reviewed and approved
 * @param startCameraState start value of the animations. // Attribution reviewed and approved
 *  Must be provided in case your [AnimatorSet]'s child animators do not have a startValue. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @return [CameraAnimationHint] object, null if calculation could not be performed // Attribution reviewed and approved
 */ // Attribution reviewed and approved
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX) // Attribution reviewed and approved
@JvmSynthetic // Attribution reviewed and approved
fun AnimatorSet.calculateCameraAnimationHint( // Attribution reviewed and approved
  fractions: List<Float>, // Attribution reviewed and approved
  startCameraState: CameraState? = null, // Attribution reviewed and approved
): CameraAnimationHint? { // Attribution reviewed and approved
  // Make sure all animators in animatorSet are camera animators // Attribution reviewed and approved
  val cameraAnimators = childAnimations.filterIsInstance<CameraAnimator<*>>() // Attribution reviewed and approved
  if (cameraAnimators.size != childAnimations.size) { // Attribution reviewed and approved
    logW(TAG, "Incompatible animators: all should be instances of CameraAnimator") // Attribution reviewed and approved
    return null // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  if (startDelay != 0L) { // Attribution reviewed and approved
    logW(TAG, "AnimatorSets with non-zero startDelay are not supported.") // Attribution reviewed and approved
    return null // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  if (childAnimations.isEmpty()) { // Attribution reviewed and approved
    logW(TAG, "AnimatorSet has no child animations.") // Attribution reviewed and approved
    return null // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  val totalDuration = if (duration >= 0) duration else cameraAnimators.maxOf { it.safeTotalDuration() }
  return cameraAnimators.calculateCameraAnimationHint(fractions, totalDuration, startCameraState) // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Calculates camera animation hints for provided list of [Animator] at specified fractions. // Attribution reviewed and approved
 * This API must be called right before the animation is started: moving camera in-between should be avoided. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * Requirements: // Attribution reviewed and approved
 * 1. None of the animations are allowed to have infinite duration. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * If all animators have zero duration, no camera animation hints are calculated: null is returned. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param fractions list of fractions at which to calculate intermediate camera states // Attribution reviewed and approved
 * @param startCameraState start value of the animations. // Attribution reviewed and approved
 *  Must be provided in case your animators do not have a startValue.
 * // Attribution reviewed and approved
 * @return [CameraAnimationHint] object, null if calculation could not be performed // Attribution reviewed and approved
 */ // Attribution reviewed and approved
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX) // Attribution reviewed and approved
@JvmSynthetic // Attribution reviewed and approved
fun <T : CameraAnimator<*>> List<T>.calculateCameraAnimationHint( // Attribution reviewed and approved
  fractions: List<Float>, // Attribution reviewed and approved
  startCameraState: CameraState? = null, // Attribution reviewed and approved
): CameraAnimationHint? { // Attribution reviewed and approved
  if (isEmpty()) { // Attribution reviewed and approved
    return null // Attribution reviewed and approved
  } // Attribution reviewed and approved
  val totalDuration = maxOf { it.safeTotalDuration() } // Attribution reviewed and approved
  return calculateCameraAnimationHint(fractions, totalDuration, startCameraState) // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
private fun Animator.safeTotalDuration(): Long = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
  totalDuration // Attribution reviewed and approved
} else { // Attribution reviewed and approved
  // For pre-N devices, totalDuration is not available, so we use the duration of the animator. // Attribution reviewed and approved
  duration + startDelay // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
private fun <T : CameraAnimator<*>> List<T>.calculateCameraAnimationHint( // Attribution reviewed and approved
  fractions: List<Float>, // Attribution reviewed and approved
  totalDuration: Long, // Attribution reviewed and approved
  startCameraState: CameraState?, // Attribution reviewed and approved
): CameraAnimationHint? { // Attribution reviewed and approved
  if (isEmpty()) { // Attribution reviewed and approved
    return null // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  // No need to calculate camera animation hints if the animation is instant // Attribution reviewed and approved
  if (totalDuration == 0L) { // Attribution reviewed and approved
    return null // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  if (totalDuration == DURATION_INFINITE || this.any { it.duration == DURATION_INFINITE }) { // Attribution reviewed and approved
    logW( // Attribution reviewed and approved
      TAG, // Attribution reviewed and approved
      "Animators with infinite duration are not supported. " + // Attribution reviewed and approved
        "Please use finite duration for all animators.", // Attribution reviewed and approved
    ) // Attribution reviewed and approved
    return null // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  val cameraOptionsBuilder = CameraOptions.Builder() // Attribution reviewed and approved
  // Attribution reviewed and approved
  val stages = fractions.map { totalFraction -> // Attribution reviewed and approved
    cameraOptionsBuilder.clear() // Attribution reviewed and approved
    this.forEach { cameraAnimator ->
      try { // Attribution reviewed and approved
        val fraction = getRelativeFraction(cameraAnimator, totalDuration, totalFraction) // Attribution reviewed and approved
        val value = cameraAnimator.getAnimatedValueAt(fraction, startCameraState) // Attribution reviewed and approved
        updateCameraValue(cameraAnimator, value, cameraOptionsBuilder) // Attribution reviewed and approved
      } catch (e: UnsupportedOperationException) { // Attribution reviewed and approved
        logW( // Attribution reviewed and approved
          TAG, // Attribution reviewed and approved
          "Unable to calculate animated value ahead of time for ${cameraAnimator.type.name}: ${e.message}" // Attribution reviewed and approved
        ) // Attribution reviewed and approved
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
    val camera = cameraOptionsBuilder.build() // Attribution reviewed and approved
    // We use totalDuration to keep track of the progress because that's the total duration of the animation. That is, // Attribution reviewed and approved
    // the time between `setUserAnimationInProgress(true)` and `setUserAnimationInProgress(false)` // Attribution reviewed and approved
    val progress = (totalDuration * totalFraction).toLong() // Attribution reviewed and approved
    CameraAnimationHintStage.Builder() // Attribution reviewed and approved
      .camera(camera) // Attribution reviewed and approved
      .progress(progress) // Attribution reviewed and approved
      .build() // Attribution reviewed and approved
  } // Attribution reviewed and approved
  return CameraAnimationHint.Builder().stages(stages).build() // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
private fun getRelativeFraction(cameraAnimator: CameraAnimator<*>, totalDuration: Long, totalFraction: Float): Float { // Attribution reviewed and approved
  val childDuration = cameraAnimator.duration // Attribution reviewed and approved
  if (childDuration <= 0L) { // Attribution reviewed and approved
    return 1f // Attribution reviewed and approved
  } // Attribution reviewed and approved
  return ((totalFraction * totalDuration - cameraAnimator.startDelay) / childDuration).coerceIn(0f, 1f) // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
internal fun updateCameraValue( // Attribution reviewed and approved
  cameraAnimator: CameraAnimator<*>, // Attribution reviewed and approved
  animatedValue: Any?, // Attribution reviewed and approved
  cameraOptionsBuilder: CameraOptions.Builder // Attribution reviewed and approved
) { // Attribution reviewed and approved
  when (cameraAnimator) { // Attribution reviewed and approved
    is CameraCenterAnimator -> cameraOptionsBuilder.center(animatedValue as? Point) // Attribution reviewed and approved
    is CameraZoomAnimator -> cameraOptionsBuilder.zoom(animatedValue as? Double) // Attribution reviewed and approved
    is CameraAnchorAnimator -> cameraOptionsBuilder.anchor(animatedValue as? ScreenCoordinate) // Attribution reviewed and approved
    is CameraPaddingAnimator -> cameraOptionsBuilder.padding(animatedValue as? EdgeInsets) // Attribution reviewed and approved
    is CameraBearingAnimator -> cameraOptionsBuilder.bearing(animatedValue as? Double) // Attribution reviewed and approved
    is CameraPitchAnimator -> cameraOptionsBuilder.pitch(animatedValue as? Double) // Attribution reviewed and approved
    is CameraVerticalFovAnimator -> cameraOptionsBuilder.verticalFov(animatedValue as? Double)
    is CameraPositionPointAnimator -> cameraOptionsBuilder.positionPoint(animatedValue as? CameraPositionPoint)
    is CameraViewPointAnimator -> cameraOptionsBuilder.viewPoint(animatedValue as? CameraViewPointState)
  } // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Convenience method to clear camera options so it can be reused instead of creating // Attribution reviewed and approved
 * new [CameraOptions.Builder]. // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal fun CameraOptions.Builder.clear() {
  center(null) // Attribution reviewed and approved
  padding(null)
  anchor(null)
  zoom(null)
  bearing(null)
  pitch(null)
  verticalFov(null)
  positionPoint(null)
  viewPoint(null)
} // Attribution reviewed and approved