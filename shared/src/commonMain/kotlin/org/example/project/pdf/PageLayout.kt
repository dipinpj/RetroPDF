package org.example.project.pdf

internal const val LAYOUT_PAGE_LIMIT = 2000

internal fun SplitSelection.exportAction(tool: SinglePdfTool): String =
    when (this) {
        is SplitSelection.Unlock -> "unlocked"
        is SplitSelection.Sign -> "signed"
        is SplitSelection.Security -> when (options.action) {
            SecurityAction.Redact -> "redacted"
            SecurityAction.Sanitize -> "sanitized"
            SecurityAction.Visible -> "visible-signature"
            else -> tool.exportAction
        }
        is SplitSelection.Stamp -> if (options.action.editable) "annotated" else options.action.name.lowercase()
        is SplitSelection.Layout -> options.action.name.lowercase()
        is SplitSelection.Optimize -> options.action.name.lowercase()
        else -> tool.exportAction
    }

enum class LayoutAction(val label: String) {
    Crop("Crop pages"), Trim("Trim white borders"), Resize("Resize paper"), Scale("Scale content"),
    Margins("Add margins"), Consistent("Make sizes consistent"), Grid("Pages per sheet"),
    Spread("Split spreads"), Booklet("Booklet order"),
}

data class LayoutOptions(
    val action: LayoutAction = LayoutAction.Crop,
    val edges: List<String> = listOf("5", "5", "5", "5"),
    val amount: String = "100",
    val paper: Int = 0,
    val fit: Int = 0,
    val anchor: Int = 0,
    val reverse: Boolean = false,
    val alternate: Boolean = false,
    val millimeters: Boolean = false,
    val expression: String = "",
) {
    internal fun numbers(): List<Double>? {
        val values = edges.mapNotNull { it.toDoubleOrNull()?.takeIf(Double::isFinite) }
        if (action in listOf(LayoutAction.Crop, LayoutAction.Margins) &&
            (values.size != 4 || values.any { it !in 0.0..1440.0 })) return null
        if (action == LayoutAction.Crop && (values[0] + values[2] > 95 || values[1] + values[3] > 95)) return null
        val amountRange = when (action) {
            LayoutAction.Scale -> 10.0..400.0
            LayoutAction.Spread -> 10.0..90.0
            LayoutAction.Grid -> 0.0..72.0
            LayoutAction.Trim -> 0.0..36.0
            LayoutAction.Consistent -> 1.0..2000.0
            else -> null
        }
        val number = amount.toDoubleOrNull()?.takeIf(Double::isFinite) ?: 0.0
        if (amountRange != null && (amount.toDoubleOrNull()?.isFinite() != true || number !in amountRange)) return null
        if (action == LayoutAction.Consistent && number != number.toInt().toDouble()) return null
        if (paper !in 0..3 || fit !in 0..1 || anchor !in 0..2) return null
        val conversion = if (action == LayoutAction.Margins && millimeters) 72.0 / 25.4 else 1.0
        return listOf(number, paper.toDouble(), fit.toDouble(), anchor.toDouble(),
            if (reverse) 1.0 else 0.0, if (alternate) 1.0 else 0.0) +
            if (values.size == 4) values.map { it * conversion } else List(4) { 0.0 }
    }
}

internal data class LayoutRect(val x: Double, val y: Double, val width: Double, val height: Double) {
    fun inset(left: Double, top: Double, right: Double, bottom: Double) =
        LayoutRect(x + left, y + bottom, width - left - right, height - top - bottom)
}

internal data class LayoutPage(val box: LayoutRect, val rotation: Int) {
    val width get() = if (rotation % 180 == 0) box.width else box.height
    val height get() = if (rotation % 180 == 0) box.height else box.width

    // Convert a bottom-left rectangle in the rotated viewer to PDF user space.
    fun crop(rect: LayoutRect): LayoutRect {
        val (x, y, w, h) = rect
        val local = when (rotation) {
            90 -> LayoutRect(box.width - y - h, x, h, w)
            180 -> LayoutRect(box.width - x - w, box.height - y - h, w, h)
            270 -> LayoutRect(y, box.height - x - w, h, w)
            else -> rect
        }
        return local.copy(x = local.x + box.x, y = local.y + box.y)
    }

    fun matrix(x: Double, y: Double, scale: Double): List<Double> {
        val (left, bottom, w, h) = box
        return when (rotation) {
            90 -> listOf(0.0, -scale, scale, 0.0, x - bottom * scale, y + (left + w) * scale)
            180 -> listOf(-scale, 0.0, 0.0, -scale, x + (left + w) * scale, y + (bottom + h) * scale)
            270 -> listOf(0.0, scale, -scale, 0.0, x + (bottom + h) * scale, y - left * scale)
            else -> listOf(scale, 0.0, 0.0, scale, x - left * scale, y - bottom * scale)
        }
    }
}

internal fun layoutBooklet(count: Int, reverse: Boolean): List<List<Int?>> {
    val padded = (count + 3) / 4 * 4
    return List(padded / 2) { side ->
        val sheet = side / 2
        val pair = if (side % 2 == 0) listOf(padded - 1 - 2 * sheet, 2 * sheet)
            else listOf(2 * sheet + 1, padded - 2 - 2 * sheet)
        (if (reverse) pair.reversed() else pair).map { it.takeIf { index -> index < count } }
    }
}

internal data class LayoutPlacement(val source: Int, val clip: LayoutRect, val matrix: List<Double>)
internal data class LayoutSheet(val width: Double, val height: Double, val placements: List<LayoutPlacement>)

internal fun layoutSheets(
    pages: List<LayoutPage>,
    indices: List<Int>,
    options: LayoutOptions,
    trims: Map<Int, LayoutRect>,
): List<LayoutSheet> {
    val numbers = requireNotNull(options.numbers())
    val amount = numbers.first()
    val selected = indices.toSet()
    val action = options.action
    fun visible(index: Int): LayoutRect = pages[index].let { LayoutRect(0.0, 0.0, it.width, it.height) }
    fun place(index: Int, content: LayoutRect, clip: LayoutRect, scale: Double, x: Double, y: Double): LayoutPlacement {
        val page = pages[index]
        return LayoutPlacement(index, clip, page.matrix(x - content.x * scale, y - content.y * scale, scale))
    }
    fun fit(index: Int, cell: LayoutRect, fill: Boolean, flip: Boolean = false): LayoutPlacement {
        val rect = visible(index)
        val sx = cell.width / rect.width
        val sy = cell.height / rect.height
        val scale = if (fill) maxOf(sx, sy) else minOf(sx, sy)
        val placement = place(index, rect, cell, scale,
            cell.x + (cell.width - rect.width * scale) / 2, cell.y + (cell.height - rect.height * scale) / 2)
        if (!flip) return placement
        val m = placement.matrix
        return placement.copy(matrix = m.take(4).map { -it } +
            listOf(2 * cell.x + cell.width - m[4], 2 * cell.y + cell.height - m[5]))
    }
    val letter = options.paper % 2 == 1
    val portraitWidth = if (letter) 612.0 else 595.275590551
    val portraitHeight = if (letter) 792.0 else 841.88976378
    val landscape = options.paper >= 2 || action == LayoutAction.Booklet
    val paperWidth = if (landscape) portraitHeight else portraitWidth
    val paperHeight = if (landscape) portraitWidth else portraitHeight
    if (action == LayoutAction.Grid || action == LayoutAction.Booklet) {
        val booklet = action == LayoutAction.Booklet
        val rows = if (!booklet && options.alternate) 2 else 1
        val spacing = if (booklet) 12.0 else amount
        val cellWidth = (paperWidth - spacing * 3) / 2
        val cellHeight = (paperHeight - spacing * (rows + 1)) / rows
        val order = if (booklet) layoutBooklet(indices.size, options.reverse).map { side -> side.map { it?.let(indices::get) } }
            else indices.chunked(2 * rows)
        return order.mapIndexed { side, group ->
            val placements = group.mapIndexedNotNull { cell, index ->
                if (index == null) return@mapIndexedNotNull null
                val column = if (!booklet && options.reverse) cell / rows else cell % 2
                val row = if (!booklet && options.reverse) cell % rows else cell / 2
                val flip = booklet && options.alternate && side % 2 == 1
                val targetColumn = if (flip) 1 - column else column
                val x = spacing + targetColumn * (cellWidth + spacing)
                val y = paperHeight - (row + 1) * (cellHeight + spacing)
                fit(index, LayoutRect(x, y, cellWidth, cellHeight), false, flip)
            }
            LayoutSheet(paperWidth, paperHeight, placements)
        }
    }
    return pages.indices.flatMap { index ->
        val original = visible(index)
        if (index !in selected) return@flatMap listOf(LayoutSheet(original.width, original.height,
            listOf(place(index, original, original, 1.0, 0.0, 0.0))))
        when (action) {
            LayoutAction.Spread -> {
                val split = original.width * amount / 100
                val left = original.copy(width = split)
                val right = original.copy(x = split, width = original.width - split)
                (if (options.reverse) listOf(right, left) else listOf(left, right)).map { rect ->
                    val clip = rect.copy(x = 0.0)
                    LayoutSheet(rect.width, rect.height, listOf(place(index, rect, clip, 1.0, 0.0, 0.0)))
                }
            }
            LayoutAction.Resize, LayoutAction.Consistent -> {
                val reference = if (action == LayoutAction.Consistent) visible(amount.toInt() - 1)
                    else LayoutRect(0.0, 0.0, paperWidth, paperHeight)
                listOf(LayoutSheet(reference.width, reference.height, listOf(fit(index, reference, options.fit == 1))))
            }
            LayoutAction.Scale -> {
                val scale = amount / 100
                val dx = original.width * (1 - scale)
                val dy = original.height * (1 - scale)
                val x = when (options.anchor) { 1 -> 0.0; 2 -> dx; else -> dx / 2 }
                val y = when (options.anchor) { 1 -> dy; 2 -> 0.0; else -> dy / 2 }
                listOf(LayoutSheet(original.width, original.height, listOf(place(index, original, original, scale, x, y))))
            }
            LayoutAction.Margins -> {
                val (left, top, right, bottom) = numbers.drop(6)
                val expanded = original.copy(width = original.width + left + right, height = original.height + top + bottom)
                listOf(LayoutSheet(expanded.width, expanded.height, listOf(place(index, original, expanded, 1.0, left, bottom))))
            }
            LayoutAction.Crop, LayoutAction.Trim -> {
                val area = if (action == LayoutAction.Trim) trims[index]?.let { trim ->
                    val x = (trim.x * original.width - amount).coerceAtLeast(0.0)
                    val y = (trim.y * original.height - amount).coerceAtLeast(0.0)
                    LayoutRect(x, y, minOf(original.width, (trim.x + trim.width) * original.width + amount) - x,
                        minOf(original.height, (trim.y + trim.height) * original.height + amount) - y)
                } ?: original else {
                    val (left, top, right, bottom) = numbers.drop(6)
                    original.inset(original.width * left / 100, original.height * top / 100,
                        original.width * right / 100, original.height * bottom / 100)
                }
                // Crop-only operations emit an identity placement with a user-space crop box.
                listOf(LayoutSheet(original.width, original.height,
                    listOf(LayoutPlacement(index, pages[index].crop(area), emptyList()))))
            }
            LayoutAction.Grid, LayoutAction.Booklet -> error("Handled sheet imposition above")
        }
    }
}

internal fun layoutIndices(validation: SplitValidation.Valid): List<Int> =
    validation.outputs.flatMap { (it.first - 1 until it.last).toList() }.sorted()
