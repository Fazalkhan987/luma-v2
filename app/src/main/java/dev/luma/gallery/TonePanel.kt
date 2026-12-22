package dev.luma.gallery

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun TonePanel(model: StudioModel) {
    val colors = MaterialTheme.colorScheme
    val tone = model.edit.tone
    var group by rememberSaveable { mutableStateOf<FilterGroup?>(null) }
    var adjustment by rememberSaveable { mutableStateOf<Adjustment?>(null) }
    val scroll = rememberScrollState()
    val groupsScroll = rememberScrollState()
    val presetsScroll = rememberScrollState()
    val filtering = model.tool == Tool.Filters
    BackHandler(filtering && group != null) { group = null }
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row {
            for (tab in listOf(Tool.Filters, Tool.Adjust)) {
                val active = tab == model.tool
                Box(Modifier.widthIn(min = 100.dp).height(48.dp).selectable(active, role = Role.Tab) {
                    model.tool = tab
                }, contentAlignment = Alignment.Center) {
                    Text(tab.name, Modifier.padding(horizontal = 14.dp), fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, color = if (active) colors.primary else colors.onSurface)
                    if (active) Spacer(Modifier.align(Alignment.BottomCenter).size(60.dp, 2.dp)
                        .background(colors.primary, CircleShape))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (filtering) {
            val bitmap = model.source?.bitmap ?: return@Column
            val photo = remember(bitmap) { bitmap.asImageBitmap() }
            val category = group
            if (category == null) {
                FilterGroups(photo, tone.look, groupsScroll) {
                    if (it == null) model.previewTone(tone.copy(look = Look.Original, strength = 1f))
                    else group = it
                }
            } else {
                FilterCollection(photo, tone, category, presetsScroll, { group = null }, model::previewTone)
            }
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 4.dp)) {
                for (item in Adjustment.entries) {
                    val active = item == adjustment
                    val changed = if (item == Adjustment.Curve) tone.detail.curve != linearCurve else item.read(tone) != 0f
                    val tint = if (active || changed) colors.primary else colors.onSurfaceVariant
                    Column(Modifier.widthIn(min = 70.dp).clip(RoundedCornerShape(12.dp))
                        .selectable(active) { adjustment = if (active) null else item }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(48.dp).background(
                            if (active) colors.primaryContainer else colors.surfaceContainerHigh, CircleShape
                        ).border(1.5.dp, if (active) colors.primary else Color.Transparent, CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(item.icon, null, Modifier.size(24.dp), tint)
                            if (changed) Spacer(Modifier.align(Alignment.BottomCenter).size(5.dp)
                                .background(colors.primary, CircleShape))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(item.label, color = tint, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
            adjustment?.let { item ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (item == Adjustment.Curve) {
                        CurveEditor(tone.detail.curve, Modifier.weight(1f)) {
                            model.previewTone(tone.copy(detail = tone.detail.copy(curve = it)))
                        }
                    } else {
                        val value = item.read(tone)
                        Slider(value, { model.previewTone(item.write(tone, (it * 100).roundToInt() / 100f)) },
                            Modifier.weight(1f).semantics { contentDescription = item.label },
                            valueRange = item.minimum..1f)
                        Text((value * 100).roundToInt().toString(), Modifier.padding(start = 8.dp).widthIn(min = 32.dp),
                            fontSize = 12.sp, color = colors.primary)
                    }
                    IconButton(onClick = {
                        model.previewTone(if (item == Adjustment.Curve) tone.copy(detail = tone.detail.copy(curve = linearCurve))
                            else item.write(tone, 0f))
                    }) { Icon(Icons.Rounded.RestartAlt, "Reset ${item.label}") }
                }
            }
        }
    }
}

@Composable
private fun FilterGroups(photo: ImageBitmap, selected: Look, scroll: ScrollState, open: (FilterGroup?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val size = ((maxWidth - 28.dp) / 6).coerceIn(56.dp, 76.dp)
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
            for (cover in listOf(Look.Original, Look.Vivid, Look.Violet, Look.Saffron, Look.Cyanotype, Look.Morning)) {
                val active = selected.group == cover.group
                val shape = RoundedCornerShape(4.dp)
                Box(Modifier.size(size).clip(shape).background(colors.surfaceContainerHighest)
                    .border(2.5.dp, if (active) colors.primary else Color.Transparent, shape)
                    .selectable(active) { open(cover.group) }) {
                    if (cover == Look.Original) {
                        Icon(Icons.Rounded.Block, null, Modifier.align(Alignment.TopCenter)
                            .padding(top = 6.dp).size(size * .44f))
                    } else FilterThumbnail(photo, cover, Modifier.fillMaxSize())
                    val band = when (cover.group) {
                        null -> Color.Black
                        FilterGroup.Popular -> Color(0xff256198)
                        FilterGroup.Colorful -> Color(0xff826300)
                        FilterGroup.Food -> Color(0xffa33748)
                        FilterGroup.Art -> Color(0xff596812)
                        FilterGroup.Daily -> Color(0xff94530b)
                    }
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(band.copy(alpha = .82f)),
                        contentAlignment = Alignment.Center) {
                        Text(cover.group?.name ?: "None", color = Color.White, fontSize = 12.sp, lineHeight = 18.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterCollection(photo: ImageBitmap, tone: Adjustments, group: FilterGroup, scroll: ScrollState,
                             back: () -> Unit, change: (Adjustments) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 4.dp)) {
        IconButton(onClick = back, modifier = Modifier.padding(top = 6.dp)
            .background(colors.surfaceContainerHighest, CircleShape)) {
            Icon(Icons.AutoMirrored.Rounded.Undo, "Back to filter groups")
        }
        Row(Modifier.horizontalScroll(scroll).padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (preset in Look.entries.filter { it.group == group }) {
                val active = preset == tone.look
                val shape = RoundedCornerShape(4.dp)
                Column(Modifier.selectable(active) {
                    if (!active) change(tone.copy(look = preset, strength = 1f))
                }, horizontalAlignment = Alignment.CenterHorizontally) {
                    FilterThumbnail(photo, preset, Modifier.size(60.dp).clip(shape)
                        .border(2.5.dp, if (active) colors.primary else Color.Transparent, shape))
                    Text(preset.label ?: preset.name, color = if (active) colors.primary else colors.onSurface,
                        fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
    if (tone.look.group == group) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            Dial("Intensity", tone.strength) { change(tone.copy(strength = it)) }
        }
    }
}

@Composable
private fun FilterThumbnail(photo: ImageBitmap, preset: Look, modifier: Modifier) {
    val filter = remember(preset) {
        ColorFilter.colorMatrix(ColorMatrix(Adjustments(look = preset).matrix().array))
    }
    Image(photo, null, modifier, contentScale = ContentScale.Crop, colorFilter = filter)
}

private enum class Adjustment(
    val label: String,
    val icon: ImageVector,
    val minimum: Float = -1f,
    val read: Adjustments.() -> Float,
    val write: Adjustments.(Float) -> Adjustments
) {
    Curve("Curve", Icons.Rounded.ShowChart, read = { 0f }, write = { this }),
    Brightness("Brightness", Icons.Rounded.BrightnessMedium, read = { brightness }, write = { copy(brightness = it) }),
    Contrast("Contrast", Icons.Rounded.Contrast, read = { contrast }, write = { copy(contrast = it) }),
    Hue("Hue", Icons.Rounded.Palette, read = { hue }, write = { copy(hue = it) }),
    Saturation("Saturation", Icons.Rounded.Tonality, read = { saturation }, write = { copy(saturation = it) }),
    Exposure("Exposure", Icons.Rounded.WbTwilight, read = { exposure }, write = { copy(exposure = it) }),
    Shadow("Shadow", Icons.Rounded.CloudQueue, read = { detail.shadow }, write = { copy(detail = detail.copy(shadow = it)) }),
    Temperature("Temperature", Icons.Rounded.Thermostat, read = { warmth }, write = { copy(warmth = it) }),
    Vignette("Vignette", Icons.Rounded.Vignette, read = { detail.vignette }, write = { copy(detail = detail.copy(vignette = it)) }),
    Sharpness("Sharpness", Icons.Rounded.ChangeHistory, 0f, { detail.sharpness }, { copy(detail = detail.copy(sharpness = it)) }),
    Grain("Grain", Icons.Rounded.Grain, 0f, { detail.grain }, { copy(detail = detail.copy(grain = it)) }),
    FishEye("Fish Eye", Icons.Rounded.Camera, 0f, { detail.fishEye }, { copy(detail = detail.copy(fishEye = it)) }),
    Separation("Separation", Icons.Rounded.JoinInner, 0f, { detail.separation }, { copy(detail = detail.copy(separation = it)) }),
    Glow("Glow", Icons.Rounded.Flare, 0f, { detail.glow }, { copy(detail = detail.copy(glow = it)) })
}

@Composable
private fun CurveEditor(points: List<Float>, modifier: Modifier, update: (List<Float>) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val current by rememberUpdatedState(points)
    val change by rememberUpdatedState(update)
    val names = listOf("Blacks", "Shadows", "Midtones", "Highlights", "Whites")
    Canvas(modifier.height(116.dp).padding(vertical = 10.dp)
        .background(colors.surfaceContainerHigh, RoundedCornerShape(6.dp))
        .semantics {
            contentDescription = "Tone curve"
            customActions = names.flatMapIndexed { i, name ->
                listOf(-.05f, .05f).map { delta ->
                    CustomAccessibilityAction(if (delta > 0) "Lift $name" else "Lower $name") {
                        change(current.toMutableList().apply { this[i] = (this[i] + delta).coerceIn(0f, 1f) })
                        true
                    }
                }
            }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val index = (down.position.x / size.width * current.lastIndex).roundToInt().coerceIn(current.indices)
                fun move(y: Float) {
                    val level = (1f - y / size.height).coerceIn(0f, 1f)
                    change(current.toMutableList().apply { this[index] = level })
                }
                down.consume()
                move(down.position.y)
                while (true) {
                    val pointer = awaitPointerEvent().changes.firstOrNull { it.id == down.id && it.pressed } ?: break
                    move(pointer.position.y)
                    pointer.consume()
                }
            }
        }) {
        val w = size.width
        val h = size.height
        for (i in 1..3) {
            drawLine(colors.outlineVariant, Offset(w*i/4, 0f), Offset(w*i/4, h))
            drawLine(colors.outlineVariant, Offset(0f, h*i/4), Offset(w, h*i/4))
        }
        drawLine(colors.outline, Offset(0f, h), Offset(w, 0f))
        val path = Path().apply {
            moveTo(0f, h * (1 - points.first()))
            for (i in 1..128) {
                val t = i / 128f
                lineTo(w * t, h * (1 - points.curveAt(t)))
            }
        }
        drawPath(path, colors.primary, style = Stroke(2.dp.toPx()))
        points.forEachIndexed { i, value ->
            val center = Offset(w * i / points.lastIndex, h * (1 - value))
            drawCircle(colors.primary, 5.dp.toPx(), center)
            drawCircle(colors.surface, 2.5.dp.toPx(), center)
        }
    }
}
