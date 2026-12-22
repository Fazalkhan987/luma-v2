package dev.luma.gallery

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal sealed interface DrawingStyle { val name: String }
internal enum class BrushStyle : DrawingStyle { Pen, Marker, Outline, Dashed, Dotted }
internal enum class DoodleShape(val hint: String) : DrawingStyle {
    Circle("Drag from the center to set the radius"),
    Rectangle("Drag from one corner to the opposite corner"),
    Line("Drag between the line’s endpoints"),
    Arrow("Drag from the tail to the arrowhead")
}

internal data class Figure(val type: DoodleShape, val start: Point, val end: Point, val filled: Boolean)

private fun Layer.toLocalMatrix() = Matrix().apply {
    setTranslate(-center.x, -center.y)
    postRotate(-angle)
    postScale((if (flipped) -1f else 1f) / scale, 1f / scale)
}

internal fun Layer.toLayerPoint(point: Point): Point {
    val xy = floatArrayOf(point.x, point.y)
    toLocalMatrix().mapPoints(xy)
    return Point(xy[0], xy[1])
}

// Prefer visible ink to the hollow interior of a shape over it.
internal fun PhotoEdit.shapeAt(point: Point, tolerance: Float): Layer? {
    var interior: Layer? = null
    for (layer in layers.asReversed()) {
        val drawing = layer.drawing ?: continue
        val figure = drawing.figure ?: continue
        if (!layer.visible || layer.opacity == 0f) continue
        val local = layer.toLayerPoint(point)
        if (drawing.intersects(local, tolerance / layer.scale)) return layer
        if (interior == null && !figure.filled && figure.type != DoodleShape.Line) {
            val solid = drawing.restyle(layer.size, true)
            if (solid.intersects(local, tolerance / layer.scale)) interior = layer
        }
    }
    return interior
}

// Filled vector outlines keep opacity uniform even when a stroke crosses itself.
// Paths are never modified after construction, so undo snapshots can share them.
internal class DoodleStroke private constructor(
    val style: DrawingStyle, private val shape: Path,
    val figure: Figure? = null, private val cuts: Path? = null
) {
    @Suppress("DEPRECATION")
    private val bounds = RectF().also { shape.computeBounds(it, true) }

    fun draw(canvas: Canvas, paint: Paint): RectF {
        canvas.drawPath(shape, paint)
        return RectF(bounds)
    }

    fun clipOut(canvas: Canvas) {
        canvas.clipOutPath(shape)
    }

    fun intersects(point: Point, radius: Float): Boolean {
        if (point.x !in bounds.left-radius..bounds.right+radius ||
            point.y !in bounds.top-radius..bounds.bottom+radius) return false
        val touch = Path().apply { addCircle(point.x, point.y, radius, Path.Direction.CW) }
        return touch.op(shape, Path.Op.INTERSECT) && !touch.isEmpty
    }

    fun nearHandle(point: Point, unit: Float): Boolean {
        val pad = 9 * unit
        return hypot(point.x - bounds.left + pad, point.y - bounds.top + pad) < 16 * unit ||
            hypot(point.x - bounds.right - pad, point.y - bounds.bottom - pad) < 16 * unit
    }

    fun restyle(width: Float, filled: Boolean): DoodleStroke {
        val spec = checkNotNull(figure)
        val next = checkNotNull(DoodleStroke.figure(spec.type, spec.start, spec.end, width, filled))
        if (cuts == null) return next
        val result = Path()
        if (!result.op(next.shape, cuts, Path.Op.DIFFERENCE)) return this
        return DoodleStroke(style, result, next.figure, cuts)
    }

    // The live eraser is in source pixels. Store the cut in layer coordinates so
    // it follows the drawing when the user moves, flips, rotates or resizes it.
    fun erase(layer: Layer): Layer? {
        val ink = layer.drawing ?: return layer
        if (!layer.visible || layer.opacity == 0f) return layer
        val inverse = layer.toLocalMatrix()
        val area = RectF()
        inverse.mapRect(area, bounds)
        if (!RectF.intersects(area, ink.bounds)) return layer
        val cut = Path()
        shape.transform(inverse, cut)
        val result = Path()
        if (!result.op(ink.shape, cut, Path.Op.INTERSECT) || result.isEmpty) return layer
        if (!result.op(ink.shape, cut, Path.Op.DIFFERENCE)) return layer
        if (result.isEmpty) return null
        val cuts = when {
            ink.figure == null -> null
            ink.cuts == null -> cut
            else -> Path(ink.cuts).apply { op(cut, Path.Op.UNION) }
        }
        return layer.copy(drawing = DoodleStroke(ink.style, result, ink.figure, cuts))
    }

    companion object {
        fun figure(type: DoodleShape, start: Point, end: Point, width: Float, filled: Boolean): DoodleStroke? {
            val delta = end - start
            val length = hypot(delta.x, delta.y)
            if (length == 0f) return null
            val path = Path()
            var weight = width
            when (type) {
                DoodleShape.Circle -> {
                    path.addCircle(start.x, start.y, length, Path.Direction.CW)
                    weight = min(width, length)
                }
                DoodleShape.Rectangle -> {
                    val side = min(abs(delta.x), abs(delta.y))
                    if (side == 0f) return null
                    path.addRect(min(start.x, end.x), min(start.y, end.y),
                        max(start.x, end.x), max(start.y, end.y), Path.Direction.CW)
                    weight = min(width, side / 2)
                }
                DoodleShape.Line -> {
                    path.moveTo(start.x, start.y)
                    path.lineTo(end.x, end.y)
                }
                DoodleShape.Arrow -> {
                    // One closed silhouette keeps the head and shaft at the same opacity.
                    val along = delta * (1f / length)
                    val across = Point(-along.y, along.x)
                    val shaft = min(width, length * .09f)
                    val head = min(length * .42f, max(length * .22f, shaft * 4f))
                    val neck = end - along * head
                    fun vertex(p: Point) = path.lineTo(p.x, p.y)
                    val tail = start - across * shaft
                    path.moveTo(tail.x, tail.y)
                    vertex(neck - across * shaft)
                    vertex(neck - across * (head * .65f))
                    vertex(end)
                    vertex(neck + across * (head * .65f))
                    vertex(neck + across * shaft)
                    vertex(start + across * shaft)
                    path.close()
                    weight = shaft * .55f
                }
            }
            val spec = Figure(type, start, end, filled && type != DoodleShape.Line)
            if (spec.filled) return DoodleStroke(type, path, spec)
            val outline = Path()
            Paint().apply {
                style = Paint.Style.STROKE
                strokeWidth = weight
                strokeCap = Paint.Cap.ROUND
                strokeJoin = if (type == DoodleShape.Rectangle) Paint.Join.MITER else Paint.Join.ROUND
            }.getFillPath(path, outline)
            return DoodleStroke(type, outline, spec)
        }

        fun create(points: List<Point>, width: Float, style: BrushStyle = BrushStyle.Pen): DoodleStroke {
            require(points.isNotEmpty() && width > 0f)
            val first = points.first()
            val line = Path().apply {
                moveTo(first.x, first.y)
                for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
            }
            val brush = Paint().apply {
                this.style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
            brush.pathEffect = when (style) {
                BrushStyle.Dashed -> DashPathEffect(floatArrayOf(2.5f * width, 1.8f * width), 0f)
                BrushStyle.Dotted -> DashPathEffect(floatArrayOf(.01f * width, 1.65f * width), 0f)
                else -> null
            }
            fun outline(size: Float): Path {
                val result = Path()
                if (points.size == 1) {
                    result.addCircle(first.x, first.y, size / 2, Path.Direction.CW)
                } else {
                    brush.strokeWidth = size
                    brush.getFillPath(line, result)
                }
                return result
            }

            val shape = when (style) {
                BrushStyle.Marker -> {
                    // A tilted, broad nib changes thickness with drawing direction.
                    val nib = Matrix().apply { setScale(.4f, 1.55f); postRotate(30f) }
                    val inverse = Matrix()
                    nib.invert(inverse)
                    line.transform(inverse)
                    val result = if (points.size == 1) {
                        val center = floatArrayOf(first.x, first.y)
                        inverse.mapPoints(center)
                        Path().apply { addCircle(center[0], center[1], width / 2, Path.Direction.CW) }
                    } else outline(width)
                    result.apply { transform(nib) }
                }
                BrushStyle.Outline -> outline(width).apply {
                    op(outline(width * .52f), Path.Op.DIFFERENCE)
                }
                else -> outline(width)
            }
            return DoodleStroke(style, shape)
        }
    }
}
