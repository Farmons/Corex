package com.insane.cortexai

import android.Manifest
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date

class ChatScreen(val act: MainActivity) : Screen(act) {
    private val list = vbox()
    private val scroll = ScrollView(act)
    private lateinit var input: EditText
    private lateinit var sendBtn: TextView
    private lateinit var subtitle: TextView
    private var shown = 60
    private var lastSession = ""
    private var liveMsg: Msg? = null
    private var liveView: TextView? = null

    override val root: View by lazy { build() }

    private fun build(): View {
        val r = vbox()
        r.setBackgroundColor(C.bg)
        val head = hbox()
        head.setPadding(dp(16), dp(10), dp(6), dp(6))
        val titles = vbox()
        val ttl = tv("", 22f, C.text, true)
        val ss = android.text.SpannableString("CORTEX AI")
        ss.setSpan(android.text.style.ForegroundColorSpan(C.acc), 7, 9, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        ttl.text = ss
        titles.addView(ttl)
        subtitle = tv("", 12f, C.sub)
        titles.addView(subtitle)
        head.addView(titles, lp(0, WRAP, 1f))
        head.addView(iconBtn("🕘") { openHistory() })
        head.addView(iconBtn("＋") { ChatStore.startNew(false) })
        head.addView(iconBtn("👻") { ChatStore.startNew(true); toast("Временный чат — не сохраняется") })
        r.addView(head, lp())
        list.setPadding(dp(12), dp(4), dp(12), dp(12))
        scroll.addView(list)
        r.addView(scroll, lp(MATCH, 0, 1f))
        val bar = hbox()
        bar.setPadding(dp(10), dp(8), dp(10), dp(10))
        bar.setBackgroundColor(C.card)
        input = edt("Команда или вопрос…", "", true)
        input.minLines = 1
        input.maxLines = 4
        bar.addView(input, lp(0, WRAP, 1f))
        bar.addView(iconBtn("🎤") { mic() })
        bar.addView(iconBtn("🗣") { talk() })
        sendBtn = btn("➤", true) { if (Assistant.busy) Assistant.cancel() else send() }
        bar.addView(sendBtn, lp(WRAP, WRAP, 0f, 4, 0, 0, 0))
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
        subtitle.text = (if (s.temp) "👻 временный чат · " else "") +
            (if (Ai.ready()) "ИИ: " + Ai.model().ifBlank { "модель выберется сама" } + (if (Prefs.tokLast.isNotBlank()) " · " + Prefs.tokLast else "") else "ИИ не настроен · локальные команды работают")
        list.removeAllViews()
        liveMsg = null
        liveView = null
        if (s.msgs.isEmpty()) list.addView(welcome(), lp(MATCH, WRAP, 0f, 0, 8, 0, 0))
        val all = ArrayList<Msg>(s.msgs)
        val from = Math.max(0, all.size - shown)
        if (from > 0) list.addView(btn("Показать ранние ($from)") { shown += 60; render() }, lp(WRAP, WRAP, 0f, 0, 4, 0, 4))
        for (i in from until all.size) {
            val m = all[i]
            val me = m.role == "user"
            val p = lp(WRAP, WRAP, 0f, if (me) 40 else 0, 5, if (me) 0 else 40, 5)
            p.gravity = if (me) Gravity.END else Gravity.START
            list.addView(bubble(m), p)
        }
        if (Assistant.busy && liveMsg == null) list.addView(tv("⏳ Работаю…", 13f, C.sub), lp(WRAP, WRAP, 0f, 4, 6, 0, 0))
        sendBtn.text = if (Assistant.busy) "■" else "➤"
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
        val t = tv(txt, 15f)
        t.setPadding(dp(14), dp(10), dp(14), dp(10))
        t.background = if (me) grad(18) else shape(C.card, 18, C.line)
        t.setOnLongClickListener { actions(m); true }
        if (m.streaming) { liveMsg = m; liveView = t }
        box.addView(t, lp(WRAP, WRAP))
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
        head.addView(iconBtn("🗑") { confirmDlg("Удалить все сохранённые чаты?") { ChatStore.clearAll(); act.popOverlay() } })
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
                cd.addView(tv((if (s.pinned) "📌 " else "") + s.title, 15f, C.text, true))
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
