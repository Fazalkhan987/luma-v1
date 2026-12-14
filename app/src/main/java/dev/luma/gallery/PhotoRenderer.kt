package dev.luma.gallery

import android.content.Context
import android.graphics.*
import android.net.Uri
import kotlinx.coroutines.*
import kotlin.math.*

internal data class SourcePhoto(val bitmap: Bitmap, val bounds: CropBox)

internal fun decodePhoto(context: Context, uri: Uri, edge: Int? = null): SourcePhoto {
    var width = 0
    var height = 0
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) { d,info,_ ->
        width = info.size.width
        height = info.size.height
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        d.isMutableRequired = true
        d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        if (edge != null && max(width,height) > edge) {
            val factor = edge.toFloat()/max(width,height)
            d.setTargetSize(max(1,(width*factor).roundToInt()),max(1,(height*factor).roundToInt()))
        }
    }
    return SourcePhoto(bitmap,CropBox(0f,0f,width.toFloat(),height.toFloat()))
}

internal fun drawPhoto(
    canvas: Canvas, base: SourcePhoto, edit: PhotoEdit,
    selected: Int? = null, pixelScale: Float = 1f, image: (Layer)->Bitmap?
) {
    val frame = edit.frame
    canvas.save()
    canvas.clipRect(0f,0f,frame.width,frame.height)
    if (edit.background != 0) canvas.drawColor(edit.background)
    canvas.translate(frame.center.x,frame.center.y)
    canvas.scale(frame.sx,frame.sy)
    canvas.rotate(edit.quarterTurns*90f)
    canvas.translate(-edit.crop.center.x,-edit.crop.center.y)
    canvas.save()
    with(edit.crop) { canvas.clipRect(left,top,right,bottom) }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    if (edit.tone != Adjustments()) paint.colorFilter = ColorMatrixColorFilter(edit.tone.matrix())
    canvas.drawBitmap(base.bitmap,null,RectF(0f,0f,base.bounds.width,base.bounds.height),paint)
    canvas.restore()
    for (layer in edit.layers) {
        if (!layer.visible) continue
        canvas.save()
        canvas.translate(layer.center.x,layer.center.y)
        canvas.rotate(layer.angle)
        canvas.scale(if (layer.flipped) -layer.scale else layer.scale,layer.scale)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = layer.color
            alpha = (layer.opacity*255).roundToInt()
            textAlign = Paint.Align.CENTER
        }
        val box = when (layer.kind) {
            Kind.Text, Kind.Sticker -> {
                ink.typeface = if (layer.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                ink.textSize = layer.size
                val lines = layer.content.lines()
                val gap = ink.fontSpacing
                val half = lines.maxOf { ink.measureText(it) }/2
                val baseline = -((lines.size-1)*gap + ink.ascent()+ink.descent())/2
                lines.forEachIndexed { i,line -> canvas.drawText(line,0f,baseline+i*gap,ink) }
                RectF(-half,-lines.size*gap/2,half,lines.size*gap/2)
            }
            Kind.Image -> {
                val bitmap = image(layer)
                val halfW = layer.size/2
                val halfH = if (bitmap != null) halfW*bitmap.height/bitmap.width else halfW
                RectF(-halfW,-halfH,halfW,halfH).also {
                    if (bitmap != null) canvas.drawBitmap(bitmap,null,it,ink)
                }
            }
            Kind.Drawing -> {
                brush(canvas,layer.points,layer.size,ink)
                RectF(layer.points.minOf { it.x },layer.points.minOf { it.y },
                    layer.points.maxOf { it.x },layer.points.maxOf { it.y }).apply { inset(-layer.size/2,-layer.size/2) }
            }
        }
        if (layer.id == selected) {
            val unit = 1/(pixelScale*layer.scale)
            val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xff83baff.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 3*unit
            }
            box.inset(-9*unit,-9*unit)
            canvas.drawRoundRect(box,10*unit,10*unit,outline)
            outline.style = Paint.Style.FILL
            canvas.drawCircle(box.left,box.top,6*unit,outline)
            canvas.drawCircle(box.right,box.bottom,6*unit,outline)
        }
        canvas.restore()
    }
    canvas.restore()
}

internal suspend fun exportPhoto(context: Context, uri: Uri, edit: PhotoEdit): Uri = withContext(Dispatchers.IO) {
    val frame = edit.frame
    val area = frame.outW.toLong()*frame.outH
    require(area <= 100_000_000L) { "Choose a smaller output in Resize (up to 100 MP)." }
    val source = decodePhoto(context,uri)
    var overlay: Bitmap? = null
    try {
        cutout(source.bitmap,source.bounds,edit.masks,edit.tolerance)
        toneMap(source.bitmap,edit.hdr)
        ensureActive()
        val out = Bitmap.createBitmap(frame.outW,frame.outH,Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(out)
            canvas.scale(frame.outW/frame.width,frame.outH/frame.height)
            drawPhoto(canvas,source,edit) { layer ->
                overlay?.recycle()
                val target = ceil(layer.size*layer.scale*frame.scale).toInt().coerceAtLeast(1)
                val uriLayer = Uri.parse(layer.content)
                // Decode for the required width, including tall overlays.
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uriLayer)?.use { BitmapFactory.decodeStream(it,null,opts) }
                val ratio = max(opts.outWidth,opts.outHeight).toFloat()/min(opts.outWidth,opts.outHeight).coerceAtLeast(1)
                decodePhoto(context,uriLayer,ceil(target*ratio.coerceAtLeast(1f)).toInt()).bitmap.also { overlay = it }
            }
            ensureActive()
            publish(context,false) { check(out.compress(Bitmap.CompressFormat.PNG,100,it)) { "PNG export failed" } }
        } finally { out.recycle() }
    } finally {
        source.bitmap.recycle()
        overlay?.recycle()
    }
}
