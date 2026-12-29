package com.logosforgestudios.romodel.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.logosforgestudios.romodel.engine.scene.ThemePreset

// Warm Obsidian + Amber + Cyan Studio Palette
private val StudioAmberPrimary = Color(0xFFFFB547)
private val StudioAmberOnPrimary = Color(0xFF2C1700)
private val StudioAmberContainer = Color(0xFF4A2B00)
private val StudioAmberOnContainer = Color(0xFFFFDDB3)

private val StudioCyanSecondary = Color(0xFF5CE1E6)
private val StudioCyanOnSecondary = Color(0xFF00363A)
private val StudioCyanContainer = Color(0xFF004F54)
private val StudioCyanOnContainer = Color(0xFFA6F3F6)

private val StudioMintTertiary = Color(0xFF8CD9B6)
private val StudioMintOnTertiary = Color(0xFF003826)
private val StudioMintContainer = Color(0xFF00513A)
private val StudioMintOnContainer = Color(0xFFB3F2D4)

private val StudioError = Color(0xFFFFB4AB)
private val StudioOnError = Color(0xFF690005)
private val StudioErrorContainer = Color(0xFF93000A)
private val StudioOnErrorContainer = Color(0xFFFFDAD6)

val StudioDarkColorScheme: ColorScheme = darkColorScheme(
    primary = StudioAmberPrimary,
    onPrimary = StudioAmberOnPrimary,
    primaryContainer = StudioAmberContainer,
    onPrimaryContainer = StudioAmberOnContainer,
    secondary = StudioCyanSecondary,
    onSecondary = StudioCyanOnSecondary,
    secondaryContainer = StudioCyanContainer,
    onSecondaryContainer = StudioCyanOnContainer,
    tertiary = StudioMintTertiary,
    onTertiary = StudioMintOnTertiary,
    tertiaryContainer = StudioMintContainer,
    onTertiaryContainer = StudioMintOnContainer,
    background = Color(0xFF101216),
    onBackground = Color(0xFFE6E8EE),
    surface = Color(0xFF101216),
    onSurface = Color(0xFFE6E8EE),
    surfaceVariant = Color(0xFF232833),
    onSurfaceVariant = Color(0xFFB8C0CE),
    surfaceTint = StudioAmberPrimary,
    inverseSurface = Color(0xFFE6E8EE),
    inverseOnSurface = Color(0xFF181B22),
    inversePrimary = Color(0xFF8A5100),
    error = StudioError,
    onError = StudioOnError,
    errorContainer = StudioErrorContainer,
    onErrorContainer = StudioOnErrorContainer,
    outline = Color(0xFF495264),
    outlineVariant = Color(0xFF2C3240),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2C323F),
    surfaceDim = Color(0xFF0C0E12),
    surfaceContainerLowest = Color(0xFF0A0C0F),
    surfaceContainerLow = Color(0xFF15181F),
    surfaceContainer = Color(0xFF1B1F28),
    surfaceContainerHigh = Color(0xFF222733),
    surfaceContainerHighest = Color(0xFF2A303E)
)

val AmoledDarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFFFBE5C),
    onPrimary = Color(0xFF261300),
    primaryContainer = Color(0xFF3E2300),
    onPrimaryContainer = Color(0xFFFFE0B8),
    secondary = Color(0xFF66EAEE),
    onSecondary = Color(0xFF003236),
    secondaryContainer = Color(0xFF00474C),
    onSecondaryContainer = Color(0xFFB3F7FA),
    tertiary = Color(0xFF94E2BE),
    onTertiary = Color(0xFF003322),
    tertiaryContainer = Color(0xFF004B34),
    onTertiaryContainer = Color(0xFFC0F8DC),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF0F2F7),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFF0F2F7),
    surfaceVariant = Color(0xFF161920),
    onSurfaceVariant = Color(0xFFB2BAC8),
    surfaceTint = Color(0xFFFFBE5C),
    inverseSurface = Color(0xFFF0F2F7),
    inverseOnSurface = Color(0xFF0A0B0E),
    inversePrimary = Color(0xFF8A5100),
    error = StudioError,
    onError = StudioOnError,
    errorContainer = StudioErrorContainer,
    onErrorContainer = StudioOnErrorContainer,
    outline = Color(0xFF3A4150),
    outlineVariant = Color(0xFF1F242E),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF1F242F),
    surfaceDim = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF080A0D),
    surfaceContainer = Color(0xFF101319),
    surfaceContainerHigh = Color(0xFF171B24),
    surfaceContainerHighest = Color(0xFF1F2430)
)

private val RuStudioColorScheme: ColorScheme = StudioDarkColorScheme.copy(
    primary = Color(0xFF325BE5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF223F78),
    onPrimaryContainer = Color(0xFFDFEAFF),
    secondary = Color(0xFFA6C5FF),
    onSecondary = Color(0xFF101A45),
    secondaryContainer = Color(0xFF21385D),
    onSecondaryContainer = Color(0xFFDCEBFF),
    tertiary = Color(0xFF6CE4D5),
    onTertiary = Color(0xFF101A45),
    tertiaryContainer = Color(0xFF143F45),
    onTertiaryContainer = Color(0xFFADF6F0),
    surfaceTint = Color(0xFF325BE5),
    background = Color(0xFF0C111C),
    surface = Color(0xFF0C111C),
    surfaceVariant = Color(0xFF233146),
    onSurfaceVariant = Color(0xFFB7C6DB),
    outline = Color(0xFF50617A),
    outlineVariant = Color(0xFF2B3950),
    surfaceContainerLowest = Color(0xFF090E17),
    surfaceContainerLow = Color(0xFF121B2A),
    surfaceContainer = Color(0xFF192436),
    surfaceContainerHigh = Color(0xFF202D41),
    surfaceContainerHighest = Color(0xFF2C3C54)
)

val RoModelTypography: Typography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.25).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.15.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.15.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.2.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.4.sp
    )
)

val RoModelShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun RoModelTheme(
    preset: ThemePreset = ThemePreset.DYNAMIC_MATERIAL_YOU,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when (preset) {
        ThemePreset.DYNAMIC_MATERIAL_YOU -> RuStudioColorScheme
        ThemePreset.STUDIO_DARK -> StudioDarkColorScheme
        ThemePreset.AMOLED_DARK -> AmoledDarkColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = RoModelTypography,
        shapes = RoModelShapes,
        content = content
    )
}
