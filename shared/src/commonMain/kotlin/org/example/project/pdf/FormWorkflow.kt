package org.example.project.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FormsScreen(
    model: FormsViewModel, choose: () -> Unit, import: () -> Unit, save: (FormsResult) -> Unit,
    sourcePreview: (FormDocument, Int) -> PdfFilePreview?, preview: (String) -> PdfFilePreview?,
    use: (String) -> Unit, web: Boolean = false,
) {
    val state by model.state.collectAsState()
    val enabled = state.busy == null
    val goHome = LocalCompletedExportHome.current
    var confirmFlatten by remember { mutableStateOf(false) }
    ToolkitWorkspace(bottomBar = if (state.document == null && state.busy == null) null else { {
        val result = state.result
        when {
            result != null && state.saved -> ToolActionBar(
                if (goHome != null) "Done" else "Saved", { goHome?.invoke() }, goHome != null, icon = ToolkitIcons.Check,
            )
            result != null -> ToolActionBar(if (web) "Download" else "Save", { save(result) }, enabled, busy = state.busy)
            else -> ToolActionBar(
                when (state.outputMode) {
                    FormOutput.Flattened -> "Flatten PDF"
                    else -> "Save form"
                },
                { if (state.outputMode == FormOutput.Flattened) confirmFlatten = true else model.create() },
                enabled && state.fields.isNotEmpty(), busy = state.busy,
                onCancel = model::cancel.takeIf { state.busy != "Saving file" },
            )
        }
    } }) {
        ToolHeading("PDF forms", "")
        val document = state.document
        if (document == null) {
            ChooseFileCard("Choose a PDF form", "Choose PDF", choose, enabled, ToolkitIcons.Form)
        } else {
            PdfFileCard(document.name,
                if (state.fields.isEmpty()) "${document.pages} pages · no fields yet" else "${document.pages} pages · ${state.fields.size} fields",
                sourcePreview(document, 1), enabled, change = choose)
        }
        document?.let { doc ->
            val fields = state.fields
            if (fields.isNotEmpty()) RetroPanel {
                Text("Fill in", style = MaterialTheme.typography.titleMedium)
                for (field in fields) key(field.name) {
                    val value = state.edits[field.name] ?: field.value
                    FillFormField(field, value, enabled) { model.value(field, it) }
                    if (state.created.any { it.name == field.name }) {
                        TextButton({ model.remove(field.name) }, enabled = enabled) { Text("Remove this field") }
                    }
                }
                Disclosure("Form data") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(import, enabled = enabled && fields.any { it.editable && it.exportable }) { Text("Import") }
                        OutlinedButton(model::data, enabled = enabled && fields.any { it.editable && it.exportable }) { Text("Export") }
                    }
                }
            }
            FormDesigner(doc, state.draft, enabled, model::draft, model::add, sourcePreview)
            RetroPanel {
                Text("Save as", style = MaterialTheme.typography.titleSmall)
                ChoiceChips(FormOutput.entries, state.outputMode, { it.label }, enabled) { model.mode(it) }
            }
        }
        state.error?.let { ToolMessage(it, error = true) }
        state.review?.let { review ->
            RetroPanel {
                Text("${review.accepted.size} matching fields · ${review.ignored.size} skipped",
                    style = MaterialTheme.typography.titleMedium)
                review.accepted.entries.take(10).forEach { (name, value) ->
                    val label = state.fields.firstOrNull { it.name == name }?.label ?: name
                    Text("$label — ${value.ifBlank { "(blank)" }.take(100)}", style = MaterialTheme.typography.bodySmall)
                }
                if (review.accepted.size > 10) Text("And ${review.accepted.size - 10} more", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(model::applyImport, enabled = enabled && review.accepted.isNotEmpty()) { Text("Apply values") }
                    TextButton(model::dismissImport) { Text("Discard") }
                }
            }
        }
        state.result?.let { result ->
            Column(Modifier.revealOnAppear(result.name), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (result.pdf) PdfResultActions(listOf(result.name), enabled, { _, name -> preview(name) }, { _, name -> use(name) })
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
    if (confirmFlatten) {
        AlertDialog(
            onDismissRequest = { confirmFlatten = false },
            title = { Text("Flatten this form?") },
            text = { Text("The copy will show the current values as fixed page content. Its fields can't be edited.") },
            confirmButton = {
                Button({ confirmFlatten = false; model.create() }) { Text("Flatten") }
            },
            dismissButton = { TextButton({ confirmFlatten = false }) { Text("Cancel") } },
        )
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
        FormKind.Check -> ToggleTile(label, value == "true", { update(it.toString()) }, enabled = enabled)
        FormKind.Radio, FormKind.Dropdown -> {
            fun display(option: String) = field.optionLabels.getOrNull(field.options.indexOf(option)) ?: option
            OptionPicker(
                label, field.options, value.takeIf { it.isNotEmpty() }, ::display, update,
                enabled = enabled, placeholder = "Choose an option",
                onClear = if (!field.required) ({ update("") }) else null,
            )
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
        ToggleTile("Create a field", show, { show = it }, enabled = enabled, switch = true,
            description = "Add text, checkbox, choice or signature fields")
        if (show) {
            val kinds = listOf(FormKind.Text, FormKind.Check, FormKind.Dropdown, FormKind.Signature)
            PillGroup(kinds.map { it.label }, kinds.indexOf(draft.kind), { change(draft.copy(kind = kinds[it])) }, enabled)
            OutlinedTextField(draft.name, { change(draft.copy(name = it.take(64))) }, label = { Text("Unique field name") }, singleLine = true, enabled = enabled)
            OutlinedTextField(draft.label, { change(draft.copy(label = it.take(100))) }, label = { Text("Field label for readers") }, singleLine = true, enabled = enabled)
            ToggleTile("Required", draft.required, { change(draft.copy(required = it)) }, enabled = enabled)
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
