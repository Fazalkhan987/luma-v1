package dev.luma.gallery

import kotlin.math.*

internal data class MovieSource(
    val uri: String, val name: String, val duration: Long, val width: Int = 0, val height: Int = 0,
    val hasAudio: Boolean = false, val bitrate: Int = 0, val fps: Float = 30f
)

internal enum class CutStyle { Cut, Black, White, Zoom }
internal data class Caption(val text: String = "", val y: Float = -.7f, val size: Float = .07f, val color: Int = -1)
internal data class MusicTrack(val source: MovieSource, val start: Long = 0, val gain: Float = .35f)

internal data class Segment(
    val source: MovieSource, val from: Long = 0, val to: Long = source.duration,
    val speed: Float = 1f, val gain: Float = 1f, val filter: Look = Look.Original,
    val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f,
    val title: Caption = Caption(), val transition: CutStyle = CutStyle.Cut, val fadeMs: Long = 600
) {
    val length get() = ((to-from)/speed.toDouble()).roundToLong().coerceAtLeast(1)

    // Positive Y moves the crop downward. Top and bottom are converted to GL coordinates at render time.
    fun crop(aspect: Float): CropBox {
        val original = source.width.toFloat()/source.height
        val w = min(1f,aspect/original)/zoom
        val h = min(1f,original/aspect)/zoom
        val left = (1-w)*(1+x)/2
        val top = (1-h)*(1+y)/2
        return CropBox(left,top,left+w,top+h)
    }
}

internal data class VideoProject(
    val clips: List<Segment>, val aspect: Float = clips.first().source.run { width.toFloat()/height },
    val music: MusicTrack? = null, val maxShortEdge: Int = 0, val highQuality: Boolean = true
) {
    val starts = clips.runningFold(0L) { total,item -> total+item.length }
    val duration get() = starts.last()
    fun indexAt(ms: Long) = (starts.binarySearch(ms).let { if (it >= 0) it else -it-2 }).coerceIn(clips.indices)
    fun update(i: Int, clip: Segment) = copy(clips = clips.toMutableList().apply { set(i,clip) })
    fun split(ms: Long): VideoProject? {
        val i = indexAt(ms)
        val old = clips[i]
        val point = old.from+((ms-starts[i])*old.speed.toDouble()).roundToLong()
        if (point-old.from < 200 || old.to-point < 200) return null
        return copy(clips = clips.toMutableList().apply {
            set(i,old.copy(to = point,transition = CutStyle.Cut))
            add(i+1,old.copy(from = point))
        })
    }
    fun moved(from: Int,to: Int) = copy(clips = clips.toMutableList().apply { add(to,removeAt(from)) })
    fun removed(i: Int) = if (clips.size == 1) this else copy(clips = clips.filterIndexed { n,_ -> n != i })

    // Preserve the canvas resolution when clips are reordered or trimmed.
    val canvas: Pair<Int,Int> get() {
        val source = clips.maxBy { it.source.width.toLong()*it.source.height }.source
        val w = min(source.width.toFloat(),source.height*aspect)
        val h = w/aspect
        val factor = if (maxShortEdge == 0) 1f else min(1f,maxShortEdge/min(w,h))
        fun even(size: Float) = ((size*factor/2).roundToInt()*2).coerceAtLeast(2)
        return even(w) to even(h)
    }
    val targetBitrate: Int get() {
        val (w,h) = canvas
        val fps = clips.maxOf { it.source.fps*it.speed }.coerceIn(24f,120f)
        val target = w.toDouble()*h*fps*(if (highQuality) .24 else .12)
        return max(target,if (highQuality && maxShortEdge == 0) clips.maxOf { it.source.bitrate }.toDouble() else 0.0)
            .coerceIn(1_500_000.0,100_000_000.0).toInt()
    }

    // A dip is centered at a boundary. Adjacent transitions cannot overlap on a short clip.
    fun transitionAt(ms: Long): Pair<CutStyle,Float> {
        val index = indexAt(ms)
        for (i in index-1..index) {
            if (i < 0 || i >= clips.lastIndex) continue
            val item = clips[i]
            if (item.transition == CutStyle.Cut) continue
            val half = minOf(item.fadeMs, item.length,clips[i+1].length)/2f
            val amount = 1-abs(ms-starts[i+1])/half
            if (amount > 0) return item.transition to amount*amount*(3-2*amount)
        }
        return CutStyle.Cut to 0f
    }
}

internal class VideoHistory(first: VideoProject) {
    var value = first
        private set
    private val past = ArrayDeque<VideoProject>()
    private val future = ArrayDeque<VideoProject>()
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    fun commit(project: VideoProject) {
        if (project == value) return
        if (past.size == 80) past.removeFirst()
        past.addLast(value)
        value = project
        future.clear()
    }
    fun step(redo: Boolean) {
        val from = if (redo) future else past
        if (from.isEmpty()) return
        (if (redo) past else future).addLast(value)
        value = from.removeLast()
    }
}

internal fun movieTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0)/1000
    return "%02d:%02d.%d".format(seconds/60,seconds%60,ms.coerceAtLeast(0)/100%10)
}
