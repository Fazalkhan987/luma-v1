package dev.luma.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns as C
import android.util.Size
import com.google.crypto.tink.StreamingAead
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.*
import java.security.MessageDigest
import java.util.UUID

internal data class PrivateItem(
    val id: String, val original: String, val name: String, val mime: String,
    val path: String, val time: Long, val length: Long, val digest: String, val pending: Boolean
) {
    val video get() = mime.startsWith("video/")
    val uri: Uri get() = Uri.parse(original)
}

internal class VaultStore(context: Context,private val root: File,private val cipher: StreamingAead) {
    private val resolver = context.contentResolver
    private fun dir(id: String) = File(root,id)
    private fun aad(id: String,part: String) = "Luma/1/$id/$part".toByteArray()

    private fun stream(folder: File,id: String,part: String): InputStream {
        val file = File(folder,part).inputStream()
        try { return cipher.newDecryptingStream(file,aad(id,part)) }
        catch (e: Exception) { file.close(); throw e }
    }
    fun input(item: PrivateItem,part: String = "media") = stream(dir(item.id),item.id,part)

    fun channel(item: PrivateItem): java.nio.channels.SeekableByteChannel {
        val channel = File(dir(item.id),"media").inputStream().channel
        try { return cipher.newSeekableDecryptingChannel(channel,aad(item.id,"media")) }
        catch (e: Exception) { channel.close(); throw e }
    }

    private fun output(folder: File,id: String,part: String): OutputStream {
        val file = File(folder,part).outputStream()
        try { return cipher.newEncryptingStream(file,aad(id,part)) }
        catch (e: Exception) { file.close(); throw e }
    }

    private fun metadata(folder: File,id: String): PrivateItem {
        val json = stream(folder,id,"index").bufferedReader().use { JSONObject(it.readText()) }
        return PrivateItem(id,json.getString("original"),json.getString("name"),json.getString("mime"),
            json.getString("path"),json.getLong("time"),json.getLong("length"),json.getString("digest"),
            !File(folder,"confirmed").exists())
    }

    fun list(): Pair<List<PrivateItem>,Int> {
        var damaged = 0
        val items = root.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.mapNotNull {
            try { metadata(it,it.name) } catch (_: Exception) { damaged++; null }
        }
        return items.sortedByDescending { it.time } to damaged
    }

    private suspend fun transfer(input: InputStream,output: OutputStream? = null): Pair<Long,String> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128*1024)
        val context = currentCoroutineContext()
        var count = 0L
        input.use {
            while (true) {
                context.ensureActive()
                val n = it.read(buffer)
                if (n < 0) break
                digest.update(buffer,0,n)
                output?.write(buffer,0,n)
                count += n
            }
        }
        return count to android.util.Base64.encodeToString(digest.digest(),android.util.Base64.NO_WRAP)
    }

    private fun original(uri: Uri) = checkNotNull(resolver.openInputStream(uri))
    private fun matches(item: PrivateItem,mark: Pair<Long,String>) =
        mark.first == item.length && mark.second == item.digest

    suspend fun verify(item: PrivateItem) {
        check(matches(item,transfer(input(item)))) { "Vault copy verification failed" }
        check(matches(item,transfer(original(item.uri)))) { "Public file has changed" }
    }

    // The public original stays intact until every item has been read back and verified.
    suspend fun stage(media: Media): PrivateItem {
        check(!media.trashed && media.uri.authority == MediaStore.AUTHORITY)
        val id = UUID.randomUUID().toString()
        val temp = dir(".$id")
        check(temp.mkdir())
        try {
            val mark = output(temp,id,"media").use { transfer(original(media.uri),it) }
            check(mark.first > 0 && (media.bytes <= 0 || media.bytes == mark.first))
            val data = JSONObject().put("original",media.key).put("name",media.name).put("mime",media.mime)
                .put("path",media.folder).put("time",media.time).put("length",mark.first).put("digest",mark.second)
            output(temp,id,"index").use { it.write(data.toString().toByteArray()) }
            try {
                val bitmap = resolver.loadThumbnail(media.uri,Size(384,384),null)
                output(temp,id,"thumb").use { bitmap.compress(Bitmap.CompressFormat.JPEG,88,it) }
            } catch (_: Exception) {
                // Thumbnail generation can be unsupported by the device codec.
                File(temp,"thumb").delete()
            }
            for (part in listOf("media","index")) RandomAccessFile(File(temp,part),"rw").use { it.fd.sync() }
            val record = metadata(temp,id)
            check(matches(record,transfer(stream(temp,id,"media"))))
            currentCoroutineContext().ensureActive()
            check(temp.renameTo(dir(id)))
            return record
        } finally {
            temp.listFiles()?.forEach { it.delete() }
            temp.delete()
        }
    }

    private fun insert(item: PrivateItem): Uri {
        val base = if (item.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val fallback = if (item.video) "Movies/Luma/" else "Pictures/Luma/"
        val path = item.path.takeIf { p -> !p.contains("..") && p.substringBefore('/') in
            setOf("Pictures","Movies","DCIM","Download") } ?: fallback
        fun create(location: String) = resolver.insert(base,ContentValues().apply {
            put(C.DISPLAY_NAME,item.name)
            put(C.RELATIVE_PATH,location)
            put(C.DATE_TAKEN,item.time)
            put(C.MIME_TYPE,item.mime)
            put(C.IS_PENDING,1)
        })
        return checkNotNull(try { create(path) } catch (_: IllegalArgumentException) { create(fallback) })
    }

    // Do not discard the encrypted file until Android has published a verified copy.
    suspend fun restore(item: PrivateItem): Uri {
        if (item.pending) {
            val accessible = try { matches(item,transfer(original(item.uri))) }
                catch (_: IOException) { false } catch (_: SecurityException) { false }
            if (accessible) return item.uri
        }
        val uri = insert(item)
        var published = false
        try {
            val mark = checkNotNull(resolver.openOutputStream(uri)).use { transfer(input(item),it) }
            check(matches(item,mark) && matches(item,transfer(original(uri))))
            currentCoroutineContext().ensureActive()
            check(resolver.update(uri,ContentValues().apply { put(C.IS_PENDING,0) },null,null) == 1)
            published = true
            return uri
        } finally {
            if (!published) resolver.delete(uri,null,null)
        }
    }

    fun finishRestore(item: PrivateItem) {
        val folder = dir(item.id)
        // Keep the index until the private payload is gone.
        for (part in listOf("media","thumb","confirmed","index")) {
            val file = File(folder,part)
            if (file.exists()) check(file.delete())
        }
        check(folder.delete())
    }

    companion object {
        fun confirm(root: File,id: String) {
            val folder = File(root,id)
            if (folder.isDirectory) File(folder,"confirmed").createNewFile()
        }
    }
}
