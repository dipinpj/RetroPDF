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

/** Brand red used only for the logo mark. */
internal val BrandRed = Color(0xFFEF4A36)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF16171B), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE9E9FF), onPrimaryContainer = Color(0xFF2E2FA6),
    inversePrimary = Color(0xFFB9BAFF),
    secondary = Color(0xFF4F50E0), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE9E9FF), onSecondaryContainer = Color(0xFF2E2FA6),
    tertiary = Color(0xFF17804D), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE2F5EA), onTertiaryContainer = Color(0xFF0D5534),
    background = Color(0xFFF5F5F2), onBackground = Color(0xFF16171B),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF16171B),
    surfaceVariant = Color(0xFFEEEEEA), onSurfaceVariant = Color(0xFF5D6068),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFF232428), inverseOnSurface = Color(0xFFF2F2EF),
    error = Color(0xFFCF3128), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDE9E7), onErrorContainer = Color(0xFF8A1B15),
    outline = Color(0xFF8B8E95), outlineVariant = Color(0xFFE2E2DD),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFE6E6E2),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFAFAF8),
    surfaceContainer = Color(0xFFF0F0EC), surfaceContainerHigh = Color(0xFFEAEAE6),
    surfaceContainerHighest = Color(0xFFE3E3DE),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFF2F2EF), onPrimary = Color(0xFF111215),
    primaryContainer = Color(0xFF292A55), onPrimaryContainer = Color(0xFFDCDCFF),
    inversePrimary = Color(0xFF4F50E0),
    secondary = Color(0xFF9D9EFF), onSecondary = Color(0xFF14153F),
    secondaryContainer = Color(0xFF292A55), onSecondaryContainer = Color(0xFFDCDCFF),
    tertiary = Color(0xFF63D59D), onTertiary = Color(0xFF06301C),
    tertiaryContainer = Color(0xFF15372A), onTertiaryContainer = Color(0xFFBDEFD3),
    background = Color(0xFF0C0D0F), onBackground = Color(0xFFEDEDEA),
    surface = Color(0xFF16171A), onSurface = Color(0xFFEDEDEA),
    surfaceVariant = Color(0xFF222428), onSurfaceVariant = Color(0xFFA2A5AD),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFFEDEDEA), inverseOnSurface = Color(0xFF16171A),
    error = Color(0xFFFF8A80), onError = Color(0xFF4A0B07),
    errorContainer = Color(0xFF3C1512), onErrorContainer = Color(0xFFFFDAD5),
    outline = Color(0xFF6C6F77), outlineVariant = Color(0xFF2A2C31),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2A2C31), surfaceDim = Color(0xFF0C0D0F),
    surfaceContainerLowest = Color(0xFF09090B), surfaceContainerLow = Color(0xFF131417),
    surfaceContainer = Color(0xFF1B1C20), surfaceContainerHigh = Color(0xFF222428),
    surfaceContainerHighest = Color(0xFF2A2C31),
)

/** Soft background and strong foreground for one tool category. */
@Immutable
internal data class CategoryTint(val container: Color, val content: Color)

internal enum class ToolCategory(val label: String) {
    Organize("Organize"),
    Edit("Edit & annotate"),
    Convert("Convert"),
    Protect("Protect & sign"),
    Optimize("Optimize & review"),
}

private fun tintFor(category: ToolCategory, dark: Boolean): CategoryTint = when (category) {
    ToolCategory.Organize -> if (dark) CategoryTint(Color(0xFF1B2646), Color(0xFF9FB9FF)) else CategoryTint(Color(0xFFE7EEFF), Color(0xFF2556D4))
    ToolCategory.Edit -> if (dark) CategoryTint(Color(0xFF2A2145), Color(0xFFC9B4FF)) else CategoryTint(Color(0xFFF0EAFF), Color(0xFF6B3FD3))
    ToolCategory.Convert -> if (dark) CategoryTint(Color(0xFF15332A), Color(0xFF7DDBAA)) else CategoryTint(Color(0xFFE3F5EB), Color(0xFF14784A))
    ToolCategory.Protect -> if (dark) CategoryTint(Color(0xFF3D1A23), Color(0xFFFF9EB1)) else CategoryTint(Color(0xFFFFE9ED), Color(0xFFC0264C))
    ToolCategory.Optimize -> if (dark) CategoryTint(Color(0xFF3A2A12), Color(0xFFFFC978)) else CategoryTint(Color(0xFFFFF1DC), Color(0xFF9C5600))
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
