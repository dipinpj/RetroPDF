package org.example.project.pdf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PageOrganizerTest {
    @Test
    fun duplicatesHaveIndependentIdsAndCannotDeleteAllPages() {
        val selected = OrganizerState.from(3).toggle(2)
        val duplicated = selected.duplicate()
        assertEquals(listOf(1, 2, 2, 3), duplicated.pages.map { it.page })
        assertEquals(4, duplicated.pages.map { it.id }.distinct().size)
        assertEquals(listOf(2, 1, 2, 3), duplicated.move(2, 0).pages.map { it.page })
        assertEquals(listOf(1, 2, 3), duplicated.delete().pages.map { it.page })
        assertEquals(3, selected.copy(selected = setOf(1, 2, 3)).delete().pages.size)
    }

    @Test
    fun insertReplaceReverseAndInterleaveBehaveDeterministically() {
        val original = OrganizerState.from(4).toggle(2).toggle(4)
        assertEquals(listOf(1, 4, 3, 2), original.reverse().pages.map { it.page })
        assertEquals(listOf(0, 2, 0, 0, 0), original.insert(listOf(2 to 0), false).pages.map { it.source })
        assertEquals(listOf(1, 3, 3, 2), original.replace(listOf(3, 2)).pages.map { it.page })
        val alternating = original.interleave(listOf(2, 1))
        assertEquals(listOf(0, 1, 0, 1, 0, 0), alternating.pages.map { it.source })
        assertTrue(validPageSequence(alternating.pages, 4, 2))
        assertFalse(validPageSequence(alternating.pages, 4, 1))
        assertFalse(validPageSequence(emptyList(), 4, 2))
    }
}
