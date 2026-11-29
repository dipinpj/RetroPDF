package org.example.project.pdf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PdfResultNameTest {
    @Test
    fun splitNamesShareTheTimestampAndGiveTheZipTheSameStem() {
        val names = resultNames("Monthly invoice.PDF", "split", 2)
        assertTrue(names.first().matches(Regex("Monthly invoice-split-[0-9]{8}-[0-9]{6}Z-01\\.pdf")))
        assertEquals(names.first().replace("-01.pdf", "-02.pdf"), names.last())
        assertEquals(names.first().replace("-01.pdf", ".zip"), resultArchiveName(names))
    }

    @Test
    fun aChainedResultKeepsTheActionsAndReplacesTheOldTimestamp() {
        val output = exportName("Invoice-extracted-20261127-093001Z.pdf", "rotated")
        assertTrue(output.matches(Regex("Invoice-extracted-rotated-[0-9]{8}-[0-9]{6}Z\\.pdf")))
        assertTrue(exportName("safe:invoice.pdf", "protected").startsWith("safe-invoice-protected-"))
    }
}
