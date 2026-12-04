package com.hush.whitenoise

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

internal val ReorderHandleWidth = 46.dp

internal data class PlaylistDrag(
    val entryId: String,
    val fromIndex: Int,
    val rowHeight: Int,
    val grabOffset: Float,
    val pointerY: Float,
) {
    val top: Float get() = pointerY - grabOffset

    fun destination(visible: List<LazyListItemInfo>, lastMovable: Int): Int {
        val center = top + rowHeight / 2f
        val above = visible.firstOrNull { it.index < fromIndex && center <= it.offset + it.size / 2f }
        val below = visible.lastOrNull { it.index in (fromIndex + 1)..lastMovable && center >= it.offset + it.size / 2f }
        return above?.index ?: below?.index ?: fromIndex
    }
}

internal fun Modifier.dragPlaylist(
    listState: LazyListState,
    queueId: String,
    entries: () -> List<Entry>,
    onDrag: (PlaylistDrag?) -> Unit,
    onDrop: (String, Int) -> Unit,
): Modifier = pointerInput(listState, queueId) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (down.position.x !in 0f..ReorderHandleWidth.toPx()) return@awaitEachGesture
        val row = listState.layoutInfo.visibleItemsInfo.firstOrNull {
            down.position.y >= it.offset && down.position.y < it.offset + it.size
        } ?: return@awaitEachGesture
        val entry = entries().getOrNull(row.index) ?: return@awaitEachGesture
        if (entry.loops == 0 || row.key != entry.id || entries().count { it.loops != 0 } < 2) return@awaitEachGesture

        val firstDrag = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            ?: return@awaitEachGesture
        var drag = PlaylistDrag(entry.id, row.index, row.size, down.position.y - row.offset, firstDrag.position.y)
        onDrag(drag)
        try {
            val released = verticalDrag(firstDrag.id) { change ->
                change.consume()
                drag = drag.copy(pointerY = change.position.y)
                onDrag(drag)
            }
            if (released) {
                val visible = listState.layoutInfo.visibleItemsInfo
                val lastMovable = entries().indexOfLast { it.loops != 0 }
                val to = drag.destination(visible, lastMovable)
                if (to != row.index) onDrop(entry.id, to)
            }
        } finally {
            onDrag(null)
        }
    }
}
