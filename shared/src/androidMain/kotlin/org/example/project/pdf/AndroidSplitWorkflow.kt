package org.example.project.pdf

import android.animation.ValueAnimator
import android.os.Build
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.remember
import org.koin.compose.KoinApplication
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.koinConfiguration
import org.koin.dsl.module
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AndroidSplitWorkflow(
    onExportCompleted: () -> Unit = {},
    onCompletedExportHome: () -> Unit = {},
    openPrivacyOptions: (() -> Unit)? = null,
    onHomeChanged: (Boolean) -> Unit = {},
    homeSettings: (@Composable () -> Unit)? = null,
    systemBarAppearance: (Boolean) -> Unit = {},
) {
    val appContext = LocalContext.current.applicationContext
    val onboarding = remember(appContext) { appContext.getSharedPreferences("toolkit-ui", Context.MODE_PRIVATE) }
    val introSeen = remember(onboarding) { onboarding.getBoolean("intro-seen", false) }
    val noMotion = Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()
    val platformModule = remember(appContext) {
        module {
            viewModel { AndroidPdfWorkspace(appContext) }
            single { AndroidPdfSplitter(appContext, get()) }
            viewModel { AndroidSplitViewModel(appContext, get(), get(), onExportCompleted) }
            viewModel { MergeViewModel(AndroidMergePort(appContext, get()), onExportCompleted) }
            viewModel { PublishingModel(AndroidPublishingPort(appContext), onExportCompleted) }
            viewModel { InspectionViewModel(AndroidInspectionPort(appContext), onExportCompleted) }
            viewModel { FormsViewModel(AndroidFormsPort(appContext), onExportCompleted) }
            viewModel { ScanViewModel(AndroidScanPort(appContext), onExportCompleted) }
            viewModel { PdfExportViewModel(AndroidPdfExportPort(appContext), onExportCompleted) }
            viewModel { ConversionViewModel(AndroidConversionPort(appContext), onExportCompleted) }
            viewModel { ImagePdfViewModel(AndroidImagePdfPort(appContext), onExportCompleted) }
        }
    }
    KoinApplication(configuration = koinConfiguration { modules(splitModule, platformModule) }) {
        val workspace = koinViewModel<AndroidPdfWorkspace>()
        PdfToolNavigation(
            homePdfPicker = { AndroidHomePdf(workspace) },
            linkImport = { done ->
                LinkImportScreen(workspace::loadUrl, workspace.copying, workspace.error, workspace.selected?.id, done)
            },
            homeFileOpen = workspace.selected != null,
            recents = workspace.recents,
            openRecent = workspace::openRecent,
            recentPreview = { entry ->
                androidFilePreview(appContext, entry.key, entry.name, key = "recent-${entry.key}") { _, _ -> }
            },
            introSeen = introSeen,
            initialAppearance = remember(onboarding) { onboarding.getString("appearance", "System") ?: "System" },
            appearanceChanged = { appearance, dark ->
                if (onboarding.getString("appearance", "System") != appearance) {
                    onboarding.edit().putString("appearance", appearance).apply()
                }
                systemBarAppearance(dark)
            },
            completeIntro = { onboarding.edit().putBoolean("intro-seen", true).apply() },
            reducedMotion = noMotion,
            registerBack = { enabled, back -> BackHandler(enabled, back) },
            onCompletedExportHome = onCompletedExportHome,
            openPrivacyOptions = openPrivacyOptions,
            onHomeChanged = onHomeChanged,
            homeSettings = homeSettings,
            organize = { AndroidSplitContent(koinViewModel(key = "organize"), workspace, SinglePdfTool.Organize) },
            layout = { AndroidSplitContent(koinViewModel(key = "layout"), workspace, SinglePdfTool.Layout) },
            stamps = { AndroidSplitContent(koinViewModel(key = "stamps"), workspace, SinglePdfTool.Stamps) },
            security = { AndroidSplitContent(koinViewModel(key = "security"), workspace, SinglePdfTool.Security) },
            optimize = { AndroidSplitContent(koinViewModel(key = "optimize"), workspace, SinglePdfTool.Optimize) },
            split = { AndroidSplitContent(koinViewModel(), workspace) },
            merge = { AndroidMergeContent(workspace) },
            extract = { AndroidSplitContent(koinViewModel(key = "extract"), workspace, SinglePdfTool.Extract) },
            rotate = { AndroidSplitContent(koinViewModel(key = "rotate"), workspace, SinglePdfTool.Rotate) },
            publishing = { AndroidPublishing(workspace) },
            inspect = { AndroidInspection(workspace) },
            forms = { AndroidForms(workspace) },
            scan = { AndroidScan(workspace) },
            export = { AndroidPdfExport(workspace) },
            convert = { AndroidConversion(workspace) },
            images = { AndroidImagePdfContent(workspace) },
            watermark = { AndroidSplitContent(koinViewModel(key = "watermark"), workspace, SinglePdfTool.Watermark) },
            compress = { AndroidSplitContent(koinViewModel(key = "compress"), workspace, SinglePdfTool.Compress) },
            protect = { AndroidSplitContent(koinViewModel(key = "protect"), workspace, SinglePdfTool.Protect) },
        )
    }
}

@Composable
private fun AndroidHomePdf(workspace: AndroidPdfWorkspace) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) workspace.pick(uri)
    }
    val selected = workspace.selected
    val context = LocalContext.current
    var open by remember { mutableStateOf<WorkspacePdf?>(null) }
    val pick = { picker.launch(arrayOf("application/pdf")) }
    if (selected == null) {
        HomePdfPicker(pick, workspace::loadUrl, workspace.copying)
    } else {
        PdfFileCard(selected.name, "Tap to preview",
            androidFilePreview(context, selected.handle, selected.name, selected.id, maxEdge = 480) { _, _ -> open = selected },
            locked = workspace.locked, change = pick, remove = workspace::clear,
            pages = selected.pages, bytes = selected.bytes)
    }
    open?.let { file -> AndroidPdfPreview(file.handle, file.name) { open = null } }

    workspace.error?.let { message ->
        ToolMessage(message, error = true)
        TextButton(workspace::dismissError) { Text("Dismiss") }
    }
}

@Composable
private fun AndroidSplitContent(model: AndroidSplitViewModel, workspace: AndroidPdfWorkspace, tool: SinglePdfTool = SinglePdfTool.Split) {
    val selected = workspace.selected
    LaunchedEffect(selected?.id) {
        if (selected != null) model.open(Uri.parse(selected.handle), tool, selected)
    }
    val state by model.state.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.open(uri, tool)
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) model.save(uri)
    }
    val saveZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) model.save(uri)
    }
    val donorPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.openDonor(it)
    }
    val stampImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.openStampImage(it)
    }
    val certificatePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.openCertificate(it)
    }
    var pagePreview by remember { mutableStateOf<Triple<String, String, Int>?>(null) }
    pagePreview?.let { (path, name, index) -> AndroidPdfPreview(path, name, index) { pagePreview = null } }
    val context = LocalContext.current
    AndroidResultControls(workspace) { preview, use ->
        SplitScreen(
            state = state,
            validate = model.validate,
            onPick = { picker.launch(arrayOf("application/pdf")) },
            onSelection = model::updateSelection,
            onCompressionPreset = model::compressionPreset,
            onSplit = { model.process(tool) },
            onProtect = { model.process(tool, it) },
            tool = tool,
            onCancel = model::cancel,
            onSave = { zip ->
                if (zip) saveZip.launch(resultArchiveName(state.outputs))
                else savePdf.launch(state.outputs.single())
            },
            previewResult = { index, name -> androidFilePreview(context, model.outputPath(index), name, open = preview) },
            useResult = { index, name -> model.outputPath(index)?.let { use(it, name) } },
            previewSource = androidFilePreview(context, model.sourcePath(), state.name.orEmpty(), state.sourceRevision, open = preview),
            onOrganizer = model::updateOrganizer,
            inspectContent = model::inspectContent,
            pickCertificate = { certificatePicker.launch(arrayOf("application/x-pkcs12", "application/octet-stream", "*/*")) },
            pickStampImage = { stampImagePicker.launch(arrayOf("image/png", "image/jpeg")) },
            pickDonor = { donorPicker.launch(arrayOf("application/pdf")) },
            organizerPreview = { page ->
                val path = model.organizerPath(page.source)
                androidFilePreview(context, path, page.label, path to page.page, page.page - 1,
                    preferPlatformRenderer = tool == SinglePdfTool.Organize) { file, label ->
                    pagePreview = Triple(file, label, page.page - 1)
                }
            },
        )
    }
}

private class AndroidSplitViewModel(
    private val context: Context,
    val validate: ValidateSplitSelection,
    private val splitter: AndroidPdfSplitter,
    private val onExportCompleted: () -> Unit,
) : ViewModel() {
    val state = MutableStateFlow(SplitScreenState())
    private var stampImageBytes: ByteArray? = null
    private var certificateBytes: ByteArray? = null
    private var activeJob: Job? = null
    private var source: File? = null
    private var donor: File? = null
    private var staged: StagedPdfSplit.Ready? = null

    private var workspaceId: Int? = null
    private var sourceRevision = 0

    fun outputPath(index: Int): String? = staged?.files?.getOrNull(index)?.absolutePath

    fun sourcePath(): String? = source?.absolutePath

    fun open(uri: Uri, tool: SinglePdfTool, workspace: WorkspacePdf? = null) {
        if (workspace != null && workspaceId == workspace.id) return
        if (workspace != null && state.value.busy == null) {
            source?.delete()
            source = null
            clearStaged()
            state.value = SplitScreenState()
        }
        runJob("Inspecting PDF…", "Could not open this PDF.") {
            var pending: File? = null
            try {
                val inspected = withContext(Dispatchers.IO) {
                    val file = File.createTempFile("split-input-", ".pdf", context.cacheDir)
                    pending = file
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            var total = 0L
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                total += read
                                if (total > 20L * 1024 * 1024) throw SplitFailure("Choose a PDF of 20 MiB or less.")
                                output.write(buffer, 0, read)
                            }
                        }
                    } ?: throw IOException("Input stream unavailable")
                    val inspection = splitter.inspect(file, rotations = tool == SinglePdfTool.Rotate)
                    if (inspection == null && tool != SinglePdfTool.Protect) {
                        throw SplitFailure("This PDF is password-protected. Choose an unprotected copy.")
                    }
                    if (inspection != null && inspection.pageCount !in 1..2000) throw SplitFailure("Choose a PDF with 1 to 2,000 pages.")
                    val resolver = context.contentResolver
                    val name = workspace?.name ?: resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: "Selected PDF"
                    name to inspection
                }
                if (workspace != null) workspaceId = workspace.id
                source?.delete()
                clearStaged()
                source = pending
                donor?.delete()
                donor = null
                stampImageBytes = null
                certificateBytes?.fill(0)
                certificateBytes = null
                pending = null
                state.value = SplitScreenState(
                    name = inspected.first,
                    sourceRevision = ++sourceRevision,
                    organizer = inspected.second?.pageCount?.takeIf { tool == SinglePdfTool.Organize }?.let(OrganizerState::from),
                    pageCount = inspected.second?.pageCount ?: 0,
                    lockedInput = inspected.second == null,
                    pageRotations = inspected.second?.rotations.orEmpty(),
                )
            } finally {
                pending?.delete()
            }
        }
    }

    fun inspectContent() = runJob("Reading document structure…", "Could not inspect this PDF.") {
        val input = source ?: return@runJob
        val inventory = withContext(Dispatchers.IO) { splitter.inspectContent(input) { ensureActive() } }
        state.value = state.value.copy(contentInventory = inventory)
    }

    fun openCertificate(uri: Uri) = runJob("Reading certificate…", "Choose a PKCS#12 file up to 1 MiB.") {
        val (bytes, name) = withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val buffer = ByteArray(1024 * 1024 + 1)
            val length = try {
                val input = resolver.openInputStream(uri) ?: throw IOException("Certificate unavailable")
                input.use {
                    var size = 0
                    while (size < buffer.size) {
                        ensureActive()
                        val count = it.read(buffer, size, buffer.size - size)
                        if (count < 0) break
                        size += count
                    }
                    if (size !in 1 until buffer.size) throw IOException("Invalid certificate size")
                    size
                }
            } catch (error: Exception) {
                buffer.fill(0)
                throw error
            }
            val title = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "Selected PKCS#12 file"
            val owned = buffer.copyOf(length)
            buffer.fill(0)
            owned to title
        }
        certificateBytes?.fill(0)
        certificateBytes = bytes
        clearStaged()
        state.value = state.value.copy(certificate = name, outputs = emptyList(), saved = false)
    }

    fun openStampImage(uri: Uri) = runJob("Checking image…", "Choose a PNG or JPEG up to 8 MiB and 12 megapixels.") {
        val (bytes, name) = withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val input = resolver.openInputStream(uri) ?: throw IOException("Image unavailable")
            val buffer = java.io.ByteArrayOutputStream()
            input.use {
                val block = ByteArray(8192)
                while (true) {
                    ensureActive()
                    val length = it.read(block)
                    if (length < 0) break
                    if (buffer.size() + length > STAMP_IMAGE_BYTES) throw IOException("Image limit")
                    buffer.write(block, 0, length)
                }
            }
            val bytes = buffer.toByteArray()
            stampImageFile(bytes)
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "Watermark image"
            bytes to name
        }
        clearStaged()
        stampImageBytes = bytes
        state.value = state.value.copy(stampImage = name, stamps = state.value.stamps.copy(hasImage = true),
            outputs = emptyList(), saved = false)
    }

    fun organizerPath(slot: Int): String? = when (slot) {
        0 -> source?.absolutePath
        1 -> donor?.absolutePath
        else -> null
    }

    fun updateOrganizer(editor: OrganizerState) {
        val current = state.value
        if (current.busy != null) return
        if (editor.pages != current.organizer?.pages) clearStaged()
        state.value = if (editor.pages == current.organizer?.pages) current.copy(organizer = editor)
            else current.copy(organizer = editor, outputs = emptyList(), saved = false, error = null)
    }

    fun openDonor(uri: Uri) = runJob("Checking second PDF…", "Could not open the second PDF.") {
        var pending: File? = null
        try {
            val (name, count) = withContext(Dispatchers.IO) {
                val local = File.createTempFile("organizer-donor-", ".pdf", context.cacheDir)
                pending = local
                val limit = MERGE_MAX_BYTES - (source?.length() ?: 0)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    local.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > limit) throw SplitFailure("The combined PDFs must be 20 MiB or less.")
                            output.write(buffer, 0, read)
                        }
                    }
                } ?: throw IOException("Input unavailable")
                val count = splitter.pageCount(local) ?: throw SplitFailure("Choose an unprotected second PDF.")
                if (count !in 1..ORGANIZER_LIMIT) throw SplitFailure("Choose a second PDF with 1 to 2,000 pages.")
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: "Second PDF"
                name to count
            }
            donor?.delete()
            donor = pending
            pending = null
            clearStaged()
            val current = state.value
            val editor = current.organizer?.let { old ->
                if (old.pages.all { it.source == 1 }) OrganizerState.from(current.pageCount)
                else old.copy(pages = old.pages.filterNot { it.source == 1 }, selected = emptySet())
            }
            state.value = current.copy(donorName = name, donorCount = count, organizer = editor, outputs = emptyList())
        } finally {
            pending?.delete()
        }
    }

    fun compressionPreset(preset: CompressionPreset, quality: Int) {
        if (state.value.busy != null) return
        updateSelection(SplitSelection.Compress(quality))
        state.value = state.value.copy(compressionPreset = preset)
    }

    fun updateSelection(selection: SplitSelection) {
        val current = state.value
        if (current.busy != null) return
        clearStaged()
        state.value = current.withSelection(selection)
    }

    fun process(tool: SinglePdfTool, command: SplitSelection? = null) {
        val input = source ?: return
        if (tool == SinglePdfTool.Protect && command == null) return
        val selection = command ?: state.value.selection(tool)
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
        runJob(action, "Could not process this PDF.") {
            var pending: StagedPdfSplit.Ready? = null
            try {
                val result = withContext(Dispatchers.IO) {
                    val staged = if (selection is SplitSelection.Organize) {
                        splitter.organize(input, donor, selection) { ensureActive() }
                    } else if (selection is SplitSelection.Stamp) {
                        splitter.stamps(input, selection, stampImageBytes.takeIf { selection.options.needsImage() }) { ensureActive() }
                    } else if (selection is SplitSelection.Security || selection is SplitSelection.Sign) {
                        val image = stampImageBytes.takeIf { selection is SplitSelection.Security &&
                            selection.options.action == SecurityAction.Visible && selection.options.image }
                        splitter.security(input, selection, image, certificateBytes) { ensureActive() }
                    } else splitter.split(input, selection) { ensureActive() }
                    staged.also {
                        pending = it as? StagedPdfSplit.Ready
                    }
                }
                when (result) {
                    is StagedPdfSplit.Ready -> {
                        clearStaged()
                        staged = result
                        pending = null
                        state.value = state.value.copy(outputs = resultNames(state.value.name.orEmpty(), selection.exportAction(tool), result.files.size), compression = result.compression, optimizationReport = result.optimization,
                            securityReport = null, encryptedOutput = selection is SplitSelection.Protect)
                    }
                    is StagedPdfSplit.SecurityOnly -> {
                        clearStaged()
                        state.value = state.value.copy(outputs = emptyList(), securityReport = result.report)
                    }
                    is StagedPdfSplit.OptimizationOnly -> {
                        clearStaged()
                        state.value = state.value.copy(outputs = emptyList(), optimizationReport = result.report)
                    }
                    is StagedPdfSplit.NoSavings -> {
                        clearStaged()
                        state.value = state.value.copy(outputs = emptyList(), compression = result.report)
                    }
                    is StagedPdfSplit.Invalid -> throw SplitFailure(result.validation.message(state.value.pageCount))
                    StagedPdfSplit.ProtectedInput -> throw SplitFailure("This PDF is password-protected.")
                    StagedPdfSplit.UnreadableInput, StagedPdfSplit.StagingFailed -> throw IOException("Split failed")
                }
            } finally {
                pending?.directory?.deleteRecursively()
            }
        }
    }

    fun save(uri: Uri) {
        val files = staged?.files ?: return
        runJob("Saving…", "Could not finish saving. A partial file may remain at the chosen destination.", canCancel = false) {
            withContext(Dispatchers.IO) {
                val destination = context.contentResolver.openOutputStream(uri)
                    ?: throw IOException("Output stream unavailable")
                destination.use { output ->
                    if (files.size == 1) {
                        files.single().inputStream().use { it.copyTo(output) }
                    } else {
                        ZipOutputStream(output).use { zip ->
                            for ((index, file) in files.withIndex()) {
                                ensureActive()
                                zip.putNextEntry(ZipEntry(state.value.outputs[index]))
                                file.inputStream().use { it.copyTo(zip) }
                                zip.closeEntry()
                            }
                        }
                    }
                }
            }
            onExportCompleted()
            state.value = state.value.copy(saved = true)
        }
    }

    fun cancel() {
        if (!state.value.canCancel) return
        state.value = state.value.copy(busy = "Canceling…", canCancel = false)
        activeJob?.cancel()
    }

    private fun runJob(
        label: String,
        failure: String,
        canCancel: Boolean = true,
        work: suspend () -> Unit,
    ) {
        if (state.value.busy != null) return
        state.value = state.value.copy(busy = label, error = null, saved = false, canCancel = canCancel)
        activeJob = viewModelScope.launch {
            try {
                work()
            } catch (error: SplitFailure) {
                state.value = state.value.copy(error = error.message)
            } catch (_: IOException) {
                state.value = state.value.copy(error = failure)
            } catch (_: SecurityException) {
                state.value = state.value.copy(error = failure)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Malformed PDFs can make the engine throw runtime exceptions; never crash the app.
                state.value = state.value.copy(error = failure)
            } finally {
                state.value = state.value.copy(busy = null, canCancel = false)
            }
        }
    }

    private fun clearStaged() {
        staged?.directory?.deleteRecursively()
        staged = null
    }

    override fun onCleared() {
        certificateBytes?.fill(0)
        certificateBytes = null
        donor?.delete()
        source?.delete()
        clearStaged()
    }

    private class SplitFailure(message: String) : IOException(message)
}
