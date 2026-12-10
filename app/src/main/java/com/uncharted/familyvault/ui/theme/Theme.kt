package com.uncharted.familyvault.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val light = lightColorScheme(
    primary = Color(0xFF21513C), onPrimary = Color.White,
    primaryContainer = Color(0xFFD7ECC2), onPrimaryContainer = Color(0xFF142B1A),
    secondary = Color(0xFF535D45), secondaryContainer = Color(0xFFE4ECCD),
    onSecondaryContainer = Color(0xFF222B19),
    tertiary = Color(0xFF635077), tertiaryContainer = Color(0xFFEFDEFA),
    onTertiaryContainer = Color(0xFF312141),
    surface = Color(0xFFF8F8EF), onSurface = Color(0xFF20241C),
    background = Color(0xFFF8F8EF), onBackground = Color(0xFF20241C),
    surfaceContainer = Color(0xFFF0F2E6), surfaceContainerLow = Color(0xFFF4F5EA),
    surfaceContainerHigh = Color(0xFFE8ECDE),
    surfaceVariant = Color(0xFFEBEDE0), onSurfaceVariant = Color(0xFF454C3F),
    outline = Color(0xFF71786A), outlineVariant = Color(0xFFD1D6C7),
    error = Color(0xFFA1302B), onError = Color.White,
)

private val dark = darkColorScheme(
    primary = Color(0xFFA3D8B4), onPrimary = Color(0xFF153723),
    primaryContainer = Color(0xFF2D4833), onPrimaryContainer = Color(0xFFD7ECC2),
    secondary = Color(0xFFC3D0B3), secondaryContainer = Color(0xFF3C4933),
    onSecondaryContainer = Color(0xFFE0E9CE),
    tertiary = Color(0xFFDBC0EE), tertiaryContainer = Color(0xFF493556),
    onTertiaryContainer = Color(0xFFEFDEFA),
    surface = Color(0xFF171C16), onSurface = Color(0xFFE4E8DF),
    background = Color(0xFF171C16), onBackground = Color(0xFFE4E8DF),
    surfaceContainer = Color(0xFF283126), surfaceContainerLow = Color(0xFF232B21),
    surfaceContainerHigh = Color(0xFF2E382D),
    surfaceVariant = Color(0xFF343D32), onSurfaceVariant = Color(0xFFC7CEBF),
    outline = Color(0xFF929C8B), outlineVariant = Color(0xFF4B5548),
)

private val base = Typography()
private val familyTypography = Typography(
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-2).sp),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FamilyVaultTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = if (isSystemInDarkTheme()) dark else light,
        motionScheme = MotionScheme.expressive(),
        typography = familyTypography,
        content = content,
    )
}
