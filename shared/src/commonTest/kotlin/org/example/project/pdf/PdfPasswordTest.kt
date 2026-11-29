package org.example.project.pdf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PdfPasswordTest {
    @Test
    fun validatesPrintablePassphrasesWithoutChangingSpacesOrPunctuation() {
        assertNull(newPasswordIssue("  --Long passphrase #42 "))
        assertNull(newPasswordIssue("a".repeat(127)))
        assertEquals(SplitValidation.Issue.PasswordLength, newPasswordIssue("a".repeat(128)))
        assertEquals(SplitValidation.Issue.PasswordRequired, newPasswordIssue("  "))
        assertEquals(SplitValidation.Issue.PasswordCharacters, newPasswordIssue("nonbreak\u00a0space"))
        assertEquals(SplitValidation.Issue.PasswordMismatch, passwordConfirmationIssue("a passphrase", "a passphrase "))
    }
}
