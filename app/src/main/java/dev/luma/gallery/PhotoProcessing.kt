package dev.luma.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.*

internal data class PhotoInfo(val name: String, val bytes: Long?, val type: String, val width: Int, val height: Int)

internal fun photoInfo(context: Context, uri: Uri): PhotoInfo {
    val resolver = context.contentResolver
    var name = "Photo"
    var size: Long? = null
    var type = "Image"
    try {
        type = resolver.getType(uri)?.substringAfter('/')?.uppercase() ?: type
        resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                if (!it.isNull(1)) size = it.getLong(1).takeIf { n -> n > 0 }
            }
        }
    } catch (_: Exception) { /* Metadata is optional for picker URIs. */ }
    // Ask the same orientation-aware decoder used for export for the unscaled bounds.
    val header = decodePhoto(context,uri,1)
    header.bitmap.recycle()
    return PhotoInfo(name,size,type,header.bounds.width.toInt(),header.bounds.height.toInt())
}

internal data class CompressionSpec(val target: Long? = null, val allowResize: Boolean = true,
                                    val smallerOnly: Boolean = false)

internal data class PhotoTask(val output: ImageOutput, val edge: Int? = null, val resize: ResizeSpec? = null,
                              val compression: CompressionSpec? = null)

internal data class EncodedPhoto(val width: Int, val height: Int, val bytes: Long, val quality: Int?) {
    fun summary(context: Context, source: PhotoInfo) = buildString {
        append("$width × $height px  ·  ${Formatter.formatFileSize(context,bytes)}")
        if (quality != null) append("  ·  Q$quality")
        source.bytes?.let { original ->
            val percent = (100.0 * abs(bytes-original)/original).roundToInt()
            append(when {
                percent == 0 -> "  ·  Similar size"
                bytes < original -> "  ·  $percent% smaller"
                else -> "  ·  $percent% larger"
            })
        }
    }
}

private fun resizedBitmap(context: Context, uri: Uri, info: PhotoInfo, spec: ResizeSpec): Bitmap {
    val plan = spec.plan(info.width,info.height)
    // Decode near the required resolution before drawing into the exact output rectangle.
    val edge = max(plan.photoWidth,plan.photoHeight)
    val source = decodePhoto(context,uri,edge).bitmap
    if (source.width == plan.width && source.height == plan.height &&
        plan.photoWidth == plan.width && plan.photoHeight == plan.height) return source
    try {
        val out = Bitmap.createBitmap(plan.width,plan.height,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (spec.mode == ResizeMode.Pad) canvas.drawColor(spec.background)
        val dest = Rect(plan.left,plan.top,plan.left+plan.photoWidth,plan.top+plan.photoHeight)
        canvas.drawBitmap(source,null,dest,Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    } finally { source.recycle() }
}

private suspend fun encodePhoto(context: Context, uri: Uri, info: PhotoInfo, task: PhotoTask, file: File): EncodedPhoto {
    val target = task.compression?.target
    if (target != null) require(target > 0 && task.output.format.lossy)
    var edge = task.edge
    while (true) {
        currentCoroutineContext().ensureActive()
        val bitmap = task.resize?.let { resizedBitmap(context,uri,info,it) } ?: decodePhoto(context,uri,edge).bitmap
        try {
            var lastQuality = -1
            suspend fun write(quality: Int): Long {
                currentCoroutineContext().ensureActive()
                file.outputStream().use { task.output.copy(quality = quality).encode(bitmap,it) }
                lastQuality = quality
                return file.length()
            }
            val quality = if (target == null) task.output.quality else {
                val allowResize = checkNotNull(task.compression).allowResize
                val match = fittingQuality(target,if (allowResize) 35 else 1,::write)
                if (match == null) {
                    val longest = max(bitmap.width,bitmap.height)
                    check(allowResize && longest > 1) { "Increase the file size limit or allow smaller dimensions." }
                    edge = smallerEdge(longest,file.length(),target)
                    continue
                }
                match
            }
            if (lastQuality != quality) write(quality)
            check(target == null || file.length() <= target) { "Could not meet the file size limit." }
            return EncodedPhoto(bitmap.width,bitmap.height,file.length(),quality.takeIf { task.output.format.lossy })
        } finally { bitmap.recycle() }
    }
}

// Preview and save use the same encoder. Publish only a complete, checked file.
internal suspend fun <T> withEncodedPhoto(context: Context, uri: Uri, info: PhotoInfo, task: PhotoTask,
                                          use: suspend (File,EncodedPhoto) -> T): T {
    val cache = File.createTempFile("luma-output-", ".${task.output.format.extension}",context.cacheDir)
    try {
        val encoded = encodePhoto(context,uri,info,task,cache)
        currentCoroutineContext().ensureActive()
        return use(cache,encoded)
    } finally { cache.delete() }
}

internal suspend fun processPhoto(context: Context, uri: Uri, task: PhotoTask): ImageCopy {
    val info = photoInfo(context,uri)
    val name = info.name.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}_-]"),"_").take(40)
    val suffix = when {
        task.resize != null -> "resized"
        task.compression != null -> "compressed"
        else -> task.output.format.extension
    }
    return withEncodedPhoto(context,uri,info,task) { file,encoded ->
        if (task.compression?.smallerOnly == true) {
            val original = checkNotNull(info.bytes) { "Original file size unavailable. Turn off smaller copies only." }
            check(encoded.bytes < original) { "Copy would not be smaller. Try a lower target or quality." }
        }
        val summary = encoded.summary(context,info)
        val saved = publish(context,false,task.output.format,"Luma_${name}_$suffix") { out ->
            file.inputStream().use { it.copyTo(out) }
        }
        ImageCopy(saved,summary)
    }
}

internal suspend fun convertImage(context: Context, uri: Uri, output: ImageOutput, edge: Int?): Uri =
    processPhoto(context,uri,PhotoTask(output,edge)).uri
