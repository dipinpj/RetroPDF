package org.example.project.pdf

import kotlin.test.*

class PdfSecurityTest {
    @Test
    fun rasterActionsRequireReviewableSizedInputsAndStrongAreas() {
        val mark = StampMark(StampAction.Square, 2, listOf(StampPoint(.2f, .15f), StampPoint(.8f, .35f)))
        assertNull(securityIssue(SecurityOptions(areas = listOf(mark)), 2))
        assertEquals(SplitValidation.Issue.SecurityRasterLimit, securityIssue(SecurityOptions(areas = listOf(mark)), 31))
        assertEquals(SplitValidation.Issue.InvalidSecurity, securityIssue(SecurityOptions(areas = listOf(mark)), 1))
        assertEquals(SplitValidation.Issue.InvalidSecurity, securityIssue(SecurityOptions(areas = listOf(
            mark.copy(points = listOf(StampPoint(.2f, .15f), StampPoint(.2f, .35f))))), 2))
        assertNotNull(securityIssue(SecurityOptions(action = SecurityAction.Sanitize, metadata = false, attachments = false, actions = false), 5))
        assertTrue(SecurityOptions(action = SecurityAction.Sanitize, layers = true).usesRaster())
    }
}
