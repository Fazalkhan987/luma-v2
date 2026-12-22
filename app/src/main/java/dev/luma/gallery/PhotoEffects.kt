package dev.luma.gallery

import android.graphics.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.BitSet
import kotlin.math.*

internal enum class FilterGroup { Popular, Colorful, Food, Art, Daily }

internal enum class Look(val group: FilterGroup?, val label: String? = null) {
    Original(null, "None"),
    Mono(FilterGroup.Popular), Amber(FilterGroup.Popular), Arctic(FilterGroup.Popular),
    Fade(FilterGroup.Popular), Noir(FilterGroup.Art), Vivid(FilterGroup.Popular), Sepia(FilterGroup.Art),
    Cinema(FilterGroup.Popular),
    Cranberry(FilterGroup.Colorful), Violet(FilterGroup.Colorful), LightBrown(FilterGroup.Colorful, "Light brown"),
    Lime(FilterGroup.Colorful), LightSea(FilterGroup.Colorful, "Light sea"), Coral(FilterGroup.Colorful),
    Saffron(FilterGroup.Food), Fresh(FilterGroup.Food), Mocha(FilterGroup.Food),
    Peach(FilterGroup.Food), Crisp(FilterGroup.Food), Basil(FilterGroup.Food),
    Cyanotype(FilterGroup.Art), Ink(FilterGroup.Art), Negative(FilterGroup.Art), Duotone(FilterGroup.Art),
    Morning(FilterGroup.Daily), Linen(FilterGroup.Daily), Dusk(FilterGroup.Daily),
    Breeze(FilterGroup.Daily), Honey(FilterGroup.Daily), Mist(FilterGroup.Daily)
}

internal fun Adjustments.matrix(): ColorMatrix {
    fun channels(r: Float, g: Float, b: Float, bias: Float = 0f) = ColorMatrix(floatArrayOf(
        r,0f,0f,0f,bias, 0f,g,0f,0f,bias, 0f,0f,b,0f,bias, 0f,0f,0f,1f,0f
    ))
    fun grade(saturation: Float, r: Float, g: Float, b: Float, lift: Float) = ColorMatrix().apply {
        setSaturation(saturation)
        postConcat(channels(r,g,b,lift))
    }
    val preset = when (look) {
        Look.Original -> ColorMatrix()
        Look.Mono -> ColorMatrix().apply { setSaturation(0f) }
        Look.Amber -> channels(1.12f,1.01f,.85f,3f)
        Look.Arctic -> channels(.85f,1.01f,1.12f,4f)
        Look.Fade -> channels(.86f,.83f,.82f,29f)
        Look.Noir -> ColorMatrix().apply {
            setSaturation(0f)
            postConcat(channels(1.42f,1.42f,1.42f,-48f))
        }
        Look.Vivid -> ColorMatrix().apply {
            setSaturation(1.45f)
            postConcat(channels(1.1f,1.1f,1.1f,-12f))
        }
        Look.Sepia -> ColorMatrix(floatArrayOf(
            .393f,.769f,.189f,0f,0f, .349f,.686f,.168f,0f,0f,
            .272f,.534f,.131f,0f,0f, 0f,0f,0f,1f,0f
        ))
        Look.Cinema -> grade(.78f,1.06f,1.13f,1.18f,-18f)
        Look.Cranberry -> grade(1.25f,1.18f,.88f,.95f,3f)
        Look.Violet -> grade(1.12f,1.06f,.89f,1.22f,5f)
        Look.LightBrown -> grade(.72f,1.06f,.92f,.78f,14f)
        Look.Lime -> grade(1.28f,1.02f,1.15f,.75f,1f)
        Look.LightSea -> grade(1.16f,.75f,1.08f,1.15f,12f)
        Look.Coral -> grade(1.19f,1.2f,.96f,.82f,9f)
        Look.Saffron -> grade(1.36f,1.15f,1.04f,.81f,-6f)
        Look.Fresh -> grade(1.26f,1.03f,1.12f,1.02f,4f)
        Look.Mocha -> grade(.79f,1.17f,1.01f,.87f,-16f)
        Look.Peach -> grade(.94f,1.12f,.98f,.91f,16f)
        Look.Crisp -> grade(1.16f,1.24f,1.21f,1.18f,-22f)
        Look.Basil -> grade(1.08f,1f,1.16f,.91f,-9f)
        Look.Cyanotype -> grade(0f,.7f,1.02f,1.34f,7f)
        Look.Ink -> grade(0f,2.7f,2.7f,2.7f,-220f)
        Look.Negative -> channels(-1f,-1f,-1f,255f)
        Look.Duotone -> ColorMatrix().apply {
            setSaturation(0f)
            postConcat(ColorMatrix(floatArrayOf(
                .93f,0f,0f,0f,24f, 0f,.72f,0f,0f,12f, 0f,0f,.15f,0f,80f, 0f,0f,0f,1f,0f
            )))
        }
        Look.Morning -> grade(1.04f,1.06f,1.04f,.98f,10f)
        Look.Linen -> grade(.68f,.97f,.94f,.87f,20f)
        Look.Dusk -> grade(.85f,1.05f,.91f,1.11f,-8f)
        Look.Breeze -> grade(.91f,.94f,1.03f,1.1f,7f)
        Look.Honey -> grade(1.1f,1.12f,1.03f,.86f,-5f)
        Look.Mist -> grade(.77f,.78f,.86f,.91f,27f)
    }
    val mix = ColorMatrix()
    for (i in 0..19) mix.array[i] += (preset.array[i]-mix.array[i])*strength
    mix.postConcat(ColorMatrix().apply { setSaturation(1f+saturation) })
    if (hue != 0f) {
        // Rotate RGB about the neutral gray axis. One third turn cycles R -> G -> B.
        val angle = hue * PI.toFloat()
        val c = cos(angle)
        val s = sin(angle) / sqrt(3f)
        val k = (1f - c) / 3f
        mix.postConcat(ColorMatrix(floatArrayOf(
            k+c,k-s,k+s,0f,0f, k+s,k+c,k-s,0f,0f, k-s,k+s,k+c,0f,0f, 0f,0f,0f,1f,0f
        )))
    }
    val gain = (1+contrast)*2f.pow(exposure)
    mix.postConcat(channels(gain*(1+warmth*.25f),gain,gain*(1-warmth*.25f),127.5f*(brightness-contrast)))
    return mix
}

internal fun brush(canvas: Canvas, points: List<Point>, width: Float, paint: Paint) {
    if (points.isEmpty()) return
    paint.strokeJoin = Paint.Join.ROUND
    paint.strokeCap = Paint.Cap.ROUND
    paint.strokeWidth = width
    paint.style = Paint.Style.STROKE
    val first = points.first()
    if (points.size == 1) canvas.drawPoint(first.x,first.y,paint)
    else {
        val path = Path()
        path.moveTo(first.x,first.y)
        for (i in 1 until points.size) path.lineTo(points[i].x,points[i].y)
        canvas.drawPath(path,paint)
    }
}

// Flood connected runs rather than keeping a queue of every pixel. A bit per pixel
// tracks visited runs. Read a single scanline at a time, even for large exports.
private suspend fun selectColor(image: Bitmap, mask: Canvas, seedX: Int, seedY: Int, tolerance: Float) {
    val w = image.width
    val h = image.height
    if (seedX !in 0 until w || seedY !in 0 until h) return
    val seed = image.getPixel(seedX,seedY)
    val limit = tolerance*tolerance*3
    val visited = BitSet(w*h)
    val line = IntArray(w)
    val paint = Paint().apply { color = Color.WHITE }
    val stack = ArrayDeque<Int>()
    stack.addLast(seedY*w+seedX)
    val job = currentCoroutineContext()
    fun same(c: Int): Boolean {
        val r = Color.red(c)-Color.red(seed)
        val g = Color.green(c)-Color.green(seed)
        val b = Color.blue(c)-Color.blue(seed)
        return r*r+g*g+b*b <= limit && abs(Color.alpha(c)-Color.alpha(seed)) < 64
    }
    fun read(y: Int) = image.getPixels(line,0,w,0,y,w,1)
    while (stack.isNotEmpty()) {
        job.ensureActive()
        val key = stack.removeLast()
        if (visited[key]) continue
        val y = key/w
        var left = key%w
        var right = left
        read(y)
        while (left > 0 && same(line[left-1])) left--
        while (right+1 < w && same(line[right+1])) right++
        visited.set(y*w+left,y*w+right+1)
        mask.drawRect(left.toFloat(),y.toFloat(),right+1f,y+1f,paint)
        for (dy in -1..1 step 2) {
            val ny = y+dy
            if (ny !in 0 until h) continue
            read(ny)
            var inside = false
            for (x in left..right) {
                val match = !visited[ny*w+x] && same(line[x])
                if (match && !inside) stack.addLast(ny*w+x)
                inside = match
            }
        }
    }
}

internal suspend fun cutout(photo: Bitmap, bounds: CropBox, strokes: List<MaskStroke>, tolerance: Float) {
    if (strokes.isEmpty()) return
    val alpha = Bitmap.createBitmap(photo.width,photo.height,Bitmap.Config.ALPHA_8)
    try {
        val canvas = Canvas(alpha)
        val sx = photo.width/bounds.width
        val sy = photo.height/bounds.height
        for (stroke in strokes) {
            currentCoroutineContext().ensureActive()
            if (stroke.mode == MaskMode.Wand) {
                val p = stroke.points.first()
                selectColor(photo,canvas,(p.x*sx).toInt(),(p.y*sy).toInt(),tolerance)
            } else {
                canvas.save()
                canvas.scale(sx,sy)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    if (stroke.mode == MaskMode.Restore) blendMode = BlendMode.CLEAR
                }
                brush(canvas,stroke.points,stroke.width,paint)
                canvas.restore()
            }
        }
        photo.setHasAlpha(true)
        Canvas(photo).drawBitmap(alpha,0f,0f,Paint().apply { blendMode = BlendMode.DST_OUT })
    } finally { alpha.recycle() }
}

internal fun luminance(c: Int) = ((c shr 16 and 255)*54+(c shr 8 and 255)*183+(c and 255)*19)/256f

internal class LightMap(private val blurred: FloatArray, private val cols: Int, private val step: Int) {
    fun sample(x: Int, y: Int): Float {
        fun blend(a: Float,b: Float,k: Float) = a+(b-a)*k
        val v = (y.toFloat()/step-.5f).coerceAtLeast(0f)
        val a = v.toInt()*cols
        val b = min(a+cols,blurred.size-cols)
        val u = (x.toFloat()/step-.5f).coerceAtLeast(0f)
        val i = u.toInt()
        val j = min(i+1,cols-1)
        return blend(blend(blurred[a+i],blurred[a+j],u-i),
            blend(blurred[b+i],blurred[b+j],u-i),v-v.toInt())
    }
}

// HDR uses local luminance. Glow spreads only the brighter tones.
internal suspend fun lightMap(photo: Bitmap, highlights: Boolean = false): LightMap {
    val w = photo.width
    val h = photo.height
    val step = max(1,max(w,h)/96)
    val cols = (w+step-1)/step
    val rows = (h+step-1)/step
    val row = IntArray(w)
    val light = FloatArray(cols*rows)
    val job = currentCoroutineContext()
    for (y in 0 until h) {
        job.ensureActive()
        photo.getPixels(row,0,w,0,y,w,1)
        for (x in row.indices) {
            val l = luminance(row[x])
            light[y/step*cols+x/step] += if (highlights) l*l/255f else l
        }
    }
    for (i in light.indices) light[i] /= min(step,w-i%cols*step)*min(step,h-i/cols*step).toFloat()
    val blurred = FloatArray(light.size)
    for (i in light.indices) {
        var n = 0
        for (y in max(0,i/cols-2)..min(rows-1,i/cols+2))
            for (x in max(0,i%cols-2)..min(cols-1,i%cols+2)) {
                blurred[i] += light[y*cols+x]
                n++
            }
        blurred[i] /= n.toFloat()
    }
    return LightMap(blurred, cols, step)
}

internal suspend fun toneMap(photo: Bitmap, strength: Float) {
    if (strength == 0f) return
    val map = lightMap(photo)
    val job = currentCoroutineContext()
    val w = photo.width
    val h = photo.height
    val row = IntArray(w)
    fun channel(c: Int, d: Float) = ((c and 255)+d).roundToInt().coerceIn(0,255)
    for (y in 0 until h) {
        job.ensureActive()
        photo.getPixels(row,0,w,0,y,w,1)
        for (x in row.indices) {
            val base = map.sample(x, y)
            val c = row[x]
            val value = luminance(c)
            val delta = strength*((128f-base)*.38f+(value-base)*.42f)
            row[x] = Color.argb(c ushr 24,channel(c shr 16,delta),channel(c shr 8,delta),channel(c,delta))
        }
        photo.setPixels(row,0,w,0,y,w,1)
    }
}
