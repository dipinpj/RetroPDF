package org.example.project.pdf

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ContentControls(options: StampOptions, count: Int, enabled: Boolean, imageName: String?, pickImage: () -> Unit,
                             inventory: ContentInventory?, inspect: () -> Unit, preview: (OrganizedPage) -> PdfFilePreview?,
                             update: (StampOptions) -> Unit) {
    var kind by remember { mutableStateOf(ContentKind.AddText) }
    var expanded by remember { mutableStateOf(false) }
    var pageText by remember { mutableStateOf("1") }
    var text by remember { mutableStateOf("") }
    var size by remember { mutableStateOf("14") }
    var color by remember { mutableIntStateOf(2) }
    var item by remember { mutableIntStateOf(-1) }
    var move by remember { mutableStateOf("up") }
    var moveX by remember { mutableStateOf("0") }
    var moveY by remember { mutableStateOf("0") }
    var replaceImage by remember { mutableStateOf(false) }
    var blockColor by remember { mutableStateOf("keep") }
    var layer by remember { mutableStateOf("on") }
    var editing by remember { mutableIntStateOf(-1) }
    var metadata by remember(inventory) { mutableStateOf(List(5) { inventory?.metadata?.getOrNull(it).orEmpty() }) }
    var coords by remember { mutableStateOf(listOf("15", "15", "80", "30")) }
    var showCoordinates by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf(emptyList<StampPoint>()) }
    val page = pageText.toIntOrNull()
    val placing = kind in listOf(ContentKind.AddText, ContentKind.AddImage, ContentKind.AddLink)
    val choices = when (kind) {
        ContentKind.EditLink -> inventory?.links.orEmpty()
        ContentKind.RenameBookmark, ContentKind.MoveBookmark -> inventory?.bookmarks.orEmpty()
        ContentKind.Layer -> inventory?.layers.orEmpty()
        ContentKind.ExistingContent -> inventory?.blocks.orEmpty()
        else -> emptyList()
    }
    val selected = choices.getOrNull(item)
    OutlinedButton({ expanded = !expanded }, enabled = enabled) { Text(kind.label + if (expanded) " ▴" else " ▾") }
    if (expanded) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ContentKind.entries.forEach { candidate ->
            FilterChip(candidate == kind, {
                kind = candidate; expanded = false; item = -1; editing = -1; text = ""
            }, enabled = enabled, label = { Text(candidate.label) })
        }
    }
    if (kind == ContentKind.ExistingContent) {
        Text("Only isolated, uncompressed text and image blocks are listed. This protects shared resources and complex drawing operations.")
        if (selected != null) {
            ContentField(moveX, "Move X (PDF points)", enabled, 12) { moveX = it }
            ContentField(moveY, "Move Y (PDF points)", enabled, 12) { moveY = it }
            if (selected.value == "image") {
                FilterChip(replaceImage, { replaceImage = !replaceImage }, enabled = enabled, label = { Text("Replace image") })
                if (replaceImage) {
                    OutlinedButton(pickImage, enabled = enabled && options.edits.none(ContentEdit::usesImage)) {
                        Text(if (imageName == null) "Choose PNG or JPEG" else "Change selected image")
                    }
                    imageName?.let { Text(it) }
                }
            }
            if (selected.value == "text") {
                ContentField(text, "Replacement text (optional)", enabled, 120) { text = it }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("keep" to "Keep color", "black" to "Black", "blue" to "Blue").forEach { (value, label) ->
                        FilterChip(blockColor == value, { blockColor = value }, enabled = enabled, label = { Text(label) })
                    }
                }
            }
        }
    }
    if (kind in listOf(ContentKind.EditLink, ContentKind.RenameBookmark, ContentKind.MoveBookmark, ContentKind.Layer, ContentKind.Metadata, ContentKind.ExistingContent)) {
        if (inventory == null) OutlinedButton(inspect, enabled = enabled) { Text("Inspect document structure") }
        else if (kind != ContentKind.Metadata) {
            if (choices.isEmpty()) Text("No supported entries were found.")
            else ContentItemPicker(choices, item, enabled) { index ->
                item = index
                text = if (kind == ContentKind.RenameBookmark) choices[index].label else choices[index].value
                if (kind == ContentKind.ExistingContent) { text = ""; blockColor = "keep"; replaceImage = false }
                if (kind == ContentKind.Layer) layer = if (choices[index].value == "off") "off" else "on"
            }
        }
    }
    if (placing) {
        ContentField(pageText, "Page (1–$count)", enabled, 5) { pageText = it }
    }
    when (kind) {
        ContentKind.AddText -> {
            ContentField(text, "Text", enabled, 120) { text = it }
            ContentField(size, "Text size (pt)", enabled, 3) { size = it }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Gold", "Red", "Blue", "Green").forEachIndexed { index, label ->
                    FilterChip(color == index, { color = index }, enabled = enabled, label = { Text(label) })
                }
            }
        }
        ContentKind.AddImage -> {
            OutlinedButton(pickImage, enabled = enabled && options.edits.none(ContentEdit::usesImage)) {
                Text(if (imageName == null) "Choose PNG or JPEG" else "Replace image")
            }
            imageName?.let { Text(it) }
            Text("Image placement preserves the original aspect ratio. Remove queued image edits to choose a different image.")
        }
        ContentKind.AddLink, ContentKind.EditLink ->
            ContentField(text, "Destination (URL, #page, or @name)", enabled, 2048) { text = it }
        ContentKind.RenameBookmark -> ContentField(text, "Bookmark title", enabled, 160) { text = it }
        ContentKind.MoveBookmark -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("up", "down").forEach { value ->
                    FilterChip(move == value, { move = value }, enabled = enabled, label = { Text("Move $value") })
                }
            }
            Text("Moves one position within the same parent. The destination and nested entries stay with the bookmark.")
        }
        ContentKind.Metadata -> if (inventory != null) {
            listOf("Title", "Author", "Subject", "Keywords", "Document language (e.g. en-IN)").forEachIndexed { index, label ->
                ContentField(metadata[index], label, enabled, if (index == 4) 63 else 500) { value ->
                    metadata = metadata.toMutableList().apply { this[index] = value }
                }
            }
            if (!publishingLanguageAllowed(metadata[4])) Text("Use a language tag such as en-IN, ml, or zh-Hant.")
            Text("Publishing review still requires checking tags, reading order, alternative text, fonts and color profiles.")
            Text("Blank fields are cleared. Info and supported XMP packets are updated together.")
            if (inventory.xmp) Text("This PDF has XMP. Packets from other producers may require removal through Optimize & inspect before these fields can be edited.")
        }
        ContentKind.Layer -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("on", "off").forEach { value ->
                    FilterChip(layer == value, { layer = value }, enabled = enabled, label = { Text(if (value == "on") "Show" else "Hide") })
                }
            }
            Text("Changes default visibility. Hidden content stays in the file and can be shown again.")
        }
        else -> Unit
    }
    if (placing && page in 1..count) {
        val index = checkNotNull(page)
        MarkCanvas(preview(OrganizedPage(index, 0, index)), options.edits.filter { it.page == index && it.points.size == 2 }
            .map { StampMark(StampAction.Square, index, it.points, it.color) }, StampAction.Square, color, live,
            { live = it }, enabled) { area ->
            coords = area.flatMap { listOf((it.x * 100).toString(), (it.y * 100).toString()) }
        }
        Text("Drag on the page or enter coordinates, then queue the edit.")
        TextButton({ showCoordinates = !showCoordinates }, enabled = enabled) {
            Text(if (showCoordinates) "Hide coordinates" else "Enter coordinates")
        }
        if (showCoordinates) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Start X (%)", "Start Y (%)", "End X (%)", "End Y (%)").forEachIndexed { indexOfCoordinate, label ->
                ContentField(coords[indexOfCoordinate], label, enabled, 16, Modifier.width(130.dp)) { value ->
                    coords = coords.toMutableList().apply { this[indexOfCoordinate] = value }
                }
            }
        }
    }
    val values = coords.map { it.toFloatOrNull() }
    val points = if (values.all { it != null && it in 0f..100f }) values.chunked(2).map { StampPoint(it[0]!! / 100, it[1]!! / 100) }
        else emptyList()
    val pending = when (kind) {
        ContentKind.AddText -> ContentEdit(ContentOperation.Text, page ?: 0, points = points, values = listOf(text), size = size.toIntOrNull() ?: 0, color = color)
        ContentKind.AddImage -> ContentEdit(ContentOperation.Image, page ?: 0, points = points)
        ContentKind.AddLink -> ContentEdit(ContentOperation.Link, page ?: 0, points = points, values = listOf(text.trim()))
        ContentKind.EditLink -> selected?.let { ContentEdit(ContentOperation.LinkEdit, it.page, it.id, values = listOf(text.trim())) }
        ContentKind.RenameBookmark -> selected?.let { ContentEdit(ContentOperation.BookmarkRename, id = it.id, values = listOf(text)) }
        ContentKind.MoveBookmark -> selected?.let { ContentEdit(ContentOperation.BookmarkMove, id = it.id, values = listOf(move)) }
        ContentKind.Metadata -> inventory?.let { ContentEdit(ContentOperation.Metadata, values = metadata) }
        ContentKind.Layer -> selected?.let { ContentEdit(ContentOperation.Layer, id = it.id, values = listOf(layer)) }
        ContentKind.ExistingContent -> selected?.let {
            ContentEdit(ContentOperation.SimpleBlock, it.page, it.id,
                values = listOf(moveX, moveY, if (it.value == "text") text else "", if (it.value == "text") blockColor else "keep",
                    if (it.value == "image" && replaceImage) "replace" else "keep"))
        }
    }
    if (pending != null) OutlinedButton({
        val draft = options.edits.toMutableList()
        if (editing in draft.indices) draft[editing] = pending else draft += pending
        update(options.copy(edits = draft))
        editing = -1
    }, enabled = enabled && (editing in options.edits.indices || options.edits.size < 100) &&
        contentIssue(listOf(pending), count, options.hasImage) == null) {
        Text(if (editing >= 0) "Update queued edit" else "Queue edit")
    }
    if (options.edits.isNotEmpty()) {
        Text("${options.edits.size} queued edits")
        TextButton({ editing = -1; update(options.copy(edits = options.edits.dropLast(1))) }, enabled = enabled) { Text("Undo last edit") }
        options.edits.takeLast(10).forEachIndexed { offset, edit ->
            val actual = options.edits.size - minOf(10, options.edits.size) + offset
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val label = when (edit.operation) {
                    ContentOperation.Text -> "Page ${edit.page} · Text"
                    ContentOperation.Image -> "Page ${edit.page} · Image"
                    ContentOperation.Link, ContentOperation.LinkEdit -> "Page ${edit.page} · Link"
                    ContentOperation.BookmarkRename, ContentOperation.BookmarkMove -> "Bookmark"
                    ContentOperation.Metadata -> "Metadata"
                    ContentOperation.Layer -> "Layer visibility"
                    ContentOperation.SimpleBlock -> "Page ${edit.page} · Existing block"
                }
                Text(label)
                if (edit.operation in listOf(ContentOperation.Text, ContentOperation.Image, ContentOperation.Link)) TextButton({
                    kind = when (edit.operation) {
                        ContentOperation.Text -> ContentKind.AddText
                        ContentOperation.Image -> ContentKind.AddImage
                        else -> ContentKind.AddLink
                    }
                    editing = actual; pageText = edit.page.toString()
                    text = edit.values.firstOrNull().orEmpty(); size = edit.size.toString(); color = edit.color
                    coords = edit.points.flatMap { listOf((it.x * 100).toString(), (it.y * 100).toString()) }
                }, enabled = enabled) { Text("Edit placement") }
                TextButton({
                    editing = -1; update(options.copy(edits = options.edits.filterIndexed { index, _ -> index != actual }))
                }, enabled = enabled) { Text("Remove edit") }
            }
        }
    }
    Text("Edits are staged in a new copy. Rewriting can invalidate digital signatures.")
}

@Composable
private fun ContentItemPicker(choices: List<ContentItem>, selected: Int, enabled: Boolean, select: (Int) -> Unit) {
    var page by remember(choices) { mutableIntStateOf(0) }
    choices.drop(page * 8).take(8).forEachIndexed { offset, item ->
        val index = page * 8 + offset
        FilterChip(selected == index, { select(index) }, enabled = enabled, label = {
            Text("${"  ".repeat(item.depth.coerceAtMost(12))}${item.label}")
        })
    }
    if (choices.size > 8) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton({ page-- }, enabled = enabled && page > 0) { Text("Previous entries") }
        TextButton({ page++ }, enabled = enabled && (page + 1) * 8 < choices.size) { Text("Next entries") }
    }
}

@Composable
private fun ContentField(value: String, label: String, enabled: Boolean, cap: Int,
                         modifier: Modifier = Modifier.fillMaxWidth(), change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.take(cap)) }, modifier, enabled = enabled, singleLine = true, label = { Text(label) })
}
