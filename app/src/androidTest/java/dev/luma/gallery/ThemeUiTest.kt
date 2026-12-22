package dev.luma.gallery

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

class ThemeUiTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var mode by mutableIntStateOf(1)

    private fun bothThemes(name: String, check: () -> Unit) {
        for (appearance in 1..2) {
            compose.runOnIdle { mode = appearance }
            compose.waitForIdle()
            check()
            if (InstrumentationRegistry.getArguments().getString("screenshots") == "true") {
                val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
                File(context.cacheDir,"review-$appearance-$name.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG,100,it)
                }
            }
        }
    }

    @Test fun galleryAndEditorsInBothThemes() {
        val db = Room.inMemoryDatabaseBuilder(context,LibraryDb::class.java).build()
        val file = File.createTempFile("logo",".png",context.cacheDir)
        try {
            context.resources.openRawResource(R.drawable.gallery_logo).use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            val media = Media(Uri.fromFile(file).toString(),"Luma.png","Pictures/","image/png",
                0,file.length(),0,false,0,1254,1254)
            val lib = Library(media = listOf(media),loading = false)
            var screen by mutableStateOf("gallery")
            compose.setContent {
                val vm = viewModel { GalleryModel(MediaRepository(context),db.catalog(),Preferences(context)) }
                val requests = viewModel<Requests>()
                val options = Options(theme = mode)
                LumaTheme(mode) {
                    Surface(Modifier.fillMaxSize()) {
                        when (screen) {
                            "gallery" -> Gallery(vm,requests,options,false,{},{})
                            "viewer" -> Viewer(lib.media,media.key,{},lib,vm,requests,options,{},{},{})
                            else -> Box(Modifier.safeDrawingPadding()) {
                                when (screen) {
                                    "albums" -> Albums(vm,lib) {}
                                    "studio" -> PhotoStudio(media,vm) {}
                                    "picker" -> ColorPickerPhoto(media.uri)
                                }
                            }
                        }
                    }
                }
            }
            compose.onNodeWithText("Tools").performSemanticsAction(SemanticsActions.OnClick)
            awaitNode(hasText("Collage maker"))
            bothThemes("tools") {
                val left = compose.onNodeWithText("Collage maker").fetchSemanticsNode().boundsInRoot
                val right = compose.onNodeWithText("Image format converter").fetchSemanticsNode().boundsInRoot
                if (left.top == right.top) assertEquals(left.bottom,right.bottom,1f)
                compose.onNodeWithText("Image resizer").assertExists()
            }
            compose.onNodeWithContentDescription("Settings").performSemanticsAction(SemanticsActions.OnClick)
            awaitNode(hasText("Appearance"))
            bothThemes("settings") {
                compose.onNodeWithText(if (mode == 1) "Light" else "Dark").assertIsSelected()
                val last = compose.onNodeWithText("6").fetchSemanticsNode().boundsInRoot
                val configuration = context.resources.configuration
                if (configuration.screenWidthDp >= 360 && configuration.fontScale <= 1f) {
                    val first = compose.onNodeWithText("Auto").fetchSemanticsNode().boundsInRoot
                    assertEquals(first.top,last.top,1f)
                }
            }
            compose.runOnIdle { screen = "albums" }
            bothThemes("albums") { compose.onNodeWithText("1 item").assertExists() }
            compose.runOnIdle { screen = "viewer" }
            bothThemes("viewer") { compose.onNodeWithText("Edit").assertIsDisplayed() }
            compose.runOnIdle { screen = "picker" }
            awaitNode(hasContentDescription("Color picker image"))
            bothThemes("picker") { compose.onNodeWithContentDescription("Color picker image").assertIsDisplayed() }
            compose.runOnIdle { screen = "studio" }
            awaitNode(hasContentDescription("Photo canvas"))
            compose.onNodeWithText("Fit").performSemanticsAction(SemanticsActions.OnClick)
            awaitNode(hasContentDescription("Color #FFFFFF"))
            bothThemes("studio") {
                val light = compose.onNodeWithContentDescription("Color #FFFFFF")
                val dark = compose.onNodeWithContentDescription("Color #15171E")
                light.performClick().assertIsSelected()
                dark.performClick().assertIsSelected()
                light.assertIsNotSelected()
            }
            compose.runOnIdle { screen = "finished" }
            compose.waitForIdle()
        } finally {
            file.delete()
            db.close()
        }
    }

    private fun awaitNode(matcher: SemanticsMatcher) {
        compose.waitUntil(15_000) {
            compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
