@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class)
package dev.luma.gallery

import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.*
import androidx.media3.transformer.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*

class VideoDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val files = mutableListOf<File>()
    private fun temp(ext: String) = File(app.cacheDir,"luma-test-${System.nanoTime()}.$ext").also { files.add(it) }
    @After fun cleanup() { files.forEach { it.delete() } }

    private fun soundtrack(): File {
        val rate = 44100
        val data = ByteBuffer.allocate(44+rate*2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36+rate*2).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(rate).putInt(rate*2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(rate*2)
        repeat(rate) { data.putShort((sin(it*2*PI*440/rate)*3500).toInt().toShort()) }
        return temp("wav").apply { writeBytes(data.array()) }
    }

    private suspend fun sample(portrait: Boolean = false): File {
        val still = temp("png")
        val bitmap = if (portrait) Bitmap.createBitmap(360,640,Bitmap.Config.ARGB_8888)
            else Bitmap.createBitmap(640,360,Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(65,150,220))
            drawCircle(width/2f,height/2f,80f,Paint().apply { color = Color.RED })
        }
        still.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
        bitmap.recycle()
        val image = MediaItem.Builder().setUri(Uri.fromFile(still)).setMimeType(MimeTypes.IMAGE_PNG)
            .setImageDurationMs(3000).build()
        val item = EditedMediaItem.Builder(image).setFrameRate(30).build()
        val composition = Composition.Builder(EditedMediaItemSequence.withVideoFrom(listOf(item))).build()
        val clip = temp("mp4")
        renderMovie(app,composition,clip,2_000_000) {}
        return clip
    }

    @Test fun videoFileDetails() {
        val clip = runBlocking { withTimeout(90000) { sample() } }
        val media = Media(Uri.fromFile(clip).toString(),clip.name,"Movies/","video/mp4",
            0,clip.length(),0,false,0,0,0)
        val result = readDetails(app, media)
        assertEquals("16:9", result.sections["File"]?.get("Aspect ratio"))
        assertNotNull(result.sections["File"]?.get("Duration"))
        assertTrue(result.sections.values.any { it["Codec"]?.contains("video/") == true })
        val intent = ViewerAction.OPEN_WITH.intentFor(media)
        assertEquals(android.content.Intent.ACTION_VIEW, intent.action)
        assertEquals(media.uri, intent.data)
        assertEquals(media.mime, intent.type)
        assertEquals(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
    }

    @Test fun playbackControls() {
        val clip = runBlocking { withTimeout(45000) { sample(true) } }
        val context = app
        val first = Media(Uri.fromFile(clip).toString(),"VID_20261214_183040.mp4","Movies/","video/mp4",
            0,clip.length(),3000,false,0,360,640)
        val copy = temp("mp4")
        clip.copyTo(copy)
        val second = first.copy(key = Uri.fromFile(copy).toString(),name = "Second.mp4")
        lateinit var m: PlaybackModel
        var closed by mutableStateOf(false)
        compose.setContent {
            m = viewModel { PlaybackModel(context,first).apply { togglePlay(); playlist(listOf(first,second)) } }
            if (!closed) PlayerScreen(m) { closed = true }
        }
        compose.waitUntil(15000) { !m.buffering && context.resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE }
        assertNull(m.failure)
        fun button(name: String) = compose.onNodeWithContentDescription(name).performClick()
        val area = compose.onNodeWithContentDescription("Video gestures")
        button("Play")
        compose.waitUntil(8000) { m.position > 150 }
        compose.onRoot().captureToImage().asAndroidBitmap().let { shot ->
            File(context.cacheDir,"player-check.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG,100,it) }
        }
        button("Pause")
        compose.runOnIdle { assertFalse(m.requested); m.seek(0) }
        area.performTouchInput { swipe(percentOffset(.2f,.46f),percentOffset(.7f,.46f)) }
        compose.runOnIdle { assertTrue("Seek to ${m.position}",m.position in 1200L..1700L) }
        area.performTouchInput { swipe(percentOffset(.25f,.28f),percentOffset(.25f,.59f)) }
        compose.runOnIdle { assertTrue(m.brightness in .01f..1f) }
        area.performTouchInput { swipe(percentOffset(.75f,.28f),percentOffset(.75f,.59f)) }
        compose.runOnIdle { assertTrue(m.gain in .45f.. .7f) }
        area.performTouchInput {
            down(0,percentOffset(.4f,.44f))
            down(1,percentOffset(.6f,.44f))
            moveTo(0,percentOffset(.32f,.44f))
            moveTo(1,percentOffset(.68f,.44f))
            up(0)
            up(1)
        }
        compose.runOnIdle { assertTrue(m.zoom > 1.3f) }
        button("Change aspect ratio")
        compose.runOnIdle { assertEquals(VideoFit.Fill,m.fit) }
        button("Playback speed")
        compose.onNodeWithText("1.5×").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1.5f,m.engine.playbackParameters.speed) }
        button("Lock controls")
        val before = m.position
        area.performTouchInput { swipe(percentOffset(.21f,.5f),percentOffset(.7f,.5f)) }
        compose.runOnIdle { assertTrue(m.locked); assertEquals(before,m.position) }
        button("Unlock controls")
        button("Exit fullscreen")
        compose.runOnIdle { assertFalse(m.fullscreen) }
        button("Enter fullscreen")
        button("Next video")
        compose.runOnIdle { assertEquals(second,m.media); m.togglePlay() }
        button("Previous video")
        compose.runOnIdle { assertEquals(first,m.media); m.togglePlay() }
        button("Rotate screen")
        compose.waitUntil(10000) { context.resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_PORTRAIT }
        compose.runOnIdle { assertFalse(m.requested); assertEquals(1.5f,m.speed) }
        button("Back")
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test fun editTimeline() {
        val input = runBlocking { withTimeout(45000) { sample() } }
        val uri = Uri.fromFile(input)
        val context = app
        lateinit var session: VideoSession
        compose.setContent {
            session = viewModel { VideoSession(context,uri) }
            MovieScreen(session) {}
        }
        compose.waitUntil(15000) { !session.loading }
        assertNull(session.error)
        fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        compose.onNodeWithContentDescription("Play").performClick()
        compose.waitUntil(12000) { session.position > 150 || session.previewError != null }
        assertNull(session.previewError)
        compose.runOnIdle { session.seek(1200) }
        tap("Split")
        compose.runOnIdle { assertEquals(2,session.project!!.clips.size) }
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.runOnIdle { assertEquals(1,session.project!!.clips.size) }
        compose.onNodeWithContentDescription("Redo").performClick()
        tap("Crop")
        tap("1:1")
        tap("Speed")
        tap("2.0×")
        tap("Filters")
        tap("Mono")
        tap("Text")
        tap("Add caption")
        compose.onNode(hasSetTextAction()).performTextInput("Video test")
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle {
            val clip = session.project!!.clips[1]
            assertEquals(2f,clip.speed)
            assertEquals(Look.Mono,clip.filter)
            assertEquals("Video test",clip.title.text)
            assertEquals(1f,session.project!!.aspect)
            session.append(listOf(uri))
        }
        compose.waitUntil(15000) { !session.loading }
        compose.runOnIdle {
            assertEquals(3,session.project!!.clips.size)
            session.seek(0)
        }
        tap("Transitions")
        tap("Black")
        compose.runOnIdle { assertEquals(CutStyle.Black,session.project!!.clips[0].transition) }
        compose.onNodeWithContentDescription("Play").performClick()
        compose.waitUntil(15000) { session.position >= 1500 || session.previewError != null }
        assertNull(session.previewError)
        val song = Uri.fromFile(soundtrack())
        compose.runOnIdle {
            session.playing = false
            session.seek(0)
            session.soundtrack(song)
        }
        compose.waitUntil(12000) { !session.loading }
        compose.runOnIdle {
            val project = checkNotNull(session.project)
            session.commit(project.copy(music = checkNotNull(project.music).copy(gain = 0f)))
        }
        compose.onNodeWithContentDescription("Play").performClick()
        compose.waitUntil(12000) { session.position > 200 || session.previewError != null }
        assertNull(session.previewError)
        compose.onNodeWithText("Export").performClick()
        compose.onNodeWithText("Save copy").performClick()
        compose.waitUntil(45000) { session.saved != null || session.error != null }
        assertNull(session.error)
        val output = checkNotNull(session.saved)
        try {
            val result = readSource(app,output,true)
            assertEquals(360,result.width)
            assertEquals(360,result.height)
            assertEquals(session.project!!.duration.toDouble(),result.duration.toDouble(),160.0)
        } finally { app.contentResolver.delete(output,null,null) }
    }

    @Test fun exportsVideoAndMusic() = runBlocking {
        withTimeout(90000) {
            val input = sample()
            val bytes = input.readBytes()
            val source = readSource(app,Uri.fromFile(input),true)
            val music = readSource(app,Uri.fromFile(soundtrack()),false)
            val base = VideoProject(listOf(Segment(source,from = 200,to = 2600)),aspect = 1f)
            val split = checkNotNull(base.split(1200))
            val project = split.copy(clips = listOf(
                split.clips[0].copy(filter = Look.Mono,transition = CutStyle.Black,zoom = 1.1f),
                split.clips[1].copy(speed = 2f,title = Caption("Luma"))),
                music = MusicTrack(music,gain = .5f))
            val output = exportMovie(app,project) {}
            try {
                val result = readSource(app,output,true)
                assertTrue("Export lacks soundtrack",result.hasAudio)
                assertEquals(360,result.width)
                assertEquals(360,result.height)
                assertEquals(1800.0,result.duration.toDouble(),160.0)
                val probe = MediaMetadataRetriever()
                try {
                    probe.setDataSource(app,output)
                    fun frame(ms: Long) = checkNotNull(probe.getFrameAtTime(ms*1000,MediaMetadataRetriever.OPTION_CLOSEST))
                    val mono = frame(500).getPixel(180,180)
                    assertTrue(abs(Color.red(mono)-Color.blue(mono)) < 12)
                    val fade = frame(1200).getPixel(180,180)
                    assertTrue("Join did not fade to black: $fade",Color.red(fade) < 75)
                    val caption = frame(1540)
                    assertTrue((230 until 330).any { y -> (100 until 260).any { x ->
                        val c = caption.getPixel(x,y)
                        Color.red(c)>220 && Color.green(c)>220 && Color.blue(c)>220
                    } })
                } finally { probe.release() }
                assertArrayEquals(bytes,input.readBytes())
                // Feed a real audio-bearing MP4 back through the synchronized clock.
                val mix = VideoProject(listOf(Segment(result,speed = .75f,gain = .5f),
                    Segment(result,from = 150,to = 950,speed = 1.25f)),music = MusicTrack(music,start = 150))
                val mixed = exportMovie(app,mix) {}
                try {
                    val check = readSource(app,mixed,true)
                    assertTrue(check.hasAudio)
                    assertEquals(mix.duration.toDouble(),check.duration.toDouble(),200.0)
                } finally { app.contentResolver.delete(mixed,null,null) }
            } finally { app.contentResolver.delete(output,null,null) }
        }
        Unit
    }
}
