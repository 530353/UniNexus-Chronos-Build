package com.example.timetable.ui

import androidx.compose.ui.graphics.Color
import androidx.core.graphics.toColorInt

fun parseColor(hex: String): Color {
    return try {
        Color(hex.toColorInt())
    } catch (_: Exception) {
        Color(0xFF90CAF9)
    }
}

/** 柔和底色：科目色 12% 透明度（與白色混合），深色字在上對比 ≥ 4.5:1 */
fun softBackground(hex: String): Color {
    val c = parseColor(hex)
    // 科目色 12% + 白 88%
    return Color(
        red = (c.red * 0.12f + 0.88f).coerceIn(0f, 1f),
        green = (c.green * 0.12f + 0.88f).coerceIn(0f, 1f),
        blue = (c.blue * 0.12f + 0.88f).coerceIn(0f, 1f),
        alpha = 1f
    )
}

val FixedGray = Color(0xFFE0E0E0)
val FixedGrayDark = Color(0xFF616161)

val EightColors = listOf(
    "#90CAF9", "#A5D6A7", "#FFCC80", "#CE93D8",
    "#80CBC4", "#F48FB1", "#FFF59D", "#B0BEC5"
)
