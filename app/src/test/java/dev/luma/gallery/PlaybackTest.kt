package dev.luma.gallery

import org.junit.Assert.*
import org.junit.Test

class PlaybackTest {
    @Test fun wideScreenCentersPortraitAndRotateSwapsExtent() {
        val portrait = videoBounds(1600,720,9f/16,0,VideoFit.Fit,1f)
        assertEquals(405f,portrait.width,.01f)
        assertEquals(720f,portrait.height,.01f)
        val rotated = videoBounds(1600,720,9f/16,1,VideoFit.Fit,1f)
        assertEquals(1280f,rotated.width,.01f)
        assertEquals(0f,rotated.extraY)
    }

    @Test fun fillZoomAndPanBounds() {
        val fill = videoBounds(800,400,1f,0,VideoFit.Fill,1f)
        assertEquals(800f,fill.height)
        assertEquals(200f,fill.extraY)
        val zoom = videoBounds(800,400,2f,0,VideoFit.Fit,3f)
        assertEquals(800f,zoom.extraX)
        assertEquals(400f,zoom.extraY)
        val stretch = videoBounds(800,400,.5f,0,VideoFit.Stretch,1f)
        assertEquals(VideoBounds(800f,400f,0f,0f),stretch)
    }

    @Test fun horizontalSeekIsBounded() {
        assertEquals(0L,seekBySwipe(1000,4000,-1f))
        assertEquals(4000L,seekBySwipe(2000,4000,.8f))
        assertEquals(61000L,seekBySwipe(1000,3600000,.5f))
        assertEquals(0L,seekBySwipe(1000,0,.1f))
    }

    @Test fun timeHandlesLongAndUnknownVideos() {
        assertEquals("00:00:00",playerTime(-1))
        assertEquals("00:01:15",playerTime(75999))
        assertEquals("02:01:03",playerTime(7263000))
    }
}
