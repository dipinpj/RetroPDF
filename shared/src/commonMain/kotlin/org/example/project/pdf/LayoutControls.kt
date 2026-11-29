package org.example.project.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlin.coroutines.cancellation.CancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun LayoutControls(
    options: LayoutOptions,
    pageCount: Int,
    validation: SplitValidation,
    enabled: Boolean,
    preview: (OrganizedPage) -> PdfFilePreview?,
    update: (LayoutOptions) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val action = options.action
    OutlinedButton({ menu = !menu }, enabled = enabled) {
        Text(action.label + if (menu) " ▴" else " ▾")
    }
    if (menu) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LayoutAction.entries.forEach { item ->
                FilterChip(item == action, onClick = {
                    menu = false
                    if (item != action) {
                        val amount = when (item) {
                            LayoutAction.Spread -> "50"
                            LayoutAction.Trim -> "3"
                            LayoutAction.Grid -> "12"
                            LayoutAction.Consistent -> "1"
                            else -> "100"
                        }
                        val paper = if (item == LayoutAction.Booklet) options.paper % 2 else options.paper
                        val edges = if (item in listOf(LayoutAction.Crop, LayoutAction.Margins)) List(4) { "5" } else options.edges
                        update(options.copy(action = item, paper = paper, amount = amount, edges = edges))
                    }
                }, enabled = enabled, label = { Text(item.label) })
            }
        }
    }
    val sample = (validation as? SplitValidation.Valid)?.outputs?.minOfOrNull { it.first } ?: 1
    if (action == LayoutAction.Trim || action == LayoutAction.Spread) {
        PdfFileCard("Page $sample", "Original page preview", preview(OrganizedPage(sample, 0, sample)), enabled)
    }
    if (action == LayoutAction.Crop) CropGuides(options, preview(OrganizedPage(sample, 0, sample)), enabled, update)
    if (action == LayoutAction.Crop || action == LayoutAction.Margins) {
        if (action == LayoutAction.Margins) {
            LayoutChoices(listOf("Points", "Millimeters"), if (options.millimeters) 1 else 0, enabled) {
                if ((it == 1) != options.millimeters) {
                    val ratio = if (it == 1) 25.4 / 72 else 72 / 25.4
                    update(options.copy(millimeters = it == 1, edges = options.edges.map { value ->
                        value.toDoubleOrNull()?.let { n -> ((n * ratio * 100).roundToInt() / 100.0).toString() } ?: value
                    }))
                }
            }
        }
        val unit = if (action == LayoutAction.Crop) "%" else if (options.millimeters) "mm" else "pt"
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Left", "Top", "Right", "Bottom").forEachIndexed { index, edge ->
                LayoutField(options.edges[index], "$edge ($unit)", enabled, Modifier.width(122.dp)) { value ->
                    update(options.copy(edges = options.edges.toMutableList().apply { this[index] = value }))
                }
            }
        }
    }
    val amountLabel = when (action) {
        LayoutAction.Trim -> "Keep padding (pt)"
        LayoutAction.Scale -> "Scale (%)"
        LayoutAction.Consistent -> "Reference page"
        LayoutAction.Grid -> "Spacing (pt)"
        LayoutAction.Spread -> "Split from left (%)"
        else -> null
    }
    if (amountLabel != null) LayoutField(options.amount, amountLabel, enabled) { update(options.copy(amount = it)) }
    if (action in listOf(LayoutAction.Resize, LayoutAction.Grid, LayoutAction.Booklet)) {
        val papers = listOf("A4 portrait", "Letter portrait", "A4 landscape", "Letter landscape")
        LayoutChoices(if (action == LayoutAction.Booklet) listOf("A4", "Letter") else papers, options.paper, enabled) {
            update(options.copy(paper = it))
        }
    }
    if (action == LayoutAction.Resize || action == LayoutAction.Consistent) {
        LayoutChoices(listOf("Fit entire page", "Fill and clip"), options.fit, enabled) { update(options.copy(fit = it)) }
    }
    if (action == LayoutAction.Scale) {
        LayoutChoices(listOf("Center", "Top left", "Bottom right"), options.anchor, enabled) { update(options.copy(anchor = it)) }
    }
    if (action == LayoutAction.Grid) {
        LayoutChoices(listOf("2 across", "4 per sheet"), if (options.alternate) 1 else 0, enabled) {
            update(options.copy(alternate = it == 1))
        }
        LayoutChoices(listOf("Rows first", "Columns first"), if (options.reverse) 1 else 0, enabled) {
            update(options.copy(reverse = it == 1))
        }
    }
    if (action == LayoutAction.Spread || action == LayoutAction.Booklet) {
        LayoutChoices(listOf("Left to right", "Right to left"), if (options.reverse) 1 else 0, enabled) {
            update(options.copy(reverse = it == 1))
        }
    }
    if (action == LayoutAction.Booklet) {
        LayoutChoices(listOf("Short-edge duplex", "Long-edge duplex"), if (options.alternate) 1 else 0, enabled) {
            update(options.copy(alternate = it == 1))
        }
    }
    val imposed = action == LayoutAction.Grid || action == LayoutAction.Booklet
    LayoutField(options.expression, if (imposed) "Pages to include (optional)" else "Pages to edit (optional)", enabled,
        Modifier.fillMaxWidth()) { update(options.copy(expression = it)) }
    Text("Leave blank for all $pageCount pages. Example: 1–3, 5.")
    if (action == LayoutAction.Booklet && validation is SplitValidation.Valid) {
        val pages = validation.outputs.flatMap { (it.first..it.last).toList() }.sorted()
        val sides = layoutBooklet(pages.size, options.reverse)
        Text(sides.take(4).mapIndexed { index, pair ->
            val printed = if (options.alternate && index % 2 == 1) pair.reversed() else pair
            "Side ${index + 1}: " + printed.joinToString(" | ") { it?.let(pages::get)?.toString() ?: "Blank" }
        }.joinToString(" · ") + if (sides.size > 4) " · ${sides.size} sides total" else "")
    }
    if (validation is SplitValidation.Invalid) Text(validation.message(pageCount), color = MaterialTheme.colorScheme.error)
    if (action in listOf(LayoutAction.Crop, LayoutAction.Trim, LayoutAction.Spread)) {
        Text("Content outside the visible crop is still recoverable. Inspect the result before sharing.")
    }
    if (action != LayoutAction.Crop && action != LayoutAction.Trim) {
        Text("Recomposed pages keep vector content and omit annotations, links, and bookmarks. Oversized content may clip.")
    }
    if (action == LayoutAction.Trim) Text("Trim detects white borders per page. Preview the result and adjust the padding before saving.")
}

@Composable
private fun LayoutChoices(labels: List<String>, value: Int, enabled: Boolean, change: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { index, label ->
            FilterChip(value == index, { change(index) }, label = { Text(label) }, enabled = enabled)
        }
    }
}

@Composable
private fun LayoutField(value: String, label: String, enabled: Boolean, modifier: Modifier = Modifier, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.take(20_000)) }, modifier, enabled = enabled,
        label = { Text(label) }, singleLine = true)
}

@Composable
private fun CropGuides(options: LayoutOptions, preview: PdfFilePreview?, enabled: Boolean, update: (LayoutOptions) -> Unit) {
    val image by produceState<ImageBitmap?>(null, preview?.key) {
        value = null
        try {
            value = preview?.thumbnail?.invoke()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            value = null
        }
    }
    val current by rememberUpdatedState(options)
    val onUpdate by rememberUpdatedState(update)
    val edges = options.edges.map { (it.toFloatOrNull()?.takeIf(Float::isFinite) ?: 0f).coerceIn(0f, 95f) / 100f }
    val background = MaterialTheme.colorScheme.surfaceVariant
    val crop = MaterialTheme.colorScheme.primary
    val ratio = image?.let { it.width.toFloat() / it.height }?.coerceIn(0.1f, 10f) ?: 0.75f
    Box(Modifier.width(minOf(245f, 220 * ratio).dp).aspectRatio(ratio)) {
        image?.let { Image(it, "PDF page with crop guides", Modifier.matchParentSize(), contentScale = ContentScale.FillBounds) }
        Canvas(Modifier.matchParentSize().semantics { contentDescription = "Drag crop guides or enter edge percentages." }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                var edge = 0
                detectDragGestures(onDragStart = { p ->
                    val v = current.edges.map { (it.toFloatOrNull() ?: 0f) / 100f }
                    val x = p.x / size.width
                    val y = p.y / size.height
                    val distances = listOf(abs(x - v[0]), abs(y - v[1]), abs(1 - x - v[2]), abs(1 - y - v[3]))
                    edge = distances.indices.minBy { distances[it] }
                }) { change, _ ->
                    change.consume()
                    val x = change.position.x / size.width
                    val y = change.position.y / size.height
                    val value = listOf(x, y, 1 - x, 1 - y)[edge]
                    val other = current.edges[(edge + 2) % 4].toFloatOrNull()?.takeIf(Float::isFinite) ?: 0f
                    val percent = (value * 100).roundToInt().coerceIn(0, (95 - other).toInt().coerceAtLeast(0))
                    onUpdate(current.copy(edges = current.edges.toMutableList().apply { this[edge] = percent.toString() }))
                }
            }) {
            if (image == null) drawRect(background)
            if (edges[0] + edges[2] < 1f && edges[1] + edges[3] < 1f) {
                drawRect(crop, Offset(size.width * edges[0], size.height * edges[1]),
                    Size(size.width * (1 - edges[0] - edges[2]), size.height * (1 - edges[1] - edges[3])),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
            }
        }
    }
}
