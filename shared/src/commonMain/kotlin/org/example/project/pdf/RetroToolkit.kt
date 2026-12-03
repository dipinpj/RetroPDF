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
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import kotlinproject.shared.generated.resources.Res
import kotlinproject.shared.generated.resources.home_serif
import kotlinproject.shared.generated.resources.home_sans
import kotlinproject.shared.generated.resources.home_mono
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.painterResource
import androidx.compose.foundation.Image
import kotlinproject.shared.generated.resources.processing_pdf
import kotlinproject.shared.generated.resources.processing_cancel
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val Ink = Color(0xFF232433)
private val Paper = Color(0xFFF8F2E7)
private val CardPaper = Color(0xFFFFFCF5)
private val Peach = Color(0xFFFFD0B8)
private val Plum = Color(0xFFE4DDF8)
private val Mint = Color(0xFFD9E8C9)
private val Gold = Color(0xFFF4DE9D)
private val Coral = Color(0xFF8F392B)
private val Rule = Color(0xFF8B8180)
private val Mono = FontFamily.Monospace
private val PanelShape = RoundedCornerShape(15.dp)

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

@Composable
private fun toolkitTypography(): Typography {
    val serif = homeSerif()
    val sans = homeSans()
    val defaults = Typography()
    return defaults.copy(
        displayMedium = TextStyle(fontFamily = serif, fontSize = 44.sp, lineHeight = 48.sp),
        displaySmall = TextStyle(fontFamily = serif, fontSize = 36.sp, lineHeight = 42.sp),
        headlineMedium = TextStyle(fontFamily = serif, fontSize = 30.sp, lineHeight = 35.sp),
        titleLarge = TextStyle(fontFamily = serif, fontSize = 22.sp, lineHeight = 28.sp),
        titleMedium = defaults.titleMedium.copy(fontFamily = sans, fontWeight = FontWeight.SemiBold),
        titleSmall = defaults.titleSmall.copy(fontFamily = sans, fontWeight = FontWeight.SemiBold),
        bodyLarge = defaults.bodyLarge.copy(fontFamily = sans),
        bodyMedium = defaults.bodyMedium.copy(fontFamily = sans, fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = defaults.bodySmall.copy(fontFamily = sans, fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = defaults.labelLarge.copy(fontFamily = sans, fontWeight = FontWeight.SemiBold),
        labelMedium = defaults.labelMedium.copy(fontFamily = sans),
        labelSmall = defaults.labelSmall.copy(fontFamily = sans),
    )
}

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
        typography = toolkitTypography(),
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
                            ToolkitBar(destination, openSettings = { destination = "settings" },
                                removeAds = homeSettings?.let { { destination = "removeAds" } }, goHome = goHome)
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                when {
                                    destination == "home" -> ToolkitHome(reducedMotion, homePdfPicker, homeFooter, { destination = "settings" }) { destination = it.name }
                                    destination == "settings" || destination == "removeAds" -> {
                                        ToolkitWorkspace {
                                            ToolHeading(if (destination == "removeAds") "Remove ads" else "Settings", if (homeSettings != null) "Manage purchases and ad privacy." else "PDF tools that run on your device.")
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
private fun ToolkitBar(destination: String, openSettings: (() -> Unit)?, removeAds: (() -> Unit)?, goHome: () -> Unit) {
    Surface(color = Paper, contentColor = Ink, shadowElevation = 0.dp) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(
                Modifier.widthIn(max = 1136.dp).fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 64.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (destination == "home") {
                    Surface(shape = RoundedCornerShape(10.dp), color = CardPaper,
                        border = BorderStroke(1.dp, toolkitColors.outlineVariant), shadowElevation = 2.dp) {
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            HomeGlyph("document", Modifier.size(22.dp), Coral)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Offline PDF", fontFamily = homeSerif(), fontSize = 20.sp, lineHeight = 24.sp)
                        Text("On-device toolkit", fontFamily = homeMono(), fontSize = 12.sp, color = homeMuted)
                    }
                    removeAds?.let { open ->
                        IconButton(onClick = open, modifier = Modifier.semantics { contentDescription = "Remove ads" }) {
                            Canvas(Modifier.size(23.dp)) {
                                val w = size.width
                                drawCircle(Coral, w * .31f, Offset(w * .5f, w * .37f), style = Stroke(w * .07f))
                                drawPath(Path().apply {
                                    moveTo(w * .3f, w * .61f)
                                    lineTo(w * .27f, w * .94f)
                                    lineTo(w * .5f, w * .81f)
                                    lineTo(w * .73f, w * .94f)
                                    lineTo(w * .7f, w * .61f)
                                }, Coral, style = Stroke(w * .07f))
                                drawCircle(Coral, w * .09f, Offset(w * .5f, w * .37f))
                            }
                        }
                    }
                    openSettings?.let {
                        IconButton(onClick = it) {
                            HomeGlyph("settings", Modifier.size(22.dp).semantics { contentDescription = "Settings" }, homeMuted)
                        }
                    }
                } else {
                    TextButton(goHome) { Text("‹  All tools") }
                    Text("PDF Toolkit", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun homeSerif() = FontFamily(Font(Res.font.home_serif))

@Composable
private fun homeSans() = FontFamily(Font(Res.font.home_sans))

@Composable
internal fun homeMono() = FontFamily(Font(Res.font.home_mono))

private val homeBorder = Color(0xFF81766B).copy(alpha = .30f)
private val homeMuted = Color(0xFF59534F)
private val homeTileShape = RoundedCornerShape(14.dp)

private val everydayTools = listOf(
    PdfTool.Split, PdfTool.Merge, PdfTool.Compress, PdfTool.Extract,
    PdfTool.Rotate, PdfTool.Watermark, PdfTool.Protect, PdfTool.Images,
)

private val LocalWideHome = compositionLocalOf { false }

@Composable
private fun ToolkitHome(
    reducedMotion: Boolean,
    pick: (@Composable () -> Unit)?,
    footer: (@Composable (Boolean) -> Unit)?,
    settings: () -> Unit,
    open: (PdfTool) -> Unit,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var allTools by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var files by rememberSaveable { mutableStateOf(false) }
    val showTools: (Boolean) -> Unit = { show ->
        allTools = show
        files = false
        query = ""
        scope.launch {
            if (reducedMotion) scroll.scrollTo(0) else scroll.animateScrollTo(0)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            BoxWithConstraints(Modifier.widthIn(max = 1100.dp).fillMaxWidth()) {
                val columns = when {
                    maxWidth >= 900.dp -> 4
                    maxWidth >= 300.dp -> 2
                    else -> 1
                }
                val large = maxWidth >= 650.dp
                val search = query.trim()
                val tools = if (allTools) {
                    PdfTool.entries.filter {
                        it.title.contains(search, ignoreCase = true) ||
                            it.description.contains(search, ignoreCase = true)
                    }
                } else everydayTools
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (!allTools) {
                        Surface(
                            shape = PanelShape,
                            color = Color(0xFFDCE8D7),
                            contentColor = Color(0xFF185743),
                            border = BorderStroke(1.dp, Color(0xFFA6BFAE)),
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HomeGlyph("shield", Modifier.size(20.dp), Color(0xFF286247))
                                Text("100% Local & Private — Your PDFs never leave your device. All editing happens offline.",
                                    fontFamily = homeSans(), fontSize = 13.sp, lineHeight = 18.sp)
                            }
                        }
                        pick?.let { CompositionLocalProvider(LocalWideHome provides large) { HomeCard { it() } } }
                        if (!files && !large) Spacer(Modifier.height(16.dp))
                    }
                    if (!files) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(if (allTools) "All Tools" else "Everyday Tools",
                                Modifier.weight(1f), fontFamily = homeSerif(), fontSize = 22.sp, lineHeight = 28.sp)
                            if (!allTools) Text("${everydayTools.size} tools", fontFamily = homeMono(), fontSize = 12.sp, color = homeMuted)
                            if (allTools) {
                                TextButton(onClick = { showTools(false) }) { Text("Home") }
                            }
                        }
                        if (allTools) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Find a PDF tool") },
                                singleLine = true,
                            )
                            if (tools.isEmpty()) {
                                Text("No tools match your search.")
                                TextButton(onClick = { query = "" }) { Text("Clear search") }
                            }
                        }
                        for (row in tools.chunked(columns)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                for (tool in row) {
                                    ToolCard(tool, reducedMotion, Modifier.weight(1f), compact = large) { open(tool) }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        if (!allTools) {
                            Spacer(Modifier.height(8.dp))
                            Surface(onClick = { showTools(true) }, modifier = Modifier.fillMaxWidth(),
                                shape = homeTileShape, color = CardPaper, shadowElevation = 2.dp,
                                border = BorderStroke(1.dp, homeBorder)) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    HomeIconTile("grid", Color(0xFFEFE0D3), Coral)
                                    Text("View All Tools", Modifier.weight(1f), fontFamily = homeSans(),
                                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    HomeGlyph("down", Modifier.size(18.dp), Ink)
                                }
                            }
                        }
                    }
                    if (!files) footer?.invoke(large)
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
        HorizontalDivider(color = homeBorder)
        Row(Modifier.fillMaxWidth().background(CardPaper).heightIn(min = 64.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            HomeTab("Home", "home", !allTools && !files) { showTools(false) }
            HomeTab("All Tools", "grid", allTools) { showTools(true) }
            if (pick != null) HomeTab("Files", "folder", files) { showTools(false); files = true }
            HomeTab("Settings", "settings", false, settings)
        }
    }
}


@Composable
internal fun HomePdfPicker(onPick: () -> Unit, onLoad: (String) -> Unit, checking: Boolean = false) {
    var url by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val wide = LocalWideHome.current
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!wide) Box(Modifier.size(48.dp).background(Peach, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center) {
            HomeGlyph("add", Modifier.size(26.dp), Coral)
        }
        Text("Open a PDF", fontFamily = homeSerif(), fontSize = 22.sp, lineHeight = 28.sp)
        Text("Select a file from your device to split, merge, compress, or edit.",
            modifier = if (wide) Modifier else Modifier.widthIn(max = 280.dp), fontFamily = homeSans(), fontSize = 14.sp,
            lineHeight = 19.sp, color = homeMuted, textAlign = if (wide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center)
        Button(onPick, (if (wide) Modifier else Modifier.fillMaxWidth()).heightIn(min = 48.dp), enabled = !checking,
            shape = RoundedCornerShape(10.dp)) {
            if (!wide) {
                HomeGlyph("folder", Modifier.size(20.dp), Color.White)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (checking) "Checking PDF…" else "Pick PDF File", fontFamily = homeSans(), fontSize = 15.sp)
        }
        if (!wide) HorizontalDivider()
        Column((if (wide) Modifier.widthIn(max = 410.dp) else Modifier).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("LOAD FROM URL", fontFamily = homeMono(), fontSize = 12.sp, color = homeMuted)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicTextField(url, { url = it; invalid = false },
                    Modifier.weight(1f).heightIn(min = 44.dp)
                        .background(Paper, RoundedCornerShape(10.dp))
                        .border(1.dp, if (invalid) MaterialTheme.colorScheme.error else homeBorder, RoundedCornerShape(10.dp))
                        .semantics { contentDescription = "PDF link" },
                    singleLine = true, enabled = !checking, cursorBrush = SolidColor(Coral),
                    textStyle = TextStyle(color = Ink, fontFamily = homeSans(), fontSize = 14.sp),
                    decorationBox = { inner ->
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.CenterStart) {
                            if (url.isEmpty()) Text("https://example.com/document.pdf", maxLines = 1,
                                fontFamily = homeSans(), fontSize = 14.sp, color = homeMuted.copy(alpha = .75f))
                            inner()
                        }
                    })
                OutlinedButton(enabled = !checking, shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, homeBorder),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFFEFE0D3), contentColor = Ink),
                    onClick = {
                    val link = url.trim()
                    invalid = !link.startsWith("https://", ignoreCase = true) || link.length <= 8
                    if (!invalid) onLoad(link)
                }) { Text("Load") }
            }
            Text(if (invalid) "Enter a valid HTTPS link." else "Enter a valid PDF link to load",
                fontFamily = homeMono(), fontSize = 11.sp,
                color = if (invalid) MaterialTheme.colorScheme.error else toolkitColors.onSurfaceVariant)
        }
    }
}

@Composable
private fun ToolCard(tool: PdfTool, reducedMotion: Boolean, modifier: Modifier, compact: Boolean, open: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed && !reducedMotion) 1f else 0f, spring(0.55f, 550f))
    val index = everydayTools.indexOf(tool)
    val color = listOf(Peach, Mint, Plum, Gold)[if (index < 0) tool.mark % 4 else listOf(0, 1, 2, 3, 1, 0, 2, 3)[index]]
    Surface(
        onClick = open,
        modifier = modifier.graphicsLayer {
            translationY = press * 3.dp.toPx()
        },
        interactionSource = interaction,
        shape = PanelShape,
        color = CardPaper,
        contentColor = Ink,
        border = BorderStroke(1.dp, Color(0xFFC6BAAC)),
        shadowElevation = 2.dp,
    ) {
        Column(
            Modifier.heightIn(min = if (compact) 70.dp else 117.dp).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!compact) Box(Modifier.size(36.dp).background(color, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                if (index < 0) ToolGlyph(tool.mark, Modifier.size(20.dp))
                else HomeGlyph(listOf("cut", "layers", "compress", "extract", "rotate", "stamp", "lock", "image")[index],
                    Modifier.size(20.dp), Ink)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (index < 0) tool.title else listOf("Split PDF", "Merge PDFs", "Compress PDF", "Extract Pages",
                    "Rotate PDF", "Watermark", "Protect PDF", "Image to PDF")[index],
                    fontFamily = homeSans(), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp)
                Text(if (index < 0) tool.description else listOf("Separate pages or ranges", "Combine multiple files",
                    "Reduce file size", "Save selected pages", "Fix page orientation", "Add text or image",
                    "Add password & lock", "Convert photos to PDF")[index],
                    fontFamily = homeSans(), fontSize = 12.sp, lineHeight = 16.sp, color = homeMuted)
            }
        }
    }
}

@Composable
internal fun ToolkitWorkspace(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 700.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

@Composable
internal fun ToolHeading(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        if (description.isNotBlank()) Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun RetroPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = PanelShape,
        color = CardPaper,
        border = BorderStroke(1.dp, toolkitColors.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun JobProgress(label: String, cancel: (() -> Unit)?) {
    RetroPanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Image(painterResource(Res.drawable.processing_pdf), null, Modifier.size(16.dp))
            Text("Processing on this device", color = Coral, style = MaterialTheme.typography.labelLarge)
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            PaperStack(if (LocalReducedMotion.current) 1f else .72f, Modifier.size(112.dp))
        }
        Text(label, style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (!LocalReducedMotion.current) LinearProgressIndicator(Modifier.fillMaxWidth())
        cancel?.let {
            OutlinedButton(it, Modifier.fillMaxWidth()) {
                Image(painterResource(Res.drawable.processing_cancel), null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Cancel operation")
            }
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

@Composable
private fun HomeCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = homeTileShape, color = CardPaper,
        shadowElevation = 2.dp, border = BorderStroke(1.dp, homeBorder)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun HomeIconTile(icon: String, fill: Color, ink: Color) {
    Box(Modifier.size(36.dp).background(fill, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center) { HomeGlyph(icon, Modifier.size(20.dp), ink) }
}

@Composable
private fun HomeTab(label: String, icon: String, selected: Boolean, select: () -> Unit) {
    val tint = if (selected) Coral else homeMuted
    Column(Modifier.widthIn(min = 60.dp).heightIn(min = 48.dp)
        .selectable(selected, role = Role.Tab, onClick = select).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        HomeGlyph(icon, Modifier.size(23.dp), tint)
        Spacer(Modifier.height(4.dp))
        Text(label, fontFamily = homeSans(), fontSize = 12.sp, color = tint)
    }
}

@Composable
private fun HomeGlyph(icon: String, modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val u = size.minDimension / 24
        val stroke = Stroke(1.8f * u)
        fun poly(vararg coordinates: Int) {
            val path = Path().apply {
                moveTo(coordinates[0] * u, coordinates[1] * u)
                for (i in 2 until coordinates.size step 2) lineTo(coordinates[i] * u, coordinates[i + 1] * u)
            }
            drawPath(path, color, style = stroke)
        }
        fun box(x: Int, y: Int, w: Int, h: Int) =
            drawRect(color, Offset(x * u, y * u), Size(w * u, h * u), style = stroke)
        fun ring(x: Int, y: Int, r: Float) =
            drawCircle(color, r * u, Offset(x * u, y * u), style = stroke)
        when (icon) {
            "document", "add", "extract" -> {
                poly(6, 22, 5, 22, 5, 3, 14, 3, 19, 8, 19, 15)
                poly(14, 3, 14, 8, 19, 8)
                if (icon != "extract") poly(19, 15, 19, 22, 6, 22)
                when (icon) {
                    "add" -> { poly(9, 14, 15, 14); poly(12, 11, 12, 17) }
                    "extract" -> { poly(17, 18, 22, 22); poly(17, 22, 17, 18, 21, 18) }
                    else -> { poly(8, 12, 16, 12); poly(8, 16, 16, 16) }
                }
            }
            "folder" -> { poly(3, 20, 3, 5, 9, 5, 12, 8, 21, 8, 21, 11); poly(3, 20, 7, 11, 23, 11, 19, 20, 3, 20) }
            "shield" -> { poly(12, 3, 20, 6, 20, 12, 17, 17, 12, 21, 7, 17, 4, 12, 4, 6, 12, 3); poly(8, 11, 11, 14, 16, 9) }
            "home" -> { poly(2, 11, 12, 3, 22, 11); poly(5, 10, 5, 21, 10, 21, 10, 14, 14, 14, 14, 21, 19, 21, 19, 10) }
            "grid" -> for (x in listOf(4, 14)) for (y in listOf(4, 14)) box(x, y, 6, 6)
            "settings" -> { poly(3,6,21,6); poly(3,12,21,12); poly(3,18,21,18); poly(8,3,8,9); poly(16,9,16,15); poly(10,15,10,21) }
            "cut" -> { ring(6, 7, 3f); ring(6, 17, 3f); poly(8, 9, 21, 21); poly(8, 15, 21, 3) }
            "layers" -> { poly(3, 10, 12, 3, 21, 10, 12, 17, 3, 10); poly(3, 15, 12, 22, 21, 15) }
            "compress" -> { poly(4, 10, 20, 10); poly(4, 14, 20, 14); poly(12, 1, 12, 7); poly(8, 4, 12, 8, 16, 4); poly(12, 23, 12, 17); poly(8, 20, 12, 16, 16, 20) }
            "rotate" -> { drawArc(color, -65f, 300f, false, Offset(4*u, 4*u), Size(16*u, 16*u), style = stroke); poly(11, 1, 15, 5, 11, 8) }
            "stamp" -> { box(3, 5, 18, 14); box(10, 11, 7, 4) }
            "lock" -> { box(5, 10, 14, 11); drawArc(color, 180f, 180f, false, Offset(8*u, 3*u), Size(8*u, 13*u), style = stroke); poly(9, 15, 15, 15); poly(12, 12, 12, 18) }
            "image" -> { poly(3, 8, 3, 21, 17, 21); box(7, 3, 14, 14); poly(8, 14, 12, 10, 15, 13, 18, 9, 20, 12) }
            "down" -> poly(5, 9, 12, 16, 19, 9)
        }
    }
}
