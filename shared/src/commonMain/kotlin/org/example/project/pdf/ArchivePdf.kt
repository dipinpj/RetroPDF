package org.example.project.pdf

import kotlin.io.encoding.Base64
import kotlin.math.roundToInt

internal const val ARCHIVE_EDGE = 1600
internal const val ARCHIVE_PAGES = 12

// Compact ICC Profiles, sRGB-v2-micro, CC0. See Plan 27.
private const val srgb = "AAAByGxjbXMCEAAAbW50clJHQiBYWVogB+IAAwAUAAkADgAdYWNzcE1TRlQAAAAAc2F3c2N0cmwAAAAAAAAAAAAAAAAAAPbWAAEAAAAA0y1oYW5knZEAPUCAsD1AdCyBnqUijgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAJZGVzYwAAAPAAAABfY3BydAAAAQwAAAAMd3RwdAAAARgAAAAUclhZWgAAASwAAAAUZ1hZWgAAAUAAAAAUYlhZWgAAAVQAAAAUclRSQwAAAWgAAABgZ1RSQwAAAWgAAABgYlRSQwAAAWgAAABgZGVzYwAAAAAAAAAFdVJHQgAAAAAAAAAAAAAAAHRleHQAAAAAQ0MwAFhZWiAAAAAAAADzVAABAAAAARbJWFlaIAAAAAAAAG+gAAA48gAAA49YWVogAAAAAAAAYpYAALeJAAAY2lhZWiAAAAAAAAAkoAAAD4UAALbEY3VydgAAAAAAAAAqAAAAfAD4AZwCdQODBMkGTggSChgMYg70Ec8U9hhqHC4gQySsKWoufjPrObM/1kZXTTZUdlwXZB1shnVWfo2ILJI2nKunjLLbvpnKx9dl5Hfx+f//"

internal data class ArchivePage(val image: ByteArray, val pixelWidth: Int, val pixelHeight: Int,
    val width: Double, val height: Double)

internal fun buildArchivePdf(pages: List<ArchivePage>): ByteArray {
    if (pages.size !in 1..ARCHIVE_PAGES || pages.sumOf { it.image.size.toLong() } > 32 * 1024 * 1024)
        throw InspectionProblem("Choose up to $ARCHIVE_PAGES pages within the 32 MiB archive limit.")
    val chunks = mutableListOf<ByteArray>()
    val offsets = mutableListOf(0)
    var offset = 0
    fun bytes(value: ByteArray) { chunks += value; offset += value.size }
    fun text(value: String) = bytes(value.encodeToByteArray())
    fun begin() {
        offsets += offset
        text("${offsets.lastIndex} 0 obj\n")
    }
    fun obj(value: String) { begin(); text("$value\nendobj\n") }
    fun stream(dictionary: String, value: ByteArray) {
        begin()
        text("<< $dictionary /Length ${value.size} >>\nstream\n")
        bytes(value)
        text("\nendstream\nendobj\n")
    }
    fun pt(value: Double): String {
        if (!value.isFinite() || value !in 1.0..14400.0) throw InspectionProblem("A page has unsupported archive dimensions.")
        val points = (value * 100).roundToInt()
        return "${points / 100}.${(points % 100).toString().padStart(2, '0')}"
    }
    text("%PDF-1.7\n")
    bytes(byteArrayOf(37, -30, -29, -49, -45, 10))
    obj("<< /Type /Catalog /Pages 2 0 R /Metadata 3 0 R /OutputIntents [4 0 R] >>")
    val kids = pages.indices.joinToString(" ") { "${6 + it * 3} 0 R" }
    obj("<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>")
    val xml = """<?xpacket begin="﻿" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:pdfaid="http://www.aiim.org/pdfa/ns/id/"><pdfaid:part>2</pdfaid:part><pdfaid:conformance>B</pdfaid:conformance></rdf:Description></rdf:RDF></x:xmpmeta>
<?xpacket end="w"?>"""
    stream("/Type /Metadata /Subtype /XML", xml.encodeToByteArray())
    obj("<< /Type /OutputIntent /S /GTS_PDFA1 /OutputConditionIdentifier (sRGB) /Info (sRGB) /DestOutputProfile 5 0 R >>")
    stream("/N 3", Base64.decode(srgb))
    for ((index, page) in pages.withIndex()) {
        if (page.pixelWidth !in 1..ARCHIVE_EDGE || page.pixelHeight !in 1..ARCHIVE_EDGE ||
            page.image.size < 4 || page.image[0] != 0xff.toByte() || page.image[1] != 0xd8.toByte())
            throw InspectionProblem("An archive page could not be rendered as JPEG.")
        val w = pt(page.width)
        val h = pt(page.height)
        val ref = 6 + index * 3
        obj("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Resources << /XObject << /PageImage ${ref + 1} 0 R >> >> /Contents ${ref + 2} 0 R >>")
        stream("/Type /XObject /Subtype /Image /Width ${page.pixelWidth} /Height ${page.pixelHeight} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode", page.image)
        stream("", "q $w 0 0 $h 0 0 cm /PageImage Do Q\n".encodeToByteArray())
    }
    val xref = offset
    text("xref\n0 ${offsets.size}\n0000000000 65535 f \n")
    for (position in offsets.drop(1)) text("${position.toString().padStart(10, '0')} 00000 n \n")
    val fingerprint = pages.fold(0x27B70A85u) { hash, page ->
        page.image.fold(hash) { value, b -> (value xor b.toUByte().toUInt()) * 16777619u }
    }.toString(16).padStart(8, '0').repeat(4)
    text("trailer\n<< /Size ${offsets.size} /Root 1 0 R /ID [<$fingerprint> <$fingerprint>] >>\nstartxref\n$xref\n%%EOF\n")
    val result = ByteArray(offset)
    var written = 0
    for (chunk in chunks) { chunk.copyInto(result, written); written += chunk.size }
    return result
}
