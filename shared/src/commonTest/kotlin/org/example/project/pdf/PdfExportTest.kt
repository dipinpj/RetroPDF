package org.example.project.pdf

import kotlin.test.*

class PdfExportTest {
    @Test fun selectionPreservesOrderAndRejectsInvalidOrOversizedSelections() {
        assertEquals(listOf(4, 1, 2), exportSelection("4,1-2", 10, false))
        assertFailsWith<PdfExportProblem> { exportSelection("1,1-2", 4, false) }
        assertFailsWith<PdfExportProblem> { exportSelection("", 31, false) }
        assertFailsWith<PdfExportProblem> { exportSelection("1-2", 2, true) }
        assertFailsWith<PdfExportProblem> { exportPixels(2000.0, 2000.0, 288) }
        assertFailsWith<PdfExportProblem> { exportRegion("20,40,10,55") }
    }

    @Test fun tableInfersSeparatedColumnsAndEscapesSpreadsheetFormulas() {
        val page = ExportPage(1, 300.0, 300.0, runs = listOf(
            ExportTextRun("N", 10.0, 30.0, 7.0, 10.0),
            ExportTextRun("ame", 17.0, 30.0, 20.0, 10.0),
            ExportTextRun("Cost", 110.0, 30.0, 15.0, 10.0),
            ExportTextRun("Book", 10.0, 48.0, 22.0, 10.0),
            ExportTextRun(" \uFEFF=1+2", 110.0, 48.0, 32.0, 10.0),
        ))
        val rows = inferExportTable(page, exportRegion("0,0,99,99"))
        assertEquals(listOf("Name", "Cost"), rows[0])
        assertEquals(listOf("Book", "=1+2"), rows[1].map { it.trimStart('\uFEFF') })
        assertEquals("\"a\",\"b\"\"c\"\"\",\"'  =1+2\",\"one\ntwo\"\r\n",
            exportCsv(listOf(listOf("a", "b\"c\"", "  =1+2", "one\ntwo"))))
        val workbook = buildPdfExport(ExportOptions(format = PdfExportFormat.Excel), emptyList(), rows)
        val sheet = workbook.first { it.path.endsWith("sheet1.xml") }.bytes.decodeToString()
        assertContains(sheet, "t=\"inlineStr\"")
        assertFalse(sheet.contains("<f>"))
    }

    @Test fun documentExportsEscapeUntrustedHtmlAndAvoidImageDistortion() {
        val image = byteArrayOf(1, 2, 3)
        val page = ExportPage(4, 300.0, 600.0, "TITLE\n<script>alert('x')</script>", image = image)
        fun parts(format: PdfExportFormat, visual: Boolean) =
            buildPdfExport(ExportOptions(format, visual = visual), listOf(if (visual) page else page.copy(image = null)), emptyList())
                .associate { it.path to it.bytes }
        val html = parts(PdfExportFormat.Html, false).values.single().decodeToString()
        assertContains(html, "<h3>TITLE</h3>")
        assertContains(html, "&lt;script&gt;")
        assertFalse(html.contains("<script>"))
        val word = parts(PdfExportFormat.Word, true)
        assertContentEquals(image, word["word/media/page1.png"])
        assertContains(word.getValue("word/document.xml").decodeToString(), "cx=\"4000000\" cy=\"8000000\"")
        val slides = parts(PdfExportFormat.Slides, true)
        assertContains(slides.getValue("ppt/slides/slide1.xml").decodeToString(), "cx=\"3429000\" cy=\"6858000\"")
        assertTrue(slides.containsKey("ppt/slideLayouts/slideLayout1.xml"))
        val editable = parts(PdfExportFormat.Slides, false)
        assertContains(editable.getValue("ppt/slides/slide1.xml").decodeToString(), "<a:t>TITLE</a:t>")
        assertTrue(editable.keys.none { "/media/" in it })
    }

    @Test fun tiffStoresRgbDataAndResolutionWithOrderedDirectoryTags() {
        val samples = byteArrayOf(127, 0, 3, 0, 65, 4)
        val image = encodeExportTiff(2, 1, 144) { _, out, offset -> samples.copyInto(out, offset) }
        fun short(at: Int) = (image[at].toInt() and 255) + (image[at + 1].toInt() and 255) * 256
        fun int(at: Int) = short(at) + short(at + 2) * 65536
        assertEquals(42, short(2))
        val entries = (0 until short(8)).map { 10 + it * 12 }.associateWith { int(it + 8) }
        val tags = entries.mapKeys { short(it.key) }
        assertEquals(tags.keys.sorted(), tags.keys.toList())
        assertEquals(144, int(tags.getValue(282)))
        assertContentEquals(samples, image.copyOfRange(tags.getValue(273), image.size))
    }
}
