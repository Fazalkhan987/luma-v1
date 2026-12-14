package dev.luma.gallery

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.min

class CollageLayoutTest {
    @Test fun templatesKeepEveryPhotoInsideTheCanvasWithoutOverlap() {
        for (layout in CollageLayout.entries) for (count in 1..9) {
            for (ratio in listOf(1f,.8f,.75f,1.5f,16/9f,9/16f)) for (gap in listOf(0f,.016f,.05f)) {
                val style = CollageStyle(layout,ratio,gap)
                val (width,height) = outputSize(2160,ratio)
                val cells = style.cells(count,width.toFloat(),height.toFloat())
                val space = gap*min(width,height) - .01f
                assertEquals(count,cells.size)
                cells.forEachIndexed { index,a ->
                    assertTrue(a.w > 0 && a.h > 0)
                    assertTrue(a.x >= space && a.x+a.w <= width-space)
                    assertTrue(a.y >= space && a.y+a.h <= height-space)
                    assertTrue(a.contains(a.x+a.w/2,a.y+a.h/2))
                    cells.take(index).forEach { b ->
                        assertTrue(a.x+a.w+space <= b.x || b.x+b.w+space <= a.x ||
                            a.y+a.h+space <= b.y || b.y+b.h+space <= a.y)
                    }
                }
            }
        }
    }

    @Test fun cropAndPanRespectRotationAndZoomLimits() {
        val square = TileBounds(0f,0f,200f,200f)
        val fill = Framing().placement(square,400,100)
        assertEquals(800f,fill.w,0f)
        assertEquals(300f,fill.panX,0f)
        val fit = Framing(fit = true).placement(square,400,100)
        assertEquals(50f,fit.h,0f)
        val rotated = Framing(turns = 1).gesture(square,400,100,1f,4000f,-4000f)
        assertEquals(0f,rotated.x,0f)
        assertEquals(-1f,rotated.y,0f)
        assertEquals(5f,rotated.gesture(square,400,100,9f,0f,0f).zoom,0f)
        assertEquals(1f,rotated.gesture(square,400,100,.2f,0f,0f).zoom,0f)
    }

    @Test fun outputDimensionsFollowTheLongestSide() {
        assertEquals(1920 to 1080, outputSize(1920,16/9f))
        assertEquals(1080 to 1920, outputSize(1920,9/16f))
        assertEquals(1080 to 1080, outputSize(1080,1f))
    }
}
