package org.example.project.pdf

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.io.RandomAccessBufferedFileInputStream
import com.tom_roush.pdfbox.io.ScratchFile
import com.tom_roush.pdfbox.pdfparser.PDFParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.io.IOException
import java.nio.file.Files

internal sealed interface StagedPdfSplit {
    data class Ready(
        val directory: File,
        val files: List<File>,
        val compression: CompressionReport? = null,
        val optimization: OptimizationReport? = null,
    ) : StagedPdfSplit
    data class SecurityOnly(val report: SecurityReport) : StagedPdfSplit
    data class OptimizationOnly(val report: OptimizationReport) : StagedPdfSplit
    data class NoSavings(val report: CompressionReport) : StagedPdfSplit
    data class Invalid(val validation: SplitValidation.Invalid) : StagedPdfSplit
    data object ProtectedInput : StagedPdfSplit
    data object UnreadableInput : StagedPdfSplit
    data object StagingFailed : StagedPdfSplit
}

/** Run on a worker thread. The caller owns cleanup of a successful staged batch. */
internal class AndroidPdfSplitter(
    context: Context,
    private val validate: ValidateSplitSelection,
) {
    private val scratch = context.cacheDir
    private val assets = context.assets

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    data class Inspection(val pageCount: Int, val rotations: List<Int>)

    /** Returns null when the document has encryption, including an empty open password. */
    fun inspect(source: File, rotations: Boolean = false): Inspection? = try {
        PDDocument.load(source, scratchStorage()).use { document ->
            if (document.isEncrypted) null else {
                val count = document.numberOfPages
                val angles = if (rotations && count in 1..2000) document.pages.map { it.rotation }
                    else emptyList()
                Inspection(count, angles)
            }
        }
    } catch (_: InvalidPasswordException) {
        null
    }

    fun pageCount(source: File): Int? = inspect(source)?.pageCount

    fun split(
        source: File,
        selection: SplitSelection,
        checkCancellation: () -> Unit,
    ): StagedPdfSplit {
        if (selection is SplitSelection.Security || selection is SplitSelection.Sign) return security(source, selection, null, null, checkCancellation)
        if (selection is SplitSelection.Stamp) return stamps(source, selection, null, checkCancellation)
        if (selection is SplitSelection.Optimize) return optimize(source, selection, checkCancellation)
        if (selection is SplitSelection.Layout) return layout(source, selection, checkCancellation)
        if (selection is SplitSelection.Organize) return organize(source, null, selection, checkCancellation)
        checkCancellation()
        val protection = selection as? SplitSelection.Protect
        val unlock = selection as? SplitSelection.Unlock
        val currentPassword = protection?.currentPassword ?: unlock?.password
        val document = try {
            PDDocument.load(source, currentPassword ?: "", scratchStorage())
        } catch (_: InvalidPasswordException) {
            return if (currentPassword != null) {
                StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.IncorrectPassword))
            } else StagedPdfSplit.ProtectedInput
        } catch (_: IOException) {
            return StagedPdfSplit.UnreadableInput
        }
        return document.use {
            if (unlock != null) return unlockPdf(it, unlock, checkCancellation)
            if (it.isEncrypted && currentPassword == null) return StagedPdfSplit.ProtectedInput
            if (protection != null && it.numberOfPages > 2000) return StagedPdfSplit.StagingFailed
            when (val validation = validate(it.numberOfPages, selection)) {
                is SplitValidation.Invalid -> StagedPdfSplit.Invalid(validation)
                is SplitValidation.Valid -> stage(
                    it,
                    validation.outputs,
                    selection is SplitSelection.Extract,
                    (selection as? SplitSelection.Rotate)?.degrees,
                    (selection as? SplitSelection.Watermark)?.style,
                    protection,
                    (selection as? SplitSelection.Compress)?.quality,
                    source.length(),
                    checkCancellation,
                )
            }
        }
    }

    fun organize(primary: File, donor: File?, selection: SplitSelection.Organize, check: () -> Unit): StagedPdfSplit {
        check()
        if (primary.length() + (donor?.length() ?: 0) > MERGE_MAX_BYTES) return StagedPdfSplit.StagingFailed
        val directory = Files.createTempDirectory(scratch.toPath(), "pdf-organizer-").toFile()
        var staged = false
        try {
            val file = File(directory, "organized.pdf")
            val inputs = mutableListOf<PDDocument>()
            try {
                inputs += PDDocument.load(primary, scratchStorage())
                if (donor != null) inputs += PDDocument.load(donor, scratchStorage())
                if (inputs.any { it.isEncrypted }) return StagedPdfSplit.ProtectedInput
                if (!validPageSequence(selection.pages, inputs.first().numberOfPages, inputs.getOrNull(1)?.numberOfPages ?: 0)) {
                    return StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.InvalidOrganization))
                }
                PDDocument(scratchStorage()).use { assembleAndroidPages(inputs, selection.pages, it, file, check) }
            } finally {
                inputs.forEach { it.close() }
            }
            check()
            if (file.length() > 40L * 1024 * 1024 || pageCount(file) != selection.pages.size) {
                return StagedPdfSplit.StagingFailed
            }
            staged = true
            return StagedPdfSplit.Ready(directory, listOf(file))
        } catch (_: InvalidPasswordException) {
            return StagedPdfSplit.ProtectedInput
        } catch (_: IOException) {
            return StagedPdfSplit.StagingFailed
        } finally {
            if (!staged) directory.deleteRecursively()
        }
    }

    private fun layout(source: File, selection: SplitSelection.Layout, check: () -> Unit): StagedPdfSplit {
        if (source.length() > MERGE_MAX_BYTES) return StagedPdfSplit.StagingFailed
        val directory = Files.createTempDirectory(scratch.toPath(), "pdf-layout-").toFile()
        var staged = false
        try {
            val result = File(directory, "layout.pdf")
            val expected = PDDocument.load(source, scratchStorage()).use { document ->
                if (document.isEncrypted) return StagedPdfSplit.ProtectedInput
                val validation = validate(document.numberOfPages, selection)
                if (validation is SplitValidation.Invalid) return StagedPdfSplit.Invalid(validation)
                if (document.interactiveLayout()) return StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.InteractiveLayout))
                if (document.unsupportedLayout()) return StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.UnsupportedLayout))
                val options = selection.options
                val indices = layoutIndices(validation as SplitValidation.Valid)
                val trims = if (options.action == LayoutAction.Trim) detectedTrim(source, indices, check) else emptyMap()
                val sheets = layoutSheets(document.pages.map { it.layoutPage() }, indices, options, trims)
                if (sheets.any { it.width > 14400 || it.height > 14400 }) {
                    return StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.InvalidLayout))
                }
                val crop = options.action == LayoutAction.Crop || options.action == LayoutAction.Trim
                PDDocument(scratchStorage()).use { output ->
                    writeLayout(document, output, sheets, crop, check)
                    (if (crop) document else output).save(result)
                }
                sheets.size
            }
            check()
            if (result.length() > 40L * 1024 * 1024 || pageCount(result) != expected) return StagedPdfSplit.StagingFailed
            staged = true
            return StagedPdfSplit.Ready(directory, listOf(result))
        } catch (_: InvalidPasswordException) {
            return StagedPdfSplit.ProtectedInput
        } catch (_: IOException) {
            return StagedPdfSplit.StagingFailed
        } finally {
            if (!staged) directory.deleteRecursively()
        }
    }

    fun security(source: File, selection: SplitSelection, image: ByteArray?, credential: ByteArray?, check: () -> Unit): StagedPdfSplit {
        val options = (selection as? SplitSelection.Security)?.options
        if (source.length() + (image?.size ?: 0) > MERGE_MAX_BYTES) return StagedPdfSplit.StagingFailed
        val directory = Files.createTempDirectory(scratch.toPath(), "pdf-security-").toFile()
        var complete = false
        try {
            val target = File(directory, "secured.pdf")
            val count = PDDocument.load(source, scratchStorage()).use { document ->
                if (document.isEncrypted) return StagedPdfSplit.ProtectedInput
                val validation = validate(document.numberOfPages, selection)
                if (validation is SplitValidation.Invalid) return StagedPdfSplit.Invalid(validation)
                when {
                    selection is SplitSelection.Sign -> {
                        val key = credential ?: return StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.CertificateRequired))
                        signAndroidPdf(document, target, key, selection.password, check)
                    }
                    options?.action == SecurityAction.Verify -> return StagedPdfSplit.SecurityOnly(verifyAndroidPdf(document, source, check))
                    options?.usesRaster() == true -> PDDocument(scratchStorage()).use { output ->
                        rasterSecurePdf(source, document, output, options.areas.takeIf { options.action == SecurityAction.Redact }.orEmpty(), check)
                        check()
                        output.save(target)
                    }
                    options?.action == SecurityAction.Sanitize -> {
                        sanitizeAndroid(document, options, true, check)
                        check()
                        document.save(target)
                    }
                    options?.action == SecurityAction.Visible -> {
                        applyVisibleSignature(document, assets, options, image, check)
                        check()
                        document.save(target)
                    }
                    else -> return StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.UnsupportedSecurity))
                }
                document.numberOfPages
            }
            check()
            if (target.length() > 40L * 1024 * 1024) return StagedPdfSplit.StagingFailed
            PDDocument.load(target, scratchStorage()).use { result ->
                if (result.isEncrypted || result.numberOfPages != count) return StagedPdfSplit.StagingFailed
                if (options?.usesRaster() == true &&
                    (result.documentCatalog.cosObject.keySet().any { it.name !in setOf("Type", "Pages", "Version") } ||
                        result.pages.any { page -> page.annotations.isNotEmpty() || page.resources.fontNames.any() ||
                            page.resources.xObjectNames.count() != 1 })) return StagedPdfSplit.StagingFailed
                if (options?.action == SecurityAction.Sanitize && !options.layers && sanitizeAndroid(result, options, false, check) != 0)
                    return StagedPdfSplit.StagingFailed
                if (selection is SplitSelection.Sign && !androidSignatureIntegrity(result, target, check))
                    return StagedPdfSplit.StagingFailed
            }
            complete = true
            return StagedPdfSplit.Ready(directory, listOf(target))
        } catch (failure: WatermarkFailure) {
            return StagedPdfSplit.Invalid(SplitValidation.Invalid(failure.issue))
        } catch (_: InvalidPasswordException) {
            return StagedPdfSplit.ProtectedInput
        } catch (_: IOException) {
            return StagedPdfSplit.StagingFailed
        } finally {
            if (!complete) directory.deleteRecursively()
        }
    }

    private fun unlockPdf(document: PDDocument, selection: SplitSelection.Unlock, check: () -> Unit): StagedPdfSplit {
        if (!document.isEncrypted) return StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.InvalidSecurity))
        val count = document.numberOfPages
        val validated = validate(count, selection)
        if (validated is SplitValidation.Invalid) return StagedPdfSplit.Invalid(validated)
        if (count > 2000) return StagedPdfSplit.StagingFailed
        val directory = Files.createTempDirectory(scratch.toPath(), "pdf-unlock-").toFile()
        var success = false
        try {
            val target = File(directory, "unlocked.pdf")
            check()
            document.setAllSecurityToBeRemoved(true)
            document.save(target)
            check()
            if (target.length() > 40L * 1024 * 1024 || pageCount(target) != count) return StagedPdfSplit.StagingFailed
            success = true
            return StagedPdfSplit.Ready(directory, listOf(target))
        } catch (_: IOException) {
            return StagedPdfSplit.StagingFailed
        } finally {
            if (!success) directory.deleteRecursively()
        }
    }

    fun inspectContent(source: File, check: () -> Unit): ContentInventory =
        PDDocument.load(source, scratchStorage()).use { document ->
            if (document.isEncrypted) throw IOException("Encrypted document")
            inspectAndroidContent(document, check)
        }

    fun stamps(source: File, selection: SplitSelection.Stamp, image: ByteArray?, check: () -> Unit): StagedPdfSplit {
        if (source.length() + (image?.size ?: 0) > MERGE_MAX_BYTES) return StagedPdfSplit.StagingFailed
        val directory = Files.createTempDirectory(scratch.toPath(), "pdf-stamps-").toFile()
        var staged = false
        try {
            val file = File(directory, "stamped.pdf")
            val count = PDDocument.load(source, scratchStorage()).use { document ->
                if (document.isEncrypted) return StagedPdfSplit.ProtectedInput
                val validation = validate(document.numberOfPages, selection)
                if (validation is SplitValidation.Invalid) return StagedPdfSplit.Invalid(validation)
                applyAndroidStamps(document, assets, selection.options, layoutIndices(validation as SplitValidation.Valid), image, check)
                check()
                document.save(file)
                document.numberOfPages
            }
            check()
            if (file.length() > 40L * 1024 * 1024 || pageCount(file) != count) return StagedPdfSplit.StagingFailed
            staged = true
            return StagedPdfSplit.Ready(directory, listOf(file))
        } catch (error: WatermarkFailure) {
            return StagedPdfSplit.Invalid(SplitValidation.Invalid(error.issue))
        } catch (_: InvalidPasswordException) {
            return StagedPdfSplit.ProtectedInput
        } catch (_: IOException) {
            return StagedPdfSplit.StagingFailed
        } finally {
            if (!staged) directory.deleteRecursively()
        }
    }

    private fun optimize(source: File, selection: SplitSelection.Optimize, check: () -> Unit): StagedPdfSplit {
        if (source.length() > MERGE_MAX_BYTES) return StagedPdfSplit.StagingFailed
        val directory = Files.createTempDirectory(scratch.toPath(), "pdf-optimize-").toFile()
        var staged = false
        try {
            val target = File(directory, "optimized.pdf")
            val opts = selection.options
            val notes = mutableListOf<String>()
            val expected = PDDocument.load(source, scratchStorage()).use { document ->
                if (document.isEncrypted) return StagedPdfSplit.ProtectedInput
                val validation = validate(document.numberOfPages, selection)
                if (validation !is SplitValidation.Valid) return StagedPdfSplit.Invalid(validation as SplitValidation.Invalid)
                val indices = layoutIndices(validation)
                when (opts.action) {
                    OptimizationAction.Inspect -> return StagedPdfSplit.OptimizationOnly(
                        OptimizationReport(source.length(), null, inspectOptimization(document, indices, check)))
                    OptimizationAction.Metadata -> {
                        if (opts.info) document.document.trailer.removeItem(COSName.INFO)
                        if (opts.xmp) document.documentCatalog.metadata = null
                        notes += "Selected document-level metadata removed."
                    }
                    OptimizationAction.Compact -> notes += "Rewrote the reachable PDF object graph."
                    OptimizationAction.Downsample, OptimizationAction.GrayImages -> {
                        val changed = optimizeSelectedImages(document, indices.toSet(), opts.edge,
                            opts.action == OptimizationAction.GrayImages, check)
                        notes += "Updated $changed image resources."
                        if (changed == 0) return StagedPdfSplit.OptimizationOnly(OptimizationReport(source.length(), source.length(), notes))
                    }
                    OptimizationAction.GrayPages -> {
                        if (document.interactiveLayout()) return StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.InteractiveLayout))
                        if (document.unsupportedLayout() || indices.size > 30) return StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.InvalidOptimization))
                        rasterGrayPages(document, source, indices, check)
                        notes += "Rasterized ${indices.size} pages. Text on those pages is no longer searchable."
                    }
                    OptimizationAction.Repair -> notes += "Recovered and rewrote ${document.numberOfPages} pages. Review for missing content."
                    OptimizationAction.Linearize -> return StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.InvalidOptimization))
                }
                check()
                document.save(target)
                document.numberOfPages
            }
            if (target.length() > 40L * 1024 * 1024 || !verifyOptimization(target, expected, opts)) return StagedPdfSplit.StagingFailed
            check()
            staged = true
            return StagedPdfSplit.Ready(directory, listOf(target),
                optimization = OptimizationReport(source.length(), target.length(), notes))
        } catch (_: InvalidPasswordException) {
            return StagedPdfSplit.ProtectedInput
        } catch (_: IOException) {
            return StagedPdfSplit.StagingFailed
        } finally {
            if (!staged) directory.deleteRecursively()
        }
    }

    private fun verifyOptimization(file: File, count: Int, options: OptimizationOptions): Boolean {
        return RandomAccessBufferedFileInputStream(file).use { input ->
            ScratchFile(scratchStorage()).use { storage ->
                val parser = PDFParser(input, storage)
                parser.isLenient = false
                parser.parse()
                parser.pdDocument.use { document ->
                    document.numberOfPages == count && !document.isEncrypted &&
                        (options.action != OptimizationAction.Metadata ||
                            ((!options.info || !document.document.trailer.containsKey(COSName.INFO)) &&
                                (!options.xmp || document.documentCatalog.metadata == null)))
                }
            }
        }
    }

    private fun scratchStorage() = MemoryUsageSetting.setupTempFileOnly().setTempDir(scratch)

    private fun stage(
        source: PDDocument,
        spans: List<PageSpan>,
        extracting: Boolean,
        rotation: Int?,
        watermark: WatermarkStyle?,
        protection: SplitSelection.Protect?,
        scanCompression: Int?,
        inputBytes: Long,
        checkCancellation: () -> Unit,
    ): StagedPdfSplit {
        val directory = try {
            Files.createTempDirectory(scratch.toPath(), "pdf-split-").toFile()
        } catch (_: IOException) {
            return StagedPdfSplit.StagingFailed
        }

        var complete = false
        try {
            if (scanCompression != null) {
                val file = File(directory, "compressed.pdf")
                val count = source.numberOfPages
                val scanApplied = optimizePdf(source, directory, scanCompression, checkCancellation)
                checkCancellation()
                source.save(file)
                val report = CompressionReport(inputBytes, file.length(), scanApplied)
                PDDocument.load(file, scratchStorage()).use { output ->
                    if (output.isEncrypted || output.numberOfPages != count) throw IOException("Invalid output PDF")
                }
                checkCancellation()
                if (!report.smaller) return StagedPdfSplit.NoSavings(report)
                complete = true
                return StagedPdfSplit.Ready(directory, listOf(file), report)
            }
            val files = if (protection != null) {
                val file = File(directory, "protected.pdf")
                writeProtectedPdf(source, protection.password, file, protection.canPrint, protection.canCopy, ::scratchStorage, checkCancellation)
                listOf(file)
            } else if (watermark != null) {
                val file = File(directory, "watermarked.pdf")
                val originalPages = source.numberOfPages
                appendWatermark(source, assets, spans, watermark, checkCancellation)
                checkCancellation()
                source.save(file)
                if (file.length() > 40L * 1024 * 1024) throw IOException("Output exceeds limit")
                PDDocument.load(file, scratchStorage()).use { result ->
                    if (result.numberOfPages != originalPages) throw IOException("Unexpected page count")
                }
                listOf(file)
            } else if (rotation == null) {
                val batches = if (extracting) listOf(spans) else spans.map(::listOf)
                batches.mapIndexed { index, batch ->
                    checkCancellation()
                    val name = if (extracting) "extracted-pages.pdf" else
                        "split-${(index + 1).toString().padStart(3, '0')}.pdf"
                    val file = File(directory, name)
                    PDDocument(scratchStorage()).use { output ->
                        for (span in batch) {
                            for (pageIndex in span.first - 1 until span.last) {
                                checkCancellation()
                                val page = source.getPage(pageIndex)
                                output.importPage(page).resources = page.resources
                            }
                        }
                        checkCancellation()
                        output.save(file)
                    }
                    PDDocument.load(file, scratchStorage()).use { result ->
                        if (result.numberOfPages != batch.sumOf { it.last - it.first + 1 }) {
                            throw IOException("Unexpected page count")
                        }
                    }
                    file
                }
            } else {
                val file = File(directory, "rotated.pdf")
                val expected = source.pages.map { it.rotation }.toMutableList()
                for (span in spans) {
                    for (index in span.first - 1 until span.last) {
                        checkCancellation()
                        val updated = rotationAfter(expected[index], rotation)
                        source.getPage(index).rotation = updated
                        expected[index] = updated
                    }
                }
                checkCancellation()
                source.save(file)
                PDDocument.load(file, scratchStorage()).use { result ->
                    if (result.pages.map { it.rotation } != expected) {
                        throw IOException("Unexpected page rotations")
                    }
                }
                listOf(file)
            }
            checkCancellation()
            complete = true
            return StagedPdfSplit.Ready(directory, files)
        } catch (failure: WatermarkFailure) {
            return StagedPdfSplit.Invalid(SplitValidation.Invalid(failure.issue))
        } catch (_: IOException) {
            return StagedPdfSplit.StagingFailed
        } finally {
            if (!complete) directory.deleteRecursively()
        }
    }
}
