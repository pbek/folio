package app.folio.reader

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF141925)
private val Dusk = Color(0xFF292234)
private val Panel = Color(0xFF202636)
private val Line = Color(0xFF3B4050)
private val Paper = Color(0xFFFFF1E3)
private val Muted = Color(0xFFB8B7C4)
private val Gold = Color(0xFFEFC294)
private val Lilac = Color(0xFFCEC0F3)

private val FolioColors = darkColorScheme(
    primary = Gold,
    onPrimary = Ink,
    primaryContainer = Color(0xFF473521),
    onPrimaryContainer = Color(0xFFF8DFC4),
    secondary = Lilac,
    onSecondary = Ink,
    secondaryContainer = Color(0xFF332D49),
    onSecondaryContainer = Color(0xFFE5DCFB),
    tertiary = Color(0xFF9FC8D8),
    onTertiary = Ink,
    background = Ink,
    onBackground = Paper,
    surface = Panel,
    onSurface = Paper,
    surfaceVariant = Color(0xFF2A3043),
    onSurfaceVariant = Muted,
    surfaceDim = Color(0xFF0F131C),
    surfaceBright = Color(0xFF343B4F),
    surfaceContainerLowest = Color(0xFF10141E),
    surfaceContainerLow = Color(0xFF1A1F2D),
    surfaceContainer = Panel,
    surfaceContainerHigh = Color(0xFF262D40),
    surfaceContainerHighest = Color(0xFF2E354A),
    inverseSurface = Paper,
    inverseOnSurface = Ink,
    inversePrimary = Color(0xFF7A5A36),
    outline = Line,
    outlineVariant = Color(0xFF2A2F3E),
    error = Color(0xFFFFB4A6),
    onError = Color(0xFF5F1509),
    errorContainer = Color(0xFF472F39),
    onErrorContainer = Color(0xFFFFDAD4),
    scrim = Color(0xFF05070C),
)

private val Serif = FontFamily.Serif

private val FolioTypography = Typography(
    displayLarge = TextStyle(fontFamily = Serif, fontSize = 50.sp, lineHeight = 54.sp, letterSpacing = (-0.6).sp),
    displayMedium = TextStyle(fontFamily = Serif, fontSize = 42.sp, lineHeight = 46.sp, letterSpacing = (-0.4).sp),
    displaySmall = TextStyle(fontFamily = Serif, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.2).sp),
    headlineLarge = TextStyle(fontFamily = Serif, fontSize = 31.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = Serif, fontSize = 27.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = Serif, fontSize = 23.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = Serif, fontSize = 21.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 0.2.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.2.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
)

private val FolioShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

/** The warm, low-light backdrop every Folio screen shares. */
internal val FolioBackdrop = Brush.verticalGradient(listOf(Dusk, Ink, Ink))

/** Plum-to-night wash behind cover art and feature panels. */
internal val FolioCoverWash = Brush.linearGradient(listOf(Color(0xFF4D3A52), Color(0xFF22283B)))
internal val FolioFeatureWash = Brush.horizontalGradient(listOf(Color(0xFF3B3048), Color(0xFF26283A)))

@Composable
internal fun FolioTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = FolioColors, typography = FolioTypography, shapes = FolioShapes, content = content)
}
