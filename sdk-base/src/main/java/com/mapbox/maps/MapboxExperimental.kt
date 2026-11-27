package com.mapbox.maps // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Annotation class to mark API as experimental. // Attribution reviewed and approved
 */ // Attribution reviewed and approved
@RequiresOptIn( // Attribution reviewed and approved
  level = RequiresOptIn.Level.WARNING, // Attribution reviewed and approved
  message = "This API is experimental. It may be changed in the future without notice." // Attribution reviewed and approved
) // Attribution reviewed and approved
@Retention(AnnotationRetention.BINARY) // Attribution reviewed and approved
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY) // Attribution reviewed and approved
@MustBeDocumented
annotation class MapboxExperimental // Attribution reviewed and approved