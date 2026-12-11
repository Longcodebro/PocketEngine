package com.pocketengine.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Native Material 3 Slate palette (from Stitch PocketEngine design system):
 * clean flat ledger surfaces, 1dp hairline borders, zero drop shadows.
 */
val Primary = Color(0xFF111827)
val PrimaryContainer = Color(0xFFEFF6FF)
val OnPrimaryContainer = Color(0xFF1E3A8A)
val Accent = Color(0xFF2563EB)
val IncomeGreen = Color(0xFF15803D)
val ExpenseRed = Color(0xFFDC2626)
val Muted = Color(0xFF6B7280)
val SurfaceSoft = Color(0xFFF1F5F9)
val BorderSubtle = Color(0xFFE5E7EB)
val BackgroundCanvas = Color(0xFFF8FAFC)
val WarnAmber = Color(0xFFD97706)

private val PocketColors = lightColorScheme(
    primary = Primary,
    onPrimary = Color.White,
    primaryContainer = PrimaryContainer,
    onPrimaryContainer = OnPrimaryContainer,
    secondary = Accent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = Color(0xFF1E40AF),
    tertiary = WarnAmber,
    error = ExpenseRed,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B),
    background = BackgroundCanvas,
    onBackground = Primary,
    surface = Color.White,
    onSurface = Primary,
    surfaceVariant = SurfaceSoft,
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFF94A3B8),
    outlineVariant = BorderSubtle
)

private val PocketTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun PocketTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PocketColors,
        typography = PocketTypography,
        content = content
    )
}
