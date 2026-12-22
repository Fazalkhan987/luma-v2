package dev.luma.gallery

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.*

// Both preview and export work in source coordinates before drawing the color
// matrix and layers. Scale spatial effects to the visible part of the photo.
internal suspend fun SourcePhoto.applyDetail(detail: Detail, crop: CropBox) {
    if (detail == Detail()) return
    val w = bitmap.width
    val h = bitmap.height
    val cx = crop.center.x * w / bounds.width
    val cy = crop.center.y * h / bounds.height
    val rx = crop.width * w / bounds.width / 2f
    val ry = crop.height * h / bounds.height / 2f
    if (detail.fishEye > 0f) {
        bulge(bitmap, cx, cy, min(rx, ry), detail.fishEye)
        if (detail.copy(fishEye = 0f) == Detail()) return
    }

    val curve = IntArray(256) { (detail.curve.curveAt(it / 255f) * 255).roundToInt() }
    val glow = if (detail.glow > 0f) lightMap(bitmap, highlights = true) else null
    val offset = (detail.separation * min(rx, ry) * .05f).roundToInt()
    val dx2 = FloatArray(w) { val dx = (it + .5f - cx) / rx; dx * dx }
    val job = currentCoroutineContext()
    // Keep unmodified neighbors available for sharpening while writing in place.
    var above = IntArray(w)
    var line = IntArray(w)
    var below = IntArray(w)
    val out = IntArray(w)
    bitmap.getPixels(line, 0, w, 0, 0, w, 1)
    line.copyInto(above)
    for (y in 0 until h) {
        job.ensureActive()
        if (y + 1 < h) bitmap.getPixels(below, 0, w, 0, y + 1, w, 1)
        else line.copyInto(below)
        val dy = (y + .5f - cy) / ry
        for (x in line.indices) {
            val color = line[x]
            val alpha = color ushr 24
            if (alpha == 0) {
                out[x] = 0
                continue
            }
            val r = curve[line[max(0, x - offset)] ushr 16 and 255]
            val g = curve[color ushr 8 and 255]
            val b = curve[line[min(w - 1, x + offset)] and 255]
            val dark = 1f - luminance(color) / 255f
            var delta = detail.shadow * 105f * dark * dark
            if (detail.sharpness > 0f) {
                val mean = (luminance(above[x]) + luminance(below[x]) +
                    luminance(line[max(0, x - 1)]) + luminance(line[min(w - 1, x + 1)])) * .25f
                delta += detail.sharpness * 1.8f * (luminance(color) - mean)
            }
            if (detail.grain > 0f) {
                // Stable noise so changing another slider never reshuffles the grain.
                var seed = (y * w + x) * 0x45d9f3b
                seed = (seed xor (seed ushr 16)) * 0x45d9f3b
                delta += detail.grain * ((seed ushr 24) - 127.5f) * .42f
            }
            val radial = ((dx2[x] + dy * dy) * .5f).coerceAtMost(1f)
            val shade = detail.vignette * radial * radial * .94f
            val bloom = if (glow == null) 0f else glow.sample(x, y) * detail.glow / 280f
            val gain = (1f - abs(shade)) * (1f - bloom)
            val bias = delta * gain + 255f * (bloom + max(0f, -shade) * (1f - bloom))
            out[x] = (alpha shl 24) or (channel(r, gain, bias) shl 16) or
                (channel(g, gain, bias) shl 8) or channel(b, gain, bias)
        }
        bitmap.setPixels(out, 0, w, 0, y, w, 1)
        val temp = above
        above = line
        line = below
        below = temp
    }
}

private fun channel(value: Int, gain: Float, bias: Float) =
    (value * gain + bias + .5f).toInt().coerceIn(0, 255)

// Map a regular texture grid onto a bulging disc, fixing the outer boundary.
// Use the software canvas for the same filtered sampling on every API level.
private fun bulge(photo: Bitmap, cx: Float, cy: Float, radius: Float, amount: Float) {
    val left = max(0, floor(cx - radius).toInt())
    val top = max(0, floor(cy - radius).toInt())
    val width = min(photo.width, ceil(cx + radius).toInt()) - left
    val height = min(photo.height, ceil(cy + radius).toInt()) - top
    if (width < 2 || height < 2) return
    val source = Bitmap.createBitmap(photo, left, top, width, height)
    try {
        val n = 64
        val vertices = FloatArray(2 * (n + 1) * (n + 1))
        var index = 0
        for (j in 0..n) for (i in 0..n) {
            val x = left + width * i.toFloat() / n
            val y = top + height * j.toFloat() / n
            val dx = x - cx
            val dy = y - cy
            val falloff = max(0f, 1f - (dx * dx + dy * dy) / (radius * radius))
            val shift = amount * falloff * falloff
            vertices[index++] = x + dx * shift
            vertices[index++] = y + dy * shift
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.SRC }
        Canvas(photo).drawBitmapMesh(source, n, n, vertices, 0, null, 0, paint)
    } finally {
        if (source !== photo) source.recycle()
    }
}
