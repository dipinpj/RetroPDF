package org.example.project.pdf

import kotlin.test.Test
import kotlin.test.assertEquals

class RotateSelectionTest {
    private val validate = ValidateSplitSelection(maxOutputs = 30)

    @Test
    fun validatesSelectedPagesAndAllPages() {
        assertEquals(listOf(PageSpan(1, 5)), (validate(5, SplitSelection.Rotate(null, 90)) as SplitValidation.Valid).outputs)
        assertEquals(
            listOf(PageSpan(2, 2), PageSpan(4, 5)),
            (validate(5, SplitSelection.Rotate("2,4–5", 270)) as SplitValidation.Valid).outputs,
        )
        assertEquals(SplitValidation.Invalid(SplitValidation.Issue.InvalidRange, 0), validate(5, SplitSelection.Rotate("", 90)))
    }

    @Test
    fun rejectsNoOpAndNonQuarterTurns() {
        assertEquals(SplitValidation.Invalid(SplitValidation.Issue.RotationUnchanged), validate(5, SplitSelection.Rotate(null, 0)))
        assertEquals(SplitValidation.Invalid(SplitValidation.Issue.InvalidRotation), validate(5, SplitSelection.Rotate(null, 45)))
        assertEquals(180, rotationAfter(90, 90))
        assertEquals(270, rotationAfter(0, -90))
        assertEquals(0, rotationAfter(270, 90))
    }
}
