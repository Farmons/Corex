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

    override val root: View by lazy { build() }

    private fun build(): View {
        val r = vbox()
        r.setBackgroundColor(C.bg)
        // Шапка как в Telegram: аватар, имя, статус, меню
        val head = hbox()
        head.setBackgroundColor(C.card)
        head.setPadding(dp(14), dp(10), dp(4), dp(10))
        val av = tv("C", 18f, C.onAcc, true)
        av.gravity = Gravity.CENTER
        av.background = oval(C.accDeep)
        head.addView(av, lp(dp(42), dp(42), 0f, 0, 0, 12, 0))
        val titles = vbox()
        titles.addView(tv("Cortex", 17f, C.text, true))
        subtitle = tv("", 13f, C.sub)
        subtitle.maxLines = 1
        subtitle.ellipsize = android.text.TextUtils.TruncateAt.END
        titles.addView(subtitle)
        head.addView(titles, lp(0, WRAP, 1f))
        val more = icon(R.drawable.ic_more, C.sub) { menu() }
        head.addView(more, lp(dp(44), dp(44)))
        r.addView(head, lp())
        list.setPadding(dp(8), dp(4), dp(8), dp(10))
        scroll.addView(list)
        r.addView(scroll, lp(MATCH, 0, 1f))
        // Поле ввода как в Telegram: «пилюля» и круглая кнопка микрофон/отправить
        val bar = hbox()
        bar.setPadding(dp(8), dp(6), dp(8), dp(8))
        bar.setBackgroundColor(C.card)
        input = edt("Сообщение", "", true)
        input.minLines = 1
        input.maxLines = 5
        input.background = shape(C.accBg, 22)
        input.setPadding(dp(16), dp(10), dp(16), dp(10))
        input.onChange { updateSend() }
        bar.addView(input, lp(0, WRAP, 1f))
        sendBtn = icon(R.drawable.ic_mic, C.onAcc) {
            when {
                Assistant.busy -> Assistant.cancel()
                input.text.toString().isBlank() -> mic()
                else -> send()
            }
        }
        sendBtn.background = oval(C.accDeep)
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

    private fun menu() {
        val items = listOf("История чатов", "Новый чат", "Временный чат", "Голосовой диалог")
        pick("Cortex", items) { i ->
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
        subtitle.setTextColor(if (Assistant.busy) C.acc else C.sub)
        list.removeAllViews()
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
                val d = tv(day, 12f, C.text, true)
                d.setPadding(dp(10), dp(3), dp(10), dp(3))
                d.background = shape(0x99222226.toInt(), 12)
                val dp0 = lp(WRAP, WRAP, 0f, 0, 8, 0, 6)
                dp0.gravity = Gravity.CENTER_HORIZONTAL
                list.addView(d, dp0)
            }
            val me = m.role == "user"
            val p = lp(WRAP, WRAP, 0f, if (me) 56 else 0, 2, if (me) 0 else 56, 2)
            p.gravity = if (me) Gravity.END else Gravity.START
            list.addView(bubble(m), p)
        }
        if (Assistant.busy && liveMsg == null) {
            val t = tv("печатает…", 13f, C.sub)
            t.setPadding(dp(14), dp(8), dp(14), dp(8))
            t.background = bubbleBg(false)
            list.addView(t, lp(WRAP, WRAP, 0f, 0, 4, 0, 0))
        }
        updateSend()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun welcome(): View {
        val c1 = card("С ЧЕГО НАЧАТЬ")
        c1.addView(tv("Пишите или говорите команды — выполню сам, без интернета. Для вопросов и сложных задач подключите ИИ в настройках.", 13f, C.sub), lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
        for (s in listOf("Сколько заряда?", "Включи фонарик", "Напомни через 10 минут проверить плиту", "Добавь молоко и хлеб в список покупок", "Что ты умеешь?")) {
            val b = btn(s) { Assistant.submit(s, false) }
            c1.addView(b, lp(WRAP, WRAP, 0f, 0, 3, 0, 3))
        }
        return c1
    }

    private fun bubble(m: Msg): View {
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
        inner.setPadding(dp(12), dp(7), dp(10), dp(5))
        inner.background = bubbleBg(me)
        val t = tv(txt, 15.5f)
        t.setLineSpacing(0f, 1.1f)
        inner.addView(t, lp(WRAP, WRAP))
        val time = tv(SimpleDateFormat("HH:mm", Tx.RU).format(Date(m.ts)) + (if (me) "  ✓✓" else ""), 11f, if (me) 0xFFB9A8F0.toInt() else C.sub)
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
