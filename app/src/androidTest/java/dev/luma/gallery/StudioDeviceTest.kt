package dev.luma.gallery

import android.graphics.*
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File

class StudioDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var input: File
    private val center = Point(200f,150f)

    @Before fun prepare() {
        input = File.createTempFile("editor-check-", ".png",app.cacheDir)
        val photo = Bitmap.createBitmap(400,300,Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(Color.WHITE)
            drawRect(100f,50f,300f,250f,Paint().apply { color = Color.RED })
        }
        input.outputStream().use { check(photo.compress(Bitmap.CompressFormat.PNG,100,it)) }
        photo.recycle()
    }

    @After fun clean() { input.delete() }

    @Test fun maskAndExport() = runBlocking {
        val uri = Uri.fromFile(input)
        val bytes = input.readBytes()
        val source = decodePhoto(app,uri)
        val masks = listOf(
            MaskStroke(MaskMode.Wand,listOf(Point(4f,4f)),10f),
            MaskStroke(MaskMode.Erase,listOf(center),22f),
            MaskStroke(MaskMode.Restore,listOf(center),10f)
        )
        cutout(source.bitmap,source.bounds,masks,20f)
        assertEquals(0,Color.alpha(source.bitmap.getPixel(4,4)))
        assertEquals(Color.RED,source.bitmap.getPixel(200,150))
        assertEquals(0,Color.alpha(source.bitmap.getPixel(207,150)))
        toneMap(source.bitmap,.65f)
        assertNotEquals(Color.RED,source.bitmap.getPixel(200,150))
        val edit = PhotoEdit(source.bounds,quarterTurns = 1,flipX = true,longEdge = 200,
            masks = masks,tone = Adjustments(look = Look.Mono),layers = listOf(
                Layer(1,Kind.Image,center,40f,uri.toString()),
                Layer(2,Kind.Drawing,center,20f,color = Color.BLUE,points = listOf(Point(0f,0f)))))
        val copy = exportPhoto(app,uri,edit)
        try {
            val out = decodePhoto(app,copy).bitmap
            assertEquals(150,out.width)
            assertEquals(200,out.height)
            assertEquals(Color.BLUE,out.getPixel(75,100))
            assertEquals(0,Color.alpha(out.getPixel(0,0)))
            val gray = out.getPixel(75,65)
            assertEquals(Color.red(gray),Color.green(gray))
            assertArrayEquals(bytes,input.readBytes())
        } finally {
            // Remove only this test's own temporary output, using the insert result.
            app.contentResolver.delete(copy,null,null)
        }
        Unit
    }

    @Test fun composeWorkflow() {
        val uri = Uri.fromFile(input)
        val context = app
        lateinit var model: StudioModel
        compose.setContent {
            model = viewModel { StudioModel(context,uri) }
            StudioScreen(model) {}
        }
        compose.waitUntil(15000) { model.source != null || model.error != null }
        assertNull(model.error)
        fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
        tap("Crop")
        compose.onNodeWithText("1:1").performClick()
        compose.runOnIdle { assertEquals(300,model.edit.frame.outW) }
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.runOnIdle { assertEquals(400,model.edit.frame.outW) }
        compose.onNodeWithContentDescription("Redo").performClick()
        compose.onNodeWithText("Done").performClick()
        tap("Text")
        compose.onNode(hasSetTextAction()).performTextInput("Luma")
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle { assertEquals("Luma",model.current?.content) }
        tap("Doodle")
        compose.onNodeWithContentDescription("Photo canvas").performTouchInput { swipe(center,center*0.8f) }
        compose.runOnIdle { assertEquals(Kind.Drawing,model.current?.kind) }
        tap("Filters")
        compose.onNodeWithText("Mono").performClick()
        compose.runOnIdle { assertEquals(Look.Mono,model.edit.tone.look) }
        tap("HDR")
        compose.onNodeWithText("Balanced").performClick()
        compose.runOnIdle { assertEquals(.62f,model.edit.hdr) }
        val comparison = compose.onNodeWithContentDescription("Hold for original")
        comparison.performTouchInput { down(center) }
        compose.onNodeWithText("Original").assertExists()
        comparison.performTouchInput { up() }
        compose.onNodeWithText("Original").assertDoesNotExist()
        tap("Stickers")
        compose.onNodeWithText("🌞").performClick()
        compose.runOnIdle { assertEquals(Kind.Sticker,model.current?.kind) }
        compose.onNodeWithText("Backward").performClick()
        compose.runOnIdle { assertEquals(Kind.Sticker,model.edit.layers[1].kind) }
        compose.onNodeWithText("Hide").performClick()
        compose.runOnIdle { assertFalse(model.current!!.visible) }
        compose.onNodeWithText("Show").performClick()
        tap("Mirror")
        compose.onNodeWithText("Horizontal").performClick()
        compose.onNodeWithText("Rotate 90°").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(model.edit.flipX); assertEquals(1,model.edit.quarterTurns) }
        tap("Fit")
        compose.onNodeWithText("4:5").performClick()
        compose.runOnIdle { assertEquals(375,model.edit.frame.outH) }
        tap("Adjust")
        compose.onNodeWithText("Contrast").performClick()
        compose.onNodeWithContentDescription("Contrast").performTouchInput { click(center*1.3f) }
        compose.runOnIdle { assertTrue(model.edit.tone.contrast > 0) }
        tap("Resize")
        compose.onNodeWithText("720 px").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(720,model.edit.frame.outH) }
        tap("Cutout")
        compose.onNodeWithText("Erase").performClick()
        compose.onNodeWithContentDescription("Photo canvas").performTouchInput { swipe(center,center*0.8f) }
        compose.runOnIdle { assertTrue(model.edit.masks.isNotEmpty()) }
        // Exercise picker result handling without accessing the user's gallery.
        compose.runOnIdle { model.importImage(uri) }
        compose.waitUntil(15000) { !model.loadingImage }
        compose.runOnIdle { assertEquals(Kind.Image,model.current?.kind) }
        compose.onNodeWithContentDescription("Photo canvas").performTouchInput { swipe(center,center*0.7f) }
        compose.runOnIdle { assertNotEquals(model.edit.crop.center,model.current!!.center) }
        compose.onNodeWithText("Save copy").performClick()
        compose.waitUntil(30000) { model.saved != null || model.error != null }
        assertNull(model.error)
        val output = checkNotNull(model.saved)
        try { assertEquals(576,decodePhoto(app,output).bitmap.width) }
        finally { app.contentResolver.delete(output,null,null) }
    }
}
