package org.example.project.pdf

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
    ToolkitWorkspace {
        ToolHeading("Merge PDF", "Add PDFs in the order they should appear.")
        RetroPanel {
            if (state.inputs.isEmpty()) {
                Button(onClick = pick, enabled = enabled) { Text("Add PDF") }
            } else {
                OutlinedButton(onClick = pick, enabled = enabled && state.inputs.size < MERGE_MAX_FILES) { Text("Add PDF") }
            }
            state.inputs.forEachIndexed { index, input ->
                key(input.id) {
                    var rowHeight by remember { mutableIntStateOf(1) }
                    Card(Modifier.fillMaxWidth().onSizeChanged { rowHeight = it.height.coerceAtLeast(1) }) {
                        Column(Modifier.padding(12.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Text("↕ Drag", Modifier.pointerInput(enabled, index, state.inputs.size, rowHeight) {
                                    if (enabled) {
                                        var offset = 0f
                                        detectVerticalDragGestures(
                                            onDragStart = { offset = 0f },
                                            onDragEnd = {
                                                val target = (index + (offset / rowHeight).roundToInt())
                                                    .coerceIn(state.inputs.indices)
                                                model.move(index, target)
                                            },
                                        ) { change, amount ->
                                            change.consume()
                                            offset += amount
                                        }
                                    }
                                }.padding(8.dp))
                            }
                            PdfFileCard(input.name, "File ${index + 1} · ${input.pages} ${if (input.pages == 1) "page" else "pages"}",
                                inputPreview?.invoke(input), enabled)
                            FlowRow {
                                TextButton(onClick = { model.move(index, index - 1) }, enabled = enabled && index > 0) { Text("Move up") }
                                TextButton(onClick = { model.move(index, index + 1) }, enabled = enabled && index < state.inputs.lastIndex) { Text("Move down") }
                                TextButton(onClick = { model.remove(index) }, enabled = enabled) { Text("Remove") }
                            }
                        }
                    }
                }
            }
            if (state.inputs.isNotEmpty()) {
                val pages = state.inputs.sumOf { it.pages }
                Text("$pages ${if (pages == 1) "page" else "pages"} in the merged PDF")
                Text("Merging may affect bookmarks, forms, and digital signatures.")
            }
            if (state.inputs.isNotEmpty()) {
                Button(onClick = model::merge, enabled = enabled && validateMerge(state.inputs) == null) { Text("Merge PDFs") }
            }
        }
        state.busy?.let { JobProgress(it, model::cancel.takeIf { state.canCancel }) }
        state.error?.let { ToolMessage(it, error = true) }
        if (state.ready) {
            RetroPanel {
                Text(if (download) "Ready to download" else "Ready to save", style = MaterialTheme.typography.titleLarge)
                PdfResultActions(listOf(state.outputName), enabled, previewResult, useResult)
                Button(save, enabled = enabled) { Text(if (download) "Download PDF" else "Save PDF") }
                if (state.saved) {
                    ToolMessage(if (download) "Download started." else "Saved successfully.")
                    CompletedExportHome()
                }
            }
        }
    }
}

