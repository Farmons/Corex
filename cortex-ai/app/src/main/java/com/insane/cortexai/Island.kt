package com.insane.cortexai

import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** Плавающий «островок»: статус, прогресс и кнопка «Стоп» поверх других приложений. */
object Island {
    private val h = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var label: TextView? = null
    private var stopBtn: TextView? = null
    private var bar: ProgressBar? = null
    private var lp: WindowManager.LayoutParams? = null
    private var hideR: Runnable? = null
    private var lastResult = ""

    val COLORS: Map<String, Pair<Int, Int>> = mapOf(
        "светлый" to Pair(0xFFF2F4F7.toInt(), 0xFF111111.toInt()),
        "темный" to Pair(0xFF0A0A0A.toInt(), 0xFFF5F5F5.toInt()),
        "графит" to Pair(0xFF2A2E35.toInt(), 0xFFFFFFFF.toInt()),
        "лед" to Pair(0xFFCFE9F7.toInt(), 0xFF0B2530.toInt()),
        "мята" to Pair(0xFFBFF0DD.toInt(), 0xFF0B2A20.toInt()),
        "песочный" to Pair(0xFFE8D9B5.toInt(), 0xFF2B2210.toInt()),
        "янтарь" to Pair(0xFFFFB000.toInt(), 0xFF2B1B00.toInt()),
        "изумруд" to Pair(0xFF0F9D6B.toInt(), 0xFFFFFFFF.toInt()),
        "розовый" to Pair(0xFFF9A8D4.toInt(), 0xFF3B0A24.toInt()),
        "фиолетовый" to Pair(0xFF7C3AED.toInt(), 0xFFFFFFFF.toInt())
    )

    fun can(): Boolean = Settings.canDrawOverlays(App.inst)
    private fun wm(): WindowManager = App.inst.getSystemService(WindowManager::class.java)

    private fun short(t: String): String {
        val l = t.trim().lines().firstOrNull { it.isNotBlank() }?.trim() ?: ""
        return if (l.length > 60) l.substring(0, 60) + "…" else l
    }

    fun show(text: String, progress: Int = -1, stoppable: Boolean = false, autoHide: Long = 0L) {
        h.post {
            if (Prefs.islandMode == 2 || !can()) return@post
            if (App.inst.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) { remove(); return@post }
            ensure()
            apply(text, progress, stoppable)
            hideR?.let { h.removeCallbacks(it) }
            if (autoHide > 0) schedule(autoHide)
        }
    }

    fun result(text: String) {
        lastResult = text
        show(short(text), -1, false, 4500)
    }

    fun idle() {
        h.post {
            if (Prefs.islandMode != 0 || !can()) return@post
            ensure()
            apply(Bot.upper(), -1, false)
        }
    }

    fun hide() { h.post { remove() } }

    fun refresh() {
        h.post {
            if (root != null) applyStyle() else if (Prefs.islandMode == 0) idle()
        }
    }

    fun preview() { show("Так выглядит островок", 40, true, 3500) }

    private fun schedule(ms: Long) {
        val r = Runnable { if (Prefs.islandMode == 0) idle() else remove() }
        hideR = r
        h.postDelayed(r, ms)
    }

    private fun remove() {
        root?.let { try { wm().removeView(it) } catch (e: Exception) { } }
        root = null
        label = null
        stopBtn = null
        bar = null
        lp = null
    }

    private fun ensure() {
        if (root != null) { applyStyle(); return }
        val c = App.inst
        val r = LinearLayout(c)
        r.orientation = LinearLayout.VERTICAL
        val row = LinearLayout(c)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val t = TextView(c)
        t.maxLines = 2
        t.setTypeface(Typeface.DEFAULT_BOLD)
        val s = TextView(c)
        s.text = "Стоп"
        s.setTypeface(Typeface.DEFAULT_BOLD)
        s.setOnClickListener { Assistant.cancel(); hide() }
        row.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(s, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val b = ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal)
        b.max = 100
        r.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        r.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4)))
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        p.x = dp(Prefs.isX)
        p.y = dp(Prefs.isY)
        try { wm().addView(r, p) } catch (e: Exception) { return }
        root = r; label = t; stopBtn = s; bar = b; lp = p
        applyStyle()
        val dur = animMs()
        if (dur > 0) {
            r.alpha = 0f
            r.animate().alpha(Prefs.isAlpha / 100f).setDuration(dur).start()
        }
    }

    private fun animMs(): Long = when (Prefs.isAnim) { "короткая" -> 120L; "без анимации" -> 0L; else -> 260L }

    private fun applyStyle() {
        val r = root ?: return
        val col = COLORS[Prefs.isColor] ?: COLORS["графит"]!!
        val bg = col.first
        val fg = col.second
        val d = GradientDrawable()
        d.setColor(bg)
        d.cornerRadius = dp(Prefs.isRadius).toFloat()
        if (Prefs.isBorder) d.setStroke(dp(1), (fg and 0x00FFFFFF) or 0x66000000)
        r.background = d
        val sc = Prefs.isSize / 100f
        val ph = dp((14 * sc * Prefs.isW / 100f).toInt())
        val pv = dp((8 * sc * Prefs.isH / 100f).toInt())
        r.setPadding(ph, pv, ph, pv)
        r.minimumWidth = dp((120 * sc * Prefs.isW / 100f).toInt())
        label?.setTextColor(fg)
        label?.textSize = 13f * sc
        stopBtn?.setTextColor(fg)
        stopBtn?.textSize = 12f * sc
        stopBtn?.setPadding(dp(10), 0, 0, 0)
        if (animMs() == 0L || r.alpha > 0f) r.alpha = Prefs.isAlpha / 100f
        lp?.let { p ->
            p.x = dp(Prefs.isX)
            p.y = dp(Prefs.isY)
            try { wm().updateViewLayout(r, p) } catch (e: Exception) { }
        }
    }

    private fun contentFor(text: String, stoppable: Boolean): String = when (Prefs.isContent) {
        "прогресс" -> ""
        "результат" -> if (lastResult.isNotBlank()) short(lastResult) else text
        "смайлик" -> if (stoppable) "⏳" else if (text == Bot.upper()) "🙂" else "✅"
        "символ" -> "◉"
        else -> text
    }

    private fun apply(text: String, progress: Int, stoppable: Boolean) {
        applyStyle()
        val c = contentFor(text, stoppable)
        label?.text = c
        label?.visibility = if (c.isEmpty()) View.GONE else View.VISIBLE
        stopBtn?.visibility = if (stoppable) View.VISIBLE else View.GONE
        val showBar = progress >= 0 || (Prefs.isContent == "прогресс" && stoppable)
        bar?.visibility = if (showBar) View.VISIBLE else View.GONE
        if (showBar) {
            bar?.isIndeterminate = progress < 0
            if (progress >= 0) bar?.progress = progress
        }
    }
}
