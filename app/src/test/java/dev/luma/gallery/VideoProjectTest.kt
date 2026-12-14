package dev.luma.gallery

import org.junit.Test
import org.junit.Assert.*

class VideoProjectTest {
    private val src = MovieSource("source","clip.mp4",10000,1920,1080,true)
    private val clip = Segment(src,from = 1000,to = 9000,speed = 2f,transition = CutStyle.Zoom)
    private val start = VideoProject(listOf(clip))

    @Test fun splitUsesSourceTimeAndRetainsFeatures() {
        val next = start.split(1250)!!
        assertEquals(3500L,next.clips[0].to)
        assertEquals(3500L,next.clips[1].from)
        assertEquals(CutStyle.Cut,next.clips[0].transition)
        assertEquals(CutStyle.Zoom,next.clips[1].transition)
        assertEquals(4000L,next.duration)
        assertEquals(0,next.indexAt(1249))
        assertEquals(1,next.indexAt(1250))
        assertNull(start.split(3950))
        assertNull(next.split(1250))
    }

    @Test fun joinsAreBoundedByClipLength() {
        val p = VideoProject(listOf(clip,clip.copy(from=8400),clip))
        assertEquals(1f,p.transitionAt(4000).second)
        assertEquals(0f,p.transitionAt(4150).second)
        assertEquals(1f,p.transitionAt(4300).second)
        assertEquals(CutStyle.Cut,p.transitionAt(0).first)
        assertEquals(CutStyle.Cut,p.transitionAt(p.duration).first)
    }

    @Test fun cropFitsChosenAspectAndZoom() {
        val square = start.copy(aspect = 1f)
        assertEquals(1080 to 1080,square.canvas)
        val box = clip.copy(zoom=2f,x=1f,y=1f).crop(1f)
        assertEquals(1f,box.right,.0001f)
        assertEquals(1f,box.bottom,.0001f)
        assertEquals(box.width*1920,box.height*1080,.01f)
        assertEquals(1280 to 720,start.copy(maxShortEdge=720).canvas)
    }

    @Test fun historyRestoresMusicAndClipOrder() {
        val h = VideoHistory(start)
        val merged = start.copy(clips = listOf(clip,Segment(src)),music = MusicTrack(src))
        h.commit(merged)
        h.commit(merged.moved(0,1))
        h.step(false)
        assertEquals(merged,h.value)
        h.step(false)
        assertNull(h.value.music)
        h.step(true)
        h.commit(merged.removed(0))
        assertFalse(h.canRedo)
        assertEquals(10000L,h.value.duration)
        assertEquals(h.value,h.value.removed(0))
    }
}
