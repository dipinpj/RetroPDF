@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package org.example.project.pdf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.io.encoding.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import org.koin.compose.viewmodel.koinViewModel

@JsFun("(workspace, ready, fail, cancel) => globalThis.pdfToolkitForms.then(m => m.openForms(workspace, ready, fail, cancel)).catch(() => fail('Could not open the PDF.'))")
private external fun openForms(workspace: Boolean, ready: (String, Int, String, String) -> Unit, fail: (String) -> Unit, cancel: () -> Unit)
@JsFun("(done, fail, cancel) => globalThis.pdfToolkitForms.then(m => m.readFormData(done, fail, cancel)).catch(() => fail('Could not open the form-data file.'))")
private external fun readFormData(done: (String) -> Unit, fail: (String) -> Unit, cancel: () -> Unit)
@JsFun("(plan, done, fail) => globalThis.pdfToolkitForms.then(m => m.prepareForms(plan, done, fail)).catch(() => fail('Could not start the form engine.'))")
private external fun prepareForms(plan: String, done: () -> Unit, fail: (String) -> Unit)
@JsFun("(data, done, fail) => globalThis.pdfToolkitForms.then(m => { m.stageFormData(data); done(); }).catch(() => fail('Could not stage the form data.'))")
private external fun stageFormData(data: String, done: () -> Unit, fail: (String) -> Unit)
@JsFun("(name, pdf, done, fail) => globalThis.pdfToolkitForms.then(m => m.saveForms(name, pdf) ? done() : fail('Could not download the file.')).catch(() => fail('Could not download the file.'))")
private external fun saveForms(name: String, pdf: Boolean, done: () -> Unit, fail: (String) -> Unit)
@JsFun("() => globalThis.pdfToolkitForms.then(m => m.cancelForms())")
private external fun cancelForms()
@JsFun("() => globalThis.pdfToolkitForms.then(m => m.clearForms())")
private external fun clearForms()
@JsFun("() => globalThis.pdfToolkitForms.then(m => m.closeForms())")
private external fun closeForms()
@JsFun("(name, page, source) => globalThis.pdfToolkitForms.then(m => m.previewForm(name, page, source))")
private external fun previewForm(name: String, page: Int, source: Boolean)
@JsFun("(name, done, fail) => globalThis.pdfToolkitForms.then(m => m.useForm(name, done, fail)).catch(() => fail('processing-failed'))")
private external fun useForm(name: String, done: (String) -> Unit, fail: (String) -> Unit)

private suspend fun <T> formRequest(start: ((T) -> Unit, (String) -> Unit) -> Unit): T =
    suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { cancelForms() }
        start({ if (result.isActive) result.resume(it) },
            { if (result.isActive) result.resumeWithException(FormProblem(it)) })
    }

private fun formString(value: String) = Base64.decode(value).decodeToString()
private fun formList(value: String) = if (value.isBlank()) emptyList() else value.split(',').map(::formString)

internal class BrowserFormsPort : FormsPort {
    override suspend fun open(handle: String, name: String, workspace: Boolean): FormDocument? = formRequest { done, fail ->
        openForms(workspace, { filename, pages, revision, packed ->
            try {
                val fields = packed.lineSequence().filter(String::isNotBlank).map { row ->
                    val items = row.split('\t', limit = 11)
                    FormField(formString(items[0]), formString(items[1]), FormKind.valueOf(items[2]), items[3] == "1",
                        items[4] == "1", items[5] == "1", items[6].toInt(), formList(items[8]), formString(items[7]), formList(items[9]), items[10] == "1")
                }.toList()
                done(FormDocument(filename, revision, pages, fields))
            } catch (_: Exception) { fail("Could not read the form fields.") }
        }, fail, { done(null) })
    }

    override suspend fun readData(handle: String): ByteArray? = formRequest { done, fail ->
        readFormData({ value ->
            try { done(Base64.decode(value)) } catch (_: Exception) { fail("Could not read the form data.") }
        }, fail, { done(null) })
    }

    override suspend fun stagePdf(document: FormDocument, plan: FormPlan): Unit = formRequest { done, fail ->
        val edits = plan.edits.entries.joinToString(",", "[", "]") { "[${it.key.jsonString()},${it.value.jsonString()}]" }
        val fields = plan.fields.joinToString(",", "[", "]") { field ->
            val r = field.rect
            val options = field.choices.joinToString(",", "[", "]") { it.jsonString() }
            "{\"name\":${field.name.jsonString()},\"kind\":${field.kind.name.jsonString()},\"label\":${field.label.jsonString()}," +
                "\"page\":${field.page},\"required\":${field.required},\"rect\":[${r.left},${r.top},${r.width},${r.height}],\"options\":$options}"
        }
        prepareForms("{\"fields\":$fields,\"edits\":$edits,\"flatten\":${plan.flatten}}", { done(Unit) }, fail)
    }

    override suspend fun stageData(bytes: ByteArray): Unit = formRequest { done, fail ->
        stageFormData(Base64.encode(bytes), { done(Unit) }, fail)
    }
    override suspend fun save(destination: String, result: FormsResult): Unit = formRequest { done, fail ->
        saveForms(result.name, result.pdf, { done(Unit) }, fail)
    }
    override fun clear() = clearForms()
    override fun close() = closeForms()
}

@Composable
internal fun BrowserForms(workspace: BrowserWorkspace, model: FormsViewModel = koinViewModel()) {
    val selected = workspace.selected
    val home = LocalContinueAtHome.current
    LaunchedEffect(selected?.id) { selected?.let { model.open(it.handle, it.name, workspace = true) } }
    FormsScreen(model, { model.open("") }, { model.importData("") }, { model.save("") },
        sourcePreview = { doc, page -> browserFilePreview(doc.handle to page, "forms-source", page = page) { previewForm(doc.name, page, true) } },
        preview = { name -> browserFilePreview(name, "forms-result") { previewForm(name, 1, false) } },
        use = { name -> useForm(name, { workspace.accept(it); home() }, workspace::fail) }, web = true)
    BrowserWorkspaceError(workspace)
}
