package dev.luma.gallery

import org.junit.Assert.*
import org.junit.Test

class EditDocumentTest {
    private val bounds = CropBox(0f,0f,6000f,4000f)
    private val start = PhotoEdit(bounds)

    @Test fun nativeQualityAndResize() {
        assertEquals(6000,start.frame.outW)
        assertEquals(4000,start.frame.outH)
        val rotated = start.copy(quarterTurns=1,longEdge=1800).frame
        assertEquals(1200,rotated.outW)
        assertEquals(1800,rotated.outH)
        val fit = start.copy(aspect=1f).frame
        assertEquals(6000,fit.outH)
        assertEquals(6000,fit.outW)
    }

    @Test fun cropIsConstrainedAndDraggable() {
        val square = bounds.aspect(1f)
        assertEquals(CropBox(1000f,0f,5000f,4000f),square)
        val moved = square.drag(-2000f,-50f,0,0,bounds)
        assertEquals(CropBox(0f,0f,4000f,4000f),moved)
        val shrunk = moved.drag(9000f,9000f,-1,-1,bounds)
        assertTrue(shrunk.width >= 1 && shrunk.height >= 1)
        assertEquals(4000f,shrunk.right)
    }

    @Test fun viewportInvertsEveryOrientationAndFit() {
        for (turn in 0..3) for (x in listOf(false,true)) for (y in listOf(false,true)) {
            val view = start.copy(crop=bounds.aspect(.8f),quarterTurns=turn,flipX=x,flipY=y,aspect=1.6f,margin=.15f).frame
            val p = Point(2100f,733f)
            val result = view.toSource(view.toFrame(p))
            assertEquals(p.x,result.x,.001f)
            assertEquals(p.y,result.y,.001f)
        }
    }

    @Test fun newEditAfterUndoDropsRedo() {
        val history = EditHistory(start)
        history.commit(start.copy(flipX=true))
        history.commit(start.copy(hdr=.8f))
        history.undo()
        assertTrue(history.current.flipX)
        history.redo()
        assertEquals(.8f,history.current.hdr)
        history.undo()
        history.commit(start.copy(background=-1))
        assertFalse(history.canRedo)
        history.undo()
        history.undo()
        assertEquals(start,history.current)
        assertFalse(history.canUndo)
    }
}
