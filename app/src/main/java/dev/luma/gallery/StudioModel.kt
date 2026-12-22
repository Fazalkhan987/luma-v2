package dev.luma.gallery

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal val palette = listOf(0xffffffff,0xff15171e,0xffff5965,0xffffa65c,0xffffdc59,
    0xff80e7af,0xff51dbe5,0xff679fff,0xffbd95ff,0xffff90c2).map { it.toInt() }

internal class StudioModel(private val app: Context, private val uri: Uri) : ViewModel() {
    var source by mutableStateOf<SourcePhoto?>(null)
        private set
    var preview by mutableStateOf<SourcePhoto?>(null)
        private set
    private lateinit var history: EditHistory
    var edit by mutableStateOf(PhotoEdit(CropBox(0f,0f,1f,1f)))
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var tool by mutableStateOf<Tool?>(null)
    var canvasZoom by mutableStateOf(CanvasZoom())
    var selected by mutableStateOf<Int?>(null)
    var ink by mutableIntStateOf(palette.first())
    var brushStyle by mutableStateOf(BrushStyle.Pen)
    var shapeMode by mutableStateOf(false)
    var shape by mutableStateOf(DoodleShape.Circle)
    var fillShapes by mutableStateOf(false)
    var shapeWidth by mutableFloatStateOf(.012f)
    private var selectingShape by mutableStateOf(false)
    val selectedShape get() = if (tool == Tool.Doodle && selectingShape)
        current?.takeIf { it.visible && it.drawing?.figure != null } else null
    val activeShape get() = shape.takeIf { tool == Tool.Doodle && shapeMode && !erasing && selectedShape == null }
    var brushOpacity by mutableFloatStateOf(1f)
    var penSize by mutableFloatStateOf(.025f)
    var eraserSize by mutableFloatStateOf(.07f)
    var erasing by mutableStateOf(false)
    val doodleWidth get() = when {
        erasing -> eraserSize
        shapeMode -> shapeWidth
        else -> penSize
    } * unit
    var brushSize by mutableFloatStateOf(.025f)
    var mode by mutableStateOf(MaskMode.Wand)
    var stroke by mutableStateOf<List<Point>>(emptyList())
    var error by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf<Uri?>(null)
        private set
    var loadingImage by mutableStateOf(false)
        private set
    var processing by mutableStateOf(false)
        private set
    private var nextId = 1
    val images = mutableStateMapOf<String,Bitmap>()
    val current get() = edit.layers.find { it.id == selected }
    val unit get() = minOf(edit.frame.width,edit.frame.height)
    private data class Base(val masks: List<MaskStroke>, val tolerance: Float, val hdr: Float)
    private data class Effects(val base: Base, val detail: Detail, val crop: CropBox?)
    private fun PhotoEdit.effects() = Effects(Base(masks, tolerance, hdr), tone.detail,
        crop.takeIf { tone.detail.vignette != 0f || tone.detail.fishEye != 0f || tone.detail.separation != 0f })
    private val effects = MutableStateFlow(edit.effects())

    init {
        viewModelScope.launch {
            val photo = attempt { withContext(Dispatchers.IO) { decodePhoto(app,uri,1440) } } ?: return@launch
            source = photo
            preview = photo
            edit = PhotoEdit(photo.bounds)
            history = EditHistory(edit)
            var prepared = photo
            var cached = edit.effects().base
            // StateFlow conflates slider updates while a frame is being rendered.
            // Complete each frame so continuous input still produces live previews.
            effects.collect { fx ->
                processing = true
                try {
                    attempt {
                        withContext(Dispatchers.Default) {
                            val base = fx.base
                            if (base != cached) {
                                prepared = if (base.masks.isEmpty() && base.hdr == 0f) photo else {
                                    val result = photo.bitmap.copy(Bitmap.Config.ARGB_8888,true)
                                    cutout(result,photo.bounds,base.masks,base.tolerance)
                                    toneMap(result,base.hdr)
                                    photo.copy(bitmap = result)
                                }
                                cached = base
                            }
                            if (fx.detail == Detail()) prepared else {
                                val result = prepared.copy(bitmap = prepared.bitmap.copy(Bitmap.Config.ARGB_8888,true))
                                result.applyDetail(fx.detail, fx.crop ?: photo.bounds)
                                result
                            }
                        }
                    }?.let {
                        if (fx == effects.value || tool.isToneTool) preview = it
                    }
                } finally { processing = false }
            }
        }
    }

    private suspend fun <T> attempt(block: suspend ()->T): T? {
        try { return block() }
        catch (e: CancellationException) { throw e }
        catch (_: OutOfMemoryError) { error = "Not enough memory. Try a smaller image or output size." }
        catch (e: Exception) { error = e.localizedMessage ?: "Could not process the photo." }
        return null
    }

    fun change(value: PhotoEdit, commit: Boolean = true) {
        if (saving || source == null) return
        edit = value
        effects.value = value.effects()
        if (commit) finish()
    }

    fun finish() {
        if (source == null || tool.isToneTool) return
        history.commit(edit)
        canUndo = history.canUndo
        canRedo = history.canRedo
        if (current == null) {
            selected = null
            selectingShape = false
        }
    }

    fun previewTone(tone: Adjustments) {
        if (tool.isToneTool) change(edit.copy(tone = tone), commit = false)
    }

    fun exitTone(apply: Boolean) {
        if (!tool.isToneTool) return
        tool = null
        if (apply) finish() else change(history.current, commit = false)
    }

    fun undo(redo: Boolean = false) {
        if (saving || source == null || tool.isToneTool) return
        finish()
        if (redo) history.redo() else history.undo()
        change(history.current)
    }

    fun setLayer(layer: Layer, commit: Boolean = true) {
        change(edit.copy(layers = edit.layers.map { if (it.id == layer.id) layer else it }),commit)
    }

    fun selectShape(layer: Layer?) {
        selectingShape = layer != null
        if (layer != null) {
            selected = layer.id
            erasing = false
            shapeMode = true
        }
    }

    fun chooseInk(color: Int) {
        erasing = false
        val layer = selectedShape
        if (layer == null) ink = color else setLayer(layer.copy(color = color))
    }

    fun changeShapeStyle(width: Float? = null, fill: Boolean? = null) {
        val layer = selectedShape
        if (layer == null) {
            if (width != null) shapeWidth = width
            if (fill != null) fillShapes = fill
            return
        }
        val drawing = checkNotNull(layer.drawing)
        val spec = checkNotNull(drawing.figure)
        val size = width?.times(unit) ?: layer.size
        val filled = fill ?: spec.filled
        if (size == layer.size && filled == spec.filled) return
        val updated = drawing.restyle(size, filled)
        setLayer(layer.copy(size = size, drawing = updated), commit = width == null)
    }

    fun remove() {
        change(edit.copy(layers = edit.layers.filterNot { it.id == selected }))
    }

    fun shift(step: Int) {
        val list = edit.layers.toMutableList()
        val index = list.indexOfFirst { it.id == selected }
        if (index >= 0 && index+step in list.indices) {
            list.add(index+step,list.removeAt(index))
            change(edit.copy(layers = list))
        }
    }

    fun add(kind: Kind, content: String, color: Int = ink, bold: Boolean = true) {
        val size = when (kind) {
            Kind.Text -> minOf(unit*.11f,edit.frame.width*1.2f/content.lines().maxOf { it.length }.coerceAtLeast(1))
            Kind.Sticker -> unit*.24f
            else -> unit*.44f
        }
        val layer = Layer(nextId++,kind,edit.crop.center,size,content,color,
            angle = -90f*edit.quarterTurns + if (edit.flipY) 180f else 0f,
            flipped = edit.flipX != edit.flipY,bold = bold)
        change(edit.copy(layers = edit.layers+layer))
        selected = layer.id
        tool = Tool.Layers
    }

    fun importImage(uri: Uri) {
        if (loadingImage || saving) return
        loadingImage = true
        viewModelScope.launch {
            try {
                val key = uri.toString()
                val bitmap = images[key] ?: attempt { withContext(Dispatchers.IO) {
                    decodePhoto(app,uri,1024).bitmap
                } } ?: return@launch
                images[key] = bitmap
                add(Kind.Image,key)
            } finally { loadingImage = false }
        }
    }

    fun doodleLayer(points: List<Point>, id: Int): Layer? {
        val figure = activeShape
        if (figure != null) {
            val start = points.first()
            val end = points.last()
            val center = if (figure == DoodleShape.Circle) start else (start + end) * .5f
            val drawing = DoodleStroke.figure(figure, start - center, end - center, doodleWidth, fillShapes)
                ?: return null
            return Layer(id, Kind.Drawing, center, doodleWidth, color = ink, opacity = brushOpacity, drawing = drawing)
        }
        val center = Point((points.minOf { it.x } + points.maxOf { it.x }) / 2,
            (points.minOf { it.y } + points.maxOf { it.y }) / 2)
        return Layer(id, Kind.Drawing, center, doodleWidth, color = ink, opacity = brushOpacity,
            drawing = DoodleStroke.create(points.map { it - center }, doodleWidth, brushStyle))
    }

    fun applyStroke() {
        val points = stroke
        stroke = emptyList()
        if (points.isEmpty()) return
        if (tool == Tool.Cutout) {
            val mask = MaskStroke(mode,if (mode == MaskMode.Wand) points.take(1) else points,brushSize*unit)
            change(edit.copy(masks = edit.masks+mask))
        } else if (tool == Tool.Doodle && erasing) {
            val eraser = DoodleStroke.create(points, doodleWidth)
            val layers = edit.layers.mapNotNull { eraser.erase(it) }
            if (layers != edit.layers) change(edit.copy(layers = layers))
        } else if (tool == Tool.Doodle && brushOpacity > 0f) {
            val line = doodleLayer(points, nextId) ?: return
            nextId++
            change(edit.copy(layers = edit.layers+line))
            selected = line.id
        }
    }

    fun save() {
        if (saving || source == null || loadingImage || tool.isToneTool) return
        val snapshot = edit
        saving = true
        viewModelScope.launch {
            try { saved = attempt { exportPhoto(app,uri,snapshot) } }
            finally { saving = false }
        }
    }
}
