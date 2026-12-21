package com.gizlisehir.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Sade, sıcak tema: tek vurgu rengi (pişmiş toprak), krem zemin, koyu petrol yazı.
val Terracotta = Color(0xFFB4481A)      // vurgu — krem zemin üzerinde 5.9:1 kontrast
val TerracottaLight = Color(0xFFF7DCCB)
val Ink = Color(0xFF1C2B2D)
val InkSoft = Color(0xFF4A4F52)
val Cream = Color(0xFFFAF6EF)
val Sand = Color(0xFFF1EADF)
val Line = Color(0xFFE4DACB)
val Success = Color(0xFF2E6B3F)
val ErrorRed = Color(0xFFB3261E)

private val colors = lightColorScheme(
    primary = Terracotta,
    onPrimary = Color(0xFFFFFBF7),
    primaryContainer = TerracottaLight,
    onPrimaryContainer = Color(0xFF4A1A04),
    secondary = Color(0xFF2F5D62),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6E8E6),
    onSecondaryContainer = Ink,
    background = Cream,
    onBackground = Ink,
    surface = Cream,
    onSurface = Ink,
    surfaceVariant = Sand,
    onSurfaceVariant = InkSoft,
    surfaceContainer = Color(0xFFF5EFE5),
    surfaceContainerLow = Color(0xFFFBF8F3),
    surfaceContainerHigh = Sand,
    outline = Color(0xFF8A8278),
    outlineVariant = Line,
    error = ErrorRed,
)

private val base = Typography()
private val typography = Typography(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(lineHeight = 24.sp),
    bodyMedium = base.bodyMedium.copy(lineHeight = 21.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
)

@Composable
fun GizliSehirTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
