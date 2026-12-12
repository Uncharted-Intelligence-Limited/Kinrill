package com.uncharted.kinrill.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val base = Typography()

val KinrillTypography = Typography(
    displayLarge = base.displayLarge.copy(
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-2.0).sp,
        fontFeatureSettings = "tnum",
    ),
    displayMedium = base.displayMedium.copy(
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-1.6).sp,
        fontFeatureSettings = "tnum",
    ),
    displaySmall = base.displaySmall.copy(
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-1.0).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineLarge = base.headlineLarge.copy(
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.8).sp,
    ),
    headlineMedium = base.headlineMedium.copy(
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineSmall = base.headlineSmall.copy(
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        fontFeatureSettings = "tnum",
    ),
    titleLarge = base.titleLarge.copy(
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.4).sp,
    ),
    titleMedium = base.titleMedium.copy(
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
    ),
    titleSmall = base.titleSmall.copy(
        fontWeight = FontWeight.Bold,
    ),
    labelLarge = base.labelLarge.copy(
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
    ),
    labelMedium = base.labelMedium.copy(
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = base.labelSmall.copy(
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    ),
)
