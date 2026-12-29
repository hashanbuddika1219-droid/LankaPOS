package com.lankapos.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// LankaPOS Clean White & Professional Royal Blue Design System
val BrandBlue = Color(0xFF1D4ED8)
val BrandBlueDark = Color(0xFF1E40AF)
val BrandBlueSoft = Color(0xFFEFF6FF)
val BrandBlueTint = Color(0xFFDBEAFE)

val EmeraldPay = Color(0xFF16A34A)
val EmeraldBg = Color(0xFFDCFCE7)
val AmberWarn = Color(0xFFD97706)
val AmberBg = Color(0xFFFEF3C7)
val RoseDanger = Color(0xFFDC2626)
val RoseBg = Color(0xFFFEE2E2)

val CanvasLight = Color(0xFFF6F8FB)
val CardWhite = Color(0xFFFFFFFF)
val InputBgLight = Color(0xFFF1F5F9)
val NeutralPillBg = Color(0xFFF1F5F9)
val NeutralBorder = Color(0xFFE2E8F0)
val HairlineLight = Color(0xFFE2E8F0)
val InkDark = Color(0xFF0F172A)
val InkMuted = Color(0xFF475569)
val InkSubtle = Color(0xFF64748B)

private val LightScheme = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = BrandBlueTint,
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = EmeraldPay,
    onSecondary = Color.White,
    secondaryContainer = EmeraldBg,
    onSecondaryContainer = Color(0xFF14532D),
    background = CanvasLight,
    onBackground = InkDark,
    surface = CardWhite,
    onSurface = InkDark,
    surfaceVariant = InputBgLight,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = CardWhite,
    surfaceContainerLow = CardWhite,
    surfaceContainer = CardWhite,
    surfaceContainerHigh = CardWhite,
    surfaceContainerHighest = InputBgLight,
    outline = HairlineLight,
    error = RoseDanger,
    onError = Color.White
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF0B1120),
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF4ADE80),
    onSecondary = Color(0xFF052E16),
    background = Color(0xFF0B1120),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF111827),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    error = Color(0xFFF87171)
)

@Composable
fun LankaPosTheme(darkTheme: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        content = content
    )
}
