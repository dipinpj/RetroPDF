package org.example.project.pdf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val Ink = Color(0xFF232433)
private val Paper = Color(0xFFF8F2E5)
private val CardPaper = Color(0xFFFFFCF5)
private val Peach = Color(0xFFFFD0B8)
private val Plum = Color(0xFFE4DDF8)
private val Mint = Color(0xFFD9E8C9)
private val Gold = Color(0xFFF4DE9D)
private val Coral = Color(0xFF9C3E28)
private val Rule = Color(0xFF8B8180)
private val Heading = FontFamily.Serif
private val Mono = FontFamily.Monospace
private val PanelShape = RoundedCornerShape(17.dp)

private val toolkitColors = lightColorScheme(
    primary = Coral, onPrimary = Color.White, primaryContainer = Peach, onPrimaryContainer = Ink,
    secondary = Color(0xFF585277), onSecondary = Color.White, secondaryContainer = Plum, onSecondaryContainer = Ink,
    tertiary = Color(0xFF37572D), onTertiary = Color.White, tertiaryContainer = Mint, onTertiaryContainer = Ink,
    background = Paper, onBackground = Ink, surface = CardPaper, onSurface = Ink,
    surfaceVariant = Color(0xFFF0E8D9), onSurfaceVariant = Color(0xFF51494C),
    surfaceContainer = Color(0xFFF2E9D9), surfaceContainerHigh = Color(0xFFEFE4D1),
    outline = Rule, outlineVariant = Color(0xFFCEC1B1),
    error = Color(0xFF9C2528), onError = Color.White, errorContainer = Color(0xFFFFE1DE), onErrorContainer = Ink,
)

private val toolkitType = Typography(
    displayMedium = TextStyle(fontFamily = Heading, fontSize = 52.sp, lineHeight = 54.sp, fontWeight = FontWeight.Bold),
    displaySmall = TextStyle(fontFamily = Heading, fontSize = 39.sp, lineHeight = 43.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontFamily = Heading, fontSize = 35.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontFamily = Heading, fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold),
)

internal enum class PdfTool(val title: String, val description: String, val mark: Int) {
    Split("Split PDF", "Turn one PDF into several files", 0),
    Merge("Merge PDF", "Join PDFs into one file", 1),
    Extract("Extract pages", "Save just the pages you need", 2),
    Rotate("Rotate PDF", "Turn sideways pages upright", 3),
    Publishing("Accessibility & publishing", "Review tags and prepare publishing copies", 10),
    Inspect("Extract & compare", "Find embedded files and compare PDF versions", 10),
    Forms("PDF forms", "Fill, add, and flatten form fields", 11),
    Scan("Scan & OCR", "Clean scans and recognize printed text", 4),
    Export("Convert from PDF", "Export images, text, slides, and tables", 2),
    Convert("Convert to PDF", "Turn text and documents into a PDF", 4),
    Images("Image to PDF", "Turn photos into a PDF", 4),
    Watermark("Watermark PDF", "Stamp your own text on pages", 5),
    Protect("Protect PDF", "Require a password to open it", 6),
    Compress("Compress PDF", "Make a PDF smaller", 7),
    Organize("Organize pages", "Move, delete, or insert pages", 8),
    Security("Redact & sign", "Redact areas, clean hidden data, or sign", 12),
    Stamps("Stamps & annotations", "Number, label, or mark PDF pages", 11),
    Layout("Page layout", "Crop, resize, or arrange pages for printing", 9),
    Optimize("Optimize & inspect", "Review document details or prepare a cleaner copy", 10),
}

internal val LocalReducedMotion = compositionLocalOf { false }
private val LocalCompletedExportHome = compositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun CompletedExportHome() {
    LocalCompletedExportHome.current?.let { goHome ->
        TextButton(onClick = goHome) { Text("Back to Home") }
    }
}

@Composable
internal fun PdfToolNavigation(
    split: @Composable () -> Unit,
    merge: @Composable () -> Unit,
    extract: @Composable () -> Unit,
    rotate: @Composable () -> Unit,
    images: @Composable () -> Unit,
    convert: @Composable () -> Unit,
    export: @Composable () -> Unit,
    scan: @Composable () -> Unit,
    forms: @Composable () -> Unit,
    inspect: @Composable () -> Unit,
    publishing: @Composable () -> Unit,
    watermark: @Composable () -> Unit,
    protect: @Composable () -> Unit,
    compress: @Composable () -> Unit,
    organize: @Composable () -> Unit,
    layout: @Composable () -> Unit,
    stamps: @Composable () -> Unit,
    security: @Composable () -> Unit,
    optimize: @Composable () -> Unit,
    introSeen: Boolean = true,
    completeIntro: () -> Unit = {},
    reducedMotion: Boolean = false,
    registerBack: @Composable (Boolean, () -> Unit) -> Unit = { _, _ -> },
    onCompletedExportHome: (() -> Unit)? = null,
    openPrivacyOptions: (() -> Unit)? = null,
    onHomeChanged: (Boolean) -> Unit = {},
    homeSettings: (@Composable () -> Unit)? = null,
    homePdfPicker: (@Composable () -> Unit)? = null,
    homeFooter: (@Composable (Boolean) -> Unit)? = null,
) {
    var destination by rememberSaveable { mutableStateOf("home") }
    var seen by rememberSaveable { mutableStateOf(introSeen) }
    var booted by rememberSaveable { mutableStateOf(reducedMotion) }
    val tool = PdfTool.entries.firstOrNull { it.name == destination }
    val goHome = { destination = "home" }
    val showingHome = booted && seen && destination == "home"
    LaunchedEffect(showingHome) { onHomeChanged(showingHome) }
    registerBack(booted && seen && destination != "home", goHome)

    MaterialTheme(
        colorScheme = toolkitColors,
        typography = toolkitType,
        shapes = Shapes(small = RoundedCornerShape(9.dp), medium = PanelShape, large = RoundedCornerShape(22.dp)),
    ) {
        CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
            Surface(Modifier.fillMaxSize(), color = Paper, contentColor = Ink) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    when {
                        !booted -> Splash(reducedMotion) { booted = true }
                        !seen -> Intro(reducedMotion) {
                            seen = true
                            completeIntro()
                        }
                        else -> {
                            ToolkitBar(destination, openSettings = if (homeSettings == null) null else {
                                { destination = "settings" }
                            }, goHome = goHome)
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                when {
                                    destination == "home" -> ToolkitHome(reducedMotion, homePdfPicker, homeFooter) { destination = it.name }
                                    destination == "settings" -> {
                                        ToolkitWorkspace {
                                            ToolHeading("Settings", "Manage purchases and ad privacy.")
                                            RetroPanel {
                                                homeSettings?.invoke()
                                                openPrivacyOptions?.let { open ->
                                                    TextButton(onClick = open) { Text("Ad privacy choices") }
                                                }
                                            }
                                        }
                                    }
                                    tool != null -> key(tool) {
                                        CompositionLocalProvider(
                                            LocalCompletedExportHome provides {
                                                goHome()
                                                onCompletedExportHome?.invoke()
                                            },
                                            LocalContinueAtHome provides goHome,
                                        ) {
                                            when (tool) {
                                                PdfTool.Split -> split()
                                                PdfTool.Merge -> merge()
                                                PdfTool.Extract -> extract()
                                                PdfTool.Rotate -> rotate()
                                                PdfTool.Images -> images()
                                                PdfTool.Convert -> convert()
                                                PdfTool.Export -> export()
                                                PdfTool.Scan -> scan()
                                                PdfTool.Forms -> forms()
                                                PdfTool.Inspect -> inspect()
                                                PdfTool.Publishing -> publishing()
                                                PdfTool.Watermark -> watermark()
                                                PdfTool.Protect -> protect()
                                                PdfTool.Compress -> compress()
                                                PdfTool.Organize -> organize()
                                                PdfTool.Layout -> layout()
                                                PdfTool.Stamps -> stamps()
                                                PdfTool.Security -> security()
                                                PdfTool.Optimize -> optimize()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolkitBar(destination: String, openSettings: (() -> Unit)?, goHome: () -> Unit) {
    Surface(color = Paper, contentColor = Ink, shadowElevation = 2.dp) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(
                Modifier.widthIn(max = 1136.dp).fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 58.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (destination == "home") {
                    Surface(shape = RoundedCornerShape(8.dp), color = Ink, contentColor = Paper) {
                        Text("PDF", Modifier.padding(horizontal = 8.dp, vertical = 6.dp), fontFamily = Mono, fontWeight = FontWeight.Bold)
                    }
                    Text("PDF Toolkit", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    openSettings?.let { TextButton(it) { Text("Settings") } }
                } else {
                    TextButton(goHome) { Text("‹  All tools") }
                    Text("PDF Toolkit", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun ToolkitHome(
    reducedMotion: Boolean,
    pick: (@Composable () -> Unit)?,
    footer: (@Composable (Boolean) -> Unit)?,
    open: (PdfTool) -> Unit,
) {
    Box(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        BoxWithConstraints(Modifier.widthIn(max = 1100.dp).fillMaxWidth()) {
            val columns = when {
                maxWidth >= 900.dp -> 4
                maxWidth >= 340.dp -> 2
                else -> 1
            }
            val large = maxWidth >= 650.dp
            val drawArt = maxWidth >= 340.dp
            Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
                HomeHero(large, drawArt, reducedMotion)
                pick?.let { RetroPanel { it() } }
                Text("PDF tools", style = MaterialTheme.typography.titleLarge)
                for (row in PdfTool.entries.chunked(columns)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        for (tool in row) {
                            ToolCard(tool, reducedMotion, Modifier.weight(1f)) { open(tool) }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                footer?.invoke(large)
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun HomeHero(large: Boolean, drawArt: Boolean, reducedMotion: Boolean) {
    val settle = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) settle.snapTo(1f)
        else settle.animateTo(1f, keyframes {
            durationMillis = 630
            0.72f at 140
            0.86f at 210
            1.04f at 400
        })
    }
    Surface(
        color = Ink,
        contentColor = Paper,
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 7.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(if (large) 32.dp else 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Edit PDFs offline", style = if (large) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineMedium)
                Text("Choose a tool to edit your files. They stay on this device.", color = Color(0xFFE5DCE3))
            }
            if (drawArt) {
                PaperStack(settle.value, Modifier.size(if (large) 156.dp else 79.dp).padding(start = 14.dp))
            }
        }
    }
}

@Composable
private fun ToolCard(tool: PdfTool, reducedMotion: Boolean, modifier: Modifier, open: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed && !reducedMotion) 1f else 0f, spring(0.55f, 550f))
    val color = listOf(Peach, Plum, Mint, Gold)[tool.mark % 4]
    Surface(
        onClick = open,
        modifier = modifier.graphicsLayer {
            translationY = press * 3.dp.toPx()
            rotationZ = press * 0.65f
        },
        interactionSource = interaction,
        shape = PanelShape,
        color = CardPaper,
        contentColor = Ink,
        border = BorderStroke(1.dp, Color(0xFFC6BAAC)),
        shadowElevation = 4.dp,
    ) {
        Column(
            Modifier.heightIn(min = 139.dp).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).background(color, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                    ToolGlyph(tool.mark, Modifier.size(25.dp))
                }
                Text("→", Modifier.clearAndSetSemantics {}, color = Coral, fontSize = 19.sp)
            }
            Text(tool.title, style = MaterialTheme.typography.titleMedium)
            Text(tool.description, style = MaterialTheme.typography.bodyMedium, color = toolkitColors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ToolkitWorkspace(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 700.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(17.dp),
            content = content,
        )
    }
}

@Composable
internal fun ToolHeading(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun RetroPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = PanelShape,
        color = CardPaper,
        border = BorderStroke(1.dp, toolkitColors.outlineVariant),
        shadowElevation = 4.dp,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun JobProgress(label: String, cancel: (() -> Unit)?) {
    Surface(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = Plum,
        shape = RoundedCornerShape(11.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(label)
            if (!LocalReducedMotion.current) LinearProgressIndicator(Modifier.fillMaxWidth())
            cancel?.let { TextButton(it) { Text("Cancel") } }
        }
    }
}

@Composable
internal fun ToolMessage(message: String, error: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(11.dp),
        color = if (error) colors.errorContainer else Mint,
        contentColor = if (error) colors.onErrorContainer else Ink,
    ) {
        Text(message, Modifier.padding(12.dp))
    }
}

@Composable
private fun Splash(reducedMotion: Boolean, done: () -> Unit) {
    val scan = remember { Animatable(0f) }
    LaunchedEffect(reducedMotion) {
        if (!reducedMotion) scan.animateTo(1f, tween(660, easing = LinearEasing))
        done()
    }
    Box(Modifier.fillMaxSize().background(Ink), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            PaperStack(scan.value, Modifier.size(138.dp), scanning = true)
            Text("PDF Toolkit", style = MaterialTheme.typography.displaySmall, color = Paper)
        }
    }
}

private val introCopy = listOf(
    "Start with a tool" to "Pick what you want to do, like joining files or saving just a few pages.",
    "Your files stay here" to "Choose a file from your device. The toolkit works on it right here.",
    "Save a new copy" to "Save or download the result when it’s ready. Your original file stays as it was.",
)

@Composable
private fun Intro(reducedMotion: Boolean, finish: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val feed = remember { Animatable(1f) }
    LaunchedEffect(page, reducedMotion) {
        if (reducedMotion) feed.snapTo(1f)
        else {
            feed.snapTo(0f)
            feed.animateTo(1f, keyframes {
                durationMillis = 410
                0.46f at 110
                0.53f at 150
                1.05f at 300
            })
        }
    }
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 470.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("PDF Toolkit", style = MaterialTheme.typography.titleLarge)
            RetroPanel {
                Box(
                    Modifier.fillMaxWidth().height(154.dp)
                        .background(listOf(Plum, Mint, Peach)[page], PanelShape)
                        .pointerInput(page) {
                            var dragged = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { dragged = 0f },
                                onDragEnd = {
                                    if (dragged < -48.dp.toPx() && page < introCopy.lastIndex) page++
                                    if (dragged > 48.dp.toPx() && page > 0) page--
                                },
                                onHorizontalDrag = { _, amount -> dragged += amount },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    PaperStack(feed.value, Modifier.size(117.dp).graphicsLayer {
                        rotationZ = (1f - feed.value) * if (page % 2 == 0) -13 else 13
                    })
                }
                Text("Step ${page + 1} of ${introCopy.size}", fontFamily = Mono, style = MaterialTheme.typography.labelMedium)
                Text(introCopy[page].first, style = MaterialTheme.typography.headlineMedium)
                Text(introCopy[page].second)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(finish) { Text("Skip") }
                    Button(onClick = { if (page == introCopy.lastIndex) finish() else page++ }) {
                        Text(if (page == introCopy.lastIndex) "Get started" else "Next")
                    }
                }
                if (page > 0) TextButton(onClick = { page-- }) { Text("Previous") }
            }
        }
    }
}

@Composable
private fun PaperStack(progress: Float, modifier: Modifier, scanning: Boolean = false) {
    Canvas(modifier) {
        val u = size.minDimension / 100f
        val x = (size.width - 54 * u) / 2
        val y = (size.height - 68 * u) / 2
        val offset = (1f - progress) * 11 * u
        val paperSize = Size(54 * u, 68 * u)
        val radius = CornerRadius(5 * u)
        drawRoundRect(Color(0xFF131522), Offset(x + 9 * u, y + 12 * u), paperSize, radius)
        rotate(16f + (1 - progress) * 9f) {
            drawRoundRect(Peach, Offset(x + 10 * u, y + 3 * u), paperSize, radius)
            drawRoundRect(Ink, Offset(x + 10 * u, y + 3 * u), paperSize, radius, style = Stroke(2 * u))
        }
        rotate(-10f) {
            val origin = Offset(x - 4 * u, y - offset)
            drawRoundRect(CardPaper, origin, paperSize, radius)
            drawRoundRect(Ink, origin, paperSize, radius, style = Stroke(2 * u))
            drawRoundRect(Coral, origin + Offset(10 * u, 13 * u), Size(20 * u, 9 * u), CornerRadius(2 * u))
            repeat(3) { line ->
                val l = origin + Offset(10 * u, (35 + line * 8) * u)
                drawLine(Ink, l, l + Offset((34 - line * 5) * u, 0f), 2 * u)
            }
        }
        if (scanning) {
            val scan = (progress.coerceIn(0f, 1f) * 13).roundToInt() / 13f
            val stripe = y - 6 * u + 80 * u * scan
            drawRect(Gold, Offset(x - 13 * u, stripe), Size(80 * u, 2 * u))
        }
    }
}

@Composable
private fun ToolGlyph(mark: Int, modifier: Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        fun line(x: Int, y: Int, xx: Int, yy: Int) =
            drawLine(Ink, Offset(x * u, y * u), Offset(xx * u, yy * u), 1.55f * u)
        fun sheet(x: Int, y: Int, w: Int, h: Int) =
            drawRoundRect(Ink, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(2 * u), style = Stroke(1.55f * u))
        when (mark) {
            0 -> { sheet(4, 4, 7, 16); sheet(14, 4, 6, 16) }
            1 -> { sheet(7, 7, 13, 14); line(4, 16, 4, 3); line(4, 3, 16, 3); line(10, 12, 17, 12); line(10, 16, 17, 16) }
            2 -> { sheet(3, 5, 10, 15); line(10, 12, 21, 12); line(17, 8, 21, 12); line(17, 16, 21, 12) }
            3 -> {
                drawArc(Ink, -145f, 282f, false, Offset(4 * u, 4 * u), Size(16 * u, 16 * u), style = Stroke(1.55f * u))
                line(4, 7, 4, 13); line(4, 13, 10, 13)
            }
            4 -> {
                sheet(3, 4, 18, 16)
                drawCircle(Ink, 2 * u, Offset(8 * u, 9 * u))
                val peaks = Path().apply { moveTo(4 * u, 18 * u); lineTo(12 * u, 12 * u); lineTo(16 * u, 16 * u); lineTo(19 * u, 13 * u) }
                drawPath(peaks, Ink, style = Stroke(1.55f * u))
            }
            5 -> { sheet(4, 4, 16, 16); line(7, 16, 17, 7); line(10, 18, 18, 11) }
            6 -> {
                sheet(5, 11, 14, 10)
                drawArc(Ink, 180f, 180f, false, Offset(8 * u, 4 * u), Size(8 * u, 11 * u), style = Stroke(1.55f * u))
                drawCircle(Ink, 1.4f * u, Offset(12 * u, 16 * u))
            }
            else -> {
                sheet(9, 8, 6, 8)
                line(3, 4, 7, 7); line(3, 8, 7, 7); line(7, 3, 7, 7)
                line(21, 20, 17, 17); line(21, 16, 17, 17); line(17, 21, 17, 17)
            }
        }
    }
}
