package org.example.project.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.time.Clock

@Composable
internal fun StampControls(
    options: StampOptions, count: Int, enabled: Boolean, validation: SplitValidation,
    imageName: String?, pickImage: () -> Unit, inventory: ContentInventory?, inspect: () -> Unit, preview: (OrganizedPage) -> PdfFilePreview?,
    update: (StampOptions) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val action = options.action
    if (action == StampAction.Content) {
        TextButton({ update(options.copy(action = StampAction.Number)) }, enabled = enabled) { Text("Back to stamps") }
        ContentControls(options, count, enabled, imageName, pickImage, inventory, inspect, preview, update)
        return
    }
    TextButton({ expanded = false; update(options.copy(action = StampAction.Content)) }, enabled = enabled) {
        Text("Open content editor")
    }
    OutlinedButton({ expanded = !expanded }, enabled = enabled) {
        Text(action.label + if (expanded) " ▴" else " ▾")
    }
    if (expanded) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StampAction.entries.filter { it != StampAction.Content }.forEach { item ->
            FilterChip(item == action, {
                expanded = false
                if (item != action) update(options.copy(action = item, text = "", position = when (item) {
                    StampAction.Image, StampAction.Label -> WatermarkPosition.Center
                    else -> WatermarkPosition.Bottom
                }))
            }, enabled = enabled, label = { Text(item.label) })
        }
    }
    if (action.editable) {
        MarkControls(options, count, enabled, preview, update)
    } else {
        when (action) {
            StampAction.Image -> {
                OutlinedButton(pickImage, enabled = enabled) { Text(if (imageName == null) "Choose PNG or JPEG" else "Replace image") }
                imageName?.let { Text(it) }
                StampField(options.scale, "Width of page (%)", enabled, 3) { update(options.copy(scale = it)) }
            }
            StampAction.Number, StampAction.Bates -> {
                StampField(options.start, "Start at", enabled, 9) { update(options.copy(start = it)) }
                if (action == StampAction.Number) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("1", "Page 1", "1 / 10").forEachIndexed { index, label ->
                            FilterChip(options.format == index, { update(options.copy(format = index)) },
                                enabled = enabled, label = { Text(label) })
                        }
                    }
                } else {
                    StampField(options.text, "Prefix (optional)", enabled, 24) { update(options.copy(text = it)) }
                    StampField(options.padding, "Digits", enabled, 1) { update(options.copy(padding = it)) }
                    Text("For a batch, order your files in Merge PDF, then choose Use in another tool. Bates numbering runs continuously through the joined PDF.")
                }
            }
            StampAction.Header -> {
                StampField(options.text, "Header text", enabled, 360, multiline = true) { update(options.copy(text = it)) }
                StampField(options.footer, "Footer text", enabled, 360, multiline = true) { update(options.copy(footer = it)) }
                Text("Use line breaks for up to six lines total.")
            }
            StampAction.Label -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("DRAFT", "APPROVED", "CONFIDENTIAL").forEach { label ->
                        AssistChip({ update(options.copy(text = label)) }, enabled = enabled, label = { Text(label) })
                    }
                    AssistChip({ update(options.copy(text = Clock.System.now().toString().take(10))) },
                        enabled = enabled, label = { Text("Today (UTC)") })
                }
                StampField(options.text, "Exact stamp text", enabled, 360, multiline = true) { update(options.copy(text = it)) }
            }
            StampAction.Barcode -> {
                StampField(options.text, "Code 39 value", enabled, 32) { update(options.copy(text = it)) }
                Text("Use uppercase A–Z, digits, spaces, and - . $ / + %. Print at actual size.")
            }
            else -> Unit
        }
        if (action != StampAction.Header) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WatermarkPosition.entries.forEach { position ->
                    FilterChip(options.position == position, { update(options.copy(position = position)) },
                        enabled = enabled, label = { Text(position.name) })
                }
            }
        }
        if (action != StampAction.Barcode) {
            if (action != StampAction.Image) StampField(options.size, "Text size (pt)", enabled, 3) { update(options.copy(size = it)) }
            StampField(options.opacity, "Opacity (%)", enabled, 3) { update(options.copy(opacity = it)) }
        }
        StampField(options.range, "Pages and ranges (optional)", enabled, 20_000) { update(options.copy(range = it)) }
        Text("Leave blank for all $count pages. Numbering follows document order.")
    }
    if (validation is SplitValidation.Invalid && (!action.editable || options.marks.isNotEmpty())) {
        Text(validation.message(count), color = MaterialTheme.colorScheme.error)
    }
    Text("Rewriting can invalidate digital signatures.")
    Text(if (action.editable) "Marks are PDF annotations. Compatible readers can edit them." else
        "Stamps become part of the page. Start from the original to replace a stamp.")
}

@Composable
private fun MarkControls(options: StampOptions, count: Int, enabled: Boolean,
                         preview: (OrganizedPage) -> PdfFilePreview?, update: (StampOptions) -> Unit) {
    var pageText by remember { mutableStateOf("1") }
    val page = pageText.toIntOrNull()?.takeIf { it in 1..count }
    var comment by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var color by remember { mutableIntStateOf(0) }
    var editing by remember { mutableIntStateOf(-1) }
    var live by remember { mutableStateOf(emptyList<StampPoint>()) }
    var precise by remember { mutableStateOf(false) }
    var values by remember { mutableStateOf(listOf("20", "20", "60", "30")) }
    val markEnabled = enabled && page != null && options.marks.size < 100 &&
        (options.action != StampAction.Text || comment.isNotBlank())
    val add: (List<StampPoint>) -> Unit = { points ->
        if (markEnabled && page != null) update(options.copy(marks = options.marks +
            StampMark(options.action, page, points, color, comment.takeIf { options.action == StampAction.Text }.orEmpty(),
                author.takeIf { options.action == StampAction.Text }.orEmpty())))
    }
    StampField(pageText, "Page (1–$count)", enabled, 5) { pageText = it }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Gold", "Red", "Blue", "Green").forEachIndexed { index, name ->
            FilterChip(color == index, { color = index }, enabled = enabled, label = { Text(name) })
        }
    }
    if (options.action == StampAction.Text || editing >= 0) {
        StampField(comment, "Comment", enabled, 1000, multiline = true) { comment = it }
        StampField(author, "Author (optional)", enabled, 80) { author = it }
    }
    if (editing in options.marks.indices) {
        TextButton({
            val changed = options.marks.toMutableList()
            changed[editing] = changed[editing].copy(text = comment, author = author, color = color)
            update(options.copy(marks = changed))
            editing = -1
        }, enabled = enabled && comment.isNotBlank()) { Text("Save comment edit") }
    }
    if (page != null) {
        val image = preview(OrganizedPage(page, 0, page))
        MarkCanvas(image, options.marks.filter { it.page == page }, options.action, color, live,
            { live = it }, markEnabled, finish = add)
    }
    Text(if (options.action == StampAction.Text) "Enter a comment, then tap its location." else "Drag over the preview to place a mark.")
    TextButton({ precise = !precise }, enabled = enabled) { Text(if (precise) "Hide coordinates" else "Enter coordinates") }
    if (precise) {
        val labels = listOf("Start X (%)", "Start Y (%)", "End X (%)", "End Y (%)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(if (options.action == StampAction.Text) 2 else 4) { index ->
                StampField(values[index], labels[index], enabled, 6, modifier = Modifier.width(140.dp)) { value ->
                    values = values.toMutableList().apply { this[index] = value }
                }
            }
        }
        val coords = values.map { it.toFloatOrNull()?.takeIf { n -> n in 0f..100f } }
        TextButton({
            val point = StampPoint(coords[0]!! / 100, coords[1]!! / 100)
            add(if (options.action == StampAction.Text) listOf(point) else
                listOf(point, StampPoint(coords[2]!! / 100, coords[3]!! / 100)))
        }, enabled = markEnabled && coords.take(if (options.action == StampAction.Text) 2 else 4).all { it != null }) {
            Text("Place mark")
        }
    }
    if (options.marks.isNotEmpty()) {
        TextButton({ editing = -1; update(options.copy(marks = options.marks.dropLast(1))) }, enabled = enabled) {
            Text("Undo last mark")
        }
        options.marks.takeLast(10).forEachIndexed { offset, mark ->
            val index = options.marks.size - minOf(10, options.marks.size) + offset
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Page ${mark.page} · ${mark.action.label}")
                if (mark.action == StampAction.Text) TextButton({
                    editing = index; comment = mark.text; author = mark.author; color = mark.color
                }, enabled = enabled) { Text("Edit comment") }
                TextButton({
                    editing = -1
                    update(options.copy(marks = options.marks.filterIndexed { n, _ -> index != n }))
                }, enabled = enabled) { Text("Remove mark") }
            }
        }
    }
}

@Composable
internal fun MarkCanvas(preview: PdfFilePreview?, marks: List<StampMark>, action: StampAction, color: Int,
                       live: List<StampPoint>, showLive: (List<StampPoint>) -> Unit,
                       enabled: Boolean, exactBounds: Boolean = false, finish: (List<StampPoint>) -> Unit) {
    val image by produceState<ImageBitmap?>(null, preview?.key) {
        value = null
        try { value = preview?.thumbnail?.invoke() }
        catch (canceled: CancellationException) { throw canceled }
        catch (_: Exception) { }
    }
    val submit by rememberUpdatedState(finish)
    val update by rememberUpdatedState(showLive)
    val ratio = image?.let { it.width.toFloat() / it.height }?.coerceIn(.1f, 10f) ?: .75f
    val paper = MaterialTheme.colorScheme.surfaceVariant
    Box(Modifier.width(minOf(390f, 350f * ratio).dp).aspectRatio(ratio)) {
        image?.let { Image(it, "PDF page preview", Modifier.matchParentSize(), contentScale = ContentScale.FillBounds) }
        Canvas(Modifier.matchParentSize().semantics { contentDescription = "Annotation placement preview" }
            .pointerInput(action, enabled, exactBounds) {
                if (!enabled) return@pointerInput
                fun point(p: Offset) = StampPoint((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
                if (exactBounds) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val start = point(down.position)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            change.consume()
                            val end = point(change.position)
                            if (!change.pressed) {
                                if (end != start) submit(listOf(start, end))
                                break
                            }
                            update(listOf(start, end))
                        }
                        update(emptyList())
                    }
                } else if (action == StampAction.Text) {
                    detectTapGestures { submit(listOf(point(it))) }
                } else {
                    val path = mutableListOf<StampPoint>()
                    detectDragGestures(onDragStart = { path.clear(); path += point(it); update(path.toList()) },
                        onDragCancel = { path.clear(); update(emptyList()) }, onDragEnd = {
                            if (path.size >= 2) submit(path.toList())
                            path.clear()
                            update(emptyList())
                        }) { change, _ ->
                        change.consume()
                        val p = point(change.position)
                        if (path.size < if (action == StampAction.Ink) 256 else 2) path += p
                        else path[path.lastIndex] = p
                        update(path.toList())
                    }
                }
            }) {
            if (image == null) drawRect(paper)
            val draft = if (live.isNotEmpty()) marks + StampMark(action, 0, live, color) else marks
            draft.forEach { mark ->
                val rgb = stampColors[mark.color]
                val ink = Color(rgb[0], rgb[1], rgb[2])
                val p = mark.points.map { Offset(it.x * size.width, it.y * size.height) }
                val start = p.first()
                val end = p.last()
                val top = Offset(minOf(start.x, end.x), minOf(start.y, end.y))
                val area = Size(abs(start.x - end.x), abs(start.y - end.y))
                when (mark.action) {
                    StampAction.Text -> drawCircle(ink, 6.dp.toPx(), start)
                    StampAction.Ink -> p.zipWithNext { a, b -> drawLine(ink, a, b, 2.dp.toPx()) }
                    StampAction.Highlight -> drawRect(ink.copy(alpha = .35f), top, area)
                    StampAction.Underline, StampAction.StrikeOut -> {
                        val y = top.y + area.height * if (mark.action == StampAction.Underline) 1f else .5f
                        drawLine(ink, Offset(top.x, y), Offset(top.x + area.width, y), 2.dp.toPx())
                    }
                    StampAction.Circle -> drawOval(ink, top, area, style = Stroke(2.dp.toPx()))
                    else -> drawRect(ink, top, area, style = Stroke(2.dp.toPx()))
                }
            }
        }
    }
}

@Composable
private fun StampField(value: String, label: String, enabled: Boolean, cap: Int,
                       multiline: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth(), change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.take(cap)) }, modifier, enabled = enabled, singleLine = !multiline,
        maxLines = if (multiline) 4 else 1, label = { Text(label) })
}
