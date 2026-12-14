package dev.luma.gallery

import android.graphics.*
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ImageToolDeviceTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun fixture(color: Int): File {
        val file = File.createTempFile("image-tool-", ".png",app.cacheDir)
        val bitmap = Bitmap.createBitmap(400,200,Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawRect(0f,0f,200f,200f,Paint().apply { this.color = color })
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        bitmap.recycle()
        return file
    }

    @Test fun convertPreservesOriginalAndEncodesTheRequestedFormat() = runBlocking {
        val file = fixture(Color.RED)
        try {
            val bytes = file.readBytes()
            for (format in ImageFormat.entries) {
                if (format == ImageFormat.WEBP_LOSSLESS && Build.VERSION.SDK_INT < 30) continue
                val uri = convertImage(app,Uri.fromFile(file),ImageOutput(format,95,Color.BLUE),160)
                try {
                    assertEquals(format.mime,app.contentResolver.getType(uri))
                    app.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)!!.use {
                        assertTrue(it.moveToFirst())
                        assertTrue(it.getString(0).endsWith("."+format.extension))
                    }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    app.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it,null,bounds) }
                    assertEquals(format.mime,bounds.outMimeType)
                    val bitmap = decodePhoto(app,uri).bitmap
                    assertEquals(160,bitmap.width)
                    assertEquals(80,bitmap.height)
                    assertTrue(Color.red(bitmap.getPixel(40,40)) > 240)
                    val right = bitmap.getPixel(120,40)
                    if (format == ImageFormat.JPEG) assertTrue(Color.blue(right) > 240)
                    else assertEquals(0,Color.alpha(right))
                    bitmap.recycle()
                } finally { app.contentResolver.delete(uri,null,null) }
            }
            assertArrayEquals(bytes,file.readBytes())
        } finally { file.delete() }
        Unit
    }

    @Test fun compressorHonorsByteLimitAndManualQuality() = runBlocking {
        val file = File.createTempFile("noise-", ".png",app.cacheDir)
        try {
            val random = kotlin.random.Random(42)
            val pixels = IntArray(600*400) { random.nextInt() or Color.BLACK }
            val bitmap = Bitmap.createBitmap(pixels,600,400,Bitmap.Config.ARGB_8888)
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
            bitmap.recycle()
            val uri = Uri.fromFile(file)
            val bytes = file.readBytes()
            val info = photoInfo(app,uri)
            assertEquals(600,info.width)
            val target = PhotoTask(ImageOutput(),compression = CompressionSpec(target = 12000))
            val saved = processPhoto(app,uri,target)
            try {
                val result = photoInfo(app,saved.uri)
                assertTrue(checkNotNull(result.bytes) in 1L..12000L)
                assertTrue(result.width < 600)
                assertEquals(1.5f,result.width.toFloat()/result.height,.02f)
            } finally { app.contentResolver.delete(saved.uri,null,null) }
            val fixed = target.copy(compression = CompressionSpec(1000,allowResize = false))
            val error = runCatching { withEncodedPhoto(app,uri,info,fixed) { _,_ -> } }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            val manual = PhotoTask(ImageOutput(ImageFormat.WEBP,70),compression = CompressionSpec())
            withEncodedPhoto(app,uri,info,manual) { cache,result ->
                assertEquals(70,result.quality)
                assertEquals(600,result.width)
                assertEquals(cache.length(),result.bytes)
            }
            assertArrayEquals(bytes,file.readBytes())
        } finally { file.delete() }
        Unit
    }

    @Test fun resizeMatchesPreviewWithPaddingAndCropping() = runBlocking {
        val file = fixture(Color.RED)
        try {
            val input = Uri.fromFile(file)
            val info = photoInfo(app,input)
            val pad = ResizeSpec(ResizeMode.Pad,120,120,background = Color.BLUE)
            for (spec in listOf(pad,pad.copy(mode = ResizeMode.Crop,anchor = 0f))) {
                val task = PhotoTask(ImageOutput(ImageFormat.PNG),resize = spec)
                val preview = withEncodedPhoto(app,input,info,task) { cache,_ -> cache.readBytes() }
                val saved = processPhoto(app,input,task)
                try {
                    assertArrayEquals(preview,app.contentResolver.openInputStream(saved.uri)!!.use { it.readBytes() })
                    val result = decodePhoto(app,saved.uri).bitmap
                    assertEquals(120,result.width)
                    assertEquals(120,result.height)
                    assertEquals(Color.RED,result.getPixel(25,60))
                    assertEquals(if (spec.mode == ResizeMode.Pad) Color.BLUE else Color.RED,result.getPixel(25,5))
                    result.recycle()
                } finally { app.contentResolver.delete(saved.uri,null,null) }
            }
        } finally { file.delete() }
        Unit
    }

    @Test fun collagePreservesGuttersCornersAndTileTransforms() = runBlocking {
        val a = fixture(Color.RED)
        val b = fixture(Color.BLUE)
        try {
            val tiles = listOf(CollageTile(Uri.fromFile(a)),CollageTile(Uri.fromFile(b),Framing(mirrored = true)))
            val style = CollageStyle(aspect = 2f,gap = .04f,rounding = .25f,background = Color.GREEN)
            val uri = exportCollage(app,tiles,style,400,ImageOutput(ImageFormat.PNG))
            try {
                val bitmap = decodePhoto(app,uri).bitmap
                assertEquals(400,bitmap.width)
                assertEquals(200,bitmap.height)
                assertEquals(Color.GREEN,bitmap.getPixel(200,100))
                assertEquals(Color.GREEN,bitmap.getPixel(9,9))
                assertEquals(Color.RED,bitmap.getPixel(50,100))
                assertEquals(Color.GREEN,bitmap.getPixel(150,100))
                assertEquals(Color.GREEN,bitmap.getPixel(250,100))
                assertEquals(Color.BLUE,bitmap.getPixel(350,100))
                bitmap.recycle()
            } finally { app.contentResolver.delete(uri,null,null) }
        } finally { a.delete(); b.delete() }
        Unit
    }
}
