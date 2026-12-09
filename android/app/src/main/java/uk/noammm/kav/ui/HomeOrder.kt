package uk.noammm.kav.ui

import android.content.Context
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import uk.noammm.kav.ext.ExtApp

// The order of Home's cards, kept on the phone (ImNoammm/Kav issue #190, fork only): Kav's own sections plus one row
// per extension home card, dragged into place in Settings > Look > Home. The map stays on top and isn't a row, and
// the old look keeps its fixed order (Home.kt).
internal object HomeOrder {
    const val FAVOURITES = "favourites"
    const val TRIP = "trip" // the active-trip card, or the suggestions card when there is none: they never coexist
    const val ON_BUS = "on-bus"
    const val PAYMENTS = "payments"
    const val RECENT = "recent"
    fun ext(identity: String) = "ext:$identity"

    // null until a change is saved: the default order.
    var saved by mutableStateOf<List<String>?>(null)
        private set
    private var read = false

    private fun store(ctx: Context) = ctx.applicationContext.getSharedPreferences("home-order", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (read) return
        read = true
        saved = store(ctx).getString("order", null)?.split('|')?.filter { it.isNotEmpty() }
    }

    fun set(ctx: Context, order: List<String>) {
        saved = order
        store(ctx).edit().putString("order", order.joinToString("|")).apply()
    }

    // The default: Kav's own, with the extensions' home cards between the on-bus card and paying, in switch-on order.
    fun defaults(homeExt: List<String>): List<String> =
        listOf(FAVOURITES, TRIP, ON_BUS) + homeExt.map { ext(it) } + listOf(PAYMENTS, RECENT)

    // The saved order, cards gone since dropped, anything new where the default puts it among the rest.
    fun effective(homeExt: List<String>): List<String> {
        val defs = defaults(homeExt)
        val cur = saved?.filter { it in defs }?.toMutableList() ?: return defs
        for (id in defs) {
            if (id in cur) continue
            val at = defs.indexOf(id)
            val next = defs.subList(at + 1, defs.size).firstOrNull { it in cur }
            if (next != null) cur.add(cur.indexOf(next), id)
            else {
                val prev = defs.subList(0, at).lastOrNull { it in cur }
                if (prev != null) cur.add(cur.indexOf(prev) + 1, id) else cur.add(id)
            }
        }
        return cur
    }

    // id one place up (by -1) or down (by +1); the whole shown order becomes the saved one.
    fun move(ctx: Context, homeExt: List<String>, id: String, by: Int) {
        val cur = effective(homeExt).toMutableList()
        val i = cur.indexOf(id)
        val j = i + by
        if (i < 0 || j !in cur.indices) return
        cur.add(j, cur.removeAt(i))
        set(ctx, cur)
    }

    // A row's name: Kav's own words, or the extension's display name.
    @Composable
    fun name(id: String): String = when (id) {
        FAVOURITES -> T("Favourites", "מועדפים")
        TRIP -> T("Active trip and suggestions", "נסיעה פעילה והצעות")
        ON_BUS -> T("The bus you're on", "האוטובוס שאתם עליו")
        PAYMENTS -> T("Paying", "תשלומים")
        RECENT -> T("Recent trips", "נסיעות אחרונות")
        else -> {
            val ctx = LocalContext.current
            val identity = id.removePrefix("ext:")
            runCatching { ExtApp.hub(ctx).registry.installed.firstOrNull { it.namespace.key == identity }?.displayName }
                .getOrNull() ?: identity
        }
    }
}

// The reorder sheet, from Settings > Look > Home: a row per card, dragged by its handle; the row floats over the rest
// and swaps with the row whose middle it passes, and every swap is saved at once. Anything odd opening it - the kept
// order, the extensions list, a card's name - shows a quiet note instead of crashing the app, and a drag that goes
// wrong just stops.
@Composable
internal fun HomeOrderSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val prep = runCatching {
        HomeOrder.load(ctx)
        homeSlotIds().also { HomeOrder.effective(it) }
    }
    BottomSheet(onDismiss, scrolls = true) { close ->
        SheetHeader(
            T("Arrange home cards", "סידור כרטיסי הבית"), { close(onDismiss) },
            subtitle = T("Drag a card by its handle to move it", "גררו כרטיס מהידית כדי להזיז אותו"),
        )
        if (prep.isFailure) {
            Text(
                T("The order couldn't open right now", "אי אפשר לפתוח את הסידור כרגע"),
                style = K.type.body, color = K.text, modifier = Modifier.padding(K.gap4),
            )
            Text(
                prep.exceptionOrNull()?.toString().orEmpty(),
                style = K.type.subhead, color = K.textSecondary, modifier = Modifier.padding(K.gap4),
            )
            return@BottomSheet
        }
        val homeExt = prep.getOrThrow()
        val order = runCatching { HomeOrder.effective(homeExt) }.getOrElse { HomeOrder.defaults(homeExt) }
        var dragging by remember { mutableStateOf<String?>(null) }
        var dragOffset by remember { mutableFloatStateOf(0f) }
        // A row's measured height: rows with a subtitle are taller, and the swap lines are their middles.
        val heights = remember { mutableStateMapOf<String, Int>() }
        ListGroup(Modifier.padding(top = K.gap3)) {
            order.forEach { id ->
                row {
                    val held = dragging == id
                    ListRow(
                        runCatching { HomeOrder.name(id) }.getOrDefault(id.removePrefix("ext:")),
                        subtitle = if (id.startsWith("ext:")) T("Extension", "תוסף") else null,
                        chevron = false,
                        modifier = Modifier
                            .zIndex(if (held) 1f else 0f)
                            .graphicsLayer { translationY = if (held) dragOffset else 0f }
                            .onGloballyPositioned { heights[id] = it.size.height },
                        trailing = {
                            Icon(
                                Icons.Rounded.DragIndicator,
                                contentDescription = T("Drag to move", "גרירה להזזה"),
                                tint = K.textSecondary,
                                modifier = Modifier.padding(K.gap2).pointerInput(id) {
                                    detectDragGestures(
                                        onDragStart = { runCatching { dragging = id; dragOffset = 0f } },
                                        onDrag = { change, amount ->
                                            runCatching {
                                                change.consume()
                                                dragOffset += amount.y
                                                val cur = HomeOrder.effective(homeExt)
                                                val i = cur.indexOf(id)
                                                if (i < 0) return@runCatching
                                                val myH = heights[id] ?: return@runCatching
                                                if (dragOffset > 0 && i < cur.lastIndex) {
                                                    val nextH = heights[cur[i + 1]] ?: return@runCatching
                                                    if (dragOffset > (myH + nextH) / 2f) {
                                                        HomeOrder.move(ctx, homeExt, id, +1)
                                                        dragOffset -= nextH
                                                    }
                                                } else if (dragOffset < 0 && i > 0) {
                                                    val prevH = heights[cur[i - 1]] ?: return@runCatching
                                                    if (-dragOffset > (myH + prevH) / 2f) {
                                                        HomeOrder.move(ctx, homeExt, id, -1)
                                                        dragOffset += prevH
                                                    }
                                                }
                                            }
                                        },
                                        onDragEnd = { runCatching { dragging = null; dragOffset = 0f } },
                                        onDragCancel = { runCatching { dragging = null; dragOffset = 0f } },
                                    )
                                },
                            )
                        },
                    )
                }
            }
        }
        Text(
            T("The map always stays on top.", "המפה נשארת תמיד למעלה."),
            style = K.type.subhead, color = K.textSecondary, modifier = Modifier.padding(K.gap4),
        )
    }
}
