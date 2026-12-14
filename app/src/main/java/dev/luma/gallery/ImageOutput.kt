package dev.luma.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Build
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.OutputStream

internal enum class ImageFormat(val title: String, val extension: String, val mime: String) {
    JPEG("JPEG","jpg","image/jpeg"),
    PNG("PNG","png","image/png"),
    WEBP("WebP","webp","image/webp"),
    WEBP_LOSSLESS("WebP lossless","webp","image/webp");

    val lossy get() = this == JPEG || this == WEBP
}

internal data class ImageOutput(
    val format: ImageFormat = ImageFormat.JPEG,
    val quality: Int = 92,
    val matte: Int = -1
) {
    // All inputs are private, mutable sRGB working copies.
    @Suppress("DEPRECATION")
    fun encode(bitmap: Bitmap, stream: OutputStream) {
        val codec = when (format) {
            ImageFormat.PNG -> Bitmap.CompressFormat.PNG
            ImageFormat.JPEG -> {
                if (bitmap.hasAlpha()) Canvas(bitmap).drawColor(matte,PorterDuff.Mode.DST_OVER)
                Bitmap.CompressFormat.JPEG
            }
            ImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
                else Bitmap.CompressFormat.WEBP
            ImageFormat.WEBP_LOSSLESS -> {
                check(Build.VERSION.SDK_INT >= 30)
                Bitmap.CompressFormat.WEBP_LOSSLESS
            }
        }
        check(bitmap.compress(codec,if (format.lossy) quality else 100,stream)) {
            "Could not encode ${format.title}."
        }
    }

    suspend fun save(context: Context, bitmap: Bitmap, prefix: String): Uri {
        currentCoroutineContext().ensureActive()
        return publish(context,false,format,prefix) { encode(bitmap,it) }
    }
}

@Composable
internal fun OutputControls(output: ImageOutput, showMatte: Boolean, lossyOnly: Boolean = false,
                            autoQuality: Boolean = false, change: (ImageOutput) -> Unit) {
    Strip {
        ImageFormat.entries.filter { (!lossyOnly || it.lossy) && (it != ImageFormat.WEBP_LOSSLESS || Build.VERSION.SDK_INT >= 30) }
            .forEach { format -> Choice(format.title,format == output.format) { change(output.copy(format = format)) } }
    }
    if (output.format.lossy && !autoQuality) {
        Dial("Quality",output.quality.toFloat(),1f..100f,multiplier = 1f) {
            change(output.copy(quality = it.toInt()))
        }
    }
    if (showMatte && output.format == ImageFormat.JPEG) {
        Text("Background for transparent areas")
        Swatches(output.matte) { change(output.copy(matte = it)) }
    }
}
