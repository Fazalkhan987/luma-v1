package dev.luma.gallery

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ImageSizingTest {
    @Test fun aspectRatioFollowsEachSourceInABatch() {
        val fit = ResizeSpec(width = 800,height = 800)
        assertEquals(ResizePlan(800,400),fit.plan(4000,2000))
        assertEquals(ResizePlan(400,800),fit.plan(2000,4000))
        assertEquals(ResizePlan(60,40),fit.plan(60,40))
        assertEquals(ResizePlan(800,533),fit.copy(mode = ResizeMode.Width,noEnlarge = false).plan(60,40))
        assertEquals(ResizePlan(1200,800),fit.copy(mode = ResizeMode.Height,noEnlarge = false).plan(60,40))
        assertEquals(ResizePlan(1,1),fit.copy(mode = ResizeMode.Percent,percent = 1).plan(1,2))
        assertEquals(ResizePlan(800,800),fit.copy(mode = ResizeMode.Stretch).plan(60,40))
    }

    @Test fun cropAndPaddingAlignAtEitherEdgeOrCenter() {
        val crop = ResizeSpec(ResizeMode.Crop,300,300)
        assertEquals(ResizePlan(300,300,-150,0,600,300),crop.plan(400,200))
        assertEquals(0,crop.copy(anchor = 0f).plan(400,200).left)
        assertEquals(-300,crop.copy(anchor = 1f).plan(200,400).top)
        val pad = crop.copy(mode = ResizeMode.Pad)
        assertEquals(ResizePlan(300,300,0,75,300,150),pad.plan(400,200))
        assertEquals(ResizePlan(300,300,200,100,100,200),pad.copy(anchor = 1f).plan(100,200))
    }

    @Test fun rejectInvalidOrOversizeOutputBeforeAllocation() {
        assertThrows(IllegalArgumentException::class.java) { ResizeSpec(width = 0).plan(60,40) }
        assertThrows(IllegalArgumentException::class.java) { ResizeSpec(ResizeMode.Percent,percent = 401).plan(60,40) }
        assertThrows(IllegalArgumentException::class.java) { ResizeSpec(ResizeMode.Stretch,8192,8192).plan(60,40) }
        assertThrows(IllegalArgumentException::class.java) {
            ResizeSpec(ResizeMode.Width,8192,noEnlarge = false).plan(10,1000)
        }
    }

    @Test fun qualitySearchChecksRealSizesAndRespectsTheLimit() = runBlocking {
        assertEquals(76,fittingQuality(7600,35) { it*100L })
        assertEquals(100,fittingQuality(10000,35) { it*100L })
        assertEquals(35,fittingQuality(3500,35) { it*100L })
        assertNull(fittingQuality(3499,35) { it*100L })
        assertEquals(59,fittingQuality(500,35) { (it/10)*100L })
    }

    @Test fun resamplingAlwaysMakesProgress() {
        for (side in 2..8192) {
            assertTrue(smallerEdge(side,10001,10000) in 1 until side)
            assertTrue(smallerEdge(side,40_000_000,1000) in 1 until side)
        }
    }
}
