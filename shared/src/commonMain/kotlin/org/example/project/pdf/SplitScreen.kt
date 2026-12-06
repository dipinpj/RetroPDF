package org.example.project.pdf

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal enum class SinglePdfTool(val title: String, val mode: String) {
    Split("Split PDF", "split"),
    Organize("Organize pages", "organize"),
    Layout("Page layout", "layout"),
    Stamps("Stamps & annotations", "stamps"),
    Optimize("Optimize & inspect", "optimize"),
    Extract("Extract pages", "extract"),
    Rotate("Rotate PDF", "rotate"),
    Watermark("Watermark PDF", "watermark"),
    Protect("Protect PDF", "protect"),
    Security("Redact & sign", "security"),
    Compress("Compress PDF", "compress"),
}

internal val SinglePdfTool.exportAction: String get() = when (this) {
    SinglePdfTool.Split -> "split"
    SinglePdfTool.Organize -> "organized"
    SinglePdfTool.Layout -> "layout"
    SinglePdfTool.Stamps -> "stamped"
    SinglePdfTool.Optimize -> "optimized"
    SinglePdfTool.Extract -> "extracted"
    SinglePdfTool.Rotate -> "rotated"
    SinglePdfTool.Watermark -> "watermarked"
    SinglePdfTool.Protect -> "protected"
    SinglePdfTool.Security -> "secured"
    SinglePdfTool.Compress -> "compressed"
}

internal data class CompressionReport(val original: Long, val candidate: Long, val scanApplied: Boolean) {
    val smaller: Boolean get() = candidate < original
    val percent: Long get() = if (smaller) (original - candidate) * 1000 / original else 0
}

internal data class SplitScreenState(
    val compressionPreset: CompressionPreset = CompressionPreset.Recommended,
    val compressionQuality: Int = 78,
    val compression: CompressionReport? = null,
    val name: String? = null,
    val pageCount: Int = 0,
    val repairOnly: Boolean = false,
    val optimization: OptimizationOptions = OptimizationOptions(),
    val optimizationReport: OptimizationReport? = null,
    val stamps: StampOptions = StampOptions(),
    val stampImage: String? = null,
    val security: SecurityOptions = SecurityOptions(),
    val securityReport: SecurityReport? = null,
    val certificate: String? = null,
    val encryptedOutput: Boolean = false,
    val contentInventory: ContentInventory? = null,
    val layout: LayoutOptions = LayoutOptions(),
    val organizer: OrganizerState? = null,
    val donorName: String? = null,
    val donorCount: Int = 0,
    val donorRevision: Int = 0,
    val lockedInput: Boolean = false,
    val sourceRevision: Int = 0,
    val rows: List<String> = listOf(""),
    val groupSize: String = "",
    val extractExpression: String = "",
    val selectedRotation: Boolean = false,
    val rotationDegrees: Int = 0,
    val watermarkStyle: WatermarkStyle = WatermarkStyle(),
    val pageRotations: List<Int> = emptyList(),
    val grouped: Boolean = false,
    val busy: String? = null,
    val canCancel: Boolean = false,
    val error: String? = null,
    val saved: Boolean = false,
    val outputs: List<String> = emptyList(),
) {
    fun selection(tool: SinglePdfTool): SplitSelection = when (tool) {
        SinglePdfTool.Optimize -> SplitSelection.Optimize(optimization)
        SinglePdfTool.Security -> SplitSelection.Security(security)
        SinglePdfTool.Stamps -> SplitSelection.Stamp(stamps)
        SinglePdfTool.Layout -> SplitSelection.Layout(layout)
        SinglePdfTool.Organize -> SplitSelection.Organize(organizer?.pages.orEmpty(), donorCount)
        SinglePdfTool.Split -> if (grouped) SplitSelection.FixedSize(groupSize) else SplitSelection.Rows(rows)
        SinglePdfTool.Extract -> SplitSelection.Extract(extractExpression)
        SinglePdfTool.Rotate -> SplitSelection.Rotate(extractExpression.takeIf { selectedRotation }, rotationDegrees)
        SinglePdfTool.Watermark -> SplitSelection.Watermark(extractExpression.takeIf { selectedRotation }, watermarkStyle)
        SinglePdfTool.Compress -> SplitSelection.Compress(compressionQuality)
        SinglePdfTool.Protect -> error("Password commands are supplied by the password form")
    }

    fun withSelection(selection: SplitSelection): SplitScreenState = when (selection) {
        is SplitSelection.Optimize -> copy(optimization = selection.options, optimizationReport = null)
        is SplitSelection.Security -> copy(security = selection.options, securityReport = null)
        is SplitSelection.Sign, is SplitSelection.Unlock -> this
        is SplitSelection.Stamp -> copy(stamps = selection.options)
        is SplitSelection.Layout -> copy(layout = selection.options)
        is SplitSelection.Organize -> this
        is SplitSelection.Rows -> copy(rows = selection.ranges, grouped = false)
        is SplitSelection.FixedSize -> copy(groupSize = selection.pagesPerFile, grouped = true)
        is SplitSelection.Extract -> copy(extractExpression = selection.expression)
        is SplitSelection.Compress -> copy(compressionQuality = selection.quality)
        is SplitSelection.Protect -> this
        is SplitSelection.Watermark -> copy(
            selectedRotation = selection.expression != null,
            extractExpression = selection.expression ?: extractExpression,
            watermarkStyle = selection.style,
        )
        is SplitSelection.Rotate -> copy(
            selectedRotation = selection.expression != null,
            extractExpression = selection.expression ?: extractExpression,
            rotationDegrees = selection.degrees,
        )
    }.copy(compression = null, outputs = emptyList(), saved = false, error = null)
}

@Composable
internal fun SplitScreen(
    state: SplitScreenState,
    validate: ValidateSplitSelection,
    onPick: () -> Unit,
    onSelection: (SplitSelection) -> Unit,
    onSplit: () -> Unit,
    onCancel: () -> Unit,
    onSave: (Boolean) -> Unit,
    saveVerb: String = "Save",
    savedMessage: String = "Saved successfully.",
    tool: SinglePdfTool = SinglePdfTool.Split,
    onProtect: (SplitSelection) -> Unit = {},
    pickCertificate: () -> Unit = {},
    previewResult: ((Int, String) -> PdfFilePreview?)? = null,
    useResult: ((Int, String) -> Unit)? = null,
    previewSource: PdfFilePreview? = null,
    onOrganizer: (OrganizerState) -> Unit = {},
    pickDonor: () -> Unit = {},
    pickStampImage: () -> Unit = {},
    inspectContent: () -> Unit = {},
    organizerPreview: (OrganizedPage) -> PdfFilePreview? = { null },
    onCompressionPreset: (CompressionPreset, Int) -> Unit = { _, _ -> },
) {
    val protecting = tool == SinglePdfTool.Protect
    val securing = tool == SinglePdfTool.Security
    val validation = if (protecting) null else validate(state.pageCount, state.selection(tool))
    val enabled = state.busy == null
    val download = saveVerb == "Download"

    if (tool == SinglePdfTool.Organize) {
        OrganizeContent(state, enabled, onPick, onOrganizer, pickDonor, organizerPreview, onSplit, previewSource,
            onCancel, onSave, saveVerb, savedMessage, previewResult, useResult)
        return
    }

    val ready = state.pageCount > 0 && validation is SplitValidation.Valid
    val runLabel = actionLabel(tool, state, validation)
    val blockedLinearize = tool == SinglePdfTool.Optimize &&
        state.optimization.action == OptimizationAction.Linearize && !download
    val ownsAction = protecting || securing
    val goHome = LocalCompletedExportHome.current
    val showBar = !ownsAction || state.outputs.isNotEmpty() || state.busy != null

    ToolkitWorkspace(
        bottomBar = if (!showBar) null else { {
            when {
                state.outputs.isNotEmpty() && state.saved -> ToolActionBar(
                    if (goHome != null) "Done" else "Saved", { goHome?.invoke() }, enabled = goHome != null,
                    icon = ToolkitIcons.Check,
                )
                state.outputs.isNotEmpty() -> {
                    val zip = state.outputs.size > 1
                    ToolActionBar(
                        if (zip) "$saveVerb all as ZIP" else "$saveVerb PDF", { onSave(zip) }, enabled,
                        busy = state.busy, onCancel = onCancel.takeIf { state.canCancel },
                    )
                }
                else -> ToolActionBar(
                    runLabel, onSplit, enabled && ready && !blockedLinearize && !ownsAction,
                    busy = state.busy, onCancel = onCancel.takeIf { state.canCancel },
                )
            }
        } },
    ) {
        ToolHeading(tool.title, tool.description())
        val name = state.name
        if (name == null) {
            ChooseFileCard("Choose a PDF to start", "Choose PDF", onPick, enabled)
        } else {
            val details = if (state.lockedInput) "Password-protected" else
                "${state.pageCount} ${if (state.pageCount == 1) "page" else "pages"}"
            PdfFileCard(name, details, previewSource, enabled, state.lockedInput, change = onPick)
        }

        if (protecting && name != null && state.busy !in listOf("Choosing PDF…", "Inspecting PDF…")) {
            RetroPanel {
                key(name, state.lockedInput) { PasswordControls(state.lockedInput, enabled, onProtect) }
            }
        }

        if (!protecting && state.pageCount > 0 && validation != null) {
            when (tool) {
                SinglePdfTool.Split -> SplitControls(state, validation, enabled, organizerPreview, onSelection)
                SinglePdfTool.Extract -> ExtractControls(state, validation, enabled, organizerPreview, onSelection)
                SinglePdfTool.Rotate -> key(state.sourceRevision) {
                    RotateControls(state, validate, enabled, organizerPreview, onSelection)
                }
                SinglePdfTool.Watermark -> RetroPanel {
                    WatermarkControls(state, validation, enabled, organizerPreview, onSelection)
                }
                SinglePdfTool.Compress -> RetroPanel {
                    CompressionOptions(state.compressionPreset, state.compressionQuality, enabled, onCompressionPreset)
                }
                SinglePdfTool.Security -> RetroPanel {
                    key(state.sourceRevision) {
                        SecurityControls(state.security, state.pageCount, enabled, state.stampImage, state.certificate,
                            download, pickStampImage, pickCertificate, organizerPreview,
                            { onSelection(SplitSelection.Security(it)) }, onProtect, onSplit)
                    }
                }
                SinglePdfTool.Stamps -> RetroPanel {
                    key(state.sourceRevision) {
                        StampControls(state.stamps, state.pageCount, enabled, validation, state.stampImage,
                            pickStampImage, state.contentInventory, inspectContent, organizerPreview) {
                            onSelection(SplitSelection.Stamp(it))
                        }
                    }
                }
                SinglePdfTool.Optimize -> RetroPanel {
                    OptimizationControls(state.optimization, download, enabled, validation, state.pageCount, state.repairOnly) {
                        onSelection(SplitSelection.Optimize(it))
                    }
                }
                SinglePdfTool.Layout -> RetroPanel {
                    LayoutControls(state.layout, state.pageCount, validation, enabled, organizerPreview) {
                        onSelection(SplitSelection.Layout(it))
                    }
                }
                SinglePdfTool.Protect, SinglePdfTool.Organize -> Unit
            }
        }

        if (ownsAction) state.busy?.let { JobProgress(it, onCancel.takeIf { state.canCancel }) }
        state.error?.let { ToolMessage(it, error = true) }
        state.securityReport?.let { report ->
            RetroPanel {
                Text("Signature verification", style = MaterialTheme.typography.titleMedium)
                report.lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        state.optimizationReport?.let { OptimizationResults(it) }
        state.compression?.let { report ->
            RetroPanel { SizeComparison(report.original, report.candidate) }
        }
        if (state.outputs.isNotEmpty()) {
            Column(Modifier.revealOnAppear(state.outputs), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.encryptedOutput) {
                    PdfFileCard(state.outputs.single(), "Password required to open", null, locked = true)
                } else {
                    PdfResultActions(state.outputs, enabled, previewResult, useResult)
                }
                if (state.saved) ToolMessage(savedMessage)
            }
        }
    }
}

private fun actionLabel(tool: SinglePdfTool, state: SplitScreenState, validation: SplitValidation?): String {
    val outputs = (validation as? SplitValidation.Valid)?.outputs.orEmpty()
    val pages = outputs.sumOf { it.last - it.first + 1 }
    return when (tool) {
        SinglePdfTool.Split -> if (outputs.size > 1) "Split into ${outputs.size} files" else "Split PDF"
        SinglePdfTool.Extract -> if (pages > 0) "Extract $pages ${if (pages == 1) "page" else "pages"}" else "Extract pages"
        SinglePdfTool.Rotate -> if (state.selectedRotation && pages > 0)
            "Rotate $pages ${if (pages == 1) "page" else "pages"}" else "Rotate PDF"
        SinglePdfTool.Watermark -> "Add watermark"
        SinglePdfTool.Compress -> "Compress PDF"
        SinglePdfTool.Layout -> "Apply layout"
        SinglePdfTool.Stamps -> if (state.stamps.action == StampAction.Content) "Apply edits" else "Apply to PDF"
        SinglePdfTool.Optimize -> if (state.optimization.action == OptimizationAction.Inspect) "Inspect PDF" else "Optimize PDF"
        SinglePdfTool.Organize -> "Apply page changes"
        SinglePdfTool.Protect, SinglePdfTool.Security -> tool.title
    }
}

/* ---------- Organize keeps its own full-screen editor ---------- */

@Composable
private fun OrganizeContent(
    state: SplitScreenState,
    enabled: Boolean,
    onPick: () -> Unit,
    onOrganizer: (OrganizerState) -> Unit,
    pickDonor: () -> Unit,
    preview: (OrganizedPage) -> PdfFilePreview?,
    onApply: () -> Unit,
    previewSource: PdfFilePreview?,
    onCancel: () -> Unit,
    onSave: (Boolean) -> Unit,
    saveVerb: String,
    savedMessage: String,
    previewResult: ((Int, String) -> PdfFilePreview?)?,
    useResult: ((Int, String) -> Unit)?,
) {
    val goHome = LocalCompletedExportHome.current
    val editing = state.name != null && state.organizer != null && state.pageCount > 0
    ToolkitWorkspace(bottomBar = if (!editing && state.busy == null) null else { {
        when {
            state.outputs.isNotEmpty() && state.saved -> ToolActionBar(
                if (goHome != null) "Done" else "Saved", { goHome?.invoke() }, goHome != null, icon = ToolkitIcons.Check,
            )
            state.outputs.isNotEmpty() -> {
                val zip = state.outputs.size > 1
                ToolActionBar(if (zip) "$saveVerb all as ZIP" else "$saveVerb PDF", { onSave(zip) }, enabled, busy = state.busy)
            }
            else -> {
                val pages = state.organizer?.pages.orEmpty()
                val valid = validPageSequence(pages, state.pageCount, state.donorCount)
                ToolActionBar("Apply · ${pages.size} ${if (pages.size == 1) "page" else "pages"}", onApply,
                    enabled && valid, busy = state.busy, onCancel = onCancel.takeIf { state.canCancel })
            }
        }
    } }) {
        val document = state.name
        val editor = state.organizer
        if (document != null && editor != null && state.pageCount > 0) {
            key(state.sourceRevision) {
                PageOrganizer(editor, state.pageCount, state.donorName, state.donorCount, enabled,
                    onOrganizer, pickDonor, preview, onApply) { reorder ->
                    val details = if (state.lockedInput) "Password-protected" else "${state.pageCount} pages"
                    PdfFileCard(document, details, previewSource, enabled, state.lockedInput,
                        change = onPick, eyebrow = if (reorder) null else "Source document")
                }
            }
        } else {
            OrganizerHeader("Organize pages")
            if (document == null) ChooseFileCard("Choose a PDF to start", "Choose PDF", onPick, enabled)
            else PdfFileCard(document, if (state.lockedInput) "Password-protected" else "Checking PDF…",
                previewSource, enabled, state.lockedInput, change = onPick)
        }
        state.error?.let { ToolMessage(it, error = true) }
        if (state.outputs.isNotEmpty()) {
            Column(Modifier.revealOnAppear(state.outputs), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PdfResultActions(state.outputs, enabled, previewResult, useResult)
                if (state.saved) ToolMessage(savedMessage)
            }
        }
    }
}

/* ---------- Split ---------- */

@Composable
private fun SplitControls(
    state: SplitScreenState,
    validation: SplitValidation,
    enabled: Boolean,
    preview: (OrganizedPage) -> PdfFilePreview?,
    onSelection: (SplitSelection) -> Unit,
) {
    val outputs = (validation as? SplitValidation.Valid)?.outputs.orEmpty()
    val partition = outputs.isNotEmpty() && outputs.first().first == 1 &&
        outputs.last().last == state.pageCount &&
        outputs.zipWithNext().all { (a, b) -> a.last + 1 == b.first }
    val blank = state.rows.all(String::isBlank)
    var customChosen by rememberSaveable { mutableStateOf(false) }
    val custom = customChosen || (!state.grouped && !partition && !blank)
    val mode = when {
        state.grouped -> 1
        custom -> 2
        else -> 0
    }
    RetroPanel {
        SegmentedControl(listOf("Split points", "Every N pages", "Ranges"), mode, { next ->
            when (next) {
                0 -> {
                    customChosen = false
                    onSelection(SplitSelection.Rows(if (partition) state.rows else listOf("")))
                }
                1 -> onSelection(SplitSelection.FixedSize(state.groupSize.ifBlank { "1" }))
                else -> {
                    customChosen = true
                    onSelection(SplitSelection.Rows(state.rows))
                }
            }
        }, enabled)

        when (mode) {
            0 -> {
                val cuts = if (partition) outputs.dropLast(1).map { it.last }.toSet() else emptySet()
                SplitStrip(state.pageCount, cuts, enabled, preview) { page ->
                    val marked = page in cuts
                    if (!marked && cuts.size >= 29) return@SplitStrip
                    val ends = (if (marked) cuts - page else cuts + page).sorted() + state.pageCount
                    val starts = listOf(1) + ends.dropLast(1).map { it + 1 }
                    onSelection(SplitSelection.Rows(starts.zip(ends) { first, last ->
                        if (first == last) "$first" else "$first-$last"
                    }))
                }
                if (cuts.isEmpty()) {
                    Text("Tap a gap between pages to cut there.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    OutputChips(outputs)
                }
            }
            1 -> {
                val size = state.groupSize.trim().toIntOrNull()?.coerceIn(1, state.pageCount) ?: 1
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    NumberStepper(size, 1..state.pageCount, enabled, if (size == 1) "page per file" else "pages per file") {
                        onSelection(SplitSelection.FixedSize(it.toString()))
                    }
                }
                when (validation) {
                    is SplitValidation.Valid -> OutputChips(validation.outputs)
                    is SplitValidation.Invalid -> ErrorLine(validation.message(state.pageCount))
                }
            }
            else -> {
                state.rows.forEachIndexed { index, value ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = value,
                            onValueChange = { input ->
                                onSelection(SplitSelection.Rows(state.rows.toMutableList().apply { this[index] = input }))
                            },
                            modifier = Modifier.weight(1f),
                            enabled = enabled,
                            isError = (validation as? SplitValidation.Invalid)?.row == index && value.isNotBlank(),
                            label = { Text("File ${index + 1}") },
                            placeholder = { Text("e.g. 1-3") },
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium,
                        )
                        if (state.rows.size > 1) {
                            IconButton({
                                onSelection(SplitSelection.Rows(state.rows.toMutableList().apply { removeAt(index) }))
                            }, enabled = enabled) { Icon(ToolkitIcons.Close, "Remove file ${index + 1}", Modifier.size(20.dp)) }
                        }
                    }
                }
                TextButton({ onSelection(SplitSelection.Rows(state.rows + "")) }, enabled = enabled && state.rows.size < 30) {
                    Icon(ToolkitIcons.Plus, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add file")
                }
                if (validation is SplitValidation.Invalid && state.rows.any(String::isNotBlank)) {
                    ErrorLine(validation.message(state.pageCount))
                }
            }
        }
    }
}

@Composable
private fun ErrorLine(message: String) {
    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
        modifier = Modifier.enterReveal(message, 6.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutputChips(outputs: List<PageSpan>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${outputs.size} ${if (outputs.size == 1) "file" else "files"}", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            outputs.forEach { span ->
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(
                        if (span.first == span.last) "p. ${span.first}" else "${span.first}–${span.last}",
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium, fontFamily = homeMono(),
                    )
                }
            }
        }
    }
}

/** Pages in a row with tappable gaps; each cut starts a new file. */
@Composable
private fun SplitStrip(
    count: Int,
    cuts: Set<Int>,
    enabled: Boolean,
    preview: (OrganizedPage) -> PdfFilePreview?,
    toggle: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val groupColors = listOf(colors.secondary, colors.tertiary)
    LazyRow(
        Modifier.fillMaxWidth(),
        state = rememberLazyListState(),
        verticalAlignment = Alignment.Top,
        contentPadding = PaddingValues(vertical = 4.dp),
    ) {
        items(count, key = { it }) { index ->
            val page = index + 1
            val group = cuts.count { it < page }
            val band by animateColorAsState(groupColors[group % 2], label = "band")
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PdfThumbnail(preview(OrganizedPage(page, 0, page)), modifier = Modifier.size(68.dp, 88.dp))
                    Box(Modifier.fillMaxWidth().padding(horizontal = 2.dp).height(4.dp).clip(CircleShape).background(band))
                    Text("$page", style = MaterialTheme.typography.labelMedium, fontFamily = homeMono(),
                        color = colors.onSurfaceVariant)
                }
                if (page < count) {
                    val cut = page in cuts
                    val width by animateDpAsState(if (cut) 44.dp else 26.dp, Motion.emphasized(), label = "gap")
                    val fill by animateColorAsState(if (cut) colors.secondary else colors.surfaceContainerHigh, label = "gap-fill")
                    val tint by animateColorAsState(if (cut) colors.onSecondary else colors.onSurfaceVariant, label = "gap-tint")
                    Box(
                        Modifier.width(width).height(88.dp).clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = enabled) {
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                toggle(page)
                            }
                            .semantics { contentDescription = if (cut) "Remove cut after page $page" else "Cut after page $page" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(if (cut) 30.dp else 22.dp).clip(CircleShape).background(fill),
                            contentAlignment = Alignment.Center) {
                            Icon(ToolkitIcons.Split, null, Modifier.size(if (cut) 16.dp else 12.dp), tint = tint)
                        }
                    }
                }
            }
        }
    }
}

/* ---------- Extract ---------- */

@Composable
private fun ExtractControls(
    state: SplitScreenState,
    validation: SplitValidation,
    enabled: Boolean,
    preview: (OrganizedPage) -> PdfFilePreview?,
    onSelection: (SplitSelection) -> Unit,
) {
    val pages = expressionPages(state.pageCount, state.extractExpression)
    RetroPanel {
        key(state.sourceRevision) {
            PageGrid(state.pageCount, pages?.toSet().orEmpty(), {
                onSelection(SplitSelection.Extract(pagesToExpression(it)))
            }, enabled, preview)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, first) in listOf("Odd pages" to 1, "Even pages" to 2)) {
                TextButton({
                    onSelection(SplitSelection.Extract(pagesToExpression((first..state.pageCount step 2).toList())))
                }, enabled = enabled && state.pageCount >= first) { Text(label) }
            }
        }
        Disclosure("Type pages or a custom order", initiallyOpen = pages == null) {
            OutlinedTextField(
                value = state.extractExpression,
                onValueChange = { onSelection(SplitSelection.Extract(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Pages, in output order") },
                placeholder = { Text("e.g. 5, 1-3") },
                enabled = enabled,
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                isError = state.extractExpression.isNotBlank() && validation is SplitValidation.Invalid,
            )
            if (validation is SplitValidation.Invalid && state.extractExpression.isNotBlank()) {
                ErrorLine(validation.row?.let { "Item ${it + 1}: ${validation.message(state.pageCount)}" }
                    ?: validation.message(state.pageCount))
            }
        }
    }
}

/* ---------- Rotate ---------- */

@Composable
private fun RotateControls(
    state: SplitScreenState,
    validate: ValidateSplitSelection,
    enabled: Boolean,
    preview: (OrganizedPage) -> PdfFilePreview?,
    onSelection: (SplitSelection) -> Unit,
) {
    val choosing = state.selectedRotation
    val expression = state.extractExpression.takeIf { choosing }
    val chosen = if (choosing) expressionPages(state.pageCount, state.extractExpression)?.toSet().orEmpty() else emptySet()
    // Visual turn keeps counting past 360° so the animation always spins the short way round.
    var counted by remember { mutableIntStateOf(state.rotationDegrees) }
    val turn = if (rotationAfter(counted, 0) == state.rotationDegrees) counted else state.rotationDegrees
    fun rotate(delta: Int) {
        counted = turn + delta
        onSelection(SplitSelection.Rotate(expression, rotationAfter(state.rotationDegrees, delta)))
    }
    RetroPanel {
        SegmentedControl(listOf("All pages", "Choose pages"), if (choosing) 1 else 0, { index ->
            onSelection(SplitSelection.Rotate(if (index == 1) state.extractExpression else null, state.rotationDegrees))
        }, enabled)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(ToolkitIcons.RotateLeft, "Rotate left", { if (enabled) rotate(-90) })
            AnimatedContent(state.rotationDegrees, label = "degrees") { degrees ->
                Text("$degrees°", Modifier.width(88.dp), style = MaterialTheme.typography.headlineMedium,
                    fontFamily = homeMono(), textAlign = TextAlign.Center)
            }
            RoundIconButton(ToolkitIcons.Rotate, "Rotate right", { if (enabled) rotate(90) })
        }
        PageGrid(
            state.pageCount, chosen,
            if (choosing) { pages -> onSelection(SplitSelection.Rotate(pagesToExpression(pages), state.rotationDegrees)) } else null,
            enabled, preview,
            rotation = { page -> if (!choosing || page in chosen) turn else 0 },
        )
        if (choosing && state.extractExpression.isNotBlank()) {
            val check = validate(state.pageCount, SplitSelection.Extract(state.extractExpression))
            if (check is SplitValidation.Invalid) ErrorLine(check.message(state.pageCount))
        }
    }
}

private fun SinglePdfTool.description(): String = when (this) {
    SinglePdfTool.Optimize -> PdfTool.Optimize.description
    SinglePdfTool.Security -> PdfTool.Security.description
    SinglePdfTool.Stamps -> PdfTool.Stamps.description
    SinglePdfTool.Layout -> PdfTool.Layout.description
    SinglePdfTool.Organize -> PdfTool.Organize.description
    SinglePdfTool.Split -> PdfTool.Split.description
    SinglePdfTool.Extract -> PdfTool.Extract.description
    SinglePdfTool.Rotate -> PdfTool.Rotate.description
    SinglePdfTool.Watermark -> PdfTool.Watermark.description
    SinglePdfTool.Protect -> PdfTool.Protect.description
    SinglePdfTool.Compress -> PdfTool.Compress.description
}

internal fun SplitValidation.Invalid.message(pageCount: Int): String = when (issue) {
    SplitValidation.Issue.OptimizationPageLimit -> "Select at most 30 pages for grayscale rasterization."
    SplitValidation.Issue.InvalidOptimization -> "Check the options and choose a PDF with up to 2,000 pages."
    SplitValidation.Issue.InvalidSecurity -> "Choose valid areas or at least one cleanup option."
    SplitValidation.Issue.SecurityRasterLimit -> "Choose a PDF with up to 30 pages for image-only export."
    SplitValidation.Issue.CertificateRequired -> "Choose a supported PKCS#12 certificate file and enter its password."
    SplitValidation.Issue.UnsupportedSecurity -> "This document or signature uses a format this tool cannot safely process."
    SplitValidation.Issue.InvalidContentEdit -> "Add a valid edit and use an HTTP(S) URL or an internal destination such as #2 or @Section1."
    SplitValidation.Issue.UnsupportedContentEdit -> "This PDF uses a structure that the content editor cannot safely change."
    SplitValidation.Issue.InvalidStamp -> "Check the text, number range, mark, or image settings."
    SplitValidation.Issue.InvalidLayout -> "Check the settings and page range. Layout supports up to 2,000 input and output pages."
    SplitValidation.Issue.InteractiveLayout -> "This layout cannot be applied to a PDF with interactive form fields or signatures."
    SplitValidation.Issue.UnsupportedLayout -> "This PDF uses a page feature that layout cannot safely transform."
    SplitValidation.Issue.InvalidOrganization -> "Keep at least one valid page and at most 2,000 pages."
    SplitValidation.Issue.CompressionQuality -> "Choose image quality from 35 to 100."
    SplitValidation.Issue.OutsideDocument -> "Enter pages from 1 to $pageCount."
    SplitValidation.Issue.OverlappingRanges -> "Each page can appear in only one range."
    SplitValidation.Issue.InvalidGroupSize -> "Enter a positive number of pages per file."
    SplitValidation.Issue.TooManyOutputs -> "Choose settings that produce at most 30 files."
    SplitValidation.Issue.TooManyTerms -> "Use fewer page numbers and ranges."
    SplitValidation.Issue.InvalidRotation -> "Choose a quarter-turn adjustment."
    SplitValidation.Issue.RotationUnchanged -> "Choose a rotation before exporting."
    SplitValidation.Issue.WatermarkText -> "Enter between 1 and 120 nonblank characters."
    SplitValidation.Issue.WatermarkGlyph -> "Use supported Latin, Greek, or Cyrillic characters."
    SplitValidation.Issue.WatermarkStyle -> "Enter a size of 8–144 pt, opacity of 10–100%, and angle of −180° to 180°."
    SplitValidation.Issue.WatermarkFit -> "The watermark does not fit all selected pages. Shorten the text or reduce its size."
    SplitValidation.Issue.PasswordRequired -> "Enter a new password."
    SplitValidation.Issue.PasswordLength -> "Use at most 127 characters."
    SplitValidation.Issue.PasswordCharacters -> "Use printable letters, numbers, spaces, or punctuation from the ASCII character set."
    SplitValidation.Issue.PasswordMismatch -> "The passwords do not match."
    SplitValidation.Issue.IncorrectPassword -> "The current PDF password is incorrect."
    SplitValidation.Issue.InvalidPageCount -> "Choose a PDF that has pages."
    SplitValidation.Issue.EmptySelection, SplitValidation.Issue.InvalidRange ->
        "Enter a page number or an ascending range, such as 1–3."
}
