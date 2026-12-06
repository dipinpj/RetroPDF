package org.example.project.pdf

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * One consistent outline icon set: 24 grid, 1.8 stroke, round caps and joins.
 * Icons are tinted by Material's Icon(), so they follow light and dark themes.
 */
internal object ToolkitIcons {
    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { data ->
                addPath(
                    pathData = addPathNodes(data),
                    fill = null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private const val DOC = "M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"
    private const val FOLD = "M14 3v5h5"

    val Back = icon("back", "M15 5l-7 7 7 7")
    val Close = icon("close", "M6 6l12 12M18 6L6 18")
    val ChevronRight = icon("chevron", "M9 5l7 7-7 7")
    val ArrowRight = icon("arrow", "M5 12h14M13 6l6 6-6 6")
    val Check = icon("check", "M5 12.5l4.5 4.5L19 7.5")
    val Search = icon("search", "M4 11a7 7 0 1 0 14 0a7 7 0 1 0-14 0", "M20 20l-4-4")
    val Settings = icon("settings", "M4 7h9M17 7h3M4 17h3M11 17h9",
        "M13 7a2 2 0 1 0 4 0a2 2 0 1 0-4 0", "M7 17a2 2 0 1 0 4 0a2 2 0 1 0-4 0")
    val Sun = icon("sun", "M8 12a4 4 0 1 0 8 0a4 4 0 1 0-8 0",
        "M12 2.5v2M12 19.5v2M4.6 4.6l1.4 1.4M18 18l1.4 1.4M2.5 12h2M19.5 12h2M4.6 19.4L6 18M18 6l1.4-1.4")
    val Moon = icon("moon", "M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z")
    val Auto = icon("auto", "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M12 3v18", "M12 7h5M12 12h7M12 17h5")
    val Upload = icon("upload", "M12 15V4M7 9l5-5 5 5", "M4 15v3a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-3")
    val File = icon("file", DOC, FOLD)
    val Link = icon("link", "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1", "M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1")
    val Swap = icon("swap", "M4 8h13l-3-3", "M20 16H7l3 3")
    val Trash = icon("trash", "M4 7h16M10 11v6M14 11v6", "M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12", "M9 7V4h6v3")
    val Lock = icon("lock", "M6 11h12a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1z", "M8 11V8a4 4 0 0 1 8 0v3")
    val Shield = icon("shield", "M12 3l8 3v6c0 4.5-3.4 8-8 9-4.6-1-8-4.5-8-9V6z", "M9 12l2 2 4-4")
    val Star = icon("star", "M12 3.5l2.6 5.3 5.9.9-4.3 4.1 1 5.8L12 16.8l-5.2 2.8 1-5.8-4.3-4.1 5.9-.9z")
    val Plus = icon("plus", "M12 5v14M5 12h14")
    val Minus = icon("minus", "M5 12h14")
    val ChevronDown = icon("chevron-down", "M6 9l6 6 6-6")
    val RotateLeft = icon("rotate-left", "M4 12a8 8 0 1 0 2.3-5.7", "M4 4v5h5")
    val DragHandle = icon("drag", "M9 5.5v1M15 5.5v1M9 11.5v1M15 11.5v1M9 17.5v1M15 17.5v1")
    val Camera = icon("camera", "M4 8a2 2 0 0 1 2-2h2l1.5-2h5L16 6h2a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z",
        "M9 13a3 3 0 1 0 6 0a3 3 0 1 0-6 0")
    val Eye = icon("eye", "M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z", "M9.5 12a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0")
    val Info = icon("info", "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M12 11v5M12 8h.01")
    val Alert = icon("alert", "M12 4l9 16H3z", "M12 10v4M12 17h.01")

    // Tools
    val Split = icon("split", "M3 6a3 3 0 1 0 6 0a3 3 0 1 0-6 0", "M3 18a3 3 0 1 0 6 0a3 3 0 1 0-6 0", "M8.2 8.2L20 20M8.2 15.8L20 4")
    val Merge = icon("merge", "M12 3l9 5-9 5-9-5z", "M3 13l9 5 9-5")
    val Extract = icon("extract", DOC, FOLD, "M8.5 14h7M12.5 11l3 3-3 3")
    val Rotate = icon("rotate", "M20 12a8 8 0 1 1-2.3-5.7", "M20 4v5h-5")
    val Organize = icon("organize", "M5 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z",
        "M15 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z",
        "M5 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z",
        "M15 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z")
    val Layout = icon("layout", "M6 2v14a2 2 0 0 0 2 2h14", "M18 22V8a2 2 0 0 0-2-2H2")
    val Stamp = icon("stamp", "M9.5 4h5v4l2 4h-9l2-4z", "M5 12h14a1 1 0 0 1 1 1v3H4v-3a1 1 0 0 1 1-1z", "M5 20h14")
    val Pen = icon("pen", "M4 20l4.5-1 10-10a2.1 2.1 0 0 0-3-3l-10 10z", "M13.5 6.5l3 3")
    val Signature = icon("signature", "M3 16c3-6 5-9 6-7s-2 7 0 7 3-5 5-5 1 4 3 4 2-2 4-2", "M3 21h18")
    val Watermark = icon("watermark", "M12 3s6 6.5 6 11a6 6 0 0 1-12 0c0-4.5 6-11 6-11z")
    val Form = icon("form", "M4 5h4v4H4z", "M4 15h4v4H4z", "M11 7h9M11 17h9")
    val Image = icon("image", "M5 4h14a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z",
        "M4 16l5-5 4 4 2-2 5 5", "M14 8.5a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0")
    val ConvertIn = icon("convert-in", "M3 12h10M9 8l4 4-4 4", "M14 4h4a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-4")
    val ConvertOut = icon("convert-out", "M12 3v12M7 8l5-5 5 5", "M5 13v6a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-6")
    val Scan = icon("scan", "M4 8V6a2 2 0 0 1 2-2h2M16 4h2a2 2 0 0 1 2 2v2M20 16v2a2 2 0 0 1-2 2h-2M8 20H6a2 2 0 0 1-2-2v-2", "M4 12h16")
    val Compress = icon("compress", "M4 14h6v6M20 10h-6V4", "M14 10l7-7M3 21l7-7")
    val Optimize = icon("optimize", "M12 3l1.8 4.7 4.7 1.8-4.7 1.8L12 16l-1.8-4.7-4.7-1.8 4.7-1.8z",
        "M19 15l.8 2.2 2.2.8-2.2.8L19 21l-.8-2.2-2.2-.8 2.2-.8z")
    val Compare = icon("compare", "M4 5h6v14H4z", "M14 5h6v14h-6z", "M12 2v20")
    val Accessibility = icon("accessibility", "M10.5 4.5a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0", "M5 8.5l7 1.5 7-1.5", "M12 10v4l-3 6M12 14l3 6")
    val Redact = icon("redact", "M3 3l18 18", "M10.6 6.1Q11.3 6 12 6c5 0 9 6 9 6a17 17 0 0 1-3 3.5", "M6.6 6.6C4.3 8.1 3 12 3 12s4 6 9 6a9 9 0 0 0 4.4-1.1")
    val Globe = icon("globe", "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M3 12h18",
        "M12 3c2.5 2.5 3.8 5.5 3.8 9s-1.3 6.5-3.8 9c-2.5-2.5-3.8-5.5-3.8-9S9.5 5.5 12 3z")
}
