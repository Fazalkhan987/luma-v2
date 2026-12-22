package dev.luma.gallery

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.*

// Pan is a fraction of the displayed image, so resizing the tool panel or
// rotating the device keeps the same area in view.
internal data class CanvasZoom(val factor: Float = 1f, val pan: Offset = Offset.Zero)

internal class Viewport(private val w: Float, private val h: Float, val frame: Frame, private val zoom: CanvasZoom) {
    val scale = min(w/frame.width,h/frame.height) * zoom.factor
    private val imageW = frame.width * scale
    private val imageH = frame.height * scale
    private fun bound(delta: Float, image: Float, viewport: Float): Float {
        val limit = max(0f, (image - viewport) / 2)
        return delta.coerceIn(-limit, limit)
    }
    val left = (w-imageW)/2 + bound(zoom.pan.x * imageW, imageW, w)
    val top = (h-imageH)/2 + bound(zoom.pan.y * imageH, imageH, h)
    fun local(position: Offset) = Point((position.x-left)/scale,(position.y-top)/scale)
    fun point(position: Offset) = frame.toSource(local(position))

    fun transform(focus: Offset, pan: Offset, ratio: Float): CanvasZoom {
        val factor = (zoom.factor * ratio).coerceIn(1f, 8f)
        if (factor == 1f || scale <= 0f) return CanvasZoom()
        val change = factor / zoom.factor
        val width = imageW * change
        val height = imageH * change
        // Keep the point under the previous centroid anchored to the moving fingers.
        val x = focus.x + pan.x - (focus.x - left) * change - (w - width) / 2
        val y = focus.y + pan.y - (focus.y - top) * change - (h - height) / 2
        return CanvasZoom(factor, Offset(bound(x, width, w) / width, bound(y, height, h) / height))
    }
}

private fun android.graphics.Canvas.guides(box: CropBox,bounds: CropBox,scale: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xa6000000.toInt() }
    drawRect(0f,0f,bounds.width,box.top,paint)
    drawRect(0f,box.bottom,bounds.width,bounds.height,paint)
    drawRect(0f,box.top,box.left,box.bottom,paint)
    drawRect(box.right,box.top,bounds.width,box.bottom,paint)
    paint.color = 0x99ffffff.toInt()
    paint.strokeWidth = 1.5f/scale
    for (i in 1..2) {
        val x = box.left+box.width*i/3
        val y = box.top+box.height*i/3
        drawLine(x,box.top,x,box.bottom,paint)
        drawLine(box.left,y,box.right,y,paint)
    }
    paint.style = Paint.Style.STROKE
    paint.color = android.graphics.Color.WHITE
    paint.strokeWidth = 3f/scale
    drawRect(box.left,box.top,box.right,box.bottom,paint)
    paint.strokeWidth = 8f/scale
    for (x in listOf(box.left,box.right)) for (y in listOf(box.top,box.bottom)) {
        drawLine(x,y,x+sign(box.center.x-x)*min(32f/scale,box.width/3),y,paint)
        drawLine(x,y,x,y+sign(box.center.y-y)*min(32f/scale,box.height/3),paint)
    }
}

@Composable
internal fun PhotoStage(model: StudioModel, compare: Boolean, modifier: Modifier,
                        pickingInk: Boolean, navigateLayers: Boolean, pick: (Int) -> Unit) {
    val source = model.source ?: return
    val original = remember(source) { PhotoEdit(source.bounds) }
    val crop = model.tool == Tool.Crop
    val canvasBase = MaterialTheme.colorScheme.surfaceContainerHighest.toArgb()
    val checkerColor = MaterialTheme.colorScheme.surfaceContainerLow.toArgb()
    val editingShape = model.selectedShape != null && !pickingInk
    val transformLayer = editingShape || (model.tool == Tool.Layers && model.current != null && !navigateLayers)
    val shape = model.activeShape
    var sample by remember(pickingInk) { mutableStateOf<Pair<Offset, Int>?>(null) }
    Canvas(modifier.pointerInput(model.tool, compare, model.mode, model.saving, pickingInk, transformLayer, model.erasing, shape) {
        if (compare || model.saving) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            val initial = model.edit
            val frame = if (crop) original.frame else initial.frame
            fun viewport() = Viewport(size.width.toFloat(), size.height.toFloat(), frame, model.canvasZoom)
            val view = viewport()
            val start = view.point(down.position)
            val local = view.local(down.position)
            val inside = local.x in 0f..frame.width && local.y in 0f..frame.height
            val drawing = !pickingInk && !editingShape && (model.tool == Tool.Doodle || model.tool == Tool.Cutout)
            val selected = model.selectedShape
            var handle = editingShape && selected != null && selected.drawing?.nearHandle(
                selected.toLayerPoint(start), density / (view.scale * selected.scale)) == true
            var tap = inside && !pickingInk && (editingShape || shape != null)
            fun updateShape(position: Offset) {
                val end = view.point(position)
                val delta = end - start
                val span = if (shape == DoodleShape.Rectangle) min(abs(delta.x), abs(delta.y))
                    else hypot(delta.x, delta.y)
                model.stroke = if (span * view.scale >= 2.dp.toPx()) listOf(start, end) else emptyList()
            }
            var navigating = !inside || !(drawing || pickingInk || crop || transformLayer)
            val sx = if (start.x < initial.crop.center.x) -1 else 1
            val sy = if (start.y < initial.crop.center.y) -1 else 1
            val corner = abs(start.x-if (sx < 0) initial.crop.left else initial.crop.right)*view.scale < 36.dp.toPx() &&
                abs(start.y-if (sy < 0) initial.crop.top else initial.crop.bottom)*view.scale < 36.dp.toPx()
            val pixel = if (pickingInk && inside) Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) else null
            val sampler = pixel?.let { android.graphics.Canvas(it) }
            fun sampleAt(position: Offset) {
                if (sampler == null) return
                // Render just the touched pixel, without the transparency grid.
                pixel.eraseColor(0)
                sampler.save()
                sampler.translate(view.left - floor(position.x), view.top - floor(position.y))
                sampler.scale(view.scale, view.scale)
                drawPhoto(sampler, model.preview ?: source, initial) { model.images[it.content] }
                sampler.restore()
                val color = pixel.getPixel(0, 0)
                sample = if (color ushr 24 == 0) null else position to (color or 0xff000000.toInt())
            }
            down.consume()
            try {
                if (drawing && inside && shape == null) model.stroke = listOf(start)
                if (pickingInk) sampleAt(down.position)
                while (true) {
                    val event = awaitPointerEvent()
                    val fingers = event.changes.count { it.pressed }
                    if (fingers > 1) handle = false
                    if (fingers > 1 || (event.changes.first().position - down.position).getDistance() >
                        viewConfiguration.touchSlop) tap = false
                    if (fingers == 0) {
                        if (!navigating && pickingInk) sampleAt(event.changes.first().position)
                        if (!navigating && tap) {
                            val hit = initial.shapeAt(start, 9.dp.toPx() / view.scale)
                            if (!handle || hit != null) model.selectShape(hit)
                            return@awaitEachGesture
                        }
                        if (!navigating && drawing && shape != null) updateShape(event.changes.first().position)
                        break
                    }
                    // Once a second finger joins, cancel the tentative one-finger
                    // edit and stay in navigation until every finger has lifted.
                    if (!navigating && fingers >= 2 && !transformLayer) {
                        if (crop && model.edit != initial) model.change(initial, commit = false)
                        model.stroke = emptyList()
                        sample = null
                        navigating = true
                    }
                    if (navigating) {
                        val focus = event.calculateCentroid(useCurrent = false)
                        if (focus.isSpecified) {
                            model.canvasZoom = viewport().transform(focus, event.calculatePan(), event.calculateZoom())
                        }
                    } else {
                        val pointer = event.changes.first { it.pressed }
                        val p = view.point(pointer.position)
                        when {
                            pickingInk -> sampleAt(pointer.position)
                            crop -> {
                                val rect = initial.crop.drag(p.x-start.x,p.y-start.y,
                                    if (corner) sx else 0, if (corner) sy else 0,source.bounds)
                                model.change(initial.copy(crop = rect),false)
                            }
                            shape != null -> updateShape(pointer.position)
                            drawing -> {
                                val delta = p-model.stroke.last()
                                if (hypot(delta.x,delta.y)*view.scale >= 2f &&
                                    !(model.tool == Tool.Cutout && model.mode == MaskMode.Wand)) {
                                    model.stroke = model.stroke+p
                                }
                            }
                            editingShape && tap -> Unit
                            handle && fingers == 1 && selected != null -> {
                                val from = start - selected.center
                                val to = p - selected.center
                                val distance = hypot(from.x, from.y)
                                if (distance > 0f) {
                                    val ratio = hypot(to.x, to.y) / distance
                                    val turn = atan2(from.x * to.y - from.y * to.x, from.x * to.x + from.y * to.y)
                                    model.setLayer(selected.copy(scale = (selected.scale * ratio).coerceIn(.05f, 6f),
                                        angle = (selected.angle + turn * 180f / PI.toFloat()) % 360), false)
                                }
                            }
                            transformLayer -> model.current?.let { layer ->
                                val shift = view.point(event.calculatePan())-view.point(Offset.Zero)
                                val pos = frame.toFrame(layer.center+shift)
                                val bounded = Point(pos.x.coerceIn(0f,frame.width),pos.y.coerceIn(0f,frame.height))
                                model.setLayer(layer.copy(center = frame.toSource(bounded),
                                    scale = (layer.scale*event.calculateZoom()).coerceIn(.05f,6f),
                                    angle = (layer.angle+event.calculateRotation()*frame.sx*frame.sy)%360),false)
                            }
                        }
                    }
                    event.changes.forEach { it.consume() }
                }
                if (!navigating) when {
                    pickingInk -> sample?.let { pick(it.second) }
                    drawing -> model.applyStroke()
                    else -> model.finish()
                }
            } finally {
                sample = null
                pixel?.recycle()
                model.stroke = emptyList()
            }
        }
    }) {
        val edit = model.edit
        val doodling = !compare && model.tool == Tool.Doodle && model.stroke.isNotEmpty()
        val eraser = if (doodling && model.erasing) DoodleStroke.create(model.stroke, model.doodleWidth) else null
        val preview = if (doodling && !model.erasing) model.doodleLayer(model.stroke, 0) else null
        val shown = when {
            compare -> original
            crop -> original.copy(tone = edit.tone,layers = edit.layers)
            preview != null -> edit.copy(layers = edit.layers + preview)
            else -> edit
        }
        val view = Viewport(size.width,size.height,shown.frame,model.canvasZoom)
        val scale = view.scale
        if (scale <= 0f) return@Canvas
        drawIntoCanvas { target ->
            with(target.nativeCanvas) {
                save()
                clipRect(0f, 0f, size.width, size.height)
                translate(view.left,view.top)
                scale(scale,scale)
                val frame = shown.frame
                clipRect(0f,0f,frame.width,frame.height)
                drawColor(canvasBase)
                if (shown.background == 0) {
                    val tile = 10.dp.toPx()/scale
                    val checker = Paint().apply { color = checkerColor }
                    val visible = clipBounds
                    val firstColumn = (visible.left / tile).toInt()
                    for (j in (visible.top/tile).toInt()..(visible.bottom/tile).toInt()) {
                        for (i in (firstColumn + (firstColumn + j) % 2)..(visible.right/tile).toInt() step 2)
                            drawRect(i*tile,j*tile,(i+1)*tile,(j+1)*tile,checker)
                    }
                }
                val selection = when {
                    compare || pickingInk -> null
                    model.tool == Tool.Layers -> model.selected
                    else -> model.selectedShape?.id
                }
                drawPhoto(this, if (compare) source else model.preview ?: source, shown, selection,
                    if (editingShape) scale / density else scale, eraser) { model.images[it.content] }
                if (crop && !compare) guides(edit.crop,source.bounds,scale)
                if (eraser != null) {
                    val center = frame.toFrame(model.stroke.last())
                    val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
                    rim.strokeWidth = 3.dp.toPx() / scale
                    drawCircle(center.x, center.y, model.doodleWidth / 2, rim)
                    rim.color = android.graphics.Color.WHITE
                    rim.strokeWidth = 1.5.dp.toPx() / scale
                    drawCircle(center.x, center.y, model.doodleWidth / 2, rim)
                }
                if (model.tool == Tool.Cutout && model.stroke.isNotEmpty() && !compare) {
                    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = if (model.mode == MaskMode.Restore) 0x9972ffbf.toInt() else 0x99ff6578.toInt()
                    }
                    brush(this,model.stroke.map(frame::toFrame),model.brushSize*model.unit,ink)
                }
                restore()
            }
        }
        sample?.let { (point, color) ->
            val radius = 19.dp.toPx()
            val bubble = Offset(point.x, if (point.y > radius * 4) point.y - radius * 3 else point.y + radius * 3)
            drawCircle(Color.Black, 9.dp.toPx(), point, style = Stroke(4.dp.toPx()))
            drawCircle(Color.White, 9.dp.toPx(), point, style = Stroke(2.dp.toPx()))
            drawCircle(Color.Black, radius + 1.dp.toPx(), bubble)
            drawCircle(Color.White, radius, bubble)
            drawCircle(Color(color), radius - 2.dp.toPx(), bubble)
        }
    }
}
