package org.example.project.pdf

import androidx.compose.foundation.gestures.detectVerticalDragGestures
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

@Composable
internal fun PageOrganizer(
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
