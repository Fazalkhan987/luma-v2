package dev.luma.gallery

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import java.util.Locale

internal fun Int.hexColor() = String.format(Locale.ROOT, "#%06X", this and 0xffffff)

internal enum class InkFormat(val example: String, val hint: String) {
    HEX("#00A878", "Use 3 or 6 hex digits, with or without #"),
    RGB("0, 168, 120", "Red, green, blue from 0 to 255"),
    HSV("163, 100%, 66%", "Hue 0–360°, saturation and value 0–100%"),
    HSL("163, 100%, 33%", "Hue 0–360°, saturation and lightness 0–100%");

    fun format(color: Int): String {
        val r = AndroidColor.red(color)
        val g = AndroidColor.green(color)
        val b = AndroidColor.blue(color)
        return when (this) {
            HEX -> color.hexColor()
            RGB -> "$r, $g, $b"
            HSV, HSL -> {
                val values = FloatArray(3)
                if (this == HSV) AndroidColor.colorToHSV(color, values)
                else ColorUtils.RGBToHSL(r, g, b, values)
                String.format(Locale.ROOT, "%.2f, %.2f%%, %.2f%%", values[0], values[1]*100, values[2]*100)
            }
        }
    }

    fun parse(input: String): Int? {
        val text = input.trim()
        if (this == HEX) {
            val digits = text.removePrefix("#")
            if (digits.length !in listOf(3, 6) || digits.any { it.digitToIntOrNull(16) == null }) return null
            val full = if (digits.length == 3) digits.map { "$it$it" }.joinToString("") else digits
            return full.toInt(16) or 0xff000000.toInt()
        }
        // Accept both plain triplets and the rgb(...) copied by Gallery's color picker.
        val body = if (text.startsWith("$name(", ignoreCase = true) && text.endsWith(')'))
            text.substring(4, text.lastIndex).trim() else text
        val fields = if (',' in body) body.split(',').map { it.trim() } else body.split(Regex("\\s+"))
        if (fields.size != 3) return null
        if (this == RGB) {
            val values = fields.map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return null }
            return AndroidColor.rgb(values[0], values[1], values[2])
        }
        val values = FloatArray(3) { i ->
            val number = fields[i].removeSuffix(if (i == 0) "°" else "%").toFloatOrNull() ?: return null
            val limit = if (i == 0) 360f else 100f
            if (number !in 0f..limit) return null
            if (i == 0) number % 360f else number / 100f
        }
        return if (this == HSV) AndroidColor.HSVToColor(values) else ColorUtils.HSLToColor(values)
    }
}

@Composable
private fun InkSwatch(color: Int, modifier: Modifier) {
    Box(modifier.background(Color(color), CircleShape)
        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

@Composable
internal fun DoodleBrushes(model: StudioModel, picking: Boolean, setPicking: (Boolean) -> Unit) {
    val selected = model.selectedShape
    var custom by rememberSaveable { mutableStateOf(false) }
    fun choose(color: Int) {
        setPicking(false)
        model.chooseInk(color)
    }
    if (selected != null) {
        Strip {
            for (layer in model.edit.layers.asReversed()) {
                if (layer.visible && layer.drawing?.figure != null) {
                    Choice("${layer.id} · ${layer.label}", selected.id == layer.id) {
                        setPicking(false)
                        model.selectShape(layer)
                    }
                }
            }
        }
    } else DrawingStyles(model, setPicking)
    val color = selected?.color ?: model.ink
    Swatches(color, leading = {
        FilterChip(picking, { model.erasing = false; setPicking(!picking) }, label = { Text("Pick color") },
            leadingIcon = { Icon(Icons.Rounded.Colorize, null, Modifier.size(18.dp)) })
        OutlinedButton(onClick = { setPicking(false); custom = true },
            modifier = Modifier.semantics { contentDescription = "Custom color" },
            contentPadding = PaddingValues(horizontal = 12.dp)) {
            InkSwatch(color, Modifier.size(20.dp))
            Text(color.hexColor(), Modifier.padding(horizontal = 8.dp), fontFamily = FontFamily.Monospace)
            Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp))
        }
    }) { choose(it) }
    if (custom) InkDialog(color, if (selected != null) "Shape color" else "Brush color", dismiss = { custom = false }) {
        choose(it)
        custom = false
    }
}

@Composable
private fun DrawingStyles(model: StudioModel, setPicking: (Boolean) -> Unit) {
    val styles: List<DrawingStyle> = if (model.shapeMode) DoodleShape.entries else BrushStyle.entries
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
        for (style in styles) {
            val active = !model.erasing && (style == model.brushStyle || style == model.shape)
            val colors = MaterialTheme.colorScheme
            val tint = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
            val sample = remember(style, model.fillShapes) {
                when (style) {
                    is BrushStyle -> DoodleStroke.create(listOf(Point(4f, 12f), Point(44f, 6f)), 5f, style)
                    is DoodleShape -> {
                        val (start, end) = when (style) {
                            DoodleShape.Circle -> Point(24f, 9f) to Point(31f, 9f)
                            DoodleShape.Rectangle -> Point(12f, 3f) to Point(36f, 15f)
                            DoodleShape.Line -> Point(9f, 15f) to Point(39f, 3f)
                            DoodleShape.Arrow -> Point(7f, 9f) to Point(41f, 9f)
                        }
                        checkNotNull(DoodleStroke.figure(style, start, end, 2f, model.fillShapes))
                    }
                }
            }
            Column(Modifier.widthIn(min = 60.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                .background(if (active) colors.primaryContainer else Color.Transparent)
                .selectable(active, role = Role.RadioButton) {
                    setPicking(false)
                    model.erasing = false
                    when (style) {
                        is DoodleShape -> model.shape = style
                        is BrushStyle -> model.brushStyle = style
                    }
                }.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Canvas(Modifier.size(48.dp, 18.dp)) {
                    drawIntoCanvas {
                        val canvas = it.nativeCanvas
                        canvas.save()
                        canvas.scale(density, density)
                        sample.draw(canvas, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = tint.toArgb()
                        })
                        canvas.restore()
                    }
                }
                Text(style.name, style = MaterialTheme.typography.labelSmall, color = tint)
            }
        }
    }
}

@Composable
private fun InkDialog(initial: Int, title: String, dismiss: () -> Unit, apply: (Int) -> Unit) {
    var format by rememberSaveable { mutableStateOf(InkFormat.HEX) }
    var input by rememberSaveable { mutableStateOf(initial.hexColor()) }
    val parsed = format.parse(input)
    val colors = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InkSwatch(parsed ?: initial, Modifier.size(46.dp))
                Column(Modifier.padding(start = 12.dp)) {
                    Text((parsed ?: initial).hexColor(), fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleMedium)
                    Text("RGB  " + InkFormat.RGB.format(parsed ?: initial), style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(Modifier.fillMaxWidth().background(colors.surfaceContainerHighest, RoundedCornerShape(12.dp))) {
                for (option in InkFormat.entries) {
                    val active = option == format
                    Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (active) colors.primaryContainer else Color.Transparent)
                        .selectable(active, role = Role.Tab) {
                            if (!active) {
                                input = option.format(parsed ?: initial)
                                format = option
                            }
                        }, contentAlignment = Alignment.Center) {
                        Text(option.name, color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("${format.name} value") },
                placeholder = { Text(format.example) },
                keyboardOptions = KeyboardOptions(capitalization = if (format == InkFormat.HEX)
                    KeyboardCapitalization.Characters else KeyboardCapitalization.None, autoCorrectEnabled = false),
                isError = parsed == null, supportingText = { Text(format.hint) })
        }
    }, confirmButton = {
        TextButton(enabled = parsed != null, onClick = { parsed?.let(apply) }) { Text("Use color") }
    }, dismissButton = {
        TextButton(onClick = dismiss) { Text("Cancel") }
    })
}
