package dev.luma.gallery

import android.graphics.Paint
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.*

private class Viewport(w: Float,h: Float, val frame: Frame) {
    val scale = min(w/frame.width,h/frame.height)
    val left = (w-frame.width*scale)/2
    val top = (h-frame.height*scale)/2
    fun local(position: Offset) = Point((position.x-left)/scale,(position.y-top)/scale)
    fun point(position: Offset) = frame.toSource(local(position))
}

private fun android.graphics.Canvas.guides(box: CropBox,bounds: CropBox,scale: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xa6000000.toInt() }
    drawRect(0f,0f,bounds.width,box.top,paint)
    drawRect(0f,box.bottom,bounds.width,bounds.height,paint)
    drawRect(0f,box.top,box.left,box.bottom,paint)
    drawRect(box.right,box.top,bounds.width,box.bottom,paint)
    paint.color = 0x99ffffff.toInt()
    paint.strokeWidth = 1.5f/scale
    for (i in 1..2) {
        val x = box.left+box.width*i/3
        val y = box.top+box.height*i/3
        drawLine(x,box.top,x,box.bottom,paint)
        drawLine(box.left,y,box.right,y,paint)
    }
    paint.style = Paint.Style.STROKE
    paint.color = android.graphics.Color.WHITE
    paint.strokeWidth = 3f/scale
    drawRect(box.left,box.top,box.right,box.bottom,paint)
    paint.strokeWidth = 8f/scale
    for (x in listOf(box.left,box.right)) for (y in listOf(box.top,box.bottom)) {
        drawLine(x,y,x+sign(box.center.x-x)*min(32f/scale,box.width/3),y,paint)
        drawLine(x,y,x,y+sign(box.center.y-y)*min(32f/scale,box.height/3),paint)
    }
}

@Composable
internal fun PhotoStage(model: StudioModel, compare: Boolean, modifier: Modifier) {
    val source = model.source ?: return
    val original = remember(source) { PhotoEdit(source.bounds) }
    val crop = model.tool == Tool.Crop
    val interactive = model.tool in listOf(Tool.Layers,Tool.Doodle,Tool.Cutout,Tool.Crop)
    Canvas(modifier.pointerInput(model.tool,compare,model.mode,model.saving) {
        if (compare || !interactive || model.saving) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            val initial = model.edit
            val frame = if (crop) original.frame else initial.frame
            val view = Viewport(size.width.toFloat(),size.height.toFloat(),frame)
            val start = view.point(down.position)
            val local = view.local(down.position)
            if (local.x !in 0f..frame.width || local.y !in 0f..frame.height) return@awaitEachGesture
            val sx = if (start.x < initial.crop.center.x) -1 else 1
            val sy = if (start.y < initial.crop.center.y) -1 else 1
            val corner = abs(start.x-if (sx < 0) initial.crop.left else initial.crop.right)*view.scale < 36.dp.toPx() &&
                abs(start.y-if (sy < 0) initial.crop.top else initial.crop.bottom)*view.scale < 36.dp.toPx()
            val drawing = model.tool == Tool.Doodle || model.tool == Tool.Cutout
            if (drawing) model.stroke = listOf(start)
            down.consume()
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.changes.none { it.pressed }) break
                    val pointer = event.changes.first { it.pressed }
                    val p = view.point(pointer.position)
                    when {
                        crop -> {
                            val rect = initial.crop.drag(p.x-start.x,p.y-start.y,
                                if (corner) sx else 0, if (corner) sy else 0,source.bounds)
                            model.change(initial.copy(crop = rect),false)
                        }
                        drawing -> {
                            val delta = p-model.stroke.last()
                            if (hypot(delta.x,delta.y)*view.scale >= 2f &&
                                !(model.tool == Tool.Cutout && model.mode == MaskMode.Wand)) {
                                model.stroke = model.stroke+p
                            }
                        }
                        else -> model.current?.let { layer ->
                            val pan = event.calculatePan()
                            val shift = view.point(pan)-view.point(Offset.Zero)
                            val pos = frame.toFrame(layer.center+shift)
                            val bounded = Point(pos.x.coerceIn(0f,frame.width),pos.y.coerceIn(0f,frame.height))
                            model.setLayer(layer.copy(center = frame.toSource(bounded),
                                scale = (layer.scale*event.calculateZoom()).coerceIn(.05f,6f),
                                angle = (layer.angle+event.calculateRotation()*frame.sx*frame.sy)%360),false)
                        }
                    }
                    event.changes.forEach { it.consume() }
                }
                if (drawing) model.applyStroke() else model.finish()
            } finally { model.stroke = emptyList() }
        }
    }) {
        val edit = model.edit
        val shown = when {
            compare -> original
            crop -> original.copy(tone = edit.tone,layers = edit.layers)
            else -> edit
        }
        val view = Viewport(size.width,size.height,shown.frame)
        val scale = view.scale
        drawIntoCanvas { target ->
            with(target.nativeCanvas) {
                save()
                translate(view.left,view.top)
                scale(scale,scale)
                val frame = shown.frame
                clipRect(0f,0f,frame.width,frame.height)
                drawColor(0xff242831.toInt())
                if (shown.background == 0) {
                    val tile = 10.dp.toPx()/scale
                    val checker = Paint().apply { color = 0xff30353e.toInt() }
                    for (j in 0..(frame.height/tile).toInt()) {
                        for (i in (j%2)..(frame.width/tile).toInt() step 2)
                            drawRect(i*tile,j*tile,(i+1)*tile,(j+1)*tile,checker)
                    }
                }
                drawPhoto(this,if (compare) source else model.preview ?: source,shown,
                    if (!compare && model.tool == Tool.Layers) model.selected else null,scale) { model.images[it.content] }
                if (crop && !compare) guides(edit.crop,source.bounds,scale)
                if (model.stroke.isNotEmpty() && !compare) {
                    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = when {
                            model.tool == Tool.Doodle -> model.ink
                            model.mode == MaskMode.Restore -> 0x9972ffbf.toInt()
                            else -> 0x99ff6578.toInt()
                        }
                    }
                    brush(this,model.stroke.map(frame::toFrame),model.brushSize*model.unit,ink)
                }
                restore()
            }
        }
    }
}
