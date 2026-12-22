package dev.luma.gallery

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class DragSelectionTest {
    private val tile = Rect(10f,10f,20f,20f)

    @Test fun fastSwipesHitIntermediateTilesInEitherDirection() {
        for ((a,b) in listOf(
            Offset(0f,15f) to Offset(30f,15f),
            Offset(15f,0f) to Offset(15f,30f),
            Offset.Zero to Offset(30f,30f),
            Offset(0f,30f) to Offset(30f,0f)
        )) {
            assertTrue(tile.crossedBy(a,b))
            assertTrue(tile.crossedBy(b,a))
        }
    }

    @Test fun skipGapsAndCornerOnlyContacts() {
        assertFalse(tile.crossedBy(Offset(0f,9f),Offset(30f,9f)))
        assertFalse(tile.crossedBy(Offset(21f,0f),Offset(21f,30f)))
        assertFalse(tile.crossedBy(Offset(0f,20f),Offset(20f,0f)))
        assertFalse(tile.crossedBy(Offset(1f,1f),Offset(9f,9f)))
        assertFalse(tile.crossedBy(Offset.Zero,Offset.Zero))
    }

    @Test fun shortMotionsInsideAndIntoTileCount() {
        assertTrue(tile.crossedBy(tile.center,tile.center))
        assertTrue(tile.crossedBy(Offset(9f,15f),Offset(11f,15f)))
        assertTrue(tile.crossedBy(tile.center,Offset(22f,22f)))
    }
}
