package org.example.project.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidImagePdfTest {
    @Test
    fun jpegExifAndPngTransparencySurviveOrderedFitExport() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val directory = Files.createTempDirectory(cache.toPath(), "img-pdf-test-").toFile()
        try {
            val jpeg = File(directory, "orientation.jpg")
            writeImage(jpeg, 60, 30, Bitmap.CompressFormat.JPEG) { x, _ -> if (x < 30) Color.RED else Color.BLUE }
            ExifInterface(jpeg.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            val png = File(directory, "transparent.png")
            writeImage(png, 40, 40, Bitmap.CompressFormat.PNG) { x, y ->
                if (x in 10..29 && y in 10..29) Color.GREEN else Color.TRANSPARENT
            }
            val originalJpeg = jpeg.readBytes()
            val originalPng = png.readBytes()
            val info = inspectAndroidImage(jpeg)
            assertEquals(30 to 60, info.width to info.height)
            val pdf = File(directory, "images.pdf")
            writeAndroidImagePdf(listOf(png, jpeg), ImagePdfOptions(landscape = true, marginText = "30"), pdf) {}
            PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                assertEquals(2, renderer.pageCount)
                renderer.openPage(0).use { page ->
                    assertEquals(842 to 595, page.width to page.height)
                    val raster = rendered(page)
                    assertEquals(Color.WHITE, raster.getPixel(0, 0))
                    assertEquals(Color.WHITE, raster.getPixel(170, 50))
                    val center = raster.getPixel(421, 297)
                    assertTrue(Color.green(center) > 245 && Color.red(center) < 10 && Color.blue(center) < 10)
                    raster.recycle()
                }
                renderer.openPage(1).use { page ->
                    val raster = rendered(page)
                    assertEquals(Color.WHITE, raster.getPixel(200, 100))
                    val top = raster.getPixel(421, 110)
                    val bottom = raster.getPixel(421, 480)
                    assertTrue(Color.red(top) > 200 && Color.blue(top) < 50)
                    assertTrue(Color.blue(bottom) > 200 && Color.red(bottom) < 50)
                    raster.recycle()
                }
            }
            assertArrayEquals(originalJpeg, jpeg.readBytes())
            assertArrayEquals(originalPng, png.readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun rendered(page: PdfRenderer.Page): Bitmap =
        Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888).also {
            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }

    private fun writeImage(file: File, width: Int, height: Int, format: Bitmap.CompressFormat, color: (Int, Int) -> Int) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until height) for (x in 0 until width) bitmap.setPixel(x, y, color(x, y))
            file.outputStream().use { check(bitmap.compress(format, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }
}
