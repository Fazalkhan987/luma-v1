@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class)
package dev.luma.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

// ExoPlayer reads only authenticated segments. No decrypted file or content provider is created.
internal class PrivateSource(private val store: VaultStore,private val item: PrivateItem): BaseDataSource(false) {
    private var reader: SeekableByteChannel? = null
    private var remaining = 0L
    override fun getUri(): Uri? = if (reader == null) null else Uri.parse("luma-private:///media")
    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        if (dataSpec.position !in 0..item.length) throw IOException("Invalid position")
        try {
            reader = store.channel(item)
            reader!!.position(dataSpec.position)
            remaining = item.length-dataSpec.position
            if (dataSpec.length != C.LENGTH_UNSET.toLong()) remaining = minOf(remaining,dataSpec.length)
            transferStarted(dataSpec)
            return remaining
        } catch (e: Exception) {
            reader?.close()
            reader = null
            throw IOException("Unable to open private video",e)
        }
    }
    override fun read(buffer: ByteArray,offset: Int,length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val count = checkNotNull(reader).read(ByteBuffer.wrap(buffer,offset,minOf(remaining,length.toLong()).toInt()))
        if (count < 0) throw IOException("Incomplete private video")
        remaining -= count
        bytesTransferred(count)
        return count
    }
    override fun close() {
        val channel = reader ?: return
        reader = null
        try { channel.close() } finally { transferEnded() }
    }
}

private fun readPhoto(store: VaultStore,item: PrivateItem): Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    store.input(item).use { BitmapFactory.decodeStream(it,null,options) }
    options.inJustDecodeBounds = false
    while (maxOf(options.outWidth,options.outHeight)/options.inSampleSize.coerceAtLeast(1) > 3072) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1)*2
    }
    val bitmap = store.input(item).use { checkNotNull(BitmapFactory.decodeStream(it,null,options)) }
    val orientation = runCatching {
        store.input(item).use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION,1) }
    }.getOrDefault(1)
    val matrix = Matrix().apply {
        when (orientation) {
            3,4 -> setRotate(180f)
            5,6 -> setRotate(90f)
            7,8 -> setRotate(-90f)
        }
        if (orientation in setOf(2,4,5,7)) postScale(-1f,1f)
    }
    return if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)
}

@Composable
internal fun VaultPicture(store: VaultStore,item: PrivateItem,thumbnail: Boolean) {
    var photo by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id) {
        photo = withContext(Dispatchers.IO) {
            try {
                if (thumbnail) store.input(item,"thumb").use { BitmapFactory.decodeStream(it) }
                else readPhoto(store,item)
            } catch (_: Exception) { null }
        }
        failed = photo == null
    }
    val image = photo
    when {
        image != null && thumbnail -> Image(image.asImageBitmap(),item.name,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
        image != null -> {
            var zoom by remember { mutableFloatStateOf(1f) }
            var position by remember { mutableStateOf(Offset.Zero) }
            Image(image.asImageBitmap(),item.name,Modifier.fillMaxSize().pointerInput(Unit) {
                detectTransformGestures { _, pan, factor, _ ->
                    zoom = (zoom*factor).coerceIn(1f,5f)
                    val w = size.width*(zoom-1)/2
                    val h = size.height*(zoom-1)/2
                    position = Offset((position.x+pan.x).coerceIn(-w,w),(position.y+pan.y).coerceIn(-h,h))
                }
            }.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = position.x; translationY = position.y })
        }
        failed && thumbnail -> Icon(if (item.video) Icons.Rounded.Movie else Icons.Rounded.Photo,item.name)
        failed -> Text("Preview unavailable. Try unhiding the original.")
        else -> CircularProgressIndicator(Modifier.size(24.dp))
    }
}

@Composable
private fun VaultVideo(store: VaultStore,item: PrivateItem) {
    val context = LocalContext.current
    var error by remember { mutableStateOf(false) }
    val player = remember(item.id) {
        val source = ProgressiveMediaSource.Factory(DataSource.Factory { PrivateSource(store,item) })
            .createMediaSource(MediaItem.Builder().setUri("luma-private:///media").setMimeType(item.mime).build())
        ExoPlayer.Builder(context.applicationContext).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) { error = true }
            })
            setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT,true)
            setHandleAudioBecomingNoisy(true)
            setMediaSource(source)
            prepare()
        }
    }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(factory = { PlayerView(it).apply { this.player = player } },modifier = Modifier.fillMaxSize())
    if (error) Text("Cannot play this file. Try unhiding it.")
}

@Composable
internal fun VaultPreview(store: VaultStore,item: PrivateItem,v: VaultSession,close: ()->Unit) {
    var restore by remember { mutableStateOf(false) }
    Column {
        Text(item.name,Modifier.padding(horizontal = 18.dp,vertical = 8.dp),maxLines = 1,overflow = TextOverflow.Ellipsis)
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black),contentAlignment = Alignment.Center) {
            if (item.video) VaultVideo(store,item) else VaultPicture(store,item,false)
        }
        Button(onClick = { restore = true },modifier = Modifier.padding(16.dp).fillMaxWidth()) { Text("Unhide") }
    }
    if (restore) ConfirmRestore(1,{ restore = false }) { close(); v.unhide(listOf(item)) }
}
