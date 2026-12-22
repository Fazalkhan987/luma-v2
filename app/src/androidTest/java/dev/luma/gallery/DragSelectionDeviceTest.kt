package dev.luma.gallery

import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class DragSelectionDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val items = List(60) { i ->
        Media("file:///test/$i","Tile $i","Pictures/","image/png",0,0,0,false,0,100,100)
    }
    private val selected = mutableStateSetOf<String>()
    private var opened: Media? = null
    private fun tile(index: Int) = compose.onNodeWithContentDescription(items[index].name)
    private fun centerOf(index: Int) = tile(index).fetchSemanticsNode().boundsInRoot.center
    private fun assertSelection(vararg indices: Int) = compose.runOnIdle {
        assertEquals(indices.map { items[it].key }.toSet(),selected.toSet())
        assertNull(opened)
    }

    @Before fun showGrid() {
        val feed = Timeline(items)
        val library = Library(media = items,loading = false)
        compose.setContent {
            LumaTheme(1) {
                Grid(feed,"Photos",library,Options(columns = 4,gap = 4),selected) { media,_ -> opened = media }
            }
        }
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription(items[7].name).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun dragSelectsBeforeLiftWithoutScrollingOrOpening() {
        val start = centerOf(0)
        val end = centerOf(3)
        val below = centerOf(7)
        val root = compose.onRoot()
        root.performTouchInput { down(start) }
        compose.mainClock.advanceTimeBy(1_000)
        assertSelection(0)
        root.performTouchInput { moveTo(end) }
        assertSelection(0,1,2,3)
        root.performTouchInput { moveTo(below); moveTo(end); up() }
        assertSelection(0,1,2,3,7)
        assertEquals(start,centerOf(0))
        tile(2).performTouchInput { click() }
        assertSelection(0,1,3,7)
        tile(4).performTouchInput { click() }
        assertSelection(0,1,3,4,7)
    }

    @Test fun ordinaryTapAndScrollStillWork() {
        tile(1).performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(items[1],opened)
            opened = null
        }
        val start = centerOf(7)
        val end = centerOf(3)
        compose.onRoot().performTouchInput { swipe(start,end,250) }
        assertSelection()
        val after = compose.onAllNodesWithContentDescription(items[7].name).fetchSemanticsNodes()
        assertTrue(after.isEmpty() || after.single().boundsInRoot.center.y < start.y)
    }

    @Test fun stationaryPressAndRepeatedPressOnlyAdd() {
        tile(1).performTouchInput { longClick() }
        assertSelection(1)
        tile(1).performTouchInput { longClick() }
        assertSelection(1)
        tile(1).performTouchInput { click() }
        assertSelection()
    }

    @Test fun headerCannotStartSelectionAndCancelDoesNotLeaveDragActive() {
        val first = centerOf(0)
        compose.onRoot().performTouchInput { longClick(first.copy(y = first.y / 4)) }
        assertSelection()
        compose.onRoot().performTouchInput { down(first) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().performTouchInput { cancel() }
        assertSelection(0)
        tile(2).performTouchInput { click() }
        assertSelection(0,2)
    }
}
