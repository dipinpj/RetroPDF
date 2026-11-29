package org.example.project.pdf

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MergeValidationTest {
    private val first = MergeInput("first", "example.pdf", 2, 100)

    @Test
    fun identicalDocumentsCanBeAddedAsDistinctEntries() {
        assertNull(validateMerge(listOf(first, first.copy(id = "duplicate"))))
    }

    @Test
    fun rejectsTooFewFilesAndAggregateLimits() {
        assertNotNull(validateMerge(listOf(first)))
        assertNotNull(validateMerge(listOf(first, first.copy(pages = MERGE_MAX_PAGES))))
        assertNotNull(validateMerge(listOf(first, first.copy(bytes = MERGE_MAX_BYTES))))
        assertNotNull(validateMerge(List(MERGE_MAX_FILES + 1) { first }))
    }
}
