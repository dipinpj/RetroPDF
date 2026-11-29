package org.example.project.pdf

enum class SecurityAction(val label: String) {
    Redact("Redact areas"), Sanitize("Sanitize hidden data"), Visible("Add visible signature"),
    Sign("Certificate signing"), Verify("Verify digital signatures"),
}

data class SecurityOptions(
    val action: SecurityAction = SecurityAction.Redact,
    val areas: List<StampMark> = emptyList(),
    val metadata: Boolean = true,
    val attachments: Boolean = true,
    val actions: Boolean = true,
    val layers: Boolean = false,
    val image: Boolean = false,
)

internal data class SecurityReport(val lines: List<String>)

internal const val rasterSecurityLimit = 30

internal fun securityIssue(options: SecurityOptions, count: Int): SplitValidation.Issue? {
    val bad = SplitValidation.Issue.InvalidSecurity
    if (count !in 1..2000 || options.areas.size > 100) return bad
    if ((options.action == SecurityAction.Redact || options.action == SecurityAction.Sanitize && options.layers) &&
        count > rasterSecurityLimit) return SplitValidation.Issue.SecurityRasterLimit
    val expected = when (options.action) {
        SecurityAction.Redact -> StampAction.Square
        SecurityAction.Visible -> if (options.image) StampAction.Square else StampAction.Ink
        else -> null
    }
    if (expected != null && (options.areas.isEmpty() || options.areas.any { mark ->
        mark.action != expected || mark.page !in 1..count || mark.points.size !in
            (if (expected == StampAction.Ink) 2..256 else 2..2) ||
            mark.points.any { it.x !in 0f..1f || it.y !in 0f..1f } ||
            (expected == StampAction.Square && (mark.points[0].x == mark.points[1].x || mark.points[0].y == mark.points[1].y))
    })) return bad
    if (options.action == SecurityAction.Sanitize && !(options.metadata || options.attachments || options.actions || options.layers)) return bad
    return null
}

internal fun SecurityOptions.usesRaster() =
    action == SecurityAction.Redact || action == SecurityAction.Sanitize && layers
