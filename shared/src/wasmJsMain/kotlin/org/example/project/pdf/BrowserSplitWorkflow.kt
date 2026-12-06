package org.example.project.pdf

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.compose.KoinApplication
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.koinConfiguration
import org.koin.dsl.module

/** The "?tool=merge" deep link used by search landing pages, or null. */
@JsFun("() => { try { const v = new URLSearchParams(location.search).get('tool'); return v ? v.slice(0, 40) : null } catch (e) { return null } }")
private external fun deepLinkTool(): String?

@JsFun("(mode, opened, fail, cancel) => globalThis.pdfToolkitReady.then(m => m.pickPdf(mode, opened, fail, cancel)).catch(() => fail('processing-failed'))")
private external fun pickPdf(mode: String, opened: (String, Int, String) -> Unit, fail: (String) -> Unit, canceled: () -> Unit)

@JsFun("(mode, ranges, degrees, ready, fail) => globalThis.pdfToolkitReady.then(m => m.splitPdf(mode, ranges, degrees, ready, fail)).catch(() => fail('processing-failed'))")
private external fun splitPdf(mode: String, ranges: String, degrees: Int, ready: () -> Unit, fail: (String) -> Unit)

@JsFun("(ranges, text, position, size, opacity, angle, ready, fail) => globalThis.pdfToolkitReady.then(m => m.watermarkPdf(ranges, text, position, size, opacity, angle, ready, fail)).catch(() => fail('processing-failed'))")
private external fun watermarkPdf(
    ranges: String, text: String, position: String, size: Int, opacity: Int, angle: Int,
    ready: () -> Unit, fail: (String) -> Unit,
)

@JsFun("(password, current, locked, unlock, print, copy, ready, fail) => globalThis.pdfToolkitReady.then(m => m.protectPdf(password, locked ? current : null, unlock, print, copy, ready, fail)).catch(() => fail('processing-failed'))")
private external fun protectPdf(password: String, current: String, locked: Boolean, unlock: Boolean, print: Boolean,
                                copy: Boolean, ready: () -> Unit, fail: (String) -> Unit)

@JsFun("(quality, ready, fail) => globalThis.pdfToolkitReady.then(m => m.compressPdf(quality, ready, fail)).catch(() => fail('processing-failed'))")
private external fun compressPdf(quality: Int, ready: (Int, Int, Boolean) -> Unit, fail: (String) -> Unit)

@JsFun("(mode) => globalThis.pdfToolkitReady.then(m => m.cancelPdfJob(mode))")
private external fun cancelPdfJob(mode: String)

@JsFun("(mode, names, zip, saved, fail) => globalThis.pdfToolkitReady.then(m => m.downloadSplit(mode, names, zip, saved, fail)).catch(() => fail('processing-failed'))")
private external fun downloadSplit(mode: String, names: String, zip: String, saved: () -> Unit, fail: (String) -> Unit)

@JsFun("(mode, opened, fail) => globalThis.pdfToolkitReady.then(m => m.openWorkspacePdf(mode, opened, fail)).catch(() => fail('processing-failed'))")
private external fun openWorkspacePdf(mode: String, opened: (String, Int, String) -> Unit, fail: (String) -> Unit)

@JsFun("() => globalThis.pdfToolkitReady.then(m => m.clearWorkspacePdf())")
private external fun clearWorkspacePdf()

@JsFun("(mode, index, name, ready, fail) => globalThis.pdfToolkitReady.then(m => m.useStagedPdf(mode, index, name, ready, fail)).catch(() => fail('processing-failed'))")
private external fun useStagedPdf(mode: String, index: Int, name: String, ready: (String) -> Unit, fail: (String) -> Unit)

@JsFun("(mode, index, name, page) => globalThis.pdfToolkitReady.then(m => m.previewStagedPdf(mode, index, name, page))")
private external fun previewStagedPdf(mode: String, index: Int, name: String, page: Int)

@JsFun("(ready, fail) => globalThis.pdfToolkitReady.then(m => m.inspectContentStructure(ready, fail)).catch(() => fail('processing-failed'))")
private external fun inspectContentStructure(ready: (String) -> Unit, fail: (String) -> Unit)

@JsFun("(mode, ready, fail, canceled) => globalThis.pdfToolkitReady.then(m => m.pickStampImage(mode, ready, fail, canceled)).catch(() => fail('stamp-image'))")
private external fun pickStampImage(mode: String, ready: (String) -> Unit, fail: (String) -> Unit, canceled: () -> Unit)

@JsFun("(encoded, ready, fail) => globalThis.pdfToolkitReady.then(m => m.applyPdfSecurity(encoded, ready, fail)).catch(() => fail('processing-failed'))")
private external fun applyPdfSecurity(encoded: String, ready: (String, Boolean) -> Unit, fail: (String) -> Unit)

@JsFun("(imageNeeded, plan, ready, fail) => globalThis.pdfToolkitReady.then(m => m.applyStamps(imageNeeded, plan, ready, fail)).catch(() => fail('processing-failed'))")
private external fun applyStamps(imageNeeded: Boolean, plan: (String) -> String, ready: () -> Unit, fail: (String) -> Unit)

@JsFun("(ranges, action, edge, info, xmp, ready, fail) => globalThis.pdfToolkitReady.then(m => m.optimizePdf(ranges, action, edge, info, xmp, ready, fail)).catch(() => fail('processing-failed'))")
private external fun optimizePdf(
    ranges: String, action: String, edge: Int, info: Boolean, xmp: Boolean,
    ready: (Int, Int, String, Boolean) -> Unit, fail: (String) -> Unit,
)

@JsFun("(indices, trim, plan, ready, fail) => globalThis.pdfToolkitReady.then(m => m.layoutPdf(indices, trim, plan, ready, fail)).catch(() => fail('processing-failed'))")
private external fun layoutPdf(
    indices: String, trim: Boolean, plan: (String, String) -> String, ready: () -> Unit, fail: (String) -> Unit,
)

@JsFun("(encoded, ready, fail) => globalThis.pdfToolkitReady.then(m => m.organizePdf(encoded, ready, fail)).catch(() => fail('processing-failed'))")
private external fun organizePdf(encoded: String, ready: () -> Unit, fail: (String) -> Unit)

@JsFun("() => globalThis.pdfToolkitReady.then(m => m.cancelOrganizerJobs())")
private external fun cancelOrganizerJobs()

@JsFun("() => globalThis.pdfToolkitReady.then(m => m.clearOrganizerDonor())")
private external fun clearOrganizerDonor()

@JsFun("(name, ready, fail) => globalThis.pdfToolkitImages.then(m => m.useImagePdf(name, ready, fail)).catch(() => fail('processing-failed'))")
private external fun useImagePdf(name: String, ready: (String) -> Unit, fail: (String) -> Unit)

@JsFun("(name) => globalThis.pdfToolkitImages.then(m => m.previewImagePdf(name))")
private external fun previewImagePdf(name: String)

@JsFun("(id, name) => globalThis.pdfToolkitReady.then(m => m.previewMergeInput(id, name))")
private external fun previewMergeInput(id: String, name: String)

private val browserModule = module {
    viewModel { BrowserSplitViewModel(get()) }
    viewModel { MergeViewModel(BrowserMergePort()) }
    viewModel { InspectionViewModel(BrowserInspectionPort()) }
    viewModel { PublishingModel(BrowserPublishingPort()) }
    viewModel { FormsViewModel(BrowserFormsPort()) }
    viewModel { ScanViewModel(BrowserScanPort()) }
    viewModel { PdfExportViewModel(BrowserPdfExportPort()) }
    viewModel { ConversionViewModel(BrowserConversionPort()) }
    viewModel { ImagePdfViewModel(BrowserImagePdfPort()) }
}

@JsFun("() => { try { return localStorage.getItem('pdf-toolkit-intro') === '1' } catch (_) { return false } }")
private external fun introSeen(): Boolean

@JsFun("() => { try { localStorage.setItem('pdf-toolkit-intro', '1') } catch (_) {} }")
private external fun markIntroSeen()

@JsFun("() => globalThis.matchMedia('(prefers-reduced-motion: reduce)').matches")
private external fun prefersReducedMotion(): Boolean

@JsFun("() => { try { return localStorage.getItem('pdf-toolkit-appearance') || 'System' } catch (_) { return 'System' } }")
private external fun storedAppearance(): String

@JsFun("(appearance, dark) => { document.documentElement.dataset.toolkitTheme = dark ? 'dark' : 'light'; try { if (localStorage.getItem('pdf-toolkit-appearance') !== appearance) localStorage.setItem('pdf-toolkit-appearance', appearance) } catch (_) {} }")
private external fun storeAppearance(appearance: String, dark: Boolean)

@Composable
fun BrowserSplitWorkflow() {
    KoinApplication(configuration = koinConfiguration { modules(splitModule, browserModule) }) {
        val workspace = remember { BrowserWorkspace() }
        PdfToolNavigation(
            homeFooter = { wide -> WebHomeGuide(wide) },
            homePdfPicker = { BrowserHomePdf(workspace) },
            linkImport = { done ->
                LinkImportScreen(workspace::loadUrl, workspace.picking, workspace.error, workspace.selected?.id, done)
            },
            homeFileOpen = workspace.selected != null,
            initialDestination = remember { deepLinkTool() },
            introSeen = remember { introSeen() || deepLinkTool() != null },
            initialAppearance = remember { storedAppearance() },
            appearanceChanged = ::storeAppearance,
            completeIntro = ::markIntroSeen,
            reducedMotion = prefersReducedMotion(),
            organize = { BrowserSplitContent(workspace, SinglePdfTool.Organize) },
            layout = { BrowserSplitContent(workspace, SinglePdfTool.Layout) },
            stamps = { BrowserSplitContent(workspace, SinglePdfTool.Stamps) },
            security = { BrowserSplitContent(workspace, SinglePdfTool.Security) },
            optimize = { BrowserSplitContent(workspace, SinglePdfTool.Optimize) },
            split = { BrowserSplitContent(workspace) },
            extract = { BrowserSplitContent(workspace, SinglePdfTool.Extract) },
            rotate = { BrowserSplitContent(workspace, SinglePdfTool.Rotate) },
            watermark = { BrowserSplitContent(workspace, SinglePdfTool.Watermark) },
            compress = { BrowserSplitContent(workspace, SinglePdfTool.Compress) },
            protect = { BrowserSplitContent(workspace, SinglePdfTool.Protect) },
            inspect = { BrowserInspection(workspace) },
            forms = { BrowserForms(workspace) },
            scan = { BrowserScan(workspace) },
            export = { BrowserPdfExport(workspace) },
            convert = { BrowserConversion(workspace) },
            images = {
                val model = koinViewModel<ImagePdfViewModel>()
                val home = LocalContinueAtHome.current
                ImagePdfScreen(model, { model.add(emptyList()) }, { model.save("") }, download = true,
                    capture = { model.add(listOf("camera")) },
                    previewResult = { _, name -> browserFilePreview(name, "images") { previewImagePdf(name) } },
                    useResult = { _, name -> useImagePdf(name, { workspace.accept(it); home() }, workspace::fail) })
                BrowserWorkspaceError(workspace)
            },
            merge = {
                val model = koinViewModel<MergeViewModel>()
                val selected = workspace.selected
                val home = LocalContinueAtHome.current
                LaunchedEffect(selected?.id) { selected?.let { model.add(it.handle, it) } }
                MergeScreen(model, { model.add("") }, { model.save("") }, download = true,
                    inputPreview = { input -> browserFilePreview(input.id, "merge-input", input = input.id) {
                        previewMergeInput(input.id, input.name)
                    } },
                    previewResult = { index, name -> browserFilePreview(name, "merge", index) { previewStagedPdf("merge", index, name, 1) } },
                    useResult = { index, name -> useStagedPdf("merge", index, name, { workspace.accept(it); home() }, workspace::fail) })
                BrowserWorkspaceError(workspace)
            },
            publishing = { BrowserPublishing(workspace) }
        )
    }
}

@JsFun("(url, done, fail) => globalThis.pdfToolkitReady.then(m => m.importHomePdf(url, done, fail)).catch(() => fail('Could not import this PDF link.'))")
private external fun importHomePdf(url: String, done: (String, Boolean) -> Unit, fail: (String) -> Unit)

@Composable
private fun BrowserHomePdf(workspace: BrowserWorkspace) {
    val selected = workspace.selected
    if (selected == null) {
        HomePdfPicker(workspace::pick, workspace::loadUrl, workspace.picking)
    } else {
        PdfFileCard(
            selected.name,
            if (workspace.locked) "Password-protected" else if (workspace.picking) "Checking PDF…" else "Tap to preview",
            browserFilePreview(selected.id, "home") { previewStagedPdf("home", -1, selected.name, 1) },
            enabled = !workspace.picking,
            locked = workspace.locked,
            change = workspace::pick,
            remove = workspace::clear,
            pages = selected.pages,
        )
    }
    BrowserWorkspaceError(workspace)
}

@Composable
internal fun BrowserWorkspaceError(workspace: BrowserWorkspace) {
    workspace.error?.let { message ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = workspace::dismissError,
            confirmButton = { TextButton(workspace::dismissError) { Text("Close") } },
            title = { Text("Could not use this PDF") },
            text = { Text(message) },
        )
    }
}

internal class BrowserWorkspace {
    var selected by mutableStateOf<WorkspacePdf?>(null)
        private set
    var picking by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var locked by mutableStateOf(false)
        private set
    private var sequence = 0

    fun pick() {
        if (picking) return
        picking = true
        pickPdf("home", { name, count, _ -> accept(name, count == 0, count.takeIf { it > 0 }) }, ::fail, { picking = false })
    }

    fun loadUrl(link: String) {
        if (picking) return
        picking = true
        error = null
        importHomePdf(link, { name, encrypted -> accept(name, encrypted) }, { message ->
            picking = false
            error = message
        })
    }

    fun accept(name: String, encrypted: Boolean = false, pages: Int? = null) {
        locked = encrypted
        picking = false
        selected = WorkspacePdf(++sequence, name, "workspace", pages = pages)
        error = null
    }

    fun fail(code: String) {
        picking = false
        error = if (code == "limit-exceeded") "Choose a PDF of 20 MiB or less."
            else "Could not open this PDF. Try another file."
    }

    fun dismissError() { error = null }

    fun clear() {
        clearWorkspacePdf()
        selected = null
    }
}

@Composable
private fun BrowserSplitContent(workspace: BrowserWorkspace, tool: SinglePdfTool = SinglePdfTool.Split) {
    val mode = tool.mode
    val model = koinViewModel<BrowserSplitViewModel>(key = mode)
    val state by model.state.collectAsState()
    val selected = workspace.selected
    val home = LocalContinueAtHome.current
    LaunchedEffect(selected?.id) { selected?.let { model.open(mode, it) } }
    SplitScreen(
        state = state,
        validate = model.validate,
        onPick = { model.open(mode) },
        onSelection = model::updateSelection,
        onCompressionPreset = model::compressionPreset,
        onSplit = { model.process(tool) },
        onProtect = { model.process(tool, it) },
        tool = tool,
        onCancel = { model.cancel(mode) },
        onSave = { model.save(mode) },
        saveVerb = "Download",
        savedMessage = "Download started.",
        previewResult = { index, name -> browserFilePreview(name, mode, index) { previewStagedPdf(mode, index, name, 1) } },
        useResult = { index, name -> useStagedPdf(mode, index, name, { workspace.accept(it); home() }, workspace::fail) },
        onOrganizer = model::updateOrganizer,
        pickDonor = model::openDonor,
        pickStampImage = { model.openStampImage(mode) },
        inspectContent = model::inspectContent,
        organizerPreview = { page ->
            val inputMode = if (page.source == 0) mode else "donor"
            if (page.source >= 2) null else browserFilePreview(
                listOf(inputMode, state.sourceRevision, state.donorName, state.donorCount, state.donorRevision, page.page),
                inputMode, page = page.page,
            ) { previewStagedPdf(inputMode, -1, page.label, page.page) }
        },
        previewSource = browserFilePreview(state.sourceRevision, mode) { previewStagedPdf(mode, -1, state.name.orEmpty(), 1) },
    )
    BrowserWorkspaceError(workspace)
}

private class BrowserSplitViewModel(val validate: ValidateSplitSelection) : ViewModel() {
    val state = MutableStateFlow(SplitScreenState())
    private var generation = 0

    private var workspaceId: Int? = null

    fun open(mode: String, workspace: WorkspacePdf? = null) {
        if (state.value.busy != null || workspace != null && workspaceId == workspace.id) return
        val request = ++generation
        val initial = if (workspace == null) state.value else SplitScreenState()
        state.value = initial.copy(
            busy = if (workspace == null) "Choosing PDF…" else "Checking PDF…",
            canCancel = true,
            error = null,
        )
        val opened: (String, Int, String) -> Unit = { name, count, orientations ->
            if (request == generation) {
                if (workspace != null) workspaceId = workspace.id
                if (mode == "organize") clearOrganizerDonor()
                state.value = SplitScreenState(
                    name = name,
                    repairOnly = orientations == "repair-only",
                    optimization = OptimizationOptions(action = if (orientations == "repair-only") OptimizationAction.Repair else OptimizationAction.Inspect),
                    sourceRevision = request,
                    organizer = count.takeIf { mode == "organize" }?.let(OrganizerState::from),
                    pageCount = count,
                    lockedInput = mode == "protect" && count == 0,
                    pageRotations = orientations.split(',').mapNotNull(String::toIntOrNull),
                )
            }
        }
        val failed: (String) -> Unit = { code -> if (request == generation) fail(code) }
        if (workspace != null) openWorkspacePdf(mode, opened, failed)
        else pickPdf(mode, opened, failed) {
            if (request == generation) state.value = state.value.copy(busy = null, canCancel = false)
        }
    }

    fun inspectContent() {
        if (state.value.busy != null) return
        val request = ++generation
        state.value = state.value.copy(busy = "Reading document structure…", canCancel = true, error = null)
        inspectContentStructure({ encoded ->
            if (request == generation) {
                val rows = encoded.split('\u001e')
                val header = rows.first().split('\u001f')
                val items = rows.drop(1).mapNotNull { row ->
                    val fields = row.split('\u001f')
                    if (fields.size != 6) return@mapNotNull null
                    val id = fields[1].toIntOrNull() ?: return@mapNotNull null
                    fields[0] to ContentItem(id, fields[5], fields[2].toIntOrNull() ?: 0, fields[3].toIntOrNull() ?: 0, fields[4])
                }.groupBy({ it.first }, { it.second })
                state.value = state.value.copy(
                    busy = null, canCancel = false,
                    contentInventory = ContentInventory(items["links"].orEmpty(), items["bookmarks"].orEmpty(),
                        items["layers"].orEmpty(), List(5) { header.getOrNull(it + 1).orEmpty() }, header.first() == "1", items["blocks"].orEmpty()),
                )
            }
        }, { code -> if (request == generation) fail(code) })
    }

    fun openStampImage(mode: String) {
        if (state.value.busy != null) return
        val request = ++generation
        state.value = state.value.copy(busy = "Choosing image…", canCancel = true, error = null)
        pickStampImage(mode, { name ->
            if (request == generation) {
                val current = state.value
                state.value = current.copy(stampImage = name, stamps = current.stamps.copy(hasImage = true),
                    busy = null, canCancel = false, outputs = emptyList(), saved = false)
            }
        }, { code -> if (request == generation) fail(code) }, {
            if (request == generation) state.value = state.value.copy(busy = null, canCancel = false)
        })
    }

    fun updateOrganizer(editor: OrganizerState) {
        val current = state.value
        if (current.busy != null) return
        state.value = if (editor.pages == current.organizer?.pages) current.copy(organizer = editor)
            else current.copy(organizer = editor, outputs = emptyList(), saved = false, error = null)
    }

    fun openDonor() {
        if (state.value.busy != null) return
        val request = ++generation
        state.value = state.value.copy(busy = "Checking second PDF…", canCancel = true, error = null)
        pickPdf("donor", { name, count, _ ->
            if (generation == request) {
                val current = state.value
                val editor = current.organizer?.let { old ->
                    if (old.pages.all { it.source == 1 }) OrganizerState.from(current.pageCount)
                    else old.copy(pages = old.pages.filterNot { it.source == 1 }, selected = emptySet())
                }
                state.value = current.copy(organizer = editor, donorName = name, donorCount = count,
                    donorRevision = request, outputs = emptyList(), saved = false, busy = null, canCancel = false)
            }
        }, { if (generation == request) fail(it) }, {
            if (generation == request) state.value = state.value.copy(busy = null, canCancel = false)
        })
    }

    fun compressionPreset(preset: CompressionPreset, quality: Int) {
        if (state.value.busy != null) return
        updateSelection(SplitSelection.Compress(quality))
        state.value = state.value.copy(compressionPreset = preset)
    }

    fun updateSelection(selection: SplitSelection) {
        val current = state.value
        if (current.busy != null) return
        state.value = current.withSelection(selection)
    }

    fun process(tool: SinglePdfTool, command: SplitSelection? = null) {
        val current = state.value
        if (current.busy != null) return
        if (tool == SinglePdfTool.Protect && command == null) return
        val selection = command ?: current.selection(tool)
        val validated = validate(if (current.lockedInput) 1 else current.pageCount, selection) as? SplitValidation.Valid
            ?: return
        val request = ++generation
        val action = when (tool) {
            SinglePdfTool.Organize -> "Organizing pages…"
            SinglePdfTool.Layout -> "Applying page layout…"
            SinglePdfTool.Stamps -> "Applying stamps and annotations…"
            SinglePdfTool.Security -> "Processing PDF security…"
            SinglePdfTool.Optimize -> "Working on PDF…"
            SinglePdfTool.Split -> "Splitting PDF…"
            SinglePdfTool.Extract -> "Extracting pages…"
            SinglePdfTool.Rotate -> "Rotating PDF…"
            SinglePdfTool.Watermark -> "Adding watermark…"
            SinglePdfTool.Compress -> "Compressing PDF…"
            SinglePdfTool.Protect -> "Encrypting PDF…"
        }
        state.value = current.copy(busy = action, canCancel = true, error = null, saved = false)
        val onError: (String) -> Unit = { code -> if (request == generation) fail(code) }
        if (selection is SplitSelection.Compress) {
            compressPdf(selection.quality, { original, candidate, scanApplied ->
                if (request == generation) {
                    val report = CompressionReport(original.toLong(), candidate.toLong(), scanApplied)
                    state.value = state.value.copy(
                        compression = report, busy = null, canCancel = false,
                        outputs = resultNames(current.name.orEmpty(), selection.exportAction(tool), if (report.smaller) 1 else 0),
                    )
                }
            }, onError)
            return
        }
        val ranges = validated.outputs.joinToString(",") { "${it.first}-${it.last}" }
        val ready = {
            if (request == generation) {
                val count = if (tool == SinglePdfTool.Split) validated.outputs.size else 1
                val outputs = resultNames(current.name.orEmpty(), selection.exportAction(tool), count)
                state.value = state.value.copy(outputs = outputs, busy = null, canCancel = false,
                    encryptedOutput = selection is SplitSelection.Protect, securityReport = null)
            }
        }
        if (selection is SplitSelection.Security) {
            val options = selection.options
            val marks = options.areas.joinToString(",", "[", "]") { mark ->
                val coordinates = mark.points.joinToString(",", "[", "]") { "[${it.x},${it.y}]" }
                "[${mark.page},$coordinates]"
            }
            val encoded = "{\"action\":\"${options.action.name}\",\"metadata\":${options.metadata}," +
                "\"attachments\":${options.attachments},\"actions\":${options.actions},\"layers\":${options.layers}," +
                "\"image\":${options.image},\"marks\":$marks}"
            applyPdfSecurity(encoded, { report, hasFile ->
                if (hasFile) ready()
                else if (request == generation) {
                    state.value = state.value.copy(outputs = emptyList(), busy = null, canCancel = false,
                        securityReport = SecurityReport(report.split('\u001e')))
                }
            }, onError)
        } else if (selection is SplitSelection.Sign) {
            onError("unsupported-security")
        } else if (selection is SplitSelection.Stamp) {
            val indices = layoutIndices(validated)
            applyStamps(selection.options.needsImage(), { geometry ->
                browserStampPlan(geometry, selection.options, indices)
            }, ready, onError)
        } else if (selection is SplitSelection.Optimize) {
            val opts = selection.options
            optimizePdf(ranges, opts.action.name, opts.edge, opts.info, opts.xmp, { original, result, notes, hasFile ->
                if (request == generation) {
                    state.value = state.value.copy(
                        optimizationReport = OptimizationReport(original.toLong(), result.takeIf { it >= 0 }?.toLong(), notes.split('\u001e')),
                        outputs = if (hasFile) resultNames(current.name.orEmpty(), selection.exportAction(tool), 1) else emptyList(),
                        busy = null, canCancel = false,
                    )
                }
            }, onError)
        } else if (selection is SplitSelection.Layout) {
            val indices = layoutIndices(validated)
            layoutPdf(indices.joinToString(","), selection.options.action == LayoutAction.Trim, { geometry, bounds ->
                browserLayoutPlan(geometry, bounds, indices, selection.options)
            }, ready, onError)
        } else if (selection is SplitSelection.Organize) {
            organizePdf(selection.pages.joinToString(",") { "${it.source}:${it.page}" }, ready, onError)
        } else if (selection is SplitSelection.Protect) {
            protectPdf(selection.password, selection.currentPassword.orEmpty(), selection.currentPassword != null,
                false, selection.canPrint, selection.canCopy, ready, onError)
        } else if (selection is SplitSelection.Unlock) {
            protectPdf("", selection.password, true, true, true, true, ready, onError)
        } else if (selection is SplitSelection.Watermark) {
            val style = selection.style
            watermarkPdf(
                ranges, style.text, style.position.name,
                checkNotNull(style.fontSize), checkNotNull(style.opacityPercent), checkNotNull(style.angleDegrees),
                ready, onError,
            )
        } else {
            splitPdf(tool.mode, ranges, (selection as? SplitSelection.Rotate)?.degrees ?: 0, ready, onError)
        }
    }

    fun cancel(mode: String) {
        if (!state.value.canCancel) return
        generation++
        if (mode == "organize") cancelOrganizerJobs() else cancelPdfJob(mode)
        state.value = state.value.copy(busy = null, canCancel = false)
    }

    fun save(mode: String) {
        if (state.value.busy != null || state.value.outputs.isEmpty()) return
        state.value = state.value.copy(busy = "Preparing download…", error = null)
        downloadSplit(
            mode,
            state.value.outputs.joinToString("\n"),
            resultArchiveName(state.value.outputs),
            { state.value = state.value.copy(busy = null, saved = true) },
            ::fail,
        )
    }

    private fun fail(code: String) {
        val message = when (code) {
            "protected-input" -> "This PDF is password-protected. Choose an unprotected copy."
            "unreadable-input" -> "Could not open this PDF."
            "limit-exceeded" -> "This PDF or its output exceeds the browser limit."
            "incorrect-password" -> SplitValidation.Invalid(SplitValidation.Issue.IncorrectPassword).message(0)
            "invalid-password" -> "Enter a printable ASCII password of at most 127 characters."
            "unsupported-content-edit" -> SplitValidation.Invalid(SplitValidation.Issue.UnsupportedContentEdit).message(0)
            "security-raster-limit" -> SplitValidation.Invalid(SplitValidation.Issue.SecurityRasterLimit).message(0)
            "unsupported-security" -> SplitValidation.Invalid(SplitValidation.Issue.UnsupportedSecurity).message(0)
            "stamp-image" -> "Choose a PNG or JPEG up to 8 MiB and 12 megapixels."
            "watermark-glyph" -> SplitValidation.Invalid(SplitValidation.Issue.WatermarkGlyph).message(state.value.pageCount)
            "watermark-fit" -> SplitValidation.Invalid(SplitValidation.Issue.WatermarkFit).message(state.value.pageCount)
            "interactive-layout" -> SplitValidation.Invalid(SplitValidation.Issue.InteractiveLayout).message(0)
            "unsupported-layout" -> SplitValidation.Invalid(SplitValidation.Issue.UnsupportedLayout).message(0)
            "unsupported-optimization" -> "This PDF or browser does not support the selected conversion."
            "optimization-pages" -> "Select at most 30 pages for grayscale rasterization."
            "invalid-layout" -> SplitValidation.Invalid(SplitValidation.Issue.InvalidLayout).message(0)
            "invalid-selection" -> "Check your page ranges and try again."
            else -> "Could not finish the request. Try again."
        }
        state.value = state.value.copy(busy = null, canCancel = false, error = message)
    }
}

private fun browserLayoutPlan(geometry: String, bounds: String, indices: List<Int>, options: LayoutOptions): String {
    val pages = geometry.lines().map { line ->
        val values = line.split(",").map(String::toDouble)
        LayoutPage(LayoutRect(values[0], values[1], values[2], values[3]), values[4].toInt())
    }
    if (indices.any { it !in pages.indices }) return "null"
    val trims = bounds.lineSequence().filter(String::isNotBlank).associate { line ->
        val values = line.split(",").map(String::toDouble)
        values[0].toInt() to LayoutRect(values[1], values[2], values[3], values[4])
    }
    return layoutSheets(pages, indices, options, trims).joinToString(",", "[", "]") { sheet ->
        buildString {
            append("[${sheet.width},${sheet.height}")
            sheet.placements.forEach { placement ->
                val (x, y, width, height) = placement.clip
                append(",[${placement.source},$x,$y,$width,$height")
                placement.matrix.forEach { append(",$it") }
                append("]")
            }
            append("]")
        }
    }
}
