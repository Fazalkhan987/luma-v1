package dev.luma.gallery

import android.content.*
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns as C
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import java.security.MessageDigest
import java.time.*
import javax.inject.Inject

data class Media(
    val key: String, val name: String, val folder: String, val mime: String,
    val time: Long, val bytes: Long, val duration: Long, val trashed: Boolean,
    val expires: Long, val width: Int, val height: Int
) {
    val video get() = mime.startsWith("video/")
    val uri: Uri get() = Uri.parse(key)
    val day: LocalDate get() = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
    val bucket get() = folder.trimEnd('/').substringAfterLast('/').ifBlank { "Storage" }
}

class MediaRepository @Inject constructor(@ApplicationContext context: Context) {
    private val resolver = context.contentResolver
    private val root = MediaStore.Files.getContentUri("external")
    private val refresh = MutableStateFlow(0)
    fun reload() { refresh.update { it + 1 } }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val library = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        resolver.registerContentObserver(MediaStore.AUTHORITY_URI, true, observer)
        trySend(Unit)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.combine(refresh) { _, _ -> Unit }.debounce(220).mapLatest {
        try { Result.success(read()) }
        catch (e: Exception) { currentCoroutineContext().ensureActive(); Result.failure(e) }
    }.flowOn(Dispatchers.IO)

    private suspend fun read(): List<Media> {
        val modern = Build.VERSION.SDK_INT >= 30
        val fields = mutableListOf(C._ID, C.DISPLAY_NAME, C.RELATIVE_PATH, C.MIME_TYPE,
            C.DATE_TAKEN, C.DATE_ADDED, C.SIZE, C.DURATION, C.WIDTH, C.HEIGHT, C.VOLUME_NAME)
        if (modern) fields.addAll(listOf(C.IS_TRASHED, C.DATE_EXPIRES))
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "media_type IN (1,3) AND is_pending=0")
            if (modern) putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        val result = ArrayList<Media>()
        val task = currentCoroutineContext()
        val cursor = resolver.query(root, fields.toTypedArray(), args, null)
            ?: error("Storage unavailable. Try again.")
        cursor.use {
            while (it.moveToNext()) {
                task.ensureActive()
                val mime = it.getString(3) ?: continue
                val volume = it.getString(10) ?: "external"
                val base = if (mime.startsWith("video/")) MediaStore.Video.Media.getContentUri(volume)
                    else MediaStore.Images.Media.getContentUri(volume)
                val uri = ContentUris.withAppendedId(base, it.getLong(0))
                result.add(Media(uri.toString(), it.getString(1).orEmpty(), it.getString(2).orEmpty(),
                    mime, it.getLong(4).takeIf { date -> date > 0 } ?: it.getLong(5)*1000,
                    it.getLong(6), it.getLong(7), modern && it.getInt(11) == 1,
                    if (modern) it.getLong(12)*1000 else 0, it.getInt(8), it.getInt(9)))
            }
        }
        return result
    }

    suspend fun duplicates(items: List<Media>, progress: (Int,Int) -> Unit): List<List<Media>> =
        withContext(Dispatchers.IO) {
            val candidates = items.filter { it.bytes > 0 }.groupBy { it.bytes }
                .values.filter { it.size > 1 }.flatten()
            val groups = linkedMapOf<String,MutableList<Media>>()
            val buffer = ByteArray(128*1024)
            candidates.forEachIndexed { index, media ->
                ensureActive()
                progress(index + 1, candidates.size)
                val hash = MessageDigest.getInstance("SHA-256")
                val input = resolver.openInputStream(media.uri) ?: error("Could not read ${media.name}")
                var size = 0L
                input.use {
                    while (true) {
                        ensureActive()
                        val n = it.read(buffer)
                        if (n < 0) break
                        size += n
                        hash.update(buffer, 0, n)
                    }
                }
                if (size == media.bytes) groups.getOrPut(hash.digest().contentToString()) { mutableListOf() }.add(media)
            }
            groups.values.filter { it.size > 1 }
        }
}
