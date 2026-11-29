package org.example.project.pdf

import kotlin.test.Test
import kotlin.test.assertEquals

class ExtractSelectionTest {
    private val validate = ValidateSplitSelection(maxOutputs = 30)

    @Test
    fun extractsCommaSeparatedTermsInTypedOrder() {
        assertEquals(
            SplitValidation.Valid(listOf(PageSpan(5, 5), PageSpan(1, 3))),
            validate(10, SplitSelection.Extract(" 5, 1–3 ")),
        )
    }

    @Test
    fun identifiesTheFirstInvalidTerm() {
        val cases = mapOf(
            "5," to SplitValidation.Issue.InvalidRange,
            "5, 2-1" to SplitValidation.Issue.InvalidRange,
            "5, 11" to SplitValidation.Issue.OutsideDocument,
            "5, 4-6" to SplitValidation.Issue.OverlappingRanges,
        )
        for ((value, expected) in cases) {
            assertEquals(SplitValidation.Invalid(expected, 1), validate(10, SplitSelection.Extract(value)))
        }
    }

    @Test
    fun acceptsMoreTermsThanSplitOutputLimit() {
        val expression = (99 downTo 1).joinToString(",")
        assertEquals(99, (validate(100, SplitSelection.Extract(expression)) as SplitValidation.Valid).outputs.size)
    }
}
