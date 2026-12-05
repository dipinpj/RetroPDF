package org.example.project.pdf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinproject.shared.generated.resources.organizer_swap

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
    val optimizing = tool == SinglePdfTool.Optimize
    val securing = tool == SinglePdfTool.Security
    val stamping = tool == SinglePdfTool.Stamps
    val layingOut = tool == SinglePdfTool.Layout
    val organizing = tool == SinglePdfTool.Organize
    val compressing = tool == SinglePdfTool.Compress
    val protecting = tool == SinglePdfTool.Protect
    val validation = if (protecting) null else validate(state.pageCount, state.selection(tool))
    val extracting = tool == SinglePdfTool.Extract
    val rotating = tool == SinglePdfTool.Rotate
    val watermarking = tool == SinglePdfTool.Watermark
    val title = tool.title
    val enabled = state.busy == null
    ToolkitWorkspace {
        if (organizing) {
            val document = state.name
            val editor = state.organizer
            if (document != null && editor != null && state.pageCount > 0) {
                key(state.sourceRevision) {
                    PageOrganizer(editor, state.pageCount, state.donorName, state.donorCount, enabled,
                        onOrganizer, pickDonor, organizerPreview, onSplit) { reorder ->
                        val details = if (state.lockedInput) "Password-protected" else "${state.pageCount} pages · Local"
                        PdfFileCard(document, details, previewSource, enabled, state.lockedInput,
                            change = onPick, eyebrow = if (reorder) null else "SOURCE DOCUMENT",
                            changePainter = org.jetbrains.compose.resources.painterResource(
                                kotlinproject.shared.generated.resources.Res.drawable.organizer_swap))
                    }
                }
            } else {
                OrganizerHeader("Organize Pages")
                if (document == null) RetroPanel { Button(onPick, enabled = enabled) { Text("Choose PDF") } }
                else PdfFileCard(document, if (state.lockedInput) "Password-protected" else "Checking PDF…",
                    previewSource, enabled, state.lockedInput, change = onPick)
            }
        } else {
            ToolHeading(title, tool.description())
            RetroPanel {
                if (state.name == null) {
                    Button(onClick = onPick, enabled = enabled) { Text("Choose PDF") }
                } else {
                    val details = if (state.lockedInput) "Password-protected" else
                        "${state.pageCount} ${if (state.pageCount == 1) "page" else "pages"}"
                    PdfFileCard(state.name, details, previewSource, enabled, state.lockedInput, change = onPick)
                }
                if (protecting && state.name != null && state.busy !in listOf("Choosing PDF…", "Inspecting PDF…")) {
                    key(state.name, state.lockedInput) {
                        PasswordControls(state.lockedInput, enabled, onProtect)
                    }
                }
                if (!protecting && state.pageCount > 0 && validation != null) {
                    if (securing) {
                        key(state.sourceRevision) {
                            SecurityControls(state.security, state.pageCount, enabled, state.stampImage, state.certificate,
                                saveVerb == "Download", pickStampImage, pickCertificate, organizerPreview,
                                { onSelection(SplitSelection.Security(it)) }, onProtect, onSplit)
                        }
                    } else if (stamping) {
                        key(state.sourceRevision) {
                            StampControls(state.stamps, state.pageCount, enabled, validation, state.stampImage,
                                pickStampImage, state.contentInventory, inspectContent, organizerPreview) { onSelection(SplitSelection.Stamp(it)) }
                        }
                    } else if (optimizing) {
                        OptimizationControls(state.optimization, saveVerb == "Download", enabled, validation, state.pageCount, state.repairOnly) {
                            onSelection(SplitSelection.Optimize(it))
                        }
                    } else if (layingOut) {
                        LayoutControls(state.layout, state.pageCount, validation, enabled, organizerPreview) {
                            onSelection(SplitSelection.Layout(it))
                        }
                    } else if (compressing) {
                        CompressionOptions(state.compressionPreset, state.compressionQuality, enabled, onCompressionPreset)
                    } else if (watermarking) {
                        WatermarkControls(state, validation, enabled, onSelection)
                    } else if (rotating) {
                        RotationControls(state, validate, enabled, onSelection)
                        if (state.selectedRotation) {
                            key(state.sourceRevision) {
                                PageSelectionThumbnails(state.pageCount, state.extractExpression, enabled,
                                    { onSelection(SplitSelection.Rotate(it, state.rotationDegrees)) }, organizerPreview)
                            }
                        }
                    } else if (extracting) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((label, first) in listOf("Odd pages" to 1, "Even pages" to 2)) {
                                TextButton({
                                    val pages = (first..state.pageCount step 2).joinToString(", ")
                                    onSelection(SplitSelection.Extract(pages))
                                }, enabled = enabled && state.pageCount >= first) { Text(label) }
                            }
                        }
                        OutlinedTextField(
                            value = state.extractExpression,
                            onValueChange = { onSelection(SplitSelection.Extract(it)) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Pages and ranges") },
                            supportingText = { Text("Use commas, for example 5, 1–3. The PDF follows this order.") },
                            enabled = enabled,
                            singleLine = true,
                            isError = state.extractExpression.isNotBlank() && validation is SplitValidation.Invalid,
                        )
                        key(state.sourceRevision) {
                            PageSelectionThumbnails(state.pageCount, state.extractExpression, enabled,
                                { onSelection(SplitSelection.Extract(it)) }, organizerPreview)
                        }
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !state.grouped,
                                onClick = { onSelection(SplitSelection.Rows(state.rows)) },
                                enabled = enabled,
                                label = { Text("Page ranges") },
                            )
                            FilterChip(
                                selected = state.grouped,
                                onClick = { onSelection(SplitSelection.FixedSize(state.groupSize)) },
                                enabled = enabled,
                                label = { Text("Fixed-size groups") },
                            )
                        }
                        if (!state.grouped) {
                            SplitVisualSequence(state, validation, enabled, organizerPreview, onSelection)
                        }
                        if (state.grouped) {
                            TextButton({ onSelection(SplitSelection.FixedSize("1")) }, enabled = enabled) { Text("One PDF per page") }
                            OutlinedTextField(
                                value = state.groupSize,
                                onValueChange = { onSelection(SplitSelection.FixedSize(it)) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Pages per file") },
                                enabled = enabled,
                                singleLine = true,
                            )
                        } else {
                            state.rows.forEachIndexed { index, value ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = value,
                                        onValueChange = { input ->
                                            onSelection(SplitSelection.Rows(state.rows.toMutableList().apply {
                                                this[index] = input
                                            }))
                                        },
                                        modifier = Modifier.weight(1f),
                                        enabled = enabled,
                                        isError = (validation as? SplitValidation.Invalid)?.row == index &&
                                            value.isNotBlank(),
                                        label = { Text("Range ${index + 1}") },
                                        placeholder = { Text("e.g. 1–3") },
                                        singleLine = true,
                                    )
                                    if (state.rows.size > 1) {
                                        TextButton(
                                            onClick = {
                                                onSelection(SplitSelection.Rows(state.rows.toMutableList().apply {
                                                    removeAt(index)
                                                }))
                                            },
                                            enabled = enabled,
                                        ) { Text("Remove") }
                                    }
                                }
                            }
                            TextButton(
                                onClick = { onSelection(SplitSelection.Rows(state.rows + "")) },
                                enabled = enabled && state.rows.size < 30,
                            ) { Text("Add range") }
                        }
                    }
                    if (!rotating && !watermarking && !compressing && !organizing && !layingOut && !optimizing && !stamping && !securing) when (validation) {
                        is SplitValidation.Valid -> {
                            val selected = validation.outputs.sumOf { it.last - it.first + 1 }
                            if (extracting) {
                                Text("Selected pages: $selected")
                                val order = validation.outputs.take(20).joinToString(", ") {
                                    if (it.first == it.last) "${it.first}" else "${it.first}–${it.last}"
                                }
                                val overflow = if (validation.outputs.size > 20) ", …" else ""
                                Text("Output order: $order$overflow")
                            } else {
                                Surface(color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.medium) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("OUTPUT MANIFEST · ${validation.outputs.size} files", fontFamily = FontFamily.Monospace)
                                        validation.outputs.take(6).forEachIndexed { index, span ->
                                            Text("${index + 1}. Pages ${span.first}–${span.last} · ${span.last - span.first + 1} pages")
                                        }
                                        if (validation.outputs.size > 6) Text("+ ${validation.outputs.size - 6} more")
                                        if (selected != state.pageCount) Text("${state.pageCount - selected} pages omitted")
                                    }
                                }
                            }
                        }
                        is SplitValidation.Invalid -> {
                            val edited = when {
                                extracting -> state.extractExpression.isNotBlank()
                                state.grouped -> state.groupSize.isNotBlank()
                                else -> state.rows.any(String::isNotBlank)
                            }
                            if (edited) Text(
                                if (extracting && validation.row != null) {
                                    "Item ${validation.row + 1}. ${validation.message(state.pageCount)}"
                                } else validation.message(state.pageCount),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    if (!organizing && !layingOut && !optimizing && !stamping && !securing) Text("Editing may affect signatures, bookmarks, and interactive forms.")
                    if (!securing && !organizing) Button(onClick = onSplit, enabled = enabled && validation is SplitValidation.Valid &&
                        !(optimizing && state.optimization.action == OptimizationAction.Linearize && saveVerb != "Download")) {
                        Text(when {
                            optimizing -> if (state.optimization.action == OptimizationAction.Inspect) "Inspect PDF" else "Apply optimization"
                            layingOut -> "Apply layout"
                            stamping && state.stamps.action == StampAction.Content -> "Apply content edits"
                            stamping -> "Apply stamps and marks"
                            organizing -> "Apply page changes"
                            rotating -> "Apply rotation"
                            watermarking -> "Apply watermark"
                            tool == SinglePdfTool.Split && validation is SplitValidation.Valid -> "Split PDF (${validation.outputs.size} files)"
                            else -> title
                        })
                    }
                }
            }
        }
        state.busy?.let { JobProgress(it, onCancel.takeIf { state.canCancel }) }
        state.error?.let { ToolMessage(it, error = true) }
        state.securityReport?.let { report -> RetroPanel {
            Text("Signature verification", style = MaterialTheme.typography.titleLarge)
            report.lines.forEach { Text(it) }
        } }
        state.optimizationReport?.let { OptimizationResults(it) }
        state.compression?.let { report ->
            RetroPanel {
                Text("Size comparison", style = MaterialTheme.typography.titleLarge)
                Text("Original ${report.original} bytes · Compressed ${report.candidate} bytes")
                if (report.smaller) {
                    Text("${report.percent / 10}.${report.percent % 10}% smaller")
                } else {
                    Text("No size savings. Keep the original.")
                }
                if (state.compressionQuality < 100 && !report.scanApplied) {
                    Text("Used lossless optimization. Image quality settings apply when supported images can be made smaller.")
                }
            }
        }
        if (state.outputs.isNotEmpty()) {
            RetroPanel {
                Text(if (saveVerb == "Download") "Ready to download" else "Ready to save", style = MaterialTheme.typography.titleLarge)
                if (state.encryptedOutput) {
                    PdfFileCard(state.outputs.single(), "Password required to open", null, locked = true)
                } else PdfResultActions(state.outputs, enabled, previewResult, useResult)
                val zip = state.outputs.size > 1
                Button(onClick = { onSave(zip) }, enabled = enabled) {
                    Text(if (zip) "$saveVerb all as ZIP" else "$saveVerb PDF")
                }
                if (state.saved) {
                    ToolMessage(savedMessage)
                    CompletedExportHome()
                }
            }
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

@Composable
private fun RotationControls(
    state: SplitScreenState,
    validate: ValidateSplitSelection,
    enabled: Boolean,
    onSelection: (SplitSelection) -> Unit,
) {
    val expression = state.extractExpression.takeIf { state.selectedRotation }
    val selection = expression?.let { validate(state.pageCount, SplitSelection.Extract(it)) }
        ?: SplitValidation.Valid(listOf(PageSpan(1, state.pageCount)))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!state.selectedRotation, {
            onSelection(SplitSelection.Rotate(null, state.rotationDegrees))
        }, enabled = enabled, label = { Text("All pages") })
        FilterChip(state.selectedRotation, {
            onSelection(SplitSelection.Rotate(state.extractExpression, state.rotationDegrees))
        }, enabled = enabled, label = { Text("Selected pages") })
    }
    if (state.selectedRotation) {
        OutlinedTextField(
            value = state.extractExpression,
            onValueChange = { onSelection(SplitSelection.Rotate(it, state.rotationDegrees)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Pages and ranges") },
            placeholder = { Text("e.g. 1, 3–5") },
            isError = state.extractExpression.isNotBlank() && selection is SplitValidation.Invalid,
            enabled = enabled,
            singleLine = true,
        )
    }
    if (selection is SplitValidation.Invalid && !expression.isNullOrBlank()) {
        Text(
            selection.row?.let { "Item ${it + 1}. ${selection.message(state.pageCount)}" }
                ?: selection.message(state.pageCount),
            color = MaterialTheme.colorScheme.error,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = {
            onSelection(SplitSelection.Rotate(expression, rotationAfter(state.rotationDegrees, -90)))
        }, enabled = enabled) { Text("Counterclockwise") }
        TextButton(onClick = {
            onSelection(SplitSelection.Rotate(expression, rotationAfter(state.rotationDegrees, 90)))
        }, enabled = enabled) { Text("Clockwise") }
        TextButton(onClick = {
            onSelection(SplitSelection.Rotate(expression, 0))
        }, enabled = enabled && state.rotationDegrees != 0) { Text("Reset") }
    }
    Text("Rotation adjustment: ${state.rotationDegrees}°")
    if (selection is SplitValidation.Valid && state.pageRotations.size == state.pageCount) {
        val pages = selection.outputs.flatMap { it.first..it.last }
        val pageWindow = 6
        var start by remember(expression, state.pageRotations) { mutableIntStateOf(0) }
        Text("Orientation preview", style = MaterialTheme.typography.titleMedium)
        for (page in pages.drop(start).take(pageWindow)) {
            val original = state.pageRotations[page - 1]
            Text("Page $page: $original° → ${rotationAfter(original, state.rotationDegrees)}°")
        }
        if (pages.size > pageWindow) {
            Row {
                TextButton(onClick = { start -= pageWindow }, enabled = start >= pageWindow) { Text("Previous pages") }
                TextButton(onClick = { start += pageWindow }, enabled = start + pageWindow < pages.size) { Text("Next pages") }
            }
        }
    }
}


@Composable
private fun SplitVisualSequence(
    state: SplitScreenState,
    validation: SplitValidation,
    enabled: Boolean,
    preview: (OrganizedPage) -> PdfFilePreview?,
    select: (SplitSelection) -> Unit,
) {
    val outputs = (validation as? SplitValidation.Valid)?.outputs.orEmpty()
    val partition = outputs.isNotEmpty() && outputs.first().first == 1 &&
        outputs.last().last == state.pageCount &&
        outputs.zipWithNext().all { (a, b) -> a.last + 1 == b.first }
    val editable = partition || state.rows.all(String::isBlank)
    val cuts = if (partition) outputs.dropLast(1).map { it.last }.toSet() else emptySet()
    Text("Visual sequence · ${state.pageCount} pages", style = MaterialTheme.typography.titleMedium)
    Text(if (editable) "Tap a gap to split." else "Clear the ranges to choose split points here.",
        style = MaterialTheme.typography.bodySmall)
    LazyRow(state = rememberLazyListState(), horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        items(state.pageCount) { index ->
            val page = index + 1
            Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val thumbnail = preview(OrganizedPage(page, 0, page))
                if (thumbnail != null) PdfThumbnail(thumbnail)
                Text("p. $page", fontFamily = FontFamily.Monospace)
            }
            if (page < state.pageCount) {
                val marked = page in cuts
                TextButton(
                    onClick = {
                        val next = (if (marked) cuts - page else cuts + page).sorted() + state.pageCount
                        val starts = listOf(1) + next.dropLast(1).map { it + 1 }
                        select(SplitSelection.Rows(starts.zip(next) { first, last ->
                            if (first == last) first.toString() else "$first-$last"
                        }))
                    },
                    enabled = enabled && editable && (marked || cuts.size < 29),
                ) { Text(if (marked) "Remove cut" else "Cut") }
            }
        }
    }
}
