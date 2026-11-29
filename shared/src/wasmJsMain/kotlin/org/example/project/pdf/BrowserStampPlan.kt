package org.example.project.pdf

internal fun browserStampPlan(geometry: String, options: StampOptions, indices: List<Int>): String {
    val source = geometry.lines().map { line -> line.split(",").map(String::toFloatOrNull) }
    fun page(index: Int): WatermarkPage? {
        val info = source.getOrNull(index) ?: return null
        if (info.size != 6 || info.any { it == null || !it.isFinite() } || info[5] != 1f) return null
        val (x, y, width, height, rotation) = info.map { requireNotNull(it) }
        if (width !in 1f..14400f || height !in 1f..14400f || rotation !in listOf(0f, 90f, 180f, 270f)) return null
        return WatermarkPage(x, y, width, height, rotation.toInt())
    }
    if (options.action == StampAction.Content) {
        val edits = options.edits.map { edit ->
            val placement = if (edit.points.size == 2) {
                val box = page(edit.page - 1) ?: return "null"
                val (a, b) = edit.points
                listOf(minOf(a.x, b.x) * box.displayedWidth, (1 - maxOf(a.y, b.y)) * box.displayedHeight,
                    kotlin.math.abs(a.x - b.x) * box.displayedWidth, kotlin.math.abs(a.y - b.y) * box.displayedHeight)
            } else emptyList()
            val rect = if (edit.operation == ContentOperation.Link) contentRect(requireNotNull(page(edit.page - 1)), edit.points)
                else emptyList()
            val values = edit.values.joinToString(",", "[", "]") { it.jsonString() }
            val xmp = if (edit.operation == ContentOperation.Metadata) requireNotNull(contentXmp(null, edit.values)).jsonString()
                else "null"
            "{\"operation\":${edit.operation.name.jsonString()},\"page\":${edit.page},\"id\":${edit.id}," +
                "\"values\":$values,\"placement\":$placement,\"rect\":$rect,\"size\":${edit.size}," +
                "\"color\":${stampColors.getOrElse(edit.color) { stampColors[2] }},\"xmp\":$xmp}"
        }.joinToString(",", "[", "]")
        return "{\"content\":$edits,\"texts\":[],\"overlays\":[],\"marks\":[]}"
    }
    val marks = if (options.action.editable) options.marks else emptyList()
    if ((if (options.action.editable) marks.map { it.page - 1 } else indices).any { page(it) == null }) return "null"
    val overlays = if (options.action in listOf(StampAction.Barcode, StampAction.Image)) indices else emptyList()
    val barcode = if (options.action == StampAction.Barcode) {
        val bars = code39Bars(options.text)
        "[${bars.width},${bars.runs.joinToString(",", "[", "]") { (x, w) -> "[$x,$w]" }}]"
    } else "null"
    val texts = if (options.action.editable || overlays.isNotEmpty()) "[]" else indices.mapIndexed { offset, index ->
        val byPosition = stampText(options, offset, indices.size).groupBy({ it.second }, { it.first })
        val groups = byPosition.entries.joinToString(",", "[", "]") { (position, lines) ->
            "[${position.name.jsonString()},${lines.joinToString(",", "[", "]") { it.jsonString() }}]"
        }
        "[$index,$groups]"
    }.joinToString(",", "[", "]")
    val annotations = marks.joinToString(",", "[", "]") { mark ->
        val index = mark.page - 1
        val plan = markGeometry(requireNotNull(page(index)), mark)
        buildString {
            append("{\"page\":$index,\"type\":${mark.action.name.jsonString()}")
            append(",\"rect\":${plan.rect},\"quads\":${plan.quads},\"ink\":${plan.ink},\"color\":${stampColors[mark.color]}")
            append(",\"text\":${mark.text.jsonString()},\"author\":${mark.author.jsonString()}")
            append(",\"appearance\":${plan.appearance.jsonString()}}")
        }
    }
    return "{\"size\":${options.size.toIntOrNull() ?: 14},\"opacity\":${(options.opacity.toIntOrNull() ?: 65) / 100.0}," +
        "\"position\":${options.position.name.jsonString()},\"scale\":${options.scale.toIntOrNull() ?: 35}," +
        "\"overlays\":$overlays,\"barcode\":$barcode,\"texts\":$texts,\"marks\":$annotations}"
}

internal fun String.jsonString(): String = buildString {
    append('"')
    for (character in this@jsonString) when (character) {
        '"' -> append("\\\"")
        '\\' -> append("\\\\")
        else -> if (character.code < 32 || character.isSurrogate()) {
            append("\\u").append(character.code.toString(16).padStart(4, '0'))
        } else append(character)
    }
    append('"')
}
