package org.example.project.pdf

import kotlin.test.*

class PdfStampsTest {
    private val validate = ValidateSplitSelection(30)
    private val page = WatermarkPage(20f, 30f, 300f, 500f, 90)

    @Test
    fun batesMaintainsSequenceAcrossDisjointSelectionAndRejectsOverflow() {
        val options = StampOptions(StampAction.Bates, "3, 5–6", text = "CASE-", start = "98", padding = "3")
        val accepted = assertIs<SplitValidation.Valid>(validate(10, SplitSelection.Stamp(options)))
        assertEquals(listOf(2, 4, 5), layoutIndices(accepted))
        assertEquals(listOf("CASE-098", "CASE-099", "CASE-100"), (0..2).map { stampText(options, it, 3).single().first })
        assertIs<SplitValidation.Invalid>(validate(10, SplitSelection.Stamp(options.copy(padding = "2"))))
    }

    @Test
    fun rotatedMarkupKeepsQuadOrderAndAppearance() {
        val mark = StampMark(StampAction.Highlight, 1, listOf(StampPoint(.25f, .25f), StampPoint(.75f, .5f)))
        val geometry = markGeometry(page, mark)
        assertEquals(listOf(95f, 155f, 95f, 405f, 170f, 155f, 170f, 405f), geometry.quads)
        assertEquals(listOf(93f, 153f, 172f, 407f), geometry.rect)
        assertContains(geometry.appearance, "/Translucent gs")
        assertIs<SplitValidation.Invalid>(validate(1, SplitSelection.Stamp(StampOptions(StampAction.Highlight,
            marks = listOf(mark.copy(page = 2))))))
    }

    @Test
    fun barcodeAddsFramingAndQuietZones() {
        val bars = code39Bars("A1")
        assertEquals(83, bars.width)
        assertEquals(20, bars.runs.size)
        assertEquals(10, bars.runs.first().first)
        assertEquals(10, bars.width - bars.runs.last().let { it.first + it.second })
        assertIs<SplitValidation.Invalid>(validate(1, SplitSelection.Stamp(StampOptions(StampAction.Barcode, text = "lowercase"))))
    }
}
