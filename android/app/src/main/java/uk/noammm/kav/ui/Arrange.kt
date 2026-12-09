package uk.noammm.kav.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

// Rows a rider puts in their own order by dragging a row's handle, or by TalkBack's Move up and Move down: the saved
// stops and Home's cards. While a row is held the order is as it is under the finger, and it is saved when the row is
// let go. A drag's handler lives as long as its row, so the saved order and how to save are read as they are now.
internal class Arranging<K : Any>(private val saved: State<List<K>>, private val save: State<(List<K>) -> Unit>) {
    private var sorting by mutableStateOf<List<K>?>(null)
    var held by mutableStateOf<K?>(null)
        private set
    var dragY by mutableFloatStateOf(0f)
        private set
    private val heights = HashMap<K, Int>()

    val order: List<K> get() = sorting ?: saved.value

    fun measured(k: K, height: Int) { heights[k] = height }

    fun start(k: K) { sorting = saved.value; held = k; dragY = 0f }

    fun drag(k: K, by: Float) {
        dragY += by
        // It takes a neighbor's place once it has passed half of it.
        val next = (sorting ?: return).toMutableList()
        var to = next.indexOf(k)
        if (to < 0) return
        while (to < next.lastIndex && dragY > (heights[next[to + 1]] ?: 1) / 2f) {
            dragY -= heights[next[to + 1]] ?: 1
            next.add(to + 1, next.removeAt(to)); to++
        }
        while (to > 0 && dragY < -(heights[next[to - 1]] ?: 1) / 2f) {
            dragY += heights[next[to - 1]] ?: 1
            next.add(to - 1, next.removeAt(to)); to--
        }
        if (next != sorting) sorting = next
    }

    fun drop() {
        sorting?.let { if (it != saved.value) save.value(it) }
        sorting = null; held = null; dragY = 0f
    }

    // One place up (-1) or down (1), saved at once.
    fun move(k: K, by: Int) {
        val next = order.toMutableList()
        val at = next.indexOf(k)
        if (at < 0 || at + by !in next.indices) return
        next.add(at + by, next.removeAt(at))
        save.value(next)
    }
}

@Composable
internal fun <K : Any> rememberArranging(saved: List<K>, save: (List<K>) -> Unit): Arranging<K> {
    val latest = rememberUpdatedState(saved)
    val saving = rememberUpdatedState(save)
    return remember { Arranging(latest, saving) }
}

// How far a row is lifted, 0 to 1: up while it is held, back down when it is let go.
@Composable
internal fun <K : Any> Arranging<K>.lift(k: K?): Float =
    animateFloatAsState(if (k != null && held == k) 1f else 0f, spring(dampingRatio = 1f, stiffness = 600f), label = "lift").value

// A row being arranged: while held it follows the finger, a little larger and raised over the others. k: null for a
// row that keeps its place.
internal fun <K : Any> Modifier.arranged(a: Arranging<K>, k: K?, lift: Float): Modifier {
    val lifted = k != null && a.held == k
    return onSizeChanged { if (k != null) a.measured(k, it.height) }
        .zIndex(if (lifted) 1f else lift)
        .graphicsLayer {
            translationY = if (lifted) a.dragY else 0f
            scaleX = 1f + .04f * lift; scaleY = 1f + .04f * lift
            shadowElevation = 8f * lift
        }
}

// The handle a row is dragged by, at its end. name: what the row is, for its spoken label.
@Composable
internal fun <K : Any> ArrangeHandle(a: Arranging<K>, k: K, name: String) {
    val order = a.order
    val at = order.indexOf(k)
    Box(Modifier.size(48.dp).semantics {
        contentDescription = T("Reorder $name", "שינוי הסדר של $name")
        customActions = buildList {
            if (at > 0) add(CustomAccessibilityAction(T("Move up", "הזזה למעלה")) { a.move(k, -1); true })
            if (at in 0 until order.lastIndex) add(CustomAccessibilityAction(T("Move down", "הזזה למטה")) { a.move(k, 1); true })
        }
    }.pointerInput(k) {
        try { detectVerticalDragGestures(
            onDragStart = { a.start(k) },
            onDragEnd = { a.drop() },
            onDragCancel = { a.drop() },
            onVerticalDrag = { change, by -> change.consume(); a.drag(k, by) },
        ) } finally { if (a.held == k) a.drop() }
    }, contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.DragHandle, contentDescription = null, tint = K.textTertiary, modifier = Modifier.size(20.dp))
    }
}
