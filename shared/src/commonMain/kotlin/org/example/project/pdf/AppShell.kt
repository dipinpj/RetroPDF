package org.example.project.pdf

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/*
 * App shell: welcome, Home (file + searchable tools), Settings, link import, and every
 * tool screen. Screens slide in the direction of travel, and a tool's icon morphs from
 * its Home tile into the tool's heading.
 */

private const val Welcome = "welcome"
private const val Home = "home"
private const val Settings = "settings"
private const val RemoveAds = "removeAds"
private const val Link = "link"

private fun depth(destination: String) = when (destination) {
    Welcome -> 0
    Home -> 1
    else -> 2
}

@OptIn(ExperimentalSharedTransitionApi::class)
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
    linkImport: (@Composable (done: () -> Unit) -> Unit)? = null,
) {
    var destination by rememberSaveable { mutableStateOf(if (introSeen) Home else Welcome) }
    val goHome = { destination = Home }
    LaunchedEffect(destination == Home) { onHomeChanged(destination == Home) }
    registerBack(destination != Home && destination != Welcome, goHome)

    var appearance by rememberSaveable { mutableStateOf(initialAppearance) }
    val active = ToolkitAppearance.entries.firstOrNull { it.name == appearance } ?: ToolkitAppearance.System
    val systemDark = isSystemInDarkTheme()
    val dark = when (active) {
        ToolkitAppearance.System -> systemDark
        ToolkitAppearance.Light -> false
        ToolkitAppearance.Dark -> true
    }
    SideEffect { appearanceChanged(active.name, dark) }

    ToolkitTheme(dark, reducedMotion) {
        CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground) {
                SharedTransitionLayout(Modifier.fillMaxSize().safeDrawingPadding()) {
                    AnimatedContent(
                        destination,
                        Modifier.fillMaxSize(),
                        transitionSpec = { navigationTransition(reducedMotion) },
                        label = "navigation",
                    ) { target ->
                        CompositionLocalProvider(
                            LocalSharedScope provides this@SharedTransitionLayout,
                            LocalNavScope provides this,
                        ) {
                            val tool = PdfTool.entries.firstOrNull { it.name == target }
                            when {
                                target == Welcome -> WelcomeScreen(reducedMotion) {
                                    completeIntro()
                                    destination = Home
                                }
                                target == Settings || target == RemoveAds -> SettingsScreen(
                                    purchasesOnly = target == RemoveAds,
                                    active = active,
                                    change = { appearance = it.name },
                                    homeSettings = homeSettings,
                                    openPrivacyOptions = openPrivacyOptions,
                                    back = goHome,
                                )
                                target == Link && linkImport != null -> Column(Modifier.fillMaxSize()) {
                                    ToolTopBar(goHome)
                                    Box(Modifier.weight(1f).fillMaxWidth()) { linkImport(goHome) }
                                }
                                tool != null -> Column(Modifier.fillMaxSize()) {
                                    if (tool != PdfTool.Organize) ToolTopBar(goHome)
                                    Box(Modifier.weight(1f).fillMaxWidth()) {
                                        CompositionLocalProvider(
                                            LocalCurrentTool provides tool,
                                            LocalCompletedExportHome provides {
                                                goHome()
                                                onCompletedExportHome?.invoke()
                                            },
                                            LocalContinueAtHome provides goHome,
                                        ) {
                                            key(tool) {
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
                                else -> HomeScreen(
                                    pick = homePdfPicker,
                                    footer = homeFooter,
                                    linkAvailable = linkImport != null,
                                    dark = dark,
                                    toggleTheme = {
                                        appearance = (if (dark) ToolkitAppearance.Light else ToolkitAppearance.Dark).name
                                    },
                                    openSettings = { destination = Settings },
                                    open = { destination = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Forward moves slide in from the right; going back reverses it. */
private fun AnimatedContentTransitionScope<String>.navigationTransition(reduced: Boolean): ContentTransform {
    if (reduced) return fadeIn(tween(120)) togetherWith fadeOut(tween(120))
    val forward = depth(targetState) >= depth(initialState)
    val direction = if (forward) 1 else -1
    val slide = spring(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)
    val enter = slideInHorizontally(slide) { width -> direction * width / 5 } + fadeIn(tween(260, delayMillis = 50))
    val exit = slideOutHorizontally(slide) { width -> -direction * width / 9 } + fadeOut(tween(170))
    return (enter togetherWith exit).apply {
        targetContentZIndex = if (forward) 1f else 0f
    } using SizeTransform(clip = false)
}

/* ---------- Home ---------- */

@Composable
private fun HomeScreen(
    pick: (@Composable () -> Unit)?,
    footer: (@Composable (Boolean) -> Unit)?,
    linkAvailable: Boolean,
    dark: Boolean,
    toggleTheme: () -> Unit,
    openSettings: () -> Unit,
    open: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember(query, linkAvailable) {
        searchCatalog(query, if (linkAvailable) listOf(OpenFromLink) else emptyList())
    }
    val searching = query.isNotBlank()
    val reduced = LocalReducedMotion.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = when {
            maxWidth >= 1000.dp -> 4
            maxWidth >= 640.dp -> 3
            else -> 2
        }
        val wide = maxWidth >= 900.dp
        val side = ((maxWidth - 1160.dp) / 2).coerceAtLeast(16.dp)
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = side, end = side, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "bar", span = { GridItemSpan(maxLineSpan) }) { HomeBar(dark, toggleTheme, openSettings) }
            if (pick != null) item(key = "file", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { pick() }
            }
            item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
                SearchField(query, { query = it }, "Search tools and actions", Modifier.padding(top = 8.dp))
            }
            if (searching) {
                if (results.isEmpty()) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { NoResults(query) { query = "" } }
                } else {
                    items(results, key = { "result-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { action ->
                        ActionRow(
                            action, subtitleFor(action), { open(action.destination) },
                            if (reduced) Modifier else Modifier.animateItem(),
                        )
                    }
                }
            } else {
                ToolCategory.entries.forEach { category ->
                    item(key = "section-${category.name}", span = { GridItemSpan(maxLineSpan) }) {
                        SectionLabel(category.label, if (reduced) Modifier else Modifier.animateItem())
                    }
                    items(PdfTool.entries.filter { it.category == category }, key = { it.name }) { tool ->
                        ToolTile(tool, { open(tool.name) }, if (reduced) Modifier else Modifier.animateItem())
                    }
                    if (category == ToolCategory.Convert && linkAvailable) item(key = "link-tile") {
                        ActionTile(OpenFromLink, "Download a PDF by URL", { open(Link) },
                            if (reduced) Modifier else Modifier.animateItem())
                    }
                }
            }
            footer?.let { content -> item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { content(wide) } }
        }
    }
}

private fun subtitleFor(action: CatalogAction): String? {
    val tool = PdfTool.entries.firstOrNull { it.name == action.destination } ?: return "Download a PDF by URL"
    return if (tool.title == action.title) tool.description else tool.title
}

@Composable
private fun HomeBar(dark: Boolean, toggleTheme: () -> Unit, openSettings: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BrandMark()
        Text("PDF Toolkit", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        Box {
            AnimatedContent(
                dark,
                transitionSpec = {
                    (fadeIn(tween(200)) + scaleIn(spring(0.6f, 500f), 0.6f)) togetherWith
                        (fadeOut(tween(120)) + scaleOut(tween(120), 0.6f))
                },
                label = "theme-toggle",
            ) { isDark ->
                RoundIconButton(
                    if (isDark) ToolkitIcons.Sun else ToolkitIcons.Moon,
                    if (isDark) "Switch to light mode" else "Switch to dark mode",
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        toggleTheme()
                    },
                )
            }
        }
        RoundIconButton(ToolkitIcons.Settings, "Settings", openSettings)
    }
}

@Composable
private fun NoResults(query: String, clear: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 40.dp).enterReveal(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(ToolkitIcons.Search, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("No actions match “${query.trim()}”", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        TextButton(clear) { Text("Clear search") }
    }
}

/* ---------- Settings ---------- */

@Composable
private fun SettingsScreen(
    purchasesOnly: Boolean,
    active: ToolkitAppearance,
    change: (ToolkitAppearance) -> Unit,
    homeSettings: (@Composable () -> Unit)?,
    openPrivacyOptions: (() -> Unit)?,
    back: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ToolTopBar(back)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            ToolkitWorkspace {
                ToolHeading(if (purchasesOnly) "Remove ads" else "Settings", "")
                if (!purchasesOnly) {
                    SectionLabel("Appearance")
                    AppearancePicker(active, change)
                }
                if (homeSettings != null) {
                    if (!purchasesOnly) SectionLabel("Purchases")
                    RetroPanel { homeSettings() }
                }
                openPrivacyOptions?.let { SettingsRow(ToolkitIcons.Shield, "Ad privacy choices", it) }
                if (!purchasesOnly) {
                    SectionLabel("Privacy")
                    RetroPanel {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconTile(ToolkitIcons.Shield, categoryTint(ToolCategory.Convert), 40.dp)
                            Text("Files are processed on this device and never uploaded.",
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearancePicker(active: ToolkitAppearance, change: (ToolkitAppearance) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ToolkitAppearance.entries.forEach { option ->
            val selected = option == active
            val colors = MaterialTheme.colorScheme
            val container by animateColorAsState(if (selected) colors.secondaryContainer else colors.surface, label = "option")
            val content by animateColorAsState(if (selected) colors.onSecondaryContainer else colors.onSurface, label = "option-text")
            val edge by animateColorAsState(if (selected) colors.secondary else colors.outlineVariant, label = "option-edge")
            val interaction = remember { MutableInteractionSource() }
            Surface(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    change(option)
                },
                modifier = Modifier.weight(1f).pressScale(interaction),
                shape = MaterialTheme.shapes.large,
                color = container,
                contentColor = content,
                border = BorderStroke(if (selected) 1.5.dp else 1.dp, edge),
                interactionSource = interaction,
            ) {
                Column(
                    Modifier.padding(vertical = 18.dp).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        when (option) {
                            ToolkitAppearance.System -> ToolkitIcons.Auto
                            ToolkitAppearance.Light -> ToolkitIcons.Sun
                            ToolkitAppearance.Dark -> ToolkitIcons.Moon
                        },
                        null, Modifier.size(24.dp),
                    )
                    Text(option.label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun SettingsRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick, modifier = Modifier.fillMaxWidth().pressScale(interaction, 0.98f),
        shape = MaterialTheme.shapes.large, color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant), interactionSource = interaction,
    ) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(ToolkitIcons.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        }
    }
}

/* ---------- Welcome ---------- */

@Composable
private fun WelcomeScreen(reduced: Boolean, start: () -> Unit) {
    val fan = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduced) {
            delay(150)
            fan.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 200f))
        }
    }
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) { PageFan(fan.value) }
            Spacer(Modifier.height(36.dp))
            Text(
                "Every PDF tool.\nNo uploads.",
                Modifier.fillMaxWidth().enterReveal(offset = 18.dp),
                style = MaterialTheme.typography.displaySmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "Edit, convert, sign and scan, right on your device.",
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(40.dp))
            Button(start, Modifier.fillMaxWidth().height(56.dp)) {
                Text("Get started", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(10.dp))
                Icon(ToolkitIcons.ArrowRight, null, Modifier.size(20.dp))
            }
        }
    }
}

/** Three pages fan out from a stack, each showing a tool category. */
@Composable
private fun PageFan(progress: Float) {
    val cards = listOf(
        Triple(-1, ToolkitIcons.Merge, ToolCategory.Organize),
        Triple(1, ToolkitIcons.Lock, ToolCategory.Protect),
        Triple(0, ToolkitIcons.File, null),
    )
    cards.forEach { (side, icon, category) ->
        Surface(
            Modifier.size(128.dp, 166.dp).graphicsLayer {
                rotationZ = side * 13f * progress
                translationX = side * 74.dp.toPx() * progress
                translationY = if (side == 0) 0f else 14.dp.toPx() * progress
            },
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = if (side == 0) 14.dp else 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (category == null) BrandMark(30.dp) else IconTile(icon, categoryTint(category), 30.dp)
                Spacer(Modifier.height(4.dp))
                listOf(1f, 0.85f, 0.95f, 0.6f).forEach { fraction ->
                    Box(
                        Modifier.fillMaxWidth(fraction).height(6.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(3.dp)),
                    )
                }
            }
        }
    }
}
