package com.pixelflow.vpn.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.pixelflow.vpn.R

@OptIn(ExperimentalTextApi::class)
private fun googleSansFlex(
    weight: Int,
    width: Float,
    opticalSize: Int,
    slant: Float = 0f,
    roundness: Float = 0f,
) = FontFamily(
    Font(
        resId = R.font.google_sans_flex,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(
            FontWeight(weight),
            FontStyle.Normal,
            FontVariation.width(width),
            FontVariation.opticalSizing(opticalSize.sp),
            FontVariation.slant(slant),
            FontVariation.Setting("ROND", roundness),
        ),
    ),
)

private val DisplayFont = googleSansFlex(weight = 450, width = 108f, opticalSize = 36, slant = -4f, roundness = 60f)
private val LargeDisplayFont = googleSansFlex(weight = 440, width = 112f, opticalSize = 57, slant = -4f, roundness = 70f)
private val MediumDisplayFont = googleSansFlex(weight = 445, width = 110f, opticalSize = 45, slant = -3f, roundness = 65f)
private val HeadlineFont = googleSansFlex(weight = 520, width = 104f, opticalSize = 28, slant = -2f, roundness = 40f)
private val LargeHeadlineFont = googleSansFlex(weight = 520, width = 106f, opticalSize = 32, slant = -2f, roundness = 48f)
private val StrongHeadlineFont = googleSansFlex(weight = 620, width = 102f, opticalSize = 24, roundness = 30f)
private val TitleFont = googleSansFlex(weight = 600, width = 100f, opticalSize = 22, roundness = 24f)
private val SmallTitleFont = googleSansFlex(weight = 560, width = 99f, opticalSize = 14, roundness = 12f)
private val MediumTitleFont = googleSansFlex(weight = 560, width = 100f, opticalSize = 16, roundness = 16f)
private val BodyFont = googleSansFlex(weight = 410, width = 100f, opticalSize = 14)
private val SmallBodyFont = googleSansFlex(weight = 400, width = 98f, opticalSize = 12)
private val LabelFont = googleSansFlex(weight = 620, width = 100f, opticalSize = 14, roundness = 20f)
private val SmallLabelFont = googleSansFlex(weight = 570, width = 98f, opticalSize = 12, roundness = 12f)
private val TinyLabelFont = googleSansFlex(weight = 560, width = 98f, opticalSize = 11, roundness = 8f)

val Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = LargeDisplayFont,
        fontWeight = FontWeight(440),
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = MediumDisplayFont,
        fontWeight = FontWeight(445),
        fontSize = 45.sp,
        lineHeight = 52.sp,
    ),
    displaySmall = TextStyle(
        fontFamily = DisplayFont,
        fontWeight = FontWeight(450),
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = HeadlineFont,
        fontWeight = FontWeight(520),
        fontSize = 28.sp,
        lineHeight = 36.sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = LargeHeadlineFont,
        fontWeight = FontWeight(520),
        fontSize = 32.sp,
        lineHeight = 40.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = StrongHeadlineFont,
        fontWeight = FontWeight(620),
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = TitleFont,
        fontWeight = FontWeight(600),
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = MediumTitleFont,
        fontWeight = FontWeight(560),
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = SmallTitleFont,
        fontWeight = FontWeight(560),
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = BodyFont,
        fontWeight = FontWeight(410),
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = BodyFont,
        fontWeight = FontWeight(410),
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = SmallBodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = LabelFont,
        fontWeight = FontWeight(620),
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = SmallLabelFont,
        fontWeight = FontWeight(570),
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = TinyLabelFont,
        fontWeight = FontWeight(560),
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
)
