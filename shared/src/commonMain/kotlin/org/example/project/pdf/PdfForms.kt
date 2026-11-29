package org.example.project.pdf

import kotlin.io.encoding.Base64

internal const val FORM_DATA_LIMIT = 512 * 1024
internal const val FORM_FIELD_LIMIT = 200
internal const val FORM_TEXT_LIMIT = 4000
internal const val FORM_DATA_HEADER = "PDF-TOOLKIT-FORM-DATA/1"

internal enum class FormKind(val label: String) {
    Text("Text field"), Check("Checkbox"), Radio("Radio group"), Dropdown("Dropdown"),
    Signature("Signature field"), Unsupported("Unsupported field");
    val canFill get() = this in setOf(Text, Check, Radio, Dropdown)
}

internal data class FormField(
    val name: String, val label: String, val kind: FormKind, val required: Boolean,
    val readOnly: Boolean, val multiline: Boolean, val maxLength: Int, val options: List<String>, val value: String, val optionLabels: List<String> = emptyList(),
    val exportable: Boolean = true,
) {
    val editable get() = kind.canFill && !readOnly
}

internal data class FormDocument(val name: String, val handle: String, val pages: Int, val fields: List<FormField>)
internal class FormProblem(message: String) : Exception(message)
internal data class FormRect(val left: Int = 12, val top: Int = 16, val width: Int = 40, val height: Int = 8)
internal data class FormDraft(
    val kind: FormKind = FormKind.Text, val name: String = "", val label: String = "",
    val page: Int = 1, val rect: FormRect = FormRect(), val required: Boolean = false, val choices: String = "",
)
internal data class FormCreated(
    val kind: FormKind, val name: String, val label: String, val page: Int, val rect: FormRect,
    val required: Boolean, val choices: List<String>,
)
internal data class FormPlan(val edits: Map<String, String>, val fields: List<FormCreated>, val flatten: Boolean)

private val fieldName = Regex("[A-Za-z][A-Za-z0-9_-]{0,63}")

internal fun validateFormDraft(draft: FormDraft, pages: Int, existing: Set<String>): FormCreated {
    val name = draft.name.trim()
    val label = draft.label.trim()
    if (draft.kind !in setOf(FormKind.Text, FormKind.Check, FormKind.Dropdown, FormKind.Signature))
        throw FormProblem("Choose a supported field type.")
    if (!fieldName.matches(name)) throw FormProblem("Use a field name starting with a letter, with up to 64 letters, numbers, underscores, or dashes.")
    if (existing.any { it == name || it.startsWith("$name.") }) throw FormProblem("That field name is already in use.")
    if (label.isBlank() || label.length > 100 || label.any { it < ' ' }) throw FormProblem("Enter an accessible label of up to 100 characters.")
    if (draft.page !in 1..pages) throw FormProblem("Choose a page from 1 to $pages.")
    val rect = draft.rect
    if (rect.left !in 0..98 || rect.top !in 0..98 || rect.width !in 2..100 || rect.height !in 2..100 ||
        rect.left + rect.width > 100 || rect.top + rect.height > 100)
        throw FormProblem("Keep the field inside the page and set width and height to at least 2%.")
    val options = if (draft.kind == FormKind.Dropdown) draft.choices.lines().map(String::trim).filter(String::isNotBlank)
        else emptyList()
    if (draft.kind == FormKind.Dropdown &&
        (options.size !in 2..30 || options.toSet().size != options.size || options.any { it.length > 80 || it.any { c -> c < ' ' } }))
        throw FormProblem("Enter 2 to 30 distinct options, one per line, with up to 80 characters each.")
    return FormCreated(draft.kind, name, label, draft.page, rect, draft.required, options)
}

internal fun FormCreated.model() = FormField(name, label, kind, required, false, false, FORM_TEXT_LIMIT, choices,
    if (kind == FormKind.Check) "false" else "")

internal fun validateFormValue(field: FormField, value: String, requireFilled: Boolean = false) {
    if (value.length > FORM_TEXT_LIMIT || value.any { it < ' ' && it != '\n' && it != '\r' && it != '\t' })
        throw FormProblem("“${field.label}” contains unsupported characters or is too long.")
    if (field.required && requireFilled && (value.isBlank() || field.kind == FormKind.Check && value == "false"))
        throw FormProblem("Fill the required field “${field.label}”.")
    when (field.kind) {
        FormKind.Text -> if (value.length > field.maxLength || !field.multiline && ('\n' in value || '\r' in value))
            throw FormProblem("“${field.label}” requires ${if (field.multiline) "text" else "one line"} of up to ${field.maxLength} characters.")
        FormKind.Check -> if (value != "true" && value != "false") throw FormProblem("“${field.label}” requires true or false.")
        FormKind.Dropdown, FormKind.Radio -> if (value.isNotEmpty() && value !in field.options)
            throw FormProblem("Select a listed option for “${field.label}”.")
        else -> throw FormProblem("“${field.label}” cannot be edited by this tool.")
    }
}

internal data class FormDataValue(val kind: FormKind, val value: String)
internal data class FormDataReview(val accepted: Map<String, String>, val ignored: List<String>)

internal fun encodeFormData(fields: List<FormField>, edits: Map<String, String>): ByteArray {
    val bytes = buildString {
        appendLine(FORM_DATA_HEADER)
        for (field in fields.filter { it.editable && it.exportable }) {
            val value = edits[field.name] ?: field.value
            validateFormValue(field, value)
            append(field.kind.name)
            append('\t')
            append(Base64.encode(field.name.encodeToByteArray()))
            append('\t')
            appendLine(Base64.encode(value.encodeToByteArray()))
        }
    }.encodeToByteArray()
    if (bytes.size > FORM_DATA_LIMIT) throw FormProblem("The form data exceeds 512 KiB.")
    return bytes
}

internal fun decodeFormData(bytes: ByteArray): Map<String, FormDataValue> {
    if (bytes.size !in 1..FORM_DATA_LIMIT) throw FormProblem("Choose a form-data file of up to 512 KiB.")
    val lines = try { bytes.decodeToString(throwOnInvalidSequence = true).lineSequence().iterator() }
    catch (_: Exception) { throw FormProblem("The form-data file must use UTF-8.") }
    if (!lines.hasNext() || lines.next() != FORM_DATA_HEADER)
        throw FormProblem("Choose a PDF Toolkit .pdfform file. FDF, XFDF, and XML are unsupported.")
    val fields = linkedMapOf<String, FormDataValue>()
    for (line in lines) {
        if (line.isEmpty()) continue
        val parts = line.split('\t')
        val kind = FormKind.entries.find { it.name == parts.first() && it.canFill }
        if (parts.size != 3 || kind == null || fields.size >= FORM_FIELD_LIMIT)
            throw FormProblem("The form-data file contains an invalid field or too many fields.")
        fun decoded(encoded: String) = try { Base64.decode(encoded).decodeToString(throwOnInvalidSequence = true) }
        catch (_: Exception) { throw FormProblem("A form-data field is not valid UTF-8 or Base64.") }
        val name = decoded(parts[1])
        val value = decoded(parts[2])
        if (name.length !in 1..250 || name.any { it < ' ' } || value.length > FORM_TEXT_LIMIT || name in fields)
            throw FormProblem("The form-data file contains a duplicate or invalid field.")
        fields[name] = FormDataValue(kind, value)
    }
    return fields
}

internal fun reviewFormData(imported: Map<String, FormDataValue>, fields: List<FormField>): FormDataReview {
    val index = fields.associateBy { it.name }
    val accepted = linkedMapOf<String, String>()
    val ignored = mutableListOf<String>()
    for ((name, entry) in imported) {
        val field = index[name]
        if (field == null || !field.editable || !field.exportable || field.kind != entry.kind) {
            ignored += name
        } else {
            try {
                validateFormValue(field, entry.value)
                accepted[name] = entry.value
            } catch (_: FormProblem) { ignored += name }
        }
    }
    return FormDataReview(accepted, ignored)
}

internal data class FormWidget(
    val x: Double, val y: Double, val width: Double, val height: Double,
    val displayedWidth: Double, val displayedHeight: Double, val rotation: Int,
)

internal fun formWidget(rect: FormRect, x: Double, y: Double, width: Double, height: Double, degrees: Int): FormWidget {
    val rotation = ((degrees % 360) + 360) % 360
    if (rotation % 90 != 0 || width <= 0 || height <= 0) throw FormProblem("The page has unsupported geometry.")
    val l = rect.left / 100.0
    val t = rect.top / 100.0
    val r = l + rect.width / 100.0
    val b = t + rect.height / 100.0
    val horizontal = r - l
    val vertical = b - t
    return when (rotation) {
        90 -> FormWidget(x + t * width, y + l * height, vertical * width, horizontal * height, horizontal * height, vertical * width, rotation)
        180 -> FormWidget(x + (1 - r) * width, y + t * height, horizontal * width, vertical * height, horizontal * width, vertical * height, rotation)
        270 -> FormWidget(x + (1 - b) * width, y + (1 - r) * height, vertical * width, horizontal * height, horizontal * height, vertical * width, rotation)
        else -> FormWidget(x + l * width, y + (1 - b) * height, horizontal * width, vertical * height, horizontal * width, vertical * height, rotation)
    }
}
