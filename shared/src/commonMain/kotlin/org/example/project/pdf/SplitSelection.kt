package org.example.project.pdf

/** A one-based, inclusive selection in the source document. */
data class PageSpan(val first: Int, val last: Int)

sealed interface SplitSelection {
    data class Security(val options: SecurityOptions) : SplitSelection
    class Sign(val password: String) : SplitSelection
    class Unlock(val password: String) : SplitSelection
    data class Stamp(val options: StampOptions) : SplitSelection
    data class Optimize(val options: OptimizationOptions) : SplitSelection
    data class Layout(val options: LayoutOptions) : SplitSelection
    data class Organize(val pages: List<OrganizedPage>, val donorPages: Int) : SplitSelection
    data class Rows(val ranges: List<String>) : SplitSelection
    data class Compress(val quality: Int) : SplitSelection
    data class Extract(val expression: String) : SplitSelection
    class Protect(val password: String, val currentPassword: String? = null,
                  val canPrint: Boolean = true, val canCopy: Boolean = true) : SplitSelection
    data class Watermark(val expression: String?, val style: WatermarkStyle) : SplitSelection
    data class Rotate(val expression: String?, val degrees: Int) : SplitSelection
    data class FixedSize(val pagesPerFile: String) : SplitSelection
}

sealed interface SplitValidation {
    data class Valid(val outputs: List<PageSpan>) : SplitValidation
    data class Invalid(val issue: Issue, val row: Int? = null) : SplitValidation

    enum class Issue {
        InvalidSecurity, SecurityRasterLimit, CertificateRequired, UnsupportedSecurity, InvalidContentEdit, UnsupportedContentEdit, InvalidStamp, InvalidOptimization, OptimizationPageLimit, CompressionQuality, InvalidOrganization, InvalidLayout, InteractiveLayout, UnsupportedLayout,
        InvalidPageCount, EmptySelection, InvalidRange, OutsideDocument, OverlappingRanges,
        InvalidGroupSize, TooManyOutputs, TooManyTerms, InvalidRotation, RotationUnchanged, WatermarkText, WatermarkGlyph, WatermarkStyle, WatermarkFit, PasswordRequired,
        PasswordLength, PasswordCharacters, PasswordMismatch, IncorrectPassword
    }
}

class ValidateSplitSelection(private val maxOutputs: Int) {
    init {
        require(maxOutputs > 0)
    }

    operator fun invoke(pageCount: Int, selection: SplitSelection): SplitValidation {
        if (pageCount <= 0) return invalid(SplitValidation.Issue.InvalidPageCount)
        return when (selection) {
            is SplitSelection.Security -> securityIssue(selection.options, pageCount)?.let(::invalid)
                ?: SplitValidation.Valid(listOf(PageSpan(1, pageCount)))
            is SplitSelection.Unlock -> if (selection.password.isEmpty() || selection.password.length > 127)
                invalid(SplitValidation.Issue.PasswordRequired) else SplitValidation.Valid(listOf(PageSpan(1, pageCount)))
            is SplitSelection.Sign -> if (selection.password.length > 127 || pageCount > 2000)
                invalid(SplitValidation.Issue.CertificateRequired) else SplitValidation.Valid(listOf(PageSpan(1, pageCount)))
            is SplitSelection.Stamp -> {
                val options = selection.options
                val spans = if (options.action.editable || options.action == StampAction.Content || options.range.isBlank())
                    SplitValidation.Valid(listOf(PageSpan(1, pageCount))) else validateExpression(pageCount, options.range)
                if (pageCount > 2000) invalid(SplitValidation.Issue.InvalidStamp)
                else if (spans is SplitValidation.Valid) stampIssue(options, pageCount, spans.outputs)?.let(::invalid) ?: spans
                else spans
            }
            is SplitSelection.Optimize -> {
                val options = selection.options
                val spans = if (options.action.scoped && options.ranges.isNotBlank())
                    validateExpression(pageCount, options.ranges) else SplitValidation.Valid(listOf(PageSpan(1, pageCount)))
                when {
                    pageCount > 2000 || !optimizationOptionsValid(options) -> invalid(SplitValidation.Issue.InvalidOptimization)
                    options.action == OptimizationAction.GrayPages && spans is SplitValidation.Valid &&
                        spans.outputs.sumOf { it.last - it.first + 1 } > 30 -> invalid(SplitValidation.Issue.OptimizationPageLimit)
                    else -> spans
                }
            }
            is SplitSelection.Layout -> {
                val options = selection.options
                val spans = if (options.expression.isBlank()) SplitValidation.Valid(listOf(PageSpan(1, pageCount)))
                    else validateExpression(pageCount, options.expression)
                if (pageCount > LAYOUT_PAGE_LIMIT || options.numbers() == null ||
                    (options.action == LayoutAction.Consistent && options.amount.toDouble() > pageCount) ||
                    (options.action == LayoutAction.Spread && spans is SplitValidation.Valid &&
                        pageCount + spans.outputs.sumOf { it.last - it.first + 1 } > LAYOUT_PAGE_LIMIT)
                ) invalid(SplitValidation.Issue.InvalidLayout) else spans
            }
            is SplitSelection.Organize -> if (validPageSequence(selection.pages, pageCount, selection.donorPages))
                SplitValidation.Valid(listOf(PageSpan(1, pageCount))) else invalid(SplitValidation.Issue.InvalidOrganization)
            is SplitSelection.Rows -> validateRows(pageCount, selection.ranges)
            is SplitSelection.Compress -> if (selection.quality in 35..100)
                SplitValidation.Valid(listOf(PageSpan(1, pageCount))) else invalid(SplitValidation.Issue.CompressionQuality)
            is SplitSelection.Extract -> validateExpression(pageCount, selection.expression)
            is SplitSelection.Protect -> {
                val issue = newPasswordIssue(selection.password)
                if (issue != null) invalid(issue)
                else SplitValidation.Valid(listOf(PageSpan(1, pageCount)))
            }
            is SplitSelection.Watermark -> {
                val issue = watermarkIssue(selection.style)
                if (issue != null) invalid(issue)
                else selection.expression?.let { validateExpression(pageCount, it) }
                    ?: SplitValidation.Valid(listOf(PageSpan(1, pageCount)))
            }
            is SplitSelection.Rotate -> {
                when (selection.degrees) {
                    0 -> invalid(SplitValidation.Issue.RotationUnchanged)
                    90, 180, 270 -> selection.expression?.let { validateExpression(pageCount, it) }
                        ?: SplitValidation.Valid(listOf(PageSpan(1, pageCount)))
                    else -> invalid(SplitValidation.Issue.InvalidRotation)
                }
            }
            is SplitSelection.FixedSize -> validateGroups(pageCount, selection.pagesPerFile)
        }
    }

    private fun validateExpression(pageCount: Int, expression: String): SplitValidation {
        if (expression.length > 20_000) return invalid(SplitValidation.Issue.TooManyTerms)
        return validateRows(pageCount, expression.split(','), extracting = true)
    }

    private fun validateRows(pageCount: Int, rows: List<String>, extracting: Boolean = false): SplitValidation {
        if (rows.isEmpty()) return invalid(SplitValidation.Issue.EmptySelection)
        val limit = if (extracting) 2000 else maxOutputs
        if (rows.size > limit) {
            return invalid(if (extracting) SplitValidation.Issue.TooManyTerms else SplitValidation.Issue.TooManyOutputs)
        }
        val spans = mutableListOf<PageSpan>()
        rows.forEachIndexed { index, row ->
            val match = range.matchEntire(row.trim())
                ?: return invalid(SplitValidation.Issue.InvalidRange, index)
            val (start, end) = match.destructured
            val first = start.toIntOrNull()
                ?: return invalid(SplitValidation.Issue.OutsideDocument, index)
            val last = if (end.isEmpty()) first else end.toIntOrNull()
                ?: return invalid(SplitValidation.Issue.OutsideDocument, index)
            if (first !in 1..pageCount || last !in 1..pageCount) {
                return invalid(SplitValidation.Issue.OutsideDocument, index)
            }
            if (first > last) return invalid(SplitValidation.Issue.InvalidRange, index)
            if (spans.any { first <= it.last && last >= it.first }) {
                return invalid(SplitValidation.Issue.OverlappingRanges, index)
            }
            spans += PageSpan(first, last)
        }
        return SplitValidation.Valid(spans)
    }

    private fun validateGroups(pageCount: Int, input: String): SplitValidation {
        val size = input.trim().takeIf { digits.matches(it) }?.toIntOrNull()
        if (size == null || size <= 0) return invalid(SplitValidation.Issue.InvalidGroupSize)
        val outputCount = (pageCount - 1) / size + 1
        if (outputCount > maxOutputs) return invalid(SplitValidation.Issue.TooManyOutputs)
        return SplitValidation.Valid(List(outputCount) { index ->
            val first = index * size + 1
            val remaining = pageCount - first
            PageSpan(first, first + minOf(size - 1, remaining))
        })
    }

    private fun invalid(issue: SplitValidation.Issue, row: Int? = null) =
        SplitValidation.Invalid(issue, row)

    private companion object {
        val range = Regex("""([0-9]+)(?:\s*[-–]\s*([0-9]+))?""")
        val digits = Regex("""[0-9]+""")
    }
}


internal fun rotationAfter(original: Int, delta: Int): Int =
    ((original + delta) % 360 + 360) % 360
