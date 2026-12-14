package dev.luma.gallery

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ImageDetailsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun imageDetailsAndSetAs() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("details", ".jpg", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bitmap.recycle()
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_MODEL, "Sample camera")
                saveAttributes()
            }
            val photo = Media(Uri.fromFile(file).toString(), file.name, "Pictures/", "image/jpeg",
                0, file.length(), 0, false, 0, 0, 0)
            val intent = ViewerAction.SET_AS.intentFor(photo)
            assertEquals(Intent.ACTION_ATTACH_DATA, intent.action)
            assertEquals(photo.uri, intent.data)
            assertEquals(photo.mime, intent.type)
            assertEquals(photo.mime, intent.getStringExtra("mimeType"))
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
            var dismissed = false
            compose.setContent { FileDetailsDialog(photo) { dismissed = true } }
            compose.waitUntil(15000) {
                compose.onAllNodesWithText("Sample camera").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("4:3").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Sample camera").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Done").performClick()
            compose.runOnIdle { assertTrue(dismissed) }
        } finally {
            file.delete()
        }
    }
}
