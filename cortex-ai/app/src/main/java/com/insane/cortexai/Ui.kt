package com.insane.cortexai

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Стиль «Nothing»: чистый чёрный, белый, серые линии и один фиолетовый акцент. */
object C {
    val bg = 0xFF000000.toInt()
    val card = 0xFF111111.toInt()
    val line = 0xFF2A2A2A.toInt()
    val text = 0xFFFFFFFF.toInt()
    val sub = 0xFF8A8A8A.toInt()
    val acc = 0xFF9B6BFF.toInt()
    val accDeep = 0xFFFFFFFF.toInt()
    val accBg = 0xFF141414.toInt()
    val onAcc = 0xFF000000.toInt()
    val bad = 0xFFFF5C7A.toInt()
    val me = 0xFFFFFFFF.toInt()
    val onMe = 0xFF000000.toInt()
    /** Главный акцент (раньше красный, теперь фиолетовый). */
    val red = 0xFF9B6BFF.toInt()
}

val MEDIUM: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

/** Моноширинный шрифт для подписей (JetBrains Mono, лицензия OFL, с кириллицей). */
val MONO: Typeface by lazy {
    try { App.inst.resources.getFont(R.font.jbmono) } catch (e: Exception) { Typeface.MONOSPACE }
}

/** Главная кнопка в стиле Nothing: белая «пилюля». */
fun grad(r: Int = 20): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(C.accDeep)
    g.cornerRadius = dp(r).toFloat()
    return g
}

fun dp(v: Int): Int = (v * App.inst.resources.displayMetrics.density + 0.5f).toInt()

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun shape(color: Int, r: Int = 14, stroke: Int = 0): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(color)
    g.cornerRadius = dp(r).toFloat()
    if (stroke != 0) g.setStroke(dp(1), stroke)
    return g
}

fun lp(w: Int = MATCH, h: Int = WRAP, wt: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): LinearLayout.LayoutParams {
    val p = LinearLayout.LayoutParams(w, h, wt)
    p.setMargins(dp(l), dp(t), dp(r), dp(b))
    return p
}

fun EditText.onChange(f: (String) -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun afterTextChanged(s: Editable?) { f(s?.toString() ?: "") }
        override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) { }
        override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { }
    })
}

/** Мини-разметка Markdown для ответов ИИ: **жирный**, `код`, ```блоки```, заголовки, списки. */
object Md {
    fun render(src: String): CharSequence {
        val sb = SpannableStringBuilder()
        var code = false
        val flag = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        for (line0 in src.split("\n")) {
            if (line0.trim().startsWith("```")) { code = !code; continue }
            val start = sb.length
            if (code) {
                sb.append(line0).append('\n')
                sb.setSpan(TypefaceSpan("monospace"), start, sb.length, flag)
                sb.setSpan(BackgroundColorSpan(0xFF0B0F14.toInt()), start, sb.length, flag)
                continue
            }
            var line = line0
            var head = false
            val hm = Regex("^#{1,6}\\s+(.*)").find(line)
            if (hm != null) { line = hm.groupValues[1]; head = true }
            line = line.replace(Regex("^\\s*[-*]\\s+"), "• ")
            inline(sb, line, flag)
            if (head) sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, flag)
            sb.append('\n')
        }
        while (sb.isNotEmpty() && sb[sb.length - 1] == '\n') sb.delete(sb.length - 1, sb.length)
        return sb
    }

    private fun inline(sb: SpannableStringBuilder, line: String, flag: Int) {
        val rx = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`")
        var pos = 0
        for (m in rx.findAll(line)) {
            sb.append(line.substring(pos, m.range.first))
            val s = sb.length
            if (m.groups[1] != null) {
                sb.append(m.groupValues[1])
                sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length, flag)
            } else {
                sb.append(m.groupValues[2])
                sb.setSpan(TypefaceSpan("monospace"), s, sb.length, flag)
                sb.setSpan(BackgroundColorSpan(0xFF0B0F14.toInt()), s, sb.length, flag)
            }
            pos = m.range.last + 1
        }
        sb.append(line.substring(pos))
    }
}

/** Набор конструкторов экранов (без XML и без AndroidX). */
interface Ui {
    val c: Context

    fun tv(s: CharSequence, size: Float = 15f, color: Int = C.text, bold: Boolean = false): TextView {
        val t = TextView(c)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.setTypeface(MEDIUM)
        return t
    }

    fun btn(label: String, primary: Boolean = false, onClick: () -> Unit): TextView {
        val t = tv(label, 14f, if (primary) C.onAcc else C.text, true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(16), dp(10), dp(16), dp(10))
        t.background = ripple(if (primary) grad(20) else shape(C.bg, 20, C.line), 20, if (primary) 0x33000000 else 0x26FFFFFF)
        t.setOnClickListener { onClick() }
        return t
    }

    fun iconBtn(label: String, onClick: () -> Unit): TextView {
        val t = tv(label, 13f, C.sub, true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(10), dp(8), dp(10), dp(8))
        t.background = ripple(null, 10)
        t.setOnClickListener { onClick() }
        return t
    }

    fun edt(hint: String, value: String = "", multi: Boolean = false, pw: Boolean = false): EditText {
        val e = EditText(c)
        e.hint = hint
        e.setText(value)
        e.textSize = 15f
        e.setTextColor(C.text)
        e.setHintTextColor(C.sub)
        e.setPadding(dp(12), dp(10), dp(12), dp(10))
        e.background = shape(C.bg, 14, C.line)
        e.inputType = if (pw) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        else if (multi) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        else InputType.TYPE_CLASS_TEXT
        if (multi) { e.minLines = 3; e.gravity = Gravity.TOP }
        return e
    }

    fun vbox(): LinearLayout {
        val l = LinearLayout(c)
        l.orientation = LinearLayout.VERTICAL
        return l
    }

    fun hbox(): LinearLayout {
        val l = LinearLayout(c)
        l.orientation = LinearLayout.HORIZONTAL
        l.gravity = Gravity.CENTER_VERTICAL
        return l
    }

    fun card(title: String? = null): LinearLayout {
        val l = vbox()
        l.setPadding(dp(16), dp(14), dp(16), dp(14))
        l.background = shape(C.bg, 18, C.line)
        if (title != null) {
            val t = tv(title.uppercase(), 11.5f, C.sub)
            t.typeface = MONO
            t.letterSpacing = 0.14f
            l.addView(t, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        }
        return l
    }

    fun toast(s: String) { Toast.makeText(c, s, Toast.LENGTH_SHORT).show() }

    fun scroll(content: View): ScrollView {
        val s = ScrollView(c)
        s.addView(content)
        return s
    }

    fun ask(title: String, hint: String, init: String = "", multi: Boolean = false, ok: (String) -> Unit) {
        val e = edt(hint, init, multi)
        val box = vbox()
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(e, lp())
        AlertDialog.Builder(c, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle(title).setView(box)
            .setPositiveButton("OK") { _, _ -> ok(e.text.toString()) }
            .setNegativeButton("Отмена", null).show()
    }

    fun confirmDlg(msg: String, ok: () -> Unit) {
        AlertDialog.Builder(c, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setMessage(msg)
            .setPositiveButton("Да") { _, _ -> ok() }
            .setNegativeButton("Нет", null).show()
    }

    fun pick(title: String, items: List<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(c, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle(title)
            .setItems(items.toTypedArray()) { _, i -> onPick(i) }.show()
    }

    fun switchRow(title: String, sub: String?, get: () -> Boolean, set: (Boolean) -> Unit): View {
        val row = hbox()
        row.setPadding(0, dp(8), 0, dp(8))
        val col = vbox()
        col.addView(tv(title, 15f))
        if (sub != null) col.addView(tv(sub, 12f, C.sub))
        row.addView(col, lp(0, WRAP, 1f))
        val sw = Switch(c)
        sw.isChecked = get()
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(0xFFFFFFFF.toInt(), 0xFF8A8A8A.toInt()))
        sw.trackTintList = ColorStateList(states, intArrayOf(C.red, 0xFF2A2A2A.toInt()))
        sw.setOnCheckedChangeListener { _, v -> set(v) }
        row.addView(sw, lp(WRAP, WRAP))
        return row
    }

    fun choiceRow(title: String, options: List<Pair<String, String>>, get: () -> String, set: (String) -> Unit): View {
        val box = vbox()
        box.setPadding(0, dp(8), 0, dp(8))
        box.addView(tv(title, 15f))
        val row = hbox()
        row.setPadding(0, dp(6), 0, 0)
        fun render() {
            row.removeAllViews()
            for ((v, label) in options) {
                val on = get() == v
                val b = tv(label, 13f, if (on) C.onAcc else C.text, true)
                b.setPadding(dp(12), dp(7), dp(12), dp(7))
                b.background = if (on) grad(16) else shape(C.bg, 16, C.line)
                b.setOnClickListener { set(v); render() }
                row.addView(b, lp(WRAP, WRAP, 0f, 0, 0, 8, 0))
            }
        }
        render()
        val hs = HorizontalScrollView(c)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(row)
        box.addView(hs)
        return box
    }

    fun inputRow(title: String, hint: String, get: () -> String, set: (String) -> Unit, pw: Boolean = false): View {
        val box = vbox()
        box.setPadding(0, dp(8), 0, dp(8))
        box.addView(tv(title, 15f))
        val e = edt(hint, get(), false, pw)
        e.onChange { set(it) }
        box.addView(e, lp(MATCH, WRAP, 0f, 0, 6, 0, 0))
        return box
    }

    fun actionRow(title: String, sub: String?, onClick: () -> Unit): View {
        val box = vbox()
        box.setPadding(0, dp(10), 0, dp(10))
        box.addView(tv(title, 15f, C.text, true))
        if (sub != null) box.addView(tv(sub, 12f, C.sub))
        box.background = ripple(null, 8)
        box.setOnClickListener { onClick() }
        return box
    }

    fun seekRow(title: String, min: Int, max: Int, get: () -> Int, set: (Int) -> Unit): View {
        val box = vbox()
        box.setPadding(0, dp(6), 0, dp(6))
        val label = tv("$title: ${get()}", 14f)
        box.addView(label)
        val sb = android.widget.SeekBar(c)
        sb.progressTintList = ColorStateList.valueOf(C.acc)
        sb.thumbTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
        sb.max = max - min
        sb.progress = get() - min
        sb.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) { set(p + min); label.text = "$title: ${p + min}" }
            }

            override fun onStartTrackingTouch(s: android.widget.SeekBar?) { }
            override fun onStopTrackingTouch(s: android.widget.SeekBar?) { }
        })
        box.addView(sb, lp())
        return box
    }
}

abstract class Screen(override val c: Context) : Ui {
    abstract val root: View
    open fun onShow() { }
}
