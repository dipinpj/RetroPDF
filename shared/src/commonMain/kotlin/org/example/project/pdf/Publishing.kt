package org.example.project.pdf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class PublishingMode(val label: String) {
    Structure("Structure and alternative text"), Accessibility("Accessibility checks"),
    Archive("PDF/A-2b archive copy"), Print("PDF/X-4 checks"),
}

internal data class PublishingTag(val id: Int, val label: String, val alternate: String)
internal data class PublishingInventory(val tags: List<PublishingTag>, val checks: List<InspectRow>, val editable: Boolean, val hasTree: Boolean)
internal data class PublishingEdit(val operation: String, val id: Int = 0, val value: String = "")
internal data class Published(val name: String, val pdf: Boolean, val handle: String?)
internal interface PublishingPort {
    suspend fun open(handle: String, name: String, workspace: Boolean): InspectSource?
    suspend fun inspect(source: InspectSource): PublishingInventory
    suspend fun edit(source: InspectSource, change: PublishingEdit): ByteArray
    suspend fun archivePage(source: InspectSource, page: Int): ArchivePage
    suspend fun stage(bytes: ByteArray): String?
    suspend fun save(destination: String, result: Published)
    fun clear()
    fun close()
}

internal fun publishingAltAllowed(value: String) = value.length <= 500 && value.none { it.code < 32 || it in "\ufffe\uffff" }

internal data class PublishingState(
    val source: InspectSource? = null, val inventory: PublishingInventory? = null,
    val mode: PublishingMode = PublishingMode.Structure, val busy: String? = null, val error: String? = null,
    val result: Published? = null, val saved: Boolean = false,
)

internal class PublishingModel(private val port: PublishingPort, private val onSaved: () -> Unit = {}) : ViewModel() {
    val state = MutableStateFlow(PublishingState())
    private var active: Job? = null
    fun open(handle: String, name: String = "", workspace: Boolean = false) = work("Opening PDF") {
        port.open(handle, name, workspace)?.let { source ->
            port.clear()
            state.value = state.value.copy(source = source, inventory = null, result = null, saved = false)
            val inventory = port.inspect(source)
            state.value = state.value.copy(inventory = inventory)
        }
    }
    fun refresh() = work("Checking document") { current ->
        current.source?.let { source -> state.value = state.value.copy(inventory = port.inspect(source)) }
    }
    fun mode(mode: PublishingMode) {
        if (state.value.busy != null) return
        port.clear()
        state.value = state.value.copy(mode = mode, result = null, error = null, saved = false)
    }
    fun change(change: PublishingEdit) = work("Updating PDF structure") { current ->
        val source = current.source ?: return@work
        if (current.inventory?.editable != true) throw InspectionProblem("Choose an unsigned and unlocked PDF.")
        if (change.operation == "alt" && !publishingAltAllowed(change.value))
            throw InspectionProblem("Use up to 500 characters of plain alternative text.")
        stage(source, "structure", true, port.edit(source, change))
    }
    fun archive() = work("Preparing archival copy") { current ->
        val source = current.source ?: return@work
        if (current.inventory?.editable != true) throw InspectionProblem("Choose an unsigned and unlocked PDF.")
        if (source.count !in 1..ARCHIVE_PAGES) throw InspectionProblem("The archival copy accepts up to $ARCHIVE_PAGES pages. Split a larger PDF first.")
        val pages = (1..source.count).map { page ->
            currentCoroutineContext().ensureActive()
            state.value = state.value.copy(busy = "Rendering page $page of ${source.count}")
            port.archivePage(source, page)
        }
        stage(source, "archive", true, withContext(Dispatchers.Default) { buildArchivePdf(pages) })
    }
    fun report() = work("Preparing report") { current ->
        val source = current.source ?: return@work
        val entries = current.inventory?.checks.orEmpty().filter { it.type == current.mode.label }
        if (entries.isEmpty()) return@work
        val disclaimer = InspectRow(current.mode.label, null, "Scope", "Local screening only. Independent verification is required.")
        stage(source, "publishing-checks", false, reportInspection(listOf(disclaimer) + entries, ReportType.Json))
    }
    private suspend fun stage(source: InspectSource, action: String, pdf: Boolean, data: ByteArray) {
        val name = exportName(source.name, action).let { if (pdf) it else it.removeSuffix(".pdf") + ".json" }
        state.value = state.value.copy(result = Published(name, pdf, port.stage(data)), saved = false)
    }
    fun save(destination: String) = work("Saving file") { current ->
        current.result?.let { port.save(destination, it); state.value = state.value.copy(saved = true); onSaved() }
    }
    fun cancel() { active?.cancel() }
    private fun work(label: String, task: suspend (PublishingState) -> Unit) {
        val previous = state.value
        if (previous.busy != null) return
        active = viewModelScope.launch {
            state.value = previous.copy(busy = label, error = null)
            try { task(previous) }
            catch (error: CancellationException) { throw error }
            catch (error: InspectionProblem) { state.value = state.value.copy(error = error.message) }
            catch (_: Exception) { state.value = state.value.copy(error = "Could not process this PDF. Try another file or retry.") }
            finally { state.value = state.value.copy(busy = null) }
        }
    }
    override fun onCleared() { cancel(); port.close() }
}

@Composable
internal fun PublishingScreen(model: PublishingModel, pick: () -> Unit, save: (Published) -> Unit,
    sourcePreview: (InspectSource) -> PdfFilePreview?, resultPreview: (Published) -> PdfFilePreview?,
    use: (Published) -> Unit, web: Boolean = false) {
    val state by model.state.collectAsState()
    val enabled = state.busy == null
    val goHome = LocalCompletedExportHome.current
    val info = state.inventory
    val showBar = (state.source != null || state.busy != null) &&
        !(state.mode == PublishingMode.Structure && state.result == null && state.busy == null)
    ToolkitWorkspace(bottomBar = if (!showBar) null else { {
        val result = state.result
        when {
            result != null && state.saved -> ToolActionBar(
                if (goHome != null) "Done" else "Saved", { goHome?.invoke() }, goHome != null, icon = ToolkitIcons.Check,
            )
            result != null -> ToolActionBar(if (web) "Download" else "Save", { save(result) }, enabled, busy = state.busy)
            state.mode == PublishingMode.Archive -> ToolActionBar("Create archive copy", model::archive,
                enabled && info?.editable == true, busy = state.busy, onCancel = model::cancel.takeUnless { state.busy == "Saving file" })
            state.mode == PublishingMode.Structure -> ToolActionBar("Working", {}, false,
                busy = state.busy, onCancel = model::cancel.takeUnless { state.busy == "Saving file" })
            else -> ToolActionBar("Export check report", model::report, enabled && info != null,
                busy = state.busy, onCancel = model::cancel.takeUnless { state.busy == "Saving file" })
        }
    } }) {
        ToolHeading("Accessibility & publishing", "")
        val source = state.source
        if (source == null) ChooseFileCard("Choose a PDF to check", "Choose PDF", pick, enabled, ToolkitIcons.Accessibility)
        else PdfFileCard(source.name, "${source.count} pages", sourcePreview(source), enabled, change = pick)
        ChoiceChips(PublishingMode.entries, state.mode, { it.label }, enabled) { model.mode(it) }
        if (source != null && info == null && enabled) OutlinedButton(model::refresh) { Text("Run checks again") }
        info?.let { inventory ->
            RetroPanel {
                if (!inventory.editable) ToolMessage("Signed or protected PDFs can't be edited here.", error = true)
                when (state.mode) {
                    PublishingMode.Structure -> {
                        if (!inventory.hasTree) {
                            Text("This PDF has no tags.", style = MaterialTheme.typography.titleSmall)
                            FilledTonalButton({ model.change(PublishingEdit("tag")) }, enabled = enabled && inventory.editable) {
                                Text("Add page section tags")
                            }
                        }
                        var shown by remember(inventory) { mutableIntStateOf(12) }
                        inventory.tags.take(shown).forEach { tag -> key(tag.id) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tag.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                IconButton({ model.change(PublishingEdit("up", tag.id)) }, enabled = enabled && inventory.editable) {
                                    Icon(ToolkitIcons.ChevronDown, "Move earlier", Modifier.size(20.dp).graphicsLayer { rotationZ = 180f })
                                }
                                IconButton({ model.change(PublishingEdit("down", tag.id)) }, enabled = enabled && inventory.editable) {
                                    Icon(ToolkitIcons.ChevronDown, "Move later", Modifier.size(20.dp))
                                }
                            }
                            if (tag.label.trim() == "Figure") {
                                var draft by remember(tag) { mutableStateOf(tag.alternate) }
                                OutlinedTextField(draft, { draft = it.take(500) }, modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.medium,
                                    enabled = enabled && inventory.editable, label = { Text("Alternative text") },
                                    trailingIcon = {
                                        IconButton({ model.change(PublishingEdit("alt", tag.id, draft)) },
                                            enabled = enabled && inventory.editable && draft != tag.alternate) {
                                            Icon(ToolkitIcons.Check, "Apply alternative text", Modifier.size(20.dp))
                                        }
                                    })
                            }
                        } }
                        if (inventory.tags.size > shown) TextButton({ shown += 24 }) { Text("Show more tags") }
                    }
                    PublishingMode.Archive -> {
                        Text("Creates an image-only PDF/A-2b copy. Text selection, links, fields and tags are removed.",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> {
                        inventory.checks.filter { it.type == state.mode.label }.forEach {
                            Column {
                                Text(it.name, style = MaterialTheme.typography.titleSmall)
                                Text(it.value, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        state.error?.let { ToolMessage(it, error = true) }
        state.result?.let { result ->
            Column(Modifier.revealOnAppear(result.name), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (result.pdf) PdfResultActions(listOf(result.name), enabled, { _, _ -> resultPreview(result) }, { _, _ -> use(result) })
                else RetroPanel {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SuccessBadge(32.dp)
                        Text(result.name, style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (state.saved) ToolMessage(if (web) "Download started." else "Saved successfully.")
            }
        }
    }
}
