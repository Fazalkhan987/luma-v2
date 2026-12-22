package dev.luma.gallery

import androidx.compose.ui.geometry.Offset

import org.junit.Assert.*
import org.junit.Test

class EditDocumentTest {
    private val bounds = CropBox(0f,0f,6000f,4000f)
    private val start = PhotoEdit(bounds)

    @Test fun pinchPreservesTheSourcePixelAtTheFingers() {
        val focus = Offset(180f, 120f)
        val pan = Offset(15f, -8f)
        for (turn in 0..3) {
            val frame = start.copy(quarterTurns = turn, flipX = true).frame
            val view = Viewport(400f, 300f, frame, CanvasZoom())
            val pixel = view.point(focus)
            val zoom = view.transform(focus, pan, 3f)
            val after = Viewport(400f, 300f, frame, zoom).point(focus + pan)
            assertEquals(pixel.x, after.x, .001f)
            assertEquals(pixel.y, after.y, .001f)
        }
    }

    @Test fun panAndZoomAreBoundedAndResetToFit() {
        val center = Offset(150f, 150f)
        val view = Viewport(300f, 300f, start.frame, CanvasZoom())
        val max = view.transform(center, Offset(5000f, 5000f), 100f)
        assertEquals(8f, max.factor)
        val zoomed = Viewport(300f, 300f, start.frame, max)
        assertEquals(0f, zoomed.left, .001f)
        assertEquals(0f, zoomed.top, .001f)
        assertEquals(CanvasZoom(), zoomed.transform(center, Offset.Zero, .01f))
        val wide = Viewport(300f, 300f, start.frame, view.transform(center, Offset(0f, 80f), 1.2f))
        assertEquals(30f, wide.top, .001f)
    }

    @Test fun curvePassesThroughControlPointsWithoutOvershooting() {
        val points = listOf(.05f, .8f, .12f, .12f, 1f)
        for (i in points.indices) assertEquals(points[i], points.curveAt(i / 4f), .00001f)
        for (i in 0..255) {
            val input = i / 255f
            assertEquals(input, linearCurve.curveAt(input), .00001f)
            val k = (input * 4).toInt().coerceAtMost(3)
            assertTrue(points.curveAt(input) in minOf(points[k], points[k+1])..maxOf(points[k], points[k+1]))
        }
    }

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
