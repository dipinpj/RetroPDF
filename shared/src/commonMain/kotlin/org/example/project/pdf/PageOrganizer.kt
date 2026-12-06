package org.example.project.pdf

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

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
    @Suppress("UNUSED_PARAMETER") apply: () -> Unit,
    source: @Composable (Boolean) -> Unit,
) {
    var undo by remember(originalCount, donorName, donorCount) { mutableStateOf<List<OrganizerState>>(emptyList()) }
    var redo by remember(originalCount, donorName, donorCount) { mutableStateOf<List<OrganizerState>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf(false) }
    fun commit(next: OrganizerState) {
        if (next.pages != state.pages) {
            undo = (undo + state).takeLast(40)
            redo = emptyList()
        }
        update(next)
    }
    val haptics = LocalHapticFeedback.current

    OrganizerHeader("Organize pages") {
        RoundIconButton(ToolkitIcons.RotateLeft, "Undo", {
            if (enabled && undo.isNotEmpty()) {
                redo = redo + state
                update(undo.last())
                undo = undo.dropLast(1)
            }
        }, Modifier.graphicsLayer { alpha = if (undo.isEmpty()) 0.4f else 1f })
        RoundIconButton(ToolkitIcons.Rotate, "Redo", {
            if (enabled && redo.isNotEmpty()) {
                undo = undo + state
                update(redo.last())
                redo = redo.dropLast(1)
            }
        }, Modifier.graphicsLayer { alpha = if (redo.isEmpty()) 0.4f else 1f })
    }
    source(false)

    // Selection toolbar slides in only while pages are selected.
    val selectedCount = state.selected.size
    AnimatedContent(selectedCount > 0, label = "organizer-toolbar") { selecting ->
        if (selecting) {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("${state.selected.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton({ commit(state.duplicate()) },
                        enabled = enabled && state.pages.size + state.selected.size <= ORGANIZER_LIMIT) { Text("Duplicate") }
                    TextButton({ commit(state.reverse()) }, enabled = enabled && state.selected.size > 1) { Text("Reverse") }
                    TextButton({ confirmDelete = true }, enabled = enabled && state.selected.size < state.pages.size) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                    IconButton({ update(state.copy(selected = emptySet())) }) {
                        Icon(ToolkitIcons.Close, "Clear selection", Modifier.size(20.dp))
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${state.pages.size} pages", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Hint("Hold to drag · tap to select")
            }
        }
    }

    ReorderGrid(state.pages, state.selected, enabled, preview,
        toggle = { id ->
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            update(state.toggle(id))
        },
        commitOrder = { pages -> commit(state.copy(pages = pages)) })

    AddPagesPanel(state, donorName, donorCount, enabled, pickDonor, preview, ::commit)

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${state.selected.size} ${if (state.selected.size == 1) "page" else "pages"}?") },
        text = { Text("Your original PDF isn't changed. You can undo this.") },
        confirmButton = { TextButton({ confirmDelete = false; commit(state.delete()) }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}

/**
 * Thumbnail grid with long-press drag. While dragging, the order lives in a local draft so
 * the whole gesture becomes a single undo step; other pages glide into place.
 */
@Composable
private fun ReorderGrid(
    pages: List<OrganizedPage>,
    selected: Set<Int>,
    enabled: Boolean,
    preview: (OrganizedPage) -> PdfFilePreview?,
    toggle: (Int) -> Unit,
    commitOrder: (List<OrganizedPage>) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    var draft by remember { mutableStateOf<List<OrganizedPage>?>(null) }
    var draggingId by remember { mutableStateOf<Int?>(null) }
    var startOffset by remember { mutableStateOf(IntOffset.Zero) }
    var delta by remember { mutableStateOf(Offset.Zero) }
    val shown = draft ?: pages
    val currentShown by rememberUpdatedState(shown)
    val currentPages by rememberUpdatedState(pages)
    val reduced = LocalReducedMotion.current

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / 104.dp).toInt().coerceIn(3, 6)
        val cell = (maxWidth - 10.dp * (columns - 1)) / columns
        val rows = (shown.size + columns - 1) / columns
        val height = ((cell / 0.75f + 26.dp) * rows + 10.dp * (rows - 1)).coerceIn(160.dp, 620.dp)
        val edge = with(LocalDensity.current) { 64.dp.toPx() }

        fun finish() {
            val result = draft
            draggingId = null
            delta = Offset.Zero
            draft = null
            if (result != null && result != currentPages) commitOrder(result)
        }

        LazyVerticalGrid(
            GridCells.Fixed(columns),
            Modifier.fillMaxWidth().height(height).pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectDragGesturesAfterLongPress(
                    onDragStart = { position ->
                        val hit = gridState.layoutInfo.visibleItemsInfo.firstOrNull {
                            IntRect(it.offset, it.size).contains(position.round())
                        } ?: return@detectDragGesturesAfterLongPress
                        val id = hit.key as? Int ?: return@detectDragGesturesAfterLongPress
                        draft = currentPages
                        draggingId = id
                        startOffset = hit.offset
                        delta = Offset.Zero
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDragEnd = { finish() },
                    onDragCancel = { finish() },
                    onDrag = { change, amount ->
                        val id = draggingId ?: return@detectDragGesturesAfterLongPress
                        change.consume()
                        delta += amount
                        val info = gridState.layoutInfo.visibleItemsInfo
                        val self = info.firstOrNull { it.key == id } ?: return@detectDragGesturesAfterLongPress
                        val center = Offset(startOffset.x + delta.x + self.size.width / 2f, startOffset.y + delta.y + self.size.height / 2f)
                        val target = info.firstOrNull {
                            it.key != id && IntRect(it.offset, it.size).contains(center.round())
                        }
                        if (target != null) {
                            val list = currentShown
                            val from = list.indexOfFirst { it.id == id }
                            val to = list.indexOfFirst { it.id == target.key }
                            if (from >= 0 && to >= 0) {
                                draft = list.toMutableList().apply { add(to, removeAt(from)) }
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            }
                        }
                        val y = change.position.y
                        if (y < edge) scope.launch { gridState.scrollBy(-28f) }
                        else if (y > size.height - edge) scope.launch { gridState.scrollBy(28f) }
                    },
                )
            },
            state = gridState,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(shown, key = { _, page -> page.id }) { index, page ->
                val dragging = page.id == draggingId
                val lift by animateFloatAsState(if (dragging) 1f else 0f, Motion.emphasized(), label = "lift")
                Box(
                    (if (dragging || reduced) Modifier else Modifier.animateItem())
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer {
                            if (dragging) {
                                val now = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == page.id }?.offset
                                    ?: startOffset
                                translationX = startOffset.x + delta.x - now.x
                                translationY = startOffset.y + delta.y - now.y
                            }
                            val scale = 1f + 0.06f * lift
                            scaleX = scale
                            scaleY = scale
                            shadowElevation = 18.dp.toPx() * lift
                            shape = RoundedCornerShape(12.dp)
                            clip = false
                        },
                ) {
                    OrganizerCell(index + 1, page, page.id in selected, enabled, preview(page)) { toggle(page.id) }
                }
            }
        }
    }
}

@Composable
private fun OrganizerCell(
    position: Int,
    page: OrganizedPage,
    isSelected: Boolean,
    enabled: Boolean,
    preview: PdfFilePreview?,
    toggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val edge by animateColorAsState(if (isSelected) colors.secondary else colors.outlineVariant, label = "edge")
    val shrink by animateFloatAsState(if (isSelected) 0.9f else 1f, Motion.emphasized(), label = "shrink")
    Column(
        Modifier.semantics { contentDescription = "Position $position, ${page.label}" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(12.dp))
                .background(if (page.source == 1) colors.tertiaryContainer else colors.surfaceContainer)
                .border(if (isSelected) 2.dp else 1.dp, edge, RoundedCornerShape(12.dp))
                .clickable(enabled = enabled, onClick = toggle),
            contentAlignment = Alignment.Center,
        ) {
            if (page.source >= 2) {
                Text(if (page.source == 2) "A4" else "Letter", style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant)
            } else {
                PdfThumbnail(preview, modifier = Modifier.fillMaxSize().padding(6.dp)
                    .graphicsLayer { scaleX = shrink; scaleY = shrink })
            }
            if (isSelected) {
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(colors.secondary),
                    contentAlignment = Alignment.Center) {
                    Icon(ToolkitIcons.Check, null, Modifier.size(14.dp), tint = colors.onSecondary)
                }
            }
        }
        Text(
            if (page.source == 1) "+${page.page}" else "$position",
            style = MaterialTheme.typography.labelMedium, fontFamily = homeMono(), color = colors.onSurfaceVariant,
        )
    }
}

/** Blank pages and pages from a second PDF, folded away until needed. */
@Composable
private fun AddPagesPanel(
    state: OrganizerState,
    donorName: String?,
    donorCount: Int,
    enabled: Boolean,
    pickDonor: () -> Unit,
    preview: (OrganizedPage) -> PdfFilePreview?,
    commit: (OrganizerState) -> Unit,
) {
    var donorRange by remember(donorName, donorCount) { mutableStateOf("") }
    var flipBacks by remember { mutableStateOf(false) }
    val donorPages = remember(donorRange, donorCount) {
        if (donorCount == 0) emptyList() else expressionPages(donorCount, donorRange)?.let {
            if (donorRange.isBlank()) (1..donorCount).toList() else it
        }.orEmpty()
    }
    val after = true
    RetroPanel {
        Disclosure(if (state.selected.isEmpty()) "Add pages" else "Add pages after the selection") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ commit(state.insert(listOf(2 to 0), after)) },
                    enabled = enabled && state.pages.size < ORGANIZER_LIMIT) { Text("Blank A4") }
                FilledTonalButton({ commit(state.insert(listOf(3 to 0), after)) },
                    enabled = enabled && state.pages.size < ORGANIZER_LIMIT) { Text("Blank Letter") }
            }
            if (donorCount == 0) {
                OutlinedButton(pickDonor, Modifier.fillMaxWidth(), enabled = enabled) {
                    Icon(ToolkitIcons.Plus, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Pages from another PDF")
                }
            } else {
                PdfFileCard(donorName.orEmpty(), "$donorCount pages", preview(OrganizedPage(0, 1, 1)), enabled,
                    change = pickDonor)
                OutlinedTextField(donorRange, { donorRange = it }, Modifier.fillMaxWidth(), enabled = enabled,
                    singleLine = true, shape = MaterialTheme.shapes.medium,
                    label = { Text("Pages to use (blank for all)") }, placeholder = { Text("2-4") },
                    isError = donorRange.isNotBlank() && donorPages.isEmpty())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ commit(state.insert(donorPages.map { 1 to it }, after)) },
                        enabled = enabled && donorPages.isNotEmpty() && state.pages.size + donorPages.size <= ORGANIZER_LIMIT) {
                        Text("Insert")
                    }
                    OutlinedButton({ commit(state.replace(donorPages)) },
                        enabled = enabled && donorPages.isNotEmpty() && donorPages.size == state.selected.size) {
                        Text("Replace selected")
                    }
                }
                SwitchRow("Reverse back pages", flipBacks, enabled) { flipBacks = it }
                OutlinedButton({ commit(state.interleave(if (flipBacks) donorPages.reversed() else donorPages)) },
                    Modifier.fillMaxWidth(),
                    enabled = enabled && donorPages.isNotEmpty() && state.pages.any { it.source != 1 } &&
                        state.pages.count { it.source != 1 } + donorPages.size <= ORGANIZER_LIMIT) {
                    Text("Interleave with this PDF")
                }
            }
        }
    }
}

@Composable
internal fun OrganizerHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RoundIconButton(ToolkitIcons.Back, "Back", LocalToolBack.current ?: LocalContinueAtHome.current)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        actions()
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
    Disclosure("Choose on thumbnails") {
        val chosen = expressionPages(count, selection)?.toSet().orEmpty()
        PageGrid(count, chosen, { change(pagesToExpression(it)) }, enabled, preview)
    }
}
