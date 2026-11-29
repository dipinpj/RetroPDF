package org.example.project.pdf

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

@JsFun("(workspace, opened, fail, cancel) => globalThis.pdfToolkitReady.then(m => workspace ? m.inspectWorkspaceForMerge(opened, fail) : m.pickMergePdf(opened, fail, cancel)).catch(() => fail('processing-failed'))")
private external fun pickMergePdf(workspace: Boolean, opened: (String, String, Int, Int) -> Unit, fail: (String) -> Unit, canceled: () -> Unit)

@JsFun("(ids, ready, fail) => globalThis.pdfToolkitReady.then(m => m.mergePdfs(ids, ready, fail)).catch(() => fail('processing-failed'))")
private external fun mergePdfs(ids: String, ready: () -> Unit, fail: (String) -> Unit)

@JsFun("(name, done, fail) => globalThis.pdfToolkitReady.then(m => m.downloadMergePdf(name, done, fail)).catch(() => fail('processing-failed'))")
private external fun downloadMergePdf(name: String, done: () -> Unit, fail: (String) -> Unit)

@JsFun("(id) => globalThis.pdfToolkitReady.then(m => m.removeMergePdf(id))")
private external fun removeMergePdf(id: String)

@JsFun("() => globalThis.pdfToolkitReady.then(m => m.clearMergeOutput())")
private external fun clearMergeOutput()

@JsFun("() => globalThis.pdfToolkitReady.then(m => m.cancelMergeJob())")
private external fun cancelMergeJob()

@JsFun("() => globalThis.pdfToolkitReady.then(m => m.closeMerge())")
private external fun closeMerge()

internal class BrowserMergePort : MergePort {
    override suspend fun inspect(handle: String): MergeInput? = suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { cancelMergeJob() }
        pickMergePdf(
            handle.isNotEmpty(),
            { id, name, pages, bytes ->
                if (result.isActive) result.resume(MergeInput(id, name, pages, bytes.toLong()))
                else removeMergePdf(id)
            },
            { if (result.isActive) result.resumeWithException(failure(it)) },
            { if (result.isActive) result.resume(null) },
        )
    }

    override suspend fun merge(inputs: List<MergeInput>) = suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { cancelMergeJob() }
        mergePdfs(
            inputs.joinToString(",") { it.id },
            { if (result.isActive) result.resume(Unit) },
            { if (result.isActive) result.resumeWithException(failure(it)) },
        )
    }

    override suspend fun export(destination: String, name: String) = suspendCancellableCoroutine { result ->
        downloadMergePdf(
            name,
            { if (result.isActive) result.resume(Unit) },
            { if (result.isActive) result.resumeWithException(failure(it)) },
        )
    }

    override fun remove(input: MergeInput) = removeMergePdf(input.id)
    override fun clearOutput() = clearMergeOutput()
    override fun close() = closeMerge()

    private fun failure(code: String) = MergeFailure(when (code) {
        "protected-input" -> "This PDF is password-protected. Add an unprotected copy."
        "unreadable-input" -> "Could not read this PDF. Choose another file or try again."
        "limit-exceeded" -> "These PDFs or the output exceed the browser limits."
        else -> "Could not finish this operation. Try again."
    })
}
