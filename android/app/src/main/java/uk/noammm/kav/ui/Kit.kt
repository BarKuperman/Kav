package uk.noammm.kav.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Kav's controls, one of each: buttons, icon buttons, chips, a segmented control, grouped lists and their rows, section
// and screen headers, cards, a sheet's header, one switch and a line's plate. Their sizes, shapes, type and colours all
// come from K, so a screen built of them looks like every other.

enum class ButtonStyle { Primary, Secondary, Plain, Destructive }

// Primary: the one main action of a screen or sheet. Secondary: the others. Plain: an action in a line of text.
// Destructive: one that ends or removes something. busy: a spinner beside the label, the button's width kept.
@Composable
fun KavButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.Primary,
    icon: ImageVector? = null,
    busy: Boolean = false,
    enabled: Boolean = true,
    wide: Boolean = false,
    image: androidx.compose.ui.graphics.ImageBitmap? = null,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .97f else 1f, tween(100), label = "press")
    // Turning on or off, the button eases to its colours.
    val fill by animateColorAsState(when (style) {
        ButtonStyle.Primary -> if (enabled) K.accent else K.fill
        ButtonStyle.Secondary, ButtonStyle.Destructive -> K.fill
        ButtonStyle.Plain -> Color.Transparent
    }, tween(200), label = "buttonFill")
    // A skin's button piece in place of the fill: pressed, the main one's, or the button's.
    val piece = K.skin?.let { sk ->
        if (style == ButtonStyle.Plain) null
        else (if (pressed) sk["buttonPressed"] else null) ?: (if (style == ButtonStyle.Primary) sk["buttonPrimary"] else null) ?: sk["button"]
    }
    val ink by animateColorAsState(when {
        !enabled -> K.textTertiary
        piece?.ink != null && style != ButtonStyle.Destructive -> piece.ink
        style == ButtonStyle.Primary -> if (piece != null) K.text else K.onAccent
        style == ButtonStyle.Secondary -> K.text
        style == ButtonStyle.Plain -> K.accentInk
        else -> K.critical
    }, tween(200), label = "buttonInk")
    Row(
        modifier
            .then(if (wide) Modifier.fillMaxWidth() else Modifier)
            // One height for every style, so buttons side by side line up.
            .heightIn(min = 52.dp)
            .graphicsLayer { scaleX = press; scaleY = press }
            .clip(K.capsule)
            .then(if (piece != null) Modifier.skin(piece) else Modifier.background(fill))
            .then(if (style == ButtonStyle.Plain || piece != null) Modifier else Modifier.controlOutline())
            .clickable(source, LocalIndication.current, enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (style == ButtonStyle.Plain) K.gap4 else K.gap5),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        // The spinner opens beside the label and closes again (in the icon's place), so the label slides over.
        androidx.compose.animation.AnimatedVisibility(
            busy,
            enter = fadeIn(tween(150)) + androidx.compose.animation.expandHorizontally(spring(dampingRatio = 1f, stiffness = 500f)),
            exit = fadeOut(tween(120)) + androidx.compose.animation.shrinkHorizontally(spring(dampingRatio = 1f, stiffness = 500f)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spinner(16.dp, track = ink.copy(alpha = .25f), arc = ink)
                Spacer(Modifier.width(K.gap2))
            }
        }
        if (icon != null) androidx.compose.animation.AnimatedVisibility(
            !busy,
            enter = fadeIn(tween(150)) + androidx.compose.animation.expandHorizontally(spring(dampingRatio = 1f, stiffness = 500f)),
            exit = fadeOut(tween(120)) + androidx.compose.animation.shrinkHorizontally(spring(dampingRatio = 1f, stiffness = 500f)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(K.gap2))
            }
        }
        // Another app's own icon (a store's), as it is on the phone.
        image?.let {
            androidx.compose.foundation.Image(it, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(K.gap2))
        }
        // A label that changes (Show, Hide) fades from one to the other while the button eases to its new width.
        ChangingText(label) { Text(it, style = K.type.bodyStrong, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

// Words that change in place (a label, a status): the old fade out as the new fade in, and what holds them eases to its
// new size rather than jumping.
@Composable
fun ChangingText(text: String, modifier: Modifier = Modifier, content: @Composable (String) -> Unit) {
    AnimatedContent(
        text, modifier,
        transitionSpec = {
            (fadeIn(tween(220)) togetherWith fadeOut(tween(150)))
                .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) })
        },
        label = "changingText",
    ) { content(it) }
}

// A value that steps (a time moved Later or Earlier, a count): the new one rolls in from the way it moved, up when it
// grew and down when it shrank, as a clock's digits turn. order: how two values compare; by default as text.
@Composable
fun RollingText(
    text: String,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = K.type.body,
    order: Comparator<String> = naturalOrder(),
) {
    AnimatedContent(
        text, modifier,
        transitionSpec = {
            val up = order.compare(targetState, initialState) >= 0
            ((slideInVertically(spring(dampingRatio = 1f, stiffness = 500f)) { if (up) it / 2 else -it / 2 } + fadeIn(tween(220))) togetherWith
                (slideOutVertically(spring(dampingRatio = 1f, stiffness = 500f)) { if (up) -it / 2 else it / 2 } + fadeOut(tween(150))))
                .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) })
        },
        label = "rollingText",
    ) { Text(it, style = style, maxLines = 1) }
}

// A round icon button: Back, Share, Settings, Swap, Close. floating: glass, for one over a map or a list.
@Composable
fun KavIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    floating: Boolean = false,
    tint: Color = K.textSecondary,
    size: Dp = 48.dp,
) {
    Box(
        modifier
            .size(size)
            .then(K.skin?.get("button")?.let { Modifier.clip(K.capsule).skin(it) }
                ?: if (floating) Modifier.glassSurface(K.pill(size / 2)) else Modifier.clip(K.capsule).background(K.fill).controlOutline())
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (size < 44.dp) 20.dp else 24.dp))
    }
}

// A choice among a few, filled with the accent while chosen; a menu with a trailing ExpandMore. check: a tick on a
// chosen one, for a filter that takes several at once. Choosing never changes a chip's size: the tick's place is
// always kept, and only the colours and the tick fade.
@Composable
fun KavChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailing: ImageVector? = null,
    check: Boolean = false,
    // A chip that can't be used yet: in place, greyed and not tappable, as a disabled button is.
    enabled: Boolean = true,
) {
    // On a skin, a chosen chip is its button pressed.
    val piece = K.skin?.let { sk -> (if (selected) sk["buttonPressed"] else null) ?: sk["button"] }
    val fill by animateColorAsState(if (selected) K.accent else K.fill, tween(150), label = "chipFill")
    val ink by animateColorAsState(when {
        !enabled -> K.textTertiary
        piece != null -> piece.ink ?: K.text
        selected -> K.onAccent
        else -> K.textSecondary
    }, tween(150), label = "chipInk")
    val face = if (piece != null) Modifier.clip(K.capsule).skin(piece) else Modifier.clip(K.capsule).background(fill).controlOutline()
    val ticked by animateFloatAsState(if (selected) 1f else 0f, tween(150), label = "chipTick")
    // With a tick, the label stays centred in room that fits the tick at its start, so choosing moves nothing.
    if (check) {
        Box(
            modifier
                .minimumInteractiveComponentSize()
                .heightIn(min = 36.dp)
                .then(face)
                .semantics { this.selected = selected }
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            ChangingText(label, Modifier.padding(horizontal = 29.dp)) { Text(it, style = K.type.subhead, color = ink, maxLines = 1) }
            Icon(
                Icons.Rounded.Check, null, tint = ink,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 9.dp).size(18.dp).graphicsLayer { alpha = ticked },
            )
        }
        return
    }
    Row(
        modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 36.dp)
            .then(face)
            .semantics { this.selected = selected }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = K.gap4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap2),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
        ChangingText(label) { Text(it, style = K.type.subhead, color = ink, maxLines = 1) }
        if (trailing != null) Icon(trailing, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
    }
}

// One choice of a few that changes a view: segments in one capsule, the chosen one on an accent thumb that slides to it,
// as a chosen chip is filled. Up to three are equal; four or five (the providers) are each as wide as its name needs,
// with the room left shared out evenly, so a long name isn't squeezed. Text only; five segments at most.
@Composable
fun KavSegmented(
    options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
    // A segment that can't be chosen right now: greyed and not tappable, with the reason said beside the control.
    enabled: (Int) -> Boolean = { true },
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = K.type.subhead
    // On a skin, the track is a field and the chosen one a button on it.
    val track = K.skin?.get("field")
    val thumb = K.skin?.get("button")
    BoxWithConstraints(modifier.fillMaxWidth().height(40.dp).clip(K.capsule)
        .then(if (track != null) Modifier.skin(track) else Modifier.background(K.fill).controlOutline()).padding(3.dp)) {
        val n = options.size.coerceAtLeast(1)
        val widths = remember(options, maxWidth, style, density) {
            if (n < 4) List(n) { maxWidth / n } else {
                // As wide as the name when chosen, in its heavier weight.
                val natural = options.map {
                    with(density) { measurer.measure(it, style.copy(fontWeight = FontWeight.Medium)).size.width.toDp() } + 24.dp
                }
                val sum = natural.fold(0.dp) { a, b -> a + b }
                if (sum <= maxWidth) natural.map { it + (maxWidth - sum) / n } else natural.map { it * (maxWidth / sum) }
            }
        }
        val start = widths.take(selected.coerceIn(0, widths.size)).fold(0.dp) { a, b -> a + b }
        val at by animateDpAsState(start, spring(dampingRatio = 1f, stiffness = 500f), label = "thumb")
        val wide by animateDpAsState(widths.getOrElse(selected) { 0.dp }, spring(dampingRatio = 1f, stiffness = 500f), label = "thumbWidth")
        Box(Modifier.offset(x = at).width(wide).fillMaxHeight().clip(K.capsule)
            .then(if (thumb != null) Modifier.skin(thumb) else Modifier.background(K.accent)))
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, option ->
                Box(
                    Modifier.width(widths.getOrElse(i) { 0.dp }).fillMaxHeight().clip(K.capsule)
                        .semantics { this.selected = i == selected }
                        .clickable(enabled = enabled(i), role = Role.Tab) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    val ink by animateColorAsState(
                        when {
                            i == selected -> if (thumb != null) thumb.ink ?: K.text else K.onAccent
                            enabled(i) -> K.textSecondary
                            else -> K.textTertiary
                        },
                        tween(150), label = "segmentInk",
                    )
                    // A label too long for its segment (five of them, in Hebrew) steps down in size until it fits.
                    var size by remember(option) { mutableStateOf(K.type.subhead.fontSize) }
                    // The picked label's weight fades in as the thumb slides to it, and out as it leaves: the regular and
                    // the medium label are drawn over each other. The medium one is the one fitted, so the size holds.
                    val bold by animateFloatAsState(if (i == selected) 1f else 0f, tween(150), label = "segmentWeight")
                    // Read once, as one label: the two drawn over each other aren't, as one of them is always clear.
                    Box(Modifier.clearAndSetSemantics { text = androidx.compose.ui.text.AnnotatedString(option) }, contentAlignment = Alignment.Center) {
                        Text(
                            option, style = K.type.subhead.copy(fontSize = size), maxLines = 1, color = ink,
                            modifier = Modifier.graphicsLayer { alpha = 1f - bold },
                        )
                        Text(
                            option, style = K.type.subhead.copy(fontSize = size), maxLines = 1, color = ink,
                            fontWeight = FontWeight.Medium, modifier = Modifier.graphicsLayer { alpha = bold },
                            onTextLayout = { if (it.hasVisualOverflow && size > 10.sp) size *= .92f },
                        )
                    }
                }
            }
        }
    }
}

class ListGroupScope {
    internal val rows = mutableListOf<@Composable () -> Unit>()
    fun row(content: @Composable () -> Unit) { rows += content }
}

// Rows that belong together, on one card: the card's own shade, a hairline round it and between its rows, inset to
// where their text starts. The header and the footer sit outside it.
@Composable
fun ListGroup(
    modifier: Modifier = Modifier,
    header: String? = null,
    footer: String? = null,
    inset: Dp = K.gap4,
    content: ListGroupScope.() -> Unit,
) {
    val rows = ListGroupScope().apply(content).rows
    Column(modifier.fillMaxWidth()) {
        header?.let { SectionHeader(it) }
        Column(Modifier.fillMaxWidth().panel(K.rCard)) {
            rows.forEachIndexed { i, row ->
                if (i > 0) Separator(inset)
                row()
            }
        }
        footer?.let { NoteCard(it, Modifier.padding(top = K.gap2)) }
    }
}

// A control at a header's end that keeps its whole touch area without making the header taller: laid out as tall as
// nothing, and drawn centred on the title.
internal fun Modifier.overlapsHeight(): Modifier = layout { m, c ->
    val p = m.measure(c.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
    layout(p.width, 0) { p.place(0, -p.height / 2) }
}

// As overlapsHeight, and only as wide as its mark: a row's (i) keeps its whole touch area, over the gaps beside it,
// without taking room from the row's title.
internal fun Modifier.overlapsToMark(mark: Dp): Modifier = layout { m, c ->
    val p = m.measure(c.copy(minWidth = 0, minHeight = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
    val w = mark.roundToPx()
    layout(w, 0) { p.place((w - p.width) / 2, -p.height / 2) }
}

// A hairline across a group, from inset at its start.
@Composable
fun Separator(inset: Dp = K.gap4) {
    Box(Modifier.fillMaxWidth().padding(start = inset).height(0.5.dp).background(K.separator))
}

// One row of a grouped list a LazyColumn lays out: the rows share one card, rounded at the first and the last, with a
// hairline between them from inset at the start.
fun Modifier.groupItem(first: Boolean, last: Boolean, inset: Dp = K.gap4): Modifier {
    val r = K.rCard
    val shape = RoundedCornerShape(
        topStart = if (first) r else 0.dp, topEnd = if (first) r else 0.dp,
        bottomStart = if (last) r else 0.dp, bottomEnd = if (last) r else 0.dp,
    )
    val line = K.separator
    // The hairline between this row and the one above it, from the text's start.
    fun DrawScope.divider(w: Float) {
        if (first) return
        val start = inset.toPx()
        if (layoutDirection == LayoutDirection.Ltr) drawLine(line, Offset(start, w / 2), Offset(size.width, w / 2), w)
        else drawLine(line, Offset(0f, w / 2), Offset(size.width - start, w / 2), w)
    }
    // A skin's field as one box round the whole group, the ends that belong to other rows pushed out of sight.
    val field = K.skin?.get("field")
    if (field != null) return clip(shape).drawWithContent {
        val s = field.scale * density
        val top = if (first) 0f else -field.insets[1] * s - 1
        val bottom = if (last) size.height else size.height + field.insets[3] * s + 1
        nineSlice(field, top = top, bottom = bottom)
        drawContent()
        divider(.5.dp.toPx())
    }
    // A theme's outline round the card, worked out once for the row's size, its ends pushed out of sight as Kav's are.
    val style = K.outline
    if (style != null) return clip(shape).background(K.surface).drawWithCache {
        val radius = r.toPx()
        val top = if (first) 0f else -radius * 2 - 8.dp.toPx()
        val bottom = if (last) size.height else size.height + radius * 2 + 8.dp.toPx()
        val edge = kept(style, outlineOf(style, RoundRect(0f, top, size.width, bottom, CornerRadius(radius)), line, card = true).over)
        onDrawWithContent {
            drawContent()
            edge()
            divider(.5.dp.toPx())
        }
    }
    return clip(shape).background(K.surface).drawWithContent {
        drawContent()
        val w = .5.dp.toPx()
        val radius = r.toPx()
        // The card's outline, with the ends that belong to other rows pushed out of sight.
        val top = if (first) w / 2 else -radius * 2
        val bottom = if (last) size.height - w / 2 else size.height + radius * 2
        drawRoundRect(
            line, Offset(w / 2, top), Size(size.width - w, bottom - top), CornerRadius(radius - w / 2), style = Stroke(w),
        )
        divider(w)
    }
}

// A row of a list: its title and a line under it, something at its start (an icon, a tile), and at its end a value or
// a control; a chevron where it opens something. info: its explanation, behind a small (i) before what's at its end,
// which opens under the row inside its card: for a row with no header over it to carry one (a switch on its own).
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    chevron: Boolean = onClick != null,
    titleColor: Color = K.text,
    subtitleMaxLines: Int = 1,
    subtitleColor: Color? = null,
    info: String? = null,
    // Text from outside Kav (a place's name) wraps whole rather than being cut (DESIGN.md 2.6).
    titleMaxLines: Int = 1,
) {
    if (info != null) {
        var open by rememberSaveable(title) { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth()) {
            ListRow(
                title, modifier, subtitle, value, leading,
                trailing = { InfoButton(open, title, Modifier.overlapsToMark(18.dp)) { open = !open }; trailing?.invoke() },
                onClick, chevron, titleColor, subtitleMaxLines, subtitleColor, titleMaxLines = titleMaxLines,
            )
            InfoNote(open, info, Modifier.padding(start = K.gap4, end = K.gap4, bottom = K.gap3))
        }
        return
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (subtitle != null) 64.dp else 48.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = K.gap4, vertical = K.gap3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap3),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = K.type.body, color = titleColor, maxLines = titleMaxLines, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = K.type.subhead, color = subtitleColor ?: Color.Unspecified, maxLines = subtitleMaxLines, overflow = TextOverflow.Ellipsis) }
        }
        // A value that comes later (a distance once you're found) fades in, and a new one rolls over the old.
        var kept by remember { mutableStateOf(value) }
        if (value != null) kept = value
        androidx.compose.animation.AnimatedVisibility(
            value != null,
            enter = fadeIn(tween(220, delayMillis = 60)) + androidx.compose.animation.expandHorizontally(spring(dampingRatio = 1f, stiffness = 500f)),
            exit = fadeOut(tween(150)) + androidx.compose.animation.shrinkHorizontally(spring(dampingRatio = 1f, stiffness = 500f)),
        ) { LiveText(kept.orEmpty(), style = K.type.subhead.tabular, maxLines = 1) }
        trailing?.invoke()
        if (chevron) {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = K.textTertiary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

// A section's header, the one look for every section title (InfoHeader's too): lined up with its rows' text, well above
// its card and close over it, so it sits with the card it names, with an action at its end where it has one.
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null, top: Dp = K.gap6) {
    Row(
        modifier.fillMaxWidth().padding(start = K.gap4, end = K.gap2, top = top, bottom = K.gap2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = K.type.header, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            // An action that changes its words (Edit, then Done) fades from one to the other.
            ChangingText(action) {
                Text(
                    it, style = K.type.caption, color = K.accentInk,
                    modifier = Modifier.overlapsHeight().minimumInteractiveComponentSize().clip(K.capsule)
                        .clickable(role = Role.Button, onClick = onAction).padding(horizontal = K.gap2),
                )
            }
        }
    }
}

// A screen's header. large: a tab's own name, big, at the start; else a pushed screen's title beside Back.
@Composable
fun ScreenHeader(
    title: String,
    back: (() -> Unit)? = null,
    large: Boolean = back == null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().topBar().padding(horizontal = K.gap4, vertical = K.gap3).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap3),
    ) {
        if (back != null) BackButton(back)
        Text(
            title, style = if (large) K.type.largeTitle else K.type.title, color = topBarInk, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

// A card: its own shade, a hairline, 16 dp inside.
@Composable
fun KavCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().panel(K.rCard)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(K.gap4),
        content = content,
    )
}

// A short note of a few words or lines (a hint, a footer, what something does) in a quiet card of its own, never loose on
// the page.
@Composable
fun NoteCard(text: String, modifier: Modifier = Modifier, color: Color = K.textSecondary) {
    Text(
        text, style = K.type.subhead, color = color,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(K.rTile)).background(K.fill)
            .padding(horizontal = K.gap4, vertical = K.gap3),
    )
}

// A sheet's title row: its title, a line under it where there is one, and Close.
@Composable
fun SheetHeader(title: String, onClose: () -> Unit, subtitle: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap3)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = K.type.title)
            subtitle?.let { Text(it, style = K.type.subhead, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        action?.invoke()
        KavIconButton(Icons.Rounded.Close, T("Close", "סגירה"), onClose, size = 36.dp)
    }
}

// The one switch: the accent when on, a quiet track when off, a white thumb that slides across.
@Composable
fun KavSwitch(on: Boolean, modifier: Modifier = Modifier) {
    val track by animateColorAsState(if (on) K.accent else K.fillStrong, label = "track")
    val at by animateDpAsState(if (on) 22.dp else 2.dp, spring(dampingRatio = 1f, stiffness = 500f), label = "thumb")
    Box(modifier.size(52.dp, 32.dp).clip(K.capsule).background(track).controlOutline()) {
        Box(Modifier.offset(x = at, y = 2.dp).size(28.dp).shadow(2.dp, K.capsule).clip(K.capsule).background(Color.White))
    }
}

// A line's number on its plate: the mode's glyph and the number, on the mode's or operator's colour (linePlate) or
// Kav's quiet fill. 44 dp wide at least, so plates in a column line up; dense: the smaller one, in a line of text;
// look: the badges' look, Settings' own unless a preview shows one going. The strip look, for buses: a grey plate over a
// strip of the operator's colour. A change of look morphs one into the other where the plate stands: the grey comes
// over the colour, the strip rises under it, and the number moves up into the grey.
@Composable
fun LinePlateBadge(
    number: String?,
    mode: Mode,
    plate: ModePlate?,
    modifier: Modifier = Modifier,
    dense: Boolean = false,
    glyph: (@Composable (ink: Color, size: Dp) -> Unit)? = null,
    look: LineBadgeAppearance = K.lineBadgeAppearance,
) {
    val color = if (mode == Mode.BUS) sababusColor(number) else null
    val shown = color?.let { operatorPlate(it) } ?: plate
    val shape = RoundedCornerShape(K.rBadge)
    val mark = if (dense) 12.dp else 14.dp
    val strip by animateFloatAsState(
        if (look == LineBadgeAppearance.STRIP && mode == Mode.BUS) 1f else 0f, tween(300), label = "badgeLook",
    )
    val text = Ink.text
    val ink = lerp(shown?.ink ?: text, text, strip)
    val glyphInk = lerp(shown?.ink ?: Ink.textSecondary, Ink.textSecondary, strip)
    val badgePlate = Ink.badgePlate
    Column(
        modifier
            .widthIn(min = 44.dp)
            .width(IntrinsicSize.Max)
            .height(if (dense) 24.dp else 28.dp)
            .clip(shape)
            .background(shown?.fill ?: Ink.fill)
            .border(1.dp, lerp(shown?.edge ?: Color.Transparent, Ink.borderStrong, strip), shape),
    ) {
        Row(
            Modifier.fillMaxWidth().weight(1f).background(badgePlate.copy(alpha = badgePlate.alpha * strip))
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        ) {
            if (glyph != null) glyph(glyphInk, mark) else ModeGlyph(mode, glyphInk, mark)
            if (!number.isNullOrBlank()) {
                Text(
                    sababusLabel(number) ?: number,
                    style = (if (dense) K.type.subhead else K.type.bodyStrong).tabular, color = ink,
                    fontWeight = FontWeight.Medium, maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(4.dp * strip))
    }
}

// A badge drawn its own way in Kav's look and as a strip-look LinePlateBadge: a change of look in Settings fades the one
// into the other while the room it takes eases.
@Composable
fun BadgeLookSwitch(strip: Boolean, modifier: Modifier = Modifier, content: @Composable (strip: Boolean) -> Unit) {
    AnimatedContent(
        strip, modifier,
        transitionSpec = {
            (fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(150)))
                .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) })
        },
        label = "badgeLook",
    ) { content(it) }
}

// The width a LinePlateBadge takes for a number, for lining plates up in a column.
internal fun linePlateWidth(numberWidth: Dp, dense: Boolean = false): Dp =
    maxOf(44.dp, 12.dp + (if (dense) 12.dp else 14.dp) + if (numberWidth > 0.dp) 4.dp + numberWidth else 0.dp)
