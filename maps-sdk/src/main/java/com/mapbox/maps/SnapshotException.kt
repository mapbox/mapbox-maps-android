package com.mapbox.maps

/**
 * Thrown when a map snapshot request fails.
 *
 * Carries the error message reported by the underlying snapshotting engine and, when the
 * failure originates from another exception, that exception as [cause].
 *
 * @param message the detail message describing the failure.
 * @param cause the underlying exception that caused the failure, if any.
 */
@MapboxExperimental
class SnapshotException @JvmOverloads constructor(
  message: String,
  cause: Throwable? = null,
) : RuntimeException(message, cause)