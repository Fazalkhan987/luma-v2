package dev.luma.gallery

import kotlin.math.*

internal data class Point(val x: Float, val y: Float) {
    operator fun plus(other: Point) = Point(x+other.x, y+other.y)
    operator fun minus(other: Point) = Point(x-other.x, y-other.y)
    operator fun times(scale: Float) = Point(x*scale,y*scale)
    fun turn(quarters: Int) = when ((quarters % 4 + 4) % 4) {
        1 -> Point(-y,x)
        2 -> Point(-x,-y)
        3 -> Point(y,-x)
        else -> this
    }
}

internal data class CropBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right-left
    val height get() = bottom-top
    val center get() = Point((left+right)/2,(top+bottom)/2)

    // A corner has a horizontal and vertical sign. Zero means move the whole crop.
    fun drag(dx: Float, dy: Float, sx: Int, sy: Int, limit: CropBox): CropBox {
        if (sx == 0 && sy == 0) {
            val x = dx.coerceIn(-left,limit.right-right)
            val y = dy.coerceIn(-top,limit.bottom-bottom)
            return CropBox(left+x,top+y,right+x,bottom+y)
        }
        val minW = min(width, max(1f,limit.width*.04f))
        val minH = min(height, max(1f,limit.height*.04f))
        return CropBox(
            if (sx < 0) (left+dx).coerceIn(0f,right-minW) else left,
            if (sy < 0) (top+dy).coerceIn(0f,bottom-minH) else top,
            if (sx > 0) (right+dx).coerceIn(left+minW,limit.right) else right,
            if (sy > 0) (bottom+dy).coerceIn(top+minH,limit.bottom) else bottom
        )
    }

    fun aspect(ratio: Float): CropBox {
        if (ratio == 0f) return this
        val w = min(width,height*ratio)
        val h = min(height,width/ratio)
        return CropBox(center.x-w/2,center.y-h/2,center.x+w/2,center.y+h/2)
    }
}

internal enum class Tool { Crop, Text, Filters, Adjust, Fit, Stickers, Cutout, Doodle, HDR, Mirror, Add, Layers, Resize }
internal val Tool?.isToneTool get() = this == Tool.Filters || this == Tool.Adjust
internal enum class MaskMode { Wand, Erase, Restore }
internal data class MaskStroke(val mode: MaskMode, val points: List<Point>, val width: Float)
internal enum class Kind { Text, Sticker, Image, Drawing }

internal data class Layer(
    val id: Int, val kind: Kind, val center: Point, val size: Float,
    val content: String = "", val color: Int = -1, val drawing: DoodleStroke? = null,
    val angle: Float = 0f, val scale: Float = 1f, val opacity: Float = 1f,
    val visible: Boolean = true, val flipped: Boolean = false, val bold: Boolean = true
) {
    val label get() = when (kind) {
        Kind.Text -> content.take(26)
        Kind.Sticker -> "$content  Sticker"
        Kind.Drawing -> drawing?.style?.name ?: kind.name
        else -> kind.name
    }
}

internal data class Adjustments(
    val exposure: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f,
    val warmth: Float = 0f, val brightness: Float = 0f, val hue: Float = 0f,
    val detail: Detail = Detail(),
    val look: Look = Look.Original, val strength: Float = 1f
)

// Keep the expensive pixel operations separate from the live color matrix.
internal data class Detail(
    val curve: List<Float> = linearCurve, val shadow: Float = 0f, val vignette: Float = 0f,
    val sharpness: Float = 0f, val grain: Float = 0f, val fishEye: Float = 0f,
    val separation: Float = 0f, val glow: Float = 0f
)

internal val linearCurve = listOf(0f, .25f, .5f, .75f, 1f)

// Cubic Hermite interpolation with flat tangents at extrema to prevent overshoot.
internal fun List<Float>.curveAt(input: Float): Float {
    val position = input.coerceIn(0f, 1f) * lastIndex
    val i = min(position.toInt(), lastIndex - 1)
    val t = position - i
    fun slope(k: Int): Float {
        if (k == 0) return this[1] - first()
        if (k == lastIndex) return last() - this[k - 1]
        val a = this[k] - this[k - 1]
        val b = this[k + 1] - this[k]
        return if (a * b <= 0f) 0f else 2f * a * b / (a + b)
    }
    return this[i] + (this[i + 1] - this[i]) * t * t * (3 - 2 * t) +
        t * (1 - t) * ((1 - t) * slope(i) - t * slope(i + 1))
}

internal data class PhotoEdit(
    val crop: CropBox, val quarterTurns: Int = 0, val flipX: Boolean = false, val flipY: Boolean = false,
    val aspect: Float = 0f, val margin: Float = 0f, val background: Int = 0,
    val longEdge: Int? = null, val tone: Adjustments = Adjustments(), val hdr: Float = 0f,
    val masks: List<MaskStroke> = emptyList(), val tolerance: Float = 36f,
    val layers: List<Layer> = emptyList()
) {
    val frame get() = Frame(this)
}

// All editable objects and brush widths live in original oriented photo pixels.
// Only the viewport and the output raster have different pixel densities.
internal class Frame(val edit: PhotoEdit) {
    val sx = if (edit.flipX) -1f else 1f
    val sy = if (edit.flipY) -1f else 1f
    val rotated = edit.quarterTurns % 2 != 0
    private val w = if (rotated) edit.crop.height else edit.crop.width
    private val h = if (rotated) edit.crop.width else edit.crop.height
    val width = max(w,h*edit.aspect) * (1 + 2*edit.margin)
    val height = (if (edit.aspect > 0) max(h,w/edit.aspect) else h) * (1 + 2*edit.margin)
    val center = Point(width/2,height/2)
    val nativeEdge = max(width,height).roundToInt().coerceAtLeast(1)
    val scale = (edit.longEdge ?: nativeEdge) / max(width,height)
    val outW = (width*scale).roundToInt().coerceAtLeast(1)
    val outH = (height*scale).roundToInt().coerceAtLeast(1)

    fun toSource(position: Point): Point {
        val delta = position-center
        return Point(sx*delta.x,sy*delta.y).turn(-edit.quarterTurns)+edit.crop.center
    }

    fun toFrame(position: Point): Point {
        val delta = (position-edit.crop.center).turn(edit.quarterTurns)
        return center+Point(sx*delta.x,sy*delta.y)
    }
}

internal class EditHistory(initial: PhotoEdit) {
    private val past = ArrayDeque<PhotoEdit>()
    private val future = ArrayDeque<PhotoEdit>()
    var current = initial
        private set
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun commit(edit: PhotoEdit) {
        if (edit == current) return
        if (past.size == 60) past.removeFirst()
        past.addLast(current)
        current = edit
        future.clear()
    }
    fun undo() {
        if (canUndo) { future.addLast(current); current = past.removeLast() }
    }
    fun redo() {
        if (canRedo) { past.addLast(current); current = future.removeLast() }
    }
}
