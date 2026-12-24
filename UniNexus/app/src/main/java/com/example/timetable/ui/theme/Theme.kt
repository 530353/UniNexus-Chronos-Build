package com.example.timetable.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.graphics.toColorInt
import com.example.timetable.ui.chronos.ChronosColors

/** Chronos 柔和主題色（預設森林鼠尾草綠 #2F5D46），可在設定頁切換 */
val ThemeColors = listOf(
    "鼠尾草綠" to "#2F5D46",
    "深松綠" to "#274C3A",
    "暖茶褐" to "#7A5C38",
    "岩灰藍" to "#3E5663",
    "苔蘚青" to "#2E5E5C",
    "柔莓棕" to "#6E474E"
)

private fun parseHex(hex: String, fallback: Color): Color {
    return try { Color(hex.toColorInt()) } catch (_: Exception) { fallback }
}

private val LegacyBlueDefaults = setOf("#1976D2", "#388E3C", "#FB8C00", "#7B1FA2", "#00838F", "#D81B60")

private fun resolvePrimary(hex: String): Color {
    val upper = hex.uppercase()
    return if (upper in LegacyBlueDefaults) ChronosColors.Sage else parseHex(hex, ChronosColors.Sage)
}

private val ChronosDarkBackground = Color(0xFF141916)
private val ChronosDarkSurface = Color(0xFF1C231F)
private val ChronosDarkSurfaceHigh = Color(0xFF252E29)
private val ChronosDarkOutline = Color(0xFF333F38)
private val ChronosDarkSage = Color(0xFF7CB496)
private val ChronosDarkSageContainer = Color(0xFF233A2E)
private val ChronosDarkInk = Color(0xFFEAF0EC)
private val ChronosDarkInkMuted = Color(0xFFB3C0B8)
private val ChronosDarkAmber = Color(0xFFE0B44A)
private val ChronosDarkAmberBg = Color(0xFF342A14)

@Composable
fun TimetableTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    primaryHex: String = "#2F5D46",
    fontScale: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val primary = resolvePrimary(primaryHex)
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = ChronosDarkSage,
            onPrimary = Color(0xFF0F1B14),
            primaryContainer = ChronosDarkSageContainer,
            onPrimaryContainer = ChronosDarkInk,
            secondary = ChronosDarkSage,
            onSecondary = Color(0xFF0F1B14),
            secondaryContainer = ChronosDarkSurfaceHigh,
            onSecondaryContainer = ChronosDarkInk,
            tertiary = ChronosDarkAmber,
            onTertiary = Color(0xFF1E1604),
            tertiaryContainer = ChronosDarkAmberBg,
            onTertiaryContainer = ChronosDarkAmber,
            background = ChronosDarkBackground,
            onBackground = ChronosDarkInk,
            surface = ChronosDarkSurface,
            onSurface = ChronosDarkInk,
            surfaceVariant = ChronosDarkSurfaceHigh,
            onSurfaceVariant = ChronosDarkInkMuted,
            surfaceContainerLowest = ChronosDarkBackground,
            surfaceContainerLow = ChronosDarkSurface,
            surfaceContainer = ChronosDarkSurface,
            surfaceContainerHigh = ChronosDarkSurfaceHigh,
            surfaceContainerHighest = Color(0xFF2D3832),
            outline = ChronosDarkOutline,
            outlineVariant = ChronosDarkOutline,
            error = Color(0xFFE07B7B),
            onError = Color(0xFF240909),
            errorContainer = Color(0xFF421C1C),
            onErrorContainer = Color(0xFFFAD8D8)
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = ChronosColors.SageLight,
            onPrimaryContainer = ChronosColors.Ink,
            secondary = ChronosColors.SageMid,
            onSecondary = Color.White,
            secondaryContainer = ChronosColors.SageLight,
            onSecondaryContainer = ChronosColors.Sage,
            tertiary = ChronosColors.Amber,
            onTertiary = Color.White,
            tertiaryContainer = ChronosColors.AmberBg,
            onTertiaryContainer = ChronosColors.Amber,
            background = ChronosColors.Paper,
            onBackground = ChronosColors.Ink,
            surface = ChronosColors.Card,
            onSurface = ChronosColors.Ink,
            surfaceVariant = ChronosColors.CardMuted,
            onSurfaceVariant = ChronosColors.InkMuted,
            surfaceContainerLowest = ChronosColors.Card,
            surfaceContainerLow = ChronosColors.Paper,
            surfaceContainer = ChronosColors.Card,
            surfaceContainerHigh = ChronosColors.Card,
            surfaceContainerHighest = ChronosColors.CardMuted,
            outline = ChronosColors.Divider,
            outlineVariant = ChronosColors.Divider,
            error = ChronosColors.Danger,
            onError = Color.White,
            errorContainer = ChronosColors.DangerBg,
            onErrorContainer = ChronosColors.Danger
        )
    }
    // 字體大小設定（標準/大），所有 sp 同比縮放
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, fontScale = density.fontScale * fontScale)
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
