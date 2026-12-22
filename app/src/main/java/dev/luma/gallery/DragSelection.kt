package dev.luma.gallery

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateSet
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.max
import kotlin.math.min

// Only items with this content type have a selectable media key.
internal object MediaTile

private fun LazyGridItemInfo.thumbnail(topPadding: Int): Rect {
    val left = offset.x.toFloat()
    val top = (offset.y + topPadding).toFloat()
    // A pending vault item can have a Retry button below the square thumbnail.
    return Rect(left,top,left + size.width,top + min(size.width,size.height))
}

// Clip a straight pointer segment to the tile. A fast move may skip several
// columns between events. Touching only a shared corner must not select a neighbor.
internal fun Rect.crossedBy(from: Offset, to: Offset): Boolean {
    if (contains(from) || contains(to)) return true
    val dx = to.x - from.x
    val dy = to.y - from.y
    if (dx == 0f) return from.x >= left && from.x < right && min(from.y,to.y) < bottom && max(from.y,to.y) > top
    if (dy == 0f) return from.y >= top && from.y < bottom && min(from.x,to.x) < right && max(from.x,to.x) > left
    val x1 = (left - from.x) / dx
    val x2 = (right - from.x) / dx
    val y1 = (top - from.y) / dy
    val y2 = (bottom - from.y) / dy
    return maxOf(0f,min(x1,x2),min(y1,y2)) < minOf(1f,max(x1,x2),max(y1,y2))
}

@Composable
internal fun Modifier.dragToSelect(grid: LazyGridState, selection: SnapshotStateSet<String>): Modifier {
    val feedback = LocalHapticFeedback.current
    return pointerInput(grid,selection) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false,pass = PointerEventPass.Final)
            val layout = grid.layoutInfo
            val start = layout.visibleItemsInfo.firstOrNull {
                it.contentType == MediaTile && it.thumbnail(layout.beforeContentPadding).contains(down.position)
            } ?: return@awaitEachGesture

            // Leave taps and normal scrolling alone until the system long-press timeout.
            val cancelled = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                do {
                    val change = awaitPointerEvent(PointerEventPass.Final).changes.singleOrNull()
                } while (change != null && change.id == down.id && change.pressed && !change.isConsumed &&
                    (change.position - down.position).getDistance() <= viewConfiguration.touchSlop)
                true
            }
            if (cancelled == true) return@awaitEachGesture

            selection.add(start.key as String)
            feedback.performHapticFeedback(HapticFeedbackType.LongPress)
            var previous = down.position
            while (true) {
                // Claim motion and the release before the scrollable or child click handlers.
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
                val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                val position = pointer.position
                if (position != previous) {
                    val visible = grid.layoutInfo
                    for (item in visible.visibleItemsInfo) {
                        if (item.contentType == MediaTile &&
                            item.thumbnail(visible.beforeContentPadding).crossedBy(previous,position)) {
                            selection.add(item.key as String)
                        }
                    }
                    previous = position
                }
                if (!pointer.pressed) break
            }
        }
    }
}
