package dev.luma.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt

@Composable
fun PhotoStudio(item: Media, gallery: GalleryModel, back: ()->Unit) {
    val app = LocalContext.current.applicationContext
    val model = viewModel<StudioModel>(key = item.key) { StudioModel(app,item.uri) }
    LaunchedEffect(model.saved) {
        if (model.saved != null) {
            gallery.refresh()
            gallery.report("Copy saved in Pictures/Luma")
            back()
        }
    }
    StudioScreen(model,back)
}

@Composable
internal fun StudioScreen(model: StudioModel, back: ()->Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    var textOpen by rememberSaveable { mutableStateOf(false) }
    var changeText by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let { model.importImage(it) } }
    val tool = model.tool
    var pickingInk by rememberSaveable(tool) { mutableStateOf(false) }
    var navigateLayers by rememberSaveable(tool) { mutableStateOf(false) }
    val close = {
        if (pickingInk) pickingInk = false
        else if (model.selectedShape != null) model.selectShape(null)
        else if (tool.isToneTool) model.exitTone(apply = false)
        else if (!model.saving) {
            model.finish()
            if (tool != null) model.tool = null
            else if (model.canUndo) confirm = true
            else back()
        }
    }
    BackHandler { close() }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Discard edits?") },text = { Text("Your original photo will stay unchanged.") },
        confirmButton = { TextButton(onClick = back) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep editing") } })
    model.error?.let { reason ->
        val dismiss = { model.error = null; if (model.source == null) back() }
        AlertDialog(onDismissRequest = dismiss,title = { Text("Couldn’t complete this edit") },
            text = { Text(reason) },confirmButton = { TextButton(onClick = dismiss) { Text("OK") } })
    }
    if (textOpen) TextLayerDialog(model,changeText) { textOpen = false }
    Surface(color = MaterialTheme.colorScheme.background,modifier = Modifier.fillMaxSize()) {
        Column {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (tool.isToneTool) {
                    IconButton(onClick = close) {
                        Icon(Icons.Rounded.Close, "Discard changes", Modifier.size(28.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { model.exitTone(apply = true) }) {
                        Icon(Icons.Rounded.Check, "Apply changes", Modifier.size(28.dp))
                    }
                    return@Row
                }
                IconButton(onClick = close,enabled = !model.saving) {
                    Icon(if (tool == null) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,"Back")
                }
                Spacer(Modifier.weight(1f))
                IconButton(enabled = model.canUndo && !model.saving,onClick = { model.undo() }) {
                    Icon(Icons.AutoMirrored.Rounded.Undo,"Undo")
                }
                IconButton(enabled = model.canRedo && !model.saving,onClick = { model.undo(true) }) {
                    Icon(Icons.AutoMirrored.Rounded.Redo,"Redo")
                }
                Box(Modifier.size(48.dp).semantics {
                    contentDescription = "Hold for original"
                    onClick("Toggle comparison") { comparing = !comparing; true }
                }.pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        comparing = true
                        try { tryAwaitRelease() } finally { comparing = false }
                    })
                },contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Compare,null) }
                Spacer(Modifier.weight(1f))
                Button(onClick = model::save,enabled = model.source != null && !model.saving && !model.loadingImage,
                    contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Text(if (model.saving) "Saving…" else "Save copy",maxLines = 1)
                }
            }
            if (model.source == null) {
                Box(Modifier.fillMaxSize(),contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wide = maxWidth > maxHeight*1.25f
                val select: (Tool)->Unit = {
                    pickingInk = false
                    model.finish()
                    model.selectShape(null)
                    comparing = false
                    when (it) {
                        Tool.Add -> picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                        Tool.Text -> { changeText = false; textOpen = true }
                        else -> {
                            model.tool = it
                            if (it == Tool.Layers && model.current == null) model.selected = model.edit.layers.lastOrNull()?.id
                        }
                    }
                }
                val panel: @Composable ()->Unit = {
                    Surface(color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(topStart = 22.dp,topEnd = 22.dp)) {
                        Column(Modifier.fillMaxWidth().animateContentSize()) {
                            if (tool.isToneTool) {
                                TonePanel(model)
                                return@Column
                            }
                            if (tool != null) {
                                Row(Modifier.fillMaxWidth().padding(start = 18.dp,end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    val shapes = model.edit.layers.filter { it.visible && it.drawing?.figure != null }
                                    if (tool == Tool.Doodle && shapes.isNotEmpty()) {
                                        Box(Modifier.weight(1f)) {
                                            Choice("Select", model.selectedShape != null) {
                                                pickingInk = false
                                                model.selectShape(if (model.selectedShape != null) null else
                                                    shapes.find { it.id == model.selected } ?: shapes.last())
                                            }
                                        }
                                    } else Text(tool.name,fontWeight = FontWeight.SemiBold,fontSize = 17.sp,modifier = Modifier.weight(1f))
                                    if (tool == Tool.Doodle) {
                                        Choice("Shapes", model.activeShape != null) {
                                            pickingInk = false
                                            model.shapeMode = model.activeShape == null
                                            model.selectShape(null)
                                            model.erasing = false
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Choice("Eraser", model.erasing) {
                                            pickingInk = false
                                            model.selectShape(null)
                                            model.erasing = !model.erasing
                                        }
                                    }
                                    if (tool == Tool.Layers && model.current != null) {
                                        Choice("Zoom photo", navigateLayers) { navigateLayers = !navigateLayers }
                                    }
                                    TextButton(onClick = close) { Text(if (pickingInk) "Cancel" else "Done") }
                                }
                                key(tool) {
                                    Column(Modifier.heightIn(max = if (wide) 182.dp else 200.dp)
                                        .verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                                        if (tool == Tool.Doodle) {
                                            DoodleBrushes(model, pickingInk) {
                                                comparing = false
                                                pickingInk = it
                                            }
                                        }
                                        StudioControls(model,tool) { changeText = true; textOpen = true }
                                        Spacer(Modifier.height(8.dp))
                                    }
                                }
                            }
                            ToolStrip(model,select)
                        }
                    }
                }
                val stage: @Composable (Modifier)->Unit = { modifier ->
                    Box(modifier.background(MaterialTheme.colorScheme.background),contentAlignment = Alignment.Center) {
                        PhotoStage(model,comparing,Modifier.fillMaxSize().padding(12.dp,8.dp,12.dp,36.dp)
                            .semantics { contentDescription = "Photo canvas" }, pickingInk, navigateLayers) { color ->
                            model.chooseInk(color)
                            pickingInk = false
                        }
                        val frame = model.edit.frame
                        val info = when {
                            comparing -> "Original"
                            pickingInk -> "Tap or drag on the photo to pick a color"
                            model.selectedShape != null -> "Drag to move  ·  Pinch or twist to transform"
                            tool == Tool.Doodle && model.erasing -> "Drag to erase doodles"
                            tool == Tool.Doodle && model.shapeMode -> if (model.edit.layers.any { it.drawing?.figure != null })
                                "Tap a shape to edit  ·  Drag to draw" else model.shape.hint
                            tool == Tool.Crop -> "Drag corners to crop  ·  ${frame.outW} × ${frame.outH}"
                            tool == Tool.Layers && navigateLayers -> "Drag to pan  ·  Pinch to zoom"
                            tool == Tool.Layers && model.current != null -> "Drag to move  ·  Pinch to resize or rotate"
                            tool == Tool.Cutout && model.mode == MaskMode.Wand -> "Tap the background to remove a region"
                            else -> "${frame.outW} × ${frame.outH}  ·  PNG"
                        }
                        Text(info,Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp),
                            color = if (comparing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,fontSize = 12.sp)
                        if (model.canvasZoom.factor > 1f && !comparing) {
                            FilledTonalButton(onClick = { model.canvasZoom = CanvasZoom() },
                                modifier = Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 8.dp)
                                    .semantics { contentDescription = "Reset zoom" },
                                contentPadding = PaddingValues(horizontal = 12.dp)) {
                                Icon(Icons.Rounded.ZoomOutMap, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("${(model.canvasZoom.factor * 100).roundToInt()}%", fontSize = 12.sp)
                            }
                        }
                        if (model.processing || model.loadingImage) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                    }
                }
                val sideWidth = minOf(360.dp,maxWidth*.48f)
                if (wide) Row {
                    stage(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(sideWidth).verticalScroll(rememberScrollState())) { panel() }
                } else Column {
                    stage(Modifier.weight(1f).fillMaxWidth())
                    panel()
                }
            }
        }
        if (model.saving) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = .94f))
            .clickable(enabled = true,onClick = {}),contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Text("Saving full-quality copy",Modifier.padding(16.dp))
            }
        }
    }
}

private val tools = listOf(
    Tool.Crop to Icons.Rounded.Crop, Tool.Text to Icons.Rounded.Title, Tool.Filters to Icons.Rounded.FilterVintage,
    Tool.Adjust to Icons.Rounded.Tune, Tool.Fit to Icons.Rounded.AspectRatio,
    Tool.Stickers to Icons.Rounded.SentimentSatisfiedAlt, Tool.Cutout to Icons.Rounded.ContentCut,
    Tool.Doodle to Icons.Rounded.Brush, Tool.HDR to Icons.Rounded.HdrStrong, Tool.Mirror to Icons.Rounded.Flip,
    Tool.Add to Icons.Rounded.AddPhotoAlternate, Tool.Layers to Icons.Rounded.Layers, Tool.Resize to Icons.Rounded.PhotoSizeSelectLarge
)

@Composable
private fun ToolStrip(model: StudioModel, select: (Tool)->Unit) {
    val scroll = rememberScrollState()
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(6.dp,7.dp)) {
        tools.forEach { (tool,icon) ->
            val chosen = tool == model.tool
            val tint by animateColorAsState(if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Column(Modifier.width(if (tool == Tool.Add) 84.dp else 68.dp).height(70.dp).clip(RoundedCornerShape(16.dp))
                .background(if (chosen) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                .clickable(enabled = !model.loadingImage) { select(tool) },
                horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
                Icon(icon,null,Modifier.size(27.dp),tint)
                Spacer(Modifier.height(6.dp))
                Text(if (tool == Tool.Add) "Add image" else tool.name,color = if (chosen) tint else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,maxLines = 1)
            }
        }
    }
}
