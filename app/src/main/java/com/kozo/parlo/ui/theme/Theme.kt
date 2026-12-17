package com.kozo.parlo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val ParloTeal = Color(0xFF0F4C5C)
val ParloTealLight = Color(0xFF237487)
val ParloTealContainer = Color(0xFFD4EEF4)
val ParloOnTealContainer = Color(0xFF072B35)

val ParloCoral = Color(0xFFC85A32)
val ParloCoralContainer = Color(0xFFFFE1D6)
val ParloOnCoralContainer = Color(0xFF3E1506)

val ParloMint = Color(0xFF2A9D8F)
val ParloSurfaceLight = Color(0xFFF6F8FA)
val ParloSurfaceContainerLight = Color(0xFFFFFFFF)
val ParloLocalPaneLight = Color(0xFFFDF7F4)
val ParloUserPaneLight = Color(0xFFF3F8FA)

val ParloSurfaceDark = Color(0xFF0F1417)
val ParloLocalPaneDark = Color(0xFF1F1714)
val ParloUserPaneDark = Color(0xFF121C20)

private val LightColors = lightColorScheme(
    primary = ParloTeal,
    onPrimary = Color.White,
    primaryContainer = ParloTealContainer,
    onPrimaryContainer = ParloOnTealContainer,
    secondary = ParloCoral,
    onSecondary = Color.White,
    secondaryContainer = ParloCoralContainer,
    onSecondaryContainer = ParloOnCoralContainer,
    tertiary = ParloMint,
    onTertiary = Color.White,
    background = ParloSurfaceLight,
    onBackground = Color(0xFF151D21),
    surface = ParloSurfaceContainerLight,
    onSurface = Color(0xFF151D21),
    surfaceVariant = Color(0xFFE7EEF1),
    onSurfaceVariant = Color(0xFF425158),
    outline = Color(0xFFBAC8CE),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6DD3E8),
    onPrimary = Color(0xFF003642),
    primaryContainer = Color(0xFF0F4C5C),
    onPrimaryContainer = Color(0xFFD4EEF4),
    secondary = Color(0xFFFFB59A),
    onSecondary = Color(0xFF5A1D06),
    secondaryContainer = Color(0xFF7D3217),
    onSecondaryContainer = Color(0xFFFFE1D6),
    tertiary = Color(0xFF7CE0C3),
    onTertiary = Color(0xFF00382C),
    background = ParloSurfaceDark,
    onBackground = Color(0xFFE3EAEE),
    surface = Color(0xFF171E22),
    onSurface = Color(0xFFE3EAEE),
    surfaceVariant = Color(0xFF232E34),
    onSurfaceVariant = Color(0xFFB5C4CC),
    outline = Color(0xFF485962),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val ParloTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    ),
)

@Composable
fun ParloTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = ParloTypography,
        content = content,
    )
}
