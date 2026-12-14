package dev.luma.gallery

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal enum class PlayerPanel { Speed, Help, Info, Volume, Brightness }
internal data class Feedback(val text: String,val level: Float? = null)

internal class PlaybackModel(context: Context, initial: Media) : ViewModel() {
    val engine = ExoPlayer.Builder(context.applicationContext).build().apply {
        setAudioAttributes(AudioAttributes.DEFAULT,true)
        setHandleAudioBecomingNoisy(true)
    }

    var media by mutableStateOf(initial)
        private set
    var position by mutableLongStateOf(0L)
        private set
    var duration by mutableLongStateOf(initial.duration.coerceAtLeast(0))
        private set
    var requested by mutableStateOf(true)
        private set
    var buffering by mutableStateOf(true)
        private set
    var ended by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var gain by mutableFloatStateOf(1f)
        private set
    var brightness by mutableFloatStateOf(-1f)
        private set
    var visible by mutableStateOf(true)
    var locked by mutableStateOf(false)
    var fullscreen by mutableStateOf(true)
    var landscape by mutableStateOf(true)
    var repeat by mutableStateOf(RepeatPolicy.Off)
    var panel by mutableStateOf<PlayerPanel?>(null)
    var menu by mutableStateOf(false)
    var feedback by mutableStateOf<Feedback?>(null)
    var touchId by mutableIntStateOf(0)
        private set
    var dragging by mutableStateOf(false)
    var scrubbing by mutableStateOf<Long?>(null)
    var ratio by mutableFloatStateOf(1f)
        private set
    var fit by mutableStateOf(VideoFit.Fit)
        private set
    var rotation by mutableIntStateOf(0)
        private set
    var zoom by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    private var resumed = false
    private var videos = listOf(initial)
    var index by mutableIntStateOf(0)
        private set
    var count by mutableIntStateOf(1)
        private set

    private val listener = object : Player.Listener {
        override fun onVideoSizeChanged(size: VideoSize) {
            if (size.width > 0 && size.height > 0) ratio = size.width*size.pixelWidthHeightRatio/size.height
        }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (resumed && !playWhenReady &&
                (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)) {
                requested = false
                visible = true
            }
        }
        override fun onPlaybackStateChanged(state: Int) {
            buffering = state == Player.STATE_BUFFERING
            if (engine.duration > 0) duration = engine.duration
            if (state == Player.STATE_ENDED) {
                when (repeat) {
                    RepeatPolicy.Off -> {
                        requested = false
                        ended = true
                        position = duration
                        visible = true
                    }
                    RepeatPolicy.One -> replay()
                    RepeatPolicy.All -> if (count > 1) skip(1) else replay()
                }
            }
        }
        override fun onPlayerError(error: PlaybackException) {
            requested = false
            buffering = false
            visible = true
            locked = false
            failure = error.errorCodeName
        }
    }

    init {
        engine.addListener(listener)
        load(initial)
        viewModelScope.launch {
            while (isActive) {
                if (resumed && !ended && engine.isPlaying) position = engine.currentPosition.coerceAtLeast(0)
                delay(if (visible || dragging) 180L else 600L)
            }
        }
    }

    fun playlist(items: List<Media>) {
        val i = items.indexOfFirst { it.key == media.key }
        if (i < 0) return
        videos = items
        index = i
        count = videos.size
    }

    fun foreground(show: Boolean) {
        resumed = show
        engine.playWhenReady = show && requested && !ended
        if (!show) {
            position = engine.currentPosition.coerceAtLeast(0)
            dragging = false
            scrubbing = null
        }
    }

    private fun load(item: Media) {
        media = item
        failure = null
        ended = false
        buffering = true
        position = 0
        duration = item.duration.coerceAtLeast(0)
        ratio = if (item.height > 0 && item.width > 0) item.width.toFloat()/item.height else 1f
        rotation = 0
        resetZoom()
        engine.setMediaItem(MediaItem.fromUri(item.uri))
        engine.prepare()
        engine.playWhenReady = resumed && requested
    }

    fun skip(direction: Int) {
        if (count < 2) return
        index = (index+direction+count)%count
        requested = true
        load(videos[index])
        interact()
    }
    fun retry() {
        requested = true
        load(media)
    }

    fun interact() { touchId++ }
    fun hint(text: String,level: Float? = null) {
        feedback = Feedback(text,level)
        interact()
    }

    fun togglePlay() {
        interact()
        if (ended) replay()
        else {
            requested = !requested
            engine.playWhenReady = resumed && requested
        }
    }

    private fun replay() {
        seek(0)
        requested = true
        engine.playWhenReady = resumed
    }

    fun seek(ms: Long) {
        position = ms.coerceIn(0,duration)
        if (ended) engine.pause()
        ended = false
        scrubbing = null
        engine.seekTo(position)
        interact()
    }

    fun jump(amount: Long) {
        seek(position+amount)
        hint(if (amount > 0) "+10s" else "−10s")
    }

    fun setRate(rate: Float) {
        speed = rate.coerceIn(.25f,3f)
        engine.setPlaybackSpeed(speed)
        interact()
    }
    fun volume(level: Float) {
        gain = level.coerceIn(0f,1f)
        engine.volume = gain
        hint("Volume  ${(gain*100).roundToInt()}%",gain)
    }
    fun light(level: Float) {
        brightness = level.coerceIn(.01f,1f)
        hint("Brightness  ${(brightness*100).roundToInt()}%",brightness)
    }

    fun toggleLock() {
        locked = !locked
        menu = false
        panel = null
        visible = true
        hint(if (locked) "Controls locked" else "Unlocked")
    }

    fun nextFit() {
        fit = VideoFit.entries[(fit.ordinal+1)%VideoFit.entries.size]
        resetZoom()
        hint(fit.label)
    }
    fun rotatePicture() {
        rotation = (rotation+1)%4
        resetZoom()
        hint("Video  ${rotation*90}°")
    }
    fun resetZoom() {
        zoom = 1f
        offset = Offset.Zero
    }
    fun pinch(factor: Float,pan: Offset,center: Offset,w: Int,h: Int) {
        val next = (zoom*factor).coerceIn(1f,5f)
        val pivot = center-Offset(w*.5f,h*.5f)
        val target = pivot+(offset-pivot)*(next/zoom)+pan
        val bounds = videoBounds(w,h,ratio,rotation,fit,next)
        offset = Offset(target.x.coerceIn(-bounds.extraX,bounds.extraX),target.y.coerceIn(-bounds.extraY,bounds.extraY))
        zoom = next
        hint("Zoom  ${(zoom*100).roundToInt()}%")
    }

    override fun onCleared() {
        engine.removeListener(listener)
        engine.release()
    }
}
