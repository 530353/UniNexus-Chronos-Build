package com.example.timetable.ui.chronos

import androidx.compose.ui.graphics.Color

/**
 * Chronos unified design tokens (v1.4, WCAG AA contrast >= 4.5:1).
 * Warm paper canvas (#F9F8F4) x Forest sage green (#2F5D46) x High-contrast muted ink (#4D5B53).
 */
object ChronosColors {
    val Paper = Color(0xFFF9F8F4)
    val Card = Color(0xFFFFFFFF)
    val CardMuted = Color(0xFFF1EFE9)
    val Divider = Color(0xFFE5E2D9)

    val Sage = Color(0xFF2F5D46)
    val SageLight = Color(0xFFE6F0EA)
    val SageMid = Color(0xFF4A6E5A)

    val Ink = Color(0xFF1C2420)
    val InkMuted = Color(0xFF4D5B53)

    val Amber = Color(0xFF8A6100)
    val AmberBg = Color(0xFFFBF5E6)

    val Danger = Color(0xFFB33A22)
    val DangerBg = Color(0xFFF9ECE9)

    val LockedBadgeBg = Color(0xFFFBF5E6)
    val FreeSlotBg = Color(0xFFE6F0EA)
    val ActualLaneBg = Color(0xFFF1F5F2)

    // Soft subject tile palette for TimetableScreen (matching 03 mockup)
    val SoftTiles = listOf(
        Color(0xFFD7E4DD), // soft sage
        Color(0xFFEEE6D5), // warm sand
        Color(0xFFDCE5E0), // mist green
        Color(0xFFF2E2B8), // muted wheat
        Color(0xFFE6E4DC), // stone
        Color(0xFFDCE6E6)  // cool sage-grey
    )
}
