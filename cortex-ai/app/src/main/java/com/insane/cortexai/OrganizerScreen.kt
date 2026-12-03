package com.insane.cortexai

import android.view.View

/** Вкладка «Дела»: напоминания, списки (покупки / дела / заметки) и память. */
class OrganizerScreen(val act: MainActivity) : Screen(act) {
    private val body = vbox()
    override val root: View by lazy { build() }

    override fun onShow() { fill() }

    private fun build(): View {
        val r = vbox()
        r.setBackgroundColor(C.bg)
        val head = hbox()
        head.setPadding(dp(18), dp(14), dp(12), dp(12))
        head.setBackgroundColor(C.bg)
        val hcol = vbox()
        hcol.addView(DotText(act, "ДЕЛА", 2.4f), lp(WRAP, WRAP, 0f, 0, 2, 0, 6))
        hcol.addView(tv("НАПОМИНАНИЯ, СПИСКИ И ЗАМЕТКИ", 11.5f, C.sub).also { it.typeface = MONO; it.letterSpacing = 0.08f })
        head.addView(hcol, lp(0, WRAP, 1f))
        r.addView(head, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        body.setPadding(dp(12), 0, dp(12), dp(16))
        r.addView(scroll(body), lp(MATCH, 0, 1f))
        return r
    }

    private fun fill() {
        body.removeAllViews()
        reminders()
        for (k in listOf("shop", "todo", "notes")) listCard(k)
        memory()
    }

    private fun gap(v: View) { body.addView(v, lp(MATCH, WRAP, 0f, 0, 0, 0, 10)) }

    private fun reminders() {
        val c1 = card("НАПОМИНАНИЯ")
        val add = edt("Например: через 10 минут достать курицу")
        val row = hbox()
        row.addView(add, lp(0, WRAP, 1f))
        row.addView(btn("Добавить", true) {
            val s = add.text.toString().trim()
            if (s.isNotEmpty()) {
                val r = Router.route("напомни $s")
                toast(r?.text ?: "Не получилось")
                fill()
            }
        }, lp(WRAP, WRAP, 0f, 6, 0, 0, 0))
        c1.addView(row, lp(MATCH, WRAP, 0f, 0, 0, 0, 6))
        val l = Reminders.active()
        if (l.isEmpty()) c1.addView(tv("Активных напоминаний нет", 13f, C.sub))
        for (r in l) {
            val line = hbox()
            val col = vbox()
            col.addView(tv(r.text, 14f))
            col.addView(tv(Reminders.fmt(r.at) + (if (r.repeat == 1) " · каждый день" else if (r.repeat == 2) " · каждую неделю" else ""), 12f, C.sub))
            line.addView(col, lp(0, WRAP, 1f))
            line.addView(iconBtn("✓") { Reminders.done(r.id); fill() })
            line.addView(iconBtn("⏱") { moveMenu(r) })
            line.addView(iconBtn("✎") { ask("Текст напоминания", "Текст", r.text) { t -> if (t.isNotBlank()) { Reminders.update(r.id, t.trim(), r.at, r.repeat); fill() } } })
            line.addView(iconBtn("Удалить") { Reminders.remove(r.id); fill() })
            c1.addView(line, lp(MATCH, WRAP, 0f, 0, 4, 0, 4))
        }
        gap(c1)
    }

    private fun moveMenu(r: Rem) {
        pick("Отложить / перенести", listOf("На 5 минут", "На 30 минут", "На 1 час", "На завтра, 9:00", "Своё время…")) { i ->
            val now = System.currentTimeMillis()
            when (i) {
                0 -> Reminders.update(r.id, r.text, now + 5 * 60000L, r.repeat)
                1 -> Reminders.update(r.id, r.text, now + 30 * 60000L, r.repeat)
                2 -> Reminders.update(r.id, r.text, now + 3600000L, r.repeat)
                3 -> Reminders.update(r.id, r.text, Tx.whenOf("завтра в 9:00") ?: (now + 86400000L), r.repeat)
                else -> ask("Когда?", "через 20 минут / завтра в 8:00") { s ->
                    val at = Tx.whenOf(Tx.numbers(Tx.lc(s)))
                    if (at == null) toast("Не понял время") else { Reminders.update(r.id, r.text, at, r.repeat); fill() }
                }
            }
            fill()
        }
    }

    private fun listCard(k: String) {
        val title = when (k) { "shop" -> "СПИСОК ПОКУПОК"; "todo" -> "СПИСОК ДЕЛ"; else -> "ЗАМЕТКИ" }
        val c1 = card(title)
        val items = Store.list(k)
        if (items.isEmpty()) c1.addView(tv("Пусто", 13f, C.sub))
        for ((i, s) in items.withIndex()) {
            val line = hbox()
            line.addView(tv("${i + 1}. $s", 14f), lp(0, WRAP, 1f))
            line.addView(iconBtn("✕") { val l = Store.list(k); if (i < l.size) { l.removeAt(i); Store.saveList(k, l); fill() } })
            c1.addView(line)
        }
        val add = edt("Добавить (до 30 записей)")
        val row = hbox()
        row.addView(add, lp(0, WRAP, 1f))
        row.addView(btn("Добавить", true) {
            val t = add.text.toString().trim()
            val l = Store.list(k)
            if (t.isNotEmpty()) {
                if (l.size >= 30) toast("Лимит: 30 записей") else { l.add(Tx.cap(t)); Store.saveList(k, l); fill() }
            }
        }, lp(WRAP, WRAP, 0f, 6, 0, 0, 0))
        c1.addView(row, lp(MATCH, WRAP, 0f, 0, 8, 0, 0))
        if (items.isNotEmpty()) c1.addView(btn("Очистить") { confirmDlg("Очистить список?") { Store.saveList(k, emptyList()); fill() } }, lp(WRAP, WRAP, 0f, 0, 8, 0, 0))
        gap(c1)
    }

    private fun memory() {
        val c1 = card("ПАМЯТЬ ASSISTANT")
        c1.addView(tv("Факты о вас. ИИ учитывает их в ответах. Пароли и коды не сохраняются.", 12f, C.sub), lp(MATCH, WRAP, 0f, 0, 0, 0, 6))
        val facts = Store.facts()
        if (facts.isEmpty()) c1.addView(tv("Пока пусто. Скажите: «Запомни, что …»", 13f, C.sub))
        for ((i, f) in facts.withIndex()) {
            val line = hbox()
            line.addView(tv("• $f", 14f), lp(0, WRAP, 1f))
            line.addView(iconBtn("✕") { val l = Store.facts(); if (i < l.size) { l.removeAt(i); Store.saveFacts(l); fill() } })
            c1.addView(line)
        }
        val add = edt("Новый факт")
        val row = hbox()
        row.addView(add, lp(0, WRAP, 1f))
        row.addView(btn("Добавить", true) {
            val t = add.text.toString().trim()
            if (t.isNotEmpty()) {
                val r = Router.route("запомни $t")
                toast(r?.text ?: "Не сохранено")
                fill()
            }
        }, lp(WRAP, WRAP, 0f, 6, 0, 0, 0))
        c1.addView(row, lp(MATCH, WRAP, 0f, 0, 8, 0, 0))
        if (facts.isNotEmpty()) c1.addView(btn("Очистить память") { confirmDlg("Забыть всё, что я о вас помню?") { Store.saveFacts(emptyList()); fill() } }, lp(WRAP, WRAP, 0f, 0, 8, 0, 0))
        gap(c1)
    }
}
