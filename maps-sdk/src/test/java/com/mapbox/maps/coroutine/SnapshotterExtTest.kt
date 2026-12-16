package com.mapbox.maps.coroutine

import android.graphics.Bitmap
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.SnapshotException
import com.mapbox.maps.SnapshotOverlay
import com.mapbox.maps.SnapshotOverlayCallback
import com.mapbox.maps.SnapshotResultCallback
import com.mapbox.maps.Snapshotter
import com.mapbox.maps.SnapshotterDestroyedException
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@OptIn(MapboxExperimental::class, ExperimentalCoroutinesApi::class)
class SnapshotterExtTest {

  private lateinit var snapshotter: Snapshotter

  @Before
  fun setup() {
    // awaitSnapshot() switches to Dispatchers.Main; runTest shares this dispatcher's scheduler
    Dispatchers.setMain(StandardTestDispatcher())
    snapshotter = mockk(relaxed = true)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `awaitSnapshot resumes with bitmap on success`() = runTest {
    val callbackSlot = slot<SnapshotResultCallback>()
    every { snapshotter.start(any(), capture(callbackSlot)) } just Runs
    val bitmap = mockk<Bitmap>()

    val deferred = async { snapshotter.awaitSnapshot() }
    testScheduler.advanceUntilIdle()

    callbackSlot.captured.onSnapshotResult(bitmap, null)

    assertSame(bitmap, deferred.await())
    // no overlay passed: null must be forwarded to the snapshotter as-is
    verify(exactly = 1) { snapshotter.start(isNull(), any()) }
  }

  @Test
  fun `awaitSnapshot runs the overlay callback with the snapshot overlay`() = runTest {
    val overlaySlot = slot<SnapshotOverlayCallback>()
    val callbackSlot = slot<SnapshotResultCallback>()
    every { snapshotter.start(capture(overlaySlot), capture(callbackSlot)) } just Runs
    var drawnOn: SnapshotOverlay? = null
    val overlay = SnapshotOverlayCallback { drawnOn = it }
    val bitmap = mockk<Bitmap>()

    val deferred = async { snapshotter.awaitSnapshot(overlay) }
    testScheduler.advanceUntilIdle()

    val snapshotOverlay = mockk<SnapshotOverlay>()
    overlaySlot.captured.onSnapshotOverlay(snapshotOverlay)
    callbackSlot.captured.onSnapshotResult(bitmap, null)

    assertSame(snapshotOverlay, drawnOn)
    assertSame(bitmap, deferred.await())
  }

  @Test
  fun `awaitSnapshot fails with SnapshotException when the overlay throws and the next snapshot still completes`() = runTest {
    val overlays = mutableListOf<SnapshotOverlayCallback?>()
    val callbacks = mutableListOf<SnapshotResultCallback>()
    every { snapshotter.start(captureNullable(overlays), capture(callbacks)) } just Runs
    val original = IllegalArgumentException("overlay failed")

    val failed = async { runCatching { snapshotter.awaitSnapshot { throw original } } }
    testScheduler.advanceUntilIdle()

    // Snapshotter.start() runs the overlay and then the result callback: the overlay's
    // exception must not escape, and the result callback must report it
    overlays[0]!!.onSnapshotOverlay(mockk())
    callbacks[0].onSnapshotResult(mockk<Bitmap>(), null)

    val exception = failed.await().exceptionOrNull()
    assertTrue(exception is SnapshotException)
    // coroutine stack-trace recovery may rethrow a copy of the SnapshotException with the
    // original as its cause, so assert the original exception is in the cause chain
    assertTrue(generateSequence(exception?.cause) { it.cause }.any { it === original })

    // a second snapshot on the same snapshotter still completes
    val bitmap = mockk<Bitmap>()
    val next = async { snapshotter.awaitSnapshot() }
    testScheduler.advanceUntilIdle()
    callbacks[1].onSnapshotResult(bitmap, null)
    assertSame(bitmap, next.await())
  }

  @Test
  fun `awaitSnapshot throws SnapshotException carrying core error message`() = runTest {
    val callbackSlot = slot<SnapshotResultCallback>()
    every { snapshotter.start(any(), capture(callbackSlot)) } just Runs

    val deferred = async { runCatching { snapshotter.awaitSnapshot() } }
    testScheduler.advanceUntilIdle()

    callbackSlot.captured.onSnapshotResult(null, "core error")

    val exception = deferred.await().exceptionOrNull()
    assertTrue(exception is SnapshotException)
    assertEquals("core error", exception?.message)
  }

  @Test
  fun `awaitSnapshot throws SnapshotException with default message when core provides none`() = runTest {
    val callbackSlot = slot<SnapshotResultCallback>()
    every { snapshotter.start(any(), capture(callbackSlot)) } just Runs

    val deferred = async { runCatching { snapshotter.awaitSnapshot() } }
    testScheduler.advanceUntilIdle()

    callbackSlot.captured.onSnapshotResult(null, null)

    val exception = deferred.await().exceptionOrNull()
    assertTrue(exception is SnapshotException)
    assertEquals("Snapshot failed", exception?.message)
  }

  @Test
  fun `awaitSnapshot wraps synchronous IllegalStateException when no style is set`() = runTest {
    val message = "It's required to call setUri or setJson to provide a style definition before calling start."
    val original = IllegalStateException(message)
    every { snapshotter.start(any(), any()) } throws original

    try {
      snapshotter.awaitSnapshot()
      fail("Expected SnapshotException")
    } catch (e: SnapshotException) {
      assertEquals(message, e.message)
      // coroutine stack-trace recovery may rethrow a copy of the SnapshotException with the
      // original as its cause, so assert the original exception is in the cause chain
      assertTrue(generateSequence(e.cause) { it.cause }.any { it === original })
    }
  }

  @Test
  fun `awaitSnapshot wraps SnapshotterDestroyedException after destroy`() = runTest {
    val original = SnapshotterDestroyedException()
    every { snapshotter.start(any(), any()) } throws original

    try {
      snapshotter.awaitSnapshot()
      fail("Expected SnapshotException")
    } catch (e: SnapshotException) {
      assertEquals("This snapshotter was already destroyed.", e.message)
      // coroutine stack-trace recovery may rethrow a copy of the SnapshotException with the
      // original as its cause, so assert the original exception is in the cause chain
      assertTrue(generateSequence(e.cause) { it.cause }.any { it === original })
    }
  }

  @Test
  fun `cancelling awaitSnapshot cancels the underlying request and ignores late callback`() = runTest {
    val callbackSlot = slot<SnapshotResultCallback>()
    every { snapshotter.start(any(), capture(callbackSlot)) } just Runs

    val job = launch { snapshotter.awaitSnapshot() }
    testScheduler.advanceUntilIdle()

    job.cancel()
    testScheduler.advanceUntilIdle()

    verify(exactly = 1) { snapshotter.cancel() }

    // a late callback delivered after cancellation must not crash: resuming a cancelled
    // continuation is a documented no-op
    callbackSlot.captured.onSnapshotResult(null, "cancelled")
    testScheduler.advanceUntilIdle()
    assertTrue(job.isCancelled)

    // a follow-up snapshot still proceeds
    val bitmap = mockk<Bitmap>()
    val followUp = async { snapshotter.awaitSnapshot() }
    testScheduler.advanceUntilIdle()
    verify(exactly = 2) { snapshotter.start(any(), any()) }
    callbackSlot.captured.onSnapshotResult(bitmap, null)
    assertSame(bitmap, followUp.await())
  }

  @Test
  fun `cancellation after destroy does not throw from the cancellation handler`() = runTest {
    every { snapshotter.start(any(), any()) } just Runs
    // once destroy() has run, Snapshotter.cancel() throws SnapshotterDestroyedException;
    // the cancellation path must swallow it, so the caller still sees a plain cancellation
    every { snapshotter.cancel() } throws SnapshotterDestroyedException()

    val job = launch { snapshotter.awaitSnapshot() }
    testScheduler.advanceUntilIdle()

    job.cancel()
    testScheduler.advanceUntilIdle()

    verify(exactly = 1) { snapshotter.cancel() }
    assertTrue(job.isCancelled)
  }

  @Test
  fun `a new call cancels the running one and the earlier call fails with SnapshotException`() = runTest {
    val callbacks = mutableListOf<SnapshotResultCallback>()
    // like the core snapshotter: a new start() fails the running request right away
    every { snapshotter.start(any(), capture(callbacks)) } answers {
      if (callbacks.size > 1) {
        callbacks[callbacks.size - 2].onSnapshotResult(
          null,
          "Snapshot canceled because a new snapshot request is sent"
        )
      }
    }
    val bitmap = mockk<Bitmap>()

    val first = async { runCatching { snapshotter.awaitSnapshot() } }
    testScheduler.advanceUntilIdle()
    val second = async { snapshotter.awaitSnapshot() }
    testScheduler.advanceUntilIdle()

    val exception = first.await().exceptionOrNull()
    assertTrue(exception is SnapshotException)
    assertEquals("Snapshot canceled because a new snapshot request is sent", exception?.message)

    callbacks[1].onSnapshotResult(bitmap, null)
    assertSame(bitmap, second.await())
  }

  @Test
  fun `cancelling an earlier call does not cancel the request of a newer call`() = runTest {
    val callbacks = mutableListOf<SnapshotResultCallback>()
    lateinit var first: Job
    every { snapshotter.start(any(), capture(callbacks)) } answers {
      if (callbacks.size > 1) {
        // The first request already delivered its bitmap, but the first coroutine has not
        // resumed yet. While the second request runs, the first coroutine is cancelled: its
        // cancellation path runs for a request that is already over.
        callbacks[0].onSnapshotResult(mockk<Bitmap>(), null)
        first.cancel()
      }
    }
    val bitmap = mockk<Bitmap>()

    first = launch { snapshotter.awaitSnapshot() }
    testScheduler.advanceUntilIdle()
    val second = async { snapshotter.awaitSnapshot() }
    testScheduler.advanceUntilIdle()

    assertTrue(first.isCancelled)

    verify(exactly = 0) { snapshotter.cancel() }
    callbacks[1].onSnapshotResult(bitmap, null)
    assertSame(bitmap, second.await())
  }

  @Test
  fun `awaitSnapshot uses the snapshotter on the main thread when called from a background thread`() {
    val mainDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    Dispatchers.setMain(mainDispatcher)
    try {
      val mainThread = runBlocking(mainDispatcher) { Thread.currentThread() }
      val startThread = AtomicReference<Thread>()
      val bitmap = mockk<Bitmap>()
      every { snapshotter.start(any(), any()) } answers {
        startThread.set(Thread.currentThread())
        secondArg<SnapshotResultCallback>().onSnapshotResult(bitmap, null)
      }

      val result = runBlocking(Dispatchers.Default) { snapshotter.awaitSnapshot() }

      assertSame(bitmap, result)
      assertSame(mainThread, startThread.get())
    } finally {
      mainDispatcher.close()
    }
  }

  @Test
  fun `cancelling from a background thread cancels the request on the main thread`() {
    val mainDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    Dispatchers.setMain(mainDispatcher)
    try {
      val mainThread = runBlocking(mainDispatcher) { Thread.currentThread() }
      val started = CountDownLatch(1)
      val cancelThread = AtomicReference<Thread>()
      every { snapshotter.start(any(), any()) } answers { started.countDown() }
      every { snapshotter.cancel() } answers { cancelThread.set(Thread.currentThread()) }

      runBlocking(Dispatchers.Default) {
        val job = launch { snapshotter.awaitSnapshot() }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        job.cancelAndJoin()
      }

      assertSame(mainThread, cancelThread.get())
    } finally {
      mainDispatcher.close()
    }
  }
}