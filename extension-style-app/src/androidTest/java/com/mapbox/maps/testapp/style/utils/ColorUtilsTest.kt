package com.mapbox.maps.testapp.style.utils

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mapbox.maps.extension.style.expressions.dsl.generated.rgba
import com.mapbox.maps.extension.style.utils.ColorUtils
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.text.DecimalFormat
import java.text.NumberFormat
import java.util.Locale

/**
 * Checks [ColorUtils] alpha conversion against the platform number formatter for every alpha value.
 *
 * Unit tests run on the host JVM, where `java.text` is not backed by ICU as it is on a device.
 */
@RunWith(AndroidJUnit4::class)
class ColorUtilsTest {

  private fun referenceAlphaString(alpha: Int): String = referenceAlphaString(alpha / 255.0)

  private fun referenceAlphaString(alpha: Double): String {
    val decimalFormat = NumberFormat.getNumberInstance(Locale.US) as DecimalFormat
    decimalFormat.applyPattern("#.########")
    return decimalFormat.format(alpha)
  }

  @Test
  fun rgbaExpressionToColorString_alphaRounding() {
    // An alpha with 9 fraction digits that ends in 5 is halfway between two 8-digit values.
    val halfwayAlphas = List(1000) { ((1_234_567L + it * 9_973L) * 10 + 5) / 1e9 }
    val alphas = List(256) { it / 255.0 } + halfwayAlphas
    alphas.forEach { alpha ->
      val expression = rgba {
        literal(1.0)
        literal(2.0)
        literal(3.0)
        literal(alpha)
      }
      assertEquals(
        "rgba(1, 2, 3, ${referenceAlphaString(alpha)})",
        ColorUtils.rgbaExpressionToColorString(expression)
      )
    }
  }

  @Test
  fun colorToRgbaString_allAlphaValues() {
    repeat(256) { value ->
      assertEquals(
        "rgba(${255 - value}, $value, $value, ${referenceAlphaString(value)})",
        ColorUtils.colorToRgbaString(Color.argb(value, 255 - value, value, value))
      )
    }
  }

  @Test
  fun colorIntToRgbaExpression_allAlphaValues() {
    repeat(256) { value ->
      val expected = rgba {
        literal(value.toLong())
        literal(value.toLong())
        literal(value.toLong())
        literal(referenceAlphaString(value).toDouble())
      }
      assertEquals(
        expected.toString(),
        ColorUtils.colorIntToRgbaExpression(Color.argb(value, value, value, value)).toString()
      )
    }
  }
}