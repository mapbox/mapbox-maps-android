package com.mapbox.maps.renderer

import android.graphics.Bitmap
import com.mapbox.maps.IVulkanManager
import com.mapbox.maps.Image
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.logW
import com.mapbox.maps.renderer.widget.BitmapWidget
import com.mapbox.maps.renderer.widget.Widget
import com.mapbox.maps.renderer.widget.WidgetPosition
import com.mapbox.maps.renderer.widget.WidgetRenderer
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(MapboxExperimental::class)
@RunWith(RobolectricTestRunner::class)
class MapboxVkWidgetRendererTest {

  private lateinit var vulkanManager: IVulkanManager
  private lateinit var mockImage: Image
  private lateinit var widgetRenderer: MapboxVkWidgetRenderer

  @Before
  fun setUp() {
    vulkanManager = mockk(relaxUnitFun = true)
    mockImage = mockk(relaxed = true)
    widgetRenderer = MapboxVkWidgetRenderer(bitmapConverter = { mockImage })
  }

  @Test
  fun `syncToNative uploads image and transform once for unchanged widget`() {
    val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
    val widget = BitmapWidget(
      bitmap = bitmap,
      originalPosition = WidgetPosition {
        horizontalAlignment = WidgetPosition.Horizontal.LEFT
        verticalAlignment = WidgetPosition.Vertical.TOP
        offsetX = 10f
        offsetY = 5f
      }
    )

    widgetRenderer.onSurfaceChanged(800, 600)
    widgetRenderer.addWidget(widget)
    assertTrue(widgetRenderer.hasWidgets())

    widgetRenderer.syncToNative(vulkanManager)
    widgetRenderer.syncToNative(vulkanManager)

    // Left/Top: center = (offsetX + w/2, offsetY + h/2) = (30, 15)
    verify(exactly = 1) { vulkanManager.setWidgetImage(1L, mockImage) }
    verify(exactly = 1) { vulkanManager.setWidgetTransform(1L, 30f, 15f, 40f, 20f, 0f) }
  }

  @Test
  fun `rotation updates transform without re-uploading image`() {
    val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
    val widget = BitmapWidget(
      bitmap = bitmap,
      originalPosition = WidgetPosition {
        horizontalAlignment = WidgetPosition.Horizontal.CENTER
        verticalAlignment = WidgetPosition.Vertical.CENTER
      }
    )

    widgetRenderer.onSurfaceChanged(800, 600)
    widgetRenderer.addWidget(widget)
    widgetRenderer.syncToNative(vulkanManager)

    widget.setRotation(45f)
    widgetRenderer.syncToNative(vulkanManager)

    verify(exactly = 1) { vulkanManager.setWidgetImage(1L, mockImage) }
    verifyOrder {
      vulkanManager.setWidgetTransform(1L, 400f, 300f, 40f, 20f, 0f)
      vulkanManager.setWidgetTransform(1L, 400f, 300f, 40f, 20f, 45f)
    }
  }

  @Test
  fun `surface resize updates transform without re-uploading image`() {
    val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
    val widget = BitmapWidget(
      bitmap = bitmap,
      originalPosition = WidgetPosition {
        horizontalAlignment = WidgetPosition.Horizontal.RIGHT
        verticalAlignment = WidgetPosition.Vertical.BOTTOM
        offsetX = -10f
        offsetY = -5f
      }
    )

    widgetRenderer.onSurfaceChanged(800, 600)
    widgetRenderer.addWidget(widget)
    widgetRenderer.syncToNative(vulkanManager)

    widgetRenderer.onSurfaceChanged(1000, 500)
    widgetRenderer.syncToNative(vulkanManager)

    verify(exactly = 1) { vulkanManager.setWidgetImage(1L, mockImage) }
    verifyOrder {
      // 800 - 20 - 10 = 770, 600 - 10 - 5 = 585
      vulkanManager.setWidgetTransform(1L, 770f, 585f, 40f, 20f, 0f)
      // 1000 - 20 - 10 = 970, 500 - 10 - 5 = 485
      vulkanManager.setWidgetTransform(1L, 970f, 485f, 40f, 20f, 0f)
    }
  }

  @Test
  fun `updateBitmap re-uploads image and updates transform`() {
    val firstBitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
    val secondBitmap = Bitmap.createBitmap(60, 30, Bitmap.Config.ARGB_8888)
    val widget = BitmapWidget(
      bitmap = firstBitmap,
      originalPosition = WidgetPosition {
        horizontalAlignment = WidgetPosition.Horizontal.LEFT
        verticalAlignment = WidgetPosition.Vertical.TOP
      }
    )

    widgetRenderer.onSurfaceChanged(800, 600)
    widgetRenderer.addWidget(widget)
    widgetRenderer.syncToNative(vulkanManager)

    widget.updateBitmap(secondBitmap)
    widgetRenderer.syncToNative(vulkanManager)

    verify(exactly = 2) { vulkanManager.setWidgetImage(1L, mockImage) }
    verifyOrder {
      vulkanManager.setWidgetTransform(1L, 20f, 10f, 40f, 20f, 0f)
      vulkanManager.setWidgetTransform(1L, 30f, 15f, 60f, 30f, 0f)
    }
  }

  @Test
  fun `removeWidget queues native removal even when no widgets remain`() {
    val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
    val widget = BitmapWidget(bitmap = bitmap)

    widgetRenderer.onSurfaceChanged(800, 600)
    widgetRenderer.addWidget(widget)
    widgetRenderer.syncToNative(vulkanManager)

    assertTrue(widgetRenderer.removeWidget(widget))
    assertFalse(widgetRenderer.hasWidgets())

    widgetRenderer.syncToNative(vulkanManager)
    verify(exactly = 1) { vulkanManager.removeWidget(1L) }
  }

  @Test
  fun `cleanUpAllWidgets clears native widgets`() {
    val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
    widgetRenderer.onSurfaceChanged(800, 600)
    widgetRenderer.addWidget(BitmapWidget(bitmap = bitmap))
    widgetRenderer.syncToNative(vulkanManager)

    widgetRenderer.cleanUpAllWidgets()
    assertFalse(widgetRenderer.hasWidgets())

    widgetRenderer.syncToNative(vulkanManager)
    verify(exactly = 1) { vulkanManager.clearWidgets() }
  }

  @Test
  fun `resetNativeSyncState re-uploads active widgets on next sync`() {
    val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
    widgetRenderer.onSurfaceChanged(800, 600)
    widgetRenderer.addWidget(BitmapWidget(bitmap = bitmap))
    widgetRenderer.syncToNative(vulkanManager)

    widgetRenderer.resetNativeSyncState()
    widgetRenderer.syncToNative(vulkanManager)

    verify(exactly = 2) { vulkanManager.setWidgetImage(1L, mockImage) }
    verify(exactly = 2) { vulkanManager.setWidgetTransform(1L, 20f, 10f, 40f, 20f, 0f) }
  }

  @Test
  fun `adding same widget twice registers it only once`() {
    val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
    val widget = BitmapWidget(bitmap = bitmap)
    widgetRenderer.onSurfaceChanged(800, 600)
    widgetRenderer.addWidget(widget)
    widgetRenderer.addWidget(widget)
    widgetRenderer.syncToNative(vulkanManager)

    verify(exactly = 1) { vulkanManager.setWidgetImage(1L, mockImage) }
    verify(exactly = 1) { vulkanManager.setWidgetTransform(1L, 20f, 10f, 40f, 20f, 0f) }
  }

  @Test
  fun `non-bitmap widget logs warning once and is skipped`() {
    mockkStatic("com.mapbox.maps.MapboxLogger")
    try {
      every { logW(any(), any()) } returns Unit
      val customRenderer = mockk<WidgetRenderer>(relaxed = true)
      val customWidget = mockk<Widget>(relaxed = true)
      every { customWidget.renderer } returns customRenderer

      widgetRenderer.onSurfaceChanged(800, 600)
      widgetRenderer.addWidget(customWidget)
      widgetRenderer.syncToNative(vulkanManager)
      widgetRenderer.syncToNative(vulkanManager)

      verify(exactly = 1) { logW("MapboxVkWidgetRenderer", any()) }
      verify(exactly = 0) { vulkanManager.setWidgetImage(any(), any()) }
      verify(exactly = 0) { vulkanManager.setWidgetTransform(any(), any(), any(), any(), any(), any()) }
    } finally {
      unmockkStatic("com.mapbox.maps.MapboxLogger")
    }
  }

  @Test
  fun `updateBitmap followed by recycling old bitmap blocks until conversion completes`() {
    val bitmapA = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
    val bitmapB = Bitmap.createBitmap(60, 30, Bitmap.Config.ARGB_8888)
    val widget = BitmapWidget(bitmap = bitmapA)

    val enteredConverter = CountDownLatch(1)
    val allowConverterToFinish = CountDownLatch(1)
    val sawRecycledDuringConvert = AtomicBoolean(false)

    val blockingRenderer = MapboxVkWidgetRenderer(
      bitmapConverter = { bmp ->
        if (bmp === bitmapA) {
          enteredConverter.countDown()
          assertTrue(allowConverterToFinish.await(5, TimeUnit.SECONDS))
          sawRecycledDuringConvert.set(bmp.isRecycled)
        }
        mockImage
      }
    )
    blockingRenderer.onSurfaceChanged(800, 600)
    blockingRenderer.addWidget(widget)

    val appThread = Thread {
      assertTrue(enteredConverter.await(5, TimeUnit.SECONDS))
      widget.updateBitmap(bitmapB)
      bitmapA.recycle()
    }
    val renderThread = Thread {
      blockingRenderer.syncToNative(vulkanManager)
    }

    appThread.start()
    renderThread.start()
    assertTrue(enteredConverter.await(5, TimeUnit.SECONDS))
    // Give appThread a chance to block on BitmapWidgetRenderer.lock in updateBitmap(bitmapB)
    Thread.sleep(50)
    assertFalse(bitmapA.isRecycled)
    allowConverterToFinish.countDown()

    renderThread.join(5000)
    appThread.join(5000)

    assertFalse(sawRecycledDuringConvert.get())
    assertTrue(bitmapA.isRecycled)
    verify(exactly = 1) { vulkanManager.setWidgetImage(1L, mockImage) }
  }

  @Test
  fun `recycled bitmap is skipped safely without crashing`() {
    val recycledBitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
    val freshBitmap = Bitmap.createBitmap(50, 25, Bitmap.Config.ARGB_8888)
    val widget = BitmapWidget(bitmap = recycledBitmap)
    recycledBitmap.recycle()

    widgetRenderer.onSurfaceChanged(800, 600)
    widgetRenderer.addWidget(widget)
    widgetRenderer.syncToNative(vulkanManager)

    verify(exactly = 0) { vulkanManager.setWidgetImage(any(), any()) }
    verify(exactly = 0) { vulkanManager.setWidgetTransform(any(), any(), any(), any(), any(), any()) }

    widget.updateBitmap(freshBitmap)
    widgetRenderer.syncToNative(vulkanManager)

    verify(exactly = 1) { vulkanManager.setWidgetImage(1L, mockImage) }
    verify(exactly = 1) { vulkanManager.setWidgetTransform(1L, 25f, 12.5f, 50f, 25f, 0f) }
  }
}