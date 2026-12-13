package com.mapbox.maps.renderer

import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.EGLSurface
import android.view.TextureView
import com.mapbox.bindgen.ExpectedFactory
import com.mapbox.common.MapboxThread
import com.mapbox.common.SettingsService
import com.mapbox.common.SettingsServiceFactory
import com.mapbox.maps.ContextMode
import com.mapbox.maps.RenderBackendType
import com.mapbox.maps.logE
import com.mapbox.maps.logI
import com.mapbox.maps.logW
import com.mapbox.maps.module.TelemetryEvent
import com.mapbox.maps.shadows.ShadowLogThrottler
import com.mapbox.maps.shadows.ShadowSettingsService
import com.mapbox.maps.shadows.ShadowSettingsServiceFactory
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
  shadows = [
    ShadowLogThrottler::class,
    ShadowSurfaceWrapper::class,
    ShadowSettingsServiceFactory::class,
    ShadowSettingsService::class
  ]
)
internal class RendererTelemetryEventsTest {

  private val vulkanCounter = mockk<TelemetryEvent>(relaxed = true)
  private val openGlCounter = mockk<TelemetryEvent>(relaxed = true)

  @Before
  fun setUp() {
    mockkStatic("com.mapbox.maps.MapboxLogger")
    every { logE(any(), any()) } just Runs
    every { logI(any(), any()) } just Runs
    every { logW(any(), any()) } just Runs
    mockkStatic(SettingsServiceFactory::class)
    every { SettingsServiceFactory.getInstance(any()) } returns mockk<SettingsService> {
      every { get(any(), any()) } answers { ExpectedFactory.createValue(secondArg()) }
    }
    EGL14.EGL_NO_CONTEXT = mockk<EGLContext>()
    EGL14.EGL_NO_SURFACE = mockk<EGLSurface>()
    EGL14.EGL_NO_DISPLAY = mockk()
    mockkObject(RendererTelemetryEvents)
    every { RendererTelemetryEvents.vulkan } returns vulkanCounter
    every { RendererTelemetryEvents.openGl } returns openGlCounter
    mockkObject(MapboxRenderer.Companion)
  }

  @After
  fun tearDown() {
    unmockkAll()
  }

  @Test
  fun surfaceRendererVulkanIncrementsVulkanCounter() {
    every { MapboxRenderer.supportedRenderBackend } returns RenderBackendType.VULKAN
    createSurfaceRenderer()
    verify(exactly = 1) { vulkanCounter.increment() }
    verify(exactly = 0) { openGlCounter.increment() }
  }

  @Test
  fun surfaceRendererOpenGlIncrementsOpenGlCounter() {
    every { MapboxRenderer.supportedRenderBackend } returns RenderBackendType.OPEN_GL
    createSurfaceRenderer()
    verify(exactly = 1) { openGlCounter.increment() }
    verify(exactly = 0) { vulkanCounter.increment() }
  }

  @Test
  fun textureViewRendererVulkanIncrementsVulkanCounter() {
    every { MapboxRenderer.supportedRenderBackend } returns RenderBackendType.VULKAN
    createTextureViewRenderer()
    verify(exactly = 1) { vulkanCounter.increment() }
    verify(exactly = 0) { openGlCounter.increment() }
  }

  @Test
  fun textureViewRendererOpenGlIncrementsOpenGlCounter() {
    every { MapboxRenderer.supportedRenderBackend } returns RenderBackendType.OPEN_GL
    createTextureViewRenderer()
    verify(exactly = 1) { openGlCounter.increment() }
    verify(exactly = 0) { vulkanCounter.increment() }
  }

  @Test
  fun testOnlyConstructorsDoNotIncrementCounters() {
    MapboxSurfaceRenderer(mockk<MapboxRenderThread>(relaxed = true))
    MapboxTextureViewRenderer(mockk<MapboxRenderThread>(relaxed = true))
    verify(exactly = 0) { vulkanCounter.increment() }
    verify(exactly = 0) { openGlCounter.increment() }
    verify(exactly = 0) { MapboxRenderer.supportedRenderBackend }
  }

  private fun createSurfaceRenderer() = MapboxSurfaceRenderer(
    antialiasingSampleCount = 1,
    contextMode = ContextMode.UNIQUE,
    mapName = "",
    mapboxThread = mockk<MapboxThread>(relaxed = true),
  )

  private fun createTextureViewRenderer() = MapboxTextureViewRenderer(
    textureView = mockk<TextureView>(relaxed = true),
    antialiasingSampleCount = 1,
    contextMode = ContextMode.UNIQUE,
    mapName = "",
    mapboxThread = mockk<MapboxThread>(relaxed = true),
  )
}