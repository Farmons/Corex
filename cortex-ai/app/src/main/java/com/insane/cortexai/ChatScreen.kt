package com.insane.cortexai

import android.Manifest
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date

class ChatScreen(val act: MainActivity) : Screen(act) {
    private val list = vbox()
    private val scroll = ScrollView(act)
    private lateinit var input: EditText
    private lateinit var sendBtn: ImageView
    private lateinit var subtitle: TextView
    private var shown = 60
    private var lastSession = ""
    private var liveMsg: Msg? = null
    private var liveView: TextView? = null
    private lateinit var nameDots: DotText
    private lateinit var avatar: TextView
    private var lastCount = -1
    private val chips = hbox()

    override val root: View by lazy { build() }

    private fun build(): View {
        val r = vbox()
        r.setBackgroundColor(C.bg)
        // Шапка как в Telegram: аватар, имя, статус, меню
        val head = hbox()
        head.setBackgroundColor(C.bg)
        head.setPadding(dp(14), dp(12), dp(4), dp(10))
        val av = tv(Bot.name().take(1).uppercase(), 19f, C.onAcc, true)
        avatar = av
        av.typeface = MONO
        av.gravity = Gravity.CENTER
        av.background = circle(0xFFFFFFFF.toInt())
        val avBox = android.widget.FrameLayout(act)
        avBox.addView(av, android.widget.FrameLayout.LayoutParams(dp(44), dp(44)))
        val dot = View(act)
        dot.background = circle(C.red, 2, C.bg)
        val dlp = android.widget.FrameLayout.LayoutParams(dp(13), dp(13))
        dlp.gravity = Gravity.BOTTOM or Gravity.END
        avBox.addView(dot, dlp)
        head.addView(avBox, lp(dp(44), dp(44), 0f, 0, 0, 12, 0))
        val titles = vbox()
        nameDots = DotText(act, Bot.upper(), 2.2f)
        titles.addView(nameDots, lp(WRAP, WRAP, 0f, 0, 2, 0, 4))
        subtitle = tv("", 11f, C.sub)
        subtitle.typeface = MONO
        subtitle.letterSpacing = 0.06f
        subtitle.maxLines = 1
        subtitle.ellipsize = android.text.TextUtils.TruncateAt.END
        titles.addView(subtitle)
        head.addView(titles, lp(0, WRAP, 1f))
        val more = icon(R.drawable.ic_more, C.sub) { menu() }
        head.addView(more, lp(dp(44), dp(44)))
        r.addView(head, lp())
        list.setPadding(dp(8), dp(6), dp(8), dp(12))
        scroll.addView(list)
        scroll.background = Wallpaper(C.bg)
        scroll.isVerticalScrollBarEnabled = false
        r.addView(scroll, lp(MATCH, 0, 1f))
        // Быстрые команды над полем ввода (самые частые из истории)
        val chipsScroll = android.widget.HorizontalScrollView(act)
        chipsScroll.isHorizontalScrollBarEnabled = false
        chips.setPadding(dp(8), dp(6), dp(8), dp(2))
        chipsScroll.addView(chips)
        chipsScroll.setBackgroundColor(C.bg)
        r.addView(chipsScroll, lp())
        // Поле ввода как в Telegram: «пилюля» и круглая кнопка микрофон/отправить
        val bar = hbox()
        bar.setPadding(dp(8), dp(6), dp(8), dp(8))
        bar.setBackgroundColor(C.bg)
        input = edt("сообщение_", "", true)
        input.minLines = 1
        input.maxLines = 5
        input.background = shape(C.bg, 24, C.line)
        input.setPadding(dp(16), dp(10), dp(16), dp(10))
        input.onChange { updateSend() }
        bar.addView(input, lp(0, WRAP, 1f))
        sendBtn = icon(R.drawable.ic_mic, 0xFFFFFFFF.toInt()) {
            when {
                Assistant.busy -> Assistant.cancel()
                input.text.toString().isBlank() -> mic()
                else -> send()
            }
        }
        sendBtn.background = ripple(oval(C.red), 23, 0x40FFFFFF)
        sendBtn.setOnLongClickListener { if (input.text.toString().isBlank() && !Assistant.busy) talk(); true }
        bar.addView(sendBtn, lp(dp(46), dp(46), 0f, 8, 0, 0, 0))
        r.addView(bar, lp())
        ChatStore.onChange = { render() }
        ChatStore.onStream = { msg ->
            if (msg === liveMsg) {
                liveView?.text = msg.text.ifEmpty { "…" }
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
        }
        render()
        return r
    }

    override fun onShow() { render() }

    private fun oval(color: Int): android.graphics.drawable.GradientDrawable {
        val g = android.graphics.drawable.GradientDrawable()
        g.shape = android.graphics.drawable.GradientDrawable.OVAL
        g.setColor(color)
        return g
    }

    private fun icon(res: Int, tint: Int, onClick: () -> Unit): ImageView {
        val v = ImageView(act)
        v.setImageResource(res)
        v.imageTintList = android.content.res.ColorStateList.valueOf(tint)
        v.scaleType = ImageView.ScaleType.CENTER
        v.setOnClickListener { onClick() }
        return v
    }

    private fun updateSend() {
        if (!::sendBtn.isInitialized) return
        sendBtn.setImageResource(when {
            Assistant.busy -> R.drawable.ic_stop
            input.text.toString().isBlank() -> R.drawable.ic_mic
            else -> R.drawable.ic_send
        })
    }

    private fun fillChips() {
        chips.removeAllViews()
        val freq = HashMap<String, Int>()
        for (h in History.all().take(150)) {
            val q = h.q.trim()
            if (q.length in 2..40) freq[q.lowercase()] = (freq[q.lowercase()] ?: 0) + 1
        }
        var top = freq.entries.sortedByDescending { it.value }.map { it.key }.take(6)
        if (top.size < 3) top = (top + listOf("сколько заряда", "включи фонарик", "мои команды", "история", "что ты умеешь")).distinct().take(6)
        for (q in top) {
            val label = q.replaceFirstChar { it.uppercaseChar() }
            val c = tv(label.lowercase(), 12f, C.text)
            c.typeface = MONO
            c.setPadding(dp(12), dp(7), dp(12), dp(7))
            c.background = ripple(shape(C.bg, 16, C.line), 16)
            c.setOnClickListener { Assistant.submit(label, false) }
            chips.addView(c, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
        }
    }

    private fun menu() {
        val items = listOf("История чатов", "Новый чат", "Временный чат", "Голосовой диалог")
        pick(Bot.name(), items) { i ->
            when (i) {
                0 -> openHistory()
                1 -> ChatStore.startNew(false)
                2 -> { ChatStore.startNew(true); toast("Временный чат — не сохраняется") }
                3 -> talk()
            }
        }
    }

    /** Углы «облачка» как в Telegram: острый угол со стороны отправителя. */
    private fun bubbleBg(me: Boolean): android.graphics.drawable.GradientDrawable {
        val g = android.graphics.drawable.GradientDrawable()
        g.setColor(if (me) C.me else C.card)
        val r = dp(16).toFloat(); val s = dp(5).toFloat()
        g.cornerRadii = if (me) floatArrayOf(r, r, r, r, s, s, r, r) else floatArrayOf(r, r, r, r, r, r, s, s)
        return g
    }

    private fun dayLabel(ms: Long): String {
        val f = SimpleDateFormat("yyyyMMdd", Tx.RU)
        val d = f.format(Date(ms))
        val now = System.currentTimeMillis()
        return when (d) {
            f.format(Date(now)) -> "Сегодня"
            f.format(Date(now - 86400000L)) -> "Вчера"
            else -> SimpleDateFormat("d MMMM", Tx.RU).format(Date(ms))
        }
    }

    private fun send() {
        val s = input.text.toString().trim()
        if (s.isEmpty()) return
        input.setText("")
        Assistant.submit(s, false)
    }

    private fun mic() {
        if (!Act.granted(Manifest.permission.RECORD_AUDIO)) {
            act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 11)
            return
        }
        if (!Voice.hasModel()) {
            toast("Модель распознавания не скачана (Настройки → Голос). Пробую системное распознавание…")
            systemSpeech()
            return
        }
        toast("Говорите…")
        Voice.listenOnce { text ->
            if (text.isBlank()) toast("Не расслышал") else { input.setText(text); input.setSelection(text.length) }
        }
    }

    private fun systemSpeech() {
        try {
            act.speechCb = { t -> if (t.isNotBlank()) input.setText(t) }
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Prefs.voiceLang == "en") "en-US" else "ru-RU")
            act.startActivityForResult(i, 77)
        } catch (e: Exception) {
            toast("На телефоне нет службы распознавания речи.")
        }
    }

    private fun talk() {
        if (!Act.granted(Manifest.permission.RECORD_AUDIO)) {
            act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 11)
            return
        }
        if (!Voice.hasModel()) { toast("Нужна модель распознавания: Настройки → Голос."); return }
        toast("Слушаю…")
        Assistant.talkLoop = true
        Voice.listenOnce { text -> if (text.isNotBlank()) Assistant.submit(text, true) else { Assistant.talkLoop = false; toast("Не расслышал") } }
    }

    private fun render() {
        val s = ChatStore.cur
        if (s.id != lastSession) { lastSession = s.id; shown = 60 }
        subtitle.text = if (Assistant.busy) "печатает…" else (if (s.temp) "временный чат" else "в сети") +
            (if (Ai.ready()) " · " + Ai.model().ifBlank { "ИИ: авто" }.substringAfterLast('/') else " · без ИИ")
        subtitle.text = subtitle.text.toString().uppercase()
        subtitle.setTextColor(if (Assistant.busy) C.red else C.sub)
        list.removeAllViews()
        if (::nameDots.isInitialized && nameDots.text != Bot.upper()) { nameDots.text = Bot.upper(); avatar.text = Bot.name().take(1).uppercase() }
        fillChips()
        liveMsg = null
        liveView = null
        if (s.msgs.isEmpty()) list.addView(welcome(), lp(MATCH, WRAP, 0f, 0, 8, 0, 0))
        val all = ArrayList<Msg>(s.msgs)
        val from = Math.max(0, all.size - shown)
        if (from > 0) list.addView(btn("Показать ранние ($from)") { shown += 60; render() }, lp(WRAP, WRAP, 0f, 0, 4, 0, 4))
        var lastDay = ""
        for (i in from until all.size) {
            val m = all[i]
            val day = dayLabel(m.ts)
            if (day != lastDay) {
                lastDay = day
                val d = tv(day.uppercase(), 10.5f, C.sub)
                d.typeface = MONO
                d.letterSpacing = 0.14f
                d.setPadding(dp(12), dp(4), dp(12), dp(4))
                d.background = shape(C.bg, 14, C.line)
                val dp0 = lp(WRAP, WRAP, 0f, 0, 8, 0, 6)
                dp0.gravity = Gravity.CENTER_HORIZONTAL
                list.addView(d, dp0)
            }
            val me = m.role == "user"
            val nextSame = i + 1 < all.size && all[i + 1].role == m.role && dayLabel(all[i + 1].ts) == day
            val prevSame = i > from && all[i - 1].role == m.role
            val p = lp(WRAP, WRAP, 0f, if (me) 52 else 0, if (prevSame) 1 else 6, if (me) 0 else 52, 1)
            p.gravity = if (me) Gravity.END else Gravity.START
            val v = bubble(m, !nextSame)
            list.addView(v, p)
            if (lastCount >= 0 && i >= lastCount) {
                v.alpha = 0f
                v.translationY = dp(14).toFloat()
                v.animate().alpha(1f).translationY(0f).setDuration(220).start()
            }
        }
        lastCount = all.size
        if (Assistant.busy && liveMsg == null) {
            val dots = TypingDots(act)
            dots.setPadding(dp(16), dp(12), dp(14), dp(12))
            dots.background = TailBubble(C.card, false)
            list.addView(dots, lp(WRAP, WRAP, 0f, 0, 6, 0, 0))
        }
        updateSend()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun welcome(): View {
        val c1 = vbox()
        c1.gravity = Gravity.CENTER_HORIZONTAL
        c1.setPadding(dp(20), dp(22), dp(20), dp(18))
        c1.background = shape(C.bg, 22, C.line)
        c1.addView(DotText(act, Bot.upper(), if (Bot.upper().length > 8) 3.0f else 4.2f), lp(WRAP, WRAP, 0f, 0, 4, 0, 6))
        val rd = View(act)
        rd.background = circle(C.red)
        c1.addView(rd, lp(dp(8), dp(8), 0f, 0, 2, 0, 8))
        val d = tv("Скажите «${Bot.spoken()}» или напишите команду. Большинство команд работает без интернета.", 14f, C.sub)
        d.gravity = Gravity.CENTER
        c1.addView(d, lp(MATCH, WRAP, 0f, 0, 6, 0, 14))
        val tips = listOf(
            "Отправь маме доброе утро" to "сообщение в мессенджер",
            "Каждый день в 8:00 включи музыку" to "команда по расписанию",
            "Сколько 500 долларов в рублях" to "конвертер",
            "Разбуди в 7 — на работу" to "будильник с подписью")
        for ((q, hint) in tips) {
            val row = vbox()
            row.setPadding(dp(14), dp(10), dp(14), dp(10))
            row.background = ripple(shape(C.bg, 14, C.line), 14)
            row.addView(tv(q, 14.5f, C.text, true))
            row.addView(tv(hint.uppercase(), 10.5f, C.sub).also { it.typeface = MONO; it.letterSpacing = 0.1f })
            row.setOnClickListener { input.setText(q); input.setSelection(q.length); input.requestFocus() }
            c1.addView(row, lp(MATCH, WRAP, 0f, 0, 3, 0, 3))
        }
        return c1
    }

    private fun bubble(m: Msg, tail: Boolean = true): View {
        val me = m.role == "user"
        val box = vbox()
        val txt: CharSequence = when {
            me -> m.text
            m.streaming -> m.text.ifEmpty { "…" }
            else -> {
                val c0 = m.cache
                if (c0 != null && m.cacheFor == m.text) c0 else {
                    val r = Md.render(m.text)
                    m.cache = r
                    m.cacheFor = m.text
                    r
                }
            }
        }
        val inner = vbox()
        val tb = TailBubble(if (me) C.me else 0xFF161616.toInt(), me, tail)
        inner.background = tb
        inner.setPadding(dp(12) + (if (!me) tb.tailW else 0), dp(8), dp(10) + (if (me) tb.tailW else 0), dp(5))
        val t = tv(txt, 15.5f, if (me) C.onMe else C.text)
        t.setLineSpacing(0f, 1.1f)
        inner.addView(t, lp(WRAP, WRAP))
        val time = tv(SimpleDateFormat("HH:mm", Tx.RU).format(Date(m.ts)) + (if (me) "  ✓✓" else ""), 10.5f, if (me) 0xFF6B6B6B.toInt() else C.sub)
        time.typeface = MONO
        time.alpha = 0.9f
        val tp = lp(WRAP, WRAP, 0f, 0, 1, 0, 0)
        tp.gravity = Gravity.END
        inner.addView(time, tp)
        inner.setOnLongClickListener { actions(m); true }
        t.setOnLongClickListener { actions(m); true }
        if (m.streaming) { liveMsg = m; liveView = t }
        box.addView(inner, lp(WRAP, WRAP))
        val cf = m.confirm
        if (cf != null && Router.pending === cf && !Assistant.busy) {
            val row = hbox()
            row.addView(btn("Да", true) { Assistant.confirm(true) }, lp(WRAP, WRAP, 0f, 0, 6, 8, 0))
            row.addView(btn("Нет") { Assistant.confirm(false) }, lp(WRAP, WRAP, 0f, 0, 6, 0, 0))
            box.addView(row)
        }
        if (m.fb != 0) box.addView(tv(if (m.fb > 0) "👍" else "👎", 12f, C.sub), lp(WRAP, WRAP, 0f, 4, 2, 0, 0))
        return box
    }

    private fun actions(m: Msg) {
        val items = ArrayList<String>()
        items.add("Копировать"); items.add("Озвучить"); items.add("Поделиться")
        if (m.role == "assistant") { items.add("Перегенерировать"); items.add("Уточнить"); items.add("👍 Нравится"); items.add("👎 Не нравится") }
        pick("Сообщение", items) { i ->
            when (items[i]) {
                "Копировать" -> { Act.clipSet(m.text); toast("Скопировано") }
                "Озвучить" -> Voice.say(m.text.replace(Regex("[*_`#]"), ""))
                "Поделиться" -> act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.text), "Поделиться"))
                "Перегенерировать" -> regenerate(m)
                "Уточнить" -> { input.setText("Уточни: "); input.setSelection(input.text.length); input.requestFocus() }
                "👍 Нравится" -> { m.fb = 1; ChatStore.save(ChatStore.cur); render() }
                "👎 Не нравится" -> { m.fb = -1; ChatStore.save(ChatStore.cur); render() }
            }
        }
    }

    private fun regenerate(m: Msg) {
        if (Assistant.busy) return
        val msgs = ChatStore.cur.msgs
        val idx = msgs.indexOf(m)
        if (idx <= 0) return
        var u = idx - 1
        while (u >= 0 && msgs[u].role != "user") u--
        if (u < 0) return
        val text = msgs[u].text
        while (msgs.size > u + 1) msgs.removeAt(msgs.size - 1)
        ChatStore.save(ChatStore.cur)
        Assistant.submit(text, false, false)
    }

    // ───────────── история чатов ─────────────
    private fun openHistory() {
        val r = vbox()
        val head = hbox()
        head.setPadding(dp(8), dp(12), dp(8), dp(8))
        head.addView(iconBtn("←") { act.popOverlay() })
        head.addView(tv("История чатов", 18f, C.text, true), lp(0, WRAP, 1f))
        head.addView(iconBtn("⬆") { exportAll() })
        head.addView(iconBtn("Удалить все") { confirmDlg("Удалить все сохранённые чаты?") { ChatStore.clearAll(); act.popOverlay() } })
        r.addView(head, lp())
        val search = edt("Поиск по чатам")
        r.addView(search, lp(MATCH, WRAP, 0f, 12, 0, 12, 8))
        val items = vbox()
        items.setPadding(dp(12), 0, dp(12), dp(12))
        r.addView(scroll(items), lp(MATCH, 0, 1f))
        val fmt = SimpleDateFormat("d MMM HH:mm", Tx.RU)
        fun fill() {
            items.removeAllViews()
            val q = Tx.lc(search.text.toString()).trim()
            val all = ChatStore.all().filter { s -> q.isEmpty() || Tx.lc(s.title).contains(q) || s.msgs.any { Tx.lc(it.text).contains(q) } }
            if (all.isEmpty()) items.addView(tv("Чатов нет", 14f, C.sub), lp(MATCH, WRAP, 0f, 4, 8, 0, 0))
            for (s in all) {
                val cd = card()
                cd.addView(tv((if (s.pinned) "Закреплён · " else "") + s.title, 15f, C.text, true))
                val last = s.msgs.lastOrNull()?.text?.replace("\n", " ")?.take(70) ?: ""
                cd.addView(tv(fmt.format(Date(s.ts)) + " · " + s.msgs.size + " сообщ. · " + last, 12f, C.sub))
                cd.setOnClickListener { ChatStore.open(s); act.popOverlay() }
                cd.setOnLongClickListener { sessionMenu(s) { fill() }; true }
                items.addView(cd, lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
            }
        }
        search.onChange { fill() }
        fill()
        act.pushOverlay(r)
    }

    private fun sessionMenu(s: Session, refresh: () -> Unit) {
        pick(s.title.take(30), listOf(if (s.pinned) "Открепить" else "Закрепить", "Переименовать", "Экспорт", "Удалить")) { i ->
            when (i) {
                0 -> { s.pinned = !s.pinned; ChatStore.save(s); refresh() }
                1 -> ask("Название чата", "Название", s.title) { n -> if (n.isNotBlank()) { s.title = n.trim(); ChatStore.save(s); refresh() } }
                2 -> share(ChatStore.export(s))
                3 -> confirmDlg("Удалить чат «${s.title}»?") { ChatStore.delete(s); refresh() }
            }
        }
    }

    private fun exportAll() {
        val all = ChatStore.all()
        if (all.isEmpty()) { toast("Нечего экспортировать"); return }
        share(all.joinToString("\n\n————————\n\n") { ChatStore.export(it) })
    }

    private fun share(text: String) {
        act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Экспорт"))
    }
}
