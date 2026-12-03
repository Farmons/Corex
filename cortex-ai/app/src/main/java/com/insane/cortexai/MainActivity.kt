package com.insane.cortexai

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import android.view.View

class MainActivity : Activity(), Ui {
    override val c: Context get() = this

    private lateinit var body: FrameLayout
    private lateinit var overlayHost: FrameLayout
    private val tabViews = ArrayList<TextView>()
    private lateinit var screens: List<Screen>
    private val overlays = ArrayList<View>()
    private var cur = -1
    var speechCb: ((String) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = C.bg
        window.navigationBarColor = C.bg
        val root = vbox()
        root.setBackgroundColor(C.bg)
        val stack = FrameLayout(this)
        body = FrameLayout(this)
        overlayHost = FrameLayout(this)
        stack.addView(body, FrameLayout.LayoutParams(MATCH, MATCH))
        stack.addView(overlayHost, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(stack, lp(MATCH, 0, 1f))
        val divider = View(this)
        divider.setBackgroundColor(C.line)
        root.addView(divider, lp(MATCH, 1))
        val bar = hbox()
        bar.setBackgroundColor(C.bg)
        screens = listOf(ChatScreen(this), ScenariosScreen(this), OrganizerScreen(this), SettingsScreen(this))
        val names = listOf("💬\nЧат", "⚡\nСценарии", "✅\nДела", "⚙\nНастройки")
        for ((i, n) in names.withIndex()) {
            val t = tv(n, 12f, C.sub, true)
            t.gravity = Gravity.CENTER
            t.setPadding(0, dp(7), 0, dp(7))
            t.setOnClickListener { closeOverlays(); show(i) }
            tabViews.add(t)
            bar.addView(t, lp(0, WRAP, 1f, 6, 6, 6, 6))
        }
        root.addView(bar, lp())
        setContentView(root)
        show(0)
        handle(intent)
    }

    fun show(i: Int) {
        cur = i
        body.removeAllViews()
        body.addView(screens[i].root, FrameLayout.LayoutParams(MATCH, MATCH))
        for ((k, t) in tabViews.withIndex()) {
            t.setTextColor(if (k == i) C.text else C.sub)
            t.background = if (k == i) grad(14) else null
        }
        screens[i].onShow()
    }

    fun pushOverlay(v: View) {
        v.setBackgroundColor(C.bg)
        overlays.add(v)
        overlayHost.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    fun popOverlay() {
        if (overlays.isNotEmpty()) overlayHost.removeView(overlays.removeAt(overlays.size - 1))
    }

    fun closeOverlays() {
        overlayHost.removeAllViews()
        overlays.clear()
    }

    private fun handle(i: Intent?) {
        if (i == null) return
        if (i.getBooleanExtra("assist", false) || i.action == Intent.ACTION_ASSIST) {
            closeOverlays()
            show(0)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        Ai.warm()
        if (cur >= 0) screens[cur].onShow()
        if (Prefs.islandMode == 0) Island.idle()
        if (Prefs.wake && !Voice.running && Voice.hasModel() && Act.granted(Manifest.permission.RECORD_AUDIO)) VoiceCtl.start(this)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (overlays.isNotEmpty()) popOverlay() else if (cur != 0) show(0) else super.onBackPressed()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 77) {
            val l = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            speechCb?.invoke(if (resultCode == RESULT_OK && !l.isNullOrEmpty()) l[0] else "")
            speechCb = null
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (cur >= 0) screens[cur].onShow()
    }
}
