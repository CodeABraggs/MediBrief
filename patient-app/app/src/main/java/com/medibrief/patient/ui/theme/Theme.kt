package com.medibrief.patient.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Colors = lightColorScheme(
    primary = Color(0xFF1B6249),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDEFE3),
    onPrimaryContainer = Color(0xFF173F2F),
    secondary = Color(0xFF4A6358),
    secondaryContainer = Color(0xFFE7F0EB),
    onSecondaryContainer = Color(0xFF233E32),
    tertiaryContainer = Color(0xFFEDE9F7),
    onTertiaryContainer = Color(0xFF42365E),
    background = Color(0xFFF2F6F2),
    onBackground = Color(0xFF18342C),
    surface = Color.White,
    onSurface = Color(0xFF18342C),
    onSurfaceVariant = Color(0xFF486156),
    surfaceVariant = Color(0xFFECF3EE),
    surfaceContainer = Color(0xFFEAF2EB),
    surfaceContainerLow = Color(0xFFF7FAF7),
    outline = Color(0xFF6A8074),
    outlineVariant = Color(0xFFD6E4DA),
    error = Color(0xFFB42318),
    errorContainer = Color(0xFFFDECEA),
    onErrorContainer = Color(0xFF7A1A12),
)

private val PatientShapes = Shapes(
    small = RoundedCornerShape(9.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(25.dp),
)

/**
 * Text is deliberately LARGER than normal Android apps: many users are elderly
 * patients or family members reading on small phones.
 */
private val LargeType = Typography(
    headlineMedium = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp),
    bodyMedium = TextStyle(fontSize = 18.sp, lineHeight = 26.sp),
    bodySmall = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun MediBriefTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = LargeType, shapes = PatientShapes, content = content)
}
