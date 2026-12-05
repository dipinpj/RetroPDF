package org.example.project.pdf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.graphics.Brush
import kotlinx.coroutines.isActive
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

private val Mono = FontFamily.Monospace
private val PanelShape = RoundedCornerShape(20.dp)

private val darkToolkitColors = darkColorScheme(
    primary = Color(0xFFE2C38C), onPrimary = Color(0xFF19150E), primaryContainer = Color(0xFF40341F), onPrimaryContainer = Color(0xFFFFE6AC),
    secondary = Color(0xFFCAC2E9), onSecondary = Color(0xFF171422), secondaryContainer = Color(0xFF332D4A), onSecondaryContainer = Color(0xFFE9DFFF),
    tertiary = Color(0xFFA2D9C3), onTertiary = Color(0xFF101A16), tertiaryContainer = Color(0xFF243B36), onTertiaryContainer = Color(0xFFB6E7D4),
    background = Color(0xFF101317), onBackground = Color(0xFFF3EFE8), surface = Color(0xFF1A2026), onSurface = Color(0xFFF3EFE8),
    surfaceVariant = Color(0xFF252C34), onSurfaceVariant = Color(0xFFB8BEC7),
    surfaceContainerLowest = Color(0xFF0D1013), surfaceContainerLow = Color(0xFF1A2026),
    surfaceContainer = Color(0xFF222831), surfaceContainerHigh = Color(0xFF2A323B),
    surfaceContainerHighest = Color(0xFF313943),
    outline = Color(0xFF777E89), outlineVariant = Color(0xFF39424D),
    error = Color(0xFFFFB4AB), onError = Color(0xFF560C0B),
    errorContainer = Color(0xFF482222), onErrorContainer = Color(0xFFFFDAD4),
)

private val lightToolkitColors = lightColorScheme(
    primary = Color(0xFF684615), onPrimary = Color.White, primaryContainer = Color(0xFFF3E3C7),
    onPrimaryContainer = Color(0xFF3D280B), secondary = Color(0xFF5E4F85), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE7FC), onSecondaryContainer = Color(0xFF342553),
    tertiary = Color(0xFF28644E), onTertiary = Color.White, tertiaryContainer = Color(0xFFE1F0E8),
    onTertiaryContainer = Color(0xFF164835), background = Color(0xFFF6F4EE), onBackground = Color(0xFF242523),
    surface = Color(0xFFFFFDFA), onSurface = Color(0xFF242523), surfaceVariant = Color(0xFFEEEAE2),
    onSurfaceVariant = Color(0xFF585954), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFFDFA),
    surfaceContainer = Color(0xFFEFECE5), surfaceContainerHigh = Color(0xFFEAE5DA),
    surfaceContainerHighest = Color(0xFFE2DCD0), outline = Color(0xFF77756D), outlineVariant = Color(0xFFDAD5CA),
    error = Color(0xFF9B302C), onError = Color.White, errorContainer = Color(0xFFFFE4DF), onErrorContainer = Color(0xFF761B18),
)

private enum class ToolkitAppearance(val label: String) { System("System"), Light("Light"), Dark("Dark") }

private val toolkitColors: ColorScheme @Composable get() = MaterialTheme.colorScheme
private val Ink: Color @Composable get() = toolkitColors.onSurface
private val Paper: Color @Composable get() = toolkitColors.background
private val CardPaper: Color @Composable get() = toolkitColors.surface
private val Coral: Color @Composable get() = toolkitColors.primary
private val Gold: Color @Composable get() = toolkitColors.primaryContainer
private val Mint: Color @Composable get() = toolkitColors.tertiaryContainer
private val Plum: Color @Composable get() = toolkitColors.secondaryContainer
private val Peach: Color @Composable get() = toolkitColors.surfaceContainerHigh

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
    initialAppearance: String = "System",
    appearanceChanged: (String, Boolean) -> Unit = { _, _ -> },
) {
    var destination by rememberSaveable { mutableStateOf("home") }
    var seen by rememberSaveable { mutableStateOf(introSeen) }
    var booted by rememberSaveable { mutableStateOf(reducedMotion) }
    val tool = PdfTool.entries.firstOrNull { it.name == destination }
    val goHome = { destination = "home" }
    val showingHome = booted && seen && destination == "home"
    LaunchedEffect(showingHome) { onHomeChanged(showingHome) }
    registerBack(booted && seen && destination != "home", goHome)

    var appearance by rememberSaveable { mutableStateOf(initialAppearance) }
    val activeAppearance = ToolkitAppearance.entries.firstOrNull { it.name == appearance } ?: ToolkitAppearance.System
    val systemDark = isSystemInDarkTheme()
    val dark = when (activeAppearance) {
        ToolkitAppearance.System -> systemDark
        ToolkitAppearance.Light -> false
        ToolkitAppearance.Dark -> true
    }
    SideEffect { appearanceChanged(activeAppearance.name, dark) }

    MaterialTheme(
        colorScheme = if (dark) darkToolkitColors else lightToolkitColors,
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
                            if (tool != PdfTool.Organize) ToolkitBar(destination, openSettings = { destination = "settings" },
                                removeAds = homeSettings?.let { { destination = "removeAds" } }, goHome = goHome)
                            val reveal = remember(destination) { Animatable(if (reducedMotion) 1f else 0f) }
                            LaunchedEffect(destination, reducedMotion) {
                                if (reducedMotion) reveal.snapTo(1f)
                                else reveal.animateTo(1f, tween(240))
                            }
                            Box(Modifier.weight(1f).fillMaxWidth().graphicsLayer {
                                alpha = reveal.value
                                translationY = (1f - reveal.value) * 12.dp.toPx()
                            }) {
                                when {
                                    destination == "home" -> ToolkitHome(reducedMotion, homePdfPicker, homeFooter, { destination = "settings" }) { destination = it.name }
                                    destination == "settings" || destination == "removeAds" -> {
                                        ToolkitWorkspace {
                                            val purchases = destination == "removeAds"
                                            ToolHeading(if (purchases) "Remove ads" else "Settings", "")
                                            if (!purchases) AppearancePanel(activeAppearance) { appearance = it.name }
                                            if (homeSettings != null || openPrivacyOptions != null) RetroPanel {
                                                if (!purchases) Text("Purchases and privacy", style = MaterialTheme.typography.titleMedium)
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
                            val accent = Coral
                            Canvas(Modifier.size(23.dp)) {
                                val w = size.width
                                drawCircle(accent, w * .31f, Offset(w * .5f, w * .37f), style = Stroke(w * .07f))
                                drawPath(Path().apply {
                                    moveTo(w * .3f, w * .61f)
                                    lineTo(w * .27f, w * .94f)
                                    lineTo(w * .5f, w * .81f)
                                    lineTo(w * .73f, w * .94f)
                                    lineTo(w * .7f, w * .61f)
                                }, accent, style = Stroke(w * .07f))
                                drawCircle(accent, w * .09f, Offset(w * .5f, w * .37f))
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

private val homeBorder: Color @Composable get() = toolkitColors.outlineVariant
private val homeMuted: Color @Composable get() = toolkitColors.onSurfaceVariant

private val everydayTools = listOf(
    PdfTool.Split, PdfTool.Merge, PdfTool.Compress, PdfTool.Extract,
    PdfTool.Rotate, PdfTool.Watermark, PdfTool.Protect, PdfTool.Images,
)

private val LocalWideHome = compositionLocalOf { false }

@Composable
private fun AppearancePanel(active: ToolkitAppearance, change: (ToolkitAppearance) -> Unit) {
    RetroPanel {
        Text("Appearance", style = MaterialTheme.typography.titleLarge)
        Text("Choose how the toolkit looks.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ToolkitAppearance.entries.forEachIndexed { index, option ->
                SegmentedButton(active == option, { change(option) },
                    SegmentedButtonDefaults.itemShape(index, ToolkitAppearance.entries.size)) {
                    Text(option.label)
                }
            }
        }
    }
}

private val toolGroups = listOf(
    "Pages" to listOf(PdfTool.Split, PdfTool.Merge, PdfTool.Extract, PdfTool.Rotate, PdfTool.Organize, PdfTool.Layout),
    "Edit and secure" to listOf(PdfTool.Watermark, PdfTool.Stamps, PdfTool.Protect, PdfTool.Security, PdfTool.Forms),
    "Convert and scan" to listOf(PdfTool.Images, PdfTool.Convert, PdfTool.Export, PdfTool.Scan),
    "Optimize and review" to listOf(PdfTool.Compress, PdfTool.Optimize, PdfTool.Inspect, PdfTool.Publishing),
)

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
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val select: (Int) -> Unit = { selected ->
        if (selected != tab) {
            tab = selected
            scope.launch { scroll.scrollTo(0) }
        }
    }
    val colors = MaterialTheme.colorScheme
    val tabReveal = remember(tab) { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(tab, reducedMotion) {
        if (reducedMotion) tabReveal.snapTo(1f)
        else tabReveal.animateTo(1f, tween(180))
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
            .graphicsLayer { alpha = tabReveal.value; translationX = (1f - tabReveal.value) * 10.dp.toPx() }.padding(horizontal = 16.dp, vertical = 16.dp),
            contentAlignment = Alignment.TopCenter) {
            BoxWithConstraints(Modifier.widthIn(max = 1152.dp).fillMaxWidth()) {
                val wide = maxWidth >= 900.dp
                val columns = if (maxWidth >= 820.dp) 3 else if (maxWidth >= 300.dp) 2 else 1
                Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    when (tab) {
                        0 -> {
                            ToolHeading("PDF workspace", "Open a file or choose a tool to get started.")
                            if (wide && pick != null) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp),
                                    verticalAlignment = Alignment.Top) {
                                    Column(Modifier.weight(0.85f)) {
                                        CompositionLocalProvider(LocalWideHome provides true) { HomeCard { pick() } }
                                    }
                                    Column(Modifier.weight(1.45f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        QuickTools(3, reducedMotion, open) { select(1) }
                                    }
                                }
                            } else {
                                pick?.let { HomeCard { it() } }
                                QuickTools(columns, reducedMotion, open) { select(1) }
                            }
                        }
                        1 -> {
                            ToolHeading("All tools", "")
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text("Search tools") }, leadingIcon = { HomeGlyph("search", Modifier.size(20.dp), colors.onSurfaceVariant) })
                            val groups = toolGroups.mapNotNull { (name, entries) ->
                                val matches = entries.filter { it.title.contains(query.trim(), true) || it.description.contains(query.trim(), true) }
                                matches.takeIf { it.isNotEmpty() }?.let { name to it }
                            }
                            if (groups.isEmpty()) RetroPanel {
                                Text("No matching tools", style = MaterialTheme.typography.titleMedium)
                                TextButton({ query = "" }) { Text("Clear search") }
                            }
                            groups.forEach { (name, entries) ->
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(name, style = MaterialTheme.typography.titleLarge)
                                    ToolGrid(entries, columns, reducedMotion, open)
                                }
                            }
                        }
                        else -> {
                            ToolHeading("Current file", "")
                            pick?.let { HomeCard { it() } }
                        }
                    }
                    if (tab == 0) footer?.invoke(wide)
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(colors.background).padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = 520.dp).fillMaxWidth(), shape = RoundedCornerShape(26.dp),
                color = colors.surface, shadowElevation = 4.dp, border = BorderStroke(1.dp, colors.outlineVariant)) {
                Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically) {
                    HomeTab("Home", "home", tab == 0) { select(0) }
                    HomeTab("Tools", "grid", tab == 1) { select(1) }
                    if (pick != null) HomeTab("File", "folder", tab == 2) { select(2) }
                    HomeTab("Settings", "settings", false, settings)
                }
            }
        }
    }
}

@Composable
private fun QuickTools(columns: Int, reducedMotion: Boolean, open: (PdfTool) -> Unit, all: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Common tools", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        TextButton(all) { Text("See all →") }
    }
    ToolGrid(everydayTools, columns, reducedMotion, open)
}

@Composable
private fun ToolGrid(tools: List<PdfTool>, columns: Int, reducedMotion: Boolean, open: (PdfTool) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        tools.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                row.forEach { tool -> ToolCard(tool, reducedMotion, Modifier.weight(1f)) { open(tool) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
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
        Text("Add a PDF", fontFamily = homeSerif(), fontSize = 27.sp, lineHeight = 31.sp)
        Text("Your documents are processed on this device.",
            modifier = if (wide) Modifier else Modifier.widthIn(max = 280.dp), fontFamily = homeSans(), fontSize = 14.sp,
            lineHeight = 19.sp, color = homeMuted, textAlign = if (wide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center)
        Button(onPick, (if (wide) Modifier else Modifier.fillMaxWidth()).heightIn(min = 48.dp), enabled = !checking,
            shape = RoundedCornerShape(10.dp)) {
            if (!wide) {
                HomeGlyph("folder", Modifier.size(20.dp), toolkitColors.onPrimary)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (checking) "Checking PDF…" else "Choose file", fontFamily = homeSans(), fontSize = 15.sp)
        }
        var showLink by rememberSaveable { mutableStateOf(false) }
        TextButton({ showLink = !showLink }, enabled = !checking) {
            Text(if (showLink) "Hide link import" else "Open a PDF link")
        }
        if (showLink) Column((if (wide) Modifier.widthIn(max = 410.dp) else Modifier).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = toolkitColors.surfaceContainer, contentColor = Ink),
                    onClick = {
                    val link = url.trim()
                    invalid = !link.startsWith("https://", ignoreCase = true) || link.length <= 8
                    if (!invalid) onLoad(link)
                }) { Text("Load") }
            }
            Text(if (invalid) "Enter a valid HTTPS link." else "Use a direct HTTPS link.",
                fontFamily = homeMono(), fontSize = 11.sp,
                color = if (invalid) MaterialTheme.colorScheme.error else toolkitColors.onSurfaceVariant)
        }
    }
}

private val PdfTool.glyph: String
    get() = when (this) {
        PdfTool.Split -> "cut"
        PdfTool.Merge -> "layers"
        PdfTool.Extract -> "extract"
        PdfTool.Rotate -> "rotate"
        PdfTool.Publishing -> "publish"
        PdfTool.Inspect -> "search"
        PdfTool.Forms -> "form"
        PdfTool.Scan -> "scan"
        PdfTool.Export -> "download"
        PdfTool.Convert -> "convert"
        PdfTool.Images -> "image"
        PdfTool.Watermark -> "stamp"
        PdfTool.Protect -> "lock"
        PdfTool.Compress -> "compress"
        PdfTool.Organize -> "reorder"
        PdfTool.Security -> "shield"
        PdfTool.Stamps -> "pen"
        PdfTool.Layout -> "layout"
        PdfTool.Optimize -> "settings"
    }

@Composable
private fun ToolCard(tool: PdfTool, reducedMotion: Boolean, modifier: Modifier, open: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed && !reducedMotion) 1f else 0f, spring(0.55f, 550f))
    val index = everydayTools.indexOf(tool)
    val accents = listOf(toolkitColors.primaryContainer to toolkitColors.onPrimaryContainer,
        toolkitColors.tertiaryContainer to toolkitColors.onTertiaryContainer,
        toolkitColors.secondaryContainer to toolkitColors.onSecondaryContainer)
    val (fill, tint) = accents[tool.mark % accents.size]
    Surface(
        onClick = open,
        modifier = modifier.graphicsLayer {
            translationY = press * 2.dp.toPx()
            scaleX = 1f - press * .035f
            scaleY = scaleX
        },
        interactionSource = interaction,
        shape = PanelShape,
        color = CardPaper,
        contentColor = Ink,
        border = BorderStroke(1.dp, homeBorder),
        shadowElevation = if (pressed) 0.dp else 2.dp,
    ) {
        Column(
            Modifier.heightIn(min = 104.dp).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).background(fill, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                    HomeGlyph(tool.glyph, Modifier.size(18.dp), tint)
                }
                HomeGlyph("launch", Modifier.size(15.dp), homeMuted)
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
        shadowElevation = 1.dp,
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun JobProgress(label: String, cancel: (() -> Unit)?) {
    RetroPanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Image(painterResource(Res.drawable.processing_pdf), null, Modifier.size(16.dp))
            Text("Working locally", color = Coral, style = MaterialTheme.typography.labelLarge)
        }
        val reduced = LocalReducedMotion.current
        val sweep = remember { Animatable(0f) }
        LaunchedEffect(reduced) {
            if (!reduced) while (isActive) {
                sweep.snapTo(0f)
                sweep.animateTo(1f, tween(1150, easing = LinearEasing))
            }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            PaperStack(1f, Modifier.size(112.dp), scanning = !reduced, scanPosition = sweep.value)
        }
        Text(label, style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (!LocalReducedMotion.current) LinearProgressIndicator(Modifier.fillMaxWidth())
        cancel?.let {
            OutlinedButton(it, Modifier.fillMaxWidth()) {
                Icon(painterResource(Res.drawable.processing_cancel), null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Cancel")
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
        contentColor = if (error) colors.onErrorContainer else colors.onTertiaryContainer,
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
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(CardPaper, Paper))), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            PaperStack(scan.value, Modifier.size(138.dp), scanning = true)
            Text("PDF Toolkit", style = MaterialTheme.typography.displaySmall, color = Ink)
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
                Row(Modifier.fillMaxWidth().semantics { contentDescription = "Step ${page + 1} of ${introCopy.size}" },
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(introCopy.size) { step ->
                        Box(Modifier.weight(1f).height(3.dp)
                            .background(if (step <= page) Coral else toolkitColors.outlineVariant, RoundedCornerShape(50)))
                    }
                }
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
private fun PaperStack(progress: Float, modifier: Modifier, scanning: Boolean = false, scanPosition: Float = progress) {
    val accent = Coral
    val foreground = Ink
    val background = Paper
    val lineColor = toolkitColors.outline
    Canvas(modifier) {
        val u = size.minDimension / 100f
        val x = (size.width - 54 * u) / 2
        val y = (size.height - 68 * u) / 2
        val offset = (1f - progress) * 11 * u
        val paperSize = Size(54 * u, 68 * u)
        val radius = CornerRadius(5 * u)
        drawRoundRect(Color(0xFF131522), Offset(x + 9 * u, y + 12 * u), paperSize, radius)
        rotate(16f + (1 - progress) * 9f) {
            drawRoundRect(accent.copy(alpha = .55f), Offset(x + 10 * u, y + 3 * u), paperSize, radius)
            drawRoundRect(foreground, Offset(x + 10 * u, y + 3 * u), paperSize, radius, style = Stroke(2 * u))
        }
        rotate(-10f) {
            val origin = Offset(x - 4 * u, y - offset)
            drawRoundRect(Color(0xFFF2E9D6), origin, paperSize, radius)
            drawRoundRect(background, origin, paperSize, radius, style = Stroke(2 * u))
            drawRoundRect(accent, origin + Offset(10 * u, 13 * u), Size(20 * u, 9 * u), CornerRadius(2 * u))
            repeat(3) { line ->
                val l = origin + Offset(10 * u, (35 + line * 8) * u)
                drawLine(lineColor, l, l + Offset((34 - line * 5) * u, 0f), 2 * u)
            }
        }
        if (scanning) {
            val scan = scanPosition.coerceIn(0f, 1f)
            val stripe = y - 6 * u + 80 * u * scan
            drawRect(accent, Offset(x - 13 * u, stripe), Size(80 * u, 2 * u))
        }
    }
}

@Composable
private fun HomeCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = CardPaper,
        shadowElevation = 6.dp, border = BorderStroke(1.dp, homeBorder)) {
        Column(Modifier.background(Brush.linearGradient(listOf(toolkitColors.surfaceContainerHigh, CardPaper, Paper)))
            .padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun HomeTab(label: String, icon: String, selected: Boolean, select: () -> Unit) {
    val tint = if (selected) toolkitColors.onPrimaryContainer else homeMuted
    Column(Modifier.widthIn(min = 60.dp).heightIn(min = 48.dp)
        .selectable(selected, role = Role.Tab, onClick = select).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(width = 44.dp, height = 27.dp)
            .background(if (selected) Gold else Color.Transparent, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center) {
            HomeGlyph(icon, Modifier.size(18.dp), tint)
        }
        Spacer(Modifier.height(2.dp))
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
            "launch" -> { poly(6, 18, 18, 6); poly(10, 6, 18, 6, 18, 14) }
            "reorder" -> { poly(5, 4, 5, 19); poly(2, 7, 5, 4, 8, 7); poly(12, 6, 22, 6); poly(12, 12, 20, 12); poly(12, 18, 18, 18) }
            "layout" -> { box(3, 3, 18, 18); poly(10, 3, 10, 21); poly(10, 10, 21, 10) }
            "convert" -> { poly(4, 8, 18, 8, 14, 4); poly(18, 8, 14, 12); poly(20, 16, 6, 16, 10, 12); poly(6, 16, 10, 20) }
            "download" -> { poly(12, 3, 12, 15); poly(7, 10, 12, 15, 17, 10); poly(4, 16, 4, 21, 20, 21, 20, 16) }
            "scan" -> { poly(8, 3, 3, 3, 3, 8); poly(16, 3, 21, 3, 21, 8); poly(3, 16, 3, 21, 8, 21); poly(21, 16, 21, 21, 16, 21); poly(3, 12, 21, 12) }
            "form" -> { box(4, 3, 16, 18); poly(7, 8, 10, 8); poly(12, 8, 17, 8); poly(7, 13, 10, 13); poly(12, 13, 17, 13); poly(7, 17, 17, 17) }
            "publish" -> { box(4, 5, 16, 16); poly(8, 12, 12, 8, 16, 12); poly(12, 8, 12, 17) }
            "pen" -> { poly(4, 20, 5, 15, 16, 4, 20, 8, 9, 19, 4, 20); poly(13, 7, 17, 11) }
            "search" -> { ring(10, 10, 6f); poly(15, 15, 21, 21) }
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
