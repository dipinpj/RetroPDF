package org.example.project.pdf

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinproject.shared.generated.resources.Res
import kotlinproject.shared.generated.resources.home_mono
import kotlinproject.shared.generated.resources.home_sans
import org.jetbrains.compose.resources.Font

/*
 * Design system for the toolkit.
 *
 * Ink primary actions on calm neutral surfaces, one indigo accent for selection and
 * progress, and one tint per tool category. Light and dark are first-class: every
 * colour below has a counterpart, and theme switches animate.
 */

internal enum class ToolkitAppearance(val label: String) { System("System"), Light("Light"), Dark("Dark") }

/** Ember: the single signal colour, used for the mark, selection, and progress. */
internal val BrandRed = Color(0xFFF2481B)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF111112), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE6DC), onPrimaryContainer = Color(0xFF8A2405),
    inversePrimary = Color(0xFFFF8A63),
    secondary = Color(0xFFF2481B), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFE6DC), onSecondaryContainer = Color(0xFF8A2405),
    tertiary = Color(0xFF1F8A4C), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE2F3E8), onTertiaryContainer = Color(0xFF0E5530),
    background = Color(0xFFF4F3EF), onBackground = Color(0xFF111112),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF111112),
    surfaceVariant = Color(0xFFEEEDE8), onSurfaceVariant = Color(0xFF6E6D69),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFF1B1B1D), inverseOnSurface = Color(0xFFF1F0EB),
    error = Color(0xFFC8241A), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDE8E6), onErrorContainer = Color(0xFF861A12),
    outline = Color(0xFFA3A29C), outlineVariant = Color(0xFFE3E1DA),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFE5E4DF),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFAF9F6),
    surfaceContainer = Color(0xFFF0EFEA), surfaceContainerHigh = Color(0xFFE9E8E2),
    surfaceContainerHighest = Color(0xFFDFDED8),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFF1F0EB), onPrimary = Color(0xFF0A0A0B),
    primaryContainer = Color(0xFF3A170C), onPrimaryContainer = Color(0xFFFFD5C7),
    inversePrimary = Color(0xFFF2481B),
    secondary = Color(0xFFFF6235), onSecondary = Color(0xFF1A0700),
    secondaryContainer = Color(0xFF3A170C), onSecondaryContainer = Color(0xFFFFD5C7),
    tertiary = Color(0xFF4CC985), onTertiary = Color(0xFF032412),
    tertiaryContainer = Color(0xFF123522), onTertiaryContainer = Color(0xFFBDEFD3),
    background = Color(0xFF0B0B0D), onBackground = Color(0xFFF4F3EF),
    surface = Color(0xFF141417), onSurface = Color(0xFFF4F3EF),
    surfaceVariant = Color(0xFF232325), onSurfaceVariant = Color(0xFF8E8D88),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFFF1F0EB), inverseOnSurface = Color(0xFF151516),
    error = Color(0xFFFF7B70), onError = Color(0xFF450A05),
    errorContainer = Color(0xFF3C1512), onErrorContainer = Color(0xFFFFDAD5),
    outline = Color(0xFF5E5D59), outlineVariant = Color(0xFF27272A),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2C2C2F), surfaceDim = Color(0xFF0A0A0B),
    surfaceContainerLowest = Color(0xFF060607), surfaceContainerLow = Color(0xFF111112),
    surfaceContainer = Color(0xFF1B1B1D), surfaceContainerHigh = Color(0xFF232325),
    surfaceContainerHighest = Color(0xFF2C2C2F),
)

/** Soft background and strong foreground for one tool category. */
@Immutable
internal data class CategoryTint(val container: Color, val content: Color, val start: Color = content, val end: Color = content)

internal enum class ToolCategory(val label: String) {
    Organize("Organize"),
    Edit("Edit & annotate"),
    Convert("Convert"),
    Protect("Protect & sign"),
    Optimize("Optimize & review"),
}

private fun tintFor(category: ToolCategory, dark: Boolean): CategoryTint = when (category) {
    ToolCategory.Organize -> if (dark) CategoryTint(Color(0xFF1B2646), Color(0xFF9FB9FF), Color(0xFF6F9BFF), Color(0xFF3557E6))
        else CategoryTint(Color(0xFFE7EEFF), Color(0xFF2556D4), Color(0xFF5B8CFF), Color(0xFF2F50DC))
    ToolCategory.Edit -> if (dark) CategoryTint(Color(0xFF2A2145), Color(0xFFC9B4FF), Color(0xFFB08BFF), Color(0xFF7144E8))
        else CategoryTint(Color(0xFFF0EAFF), Color(0xFF6B3FD3), Color(0xFFA57CFF), Color(0xFF6A3BDE))
    ToolCategory.Convert -> if (dark) CategoryTint(Color(0xFF15332A), Color(0xFF7DDBAA), Color(0xFF3BE0A6), Color(0xFF0FA571))
        else CategoryTint(Color(0xFFE3F5EB), Color(0xFF14784A), Color(0xFF2ED39A), Color(0xFF0C9765))
    ToolCategory.Protect -> if (dark) CategoryTint(Color(0xFF3D1A23), Color(0xFFFF9EB1), Color(0xFFFF8AA2), Color(0xFFE83F66))
        else CategoryTint(Color(0xFFFFE9ED), Color(0xFFC0264C), Color(0xFFFF7A96), Color(0xFFDC3159))
    ToolCategory.Optimize -> if (dark) CategoryTint(Color(0xFF3A2A12), Color(0xFFFFC978), Color(0xFFFFC866), Color(0xFFF5842A))
        else CategoryTint(Color(0xFFFFF1DC), Color(0xFF9C5600), Color(0xFFFFBE52), Color(0xFFEF7B1C))
}

internal val LocalDarkTheme = compositionLocalOf { false }

@Composable
internal fun categoryTint(category: ToolCategory): CategoryTint {
    val dark = LocalDarkTheme.current
    return remember(category, dark) { tintFor(category, dark) }
}

/** Motion tokens. Springs everywhere so interrupted gestures stay smooth. */
internal object Motion {
    /** Buttons and tiles: quick, with a hint of bounce on release. */
    fun <T> press(): SpringSpec<T> = spring(dampingRatio = 0.6f, stiffness = 900f)

    /** Content entering or a card settling into place. */
    fun <T> emphasized(): SpringSpec<T> = spring(dampingRatio = 0.82f, stiffness = 420f)

    /** Layout and position changes without overshoot. */
    fun <T> smooth(): SpringSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 520f)

    /** Celebratory moments, such as a result being ready. */
    fun <T> bouncy(): SpringSpec<T> = spring(dampingRatio = 0.5f, stiffness = 380f)
}

@Composable
private fun sansFamily(): FontFamily = FontFamily(
    Font(Res.font.home_sans, FontWeight.Normal),
    Font(Res.font.home_sans, FontWeight.Medium),
    Font(Res.font.home_sans, FontWeight.SemiBold),
    Font(Res.font.home_sans, FontWeight.Bold),
)

/** Monospace is reserved for page numbers, sizes, and counts. */
@Composable
internal fun homeMono(): FontFamily = FontFamily(Font(Res.font.home_mono))

@Composable
private fun toolkitTypography(): Typography {
    val sans = sansFamily()
    fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, tracking: Float = 0f) = TextStyle(
        fontFamily = sans, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp,
    )
    return Typography(
        displayLarge = style(48, 54, FontWeight.SemiBold, -1.2f),
        displayMedium = style(40, 46, FontWeight.SemiBold, -1f),
        displaySmall = style(34, 40, FontWeight.SemiBold, -0.8f),
        headlineLarge = style(30, 36, FontWeight.SemiBold, -0.6f),
        headlineMedium = style(26, 32, FontWeight.SemiBold, -0.5f),
        headlineSmall = style(22, 28, FontWeight.SemiBold, -0.3f),
        titleLarge = style(19, 25, FontWeight.SemiBold, -0.2f),
        titleMedium = style(16, 22, FontWeight.SemiBold, -0.1f),
        titleSmall = style(14, 20, FontWeight.SemiBold),
        bodyLarge = style(16, 24),
        bodyMedium = style(14, 21),
        bodySmall = style(12, 17),
        labelLarge = style(14, 20, FontWeight.SemiBold),
        labelMedium = style(12, 16, FontWeight.Medium),
        labelSmall = style(11, 14, FontWeight.Medium, 0.2f),
    )
}

private val toolkitShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Every colour animates, so switching Light and Dark cross-fades instead of flashing. */
@Composable
private fun animatedScheme(target: ColorScheme, instant: Boolean): ColorScheme {
    val spec = if (instant) tween<Color>(0) else tween(380)
    @Composable fun a(color: Color) = animateColorAsState(color, spec, label = "theme").value
    return target.copy(
        primary = a(target.primary), onPrimary = a(target.onPrimary),
        primaryContainer = a(target.primaryContainer), onPrimaryContainer = a(target.onPrimaryContainer),
        secondary = a(target.secondary), onSecondary = a(target.onSecondary),
        secondaryContainer = a(target.secondaryContainer), onSecondaryContainer = a(target.onSecondaryContainer),
        tertiary = a(target.tertiary), onTertiary = a(target.onTertiary),
        tertiaryContainer = a(target.tertiaryContainer), onTertiaryContainer = a(target.onTertiaryContainer),
        background = a(target.background), onBackground = a(target.onBackground),
        surface = a(target.surface), onSurface = a(target.onSurface),
        surfaceVariant = a(target.surfaceVariant), onSurfaceVariant = a(target.onSurfaceVariant),
        inverseSurface = a(target.inverseSurface), inverseOnSurface = a(target.inverseOnSurface),
        error = a(target.error), onError = a(target.onError),
        errorContainer = a(target.errorContainer), onErrorContainer = a(target.onErrorContainer),
        outline = a(target.outline), outlineVariant = a(target.outlineVariant),
        surfaceContainerLowest = a(target.surfaceContainerLowest), surfaceContainerLow = a(target.surfaceContainerLow),
        surfaceContainer = a(target.surfaceContainer), surfaceContainerHigh = a(target.surfaceContainerHigh),
        surfaceContainerHighest = a(target.surfaceContainerHighest),
    )
}

@Composable
internal fun ToolkitTheme(dark: Boolean, reducedMotion: Boolean, content: @Composable () -> Unit) {
    val scheme = animatedScheme(if (dark) DarkScheme else LightScheme, reducedMotion)
    MaterialTheme(colorScheme = scheme, typography = toolkitTypography(), shapes = toolkitShapes) {
        CompositionLocalProvider(LocalDarkTheme provides dark, content = content)
    }
}
