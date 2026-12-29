package com.vellum.extras

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.vellum.design.IosRowView
import com.vellum.design.IosScaffold
import com.vellum.design.Ui
import com.vellum.design.VTheme
import com.vellum.design.vellumFooter
import com.vellum.design.vellumGroup
import com.vellum.design.vellumHeader
import kotlin.math.roundToInt

/**
 * Vellum Extras — optional add-ons kept in their own APK so the launcher's idle cost is untouched:
 *  - Vellum Bird: an original flappy-style arcade game (all art drawn at runtime in code)
 *  - Vellum Video: a PeerTube/Sepia Search browser (architecture inspired by NewPipe, no code copied)
 *  - Weather: a real forecast client for Open-Meteo (no API key)
 */
class ExtrasActivity : Activity() {
    private lateinit var scaffold: IosScaffold
    private var scale = 1f
    private val tileBlue = 0xFF4C7DBE.toInt()
    private val tileGreen = 0xFF57A05C.toInt()
    private val tileOrange = 0xFFD28A3C.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        val dm = resources.displayMetrics
        val d = dm.density
        val wDp = dm.widthPixels / d; val hDp = dm.heightPixels / d
        val tablet = VTheme.isTablet(this, wDp, hDp)
        scale = VTheme.pageScale(wDp, hDp, tablet).coerceIn(0.85f, 1.4f)

        scaffold = IosScaffold(this)
        scaffold.applyScale(scale)
        scaffold.content.setBackgroundDrawable(Ui.pinstripe(this, scale))
        scaffold.navBar.title = "Extras"
        scaffold.navBar.setBack("", visible = false, action = null)
        setContentView(scaffold)

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (6f * scale * d).roundToInt(), 0, (28f * scale * d).roundToInt())
        }
        val side = (12f * scale * d).roundToInt()
        val maxW = (660f * scale * d).roundToInt()
        val w = minOf(dm.widthPixels - side * 2, maxW)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        val wrap = android.widget.FrameLayout(this)
        wrap.addView(inner, android.widget.FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        scroll.addView(wrap, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        scaffold.setContent(scroll)

        inner.addView(vellumHeader(this, scale, "Add-ons"))
        inner.addView(vellumGroup(this, scale, listOf(
            row("Vellum Bird", "Original arcade game \u00B7 best score saved locally", "play", tileBlue) {
                startActivity(Intent(this, GameActivity::class.java))
            },
            row("Vellum Video", "Browse and watch PeerTube videos via Sepia Search", "library", tileGreen) {
                startActivity(Intent(this, VideoActivity::class.java))
            },
            row("Weather", "Live conditions and 5-day forecast from Open-Meteo", "weather", tileOrange) {
                startActivity(Intent(this, WeatherActivity::class.java))
            }
        )))
        inner.addView(vellumFooter(this, scale,
            "Vellum Extras is a separate, optional APK. It has no background services, no widgets and no scheduled jobs \u2014 network access happens only while you have one of these screens open."))
    }

    private fun row(title: String, subtitle: String, glyph: String, tile: Int, onClick: () -> Unit): IosRowView {
        val r = IosRowView(this, scale)
        r.title = title; r.subtitle = subtitle; r.glyph = glyph; r.tileColor = tile
        r.accessory = IosRowView.ACCESSORY_CHEVRON
        r.onClick = onClick
        return r
    }
}
