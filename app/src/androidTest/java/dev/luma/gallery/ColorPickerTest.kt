package dev.luma.gallery

import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class ColorPickerTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext

    // Supply picker results without reading the device's photo library.
    private fun open(vararg results: Uri?, back: () -> Unit) {
        val responses = results.iterator()
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I,O> onLaunch(requestCode: Int, contract: ActivityResultContract<I,O>,
                                           input: I, options: ActivityOptionsCompat?) {
                    dispatchResult(requestCode,responses.next())
                }
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) { ColorPicker(back) }
        }
    }

    @Test fun cancelInitialSelectionReturnsToTools() {
        var closed = false
        open(null) { closed = true }
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test fun sampleAndCopyFromFittedImage() {
        val file = File.createTempFile("picker-", ".png",app.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(240,120,Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {
                drawColor(0xFF0102F0.toInt())
                drawRect(120f,0f,240f,120f,Paint().apply { color = 0xFFCA803B.toInt() })
            }
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
            bitmap.recycle()
            open(Uri.fromFile(file),null) { fail("Unexpected exit") }
            val image = hasContentDescription("Color picker image")
            compose.waitUntil(15000) { compose.onAllNodes(image).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(image).performTouchInput { click(centerLeft) }
            checkCopy("HEX","#0102F0")
            compose.onNode(image).performTouchInput { swipe(centerLeft,centerRight) }
            checkCopy("RGB","rgb(202, 128, 59)")
            compose.onNodeWithText("Change image").performClick()
            compose.onNodeWithText("#CA803B").assertIsDisplayed()
        } finally {
            file.delete()
        }
    }

    private fun checkCopy(label: String, expected: String) {
        compose.onNodeWithText(expected).assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy $label").performClick()
        compose.runOnIdle {
            val clipboard = app.getSystemService(ClipboardManager::class.java)
            assertEquals(expected,clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        }
    }
}
