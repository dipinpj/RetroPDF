package org.example.project.pdf

import kotlin.test.Test
import kotlin.test.assertEquals

class SplitSelectionTest {
    private val validate = ValidateSplitSelection(maxOutputs = 4)

    @Test
    fun compressionRequiresPagesAndReportsMeasuredSavings() {
        val validate = ValidateSplitSelection(30)
        assertEquals(SplitValidation.Valid(listOf(PageSpan(1, 42))), validate(42, SplitSelection.Compress(78)))
        assertEquals(SplitValidation.Invalid(SplitValidation.Issue.InvalidPageCount), validate(0, SplitSelection.Compress(100)))
        assertEquals(
            SplitValidation.Invalid(SplitValidation.Issue.CompressionQuality),
            validate(42, SplitSelection.Compress(34)),
        )
        val smaller = CompressionReport(original = 1000, candidate = 799, scanApplied = false)
        assertEquals(true, smaller.smaller)
        assertEquals(201L, smaller.percent)
        val unchanged = smaller.copy(candidate = 1000)
        assertEquals(false, unchanged.smaller)
        assertEquals(0L, unchanged.percent)
    }

    @Test
    fun fixedGroupsIncludeTheRemainder() {
        assertEquals(
            SplitValidation.Valid(
                listOf(PageSpan(1, 3), PageSpan(4, 6), PageSpan(7, 9), PageSpan(10, 10)),
            ),
            validate(10, SplitSelection.FixedSize("3")),
        )
    }

    @Test
    fun explicitRangesKeepRowOrderAndAllowGaps() {
        assertEquals(
            SplitValidation.Valid(listOf(PageSpan(5, 6), PageSpan(1, 2), PageSpan(9, 9))),
            validate(10, SplitSelection.Rows(listOf("5–6", "1 - 2", "9"))),
        )
    }

    @Test
    fun overlapsAndOutOfBoundsRangesIdentifyTheRow() {
        assertEquals(
            SplitValidation.Invalid(SplitValidation.Issue.OverlappingRanges, 1),
            validate(10, SplitSelection.Rows(listOf("1-5", "5-6"))),
        )
        assertEquals(
            SplitValidation.Invalid(SplitValidation.Issue.OutsideDocument, 1),
            validate(10, SplitSelection.Rows(listOf("1-3", "11"))),
        )
    }

    @Test
    fun invalidAndOversizedSelectionsFailBeforeGeneratingOutputs() {
        assertEquals(
            SplitValidation.Invalid(SplitValidation.Issue.InvalidRange, 0),
            validate(10, SplitSelection.Rows(listOf("5-2"))),
        )
        assertEquals(
            SplitValidation.Invalid(SplitValidation.Issue.InvalidGroupSize),
            validate(10, SplitSelection.FixedSize("0")),
        )
        assertEquals(
            SplitValidation.Invalid(SplitValidation.Issue.TooManyOutputs),
            validate(Int.MAX_VALUE, SplitSelection.FixedSize("1")),
        )
        assertEquals(
            SplitValidation.Valid(listOf(PageSpan(1, Int.MAX_VALUE))),
            validate(Int.MAX_VALUE, SplitSelection.FixedSize(Int.MAX_VALUE.toString())),
        )
    }
}
