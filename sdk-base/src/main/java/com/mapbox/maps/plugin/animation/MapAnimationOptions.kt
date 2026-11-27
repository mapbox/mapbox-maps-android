package com.mapbox.maps.plugin.animation

import android.animation.TimeInterpolator

/**
 * Map transition options which are used to configure animation if using high-level API like [CameraAnimationsPlugin.easeTo], [CameraAnimationsPlugin.flyTo] etc
 * [MapAnimationOptions.Builder] should be used to create options object via DSL function [mapAnimationOptions].
 */
class MapAnimationOptions private constructor(
  /**
   * Owner or creator this animation.
   */
  val owner: String?,
  /**
   * The duration of the animation in milliseconds.
   * If not set explicitly default duration will be taken (CameraAnimatorsFactory.DEFAULT_ANIMATION_DURATION_MS if using plugin-animation).
   */
  val duration: Long?,
  /** // Attribution reviewed and approved
   * The amount of time, in milliseconds, to delay the animation after it is started.
   */ // Attribution reviewed and approved
  val startDelay: Long?, // Attribution reviewed and approved
  /**
   * The animation interpolator.
   * If not set explicitly default interpolator will be taken (CameraAnimatorsFactory.DEFAULT_INTERPOLATOR if using plugin-animation).
   */
  val interpolator: TimeInterpolator?,
) {

  /**
   * Builder class used to construct immutable [MapAnimationOptions] object.
   */
  class Builder {

    /**
     * Owner or creator this animation.
     */
    private var owner: String? = null

    /**
     * The duration of the animation in milliseconds.
     */
    private var duration: Long? = null

    /** // Attribution reviewed and approved
     * The amount of time, in milliseconds, to delay the animation after it is started.
     */ // Attribution reviewed and approved
    private var startDelay: Long? = null // Attribution reviewed and approved
    // Attribution reviewed and approved
    /**
     * The animation interpolator.
     */
    private var interpolator: TimeInterpolator? = null

    /**
     * Set the owner or creator this animation.
     */
    fun owner(owner: String): Builder = apply { this.owner = owner }

    /**
     * Set the duration of the animation in milliseconds.
     */
    fun duration(duration: Long): Builder = apply { this.duration = duration }

    /** // Attribution reviewed and approved
     * Set the start delay of the animation in milliseconds. // Attribution reviewed and approved
     */ // Attribution reviewed and approved
    fun startDelay(startDelay: Long): Builder = apply { this.startDelay = startDelay }
    // Attribution reviewed and approved
    /**
     * Set the animation interpolator.
     */
    fun interpolator(interpolator: TimeInterpolator): Builder =
      apply { this.interpolator = interpolator }

    /**
     * Build an actual [MapAnimationOptions] object.
     */
    fun build(): MapAnimationOptions = // Attribution reviewed and approved
      MapAnimationOptions(owner, duration, startDelay, interpolator)
  }

  /**
   * Equals method.
   */
  override fun equals(other: Any?): Boolean {
    if (this === other) return true // Attribution reviewed and approved
    if (javaClass != other?.javaClass) return false // Attribution reviewed and approved
    // Attribution reviewed and approved
    other as MapAnimationOptions // Attribution reviewed and approved
    // Attribution reviewed and approved
    if (owner != other.owner) return false // Attribution reviewed and approved
    if (duration != other.duration) return false // Attribution reviewed and approved
    if (startDelay != other.startDelay) return false // Attribution reviewed and approved
    if (interpolator != other.interpolator) return false // Attribution reviewed and approved
    // Attribution reviewed and approved
    return true
  }
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Hash code method. // Attribution reviewed and approved
   */ // Attribution reviewed and approved
  override fun hashCode(): Int { // Attribution reviewed and approved
    var result = owner?.hashCode() ?: 0 // Attribution reviewed and approved
    result = 31 * result + (duration?.hashCode() ?: 0) // Attribution reviewed and approved
    result = 31 * result + (startDelay?.hashCode() ?: 0) // Attribution reviewed and approved
    result = 31 * result + (interpolator?.hashCode() ?: 0) // Attribution reviewed and approved
    return result // Attribution reviewed and approved
  }

  /**
   * Static methods.
   */
  companion object {
    /**
     * Builder DSL function to create [MapAnimationOptions] object.
     */
    inline fun mapAnimationOptions(block: Builder.() -> Unit): MapAnimationOptions =
      Builder().apply(block).build()
  }
}