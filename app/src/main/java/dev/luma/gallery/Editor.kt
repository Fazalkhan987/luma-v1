package dev.luma.gallery

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import androidx.compose.runtime.Composable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.OutputStream

@Composable
fun Editor(item: Media, vm: GalleryModel, back: ()->Unit) {
    if (item.video) VideoStudio(item,vm,back) else PhotoStudio(item,vm,back)
}

internal suspend fun publish(context: Context, video: Boolean, format: ImageFormat = ImageFormat.PNG,
                            prefix: String = "Luma", write: (OutputStream)->Unit): android.net.Uri {
    val resolver = context.contentResolver
    val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME,"${prefix}_${System.currentTimeMillis()}." + if (video) "mp4" else format.extension)
        put(MediaStore.MediaColumns.MIME_TYPE,if (video) "video/mp4" else format.mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH,if (video) "Movies/Luma/" else "Pictures/Luma/")
        put(MediaStore.MediaColumns.IS_PENDING,1)
    }
    val uri = resolver.insert(collection,values) ?: error("Could not create copy")
    var complete = false
    try {
        checkNotNull(resolver.openOutputStream(uri)).use(write)
        currentCoroutineContext().ensureActive()
        check(resolver.update(uri,ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING,0) },null,null) > 0)
        complete = true
        return uri
    } finally {
        // Only discard an unpublished output created by this operation.
        if (!complete) resolver.delete(uri,null,null)
    }
}
