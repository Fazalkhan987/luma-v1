package dev.luma.gallery

import java.util.Locale
import kotlin.math.*

internal enum class VideoFit(val label: String) {
    Fit("Fit"), Fill("Fill"), Stretch("Stretch")
}
internal enum class RepeatPolicy(val label: String) {
    Off("Repeat off"), One("Repeat video"), All("Play and repeat all")
}

internal fun playerTime(millis: Long): String {
    val seconds = millis.coerceAtLeast(0)/1000
    return String.format(Locale.ROOT,"%02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
}

internal fun seekBySwipe(position: Long, duration: Long, fraction: Float): Long {
    val span = min(120_000L,duration.coerceAtLeast(0))
    return (position+(fraction*span).roundToLong()).coerceIn(0,duration.coerceAtLeast(0))
}

internal data class VideoBounds(val width: Float,val height: Float,val extraX: Float,val extraY: Float)

// Compute the visible rectangle after rotation. Pan only along axes where
// the picture is larger than the window so a swipe cannot lose the video.
internal fun videoBounds(
    w: Int,h: Int,aspect: Float,quarterTurns: Int,fit: VideoFit,zoom: Float
): VideoBounds {
    if (w < 1 || h < 1) return VideoBounds(0f,0f,0f,0f)
    val original = aspect.takeIf { it > 0 && it.isFinite() } ?: (w.toFloat()/h)
    val ratio = if (quarterTurns%2 == 0) original else 1/original
    val fittedHeight = when (fit) {
        VideoFit.Fit -> min(w/ratio,h.toFloat())
        VideoFit.Fill -> max(w/ratio,h.toFloat())
        VideoFit.Stretch -> h.toFloat()
    }
    val width = (if (fit == VideoFit.Stretch) w.toFloat() else fittedHeight*ratio)*zoom
    val height = fittedHeight*zoom
    return VideoBounds(width,height,max(0f,(width-w)/2),max(0f,(height-h)/2))
}
