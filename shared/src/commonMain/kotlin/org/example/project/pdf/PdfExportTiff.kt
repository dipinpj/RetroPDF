package org.example.project.pdf

internal fun encodeExportTiff(
    width: Int, height: Int, dpi: Int, fillRow: (row: Int, destination: ByteArray, offset: Int) -> Unit,
): ByteArray {
    // Classic, little-endian TIFF with one uncompressed, chunky RGB strip.
    val length = width.toLong() * height * 3
    if (width < 1 || height < 1 || length > 32L * 1024 * 1024 - 192)
        throw PdfExportProblem("This TIFF exceeds 32 MiB. Choose a lower DPI.")
    val count = 14
    val bits = 8 + 2 + 12 * count + 4
    val resolution = bits + 6
    val pixels = resolution + 8
    val result = ByteArray(pixels + length.toInt())
    var offset = 0
    fun short(value: Int) {
        result[offset++] = value.toByte()
        result[offset++] = (value ushr 8).toByte()
    }
    fun long(value: Int) { short(value); short(value ushr 16) }
    fun entry(tag: Int, type: Int, quantity: Int, value: Int) {
        short(tag); short(type); long(quantity); long(value)
    }
    short(0x4949); short(42); long(8)
    short(count)
    entry(256, 4, 1, width)
    entry(257, 4, 1, height)
    entry(258, 3, 3, bits)
    entry(259, 3, 1, 1)
    entry(262, 3, 1, 2)
    entry(273, 4, 1, pixels)
    entry(277, 3, 1, 3)
    entry(278, 4, 1, height)
    entry(279, 4, 1, length.toInt())
    entry(282, 5, 1, resolution)
    entry(283, 5, 1, resolution)
    entry(284, 3, 1, 1)
    entry(296, 3, 1, 2)
    entry(305, 2, 4, 0x00464450)
    long(0)
    short(8); short(8); short(8)
    long(dpi); long(1)
    for (row in 0 until height) fillRow(row, result, pixels + row * width * 3)
    return result
}
