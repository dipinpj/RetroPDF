package org.example.project.pdf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WatermarkSettingsTest {
    @Test
    fun validatesContentAndStyle() {
        assertEquals(SplitValidation.Issue.WatermarkText, watermarkIssue(WatermarkStyle("   ")))
        assertEquals(SplitValidation.Issue.WatermarkText, watermarkIssue(WatermarkStyle("X".repeat(121))))
        assertEquals(SplitValidation.Issue.WatermarkGlyph, watermarkIssue(WatermarkStyle("Draft 🙂")))
        assertEquals(SplitValidation.Issue.WatermarkStyle, watermarkIssue(WatermarkStyle("Draft", opacity = "9")))
        assertNull(watermarkIssue(WatermarkStyle("DRAFT (É) Ελληνικά")))
    }

    @Test
    fun placesTopBaselineInRotatedCropBoxAndRejectsClipping() {
        val page = WatermarkPage(left = 40f, bottom = 20f, width = 200f, height = 300f, rotation = 90)
        val style = WatermarkStyle("Draft", position = WatermarkPosition.Top)
        val baseline = assertNotNull(watermarkBaseline(page, 100f, 20f, -5f, style))
        assertEquals(70f, baseline.x, 0.01f)
        assertEquals(120f, baseline.y, 0.01f)
        assertNull(watermarkBaseline(page, 300f, 20f, -5f, style))
    }
}
