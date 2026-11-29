package org.example.project.pdf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
    ToolkitWorkspace {
        ToolHeading("Accessibility & publishing", "Review document structure and prepare a copy for publishing.")
        RetroPanel {
            OutlinedButton(pick, enabled = enabled) { Text(if (state.source == null) "Choose PDF" else "Change PDF") }
            state.source?.let { PdfFileCard(it.name, "${it.count} pages", sourcePreview(it), enabled) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PublishingMode.entries.forEach { mode ->
                    FilterChip(state.mode == mode, { model.mode(mode) }, enabled = enabled, label = { Text(mode.label) })
                }
            }
        }
        if (state.source != null && state.inventory == null && enabled) OutlinedButton(model::refresh) { Text("Retry checks") }
        state.inventory?.let { info ->
            RetroPanel {
                if (!info.editable) Text("Signed or protected copies cannot be edited here.")
                when (state.mode) {
                    PublishingMode.Structure -> {
                        Text("Change the order of sibling tags or edit descriptions on existing Figure tags.")
                        if (!info.hasTree) {
                            Text("Add page-level section tags to simple untagged PDFs. This requires a manual accessibility review.")
                            Button({ model.change(PublishingEdit("tag")) }, enabled = enabled && info.editable) { Text("Add page sections") }
                        }
                        var start by remember(info) { mutableIntStateOf(0) }
                        if (info.tags.size > 8) FlowRow {
                            TextButton({ start -= 8 }, enabled = start > 0) { Text("Previous tags") }
                            TextButton({ start += 8 }, enabled = start + 8 < info.tags.size) { Text("Next tags") }
                        }
                        info.tags.drop(start).take(8).forEach { tag -> key(tag.id) {
                            Text(tag.label, style = MaterialTheme.typography.titleMedium)
                            FlowRow {
                                TextButton({ model.change(PublishingEdit("up", tag.id)) }, enabled = enabled && info.editable) { Text("Move earlier") }
                                TextButton({ model.change(PublishingEdit("down", tag.id)) }, enabled = enabled && info.editable) { Text("Move later") }
                            }
                            if (tag.label.trim() == "Figure") {
                                var draft by remember(tag) { mutableStateOf(tag.alternate) }
                                OutlinedTextField(draft, { draft = it.take(500) }, modifier = Modifier.fillMaxWidth(),
                                    enabled = enabled && info.editable, label = { Text("Alternative text") })
                                OutlinedButton({ model.change(PublishingEdit("alt", tag.id, draft)) }, enabled = enabled && info.editable) { Text("Prepare figure edit") }
                            }
                        } }
                        Text("To make another edit on the resulting copy, open it from Home.")
                    }
                    PublishingMode.Archive -> {
                        Text("Creates an image-only PDF/A-2b candidate. Text selection, interactive fields, links, and tags are lost. Verify the saved copy using veraPDF.")
                        Button(model::archive, enabled = enabled && info.editable) { Text("Prepare archive copy") }
                    }
                    else -> {
                        Text("These checks screen for common issues. Independent validation and human review are still required.")
                        info.checks.filter { it.type == state.mode.label }.forEach {
                            Text(it.name, style = MaterialTheme.typography.titleMedium)
                            Text(it.value)
                        }
                        Button(model::report, enabled = enabled) { Text("Prepare check report") }
                    }
                }
            }
        }
        state.busy?.let { JobProgress(it, model::cancel.takeUnless { state.busy == "Saving file" }) }
        state.error?.let { ToolMessage(it, error = true) }
        state.result?.let { result ->
            RetroPanel {
                if (result.pdf) PdfResultActions(listOf(result.name), enabled, { _, _ -> resultPreview(result) }, { _, _ -> use(result) })
                else Text(result.name)
                Button({ save(result) }, enabled = enabled) { Text(if (web) "Download" else "Save file") }
                if (state.saved) ToolMessage(if (web) "Download started." else "Saved successfully.")
            }
        }
    }
}
