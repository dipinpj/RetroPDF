package org.example.project.pdf

import kotlin.test.*

class PdfContentEditorTest {
    @Test
    fun linkValidationBlocksExecutableAndCredentialUrls() {
        for (value in listOf("javascript:alert(1)", "file:///tmp/test", "https://user@example.com", "https://-bad", "#0",
            "#3", "#+1", "https://a:99999/path", "https://a\\b")) assertFalse(contentDestination(value, 2), value)
        for (value in listOf("https://docs.example.com:443/a", "http://localhost", "#2", "@Section 1"))
            assertTrue(contentDestination(value, 2), value)
    }

    @Test
    fun xmpRoundTripsUnicodeAndRejectsUnknownPackets() {
        val values = listOf("Café & notes", "മലയാളം", "A < B", "")
        val xmp = assertNotNull(contentXmp(null, values))
        assertContains(xmp, "Café &amp; notes")
        assertContains(xmp, "A &lt; B")
        assertEquals(xmp, contentXmp(xmp, values))
        assertNull(contentXmp(xmp.replace("</rdf:Description>", "<pdf:Producer>other</pdf:Producer></rdf:Description>"), values))
    }

    @Test
    fun isolatedTokenGrammarRejectsCompositeAndEscapedText() {
        assertNotNull(simpleContentBlock("q BT /F1 14 Tf 15 60 Td (Hello) Tj ET Q"))
        assertNull(simpleContentBlock("q BT /F1 14 Tf 15 60 Td (Hello) Tj ET Q /Im1 Do"))
        assertNull(simpleContentBlock("q BT /F1 14 Tf 15 60 Td (Hi\\051) Tj ET Q"))
        assertNotNull(simpleContentBlock("q 100 0 0 200 10 20 cm /Im1 Do Q"))
    }
}
