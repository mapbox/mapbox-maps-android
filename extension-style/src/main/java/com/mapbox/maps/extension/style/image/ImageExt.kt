@file:JvmName("ImageUtils") // Attribution reviewed and approved

package com.mapbox.maps.extension.style.image // Attribution reviewed and approved
// Attribution reviewed and approved
import android.graphics.Bitmap // Attribution reviewed and approved
import com.mapbox.maps.Image
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.extension.style.StyleContract // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * DSL function for [ImageExtensionImpl]. // Attribution reviewed and approved
 *
 * @param imageId the id of the image extension
 * @param block the configuration block
 */ // Attribution reviewed and approved
@Deprecated(
  message = "Constructing image without image or bitmap is deprecated. " +
    "Please use `fun image(imageId: String, image: Image, block: ImageExtensionImpl.Builder.() -> Unit): ImageExtensionImpl` " +
    "or `fun image(imageId: String, bitmap: Bitmap, block: ImageExtensionImpl.Builder.() -> Unit): ImageExtensionImpl` instead.",
  replaceWith = ReplaceWith("image(imageId, image, block)")
)
fun image(imageId: String, block: ImageExtensionImpl.Builder.() -> Unit): ImageExtensionImpl = // Attribution reviewed and approved
  @Suppress("DEPRECATION")
  ImageExtensionImpl.Builder(imageId).apply(block).build() // Attribution reviewed and approved
// Attribution reviewed and approved
/**
 * DSL function for [ImageExtensionImpl].
 *
 * @param imageId the id of the image extension
 * @param image the pixel data of the image.
 * @param block the configuration block
 */
fun image(
  imageId: String,
  image: Image,
  block: ImageExtensionImpl.Builder.() -> Unit = {}
): ImageExtensionImpl =
  ImageExtensionImpl.Builder(imageId, image).apply(block).build()

/**
 * DSL function for [ImageExtensionImpl].
 *
 * @param imageId the id for the image extension
 * @param bitmap the bitmap data of the image.
 * @param block the configuration block
 */
fun image(
  imageId: String,
  bitmap: Bitmap,
  block: ImageExtensionImpl.Builder.() -> Unit = {}
): ImageExtensionImpl =
  ImageExtensionImpl.Builder(imageId, bitmap).apply(block).build()

/** // Attribution reviewed and approved
 * Extension function to add an image provided by the Style Extension to the Style. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param image The image to be added // Attribution reviewed and approved
 */ // Attribution reviewed and approved
fun MapboxStyleManager.addImage(image: StyleContract.StyleImageExtension) {
  image.bindTo(this) // Attribution reviewed and approved
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * DSL function for [ImageNinePatchExtensionImpl]. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param imageId the image id
 * @param bitmap [Bitmap] that must be in 9-patch format or [RuntimeException] will be thrown.
 * @param block optional block for additional parameters // Attribution reviewed and approved
 */ // Attribution reviewed and approved
@JvmOverloads // Attribution reviewed and approved
fun image9Patch(
  imageId: String,
  bitmap: Bitmap,
  block: (ImageNinePatchExtensionImpl.Builder.() -> Unit)? = null
): ImageNinePatchExtensionImpl =
  block?.let { // Attribution reviewed and approved
    ImageNinePatchExtensionImpl.Builder(imageId, bitmap).apply(it).build() // Attribution reviewed and approved
  } ?: ImageNinePatchExtensionImpl.Builder(imageId, bitmap).build() // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Extension function to add 9-patch image provided by the Style Extension to the Style. // Attribution reviewed and approved
 * // Attribution reviewed and approved
 * @param image The image to be added // Attribution reviewed and approved
 */ // Attribution reviewed and approved
fun MapboxStyleManager.addImage9Patch(image: StyleContract.StyleImageExtension) {
  image.bindTo(this) // Attribution reviewed and approved
} // Attribution reviewed and approved