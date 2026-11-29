package org.example.project.pdf

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.*
import com.tom_roush.pdfbox.pdmodel.interactive.form.*
import java.io.File
import kotlinx.coroutines.*
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun AndroidForms(workspace: AndroidPdfWorkspace, model: FormsViewModel = koinViewModel()) {
    val context = LocalContext.current
    val selected = workspace.selected
    val state by model.state.collectAsState()
    LaunchedEffect(selected?.id) { selected?.let { model.open(it.handle, it.name, workspace = true) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> model.open(uri.toString()) } }
    val data = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> model.importData(uri.toString()) } }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(if (state.result?.pdf != false) "application/pdf" else "text/plain")) {
        it?.let { uri -> model.save(uri.toString()) }
    }
    AndroidResultControls(workspace) { show, use ->
        FormsScreen(model, { picker.launch(arrayOf("application/pdf")) }, { data.launch(arrayOf("*/*")) }, { saver.launch(it.name) },
            sourcePreview = { doc, page -> androidFilePreview(context, doc.handle, doc.name, doc.handle to page, page - 1, open = show) },
            preview = { name -> androidFilePreview(context, model.localOutput(), name, name, open = show) },
            use = { name -> model.localOutput()?.let { use(it, name) } })
    }
}

internal class AndroidFormsPort(private val context: Context) : FormsPort {
    private var source: AndroidPdfExportPort? = null
    private var output: File? = null

    override suspend fun open(handle: String, name: String, workspace: Boolean): FormDocument? {
        val candidate = AndroidPdfExportPort(context)
        try {
            val input = try { candidate.open(handle, name) } catch (error: PdfExportProblem) {
                throw FormProblem(error.message ?: "Could not open this PDF.")
            }
            val doc = withContext(Dispatchers.IO) {
                PDDocument.load(File(input.handle)).use { document ->
                    val acro = checkedAcroForm(document)
                    FormDocument(input.name, input.handle, input.count, acro?.let(::androidFormFields).orEmpty())
                }
            }
            source?.close()
            source = candidate
            return doc
        } catch (error: Exception) {
            candidate.close()
            throw error
        }
    }

    override suspend fun readData(handle: String): ByteArray = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(Uri.parse(handle))?.use {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                ensureActive()
                val size = it.read(buffer)
                if (size < 0) break
                if (out.size() + size > FORM_DATA_LIMIT) throw FormProblem("Choose a form-data file of up to 512 KiB.")
                out.write(buffer, 0, size)
            }
            out.toByteArray()
        } ?: throw FormProblem("Could not read this form-data file.")
    }

    override suspend fun stagePdf(document: FormDocument, plan: FormPlan) = stage { file ->
        val input = File(document.handle)
        PDDocument.load(input).use { pdf ->
            applyAndroidFormPlan(context, pdf, plan) { ensureActive() }
            pdf.save(file)
        }
        PDDocument.load(file).use { pdf ->
            if (pdf.numberOfPages != document.pages ||
                plan.flatten && pdf.documentCatalog.acroForm?.fieldTree?.any { it !is PDNonTerminalField } == true)
                throw FormProblem("Could not verify the exported PDF.")
        }
    }
    override suspend fun stageData(bytes: ByteArray) = stage { it.writeBytes(bytes) }

    private suspend fun stage(write: suspend CoroutineScope.(File) -> Unit) {
        val file = File.createTempFile("pdf-form-", ".stage", context.cacheDir)
        try {
            withContext(Dispatchers.IO) {
                write(file)
                if (file.length() !in 1..(30L * 1024 * 1024)) throw FormProblem("The export exceeds 30 MiB.")
            }
            clear()
            output = file
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    override suspend fun save(destination: String, result: FormsResult): Unit = withContext(Dispatchers.IO) {
        val file = output ?: throw FormProblem("Prepare a file first.")
        context.contentResolver.openOutputStream(Uri.parse(destination), "wt")?.use { sink ->
            file.inputStream().use { it.copyTo(sink) }
        } ?: throw FormProblem("Could not write to that location.")
    }
    override fun localOutput() = output?.absolutePath
    override fun clear() { output?.delete(); output = null }
    override fun close() { clear(); source?.close(); source = null }
}

private fun formKey(value: String) = COSName.getPDFName(value)

private fun checkedAcroForm(pdf: PDDocument): PDAcroForm? {
    val catalog = pdf.documentCatalog
    val raw = catalog.cosObject.getDictionaryObject(formKey("AcroForm")) as? COSDictionary
    if (raw?.containsKey(formKey("XFA")) == true) throw FormProblem("Dynamic XFA forms are unsupported. Use a standard AcroForm PDF.")
    if (pdf.signatureDictionaries.isNotEmpty() ||
        (catalog.cosObject.getDictionaryObject(formKey("Perms")) as? COSDictionary)?.containsKey(formKey("DocMDP")) == true)
        throw FormProblem("This PDF is already signed or certified. Choose an unsigned copy before editing forms.")
    return raw?.let { PDAcroForm(pdf, it) }
}

private fun formTerminals(form: PDAcroForm): List<PDField> =
    form.fieldTree.asSequence().filter { it is PDTerminalField }.take(FORM_FIELD_LIMIT + 1).toList().also {
        if (it.size > FORM_FIELD_LIMIT) throw FormProblem("This PDF exceeds the $FORM_FIELD_LIMIT-field limit.")
        if (it.sumOf { field -> field.widgets.size } > 600) throw FormProblem("This PDF has too many form widgets.")
    }

internal fun androidFormFields(form: PDAcroForm): List<FormField> {
    val names = mutableSetOf<String>()
    return formTerminals(form).map { item ->
        val name = item.fullyQualifiedName.orEmpty()
        if (name.length !in 1..250 || name.any { it < ' ' } || !names.add(name))
            throw FormProblem("A field has an invalid or duplicate name.")
        val label = item.alternateFieldName?.takeIf { it.isNotBlank() }?.take(100) ?: name
        val kind = when (item) {
            is PDTextField -> if (item.isPassword || item.isFileSelect || item.isRichText) FormKind.Unsupported else FormKind.Text
            is PDCheckBox -> if (item.onValues.size == 1) FormKind.Check else FormKind.Unsupported
            is PDRadioButton -> FormKind.Radio
            is PDComboBox -> if (item.isMultiSelect || item.isEdit) FormKind.Unsupported else FormKind.Dropdown
            is PDSignatureField -> FormKind.Signature
            else -> FormKind.Unsupported
        }
        val options = when (kind) {
            FormKind.Radio -> (item as PDRadioButton).exportValues.orEmpty().ifEmpty { item.onValues.toList() }
            FormKind.Dropdown -> (item as PDComboBox).optionsExportValues
            else -> emptyList()
        }
        val value = when (kind) {
            FormKind.Check -> (item as PDCheckBox).isChecked.toString()
            FormKind.Dropdown -> (item as PDComboBox).value.firstOrNull().orEmpty()
            FormKind.Radio -> {
                val radio = item as PDRadioButton
                radio.selectedExportValues.firstOrNull().orEmpty().takeUnless { it == "Off" }.orEmpty()
            }
            FormKind.Text -> item.valueAsString.orEmpty()
            else -> ""
        }
        val supported = if (options.size > 100 || options.any { it.length > 250 } || value.length > FORM_TEXT_LIMIT) FormKind.Unsupported else kind
        FormField(name, label, supported, item.isRequired, item.isReadOnly, item is PDTextField && item.isMultiline,
            (item as? PDTextField)?.maxLen?.takeIf { it > 0 }?.coerceAtMost(FORM_TEXT_LIMIT) ?: FORM_TEXT_LIMIT,
            options.takeIf { supported != FormKind.Unsupported }.orEmpty(), value.takeIf { supported != FormKind.Unsupported }.orEmpty(),
            if (supported == FormKind.Dropdown) (item as PDComboBox).optionsDisplayValues else emptyList(),
            exportable = !item.isNoExport)
    }
}

internal fun applyAndroidFormPlan(context: Context, pdf: PDDocument, plan: FormPlan, check: () -> Unit = {}) {
    val form = checkedAcroForm(pdf) ?: PDAcroForm(pdf).also { pdf.documentCatalog.acroForm = it }
    form.needAppearances = false
    val fontName = formKey("ToolkitFormFont")
    val font by lazy {
        val resources = form.defaultResources ?: PDResources().also { form.defaultResources = it }
        context.assets.open("pdf-engine/NotoSans-Regular.ttf").use { PDType0Font.load(pdf, it, false) }
            .also { resources.put(fontName, it) }
    }
    fun setText(field: PDVariableText, value: String) {
        try { font.getStringWidth(value.replace("\r", "").replace("\n", "").replace("\t", " ")) }
        catch (_: IllegalArgumentException) { throw FormProblem("“${field.fullyQualifiedName}” contains a character outside the bundled font.") }
        field.defaultAppearance = "/${fontName.name} 0 Tf 0 g"
        try { field.setValue(value) }
        catch (_: IllegalArgumentException) { throw FormProblem("Could not generate an appearance for “${field.fullyQualifiedName}”.") }
    }

    for (created in plan.fields) {
        check()
        val field = when (created.kind) {
            FormKind.Text -> PDTextField(form).apply { maxLen = FORM_TEXT_LIMIT }
            FormKind.Check -> PDCheckBox(form)
            FormKind.Dropdown -> PDComboBox(form).apply { setOptions(created.choices) }
            FormKind.Signature -> PDSignatureField(form)
            else -> throw FormProblem("Cannot create this field type.")
        }
        field.partialName = created.name
        field.alternateFieldName = created.label
        field.isRequired = created.required
        val page = pdf.getPage(created.page - 1)
        val crop = page.cropBox
        val rect = formWidget(created.rect, crop.lowerLeftX.toDouble(), crop.lowerLeftY.toDouble(),
            crop.width.toDouble(), crop.height.toDouble(), page.rotation)
        val widget = field.widgets.first()
        widget.rectangle = PDRectangle(rect.x.toFloat(), rect.y.toFloat(), rect.width.toFloat(), rect.height.toFloat())
        widget.page = page
        widget.isPrinted = true
        widget.appearanceCharacteristics = PDAppearanceCharacteristicsDictionary(COSDictionary()).apply {
            rotation = rect.rotation
            background = PDColor(floatArrayOf(.93f, .96f, .99f), PDDeviceRGB.INSTANCE)
            borderColour = PDColor(floatArrayOf(.25f, .41f, .54f), PDDeviceRGB.INSTANCE)
        }
        form.fields.add(field)
        page.annotations.add(widget)
        when (field) {
            is PDCheckBox -> {
                val appearances = COSDictionary().apply {
                    setItem(formKey("Off"), formAppearance(pdf, rect, mark = false, neutral = false))
                    setItem(formKey("Yes"), formAppearance(pdf, rect, mark = true, neutral = false))
                }
                widget.appearance = PDAppearanceDictionary().apply { normalAppearance = PDAppearanceEntry(appearances) }
                field.unCheck()
            }
            is PDSignatureField -> widget.appearance = PDAppearanceDictionary().apply {
                setNormalAppearance(formAppearance(pdf, rect, mark = false, neutral = false))
            }
            is PDComboBox -> {
                // Initialize resources and an empty appearance without selecting an option.
                font
                field.defaultAppearance = "/${fontName.name} 0 Tf 0 g"
                widget.appearance = PDAppearanceDictionary().apply {
                    setNormalAppearance(formAppearance(pdf, rect, mark = false, neutral = false))
                }
            }
            is PDTextField -> setText(field, "")
        }
    }

    val models = androidFormFields(form).associateBy { it.name }
    for ((name, value) in plan.edits) {
        check()
        val model = models[name] ?: throw FormProblem("This field is missing: $name")
        if (!model.editable) throw FormProblem("“${model.label}” is read only.")
        validateFormValue(model, value)
        if (value == model.value) continue
        val field = form.getField(name) ?: throw FormProblem("This field is missing: $name")
        when (field) {
            is PDCheckBox -> if (value == "true") field.check() else field.unCheck()
            is PDRadioButton -> field.setValue(value.ifBlank { "Off" })
            is PDComboBox -> if (value.isBlank()) {
                field.cosObject.removeItem(formKey("V"))
                field.cosObject.removeItem(formKey("I"))
                for (widget in field.widgets) {
                    val box = widget.rectangle ?: continue
                    widget.appearance = PDAppearanceDictionary().apply {
                        setNormalAppearance(formAppearance(pdf, FormWidget(0.0, 0.0, box.width.toDouble(), box.height.toDouble(),
                            box.width.toDouble(), box.height.toDouble(), 0), false, false))
                    }
                }
            } else setText(field, value)
            is PDTextField -> setText(field, value)
        }
    }

    for (model in models.values) {
        check()
        val field = form.getField(model.name) as? PDVariableText ?: continue
        if (model.kind !in setOf(FormKind.Text, FormKind.Dropdown) || field.widgets.none {
                !it.isHidden && !it.isInvisible && it.normalAppearanceStream == null
            }) continue
        val value = plan.edits[model.name] ?: model.value
        if (field is PDTextField || value.isNotBlank()) setText(field, value)
        else if (field is PDComboBox) {
            font
            field.defaultAppearance = "/${fontName.name} 0 Tf 0 g"
            field.setValue(emptyList<String>())
        }
    }

    if (plan.flatten) {
        if (models.values.any { it.kind == FormKind.Unsupported }) throw FormProblem("Some form fields cannot be flattened safely.")
        val fields = formTerminals(form)
        val known = fields.flatMap { it.widgets }.map { it.cosObject }.toSet()
        if (pdf.pages.any { page -> page.annotations.any { it is PDAnnotationWidget && it.cosObject !in known } })
            throw FormProblem("An unattached form widget cannot be flattened safely.")
        for (field in fields) for (widget in field.widgets) {
            check()
            if (widget.isNoView) widget.isHidden = true
            if (widget.isInvisible || widget.isHidden || widget.normalAppearanceStream != null) continue
            if (field is PDSignatureField) {
                val box = widget.rectangle ?: continue
                if (box.width <= 0 || box.height <= 0) continue
                widget.appearance = PDAppearanceDictionary().apply {
                    setNormalAppearance(formAppearance(pdf, FormWidget(0.0, 0.0, box.width.toDouble(), box.height.toDouble(),
                        box.width.toDouble(), box.height.toDouble(), 0), false, true))
                }
            } else throw FormProblem("“${field.fullyQualifiedName}” has no usable appearance to flatten.")
        }
        form.flatten(fields, false)
        // Invisible and zero-area signature widgets can be omitted by PDFBox's renderer.
        for (page in pdf.pages) page.annotations = page.annotations.filterNot { it is PDAnnotationWidget }
        pdf.documentCatalog.cosObject.removeItem(formKey("AcroForm"))
    }
}

private fun formAppearance(pdf: PDDocument, rect: FormWidget, mark: Boolean, neutral: Boolean): PDAppearanceStream {
    val w = rect.width.toFloat()
    val h = rect.height.toFloat()
    val stream = PDAppearanceStream(pdf).apply {
        resources = PDResources()
        bBox = PDRectangle(w, h)
    }
    PDPageContentStream(pdf, stream).use { content ->
        if (!neutral) {
            content.setNonStrokingColor(.93f, .96f, .99f)
            content.addRect(0f, 0f, w, h)
            content.fill()
            content.setStrokingColor(.25f, .41f, .54f)
            val inset = minOf(.75f, w / 4, h / 4)
            content.setLineWidth(inset)
            content.addRect(inset, inset, w - 2 * inset, h - 2 * inset)
            content.stroke()
            if (mark) {
                content.setLineWidth(minOf(2.4f, w / 6, h / 6))
                content.moveTo(w * .23f, h * .47f)
                content.lineTo(w * .43f, h * .28f)
                content.lineTo(w * .78f, h * .73f)
                content.stroke()
            }
        }
    }
    return stream
}
