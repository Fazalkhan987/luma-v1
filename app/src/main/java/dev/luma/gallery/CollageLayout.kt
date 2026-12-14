package dev.luma.gallery

import kotlin.math.*

internal enum class CollageLayout(val title: String) {
    Grid("Grid"), Feature("Left focus"), Cover("Top focus"), Rows("Rows"), Columns("Columns")
}

internal data class TileBounds(val x: Float, val y: Float, val w: Float, val h: Float) {
    fun contains(px: Float, py: Float) = px in x..x+w && py in y..y+h
}

internal data class CollageStyle(
    val layout: CollageLayout = CollageLayout.Grid,
    val aspect: Float = 1f,
    val gap: Float = .016f,
    val rounding: Float = .08f,
    val background: Int = -1
) {
    // Distribute any remainder over the first rows instead of leaving blank cells.
    fun cells(count: Int, width: Float, height: Float): List<TileBounds> {
        if (count == 0) return emptyList()
        val space = gap * min(width,height)
        val result = mutableListOf<TileBounds>()
        fun grid(n: Int, left: Float, top: Float, w: Float, h: Float, rows: Int) {
            val rowH = (h - (rows-1)*space)/rows
            repeat(rows) { row ->
                val columns = n/rows + if (row < n%rows) 1 else 0
                val cellW = (w - (columns-1)*space)/columns
                repeat(columns) { col ->
                    result += TileBounds(left + col*(cellW+space),top + row*(rowH+space),cellW,rowH)
                }
            }
        }
        val w = width - 2*space
        val h = height - 2*space
        val rows = sqrt(count.toFloat()).roundToInt()
        when {
            count == 1 -> grid(1,space,space,w,h,1)
            layout == CollageLayout.Feature -> {
                val lead = (w-space)*.56f
                result += TileBounds(space,space,lead,h)
                grid(count-1,lead+2*space,space,w-lead-space,h,ceil((count-1)/2f).toInt())
            }
            layout == CollageLayout.Cover -> {
                val lead = (h-space)*.56f
                result += TileBounds(space,space,w,lead)
                grid(count-1,space,lead+2*space,w,h-lead-space,ceil((count-1)/3f).toInt())
            }
            layout == CollageLayout.Rows -> grid(count,space,space,w,h,count)
            layout == CollageLayout.Columns -> grid(count,space,space,w,h,1)
            else -> grid(count,space,space,w,h,rows)
        }
        return result
    }
}

internal data class Framing(
    val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f,
    val turns: Int = 0, val mirrored: Boolean = false, val fit: Boolean = false
) {
    fun placement(cell: TileBounds, width: Int, height: Int): Placement {
        val w = if (turns % 2 == 0) width else height
        val h = if (turns % 2 == 0) height else width
        val scale = zoom * if (fit) min(cell.w/w,cell.h/h) else max(cell.w/w,cell.h/h)
        return Placement(scale,w*scale,h*scale,max(0f,(w*scale-cell.w)/2),max(0f,(h*scale-cell.h)/2))
    }

    fun gesture(cell: TileBounds, width: Int, height: Int, factor: Float, dx: Float, dy: Float): Framing {
        val next = copy(zoom = (zoom * factor).coerceIn(1f,5f))
        val pos = next.placement(cell,width,height)
        fun shift(value: Float, delta: Float, room: Float) =
            if (room < .01f) 0f else (value + delta / room).coerceIn(-1f,1f)
        return next.copy(x = shift(x,dx,pos.panX),y = shift(y,dy,pos.panY))
    }
}

internal data class Placement(val scale: Float, val w: Float, val h: Float, val panX: Float, val panY: Float)

internal fun outputSize(edge: Int, aspect: Float) =
    if (aspect >= 1f) edge to (edge/aspect).roundToInt().coerceAtLeast(1)
    else (edge*aspect).roundToInt().coerceAtLeast(1) to edge
