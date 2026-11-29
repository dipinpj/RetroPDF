package org.example.project.pdf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ImagePdfLayoutTest {
    @Test
    fun fitsPortraitImageInsideLandscapeMargins() {
        val fit = imageFit(30, 60, 842, 595, 30)
        assertEquals(287.25f, fit.left, 0.01f)
        assertEquals(30f, fit.top, 0.01f)
        assertEquals(267.5f, fit.width, 0.01f)
        assertEquals(535f, fit.height, 0.01f)
    }

    @Test
    fun validatesMarginsAndPixelLimits() {
        assertNull(ImagePdfOptions(paper = ImagePaper.Letter, marginText = "306").margin)
        assertEquals(297, ImagePdfOptions(marginText = "297").margin)
        assertNull(ImagePdfOptions(marginText = "-1").margin)
        val image = ImagePdfInput("id", "image.png", 5000, 4000, 1000, null)
        assertNotNull(validateImages(listOf(image)))
        assertNull(validateImages(listOf(image.copy(width = 4000))))
        assertNotNull(validateImages(List(4) { image.copy(width = 4000) }))
    }
}
