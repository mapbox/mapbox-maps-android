package com.mapbox.maps.coroutine

import android.graphics.Bitmap
import androidx.annotation.AnyThread
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.SnapshotException
import com.mapbox.maps.SnapshotOverlay
import com.mapbox.maps.SnapshotOverlayCallback
import com.mapbox.maps.Snapshotter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val DEFAULT_ERROR_MESSAGE = "Snapshot failed"
private const val OVERLAY_ERROR_MESSAGE = "Snapshot overlay callback threw an exception"

/**
 * Takes a snapshot with the current style, camera and size of this [Snapshotter].
 *
 * This is a suspend function variant of [Snapshotter.start].
 *
 * This function can be called from any thread. The [Snapshotter] only works on the thread that
 * created it, which is the main thread, so this function switches to the main thread itself.
 * The [overlay] runs on the main thread too.
 *
 * Like [Snapshotter.start], a new call cancels the snapshot that is still running: the earlier
 * call then fails with [SnapshotException]. To take several snapshots, wait for each call to
 * finish before starting the next one. Cancelling the calling coroutine cancels its own snapshot
 * request. It never cancels a request started later by another call.
 *
 * @param overlay optional callback used to draw custom content directly over the snapshot
 * image through the [SnapshotOverlay] canvas. If it throws, the call fails with
 * [SnapshotException], with the thrown exception as the cause.
 *
 * @return the snapshot [Bitmap].
 *
 * @throws SnapshotException if the snapshot could not be taken, for example when no style was
 * set, the snapshotter is already destroyed, a newer call cancelled this one, the overlay threw,
 * or the underlying engine reported an error.
 */
@MapboxExperimental
@AnyThread
@JvmSynthetic
suspend fun Snapshotter.awaitSnapshot(overlay: SnapshotOverlayCallback? = null): Bitmap =
  withContext(Dispatchers.Main.immediate) {
    // Set when this request is over: its result arrived, or start() failed right away. The
    // result callback and the catch block below both run on the main thread, so no
    // synchronization is needed.
    var finished = false
    try {
      suspendCancellableCoroutine { continuation ->
        // Snapshotter.start() runs the overlay right before the result callback, on the same
        // thread. If the overlay throws, the result callback is skipped and this call would
        // never resume, so the exception is kept here and reported from the result callback.
        var overlayError: Exception? = null
        val safeOverlay = overlay?.let { userOverlay ->
          SnapshotOverlayCallback { snapshotOverlay ->
            try {
              userOverlay.onSnapshotOverlay(snapshotOverlay)
            } catch (e: Exception) {
              overlayError = e
            }
          }
        }
        try {
          start(safeOverlay) { bitmap, errorMessage ->
            finished = true
            // a late result delivered after cancellation is dropped:
            // resuming a cancelled continuation is a documented no-op
            val error = overlayError
            when {
              error != null -> continuation.resumeWithException(
                SnapshotException(OVERLAY_ERROR_MESSAGE, error)
              )
              bitmap != null -> continuation.resume(bitmap)
              else -> continuation.resumeWithException(
                SnapshotException(errorMessage ?: DEFAULT_ERROR_MESSAGE)
              )
            }
          }
        } catch (e: IllegalStateException) {
          // start() throws right away when no style is set or when the snapshotter is already
          // destroyed. Both are wrapped into SnapshotException, so that callers only need to
          // catch one type.
          finished = true
          continuation.resumeWithException(
            SnapshotException(e.message ?: DEFAULT_ERROR_MESSAGE, e)
          )
        }
      }
    } catch (e: CancellationException) {
      // If the request is already over, a newer call may own the running request now, so
      // cancelling would cancel that call instead of this one.
      if (!finished) {
        try {
          cancel()
        } catch (_: IllegalStateException) {
          // the snapshotter was already destroyed: there is nothing left to cancel
        }
      }
      throw e
    }
  }