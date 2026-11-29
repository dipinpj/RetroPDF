package org.example.project.pdf

import kotlin.test.*

class PageLayoutTest {
    private val portrait = LayoutPage(LayoutRect(10.0, 20.0, 400.0, 600.0), 0)
    private val rotated = portrait.copy(rotation = 90)
    private val pages = listOf(portrait, rotated)

    @Test
    fun visibleCropMapsBackToOffsetRotatedUserSpace() {
        val options = LayoutOptions(edges = listOf("10", "20", "30", "5"))
        val output = layoutSheets(pages, listOf(1), options, emptyMap())
        assertEquals(LayoutRect(90.0, 80.0, 300.0, 360.0), output.last().placements.single().clip)
        assertTrue(output.last().placements.single().matrix.isEmpty())
        assertEquals(6, output.first().placements.single().matrix.size)
    }

    @Test
    fun trimPadsDetectedBoundsAndKeepsBlankPages() {
        val output = layoutSheets(pages, listOf(0, 1), LayoutOptions(LayoutAction.Trim, amount = "10"),
            mapOf(0 to LayoutRect(.25, .25, .5, .5)))
        assertEquals(LayoutRect(100.0, 160.0, 220.0, 320.0), output[0].placements.single().clip)
        assertEquals(rotated.box, output[1].placements.single().clip)
    }

    @Test
    fun resizeAndConsistentUsePhysicalPaperAndReference() {
        val resize = layoutSheets(pages, listOf(0), LayoutOptions(LayoutAction.Resize, paper = 3), emptyMap())
        assertEquals(792.0, resize[0].width)
        assertEquals(612.0, resize[0].height)
        assertEquals(600.0, resize[1].width)
        val match = layoutSheets(pages, listOf(0, 1), LayoutOptions(LayoutAction.Consistent, amount = "2"), emptyMap())
        assertTrue(match.all { it.width == 600.0 && it.height == 400.0 })
    }

    @Test
    fun marginsAndScaleUseVisualOrientationAndAnchor() {
        val added = layoutSheets(pages, listOf(1), LayoutOptions(LayoutAction.Margins, edges = listOf("5", "7", "11", "13")), emptyMap())
        assertEquals(616.0, added[1].width)
        assertEquals(420.0, added[1].height)
        assertEquals(listOf(0.0, -1.0, 1.0, 0.0, -15.0, 423.0), added[1].placements.single().matrix)
        val scale = layoutSheets(pages, listOf(0), LayoutOptions(LayoutAction.Scale, amount = "50", anchor = 1), emptyMap())
        assertEquals(listOf(.5, 0.0, 0.0, .5, -5.0, 290.0), scale[0].placements.single().matrix)
    }

    @Test
    fun gridAndSpreadKeepOrderWithPartialSheets() {
        val all = listOf(portrait, portrait, rotated, portrait, rotated)
        val grid = layoutSheets(all, all.indices.toList(), LayoutOptions(LayoutAction.Grid, amount = "12", alternate = true, reverse = true), emptyMap())
        assertEquals(listOf(4, 1), grid.map { it.placements.size })
        assertTrue(grid[0].placements[0].clip.y > grid[0].placements[1].clip.y)
        val split = layoutSheets(pages, listOf(1), LayoutOptions(LayoutAction.Spread, amount = "25", reverse = true), emptyMap())
        assertEquals(listOf(400.0, 450.0, 150.0), split.map(LayoutSheet::width))
        assertEquals(-170.0, split[1].placements.single().matrix[4])
    }

    @Test
    fun bookletPadsAndImposesMultipleSheets() {
        for (count in listOf(4, 8, 12)) {
            val sides = layoutBooklet(count, reverse = false)
            assertEquals(count / 2, sides.size)
            assertEquals(listOf(count - 1, 0), sides.first())
            assertEquals(listOf(1, count - 2), sides[1])
            assertEquals((0 until count).toList(), sides.flatten().filterNotNull().sorted())
        }
        assertEquals(listOf(0, null), layoutBooklet(5, true).first())
        val layouts = layoutSheets(pages, listOf(0, 1), LayoutOptions(LayoutAction.Booklet, alternate = true), emptyMap())
        assertEquals(listOf(1, 1), layouts.map { it.placements.size })
        assertTrue(layouts[1].placements.single().matrix[1] > 0)
    }

    @Test
    fun rejectsInvalidDimensionsRangesAndOutputCounts() {
        val validate = ValidateSplitSelection(30)
        fun invalid(options: LayoutOptions, count: Int = 4) =
            assertIs<SplitValidation.Invalid>(validate(count, SplitSelection.Layout(options)))
        invalid(LayoutOptions(edges = listOf("65", "0", "40", "0")))
        invalid(LayoutOptions(LayoutAction.Scale, amount = "NaN"))
        invalid(LayoutOptions(LayoutAction.Consistent, amount = "5"))
        invalid(LayoutOptions(LayoutAction.Spread, amount = "50"), 1100)
        invalid(LayoutOptions(expression = "1–3, 3"))
        assertIs<SplitValidation.Valid>(validate(1999, SplitSelection.Layout(
            LayoutOptions(LayoutAction.Spread, expression = "1", amount = "50"))))
    }
}
