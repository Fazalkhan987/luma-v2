package dev.luma.gallery

import android.graphics.*
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File

class StudioDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var input: File
    private val center = Point(200f,150f)

    @Before fun prepare() {
        input = File.createTempFile("editor-check-", ".png",app.cacheDir)
        val photo = Bitmap.createBitmap(400,300,Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(Color.WHITE)
            drawRect(100f,50f,300f,250f,Paint().apply { color = Color.RED })
        }
        input.outputStream().use { check(photo.compress(Bitmap.CompressFormat.PNG,100,it)) }
        photo.recycle()
    }

    @After fun clean() { input.delete() }

    @Test fun shapeSelectionAndRestyling() {
        val bounds = CropBox(0f, 0f, 400f, 300f)
        val drawing = checkNotNull(DoodleStroke.figure(DoodleShape.Rectangle, Point(-60f, -40f),
            Point(60f, 40f), 6f, false))
        val rectangle = Layer(1, Kind.Drawing, center, 6f, angle = 90f, scale = 1.5f, flipped = true,
            drawing = drawing)
        val circle = Layer(2, Kind.Drawing, center, 6f,
            drawing = DoodleStroke.figure(DoodleShape.Circle, Point(0f, 0f), Point(35f, 0f), 6f, true))
        val edit = PhotoEdit(bounds, layers = listOf(rectangle, circle))
        assertEquals(circle, edit.shapeAt(center, 2f))
        assertEquals(rectangle, edit.shapeAt(Point(250f, 150f), 2f))
        assertNull(edit.shapeAt(Point(300f, 150f), 2f))
        assertEquals(rectangle, edit.copy(layers = listOf(rectangle, circle.copy(visible = false))).shapeAt(center, 2f))
        val cut = checkNotNull(DoodleStroke.create(listOf(Point(260f, 150f)), 36f).erase(rectangle))
        val filled = checkNotNull(cut.drawing).restyle(12f, true)
        val local = cut.toLayerPoint(Point(260f, 150f))
        assertFalse(filled.intersects(local, 2f))
        assertTrue(filled.intersects(Point(0f, 0f), 2f))
        val outline = filled.restyle(8f, false)
        assertFalse(outline.intersects(local, 2f))
        assertFalse(outline.intersects(Point(0f, 0f), 2f))
        assertTrue(outline.intersects(Point(60f, 0f), 2f))
        assertTrue(drawing.intersects(local, 2f))
    }

    @Test fun editDoodleShape() {
        val context = app
        lateinit var model: StudioModel
        compose.setContent {
            model = viewModel { StudioModel(context, Uri.fromFile(input)) }
            StudioScreen(model) {}
        }
        compose.waitUntil(15000) { model.source != null || model.error != null }
        assertNull(model.error)
        val canvas = compose.onNodeWithContentDescription("Photo canvas")
        fun tap(label: String) = compose.onNodeWithText(label).performClick()
        fun action(label: String) = compose.onNodeWithContentDescription(label).performClick()
        fun set(label: String, value: Float) = compose.onNodeWithContentDescription(label)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        compose.onNodeWithText("Doodle").performScrollTo().performClick()
        tap("Shapes")
        tap("Rectangle")
        canvas.performTouchInput { swipe(center * .7f, center * 1.3f) }
        val original = compose.runOnIdle { model.edit.layers.single() }
        canvas.performTouchInput { click(center) }
        compose.onNodeWithText("Select").assertIsSelected()
        canvas.performTouchInput { swipe(center, center.copy(x = center.x * 1.23f)) }
        val moved = compose.runOnIdle {
            assertTrue(model.selectedShape!!.center.x > original.center.x)
            model.edit
        }
        action("Undo")
        compose.runOnIdle { assertEquals(original, model.selectedShape) }
        action("Redo")
        compose.runOnIdle { assertEquals(moved, model.edit) }
        canvas.performTouchInput {
            val radius = center.x * .2f
            down(0, center.copy(x = center.x - radius))
            down(1, center.copy(x = center.x + radius))
            updatePointerTo(0, center.copy(y = center.y - 1.5f * radius))
            updatePointerTo(1, center.copy(y = center.y + 1.5f * radius))
            move()
            up(1)
            up(0)
        }
        compose.runOnIdle {
            assertEquals(1.5f, model.selectedShape!!.scale, .02f)
            assertEquals(90f, kotlin.math.abs(model.selectedShape!!.angle), 1f)
            assertEquals(CanvasZoom(), model.canvasZoom)
        }
        set("Size", 1.2f)
        action("Rotate shape")
        set("Angle", 30f)
        set("Width", .045f)
        tap("Fill")
        action("Custom color")
        compose.onNode(hasSetTextAction()).performTextReplacement("#123ABC")
        tap("Use color")
        compose.runOnIdle {
            val current = model.edit.layers.single()
            assertEquals(original.id, current.id)
            assertEquals(1.2f, current.scale, .02f)
            assertEquals(30f, current.angle, 1f)
            assertEquals(13.5f, current.size, .1f)
            assertTrue(current.drawing!!.figure!!.filled)
            assertEquals(0xff123abc.toInt(), current.color)
            assertEquals(original.color, model.ink)
        }
        tap("Outline")
        tap("Shapes")
        tap("Circle")
        canvas.performTouchInput { swipe(center, center * .85f) }
        tap("Select")
        tap("1 · Rectangle")
        compose.runOnIdle {
            assertEquals(original.id, model.selectedShape?.id)
            assertFalse(model.selectedShape!!.drawing!!.figure!!.filled)
            assertEquals(2, model.edit.layers.size)
        }
    }

    @Test fun shapeGeometry() {
        val photo = decodePhoto(app, Uri.fromFile(input))
        val result = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        fun paint(layer: Layer) {
            drawPhoto(canvas, photo, PhotoEdit(photo.bounds, layers = listOf(layer))) { null }
        }
        fun draw(type: DoodleShape, start: Point, end: Point, filled: Boolean): Layer {
            val stroke = checkNotNull(DoodleStroke.figure(type, start, end, 10f, filled))
            return Layer(1, Kind.Drawing, center, 10f, color = Color.BLUE, drawing = stroke).also(::paint)
        }
        val origin = Point(0f, 0f)
        val tail = Point(-80f, 0f)
        val tip = Point(80f, 0f)
        try {
            for (filled in listOf(false, true)) {
                val interior = if (filled) Color.BLUE else Color.RED
                draw(DoodleShape.Circle, origin, Point(30f, 40f), filled)
                assertEquals(interior, result.getPixel(200, 150))
                assertEquals(Color.BLUE, result.getPixel(248, 150))
                assertEquals(Color.BLUE, result.getPixel(200, 102))
                assertEquals(Color.RED, result.getPixel(245, 195))
                draw(DoodleShape.Rectangle, Point(60f, 40f), Point(-60f, -40f), filled)
                assertEquals(interior, result.getPixel(200, 150))
                assertEquals(Color.BLUE, result.getPixel(142, 150))
                draw(DoodleShape.Arrow, tail, tip, filled)
                assertEquals(interior, result.getPixel(200, 150))
                assertEquals(Color.BLUE, result.getPixel(200, 141))
            }
            draw(DoodleShape.Arrow, tip, tail, true)
            assertEquals(Color.BLUE, result.getPixel(155, 168))
            assertEquals(Color.RED, result.getPixel(245, 168))
            val line = draw(DoodleShape.Line, tail, tip, false)
            assertEquals(Color.BLUE, result.getPixel(200, 150))
            assertEquals(Color.RED, result.getPixel(200, 160))
            val eraser = DoodleStroke.create(listOf(center), 20f)
            paint(checkNotNull(eraser.erase(line)))
            assertEquals(Color.RED, result.getPixel(200, 150))
            assertEquals(Color.BLUE, result.getPixel(180, 150))
            assertNull(DoodleStroke.figure(DoodleShape.Rectangle, tail, tip, 5f, true))
            assertNull(DoodleStroke.figure(DoodleShape.Arrow, tip, tip, 5f, false))
        } finally {
            result.recycle()
            photo.bitmap.recycle()
        }
    }

    @Test fun doodleShapes() {
        val context = app
        lateinit var model: StudioModel
        compose.setContent {
            model = viewModel { StudioModel(context, Uri.fromFile(input)) }
            StudioScreen(model) {}
        }
        compose.waitUntil(15000) { model.source != null || model.error != null }
        assertNull(model.error)
        val canvas = compose.onNodeWithContentDescription("Photo canvas")
        fun tap(label: String) = compose.onNodeWithText(label).performClick()
        compose.onNodeWithText("Doodle").performScrollTo().performClick()
        tap("Shapes")
        compose.onNodeWithText("Circle").assertIsSelected()
        compose.onNodeWithText("Outline").assertIsSelected()
        canvas.performTouchInput { click(center) }
        compose.runOnIdle { assertFalse(model.canUndo) }
        canvas.performTouchInput { swipe(center, center * .75f) }
        tap("Rectangle")
        tap("Fill")
        compose.onNodeWithContentDescription("Opacity").performSemanticsAction(SemanticsActions.SetProgress) { it(.6f) }
        canvas.performTouchInput { swipe(center * 1.25f, center * .75f) }
        tap("Line")
        compose.onNodeWithText("Fill").assertDoesNotExist()
        canvas.performTouchInput {
            down(center.copy(x = center.x * .7f))
            moveTo(center.copy(y = center.y * .7f))
            moveTo(center.copy(x = center.x * 1.3f))
            up()
        }
        tap("Arrow")
        tap("Outline")
        canvas.performTouchInput { swipe(center * .8f, center * 1.2f) }
        val drawing = compose.runOnIdle {
            assertEquals(DoodleShape.entries.toList(), model.edit.layers.map { it.drawing?.style })
            assertEquals(.6f, model.edit.layers[1].opacity, .01f)
            assertEquals(150f, model.edit.layers[2].center.y, 1f)
            model.edit
        }
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.runOnIdle { assertEquals(3, model.edit.layers.size) }
        compose.onNodeWithContentDescription("Redo").performClick()
        canvas.performTouchInput {
            down(0, center * .8f)
            down(1, center * 1.2f)
            updatePointerTo(0, center * .6f)
            updatePointerTo(1, center * 1.4f)
            move()
            up(1)
            up(0)
        }
        compose.runOnIdle {
            assertEquals(drawing, model.edit)
            assertEquals(2f, model.canvasZoom.factor, .01f)
        }
        tap("Shapes")
        compose.onNodeWithText("Pen").assertIsSelected()
    }

    @Test fun brushStylesAndEraser() {
        val photo = decodePhoto(app, Uri.fromFile(input))
        val result = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        fun paint(vararg layers: Layer) {
            drawPhoto(canvas, photo, PhotoEdit(photo.bounds, layers = layers.toList())) { photo.bitmap }
        }
        val line = listOf(Point(-100f, 0f), Point(100f, 0f))
        val layer = Layer(1, Kind.Drawing, center, 20f, color = Color.BLUE,
            drawing = DoodleStroke.create(line, 20f))
        try {
            val hashes = mutableSetOf<Int>()
            for (style in BrushStyle.entries) {
                paint(layer.copy(drawing = DoodleStroke.create(line, 20f, style)))
                val pixels = IntArray(400 * 300)
                result.getPixels(pixels, 0, 400, 0, 0, 400, 300)
                assertTrue(style.name, pixels.any { it == Color.BLUE })
                assertTrue(style.name, hashes.add(pixels.contentHashCode()))
            }
            paint(layer.copy(opacity = .5f))
            assertTrue(Color.red(result.getPixel(200, 150)) in 126..129)
            assertTrue(Color.blue(result.getPixel(200, 150)) in 126..129)
            val moved = layer.copy(angle = 90f, flipped = true, scale = .75f)
            val eraser = DoodleStroke.create(listOf(Point(200f, 195f)), 28f)
            val cut = checkNotNull(eraser.erase(moved))
            paint(cut)
            assertEquals(Color.RED, result.getPixel(200, 195))
            assertEquals(Color.BLUE, result.getPixel(200, 105))
            paint(moved)
            assertEquals(Color.BLUE, result.getPixel(200, 195))
            assertSame(cut, eraser.erase(cut))
            val hidden = moved.copy(visible = false)
            assertSame(hidden, eraser.erase(hidden))
            val text = Layer(2, Kind.Text, center, 70f, "Hello")
            assertSame(text, eraser.erase(text))
            assertNull(DoodleStroke.create(listOf(center), 300f).erase(layer))
        } finally {
            result.recycle()
            photo.bitmap.recycle()
        }
    }

    @Test fun doodleTools() {
        val context = app
        lateinit var model: StudioModel
        compose.setContent {
            model = viewModel { StudioModel(context, Uri.fromFile(input)) }
            StudioScreen(model) {}
        }
        compose.waitUntil(15000) { model.source != null || model.error != null }
        assertNull(model.error)
        val canvas = compose.onNodeWithContentDescription("Photo canvas")
        fun tap(label: String) = compose.onNodeWithText(label).performClick()
        fun set(label: String, value: Float) = compose.onNodeWithContentDescription(label)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        compose.onNodeWithText("Doodle").performScrollTo().performClick()
        tap("Marker")
        set("Opacity", .4f)
        set("Brush size", .08f)
        canvas.performTouchInput {
            swipe(center.copy(x = center.x * .7f), center.copy(x = center.x * 1.3f))
        }
        val original = compose.runOnIdle {
            val line = model.edit.layers.single()
            assertEquals(BrushStyle.Marker, line.drawing?.style)
            assertEquals(.4f, line.opacity, .01f)
            model.edit
        }
        tap("Eraser")
        set("Eraser size", .1f)
        canvas.performTouchInput { click(center) }
        val erased = compose.runOnIdle {
            assertEquals(1, model.edit.layers.size)
            assertNotEquals(original, model.edit)
            model.edit
        }
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.runOnIdle { assertEquals(original, model.edit) }
        compose.onNodeWithContentDescription("Redo").performClick()
        compose.runOnIdle { assertEquals(erased, model.edit) }
        tap("Pen")
        set("Opacity", 1f)
        canvas.performTouchInput { click(center) }
        compose.runOnIdle {
            assertFalse(model.erasing)
            assertEquals(.08f, model.penSize, .001f)
            assertEquals(.4f, model.edit.layers.first().opacity, .01f)
            assertEquals(1f, model.edit.layers.last().opacity)
            assertEquals(2, model.edit.layers.size)
        }
    }

    @Test fun zoomNavigatesWithoutEditing() {
        val context = app
        lateinit var model: StudioModel
        compose.setContent {
            model = viewModel { StudioModel(context, Uri.fromFile(input)) }
            StudioScreen(model) {}
        }
        compose.waitUntil(15000) { model.source != null || model.error != null }
        assertNull(model.error)
        val canvas = compose.onNodeWithContentDescription("Photo canvas")
        fun zoom() = canvas.performTouchInput {
            down(0, center.copy(x = center.x * .8f))
            down(1, center.copy(x = center.x * 1.2f))
            updatePointerTo(0, center.copy(x = center.x * .6f))
            updatePointerTo(1, center.copy(x = center.x * 1.4f))
            move()
            up(1)
            up(0)
        }
        fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        fun reset() = compose.onNodeWithContentDescription("Reset zoom").performClick()
        val before = compose.runOnIdle { model.edit }
        for (tool in listOf("Crop", "Cutout", "Doodle")) {
            tap(tool)
            zoom()
            compose.runOnIdle {
                assertEquals(2f, model.canvasZoom.factor, .01f)
                assertEquals(before, model.edit)
                assertFalse(model.canUndo)
                assertTrue(model.stroke.isEmpty())
            }
            reset()
        }
        compose.onNodeWithText("Pick color").performClick()
        zoom()
        compose.onNodeWithText("Pick color").assertIsSelected()
        canvas.performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(Color.RED, model.ink) }
        canvas.performTouchInput { click(center) }
        compose.runOnIdle {
            val point = model.edit.layers.single().center
            assertEquals(200f, point.x, 1f)
            assertEquals(150f, point.y, 1f)
        }
        tap("Layers")
        compose.onNodeWithText("Zoom photo").performClick()
        zoom()
        compose.runOnIdle {
            assertEquals(4f, model.canvasZoom.factor, .01f)
            assertEquals(1f, model.edit.layers.single().scale)
        }
        reset()
        compose.runOnIdle { assertEquals(CanvasZoom(), model.canvasZoom) }
    }

    @Test fun customInkFormats() {
        assertEquals(Color.RED, InkFormat.HEX.parse("#F00"))
        assertEquals(Color.BLUE, InkFormat.HEX.parse("0000ff"))
        assertEquals(Color.GREEN, InkFormat.RGB.parse("rgb(0, 255, 0)"))
        assertEquals(Color.CYAN, InkFormat.HSL.parse("180°, 100%, 50%"))
        assertEquals(Color.RED, InkFormat.HSV.parse("360 100 100"))
        assertNull(InkFormat.RGB.parse("-1,255,256"))
        assertNull(InkFormat.HSV.parse("180, NaN, 10"))
        assertNull(InkFormat.HEX.parse("#1234"))
        for (format in InkFormat.entries) {
            for (color in palette) assertEquals(color, format.parse(format.format(color)))
        }
    }

    @Test fun doodleInk() {
        val context = app
        lateinit var model: StudioModel
        compose.setContent {
            model = viewModel { StudioModel(context, Uri.fromFile(input)) }
            StudioScreen(model) {}
        }
        compose.waitUntil(15000) { model.source != null || model.error != null }
        assertNull(model.error)
        fun tap(label: String) = compose.onNodeWithText(label).performClick()
        val canvas = compose.onNodeWithContentDescription("Photo canvas")
        compose.onNodeWithText("Doodle").performScrollTo().performClick()
        tap("Pick color")
        canvas.performTouchInput { swipe(center.copy(x = center.x * .2f), center) }
        compose.runOnIdle {
            assertEquals(Color.RED, model.ink)
            assertFalse(model.canUndo)
            assertTrue(model.edit.layers.isEmpty())
        }
        compose.onNodeWithContentDescription("Custom color").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("ZZZ")
        compose.onNodeWithText("Use color").assertIsNotEnabled()
        tap("RGB")
        compose.onNode(hasSetTextAction()).performTextReplacement("15, 40, 160")
        tap("Use color")
        val blue = Color.rgb(15, 40, 160)
        canvas.performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(blue, model.edit.layers.single().color) }
        compose.onNodeWithContentDescription("Custom color").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("#fff")
        tap("Cancel")
        compose.runOnIdle { assertEquals(blue, model.ink) }
        compose.onNodeWithContentDescription("Color #FFFFFF").performClick()
        tap("Pick color")
        canvas.performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(blue, model.ink)
            assertEquals(1, model.edit.layers.size)
        }
    }

    @Test fun maskAndExport() = runBlocking {
        val uri = Uri.fromFile(input)
        val bytes = input.readBytes()
        val source = decodePhoto(app,uri)
        val masks = listOf(
            MaskStroke(MaskMode.Wand,listOf(Point(4f,4f)),10f),
            MaskStroke(MaskMode.Erase,listOf(center),22f),
            MaskStroke(MaskMode.Restore,listOf(center),10f)
        )
        cutout(source.bitmap,source.bounds,masks,20f)
        assertEquals(0,Color.alpha(source.bitmap.getPixel(4,4)))
        assertEquals(Color.RED,source.bitmap.getPixel(200,150))
        assertEquals(0,Color.alpha(source.bitmap.getPixel(207,150)))
        toneMap(source.bitmap,.65f)
        assertNotEquals(Color.RED,source.bitmap.getPixel(200,150))
        val edit = PhotoEdit(source.bounds,quarterTurns = 1,flipX = true,longEdge = 200,
            masks = masks,tone = Adjustments(look = Look.Mono),layers = listOf(
                Layer(1,Kind.Image,center,40f,uri.toString()),
                Layer(2,Kind.Drawing,center,20f,color = Color.BLUE,
                    drawing = DoodleStroke.create(listOf(Point(0f,0f)),20f))))
        val copy = exportPhoto(app,uri,edit)
        try {
            val out = decodePhoto(app,copy).bitmap
            assertEquals(150,out.width)
            assertEquals(200,out.height)
            assertEquals(Color.BLUE,out.getPixel(75,100))
            assertEquals(0,Color.alpha(out.getPixel(0,0)))
            val gray = out.getPixel(75,65)
            assertEquals(Color.red(gray),Color.green(gray))
            assertArrayEquals(bytes,input.readBytes())
        } finally {
            // Remove only this test's own temporary output, using the insert result.
            app.contentResolver.delete(copy,null,null)
        }
        Unit
    }

    @Test fun composeWorkflow() {
        val uri = Uri.fromFile(input)
        val context = app
        lateinit var model: StudioModel
        compose.setContent {
            model = viewModel { StudioModel(context,uri) }
            StudioScreen(model) {}
        }
        compose.waitUntil(15000) { model.source != null || model.error != null }
        assertNull(model.error)
        fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
        tap("Crop")
        compose.onNodeWithText("1:1").performClick()
        compose.runOnIdle { assertEquals(300,model.edit.frame.outW) }
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.runOnIdle { assertEquals(400,model.edit.frame.outW) }
        compose.onNodeWithContentDescription("Redo").performClick()
        compose.onNodeWithText("Done").performClick()
        tap("Text")
        compose.onNode(hasSetTextAction()).performTextInput("Luma")
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle { assertEquals("Luma",model.current?.content) }
        tap("Doodle")
        compose.onNodeWithContentDescription("Photo canvas").performTouchInput { swipe(center,center*0.8f) }
        compose.runOnIdle { assertEquals(Kind.Drawing,model.current?.kind) }
        tap("Filters")
        compose.onNodeWithText("Popular").performClick()
        compose.onNodeWithText("Mono").performClick()
        compose.onNodeWithContentDescription("Apply changes").performClick()
        compose.runOnIdle { assertEquals(Look.Mono,model.edit.tone.look) }
        tap("HDR")
        compose.onNodeWithText("Balanced").performClick()
        compose.runOnIdle { assertEquals(.62f,model.edit.hdr) }
        val comparison = compose.onNodeWithContentDescription("Hold for original")
        comparison.performTouchInput { down(center) }
        compose.onNodeWithText("Original").assertExists()
        comparison.performTouchInput { up() }
        compose.onNodeWithText("Original").assertDoesNotExist()
        tap("Stickers")
        compose.onNodeWithText("🌞").performClick()
        compose.runOnIdle { assertEquals(Kind.Sticker,model.current?.kind) }
        compose.onNodeWithText("Backward").performClick()
        compose.runOnIdle { assertEquals(Kind.Sticker,model.edit.layers[1].kind) }
        compose.onNodeWithText("Hide").performClick()
        compose.runOnIdle { assertFalse(model.current!!.visible) }
        compose.onNodeWithText("Show").performClick()
        tap("Mirror")
        compose.onNodeWithText("Horizontal").performClick()
        compose.onNodeWithText("Rotate 90°").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(model.edit.flipX); assertEquals(1,model.edit.quarterTurns) }
        tap("Fit")
        compose.onNodeWithText("4:5").performClick()
        compose.runOnIdle { assertEquals(375,model.edit.frame.outH) }
        tap("Adjust")
        compose.onNodeWithText("Contrast").performClick()
        compose.onNodeWithContentDescription("Contrast").performTouchInput { click(center*1.3f) }
        compose.runOnIdle { assertTrue(model.edit.tone.contrast > 0) }
        compose.onNodeWithContentDescription("Apply changes").performClick()
        tap("Resize")
        compose.onNodeWithText("720 px").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(720,model.edit.frame.outH) }
        tap("Cutout")
        compose.onNodeWithText("Erase").performClick()
        compose.onNodeWithContentDescription("Photo canvas").performTouchInput { swipe(center,center*0.8f) }
        compose.runOnIdle { assertTrue(model.edit.masks.isNotEmpty()) }
        // Exercise picker result handling without accessing the user's gallery.
        compose.runOnIdle { model.importImage(uri) }
        compose.waitUntil(15000) { !model.loadingImage }
        compose.runOnIdle { assertEquals(Kind.Image,model.current?.kind) }
        compose.onNodeWithContentDescription("Photo canvas").performTouchInput { swipe(center,center*0.7f) }
        compose.runOnIdle { assertNotEquals(model.edit.crop.center,model.current!!.center) }
        compose.onNodeWithText("Save copy").performClick()
        compose.waitUntil(30000) { model.saved != null || model.error != null }
        assertNull(model.error)
        val output = checkNotNull(model.saved)
        try { assertEquals(576,decodePhoto(app,output).bitmap.width) }
        finally { app.contentResolver.delete(output,null,null) }
    }

    @Test fun toneSession() {
        lateinit var model: StudioModel
        val context = app
        compose.setContent {
            model = viewModel { StudioModel(context, Uri.fromFile(input)) }
            LumaTheme(2) { StudioScreen(model) {} }
        }
        compose.waitUntil(15000) { model.source != null || model.error != null }
        assertNull(model.error)
        fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        fun action(label: String) = compose.onNodeWithContentDescription(label).performClick()
        fun slide(label: String, value: Float) =
            compose.onNodeWithContentDescription(label).performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        tap("Filters")
        compose.onNodeWithText("Save copy").assertDoesNotExist()
        compose.onNodeWithContentDescription("Undo").assertDoesNotExist()
        tap("Colorful")
        tap("Violet")
        slide("Intensity", .6f)
        action("Back to filter groups")
        compose.onNodeWithText("Colorful").assertIsSelected()
        compose.onNodeWithText("Adjust").performClick()
        tap("Curve")
        compose.onNodeWithContentDescription("Tone curve").performTouchInput { swipe(center, center.copy(y = center.y / 2)) }
        tap("Glow")
        slide("Glow", .5f)
        compose.runOnIdle {
            assertFalse(model.canUndo)
            assertEquals(Look.Violet, model.edit.tone.look)
            assertEquals(.6f, model.edit.tone.strength, .01f)
            assertTrue(model.edit.tone.detail.curve[2] > .5f)
            assertEquals(.5f, model.edit.tone.detail.glow, .01f)
        }
        action("Apply changes")
        val applied = compose.runOnIdle { model.edit }
        action("Undo")
        compose.runOnIdle { assertEquals(Adjustments(), model.edit.tone) }
        tap("Adjust")
        tap("Brightness")
        slide("Brightness", .4f)
        action("Discard changes")
        compose.runOnIdle { assertTrue(model.canRedo) }
        action("Redo")
        tap("Filters")
        tap("None")
        compose.runOnIdle {
            assertEquals(Look.Original, model.edit.tone.look)
            assertEquals(applied.tone.detail, model.edit.tone.detail)
        }
        action("Discard changes")
        compose.runOnIdle { assertEquals(applied, model.edit) }
    }
}
