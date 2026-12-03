package ai.openassistant.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Brand colours: a cyan-to-violet "assistant light" on deep navy. */
object Brand {
    val Cyan = Color(0xFF38E1FF)
    val Sky = Color(0xFF5B8CFF)
    val Violet = Color(0xFF8B5CF6)
    val Magenta = Color(0xFFE15BFF)
    val Mint = Color(0xFF34E5B4)
    val Amber = Color(0xFFFFB547)
    val Red = Color(0xFFFF5A6E)

    val Night = Color(0xFF060914)
    val Navy = Color(0xFF0B1022)
    val Ink = Color(0xFF111833)
}

/** Colours outside Material's scheme: the aurora background, glass cards and the orb. */
@Immutable
data class Extras(
    val dark: Boolean,
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val auroraA: Color,
    val auroraB: Color,
    val glass: Color,
    val glassBorder: Color,
    val success: Color,
    val warning: Color,
    val recording: Color,
)

private val DarkExtras = Extras(
    dark = true,
    backgroundTop = Brand.Navy,
    backgroundBottom = Brand.Night,
    auroraA = Brand.Cyan.copy(alpha = 0.18f),
    auroraB = Brand.Violet.copy(alpha = 0.22f),
    glass = Color.White.copy(alpha = 0.06f),
    glassBorder = Color.White.copy(alpha = 0.10f),
    success = Brand.Mint,
    warning = Brand.Amber,
    recording = Brand.Red,
)

private val LightExtras = Extras(
    dark = false,
    backgroundTop = Color(0xFFF3F5FF),
    backgroundBottom = Color(0xFFFFFFFF),
    auroraA = Brand.Cyan.copy(alpha = 0.16f),
    auroraB = Brand.Violet.copy(alpha = 0.14f),
    glass = Color.White.copy(alpha = 0.72f),
    glassBorder = Color(0xFF1B2250).copy(alpha = 0.08f),
    success = Color(0xFF0E9F76),
    warning = Color(0xFFB86E00),
    recording = Color(0xFFD7263D),
)

val LocalExtras = staticCompositionLocalOf { DarkExtras }

private val DarkColors = darkColorScheme(
    primary = Brand.Cyan,
    onPrimary = Color(0xFF00222B),
    primaryContainer = Color(0xFF0E3A4A),
    onPrimaryContainer = Color(0xFFBDF3FF),
    secondary = Brand.Violet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF2A1F55),
    onSecondaryContainer = Color(0xFFE2D8FF),
    tertiary = Brand.Mint,
    onTertiary = Color(0xFF00281C),
    tertiaryContainer = Color(0xFF0C3B30),
    onTertiaryContainer = Color(0xFFB8F6E2),
    background = Brand.Night,
    onBackground = Color(0xFFE7EAF6),
    surface = Brand.Navy,
    onSurface = Color(0xFFE7EAF6),
    surfaceVariant = Brand.Ink,
    onSurfaceVariant = Color(0xFFA6ADC8),
    surfaceContainer = Color(0xFF0F1530),
    surfaceContainerHigh = Color(0xFF151C3A),
    surfaceContainerHighest = Color(0xFF1B2347),
    outline = Color(0xFF5A6286),
    outlineVariant = Color(0xFF262E52),
    error = Brand.Red,
    onError = Color.White,
    errorContainer = Color(0xFF4A1020),
    onErrorContainer = Color(0xFFFFD9DE),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF006A85),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC6F2FF),
    onPrimaryContainer = Color(0xFF001F29),
    secondary = Color(0xFF6A3FE0),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9DDFF),
    onSecondaryContainer = Color(0xFF22005D),
    tertiary = Color(0xFF00785A),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFB9F5DF),
    onTertiaryContainer = Color(0xFF002118),
    background = Color(0xFFF7F8FF),
    onBackground = Color(0xFF0F1430),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F1430),
    surfaceVariant = Color(0xFFE9ECF8),
    onSurfaceVariant = Color(0xFF4A5072),
    surfaceContainer = Color(0xFFF0F2FC),
    surfaceContainerHigh = Color(0xFFE9ECF8),
    surfaceContainerHighest = Color(0xFFE2E6F5),
    outline = Color(0xFF7A80A0),
    outlineVariant = Color(0xFFD3D7EA),
    error = Color(0xFFD7263D),
    onError = Color.White,
    errorContainer = Color(0xFFFFDADF),
    onErrorContainer = Color(0xFF410010),
)

private val AppTypography = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
        labelSmall = labelSmall.copy(letterSpacing = 0.6.sp),
    )
}

/** Small caps-style label above a section ("LEARNED TASKS"). */
val SectionLabelStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun OpenAssistantTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalExtras provides if (dark) DarkExtras else LightExtras) {
        val colors = if (dark) DarkColors else LightColors
        MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = AppShapes) {
            // Screens draw on the aurora, not a Surface, so set the default text colour here.
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides colors.onBackground,
                content = content,
            )
        }
    }
}

object AppTheme {
    val extras: Extras
        @Composable get() = LocalExtras.current
}
