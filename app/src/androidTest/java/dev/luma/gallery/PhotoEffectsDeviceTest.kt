package dev.luma.gallery

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PhotoEffectsDeviceTest {
    private val bounds = CropBox(0f, 0f, 128f, 96f)
    private val pixels = IntArray(128 * 96) {
        val x = it % 128
        val y = it / 128
        Color.rgb(x * 2, y * 2, if ((x / 12 + y / 12) % 2 == 0) 60 else 180)
    }

    private suspend fun render(tone: Adjustments): IntArray {
        val bitmap = Bitmap.createBitmap(128, 96, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, 128, 0, 0, 128, 96)
        val source = SourcePhoto(bitmap, bounds)
        source.applyDetail(tone.detail, bounds)
        val output = Bitmap.createBitmap(128, 96, Bitmap.Config.ARGB_8888)
        drawPhoto(Canvas(output), source, PhotoEdit(bounds, tone = tone)) { null }
        val result = IntArray(pixels.size)
        output.getPixels(result, 0, 128, 0, 0, 128, 96)
        bitmap.recycle()
        output.recycle()
        return result
    }

    @Test fun everyPresetIsDistinctAndCanFadeToOriginal() = runBlocking {
        val rendered = mutableSetOf(pixels.contentHashCode())
        for (group in FilterGroup.entries) {
            val presets = Look.entries.filter { it.group == group }
            assertEquals(6, presets.size)
            for (preset in presets) {
                val tone = Adjustments(look = preset)
                assertTrue(preset.name, rendered.add(render(tone).contentHashCode()))
                assertArrayEquals(preset.name, pixels, render(tone.copy(strength = 0f)))
            }
        }
    }

    @Test fun everyControlChangesPixelsAndCombinedResultIsRepeatable() = runBlocking {
        val details = listOf(
            Detail(curve = listOf(0f, .35f, .8f, .95f, 1f)), Detail(shadow = .5f),
            Detail(vignette = .8f), Detail(sharpness = .8f), Detail(grain = .7f),
            Detail(fishEye = .8f), Detail(separation = .9f), Detail(glow = .7f)
        )
        val controls = listOf(
            Adjustments(brightness = .4f), Adjustments(contrast = .4f), Adjustments(hue = .4f),
            Adjustments(saturation = .4f), Adjustments(exposure = .4f), Adjustments(warmth = .4f)
        ) + details.map { Adjustments(detail = it) }
        assertArrayEquals(pixels, render(Adjustments()))
        for (tone in controls) {
            val result = render(tone)
            assertFalse(tone.toString(), result.contentEquals(pixels))
            assertTrue(tone.toString(), result.all { Color.alpha(it) == 255 })
        }
        val combined = Adjustments(look = Look.Cranberry, hue = .2f,
            detail = Detail(glow = .4f, grain = .4f, fishEye = .6f, shadow = .2f))
        assertArrayEquals(render(combined), render(combined))
    }
}
