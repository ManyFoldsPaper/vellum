package com.vellum.design

import android.content.Context
import android.graphics.Color

/** Central design tokens for the whole Vellum ecosystem (iOS 4 / 2010 visual language). */
object VTheme {
    // Core palette
    val label = Color.BLACK
    val secondaryLabel = 0xFF3C3C43.toInt()
    val headerText = 0xFF4C566C.toInt()
    val separator = 0xFFA9AEB8.toInt()
    val cellTop = 0xFFFFFFFF.toInt()
    val cellBottom = 0xFFF7F7F7.toInt()
    val stripeA = 0xFFC5CDD6.toInt()
    val stripeB = 0xFFCFD6DE.toInt()
    val selection = 0xFF0B6FD8.toInt()
    val blue = 0xFF2F6FD8.toInt()
    val destructive = 0xFFC4322B.toInt()
    val green = 0xFF43A047.toInt()
    val badgeRed = 0xFFE62B24.toInt()

    // Metric constants are in iOS points; multiply by current scale and density.
    const val STATUS_BAR_PT = 20f
    const val NAV_BAR_PT = 44f
    const val TAB_BAR_PT = 49f
    const val CELL_HEIGHT_PT = 44f
    const val ICON_PT = 57f
    const val BADGE_PT = 22f

    // Animation timings (ms) and easing powers for DecelerateInterpolator.
    const val FAST = 160
    const val NORMAL = 260
    const val PAGE = 300
    const val JIGGLE_PERIOD = 130L

    // Standard iOS-style spring approximations.
    const val EASE_DECEL = 2.2f
    const val EASE_ACCEL = 2.0f

    /**
     * Visual scale from iOS points to Android dp. Uses width so every phone feels
     * proportionally like a 320pt-wide iPhone, clamped for small/large devices.
     */
    fun scale(widthDp: Float, tablet: Boolean): Float =
        if (tablet) (widthDp / 768f).coerceIn(0.85f, 1.9f)
        else (widthDp / 320f).coerceIn(0.82f, 1.6f)

    fun pageScale(widthDp: Float, heightDp: Float, tablet: Boolean): Float =
        if (tablet) (minOf(widthDp, heightDp) / 768f).coerceIn(0.85f, 1.9f)
        else (widthDp / 320f).coerceIn(0.82f, 1.6f)

    /** iPad mode: smallest-width >= 600dp unless overridden in settings. */
    fun isTablet(context: Context, widthDp: Float, heightDp: Float): Boolean {
        val mode = VellumPrefs.get(context).getString(VellumPrefs.TABLET_MODE, "auto")
        if (mode == "tablet" && widthDp >= 480f) return true
        if (mode == "phone") return false
        return minOf(widthDp, heightDp) >= 600f
    }
}
