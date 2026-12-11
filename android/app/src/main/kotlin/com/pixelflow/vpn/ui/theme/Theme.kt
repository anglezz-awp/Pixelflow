package com.pixelflow.vpn.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.materialkolor.material3.DynamicMaterialTheme
import com.materialkolor.PaletteStyle
import com.pixelflow.vpn.model.ThemeConfig
import com.pixelflow.vpn.model.ThemeMode
import com.pixelflow.vpn.model.ThemeStyle

fun parseHexColorOrDefault(hex: String, fallback: Color = Color(0xFF6750A4)): Color {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6) return fallback
    return runCatching {
        Color((0xFF000000L or clean.toLong(16)).toInt())
    }.getOrDefault(fallback)
}

@Composable
fun PixelflowTheme(
    themeConfig: ThemeConfig = ThemeConfig(),
    content: @Composable () -> Unit,
) {
    val isDark = when (themeConfig.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val seedColor = if (themeConfig.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val sysScheme = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        sysScheme.primary
    } else {
        parseHexColorOrDefault(themeConfig.seedColorHex)
    }

    val paletteStyle = when (themeConfig.style) {
        ThemeStyle.TONAL_SPOT -> PaletteStyle.TonalSpot
        ThemeStyle.MONOCHROME -> PaletteStyle.Monochrome
    }

    DynamicMaterialTheme(
        seedColor = seedColor,
        isDark = isDark,
        style = paletteStyle,
        typography = Typography,
        animate = true,
        content = content,
    )
}
