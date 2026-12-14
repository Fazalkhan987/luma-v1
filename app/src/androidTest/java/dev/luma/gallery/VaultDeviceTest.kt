package dev.luma.gallery

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.datasource.DataSpec
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.KeyStore
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*

class VaultDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val alias = "luma.test.${UUID.randomUUID()}"
    private val root get() = File(app.noBackupFilesDir,alias)
    private val ids = listOf(0,1,2)
    private val answers = listOf("violet test","summer test","river test")
    private val created = mutableListOf<Uri>()

    @After fun cleanup() {
        // Only temporary URIs returned by this test's own MediaStore inserts.
        created.forEach { app.contentResolver.delete(it,null,null) }
        root.deleteRecursively()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
    }

    @Test fun pinRecoveryAndSessionLock() {
        val db = Room.inMemoryDatabaseBuilder(app,LibraryDb::class.java).build()
        lateinit var v: VaultSession
        val context = app
        compose.setContent {
            v = viewModel { VaultSession(context,db.catalog(),VaultInput(),root,alias) }
            VaultScreen(v) {}
        }
        fun idle() = compose.waitUntil(60000) { v.progress == null }
        fun field(name: String,value: String) {
            compose.onNode(hasText(name) and hasSetTextAction()).performScrollTo().performTextInput(value)
        }
        fun click(name: String) { compose.onNodeWithText(name).performScrollTo().performClick() }
        try {
            idle()
            field("Create PIN","123456")
            field("Confirm PIN","123456")
            answers.forEachIndexed { i,a -> field("Answer ${i+1}",a) }
            click("Create vault")
            idle()
            assertNull(v.message)
            assertNotNull(v.files)
            compose.onNodeWithContentDescription("Lock now").performClick()
            idle()
            assertNull(v.files)
            field("PIN","999999")
            click("Unlock")
            idle()
            assertNull(v.files)
            assertEquals("Incorrect PIN.",v.message)
            click("Forgot PIN?")
            field("New PIN","654321")
            field("Confirm PIN","654321")
            answers.forEachIndexed { i,a -> field("Answer ${i+1}",a.uppercase()) }
            click("Reset and unlock")
            idle()
            assertNotNull(v.files)
            compose.runOnIdle { v.lock() }
            assertNull(v.files)
            val credentials = VaultCredentials(root,alias)
            assertTrue(runCatching { credentials.unlock("123456") }.exceptionOrNull() is VaultMessage)
            assertTrue(runCatching { credentials.unlock("",answers.reversed(),"888888") }.exceptionOrNull() is VaultMessage)
            credentials.unlock("654321")
            val data = File(root,"access").readBytes().toString(Charsets.ISO_8859_1)
            assertFalse(data.contains("654321"))
            assertFalse(data.contains(answers.first()))
        } finally { db.close() }
    }

    @Test fun verifiedMoveRestoreAndTamperDetection() = runBlocking {
        val credentials = VaultCredentials(root,alias)
        val store = VaultStore(app,root,credentials.create("135792",ids,answers))
        val bitmap = Bitmap.createBitmap(80,60,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val original = ByteArrayOutputStream().apply { bitmap.compress(Bitmap.CompressFormat.PNG,100,this) }.toByteArray()
        val uri = publish(app,false) { it.write(original) }
        created.add(uri)
        val media = Media(uri.toString(),"private-test.png","Pictures/Luma/","image/png",System.currentTimeMillis(),
            original.size.toLong(),0,false,0,80,60)
        val item = store.stage(media)
        assertTrue(store.list().first.single().pending)
        assertEquals(uri,store.restore(item))
        store.verify(item)
        val encrypted = File(root,"${item.id}/media")
        assertFalse(encrypted.readBytes().contentEquals(original))
        assertFalse(File(root,"${item.id}/index").readBytes().toString(Charsets.ISO_8859_1).contains(media.name))
        // Simulate a successful system confirmation for this app-owned test file only.
        assertEquals(1,app.contentResolver.delete(uri,null,null))
        created.remove(uri)
        VaultStore.confirm(root,item.id)
        val recovered = VaultStore(app,root,credentials.unlock("",answers,"846209"))
        val ready = recovered.list().first.single()
        assertFalse(ready.pending)
        val output = recovered.restore(ready)
        created.add(output)
        assertArrayEquals(original,app.contentResolver.openInputStream(output)!!.use { it.readBytes() })
        RandomAccessFile(encrypted,"rw").use { file ->
            file.seek(file.length()-1)
            val b = file.read()
            file.seek(file.length()-1)
            file.write(b xor 1)
        }
        assertTrue(runCatching { recovered.restore(ready) }.isFailure)
        assertTrue(encrypted.exists())
        recovered.finishRestore(ready)
        assertTrue(recovered.list().first.isEmpty())
    }

    @Test fun seekAcrossAuthenticatedSegments() = runBlocking {
        val credentials = VaultCredentials(root,alias)
        val store = VaultStore(app,root,credentials.create("345678",ids,answers))
        // Use random payload after a PNG header to force multiple encryption segments.
        val original = ByteArrayOutputStream().apply {
            Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,this)
            write(kotlin.random.Random(81).nextBytes(2300000))
        }.toByteArray()
        val uri = publish(app,false) { it.write(original) }
        created.add(uri)
        val record = store.stage(Media(uri.toString(),"segmented.png","Pictures/Luma/","image/png",
            1,original.size.toLong(),0,false,0,2,2))
        val source = PrivateSource(store,record)
        for (position in listOf(2100000,1030000,0)) {
            val buffer = ByteArray(60000)
            try {
                source.open(DataSpec.Builder().setUri("luma-private:///media").setPosition(position.toLong()).build())
                var offset = 0
                while (offset < buffer.size) {
                    val count = source.read(buffer,offset,buffer.size-offset)
                    check(count > 0)
                    offset += count
                }
                assertArrayEquals(original.copyOfRange(position,position+buffer.size),buffer)
            } finally { source.close() }
        }
    }
}
