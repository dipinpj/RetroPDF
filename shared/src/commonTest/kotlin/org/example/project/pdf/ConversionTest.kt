package org.example.project.pdf

import kotlin.test.*

class ConversionTest {
    @Test fun wrapsLongUnicodeTextAndHonorsPageBreak() {
        val doc = convertSource(ConversionFormat.Plain, "text.txt", "Καφές\u000c" + "W".repeat(5000), emptyMap())
        val pages = conversionPages(doc.sections, null, ImagePdfOptions())
        assertTrue(pages.size > 2)
        assertEquals("Καφές", pages.first().marks.single().text)
        assertEquals(5000, pages.drop(1).sumOf { page -> page.marks.sumOf { it.text.length } })
        assertTrue(pages.flatMap { it.marks }.all { it.y >= 32f })
    }

    @Test fun htmlOmitsScriptsAndLocalOrExternalMedia() {
        val doc = convertSource(ConversionFormat.Html, "x.html",
            """<script>malicious()</script><h1>A &amp; B</h1><img src="https://example.test/image">
                <p style="break-before: page">Next</p>""", emptyMap())
        val pages = conversionPages(doc.sections, null, ImagePdfOptions())
        assertEquals(listOf("A & B", "Next"), pages.flatMap { it.marks }.map { it.text })
        assertEquals(2, pages.size)
    }

    @Test fun markdownReadsTablesListsAndCodeWithoutLinkDestinations() {
        val doc = convertSource(ConversionFormat.Markdown, "x.md",
            "- [Item](https://example.test)\n| A | B |\n| --- | --- |\n| One | Two |\n~~~\ncode\n~~~", emptyMap())
        val rows = doc.sections.single().blocks.filterIsInstance<ConversionBlock.Row>()
        assertEquals(listOf("• Item"), rows[0].cells)
        assertEquals(listOf("One", "Two"), rows[2].cells)
        assertEquals(ConversionStyle.Code, rows[3].style)
    }

    @Test fun officeParsersReadParagraphsCachedCellsAndSlides() {
        val word = convertSource(ConversionFormat.Word, "x.docx", null, mapOf(
            "word/document.xml" to "<w:document><w:body><w:p><w:r><w:t>Word</w:t></w:r></w:p></w:body></w:document>",
        ))
        assertEquals("Word", conversionPages(word.sections, null, ImagePdfOptions()).single().marks.single().text)

        val workbook = convertSource(ConversionFormat.Excel, "x.xlsx", null, mapOf(
            "xl/workbook.xml" to """<workbook><sheets><sheet name="Inventory" r:id="s1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="s1" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1"><f>6*7</f><v>42</v></c></row></sheetData>
                <mergeCells><mergeCell ref="A1:B1"/></mergeCells></worksheet>""",
        ))
        val row = sheetRows(assertNotNull(workbook.sections.single().sheet), spreadsheetRange("A1:B1")).single()
        assertEquals(listOf("42"), row.cells)
        assertEquals(listOf(2), row.widths)
        assertFailsWith<ConversionProblem> {
            sheetRows(assertNotNull(workbook.sections.single().sheet), spreadsheetRange("A1:XFD20"))
        }

        val slides = convertSource(ConversionFormat.PowerPoint, "x.pptx", null, mapOf(
            "ppt/presentation.xml" to """<p:presentation><p:sldIdLst><p:sldId r:id="s1"/></p:sldIdLst></p:presentation>""",
            "ppt/_rels/presentation.xml.rels" to """<Relationships><Relationship Id="s1" Target="slides/slide1.xml"/></Relationships>""",
            "ppt/slides/slide1.xml" to """<p:sld><p:spTree><p:sp><p:spPr><a:prstGeom prst="ellipse"/></p:spPr>
                <p:txBody><a:p><a:r><a:t>Slide</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:sld>""",
        ))
        val slide = conversionPages(slides.sections, null, ImagePdfOptions(landscape = true)).single()
        assertEquals(listOf(2, 0), slide.marks.map { it.shape })
        assertEquals("Slide", slide.marks.last().text)
    }

    @Test fun epubFollowsSpineAndRejectsProtectedPackages() {
        val files = mapOf(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OPS/book.opf"/></rootfiles></container>""",
            "OPS/book.opf" to """<package><manifest><item id="a" href="a.xhtml" media-type="application/xhtml+xml"/>
                <item id="b" href="b.xhtml" media-type="application/xhtml+xml"/></manifest>
                <spine><itemref idref="b"/><itemref idref="a"/></spine></package>""",
            "OPS/a.xhtml" to "<p>First file</p>", "OPS/b.xhtml" to "<p>Second file</p>",
        )
        val book = convertSource(ConversionFormat.Book, "x.epub", null, files)
        assertEquals(listOf("Second file", "First file"),
            conversionPages(book.sections, null, ImagePdfOptions()).flatMap { it.marks }.map { it.text })
        assertFailsWith<ConversionProblem> {
            convertSource(ConversionFormat.Book, "x.epub", null, files + ("META-INF/encryption.xml" to "<encryption/>"))
        }
    }
}
