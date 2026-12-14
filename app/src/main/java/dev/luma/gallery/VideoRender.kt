@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class)
package dev.luma.gallery

import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever as Metadata
import android.net.Uri
import android.provider.OpenableColumns
import androidx.media3.common.*
import androidx.media3.common.audio.*
import androidx.media3.effect.*
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.*

internal fun readSource(context: Context, uri: Uri, video: Boolean): MovieSource {
    val name = runCatching {
        context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: if (video) "Video" else "Music"
    val probe = Metadata()
    try {
        probe.setDataSource(context,uri)
        fun field(key: Int) = probe.extractMetadata(key)
        val duration = field(Metadata.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val audio = field(Metadata.METADATA_KEY_HAS_AUDIO) == "yes"
        val w = field(Metadata.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val h = field(Metadata.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rotated = (field(Metadata.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0)%180 != 0
        require(duration > 0 && if (video) w > 0 && h > 0 else audio) { "Cannot read the selected track in $name" }
        val count = field(Metadata.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0
        val fps = if (count > 0) count*1000f/duration else 30f
        return MovieSource(uri.toString(),name,duration,if (rotated) h else w,if (rotated) w else h,audio,
            field(Metadata.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0,fps)
    } finally { probe.release() }
}

private fun MovieSource.item(start: Long,end: Long): EditedMediaItem.Builder {
    val clipping = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start)
    if (end < duration) clipping.setEndPositionMs(end)
    val media = MediaItem.Builder().setUri(uri).setClippingConfiguration(clipping.build()).build()
    return EditedMediaItem.Builder(media).setDurationUs(duration*1000)
}

private fun volume(gain: Float): List<AudioProcessor> = if (gain == 1f) emptyList() else
    listOf(GainProcessor(DefaultGainProvider.Builder(gain).build()))

private fun captionEffect(title: Caption,width: Int,height: Int): Effect {
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = title.color
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = min(width,height)*title.size
    }
    val lines = title.text.lines()
    val limit = width*.86f
    val measured = lines.maxOf { text.measureText(it) }
    if (measured > limit) text.textSize *= limit/measured
    val pad = text.textSize*.35f
    val w = ceil(lines.maxOf { text.measureText(it) }+pad*2).toInt().coerceAtLeast(1)
    val h = ceil(text.fontSpacing*lines.size+pad*2).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawRoundRect(0f,0f,w.toFloat(),h.toFloat(),pad,pad,Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() })
    lines.forEachIndexed { i,line -> canvas.drawText(line,w/2f,pad-text.ascent()+i*text.fontSpacing,text) }
    val placement = StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(0f,title.y*(1f-h.toFloat()/height).coerceAtLeast(0f)).build()
    return OverlayEffect(listOf(BitmapOverlay.createStaticBitmapOverlay(bitmap,placement)))
}

private fun VideoProject.joins(): List<Effect> = buildList {
    if (clips.dropLast(1).any { it.transition == CutStyle.Zoom }) {
        add(MatrixTransformation { us ->
            val (style,progress) = transitionAt(us/1000)
            Matrix().apply { if (style == CutStyle.Zoom) setScale(1+progress*.6f,1+progress*.6f) }
        })
    }
    if (clips.dropLast(1).any { it.transition == CutStyle.White || it.transition == CutStyle.Black }) {
        add(RgbMatrix { us,_ ->
            val (style,p) = transitionAt(us/1000)
            val gain = if (style == CutStyle.Black || style == CutStyle.White) 1-p else 1f
            val add = if (style == CutStyle.White) p else 0f
            floatArrayOf(gain,0f,0f,0f, 0f,gain,0f,0f, 0f,0f,gain,0f, add,add,add,1f)
        })
    }
}

internal fun VideoProject.composition(preview: Boolean = false): Composition {
    val (width,height) = canvas
    val scale = if (preview) min(1f,1080f/max(width,height)) else 1f
    val w = (width*scale/2).roundToInt().coerceAtLeast(1)*2
    val h = (height*scale/2).roundToInt().coerceAtLeast(1)*2
    // Transformer.setSpeed synchronizes timestamps with its audio processor.
    // A video-only sequence has no audio clock, even when separate music is present.
    val silent = clips.none { it.source.hasAudio }
    val items = clips.map { segment ->
        val builder = segment.source.item(segment.from,segment.to)
        val videoClock = silent && !preview
        if (videoClock) builder.setRemoveAudio(true)
        if (segment.speed != 1f && !videoClock) builder.setSpeed(object: SpeedProvider {
            override fun getSpeed(timeUs: Long) = segment.speed
            override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
        })
        val video = buildList<Effect> {
            if (videoClock && segment.speed != 1f) add(SpeedChangeEffect(segment.speed))
            val rect = segment.crop(aspect)
            add(Crop(rect.left*2-1,rect.right*2-1,1-rect.bottom*2,1-rect.top*2))
            add(Presentation.createForWidthAndHeight(w,h,Presentation.LAYOUT_STRETCH_TO_FIT))
            if (segment.filter != Look.Original) {
                val a = Adjustments(look = segment.filter).matrix().array
                val matrix = FloatArray(16) { i ->
                    val row = i%4
                    val col = i/4
                    if (col == 3 && row < 3) a[row*5+4]/255f else a[row*5+col]
                }
                add(RgbMatrix { _,_ -> matrix })
            }
            if (segment.title.text.isNotBlank()) add(captionEffect(segment.title,w,h))
        }
        builder.setEffects(Effects(volume(segment.gain),video)).build()
    }
    val sequences = mutableListOf(
        if (!silent) EditedMediaItemSequence.withAudioAndVideoFrom(items)
        else EditedMediaItemSequence.withVideoFrom(items)
    )
    music?.let { track ->
        // Media3's automatic looping can use the unretimed input length. Materialize
        // the soundtrack to the edited duration and clip the final repetition.
        val soundtrack = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        val span = track.source.duration-track.start
        require(span > 0) { "Choose an earlier music start." }
        var remaining = duration
        while (remaining > 0) {
            val length = min(remaining,span)
            soundtrack.addItem(track.source.item(track.start,track.start+length)
                .setRemoveVideo(true).setEffects(Effects(volume(track.gain),emptyList())).build())
            remaining -= length
        }
        sequences += soundtrack.build()
    }
    return Composition.Builder(sequences).setEffects(Effects(emptyList(),joins()))
        .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
}

internal suspend fun renderMovie(
    context: Context, composition: Composition, target: File, bitrate: Int, progress: (Int)->Unit
) = withContext(Dispatchers.Main.immediate) {
    val video = VideoEncoderSettings.Builder().setBitrate(bitrate).build()
    val audio = AudioEncoderSettings.Builder().setBitrate(192000).build()
    val factory = DefaultEncoderFactory.Builder(context).setRequestedVideoEncoderSettings(video)
        .setRequestedAudioEncoderSettings(audio).setEnableFallback(true).build()
    val done = CompletableDeferred<Unit>()
    val transformer = Transformer.Builder(context).setEncoderFactory(factory)
        .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
        .addListener(object: Transformer.Listener {
            override fun onCompleted(composition: Composition,result: ExportResult) {
                if (result.videoFrameCount > 0) done.complete(Unit)
                else done.completeExceptionally(IllegalStateException("No video frames were encoded."))
            }
            override fun onError(composition: Composition,result: ExportResult,e: ExportException) {
                done.completeExceptionally(e)
            }
        }).build()
    try {
        transformer.start(composition,target.absolutePath)
        val holder = ProgressHolder()
        while (!done.isCompleted) {
            if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress)
            delay(180)
        }
        done.await()
    } finally { transformer.cancel() }
}

internal suspend fun exportMovie(context: Context, project: VideoProject,progress: (Int)->Unit): Uri {
    val file = File(context.cacheDir,"luma-movie-${System.nanoTime()}.mp4")
    try {
        val composition = withContext(Dispatchers.Default) { project.composition() }
        renderMovie(context,composition,file,project.targetBitrate,progress)
        progress(100)
        return withContext(Dispatchers.IO) {
            val job = currentCoroutineContext()
            publish(context,true) { out ->
                file.inputStream().buffered().use { input ->
                    val chunk = ByteArray(256*1024)
                    while (true) {
                        job.ensureActive()
                        val n = input.read(chunk)
                        if (n < 0) break
                        out.write(chunk,0,n)
                    }
                }
            }
        }
    } finally { file.delete() }
}
