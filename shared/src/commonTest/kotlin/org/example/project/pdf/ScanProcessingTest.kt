package org.example.project.pdf

import kotlin.math.abs
import kotlin.math.tan
import kotlin.test.*

class ScanProcessingTest {
    @Test fun detectsBrightPageAndRejectsLowContrast() {
        val corners = detectScanQuad(raster(180, 140) { x, y ->
            if (x in 25..150 && y in 17..120) 245 else 62
        }) ?: fail("Expected page corners")
        assertTrue(corners.valid)
        assertTrue(abs(corners.corners[0].x - .14) < .03)
        assertTrue(abs(corners.corners[0].y - .12) < .03)
        assertNull(detectScanQuad(raster(90, 120) { x, _ -> if (x > 30) 210 else 196 }))
    }

    @Test fun straightensTiltAndIgnoresBlankInput() {
        val image = raster(250, 240) { x, y ->
            val relative = y - (x * tan(6 * kotlin.math.PI / 180)).toInt()
            if (x in 25..220 && (relative in 38..42 || relative in 89..94 || relative in 155..159)) 20 else 250
        }
        val tilt = detectScanSkew(image) ?: fail("Expected a measured tilt")
        assertTrue(abs(tilt + 6) <= 1, "Got $tilt")
        assertNull(detectScanSkew(raster(240, 220) { _, _ -> 240 }))
    }

    @Test fun warpsCropAndKeepsColoredMarks() {
        val image = raster(100, 80) { x, y -> if (x in 20..79 && y in 16..63) 180 else 25 }
        val cropped = adjustScan(image, ScanAdjustments(ScanQuad(listOf(
            ScanPoint(.20, .20), ScanPoint(.8, .20), ScanPoint(.8, .80), ScanPoint(.20, .80),
        )), turns = 1, strength = 100))
        assertEquals(48 to 60, cropped.width to cropped.height)
        assertTrue(cropped.light(20, 20) > 225)
        val marker = ScanRaster(1, 1, byteArrayOf(210.toByte(), 35, 55))
        val enhanced = adjustScan(marker, ScanAdjustments(strength = 100))
        assertTrue((enhanced.rgb[0].toInt() and 255) > 185)
        assertTrue((enhanced.rgb[1].toInt() and 255) < 65)

        val crossed = ScanQuad(listOf(ScanPoint(0.0, 0.0), ScanPoint(1.0, 1.0), ScanPoint(1.0, 0.0), ScanPoint(0.0, 1.0)))
        assertFailsWith<ScanProblem> { adjustScan(image, ScanAdjustments(quad = crossed)) }
    }

    @Test fun placesWordInsideRotatedCropBox() {
        val word = ScanWord("Receipt", .2, .25, .4, .35)
        val placement = scanPlacement(word, 15.0, 20.0, 300.0, 500.0, 90)
        assertEquals(90, placement.angle)
        assertEquals(114.6, placement.x, .01)
        assertEquals(120.0, placement.y, .01)
        assertEquals(100.0, placement.width, .01)
        assertEquals(30.0, placement.height, .01)
        assertEquals(listOf(word), validScanWords(listOf(word, word.copy(right = .1), word.copy(bottom = 3.0))))
    }

    private fun raster(w: Int, h: Int, value: (Int, Int) -> Int) =
        ScanRaster(w, h, ByteArray(w * h * 3) { value(it / 3 % w, it / 3 / w).toByte() })
}
