package com.splitwiseclone.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

private fun style(size: Int, line: Int, weight: FontWeight, tracking: TextUnit = 0.sp) = TextStyle(
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
    letterSpacing = tracking,
)

val SplitwiseTypography = Typography(
    displayLarge = style(48, 54, FontWeight.SemiBold, (-1.2).sp),
    displayMedium = style(40, 46, FontWeight.SemiBold, (-1).sp),
    displaySmall = style(34, 40, FontWeight.SemiBold, (-0.7).sp),
    headlineLarge = style(30, 36, FontWeight.SemiBold, (-0.5).sp),
    headlineMedium = style(26, 32, FontWeight.SemiBold, (-0.4).sp),
    headlineSmall = style(22, 28, FontWeight.SemiBold, (-0.2).sp),
    titleLarge = style(19, 26, FontWeight.SemiBold, (-0.1).sp),
    titleMedium = style(16, 22, FontWeight.Medium),
    titleSmall = style(14, 20, FontWeight.Medium),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 20, FontWeight.Normal),
    bodySmall = style(13, 18, FontWeight.Normal),
    labelLarge = style(14, 20, FontWeight.SemiBold),
    labelMedium = style(13, 18, FontWeight.Medium),
    labelSmall = style(12, 16, FontWeight.Medium),
)

/** Equal-width digits, for amounts stacked in a column. */
val TextStyle.tabular: TextStyle
    get() = copy(fontFeatureSettings = "tnum")
