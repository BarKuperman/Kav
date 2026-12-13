package uk.noammm.kav.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import uk.noammm.kav.TicketStore

// The order of Home's cards on its new look, kept on the phone: Kav's own sections and a row for each extension's
// home card, arranged from Settings > Look. The map and the places on it stay on top and aren't rows, and the old look
// keeps its own order (Home.kt).
internal object HomeOrder {
    // The trip under way, or the suggestions when there is none: the two never show together.
    const val TRIP = "trip"
    const val ON_BUS = "on-bus"
    const val PAYMENTS = "payments"
    const val RECENT = "recent"
    const val SAVED = "saved"
    fun ext(identity: String) = "ext:$identity"

    // Null until the rider arranges anything: the default order.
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

    // The default: Kav's own, with the extensions' home cards between the on-bus card and paying, in the order they were
    // switched on.
    fun defaults(homeExt: List<String>): List<String> =
        listOf(TRIP, ON_BUS) + homeExt.map { ext(it) } + listOf(PAYMENTS, SAVED, RECENT)

    // Home's order: the saved one without the cards gone since, and each card it doesn't hold (an extension's switched on
    // since) right under the card the default has before it. A card gone stays in what is saved, so an extension
    // switched off and on again is back where the rider had it.
    fun order(saved: List<String>?, homeExt: List<String>): List<String> {
        val defs = defaults(homeExt)
        val cur = saved?.filter { it in defs }?.distinct()?.toMutableList() ?: return defs
        for ((at, id) in defs.withIndex()) {
            if (id in cur) continue
            val before = defs.subList(0, at).lastOrNull { it in cur }
            cur.add(if (before == null) 0 else cur.indexOf(before) + 1, id)
        }
        return cur
    }

    // The whole order: the rows that were listed for arranging as they were arranged, and every other card (one that
    // can't show now, an extension's that is off) still right under the card it followed, so a card that comes back, and
    // a new one that lands under it, are where the rider would look for them.
    fun placed(saved: List<String>, whole: List<String>, arranged: List<String>): List<String> {
        val out = arranged.toMutableList()
        for (from in listOf(whole, saved)) for ((at, id) in from.withIndex()) {
            if (id in out) continue
            val before = from.subList(0, at).lastOrNull { it in out }
            out.add(if (before == null) 0 else out.indexOf(before) + 1, id)
        }
        return out
    }

    // Whether a card can show on Home as Kav is set now: one that can't isn't offered for arranging, and keeps its place.
    fun canShow(id: String): Boolean = when (id) {
        ON_BUS -> OnBus.on == true
        // As Home shows it on its new look: only with a ticket or a ride in it.
        PAYMENTS -> (TicketStore.kept.isNotEmpty() || TicketStore.history.isNotEmpty()) && (Shown.payments || PayMode.lost.isNotEmpty() ||
            PayMode.offer || TicketStore.kept.any { it.key.startsWith("ext:") } || TicketStore.history.any { it.key.startsWith("ext:") })
        // An extension's, as Home shows it (ExtSlots): only while its code runs, so not once it's switched off.
        else -> !id.startsWith("ext:") || (!uk.noammm.kav.ext.SafeMode.active && uk.noammm.kav.ext.Native.isLoaded(id.removePrefix("ext:")))
    }

    // A row's name: the card's as Kav calls it elsewhere, or the extension's own.
    fun name(id: String): String = when (id) {
        TRIP -> T("Trip and suggestions", "נסיעה והצעות")
        ON_BUS -> T("Recognize the bus", "זיהוי האוטובוס")
        PAYMENTS -> T("Paying", "תשלום")
        RECENT -> T("Recent trips", "נסיעות אחרונות")
        SAVED -> T("Saved trips", "נסיעות שמורות")
        else -> id.removePrefix("ext:").let { uk.noammm.kav.ext.Native.nameOf(it) ?: it }
    }
}

// Arranging Home's cards: a row for each, dragged by its handle as the saved stops are, saved when it is let go.
@Composable
internal fun HomeOrderSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    remember { HomeOrder.load(ctx); OnBus.load(ctx) }
    val whole = HomeOrder.order(HomeOrder.saved, homeSlotIds())
    val arrange = rememberArranging(whole.filter(HomeOrder::canShow)) { HomeOrder.set(ctx, HomeOrder.placed(HomeOrder.saved.orEmpty(), whole, it)) }
    val rows = arrange.order
    BottomSheet(onDismiss, scrolls = true) { close ->
        SheetHeader(T("Arrange cards", "סידור הכרטיסים"), { close(onDismiss) })
        Spacer(Modifier.height(K.gap3))
        rows.forEachIndexed { i, id ->
            key(id) {
                val lift = arrange.lift(id)
                val name = HomeOrder.name(id)
                Box(Modifier.glide(arrange.held != id).arranged(arrange, id, lift)) {
                    ListRow(
                        name, Modifier.groupItem(i == 0, i == rows.lastIndex).background(K.surfaceRaised.copy(alpha = lift)),
                        trailing = { ArrangeHandle(arrange, id, name) },
                        // An extension's own name, however long, takes a second line rather than being cut.
                        titleMaxLines = 2,
                    )
                }
            }
        }
    }
}
