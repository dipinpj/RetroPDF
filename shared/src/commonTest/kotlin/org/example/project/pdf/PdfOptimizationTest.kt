package org.example.project.pdf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PdfOptimizationTest {
    private val validate = ValidateSplitSelection(30)

    @Test
    fun validatesScopesAndRasterBudget() {
        val selected = OptimizationOptions(OptimizationAction.GrayPages, "31–55")
        val valid = assertIs<SplitValidation.Valid>(validate(100, SplitSelection.Optimize(selected)))
        assertEquals(listOf(PageSpan(31, 55)), valid.outputs)
        val invalid = assertIs<SplitValidation.Invalid>(validate(100, SplitSelection.Optimize(selected.copy(ranges = ""))))
        assertEquals(SplitValidation.Issue.OptimizationPageLimit, invalid.issue)
    }

    @Test
    fun requiresMetadataStoreAndSupportedDownsamplingTarget() {
        listOf(
            OptimizationOptions(OptimizationAction.Metadata, info = false, xmp = false),
            OptimizationOptions(OptimizationAction.Downsample, edge = 1),
        ).forEach { options ->
            val result = assertIs<SplitValidation.Invalid>(validate(10, SplitSelection.Optimize(options)))
            assertEquals(SplitValidation.Issue.InvalidOptimization, result.issue)
        }
    }
}
