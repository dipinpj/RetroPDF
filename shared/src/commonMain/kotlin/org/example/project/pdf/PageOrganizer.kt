package org.example.project.pdf

import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.delay
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinproject.shared.generated.resources.Res
import kotlinproject.shared.generated.resources.organizer_drag
import kotlinproject.shared.generated.resources.organizer_earlier
import kotlinproject.shared.generated.resources.organizer_later
import kotlinproject.shared.generated.resources.organizer_insert
import kotlinproject.shared.generated.resources.organizer_replace
import kotlinproject.shared.generated.resources.organizer_blank
import kotlinproject.shared.generated.resources.organizer_back
import kotlinproject.shared.generated.resources.organizer_shield
import org.jetbrains.compose.resources.painterResource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

data class OrganizedPage(val id: Int, val source: Int, val page: Int) {
    val label: String get() = when (source) {
        0 -> "Original page $page"
        1 -> "Second PDF · page $page"
        2 -> "Blank A4 page"
        else -> "Blank Letter page"
    }
}

internal const val ORGANIZER_LIMIT = 2000

internal fun validPageSequence(pages: List<OrganizedPage>, original: Int, donor: Int) =
    pages.size in 1..ORGANIZER_LIMIT && pages.map(OrganizedPage::id).distinct().size == pages.size &&
        pages.all {
            when (it.source) {
                0 -> it.page in 1..original
                1 -> it.page in 1..donor
                2, 3 -> it.page == 0
                else -> false
            }
        }

internal data class OrganizerState(
    val pages: List<OrganizedPage>,
    val selected: Set<Int> = emptySet(),
    val nextId: Int = pages.size + 1,
) {
    fun toggle(id: Int) = copy(selected = if (id in selected) selected - id else selected + id)

    fun move(from: Int, to: Int): OrganizerState {
        if (from !in pages.indices || to !in pages.indices || from == to) return this
        return copy(pages = pages.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun reverse(): OrganizerState {
        if (selected.isEmpty()) return copy(pages = pages.reversed())
        val reversed = pages.filter { it.id in selected }.reversed().iterator()
        return copy(pages = pages.map { if (it.id in selected) reversed.next() else it })
    }

    fun delete(): OrganizerState {
        val remaining = pages.filterNot { it.id in selected }
        return if (remaining.isEmpty()) this else copy(pages = remaining, selected = emptySet())
    }

    fun duplicate(): OrganizerState {
        if (pages.size + selected.size > ORGANIZER_LIMIT) return this
        var id = nextId
        return copy(pages = pages.flatMap { if (it.id in selected) listOf(it, it.copy(id = id++)) else listOf(it) }, nextId = id)
    }

    fun insert(entries: List<Pair<Int, Int>>, after: Boolean): OrganizerState {
        if (entries.isEmpty() || pages.size + entries.size > ORGANIZER_LIMIT) return this
        val selectedIndex = if (after) pages.indexOfLast { it.id in selected } else pages.indexOfFirst { it.id in selected }
        val position = if (selectedIndex < 0) (if (after) pages.size else 0) else selectedIndex + if (after) 1 else 0
        val added = entries.mapIndexed { index, (source, page) -> OrganizedPage(nextId + index, source, page) }
        return copy(pages = pages.take(position) + added + pages.drop(position), nextId = nextId + added.size)
    }

    fun replace(donorPages: List<Int>): OrganizerState {
        if (selected.isEmpty() || selected.size != donorPages.size) return this
        val replacements = donorPages.iterator()
        return copy(pages = pages.map { if (it.id in selected) it.copy(source = 1, page = replacements.next()) else it })
    }

    fun interleave(donorPages: List<Int>): OrganizerState {
        val base = pages.filter { it.source != 1 }
        if (donorPages.isEmpty() || base.size + donorPages.size > ORGANIZER_LIMIT) return this
        val alternating = buildList {
            repeat(maxOf(base.size, donorPages.size)) { index ->
                base.getOrNull(index)?.let(::add)
                donorPages.getOrNull(index)?.let { add(OrganizedPage(nextId + index, 1, it)) }
            }
        }
        return copy(pages = alternating, selected = emptySet(), nextId = nextId + donorPages.size)
    }

    companion object {
        fun from(count: Int) = OrganizerState((1..count).map { OrganizedPage(it, 0, it) })
    }
}

internal fun organizerSequenceLabel(pages: List<OrganizedPage>): String = buildList {
    var i = 0
    while (i < pages.size) {
        val first = pages[i]
        var end = i
        if (first.source <= 1) {
            while (end + 1 < pages.size && pages[end + 1].source == first.source &&
                pages[end + 1].page == pages[end].page + 1) end++
        }
        val prefix = if (first.source == 1) "+" else ""
        add(when {
            first.source >= 2 -> "Blank"
            end == i -> "$prefix${first.page}"
            else -> "$prefix${first.page}–$prefix${pages[end].page}"
        })
        i = end + 1
    }
}.joinToString(", ")

private val reorderInk = Color(0xFF171B23)
private val reorderViolet = Color(0xFF3C3454)
private val reorderMist: Color @Composable get() = MaterialTheme.colorScheme.secondaryContainer
private val reorderLime = Color(0xFFEACD91)
private val reorderOutline: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant

private enum class OrganizerMode { Move, Insert, Replace, Blank, More }

@Composable
internal fun PageOrganizer(
    state: OrganizerState,
    originalCount: Int,
    donorName: String?,
    donorCount: Int,
    enabled: Boolean,
    update: (OrganizerState) -> Unit,
    pickDonor: () -> Unit,
    preview: (OrganizedPage) -> PdfFilePreview?,
    apply: () -> Unit,
    source: @Composable (Boolean) -> Unit,
) {
    var mode by remember { mutableStateOf(OrganizerMode.Move) }
    var window by remember { mutableIntStateOf(0) }
    var position by remember { mutableIntStateOf(0) }
    var undo by remember(originalCount, donorName, donorCount) { mutableStateOf<List<OrganizerState>>(emptyList()) }
    var redo by remember(originalCount, donorName, donorCount) { mutableStateOf<List<OrganizerState>>(emptyList()) }
    fun commit(next: OrganizerState) {
        if (next.pages != state.pages) {
            undo = (undo + state).takeLast(40)
            redo = emptyList()
        }
        update(next)
    }
    val pageCount = state.pages.size
    val at = position.coerceIn(0, if (mode == OrganizerMode.Replace) (pageCount - 1).coerceAtLeast(0) else pageCount)
    val move = mode == OrganizerMode.Move
    val more = mode == OrganizerMode.More
    val next = when (mode) {
        OrganizerMode.Insert -> if (donorCount in 1..(ORGANIZER_LIMIT - pageCount)) {
            val target = state.pages.getOrNull(at - 1)
            state.copy(selected = target?.let { setOf(it.id) }.orEmpty())
                .insert((1..donorCount).map { 1 to it }, after = at > 0)
        } else null
        OrganizerMode.Replace -> if (donorCount in 1..(pageCount - at)) {
            state.copy(selected = state.pages.subList(at, at + donorCount).map { it.id }.toSet())
                .replace((1..donorCount).toList())
        } else null
        OrganizerMode.Blank -> if (pageCount < ORGANIZER_LIMIT) {
            val target = state.pages.getOrNull(at - 1)
            state.copy(selected = target?.let { setOf(it.id) }.orEmpty()).insert(listOf(2 to 0), after = at > 0)
        } else null
        else -> state
    }
    OrganizerHeader(if (move) "Reorder Pages" else "Organize Pages") {
        var open by remember { mutableStateOf(false) }
        Box {
            IconButton({ open = true }, enabled = enabled, modifier = Modifier.semantics { contentDescription = "Page actions" }) {
                Text("⋮", style = MaterialTheme.typography.titleLarge)
            }
            DropdownMenu(open, { open = false }) {
                DropdownMenuItem({ Text("Reorder pages") }, { mode = OrganizerMode.Move; open = false })
                DropdownMenuItem({ Text("Insert or replace pages") }, { mode = OrganizerMode.Insert; open = false })
                DropdownMenuItem({ Text("More page actions") }, { mode = OrganizerMode.More; open = false })
            }
        }
    }
    source(move)
    when {
        move -> {
            val sequence = remember(state.pages) { organizerSequenceLabel(state.pages) }
            var dragSequence by remember { mutableStateOf<String?>(null) }
            var dragging by remember { mutableStateOf(false) }
            val historyColors = ButtonDefaults.textButtonColors(
                contentColor = reorderLime, disabledContentColor = Color(0xFFB5A9CA),
            )
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = reorderInk,
                contentColor = Color.White, shadowElevation = 5.dp) {
                Column(Modifier.fillMaxWidth()
                    .background(Brush.horizontalGradient(listOf(reorderInk, reorderViolet)))
                    .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Page order", style = MaterialTheme.typography.titleMedium)
                        Surface(color = reorderLime, contentColor = reorderInk, shape = RoundedCornerShape(50)) {
                            Text("$pageCount pages", Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(dragSequence ?: sequence, fontFamily = homeMono(), fontSize = 20.sp, lineHeight = 26.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    HorizontalDivider(color = Color.White.copy(alpha = .22f))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({
                            val prior = undo.last()
                            undo = undo.dropLast(1)
                            redo = (redo + state).takeLast(40)
                            update(prior)
                        }, enabled = enabled && !dragging && undo.isNotEmpty(), colors = historyColors) { Text("↶  Undo") }
                        TextButton({
                            val later = redo.last()
                            redo = redo.dropLast(1)
                            undo = (undo + state).takeLast(40)
                            update(later)
                        }, enabled = enabled && !dragging && redo.isNotEmpty(), colors = historyColors) { Text("↷  Redo") }
                        TextButton({ commit(OrganizerState.from(originalCount)); window = 0 },
                            enabled = enabled && !dragging, colors = historyColors) { Text("Reset") }
                    }
                }
            }
            ReorderPageGrid(state, window, { window = it }, enabled, preview, ::commit) { draft ->
                dragging = draft != null
                dragSequence = draft?.let { organizerSequenceLabel(it.pages) }
            }
        }
        more -> AdvancedPageOrganizer(state, donorName, donorCount, enabled, ::commit, pickDonor, preview)
        else -> {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp)) {
                FlowRow(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((option, icon, label) in listOf(
                        Triple(OrganizerMode.Insert, Res.drawable.organizer_insert, "Insert PDF"),
                        Triple(OrganizerMode.Replace, Res.drawable.organizer_replace, "Replace"),
                        Triple(OrganizerMode.Blank, Res.drawable.organizer_blank, "Blank page"),
                    )) {
                        FilterChip(mode == option, { mode = option }, enabled = enabled, label = { Text(label) },
                            leadingIcon = { Icon(painterResource(icon), null, Modifier.size(18.dp)) })
                    }
                }
            }
            RetroPanel {
                Text(if (mode == OrganizerMode.Replace) "REPLACE POSITION" else "INSERT POSITION", fontFamily = homeMono())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (mode == OrganizerMode.Replace) "From page ${at + 1}"
                        else if (at == 0) "At start" else "After page $at", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton({ position = at - 1 }, enabled = enabled && at > 0,
                            modifier = Modifier.semantics { contentDescription = "Previous position" }) { Text("−") }
                        Text(if (mode == OrganizerMode.Replace) "${at + 1}" else "$at", Modifier.padding(horizontal = 8.dp))
                        OutlinedButton({ position = at + 1 }, enabled = enabled && at < pageCount - if (mode == OrganizerMode.Replace) 1 else 0,
                            modifier = Modifier.semantics { contentDescription = "Next position" }) { Text("+") }
                    }
                }
                Row {
                    TextButton({ position = 0 }, enabled = enabled) { Text("At start") }
                    TextButton({ position = if (mode == OrganizerMode.Replace) (pageCount - donorCount.coerceAtLeast(1)).coerceAtLeast(0) else pageCount },
                        enabled = enabled) { Text("At end") }
                }
            }
            if (mode != OrganizerMode.Blank) {
                if (donorCount > 0) {
                    PdfFileCard(donorName.orEmpty(), "$donorCount pages",
                        preview(OrganizedPage(0, 1, 1)), enabled, change = pickDonor,
                        eyebrow = "INCOMING PDF", incoming = true, changeLabel = "Change file")
                    if (mode == OrganizerMode.Replace && next == null) Text("Choose an earlier position or a PDF with fewer pages.")
                } else OutlinedButton(pickDonor, Modifier.fillMaxWidth(), enabled = enabled) { Text("Choose incoming PDF") }
            }
            val proposed = next?.pages ?: state.pages
            RetroPanel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("SEQUENCE PREVIEW", fontFamily = homeMono())
                    Text("${proposed.size} pages total")
                }
                val start = (at - 2).coerceAtLeast(0)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(proposed.drop(start).take(10)) { page ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            PdfThumbnail(preview(page), modifier = Modifier.size(64.dp, 44.dp))
                            Text(when (page.source) { 0 -> "p. ${page.page}"; 1 -> "+p. ${page.page}"; else -> "Blank" },
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    Button(onClick = {
        if (next != null) {
            commit(next.copy(selected = emptySet()))
            apply()
        }
    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(if (move) 16.dp else 8.dp),
        colors = if (move) ButtonDefaults.buttonColors(containerColor = reorderLime, contentColor = reorderInk)
            else ButtonDefaults.buttonColors(),
        enabled = enabled && next != null) {
        Text(if (move) "Apply new order  →" else "Apply →", fontWeight = FontWeight.SemiBold)
    }
}

private const val REORDER_COLUMNS = 3
private const val REORDER_WINDOW = 6

@Composable
private fun ReorderPageGrid(
    state: OrganizerState,
    window: Int,
    changeWindow: (Int) -> Unit,
    enabled: Boolean,
    preview: (OrganizedPage) -> PdfFilePreview?,
    commit: (OrganizerState) -> Unit,
    showDraft: (OrganizerState?) -> Unit,
) {
    val rowHeight = 168.dp
    val spacing = 8.dp
    val density = LocalDensity.current
    val rowPx = with(density) { (rowHeight + spacing).toPx() }
    val spacingPx = with(density) { spacing.toPx() }
    val edgePx = with(density) { 44.dp.toPx() }
    val reduced = LocalReducedMotion.current
    val last = ((state.pages.size - 1).coerceAtLeast(0) / REORDER_WINDOW)
    val shownWindow = window.coerceIn(0, last)
    var width by remember { mutableIntStateOf(0) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var dragged by remember { mutableStateOf<OrganizedPage?>(null) }
    var draft by remember { mutableStateOf<OrganizerState?>(null) }
    var holdProgress by remember { mutableFloatStateOf(0f) }
    var positionPageId by remember { mutableStateOf<Int?>(null) }
    var positionInput by remember { mutableStateOf("") }
    val displayed = draft ?: state
    val columnWidth = ((width - 2 * spacingPx) / REORDER_COLUMNS).coerceAtLeast(1f)
    val columnStep = columnWidth + spacingPx
    val edge = when {
        dragged == null -> 0
        pointer.x <= edgePx && shownWindow > 0 -> -1
        pointer.x >= width - edgePx && shownWindow < last -> 1
        else -> 0
    }
    val latestState by rememberUpdatedState(state)
    val latestWindow by rememberUpdatedState(shownWindow)
    val latestCommit by rememberUpdatedState(commit)
    val latestDraft by rememberUpdatedState(showDraft)
    val latestChangeWindow by rememberUpdatedState(changeWindow)
    val latestColumnStep by rememberUpdatedState(columnStep)
    val latestWidth by rememberUpdatedState(width)
    val latestLastWindow by rememberUpdatedState(last)

    fun moveDraft(target: Int) {
        val current = draft ?: return
        val from = current.pages.indexOfFirst { it.id == dragged?.id }
        val next = current.move(from, target.coerceIn(current.pages.indices))
        if (next !== current) {
            draft = next
            latestDraft(next)
        }
    }

    LaunchedEffect(dragged?.id, edge, shownWindow) {
        holdProgress = 0f
        if (edge == 0) return@LaunchedEffect
        try {
            repeat(30) {
                delay(100)
                holdProgress = (it + 1) / 30f
            }
            if (dragged == null) return@LaunchedEffect
            val destination = (shownWindow + edge).coerceIn(0, last)
            if (destination == shownWindow) return@LaunchedEffect
            val row = (pointer.y / rowPx).toInt().coerceIn(0, 1)
            val col = if (edge > 0) 0 else REORDER_COLUMNS - 1
            moveDraft(destination * REORDER_WINDOW + row * REORDER_COLUMNS + col)
            latestChangeWindow(destination)
        } finally {
            holdProgress = 0f
        }
    }
    positionPageId?.let { id ->
        val from = state.pages.indexOfFirst { it.id == id }
        val to = positionInput.toIntOrNull()
        AlertDialog(onDismissRequest = { positionPageId = null }, title = { Text("Move page") }, text = {
            OutlinedTextField(positionInput, { positionInput = it.filter(Char::isDigit).take(4) },
                label = { Text("New position") }, supportingText = { Text("Enter 1–${state.pages.size}") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }, confirmButton = {
            Button({
                if (from >= 0 && to != null) {
                    commit(state.move(from, to - 1))
                    changeWindow((to - 1) / REORDER_WINDOW)
                }
                positionPageId = null
            }, enabled = from >= 0 && to != null && to in 1..state.pages.size) { Text("Move") }
        }, dismissButton = { TextButton({ positionPageId = null }) { Text("Cancel") } })
    }

    Box(Modifier.fillMaxWidth().height(rowHeight * minOf(2, ((state.pages.size + 2) / 3).coerceAtLeast(1)) +
        if (state.pages.size > 3) spacing else 0.dp)
        .onSizeChanged { width = it.width }
        .pointerInput(enabled, rowPx, edgePx) {
            if (!enabled) return@pointerInput
            fun clearDrag() {
                dragged = null
                draft = null
                latestDraft(null)
            }
            try {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val point = down.position
                    val column = (point.x / latestColumnStep).toInt().coerceIn(0, REORDER_COLUMNS - 1)
                    val row = (point.y / rowPx).toInt().coerceIn(0, 1)
                    val mouse = down.type == PointerType.Mouse
                    val cardY = point.y - row * rowPx
                    val overCard = point.x >= 0 && point.x - column * latestColumnStep < latestColumnStep - spacingPx
                        && cardY >= 0 && cardY < rowPx - spacingPx
                    val item = latestState.pages.getOrNull(latestWindow * REORDER_WINDOW + row * REORDER_COLUMNS + column)
                    if (!overCard || item == null) return@awaitEachGesture
                    if (mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                    if (!mouse && cardY > 44.dp.toPx()) return@awaitEachGesture
                    val dragSlop = if (mouse) 4.dp.toPx() else viewConfiguration.touchSlop
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            val result = draft
                            if (dragged != null) change.consume()
                            clearDrag()
                            if (result != null && result.pages != latestState.pages) latestCommit(result)
                            break
                        }
                        if (dragged == null) {
                            if (!mouse && change.isConsumed) break
                            if ((change.position - point).getDistance() < dragSlop) continue
                            dragged = item
                            draft = latestState
                            latestDraft(draft)
                        }
                        change.consume()
                        pointer = change.position
                        val holdPrevious = pointer.x <= edgePx && latestWindow > 0
                        val holdNext = pointer.x >= latestWidth - edgePx && latestWindow < latestLastWindow
                        if (!holdPrevious && !holdNext) {
                            val targetColumn = (pointer.x / latestColumnStep).toInt().coerceIn(0, REORDER_COLUMNS - 1)
                            val targetRow = (pointer.y / rowPx).toInt().coerceIn(0, 1)
                            moveDraft(latestWindow * REORDER_WINDOW + targetRow * REORDER_COLUMNS + targetColumn)
                        }
                    }
                    clearDrag()
                }
            } finally {
                clearDrag()
            }
        }) {
        AnimatedContent(shownWindow, transitionSpec = {
            if (reduced) EnterTransition.None togetherWith ExitTransition.None
            else {
                val direction = if (targetState > initialState) 1 else -1
                slideInHorizontally(tween(240)) { direction * it } togetherWith
                    slideOutHorizontally(tween(240)) { -direction * it }
            }
        }, label = "Page group") { group ->
            val first = group * REORDER_WINDOW
            val visible = displayed.pages.drop(first).take(REORDER_WINDOW)
            LazyVerticalGrid(GridCells.Fixed(REORDER_COLUMNS), Modifier.fillMaxSize(),
                userScrollEnabled = false, verticalArrangement = Arrangement.spacedBy(spacing),
                horizontalArrangement = Arrangement.spacedBy(spacing)) {
                itemsIndexed(visible, key = { _, page -> page.id }) { offset, page ->
                    val index = first + offset
                    val moving = dragged?.id == page.id
                    val controls = enabled && dragged == null
                    ReorderPageCard(page, preview(page), page.source != 0 || page.page != index + 1, moving,
                        Modifier.then(if (reduced) Modifier else Modifier.animateItem()).height(rowHeight),
                        controls && index > 0, controls && index < displayed.pages.lastIndex,
                        { commit(state.move(index, index - 1)) }, { commit(state.move(index, index + 1)) }, controls,
                        moveTo = { positionInput = "${index + 1}"; positionPageId = page.id })
                }
            }
        }
        if (dragged != null) {
            if (shownWindow > 0) ReorderEdgeGuide(edge < 0, Modifier.align(Alignment.CenterStart))
            if (shownWindow < last) ReorderEdgeGuide(edge > 0, Modifier.align(Alignment.CenterEnd))
        }
        dragged?.let { page ->
            val x = (pointer.x - columnWidth / 2).coerceIn(0f, (width - columnWidth).coerceAtLeast(0f))
            val y = (pointer.y - with(density) { 20.dp.toPx() }).coerceAtLeast(0f)
            ReorderPageCard(page, preview(page), true, false,
                Modifier.zIndex(1f).offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .width(with(density) { columnWidth.toDp() }).height(rowHeight).graphicsLayer {
                        rotationZ = if (reduced) 0f else -2f
                        scaleX = if (reduced) 1f else 1.04f
                        scaleY = scaleX
                    }, false, false, {}, {}, false, floating = true)
        }
    }
    if (last > 0) {
        Surface(color = reorderMist, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, reorderOutline)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    TextButton({ changeWindow(shownWindow - 1) }, enabled = enabled && dragged == null && shownWindow > 0) { Text("‹ Previous") }
                    Surface(color = reorderInk, contentColor = Color.White, shape = RoundedCornerShape(50)) {
                        Text("${shownWindow + 1} / ${last + 1}", fontFamily = homeMono(),
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                            style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton({ changeWindow(shownWindow + 1) }, enabled = enabled && dragged == null && shownWindow < last) { Text("Next ›") }
                }
                if (edge == 0) Text("Drag a page with your mouse, or drag from the top of the card on touch screens.",
                    Modifier.padding(start = 6.dp, bottom = 6.dp), style = MaterialTheme.typography.bodySmall)
                else {
                    Text(if (edge > 0) "Hold for next group" else "Hold for previous group",
                        Modifier.padding(start = 6.dp, bottom = 4.dp), style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { holdProgress }, color = reorderLime,
                        trackColor = reorderOutline, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp))
                }
            }
        }
    }

}

@Composable
private fun ReorderEdgeGuide(active: Boolean, modifier: Modifier) {
    Box(modifier.zIndex(2f).width(7.dp).height(108.dp)
        .background(if (active) reorderLime else reorderLime.copy(alpha = .40f), RoundedCornerShape(8.dp)))
}

@Composable
private fun ReorderPageCard(
    page: OrganizedPage,
    preview: PdfFilePreview?,
    moved: Boolean,
    placeholder: Boolean,
    modifier: Modifier,
    earlierEnabled: Boolean,
    laterEnabled: Boolean,
    earlier: () -> Unit,
    later: () -> Unit,
    canOpen: Boolean,
    floating: Boolean = false,
    moveTo: (() -> Unit)? = null,
) {
    Surface(modifier, shape = RoundedCornerShape(15.dp), contentColor = MaterialTheme.colorScheme.onSurface,
        color = if (placeholder) reorderMist else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (moved) 2.dp else 1.dp, if (moved) reorderLime else reorderOutline),
        shadowElevation = if (floating) 12.dp else 3.dp) {
        Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                MovePageButton(true, earlierEnabled, "Move ${page.label} earlier", earlier)
                Box(Modifier.then(if (moveTo != null) Modifier.clickable(enabled = canOpen, onClickLabel = "Move to position", onClick = moveTo)
                    else Modifier).background(if (moved) reorderLime else reorderMist, RoundedCornerShape(50))
                    .padding(horizontal = 7.dp, vertical = 4.dp)) {
                    Text(when (page.source) { 0 -> "${page.page}"; 1 -> "+${page.page}"; else -> "—" },
                        color = if (moved) reorderInk else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1)
                }
                MovePageButton(false, laterEnabled, "Move ${page.label} later", later)
            }
            if (placeholder) Box(Modifier.fillMaxSize())
            else Surface(onClick = { preview?.open?.invoke() }, enabled = canOpen && preview != null,
                modifier = Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = "Preview ${page.label}" },
                shape = RoundedCornerShape(9.dp), color = reorderMist) {
                PdfThumbnail(preview, modifier = Modifier.fillMaxSize(), animateReveal = false, backdrop = reorderMist)
            }
        }
    }
}

@Composable
internal fun OrganizerHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    val goBack = LocalContinueAtHome.current
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(goBack) {
            Icon(painterResource(Res.drawable.organizer_back), "Back", Modifier.size(24.02.dp, 24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text("Offline Engine", style = MaterialTheme.typography.bodySmall)
        }
        actions()
        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(8.dp)) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(Res.drawable.organizer_shield), "On-device processing", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@Composable
private fun MovePageButton(earlier: Boolean, enabled: Boolean, label: String, action: () -> Unit) {
    IconButton(action, modifier = Modifier.size(32.dp).semantics { contentDescription = label }, enabled = enabled) {
        Icon(painterResource(if (earlier) Res.drawable.organizer_earlier else Res.drawable.organizer_later),
            null, Modifier.size(14.dp).graphicsLayer { alpha = if (enabled) 1f else .32f })
    }
}

@Composable
private fun AdvancedPageOrganizer(
    state: OrganizerState,
    donorName: String?,
    donorCount: Int,
    enabled: Boolean,
    update: (OrganizerState) -> Unit,
    pickDonor: () -> Unit,
    preview: (OrganizedPage) -> PdfFilePreview?,
) {
    var window by remember { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    var after by remember { mutableStateOf(true) }
    var donorRange by remember(donorName, donorCount) { mutableStateOf("") }
    var flipBacks by remember { mutableStateOf(false) }
    val donorPages = if (donorRange.isBlank()) (1..donorCount).toList() else {
        val checked = ValidateSplitSelection(30)(donorCount, SplitSelection.Extract(donorRange))
        (checked as? SplitValidation.Valid)?.outputs?.flatMap { (it.first..it.last).toList() }.orEmpty()
    }
    val windowSize = 8
    val lastWindow = (state.pages.size - 1) / windowSize
    val current = window.coerceIn(0, lastWindow)
    val start = current * windowSize
    Text("${state.pages.size} pages · ${state.selected.size} selected")
    Text("Select pages to edit them together. Drag or use the move buttons to change their order.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton({ update(state.reverse()) }, enabled = enabled && state.pages.size > 1) { Text("Reverse order") }
        TextButton({ update(state.duplicate()) }, enabled = enabled && state.selected.isNotEmpty() &&
            state.pages.size + state.selected.size <= ORGANIZER_LIMIT) { Text("Duplicate selected") }
        TextButton({ confirmDelete = true }, enabled = enabled && state.selected.isNotEmpty() &&
            state.selected.size < state.pages.size) { Text("Delete selected") }
        TextButton({ update(state.copy(selected = emptySet())) }, enabled = enabled && state.selected.isNotEmpty()) { Text("Clear selection") }
    }
    if (state.selected.size == state.pages.size) Text("Keep at least one page.")
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${state.selected.size} selected pages?") },
        text = { Text("The original PDF stays intact.") },
        confirmButton = { TextButton({ confirmDelete = false; update(state.delete()) }) { Text("Delete pages") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 540.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.pages.drop(start).take(windowSize).chunked(columns).forEachIndexed { row, entries ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    entries.forEachIndexed { column, page ->
                        val index = start + row * columns + column
                        key(page.id) {
                            var height by remember { mutableIntStateOf(1) }
                            Column(Modifier.weight(1f).onSizeChanged { height = it.height.coerceAtLeast(1) }) {
                                PdfFileCard("Page ${index + 1}", page.label, preview(page), enabled)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FilterChip(page.id in state.selected, { update(state.toggle(page.id)) }, enabled = enabled, label = { Text("Select page ${index + 1}") })
                                    TextButton({ update(state.move(index, index - 1)) }, enabled = enabled && index > 0) { Text("Move up") }
                                    TextButton({ update(state.move(index, index + 1)) }, enabled = enabled && index < state.pages.lastIndex) { Text("Move down") }
                                    Text("↕ Drag", Modifier.pointerInput(enabled, index, height, state.pages, columns) {
                                        if (!enabled) return@pointerInput
                                        var distance = 0f
                                        detectVerticalDragGestures(
                                            onDragStart = { distance = 0f },
                                            onDragEnd = {
                                                val target = (index + (distance / height).roundToInt() * columns)
                                                    .coerceIn(start, minOf(start + windowSize - 1, state.pages.lastIndex))
                                                update(state.move(index, target))
                                            },
                                        ) { change, amount ->
                                            change.consume()
                                            distance += amount
                                        }
                                    }.padding(12.dp))
                                }
                            }
                        }
                    }
                    repeat(columns - entries.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    if (lastWindow > 0) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton({ window = current - 1 }, enabled = enabled && current > 0) { Text("Previous pages") }
        TextButton({ window = current + 1 }, enabled = enabled && current < lastWindow) { Text("Next pages") }
    }
    HorizontalDivider()
    Text("Insert pages", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!after, { after = false }, enabled = enabled, label = { Text("Before selection") })
        FilterChip(after, { after = true }, enabled = enabled, label = { Text("After selection") })
        TextButton({ update(state.insert(listOf(2 to 0), after)) }, enabled = enabled && state.pages.size < ORGANIZER_LIMIT) { Text("Blank A4") }
        TextButton({ update(state.insert(listOf(3 to 0), after)) }, enabled = enabled && state.pages.size < ORGANIZER_LIMIT) { Text("Blank Letter") }
    }
    OutlinedButton(pickDonor, enabled = enabled) { Text(if (donorCount == 0) "Choose second PDF" else "Change second PDF") }
    if (donorCount > 0) {
        PdfFileCard(donorName.orEmpty(), "$donorCount pages", preview(OrganizedPage(0, 1, 1)), enabled)
        if (state.pages.any { it.source == 1 }) Text("Changing the second PDF removes its pages from this layout.")
        OutlinedTextField(donorRange, { donorRange = it }, enabled = enabled, singleLine = true,
            label = { Text("Pages from second PDF") },
            supportingText = { Text("Leave blank for all pages, or enter ranges such as 2–4.") },
            isError = donorRange.isNotBlank() && donorPages.isEmpty())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ update(state.insert(donorPages.map { 1 to it }, after)) },
                enabled = enabled && donorPages.isNotEmpty() && state.pages.size + donorPages.size <= ORGANIZER_LIMIT) { Text("Insert from PDF") }
            TextButton({ update(state.replace(donorPages)) }, enabled = enabled && donorPages.isNotEmpty() &&
                donorPages.size == state.selected.size) { Text("Replace selected") }
            FilterChip(flipBacks, { flipBacks = !flipBacks }, enabled = enabled, label = { Text("Reverse back pages") })
            TextButton({ update(state.interleave(if (flipBacks) donorPages.reversed() else donorPages)) },
                enabled = enabled && donorPages.isNotEmpty() &&
                    state.pages.any { it.source != 1 } && state.pages.count { it.source != 1 } + donorPages.size <= ORGANIZER_LIMIT) { Text("Interleave PDFs") }
        }
        Text("Interleave alternates the current front pages with the second PDF, then adds any leftover pages.")
    }
}

@Composable
internal fun PageSelectionThumbnails(
    count: Int,
    selection: String,
    enabled: Boolean,
    change: (String) -> Unit,
    preview: (OrganizedPage) -> PdfFilePreview?,
) {
    var expanded by remember { mutableStateOf(false) }
    var start by remember { mutableIntStateOf(1) }
    TextButton({ expanded = !expanded }, enabled = enabled) {
        Text(if (expanded) "Hide page thumbnails" else "Select from thumbnails")
    }
    if (!expanded) return
    val validated = remember(selection, count) { ValidateSplitSelection(30)(count, SplitSelection.Extract(selection)) }
    val selected = (validated as? SplitValidation.Valid)?.outputs
        ?.flatMap { (it.first..it.last).toList() }.orEmpty()
    for (page in start..minOf(start + 7, count)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            FilterChip(page in selected, {
                val pages = if (page in selected) selected - page else selected + page
                change(pages.joinToString(", "))
            }, enabled = enabled, label = { Text("Select $page") })
            Box(Modifier.weight(1f)) {
                PdfFileCard("Page $page", "", preview(OrganizedPage(page, 0, page)), enabled)
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton({ start -= 8 }, enabled = enabled && start > 1) { Text("Previous thumbnails") }
        TextButton({ start += 8 }, enabled = enabled && start + 8 <= count) { Text("Next thumbnails") }
    }
}
