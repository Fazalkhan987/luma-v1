package dev.luma.gallery

import kotlin.math.*

internal enum class ResizeMode(val title: String) {
    Fit("Fit inside"), Width("Width"), Height("Height"), Percent("Percent"),
    Crop("Crop to fill"), Pad("Add padding"), Stretch("Stretch");

    val needsWidth get() = this != Height && this != Percent
    val needsHeight get() = this != Width && this != Percent
    val canLimit get() = this == Fit || this == Width || this == Height || this == Pad
}

internal data class ResizePlan(
    val width: Int, val height: Int, val left: Int = 0, val top: Int = 0,
    val photoWidth: Int = width, val photoHeight: Int = height
) {
    init {
        require(width in 1..8192 && height in 1..8192 && width.toLong()*height <= 32_000_000L) {
            "Choose a smaller size. The limit is 8192 px per side and 32 megapixels."
        }
    }
}

internal data class ResizeSpec(
    val mode: ResizeMode = ResizeMode.Fit, val width: Int = 1920, val height: Int = 1080,
    val percent: Int = 50, val noEnlarge: Boolean = true, val anchor: Float = .5f, val background: Int = -1
) {
    fun plan(w: Int, h: Int): ResizePlan {
        require(w > 0 && h > 0)
        require(!mode.needsWidth || width in 1..8192) { "Width must be between 1 and 8192 px." }
        require(!mode.needsHeight || height in 1..8192) { "Height must be between 1 and 8192 px." }
        require(mode != ResizeMode.Percent || percent in 1..400) { "Choose a percentage from 1 to 400." }
        if (mode == ResizeMode.Stretch) return ResizePlan(width,height)
        val sx = width.toDouble()/w
        val sy = height.toDouble()/h
        val scale = when (mode) {
            ResizeMode.Width -> sx
            ResizeMode.Height -> sy
            ResizeMode.Percent -> percent/100.0
            ResizeMode.Crop -> max(sx,sy)
            else -> min(sx,sy)
        }.let { if (mode.canLimit && noEnlarge) min(1.0,it) else it }
        val pw = (w*scale).roundToInt().coerceAtLeast(1)
        val ph = (h*scale).roundToInt().coerceAtLeast(1)
        return if (mode == ResizeMode.Crop || mode == ResizeMode.Pad) {
            ResizePlan(width,height,((width-pw)*anchor).roundToInt(),((height-ph)*anchor).roundToInt(),pw,ph)
        } else ResizePlan(pw,ph)
    }
}

// Keep the best quality actually measured under the limit. Encoders can plateau.
internal suspend fun fittingQuality(limit: Long, minimum: Int, measure: suspend (Int) -> Long): Int? {
    if (measure(minimum) > limit) return null
    var best = minimum
    var upper = 100
    while (best < upper) {
        val q = (best + upper + 1) / 2
        if (measure(q) <= limit) best = q else upper = q-1
    }
    return best
}

internal fun smallerEdge(edge: Int, bytes: Long, limit: Long): Int {
    require(edge > 1 && bytes > limit && limit > 0)
    val ratio = (.94 * sqrt(limit.toDouble()/bytes)).coerceIn(.1,.85)
    return (edge * ratio).toInt().coerceIn(1,edge-1)
}
