package org.example.project.pdf

import kotlin.test.*

class InspectionLogicTest {
    @Test fun anchorsPreventAnInsertionFromShiftingLaterPages() {
        val before = listOf(1, 2, 3)
        val after = listOf(1, 2, 3, 4)
        val a = mapOf(1 to " Opening ", 2 to "Middle", 3 to "End")
        val b = mapOf(1 to "Opening", 2 to "New page", 3 to "Middle", 4 to "End")
        assertEquals(listOf(ComparisonPair(1, 1), ComparisonPair(null, 2), ComparisonPair(2, 3), ComparisonPair(3, 4)),
            alignComparison(before, after, a, b, CompareAlignment.Anchors))
        assertEquals(listOf(ComparisonPair(1, 1), ComparisonPair(2, 2), ComparisonPair(3, 3), ComparisonPair(null, 4)),
            alignComparison(before, after, a, b, CompareAlignment.Position))
        assertEquals(listOf(ComparisonPair(1, 1), ComparisonPair(3, null)),
            alignComparison(listOf(1, 3), listOf(1), emptyMap(), emptyMap(), CompareAlignment.Anchors))
    }

    @Test fun reportsTextAdditionsRemovalsAndPossibleMoves() {
        val delta = textDifference("same removed end", "same added end")
        assertEquals(listOf("removed"), delta.removed)
        assertEquals(listOf("added"), delta.added)
        assertEquals(listOf("move these words"), textDifference("start move these words a b c d e f end",
            "start a b c d e f move these words end").moved)
        assertEquals("No selectable text", textDifference("", "   ").status)
        assertEquals("Same selectable text", textDifference("soft\u00ADword\nwhen", "softword  when").status)
    }

    @Test fun visualComparisonUsesCommonScaleAndMarksGeometryChanges() {
        fun page(w: Int, h: Int, black: Boolean = false): ComparisonRaster {
            val rgb = ByteArray(w * h * 3) { -1 }
            if (black) for (i in 0 until 3) rgb[i] = 0
            return ComparisonRaster(ScanRaster(w, h, rgb), w.toDouble(), h.toDouble())
        }
        assertFalse(compareVisual(page(50, 60), page(50, 60), true).changed)
        val overlay = compareVisual(page(50, 60), page(50, 60, true), true)
        assertTrue(overlay.changed)
        assertContentEquals(byteArrayOf(224.toByte(), 68, 133.toByte()), overlay.image?.rgb?.take(3)?.toByteArray())
        val geometry = compareVisual(page(50, 60), page(48, 60), false)
        assertTrue(geometry.geometryChanged)
        assertEquals("Page size changed", geometry.rating)
    }

    @Test fun sanitizesAttachmentPathsAndUntrustedLinksAndCsvCells() {
        val used = mutableSetOf<String>()
        assertEquals("receipt.csv", safeAttachmentName("../../files/receipt.csv", 1, used))
        assertEquals("Receipt-2.csv", safeAttachmentName("C:\\folder\\Receipt.csv", 2, used))
        assertEquals("_CON.txt", safeAttachmentName("CON.txt", 3, used))
        assertEquals("attachment-4.bin", safeAttachmentName("../", 4, used))
        assertEquals("Blocked or malformed address", safeInspectionLink("javascript:alert(1)"))
        assertEquals("Blocked or malformed address", safeInspectionLink("https://name@example.com/path"))
        assertEquals("https://example.com/page", safeInspectionLink("https://example.com/page"))
        val row = InspectRow("Bookmark", 1, "=1+2", "line 1\nline 2")
        assertContains(reportInspection(listOf(row), ReportType.Csv).decodeToString(), "'=1+2")
        assertContains(reportInspection(listOf(row), ReportType.Json).decodeToString(), "line 1\\u000aline 2")
    }
}
