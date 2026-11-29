package org.example.project.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToInt

internal enum class FormOutput(val label: String) {
    Filled("Filled PDF"), Template("Form template"), Flattened("Flattened PDF");
}

internal data class FormsResult(val name: String, val pdf: Boolean)
internal interface FormsPort {
    suspend fun open(handle: String, name: String, workspace: Boolean): FormDocument?
    suspend fun readData(handle: String): ByteArray?
    suspend fun stagePdf(document: FormDocument, plan: FormPlan)
    suspend fun stageData(bytes: ByteArray)
    suspend fun save(destination: String, result: FormsResult)
    fun localOutput(): String? = null
    fun clear()
    fun close()
}

internal data class FormsState(
    val document: FormDocument? = null, val edits: Map<String, String> = emptyMap(),
    val created: List<FormCreated> = emptyList(), val draft: FormDraft = FormDraft(),
    val review: FormDataReview? = null, val outputMode: FormOutput = FormOutput.Filled,
    val result: FormsResult? = null, val busy: String? = null, val error: String? = null, val saved: Boolean = false,
) {
    val fields get() = document?.fields.orEmpty() + created.map(FormCreated::model)
}

internal class FormsViewModel(private val port: FormsPort, private val onSaved: () -> Unit = {}) : ViewModel() {
    val state = MutableStateFlow(FormsState())
    private var active: Job? = null

    fun open(handle: String, name: String = "", workspace: Boolean = false) = run("Opening PDF") { current ->
        port.open(handle, name, workspace)?.let { document ->
            port.clear()
            state.value = FormsState(document = document, busy = current.busy)
        }
    }

    fun draft(value: FormDraft) {
        if (state.value.busy == null) state.value = state.value.copy(draft = value, error = null)
    }

    fun mode(value: FormOutput) = edit { it.copy(outputMode = value) }
    fun value(field: FormField, value: String) {
        if (field.editable) edit { it.copy(edits = it.edits + (field.name to value.take(FORM_TEXT_LIMIT))) }
    }

    fun add() = run("Adding field") { current ->
        val doc = current.document ?: return@run
        if (current.fields.size >= FORM_FIELD_LIMIT) throw FormProblem("This tool supports up to $FORM_FIELD_LIMIT fields.")
        val field = validateFormDraft(current.draft, doc.pages, current.fields.map { it.name }.toSet())
        port.clear()
        state.value = state.value.copy(created = current.created + field, draft = current.draft.copy(name = "", label = "", choices = ""),
            result = null, saved = false)
    }

    fun remove(name: String) = edit {
        it.copy(created = it.created.filterNot { field -> field.name == name }, edits = it.edits - name, review = null)
    }

    fun importData(handle: String) = run("Reading form data") { current ->
        val imported = port.readData(handle)?.let(::decodeFormData) ?: return@run
        state.value = state.value.copy(review = reviewFormData(imported, current.fields))
    }

    fun applyImport() = edit { current ->
        val review = current.review ?: return@edit current
        current.copy(edits = current.edits + review.accepted, review = null)
    }
    fun dismissImport() { state.value = state.value.copy(review = null) }

    fun data() = run("Preparing form data") { current ->
        if (current.fields.none { it.editable && it.exportable }) throw FormProblem("This PDF has no supported editable fields to export.")
        val bytes = encodeFormData(current.fields, current.edits)
        port.stageData(bytes)
        state.value = state.value.copy(result = FormsResult(filename(current, "form-data", "pdfform"), false), saved = false)
    }

    fun create() = run("Preparing PDF") { current ->
        val doc = current.document ?: return@run
        if (current.fields.isEmpty()) throw FormProblem("Add a form field first.")
        val requireFilled = current.outputMode != FormOutput.Template
        if (current.outputMode == FormOutput.Flattened && current.fields.any { it.kind == FormKind.Unsupported })
            throw FormProblem("Some fields cannot be flattened safely. Keep the PDF as an editable form.")
        for (field in current.fields) {
            if (field.editable) validateFormValue(field, current.edits[field.name] ?: field.value, requireFilled)
        }
        port.stagePdf(doc, FormPlan(current.edits, current.created, current.outputMode == FormOutput.Flattened))
        val action = when (current.outputMode) {
            FormOutput.Filled -> "form-filled"
            FormOutput.Template -> "form-template"
            FormOutput.Flattened -> "form-flattened"
        }
        state.value = state.value.copy(result = FormsResult(filename(current, action, "pdf"), true), saved = false)
    }

    private fun filename(current: FormsState, action: String, ext: String) =
        exportName(current.document?.name.orEmpty(), action).removeSuffix(".pdf") + ".$ext"

    fun save(destination: String) = run("Saving file") { current ->
        val result = current.result ?: return@run
        port.save(destination, result)
        state.value = state.value.copy(saved = true)
        onSaved()
    }

    fun localOutput() = port.localOutput()
    fun cancel() { active?.cancel() }
    private fun edit(change: (FormsState) -> FormsState) {
        if (state.value.busy != null) return
        port.clear()
        state.value = change(state.value).copy(result = null, error = null, saved = false)
    }

    private fun run(label: String, work: suspend (FormsState) -> Unit) {
        val current = state.value
        if (current.busy != null) return
        active = viewModelScope.launch {
            state.value = current.copy(busy = label, error = null)
            try { work(current) }
            catch (error: CancellationException) { throw error }
            catch (error: FormProblem) { state.value = state.value.copy(error = error.message) }
            catch (_: Exception) { state.value = state.value.copy(error = "Could not finish this form operation. Check the PDF and retry.") }
            finally { state.value = state.value.copy(busy = null) }
        }
    }

    override fun onCleared() { cancel(); port.close() }
}

@Composable
internal fun FormsScreen(
    model: FormsViewModel, choose: () -> Unit, import: () -> Unit, save: (FormsResult) -> Unit,
    sourcePreview: (FormDocument, Int) -> PdfFilePreview?, preview: (String) -> PdfFilePreview?,
    use: (String) -> Unit, web: Boolean = false,
) {
    val state by model.state.collectAsState()
    val enabled = state.busy == null
    ToolkitWorkspace {
        ToolHeading("PDF forms", "Fill a form, add fields, or save a static copy on this device.")
        RetroPanel {
            OutlinedButton(choose, enabled = enabled) { Text(if (state.document == null) "Choose PDF" else "Change PDF") }
            state.document?.let { doc ->
                PdfFileCard(doc.name, "${doc.pages} pages", sourcePreview(doc, 1), enabled)
                Text(if (state.fields.isEmpty()) "No form fields yet. Add one below." else "${state.fields.size} form fields")
            }
        }
        state.document?.let { doc ->
            val fields = state.fields
            if (fields.isNotEmpty()) RetroPanel {
                Text("Fill form", style = MaterialTheme.typography.titleLarge)
                if (fields.any { it.kind == FormKind.Unsupported }) Text("Some fields are shown for reference and cannot be edited in this tool.")
                var offset by remember(doc, fields.size) { mutableIntStateOf(0) }
                if (fields.size > 8) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ offset -= 8 }, enabled = enabled && offset > 0) { Text("Previous fields") }
                    TextButton({ offset += 8 }, enabled = enabled && offset + 8 < fields.size) { Text("Next fields") }
                }
                for (field in fields.drop(offset).take(8)) key(field.name) {
                    val value = state.edits[field.name] ?: field.value
                    FillFormField(field, value, enabled) { model.value(field, it) }
                    if (state.created.any { it.name == field.name }) {
                        TextButton({ model.remove(field.name) }, enabled = enabled) { Text("Remove added field") }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(import, enabled = enabled && fields.any { it.editable && it.exportable }) { Text("Import form data") }
                    OutlinedButton(model::data, enabled = enabled && fields.any { it.editable && it.exportable }) { Text("Export form data") }
                }
                Text("A .pdfform file contains field values. Review it before sharing.")
            }
            FormDesigner(doc, state.draft, enabled, model::draft, model::add, sourcePreview)
            RetroPanel {
                Text("Save a copy", style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormOutput.entries.forEach { mode ->
                        FilterChip(mode == state.outputMode, { model.mode(mode) }, enabled = enabled, label = { Text(mode.label) })
                    }
                }
                Text(when (state.outputMode) {
                    FormOutput.Filled -> "Checks supported required values. Fields stay editable."
                    FormOutput.Template -> "Leaves required fields available to complete later."
                    FormOutput.Flattened -> "Paints the current form appearances onto the pages. Fields in the copy cannot be edited."
                })
                var confirm by remember(doc, state.outputMode) { mutableStateOf(false) }
                if (!confirm) {
                    Button({ if (state.outputMode == FormOutput.Flattened) confirm = true else model.create() },
                        enabled = enabled && fields.isNotEmpty()) { Text("Prepare PDF") }
                } else {
                    Text("The exported copy will have static page content in place of its form fields.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ confirm = false; model.create() }, enabled = enabled) { Text("Flatten copy") }
                        TextButton({ confirm = false }, enabled = enabled) { Text("Cancel") }
                    }
                }
            }
        }
        state.busy?.let { JobProgress(it, model::cancel.takeIf { state.busy != "Saving file" }) }
        state.error?.let { ToolMessage(it, error = true) }
        state.review?.let { review ->
            RetroPanel {
                Text("Review form data", style = MaterialTheme.typography.titleLarge)
                Text("${review.accepted.size} matching fields · ${review.ignored.size} skipped")
                Column(Modifier.fillMaxWidth()) {
                    review.accepted.entries.take(10).forEach { (name, value) ->
                        val label = state.fields.firstOrNull { it.name == name }?.label ?: name
                        Text("$label — ${value.ifBlank { "(blank)" }.take(100)}")
                    }
                    if (review.accepted.size > 10) Text("And ${review.accepted.size - 10} more matching fields")
                    if (review.ignored.isNotEmpty()) Text("Skipped: " + review.ignored.take(5).joinToString())
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(model::applyImport, enabled = enabled && review.accepted.isNotEmpty()) { Text("Apply matching values") }
                    TextButton(model::dismissImport) { Text("Discard import") }
                }
            }
        }
        state.result?.let { result ->
            RetroPanel {
                if (result.pdf) PdfResultActions(listOf(result.name), enabled, { _, name -> preview(name) }, { _, name -> use(name) })
                else Text(result.name)
                Button({ save(result) }, enabled = enabled) { Text(if (web) "Download" else "Save file") }
                if (state.saved) {
                    ToolMessage(if (web) "Download started." else "Saved successfully.")
                    CompletedExportHome()
                }
            }
        }
    }
}

@Composable
private fun FillFormField(field: FormField, value: String, enabled: Boolean, update: (String) -> Unit) {
    val label = field.label + if (field.required) " (required)" else ""
    if (!field.editable) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(when {
            field.kind == FormKind.Signature -> "Signature field. Use a PDF signing tool to sign."
            field.readOnly && field.kind.canFill -> value.ifBlank { "Read only" }
            else -> "Unsupported field type"
        })
        return
    }
    when (field.kind) {
        FormKind.Text -> OutlinedTextField(value, update, label = { Text(label) }, singleLine = !field.multiline,
            maxLines = if (field.multiline) 6 else 1, modifier = Modifier.fillMaxWidth(), enabled = enabled)
        FormKind.Check -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(value == "true", { update(it.toString()) }, enabled = enabled)
            Text(label)
        }
        FormKind.Radio, FormKind.Dropdown -> {
            var expanded by remember { mutableStateOf(false) }
            Text(label)
            fun display(option: String) = field.optionLabels.getOrNull(field.options.indexOf(option)) ?: option
            Box {
                OutlinedButton({ expanded = true }, enabled = enabled) { Text(display(value).ifEmpty { "Choose an option" }) }
                DropdownMenu(expanded, { expanded = false }) {
                    if (!field.required && value.isNotEmpty()) {
                        DropdownMenuItem(text = { Text("Clear selection") }, onClick = { expanded = false; update("") })
                    }
                    field.options.forEach { option ->
                        DropdownMenuItem(text = { Text(display(option)) }, onClick = { expanded = false; update(option) })
                    }
                }
            }
        }
        else -> Unit
    }
}

@Composable
private fun FormDesigner(
    doc: FormDocument, draft: FormDraft, enabled: Boolean, change: (FormDraft) -> Unit, add: () -> Unit,
    preview: (FormDocument, Int) -> PdfFilePreview?,
) {
    var show by remember(doc) { mutableStateOf(false) }
    RetroPanel {
        TextButton({ show = !show }, enabled = enabled) { Text(if (show) "Hide field creator" else "Create a field") }
        if (show) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(FormKind.Text, FormKind.Check, FormKind.Dropdown, FormKind.Signature).forEach { kind ->
                    FilterChip(draft.kind == kind, { change(draft.copy(kind = kind)) }, enabled = enabled, label = { Text(kind.label) })
                }
            }
            OutlinedTextField(draft.name, { change(draft.copy(name = it.take(64))) }, label = { Text("Unique field name") }, singleLine = true, enabled = enabled)
            OutlinedTextField(draft.label, { change(draft.copy(label = it.take(100))) }, label = { Text("Field label for readers") }, singleLine = true, enabled = enabled)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Checkbox(draft.required, { change(draft.copy(required = it)) }, enabled = enabled)
                Text("Required")
            }
            if (draft.kind == FormKind.Dropdown) {
                OutlinedTextField(draft.choices, { change(draft.copy(choices = it.take(3000))) }, label = { Text("Options, one per line") },
                    minLines = 2, maxLines = 5, enabled = enabled)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ change(draft.copy(page = draft.page - 1)) }, enabled = enabled && draft.page > 1) { Text("Previous page") }
                Text("Page ${draft.page} of ${doc.pages}", Modifier.padding(top = 12.dp))
                TextButton({ change(draft.copy(page = draft.page + 1)) }, enabled = enabled && draft.page < doc.pages) { Text("Next page") }
            }
            val file = remember(doc, draft.page) { preview(doc, draft.page) }
            val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file) {
                value = try { file?.thumbnail?.invoke() } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            }
            val area = draft.rect
            bitmap?.let { image ->
                val aspect = image.width.toFloat() / image.height
                Box(Modifier.widthIn(max = minOf(430f, 310f * aspect).dp).fillMaxWidth().aspectRatio(aspect)) {
                    Image(image, "Page ${draft.page} placement preview", modifier = Modifier.fillMaxSize())
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(Color(0xB02F7EA2),
                            topLeft = Offset(area.left * size.width / 100, area.top * size.height / 100),
                            size = Size(area.width * size.width / 100, area.height * size.height / 100))
                    }
                }
            }
            Text("Position on the displayed page")
            FormPercent("Left", area.left, enabled) { change(draft.copy(rect = area.copy(left = it))) }
            FormPercent("Top", area.top, enabled) { change(draft.copy(rect = area.copy(top = it))) }
            FormPercent("Width", area.width, enabled) { change(draft.copy(rect = area.copy(width = it))) }
            FormPercent("Height", area.height, enabled) { change(draft.copy(rect = area.copy(height = it))) }
            Button(add, enabled = enabled) { Text("Add field") }
        }
    }
}

@Composable
private fun FormPercent(label: String, value: Int, enabled: Boolean, change: (Int) -> Unit) {
    Text("$label $value%")
    Slider(value.toFloat(), { change(it.roundToInt()) }, valueRange = 0f..100f, enabled = enabled)
}
