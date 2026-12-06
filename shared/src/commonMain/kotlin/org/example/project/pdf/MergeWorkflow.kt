package org.example.project.pdf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal const val MERGE_MAX_BYTES = 20L * 1024 * 1024
internal const val MERGE_MAX_PAGES = 2000
internal const val MERGE_MAX_FILES = 30

internal data class MergeInput(val id: String, val name: String, val pages: Int, val bytes: Long)

internal fun validateMerge(inputs: List<MergeInput>): String? = when {
    inputs.size < 2 -> "Add at least two PDFs."
    inputs.size > MERGE_MAX_FILES -> "Choose at most $MERGE_MAX_FILES PDFs."
    inputs.any { it.pages !in 1..MERGE_MAX_PAGES || it.bytes !in 1..MERGE_MAX_BYTES } ->
        "One or more PDFs exceed the merge limits."
    inputs.sumOf { it.pages } > MERGE_MAX_PAGES -> "Choose PDFs with at most $MERGE_MAX_PAGES pages in total."
    inputs.sumOf { it.bytes } > MERGE_MAX_BYTES -> "Choose PDFs with a combined size of 20 MiB or less."
    else -> null
}

internal class MergeFailure(message: String) : Exception(message)

internal interface MergePort {
    suspend fun inspect(handle: String): MergeInput?
    suspend fun merge(inputs: List<MergeInput>)
    suspend fun export(destination: String, name: String)
    fun remove(input: MergeInput)
    fun localInput(id: String): String? = null
    fun localOutput(): String? = null
    fun clearOutput()
    fun close()
}

internal data class MergeState(
    val inputs: List<MergeInput> = emptyList(),
    val busy: String? = null,
    val canCancel: Boolean = false,
    val ready: Boolean = false,
    val outputName: String = "",
    val saved: Boolean = false,
    val error: String? = null,
)

internal class MergeViewModel(
    private val port: MergePort,
    private val onExportCompleted: () -> Unit = {},
) : ViewModel() {
    val state = MutableStateFlow(MergeState())
    private var active: Job? = null
    private var workspaceId: Int? = null

    fun add(handle: String, workspace: WorkspacePdf? = null) {
        if (workspace == null && state.value.inputs.size >= MERGE_MAX_FILES) return
        if (workspace != null && workspaceId == workspace.id) return
        run("Inspecting PDF…") {
            if (workspace != null) {
                state.value.inputs.forEach(port::remove)
                port.clearOutput()
                state.value = state.value.copy(inputs = emptyList(), ready = false)
            }
            val input = port.inspect(handle) ?: return@run
            val combined = if (workspace == null) state.value.inputs + input
                else listOf(input.copy(name = workspace.name))
            val problem = validateMerge(combined).takeIf { combined.size > 1 }
            if (problem != null) {
                port.remove(input)
                throw MergeFailure(problem)
            }
            if (workspace != null) workspaceId = workspace.id
            edit(combined)
        }
    }

    fun remove(index: Int) {
        val current = state.value
        if (current.busy != null || index !in current.inputs.indices) return
        port.remove(current.inputs[index])
        edit(current.inputs.filterIndexed { i, _ -> i != index })
    }

    fun move(from: Int, to: Int) {
        val current = state.value
        if (current.busy != null || from !in current.inputs.indices || to !in current.inputs.indices || from == to) return
        edit(current.inputs.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun merge() {
        val snapshot = state.value.inputs.toList()
        if (state.value.busy != null) return
        val problem = validateMerge(snapshot)
        if (problem != null) {
            state.value = state.value.copy(error = problem)
            return
        }
        run("Merging PDFs…") {
            port.merge(snapshot)
            val name = exportName(snapshot.first().name, "merged")
            state.value = state.value.copy(ready = true, outputName = name)
        }
    }

    fun save(destination: String) {
        if (!state.value.ready) return
        run("Preparing export…", canCancel = false) {
            port.export(destination, state.value.outputName)
            onExportCompleted()
            state.value = state.value.copy(saved = true)
        }
    }

    fun localInput(id: String): String? = port.localInput(id)

    fun localOutput(): String? = port.localOutput()

    fun cancel() {
        if (!state.value.canCancel) return
        state.value = state.value.copy(busy = "Canceling…", canCancel = false)
        active?.cancel()
    }

    private fun edit(inputs: List<MergeInput>) {
        port.clearOutput()
        state.value = state.value.copy(inputs = inputs, ready = false, saved = false, error = null)
    }

    private fun run(label: String, canCancel: Boolean = true, body: suspend () -> Unit) {
        if (state.value.busy != null) return
        state.value = state.value.copy(busy = label, canCancel = canCancel, error = null, saved = false)
        active = viewModelScope.launch {
            try {
                body()
            } catch (error: MergeFailure) {
                state.value = state.value.copy(error = error.message)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.value = state.value.copy(error = "Could not merge these PDFs. Check the files and try again.")
            } finally {
                state.value = state.value.copy(busy = null, canCancel = false)
            }
        }
    }

    override fun onCleared() {
        port.close()
    }
}

@Composable
internal fun MergeScreen(
    model: MergeViewModel,
    pick: () -> Unit,
    save: () -> Unit,
    download: Boolean = false,
    inputPreview: ((MergeInput) -> PdfFilePreview?)? = null,
    previewResult: ((Int, String) -> PdfFilePreview?)? = null,
    useResult: ((Int, String) -> Unit)? = null,
) {
    val state by model.state.collectAsState()
    val enabled = state.busy == null
    val goHome = LocalCompletedExportHome.current
    val problem = validateMerge(state.inputs)
    ToolkitWorkspace(bottomBar = {
        when {
            state.ready && state.saved -> ToolActionBar(
                if (goHome != null) "Done" else "Saved", { goHome?.invoke() }, goHome != null, icon = ToolkitIcons.Check,
            )
            state.ready -> ToolActionBar(if (download) "Download PDF" else "Save PDF", save, enabled, busy = state.busy)
            else -> ToolActionBar(
                if (state.inputs.size >= 2) "Merge ${state.inputs.size} PDFs" else "Merge PDFs",
                model::merge, enabled && problem == null,
                busy = state.busy, onCancel = model::cancel.takeIf { state.canCancel },
            )
        }
    }) {
        ToolHeading("Merge PDF", if (state.inputs.size > 1) "Drag files into the order you want." else "Add two or more PDFs.")
        if (state.inputs.isEmpty()) {
            ChooseFileCard("Add the PDFs to combine", "Add PDFs", pick, enabled)
        } else {
            ReorderableColumn(state.inputs, { it.id }, model::move, enabled) { input, index, _, handle ->
                MergeItem(input, index, enabled, inputPreview?.invoke(input), handle) { model.remove(index) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(pick, enabled = enabled && state.inputs.size < MERGE_MAX_FILES) {
                    Icon(ToolkitIcons.Plus, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add PDF")
                }
                Spacer(Modifier.weight(1f))
                val pages = state.inputs.sumOf { it.pages }
                Text("$pages ${if (pages == 1) "page" else "pages"}", style = MaterialTheme.typography.labelLarge,
                    fontFamily = homeMono(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        state.error?.let { ToolMessage(it, error = true) }
        if (state.ready) {
            Column(Modifier.revealOnAppear(state.outputName), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PdfResultActions(listOf(state.outputName), enabled, previewResult, useResult)
                if (state.saved) ToolMessage(if (download) "Download started." else "Saved successfully.")
            }
        }
    }
}

@Composable
private fun MergeItem(
    input: MergeInput,
    index: Int,
    enabled: Boolean,
    preview: PdfFilePreview?,
    handle: Modifier,
    remove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = colors.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box {
                PdfThumbnail(preview, modifier = Modifier.size(46.dp, 60.dp)
                    .then(if (preview != null) Modifier.clickable(enabled = enabled, onClick = preview.open) else Modifier))
                Surface(Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 6.dp), shape = CircleShape,
                    color = colors.primary, contentColor = colors.onPrimary) {
                    Text("${index + 1}", Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall, fontFamily = homeMono())
                }
            }
            Column(Modifier.weight(1f)) {
                Text(input.name, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text("${input.pages} ${if (input.pages == 1) "page" else "pages"} · ${formatBytes(input.bytes)}",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            IconButton(remove, enabled = enabled) {
                Icon(ToolkitIcons.Close, "Remove ${input.name}", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
            DragGrip(handle)
        }
    }
}
