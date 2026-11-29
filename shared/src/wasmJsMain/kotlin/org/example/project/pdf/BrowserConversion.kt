@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package org.example.project.pdf

import androidx.compose.runtime.Composable
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.koin.compose.viewmodel.koinViewModel

@JsFun("(ext, archive, done, fail) => globalThis.pdfToolkitConversion.then(m => m.pickConversion(ext, archive, done, fail)).catch(() => fail('Could not open the file picker.'))")
private external fun pickConversion(ext: String, archive: Boolean, done: (String, String) -> Unit, fail: (String) -> Unit)

@JsFun("(plan, done, fail) => globalThis.pdfToolkitConversion.then(m => m.createConversion(plan, done, fail)).catch(() => fail('Could not create the PDF.'))")
private external fun createConversion(plan: String, done: () -> Unit, fail: (String) -> Unit)

@JsFun("(name, done) => globalThis.pdfToolkitConversion.then(m => done(m.saveConversion(name))).catch(() => done(false))")
private external fun saveConversion(name: String, done: (Boolean) -> Unit)

@JsFun("() => globalThis.pdfToolkitConversion.then(m => m.cancelConversion())")
private external fun cancelConversion()
@JsFun("() => globalThis.pdfToolkitConversion.then(m => m.clearConversion())")
private external fun clearConversion()
@JsFun("(name) => globalThis.pdfToolkitConversion.then(m => m.previewConversion(name))")
private external fun previewConversion(name: String)
@JsFun("(name, done, fail) => globalThis.pdfToolkitConversion.then(m => m.useConversion(name, done, fail)).catch(() => fail('processing-failed'))")
private external fun useConversion(name: String, done: (String) -> Unit, fail: (String) -> Unit)

internal class BrowserConversionPort : ConversionPort {
    override suspend fun read(handle: String, format: ConversionFormat): ConversionDocument? {
        val (name, contents) = suspendCancellableCoroutine { result ->
            result.invokeOnCancellation { cancelConversion() }
            pickConversion(format.extensions.joinToString(",") { ".$it" }, format.archive,
                { name, value -> if (result.isActive) result.resume(name to value) },
                { error -> if (result.isActive) result.resumeWithException(ConversionProblem(error)) })
        }
        if (name.isEmpty()) return null
        val files = if (format.archive && contents.isNotEmpty()) contents.split('\u001e').associate {
            it.substringBefore('\u001f') to it.substringAfter('\u001f')
        } else emptyMap()
        return convertSource(format, name, contents.takeUnless { format.archive }, files)
    }

    override suspend fun render(pages: List<ConversionPage>): Unit = suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { cancelConversion() }
        val plan = pages.joinToString(",", "[", "]") { page ->
            val marks = page.marks.joinToString(",", "[", "]") { mark ->
                "[${mark.x},${mark.y},${mark.width},${mark.height},${mark.size},${mark.text.jsonString()},${mark.shape}]"
            }
            "[${page.width},${page.height},$marks]"
        }
        createConversion(plan, { if (result.isActive) result.resume(Unit) },
            { if (result.isActive) result.resumeWithException(ConversionProblem(it)) })
    }

    override suspend fun save(destination: String, name: String): Unit = suspendCancellableCoroutine { result ->
        saveConversion(name) { if (result.isActive) {
            if (it) result.resume(Unit) else result.resumeWithException(ConversionProblem("Could not download the PDF."))
        } }
    }

    override fun clear() = clearConversion()
}

@Composable
internal fun BrowserConversion(workspace: BrowserWorkspace, model: ConversionViewModel = koinViewModel()) {
    val home = LocalContinueAtHome.current
    ConversionScreen(model, { model.pick("") }, { model.save("") }, download = true,
        preview = { _, name -> browserFilePreview(name, "conversion") { previewConversion(name) } },
        use = { _, name -> useConversion(name, { workspace.accept(it); home() }, workspace::fail) })
    BrowserWorkspaceError(workspace)
}
