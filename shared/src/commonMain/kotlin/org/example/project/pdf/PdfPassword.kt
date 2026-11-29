package org.example.project.pdf

internal const val PDF_PASSWORD_MAX_BYTES = 127

internal fun newPasswordIssue(password: String): SplitValidation.Issue? = when {
    password.isBlank() -> SplitValidation.Issue.PasswordRequired
    password.length > PDF_PASSWORD_MAX_BYTES -> SplitValidation.Issue.PasswordLength
    // Keep literals consistent across PDFBox's SASLprep and qpdf's password handling.
    password.any { it !in ' '..'~' } -> SplitValidation.Issue.PasswordCharacters
    else -> null
}

internal fun passwordConfirmationIssue(password: String, confirmation: String): SplitValidation.Issue? =
    newPasswordIssue(password) ?: if (password != confirmation) SplitValidation.Issue.PasswordMismatch else null
