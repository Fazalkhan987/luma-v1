package dev.luma.gallery

import android.content.Context
import android.graphics.*
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.min

internal data class CollageTile(val uri: Uri, val frame: Framing = Framing())

internal fun Canvas.drawTile(photo: Bitmap, frame: Framing, cell: TileBounds, rounding: Float) {
    val pos = frame.placement(cell,photo.width,photo.height)
    val cx = cell.x + cell.w/2 + pos.panX * frame.x
    val cy = cell.y + cell.h/2 + pos.panY * frame.y
    val matrix = Matrix().apply {
        setTranslate(-photo.width/2f,-photo.height/2f)
        postRotate(frame.turns*90f)
        postScale(if (frame.mirrored) -pos.scale else pos.scale,pos.scale)
        postTranslate(cx,cy)
    }
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(photo,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
    }
    val radius = rounding * min(cell.w,cell.h)
    save()
    if (frame.fit) clipRect(cx-pos.w/2,cy-pos.h/2,cx+pos.w/2,cy+pos.h/2)
    drawRoundRect(cell.x,cell.y,cell.x+cell.w,cell.y+cell.h,radius,radius,paint)
    restore()
}

internal suspend fun exportCollage(context: Context, tiles: List<CollageTile>, style: CollageStyle,
                                   edge: Int, output: ImageOutput): Uri {
    val (w,h) = outputSize(edge,style.aspect)
    val cells = style.cells(tiles.size,w.toFloat(),h.toFloat())
    val bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(style.background)
        // Hold only one export-resolution source alongside the output.
        tiles.forEachIndexed { i, tile ->
            currentCoroutineContext().ensureActive()
            val source = decodePhoto(context,tile.uri,4096).bitmap
            try { canvas.drawTile(source,tile.frame,cells[i],style.rounding) }
            finally { source.recycle() }
        }
        return output.save(context,bitmap,"Luma_Collage")
    } finally { bitmap.recycle() }
}
