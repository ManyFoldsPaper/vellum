package com.vellum.store

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.vellum.design.IosButton
import com.vellum.design.IosRowView
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VButtonStyle
import com.vellum.design.VTheme
import com.vellum.design.vellumFooter
import com.vellum.design.vellumGroup
import com.vellum.design.vellumHeader
import kotlin.math.max
import kotlin.math.roundToInt

/** Real app icon (downloaded bitmap) with glossy monogram placeholder. */
class IconTileView(
    context: Context,
    private val scale: Float,
    private val icons: IconLoader,
    private val repoUrl: () -> String
) : View(context) {
    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    private val onIcon: (Bitmap?) -> Unit = { invalidate() }
    var app: StoreApp? = null
        set(value) { field = value; invalidate() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sz = (76f * scale * d).roundToInt()
        setMeasuredDimension(sz, sz)
    }

    override fun onDraw(canvas: Canvas) {
        val a = app ?: return
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val repo = repoUrl()
        val url = RepoUrls.iconUrl(repo, a)
        val bmp = icons.peekIcon(url)
        if (bmp != null) {
            DrawKit.drawIcon(canvas, bmp, rect, 15f * scale * d)
        } else {
            DrawKit.drawMonogram(canvas, tp, a.monogram, a.packageName, rect, 15f * scale * d)
            if (url != null) icons.requestIcon(repo, a, width, onIcon)
        }
    }
}

/** One screenshot slot; loads the real image from the repository and shows honest placeholders. */
class ShotView(
    context: Context,
    private val scale: Float,
    private val icons: IconLoader,
    private val url: String?,
    private val targetPx: Int
) : View(context) {
    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    private val onShot: (Bitmap?) -> Unit = { invalidate() }
    val aspect: Float

    init {
        aspect = 0.625f
        setWillNotDraw(false)
    }

    fun widthPx(): Int = (250f * aspect * scale * d).roundToInt()
    fun heightPx(): Int = (250f * scale * d).roundToInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(widthPx(), heightPx())
    }

    override fun onDraw(canvas: Canvas) {
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val r = 9f * scale * d
        val bmp = icons.peekShot(url)
        if (bmp != null) {
            DrawKit.drawShot(canvas, bmp, rect, r)
            return
        }
        // Placeholder tile.
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), intArrayOf(0xFFF2F4F7.toInt(), 0xFFDDE2E8.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, r, r, p)
        canvas.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = max(1f, 1f * d); color = 0xFF9AA2AD.toInt() })
        val failed = icons.hasFailed(url)
        val label = when {
            url == null -> "Screenshot unavailable"
            failed -> "Screenshot unavailable"
            else -> "Loading screenshot…"
        }
        tp.drawWrapped(canvas, label, rect.centerX(), rect.centerY(), rect.width() - 20f * scale * d, 12f * scale * d, 16f * scale * d, 0xFF6B7078.toInt(), false, 3, Paint.Align.CENTER)
        if (url != null && !failed) icons.requestShotUrl(url, targetPx, onShot)
    }
}

/** Thin glossy blue progress bar. */
class ProgressBarView(context: Context, private val scale: Float) : View(context) {
    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    var progress: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (13f * scale * d).roundToInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = 8f * scale * d
        val top = (height - h) / 2f
        val r = RectF(0f, top, w, top + h)
        track.color = 0xFFC3C9D1.toInt()
        canvas.drawRoundRect(r, h / 2f, h / 2f, track)
        val fw = w * progress
        if (fw > 1f) {
            val fr = RectF(0f, top, max(fw, h), top + h)
            fill.shader = LinearGradient(0f, top, 0f, top + h, intArrayOf(0xFFA9C8EE.toInt(), 0xFF4A86D8.toInt(), 0xFF2A5CA8.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            canvas.save()
            canvas.clipPath(Ui.roundedPath(r.left, r.top, r.right, r.bottom, h / 2f))
            canvas.drawRoundRect(fr, h / 2f, h / 2f, fill)
            canvas.restore()
        }
        canvas.drawRoundRect(r, h / 2f, h / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = max(1f, 1f * d); color = 0xFF8B93A0.toInt() })
    }
}

/**
 * Full-screen app detail page: real icon, install/update/open button, real download progress,
 * real screenshots, cleaned description and the catalog's factual information table.
 */
class DetailScreen(
    private val context: Context,
    val app: StoreApp,
    private val scale: Float,
    private val icons: IconLoader,
    private val repoUrl: () -> String,
    private val installedProvider: () -> Map<String, Long>,
    private val stateProvider: (String) -> InstallManager.InstallState,
    private val onInstall: (StoreApp) -> Unit,
    private val onOpen: (StoreApp) -> Unit
) {
    private val d = context.resources.displayMetrics.density
    val root: ScrollView

    private val installButton: IosButton
    private val progressRow: LinearLayout
    private val progressBar: ProgressBarView
    private val statusText: TextView
    private var buttonStyle: VButtonStyle? = null
    private val radiusPx = 9f * scale * d

    init {
        root = ScrollView(context).apply {
            isFillViewport = false
            background = Ui.pinstripe(context, scale)
            clipToPadding = false
        }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, (22f * scale * d).roundToInt())
        }

        // --- Header panel -----------------------------------------------------------------
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground(context, scale, 11f)
            setPadding(px(12f), px(12f), px(12f), px(12f))
        }
        val topRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val iconTile = IconTileView(context, scale, icons, repoUrl).apply { app = this@DetailScreen.app }
        topRow.addView(iconTile, android.widget.LinearLayout.LayoutParams(px(76f), px(76f)))
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12f), 0, 0, 0)
        }
        val nameView = TextView(context).apply {
            text = app.name
            setTextColor(VTheme.label)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 19f * scale * d)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            maxLines = 3
            setLineSpacing(0f, 1.05f)
        }
        val summaryView = TextView(context).apply {
            text = app.summary.ifBlank { "No summary provided." }
            setTextColor(0xFF3C3C43.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 13f * scale * d)
            maxLines = 4
            setPadding(0, px(4f), 0, 0)
            setLineSpacing(px(1f).toFloat(), 1f)
        }
        val metaView = TextView(context).apply {
            text = buildString {
                append(app.primaryCategory)
                append("  ·  ").append(app.versionName)
                if (app.size > 0) append("  ·  ").append(StoreFormat.size(app.size))
            }
            setTextColor(0xFF345A8E.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 11.5f * scale * d)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, px(6f), 0, 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        texts.addView(nameView, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        texts.addView(summaryView, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        texts.addView(metaView, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        topRow.addView(texts, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(topRow, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))

        installButton = IosButton(context, "Install", VButtonStyle.BLUE, scale).apply {
            setOnClickListener { onInstallClicked() }
        }
        val btnLp = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
        btnLp.topMargin = px(12f)
        header.addView(installButton, btnLp)

        progressRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(0, px(9f), 0, 0)
        }
        progressBar = ProgressBarView(context, scale)
        statusText = TextView(context).apply {
            setTextColor(0xFF3C3C43.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 11.5f * scale * d)
            setPadding(px(9f), 0, 0, 0)
            maxLines = 2
        }
        progressRow.addView(progressBar, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        progressRow.addView(statusText, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        header.addView(progressRow, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        val headerLp = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
        headerLp.setMargins(px(9f), px(9f), px(9f), px(4f))
        col.addView(header, headerLp)

        // --- Screenshots ------------------------------------------------------------------
        if (app.screenshots.isNotEmpty()) {
            col.addView(vellumHeader(context, scale, "Screenshots"), android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
            val hsv = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                setPadding(px(9f), 0, px(9f), 0)
            }
            val strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            // Decode at roughly the displayed size (capped near 720 px) to bound bitmap memory.
            val targetPx = minOf(context.resources.displayMetrics.widthPixels / 2, 720).coerceAtLeast(240)
            app.screenshots.forEachIndexed { i, shot ->
                val url = RepoUrls.screenshotUrl(repoUrl(), app, shot)
                val v = ShotView(context, scale, icons, url, targetPx)
                val lp = android.widget.LinearLayout.LayoutParams(v.widthPx(), v.heightPx())
                if (i > 0) lp.leftMargin = px(8f)
                strip.addView(v, lp)
            }
            hsv.addView(strip, hsvLp())
            col.addView(hsv, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        // --- Description ------------------------------------------------------------------
        col.addView(vellumHeader(context, scale, "Description"), android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        val descPanel = TextView(context).apply {
            text = app.description.ifBlank { "No description was provided in the repository for this app." }
            setTextColor(VTheme.label)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * scale * d)
            setLineSpacing(px(2.5f).toFloat(), 1f)
            setPadding(px(12f), px(11f), px(12f), px(11f))
            background = panelBackground(context, scale, 10f)
            setTextIsSelectable(true)
        }
        val descLp = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
        descLp.setMargins(px(9f), 0, px(9f), px(2f))
        col.addView(descPanel, descLp)

        // --- Information table ------------------------------------------------------------
        col.addView(vellumHeader(context, scale, "Information"), android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        val rows = ArrayList<IosRowView>()
        fun row(title: String, detail: String): IosRowView = IosRowView(context, scale).apply {
            this.title = title
            this.detail = detail
        }
        fun fit(text: String, maxChars: Int): String = if (text.length <= maxChars) text else text.substring(0, maxChars - 1).trimEnd() + "…"
        rows.add(row("Version", "${app.versionName} (${app.versionCode})"))
        rows.add(row("Size", StoreFormat.size(app.size)))
        rows.add(row("Updated", StoreFormat.date(app.updatedAt)))
        rows.add(row("License", fit(app.license.ifBlank { "Not specified" }, 26)))
        rows.add(row("Categories", fit(app.categories.joinToString(", ").ifBlank { "Uncategorised" }, 30)))
        rows.add(row("Package", fit(app.packageName, 32)))
        rows.add(row("Permissions", "${app.permissions.size}"))
        val group = vellumGroup(context, scale, rows)
        val groupLp = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
        groupLp.setMargins(px(9f), 0, px(9f), px(2f))
        col.addView(group, groupLp)

        // --- Permissions ------------------------------------------------------------------
        col.addView(vellumHeader(context, scale, if (app.permissions.isEmpty()) "Permissions" else "Permissions (${app.permissions.size})"), android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        val permPanel = TextView(context).apply {
            text = if (app.permissions.isEmpty()) "This app declares no Android permissions in the repository index."
            else app.permissions.joinToString("\n\n") { "•  ${StoreFormat.permission(it)}\n    $it" }
            setTextColor(0xFF2C2C2E.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 12.5f * scale * d)
            setLineSpacing(px(2f).toFloat(), 1f)
            setPadding(px(12f), px(11f), px(12f), px(11f))
            background = panelBackground(context, scale, 10f)
            setTextIsSelectable(true)
        }
        val permLp = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
        permLp.setMargins(px(9f), 0, px(9f), px(2f))
        col.addView(permPanel, permLp)

        // --- Footer -----------------------------------------------------------------------
        col.addView(vellumFooter(context, scale,
            "Package: ${app.packageName}\nVersion code ${app.versionCode} · ${app.screenshots.size} ${if (app.screenshots.size == 1) "screenshot" else "screenshots"} in the index\nAPK downloads come from ${repoUrl().replaceFirst("https://", "").replaceFirst("http://", "")} and are verified against the index SHA-256 hash before installation.\nVellum Store is an independent client and is not affiliated with F-Droid."),
            android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))

        root.addView(col, scrollContentLp())
        refreshInstallState()
    }

    private fun px(v: Float): Int = (v * scale * d).roundToInt()
    private fun scrollContentLp(): FrameLayout.LayoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
    private fun hsvLp(): FrameLayout.LayoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)

    private fun onInstallClicked() {
        val st = stateProvider(app.packageName)
        if (st.isActive) return
        val installed = installedProvider()[app.packageName]
        if (installed != null && installed >= app.versionCode) onOpen(app) else onInstall(app)
    }

    private fun applyButtonStyle(style: VButtonStyle) {
        if (buttonStyle == style) return
        buttonStyle = style
        installButton.background = IosButton.buttonBackground(style, radiusPx, d)
        installButton.setTextColor(if (style == VButtonStyle.GRAY) 0xFF2C2C2C.toInt() else android.graphics.Color.WHITE)
    }

    /** Re-evaluates installed version and live install state, updating button and progress. */
    fun refreshInstallState() {
        val st = stateProvider(app.packageName)
        val installed = installedProvider()[app.packageName]
        when {
            st.phase == InstallManager.Phase.DOWNLOADING -> {
                applyButtonStyle(VButtonStyle.BLUE)
                installButton.text = st.label.ifBlank { if (st.update) "Updating…" else "Installing…" }
                installButton.alpha = 0.9f
                progressRow.visibility = View.VISIBLE
                progressBar.progress = st.progress
                statusText.text = "Downloading & verifying"
            }
            st.phase == InstallManager.Phase.VERIFYING -> {
                applyButtonStyle(VButtonStyle.BLUE)
                installButton.text = "Verifying…"
                installButton.alpha = 0.9f
                progressRow.visibility = View.VISIBLE
                progressBar.progress = 1f
                statusText.text = "Checking SHA-256"
            }
            st.phase == InstallManager.Phase.INSTALLING -> {
                applyButtonStyle(VButtonStyle.BLUE)
                installButton.text = st.label.ifBlank { "Installing…" }
                installButton.alpha = 0.9f
                progressRow.visibility = View.VISIBLE
                progressBar.progress = 1f
                statusText.text = if (st.label.startsWith("Confirm")) "Confirm in the system installer" else "Handing over to the system installer"
            }
            installed != null && installed >= app.versionCode -> {
                applyButtonStyle(VButtonStyle.GRAY)
                installButton.text = "Open"
                installButton.alpha = 1f
                progressRow.visibility = View.GONE
            }
            installed != null && installed < app.versionCode -> {
                applyButtonStyle(VButtonStyle.BLUE)
                installButton.text = "Update"
                installButton.alpha = 1f
                progressRow.visibility = View.GONE
            }
            else -> {
                applyButtonStyle(VButtonStyle.BLUE)
                installButton.text = "Install"
                installButton.alpha = 1f
                progressRow.visibility = View.GONE
            }
        }
    }

}
