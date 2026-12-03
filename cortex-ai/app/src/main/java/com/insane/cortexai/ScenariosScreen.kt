package com.insane.cortexai

import android.app.AlertDialog
import android.content.Intent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

class ScenariosScreen(val act: MainActivity) : Screen(act) {
    private val list = vbox()
    override val root: View by lazy { build() }

    override fun onShow() { fill() }

    private fun build(): View {
        val r = vbox()
        r.setBackgroundColor(C.bg)
        val head = hbox()
        head.setPadding(dp(18), dp(14), dp(12), dp(12))
        head.setBackgroundColor(C.bg)
        val hcol = vbox()
        hcol.addView(DotText(act, "КОМАНДЫ", 2.4f), lp(WRAP, WRAP, 0f, 0, 2, 0, 6))
        hcol.addView(tv("СВОИ ФРАЗЫ, РАСПИСАНИЕ И ИСТОРИЯ", 11.5f, C.sub).also { it.typeface = MONO; it.letterSpacing = 0.08f })
        head.addView(hcol, lp(0, WRAP, 1f))
        head.addView(btn("Новый", true) { newScenario() }, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
        r.addView(head, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        val tools = hbox()
        tools.setPadding(dp(12), 0, dp(12), dp(8))
        tools.addView(btn("Импорт JSON") { importJson() }, lp(WRAP, WRAP, 0f, 0, 0, 8, 0))
        tools.addView(btn("Черновик от ИИ") { aiDraft() })
        r.addView(tools, lp())
        list.setPadding(dp(12), 0, dp(12), dp(16))
        r.addView(scroll(list), lp(MATCH, 0, 1f))
        return r
    }

    private fun isAlias(s: Scn): Boolean = s.steps.size == 1 && (s.steps[0].t == "cmd" || s.steps[0].t == "reply") && s.phrases.isNotEmpty()

    /** Карточка «Мои голосовые команды»: фраза → что выполнить. */
    private fun commandsCard(all: MutableList<Scn>) {
        val cd = card("МОИ ГОЛОСОВЫЕ КОМАНДЫ")
        val mine = all.filter { isAlias(it) }
        if (mine.isEmpty()) {
            cd.addView(tv("Пока нет. Скажите: «${Bot.spoken()}, когда я говорю доброе утро, отправь маме доброе утро и хорошего дня» — или нажмите кнопку ниже.", 13f, C.sub),
                lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
        }
        for (s in mine) {
            val row = hbox()
            val txt = vbox()
            txt.addView(tv("«" + s.phrases.joinToString("», «") + "»", 15f, C.text, true))
            txt.addView(tv((if (s.steps[0].t == "reply") "отвечу: " else "→ ") + s.steps[0].a, 13f, C.acc))
            row.addView(txt, lp(0, WRAP, 1f))
            row.addView(btn("Запустить") { run(s) }, lp(WRAP, WRAP, 0f, 6, 0, 0, 0))
            row.addView(btn("Изменить") {
                ask("Что выполнять на «${s.phrases[0]}»", "Например: отправь маме доброе утро", s.steps[0].a) { c ->
                    if (c.isBlank()) return@ask
                    s.steps[0].a = c.trim(); Scenarios.save(all); fill()
                }
            }, lp(WRAP, WRAP, 0f, 6, 0, 0, 0))
            row.addView(btn("Удалить") { confirmDlg("Удалить команду «${s.phrases[0]}»?") { all.remove(s); Scenarios.save(all); fill() } },
                lp(WRAP, WRAP, 0f, 6, 0, 0, 0))
            cd.addView(row, lp(MATCH, WRAP, 0f, 0, 4, 0, 8))
        }
        cd.addView(btn("Добавить команду", true) { addCommand() })
        list.addView(cd, lp(MATCH, WRAP, 0f, 0, 0, 0, 12))
    }

    /** Карточка «Команды по времени». */
    private fun timedCard() {
        val cd = card("КОМАНДЫ ПО ВРЕМЕНИ")
        val l = Reminders.timed()
        if (l.isEmpty()) cd.addView(tv("Пока нет. Скажите: «${Bot.spoken()}, каждый день в 8:00 отправь маме доброе утро» — или нажмите кнопку ниже.", 13f, C.sub),
            lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
        for (r in l) {
            val row = hbox()
            val txt = vbox()
            val rep = if (r.repeat == 1) "каждый день" else if (r.repeat == 2) "каждую неделю" else Reminders.fmt(r.at)
            txt.addView(tv(Reminders.clock(r.at) + "  · " + rep, 15f, C.text, true))
            txt.addView(tv("→ " + r.text.removePrefix(Reminders.CMD), 13f, C.acc))
            row.addView(txt, lp(0, WRAP, 1f))
            row.addView(btn("Удалить") { confirmDlg("Удалить команду на ${Reminders.clock(r.at)}?") { Reminders.remove(r.id); fill() } },
                lp(WRAP, WRAP, 0f, 6, 0, 0, 0))
            cd.addView(row, lp(MATCH, WRAP, 0f, 0, 4, 0, 8))
        }
        cd.addView(btn("Добавить по времени", true) { addTimed() })
        list.addView(cd, lp(MATCH, WRAP, 0f, 0, 0, 0, 12))
    }

    private fun addTimed() {
        ask("Во сколько (каждый день)", "08:00") { tm ->
            val m = Regex("^\\s*(\\d{1,2})(?:[:.\\s](\\d{2}))?\\s*$").find(tm)
            val h = m?.groupValues?.get(1)?.toIntOrNull()
            val mi = m?.groupValues?.get(2)?.toIntOrNull() ?: 0
            if (h == null || h > 23 || mi > 59) { toast("Время в формате 08:00"); return@ask }
            ask("Что сделать в ${"%02d:%02d".format(h, mi)}", "Например: отправь маме доброе утро и хорошего дня") { c ->
                if (c.isBlank()) return@ask
                val err = Reminders.add(Reminders.CMD + c.trim(), Reminders.nextAt(h, mi), 1)
                if (err != null) toast(err) else { toast("Готово: каждый день в ${"%02d:%02d".format(h, mi)}"); fill() }
            }
        }
    }

    /** Карточка «История команд». */
    private fun historyCard() {
        val cd = card("ИСТОРИЯ КОМАНД")
        val h = History.all().take(30)
        if (h.isEmpty()) cd.addView(tv("Здесь появятся ваши команды с временем и ответом.", 13f, C.sub))
        for (it in h) {
            val v = vbox()
            v.addView(tv(History.time(it.at), 11f, C.sub))
            v.addView(tv(it.q, 14f, C.text, true))
            if (it.r.isNotBlank()) v.addView(tv(it.r.take(140), 12f, C.sub))
            cd.addView(v, lp(MATCH, WRAP, 0f, 0, 4, 0, 8))
        }
        if (h.isNotEmpty()) cd.addView(btn("Очистить историю") { confirmDlg("Очистить историю команд?") { History.clear(); fill() } })
        list.addView(cd, lp(MATCH, WRAP, 0f, 0, 12, 0, 0))
    }

    private fun addCommand() {
        ask("Фраза, которую вы скажете", "Например: доброе утро") { ph ->
            val p = Tx.numbers(Tx.lc(ph)).trim().trim('.', '!', '?', ',')
            if (p.isBlank()) return@ask
            ask("Что сделать на «$p»", "Например: отправь маме доброе утро и хорошего дня") { c ->
                if (c.isBlank()) return@ask
                val all = Scenarios.load()
                all.removeAll { sc -> sc.phrases.any { Tx.numbers(Tx.lc(it)).trim() == p } }
                if (all.size >= Scenarios.MAX_SCN) { toast("Лимит сценариев: ${Scenarios.MAX_SCN}"); return@ask }
                all.add(Scn(p.replaceFirstChar { it.uppercaseChar() }, mutableListOf(p), mutableListOf(Step("cmd", c.trim()))))
                Scenarios.save(all)
                fill()
                toast("Готово: «${Bot.spoken()}, $p»")
            }
        }
    }

    private fun fill() {
        list.removeAllViews()
        val all0 = Scenarios.load()
        commandsCard(all0)
        timedCard()
        val all = all0
        if (all.none { !isAlias(it) }) {
            val c1 = card("СЦЕНАРИИ")
            c1.addView(tv("Сценарий — это цепочка шагов: открыть приложение, нажать, ввести, свайпнуть, подождать, условие «если на экране есть…», повтор. " +
                "Запускается кнопкой «Запустить» или голосом: «Запусти сценарий <название>» либо вашей фразой. Нужна служба «CORTEX» в спец. возможностях.", 13f, C.sub))
            list.addView(c1, lp())
            historyCard()
            return
        }
        for (s in all) {
            if (isAlias(s)) continue
            val cd = card()
            cd.addView(tv(s.name + (if (s.draft) "  · черновик" else ""), 16f, C.text, true))
            val ph = if (s.phrases.isEmpty()) "без голосовой фразы" else "«" + s.phrases.joinToString("», «") + "»"
            cd.addView(tv("${s.steps.size} шагов · $ph", 12f, C.sub), lp(MATCH, WRAP, 0f, 0, 2, 0, 8))
            val row = hbox()
            row.addView(btn("Запустить", true) { run(s) }, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
            row.addView(btn("Править") { edit(all, s) }, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
            row.addView(btn("Копия") { copy(all, s) }, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
            row.addView(btn("Удалить") { confirmDlg("Удалить сценарий «${s.name}»?") { all.remove(s); Scenarios.save(all); fill() } })
            cd.addView(row)
            list.addView(cd, lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
        }
        historyCard()
    }

    private fun run(s: Scn) {
        act.show(0)
        Assistant.submit("Запусти сценарий " + s.name, false)
    }

    private fun copy(all: MutableList<Scn>, s: Scn) {
        if (all.size >= Scenarios.MAX_SCN) { toast("Лимит сценариев: ${Scenarios.MAX_SCN}"); return }
        val n = Scenarios.fromJson(Scenarios.toJson(s))
        n.name = s.name + " (копия)"
        n.phrases.clear()
        all.add(n)
        Scenarios.save(all)
        fill()
    }

    private fun newScenario() {
        val all = Scenarios.load()
        if (all.size >= Scenarios.MAX_SCN) { toast("Лимит сценариев: ${Scenarios.MAX_SCN}"); return }
        ask("Название сценария", "Например: Утро") { n ->
            if (n.isBlank()) return@ask
            val s = Scn(n.trim())
            all.add(s)
            Scenarios.save(all)
            fill()
            edit(all, s)
        }
    }

    private fun importJson() {
        ask("Вставьте JSON сценария", "{ \"name\": … }", "", true) { txt ->
            try {
                val all = Scenarios.load()
                val t = txt.trim()
                val items = ArrayList<Scn>()
                if (t.startsWith("[")) {
                    val a = JSONArray(t)
                    for (i in 0 until a.length()) items.add(Scenarios.fromJson(a.getJSONObject(i)))
                } else items.add(Scenarios.fromJson(JSONObject(t)))
                var added = 0
                for (s in items) if (all.size < Scenarios.MAX_SCN) { all.add(s); added++ }
                Scenarios.save(all)
                toast("Импортировано: $added")
                fill()
            } catch (e: Exception) { toast("Не удалось разобрать JSON") }
        }
    }

    private fun aiDraft() {
        if (!Ai.ready()) { toast("Сначала настройте ИИ (Настройки → ИИ)"); return }
        ask("Что должен делать сценарий?", "Например: открой YouTube, найди «музыка для работы» и нажми первый ролик", "", true) { req ->
            if (req.isBlank()) return@ask
            toast("ИИ составляет сценарий…")
            bg {
                try {
                    val s = Scenarios.draftFromAi(req)
                    ui {
                        val all = Scenarios.load()
                        if (all.size >= Scenarios.MAX_SCN) { toast("Лимит сценариев"); return@ui }
                        all.add(s)
                        Scenarios.save(all)
                        fill()
                        toast("Черновик добавлен — проверьте шаги")
                    }
                } catch (e: Exception) { ui { toast("Ошибка: " + (e.message ?: "")) } }
            }
        }
    }

    // ───────────── редактор ─────────────
    private fun edit(all: MutableList<Scn>, s: Scn) {
        val r = vbox()
        val head = hbox()
        head.setPadding(dp(8), dp(12), dp(12), dp(8))
        head.addView(iconBtn("←") { Scenarios.save(all); act.popOverlay(); fill() })
        head.addView(tv("Редактор", 18f, C.text, true), lp(0, WRAP, 1f))
        head.addView(btn("Проверить") { validate(s) }, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
        head.addView(btn("Сохранить", true) { Scenarios.save(all); toast("Сохранено") })
        r.addView(head, lp())

        val body = vbox()
        body.setPadding(dp(12), 0, dp(12), dp(24))
        val nameEdit = edt("Название", s.name)
        nameEdit.onChange { s.name = it }
        body.addView(tv("Название", 12f, C.sub), lp(MATCH, WRAP, 0f, 0, 4, 0, 4))
        body.addView(nameEdit, lp())
        val phr = edt("Голосовые фразы через запятую (до ${Scenarios.MAX_PHRASES})", s.phrases.joinToString(", "))
        phr.onChange { v -> s.phrases = v.split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(Scenarios.MAX_PHRASES).toMutableList() }
        body.addView(tv("Голосовые фразы", 12f, C.sub), lp(MATCH, WRAP, 0f, 0, 10, 0, 4))
        body.addView(phr, lp())
        val search = edt("Поиск по шагам")
        body.addView(tv("Шаги (${Scenarios.MAX_STEPS} максимум)", 12f, C.sub), lp(MATCH, WRAP, 0f, 0, 12, 0, 4))
        body.addView(search, lp())
        val steps = vbox()
        steps.setPadding(0, dp(8), 0, 0)
        body.addView(steps, lp())
        body.addView(btn("Добавить шаг", true) {
            if (s.steps.size >= Scenarios.MAX_STEPS) toast("Максимум ${Scenarios.MAX_STEPS} шагов")
            else stepDialog(null) { st -> s.steps.add(st); render(s, steps, search) }
        }, lp(MATCH, WRAP, 0f, 0, 8, 0, 8))
        body.addView(btn("Экспорт JSON (в буфер обмена)") {
            Act.clipSet(Scenarios.toJson(s).toString(2))
            toast("JSON скопирован")
        }, lp())
        search.onChange { render(s, steps, search) }
        render(s, steps, search)
        r.addView(scroll(body), lp(MATCH, 0, 1f))
        act.pushOverlay(r)
    }

    private fun validate(s: Scn) {
        val e = Scenarios.validate(s)
        AlertDialog.Builder(act, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle(if (e.isEmpty()) "Всё в порядке" else "Нужно исправить")
            .setMessage(if (e.isEmpty()) "Ошибок не найдено." else e.joinToString("\n")).setPositiveButton("OK", null).show()
    }

    private fun render(s: Scn, steps: LinearLayout, search: EditText) {
        steps.removeAllViews()
        val q = Tx.lc(search.text.toString()).trim()
        var depth = 0
        for ((i, st) in s.steps.withIndex()) {
            if (st.t == "else" || st.t == "endif" || st.t == "endrepeat") depth = Math.max(0, depth - (if (st.t == "else") 1 else 1))
            val d = Scenarios.describe(st)
            val shown = q.isEmpty() || Tx.lc(d).contains(q)
            if (shown) {
                val row = hbox()
                row.setPadding(dp(10 + depth * 14), dp(6), dp(6), dp(6))
                row.background = shape(C.card, 12, C.line)
                row.addView(tv("${i + 1}. $d", 13f), lp(0, WRAP, 1f))
                row.addView(iconBtn("↑") { if (i > 0) { val x = s.steps.removeAt(i); s.steps.add(i - 1, x); render(s, steps, search) } })
                row.addView(iconBtn("↓") { if (i < s.steps.size - 1) { val x = s.steps.removeAt(i); s.steps.add(i + 1, x); render(s, steps, search) } })
                row.addView(iconBtn("✎") { stepDialog(st) { n -> s.steps[i] = n; render(s, steps, search) } })
                row.addView(iconBtn("⧉") {
                    if (s.steps.size < Scenarios.MAX_STEPS) { s.steps.add(i + 1, Step(st.t, st.a, st.b, st.n)); render(s, steps, search) }
                    else toast("Максимум ${Scenarios.MAX_STEPS} шагов")
                })
                row.addView(iconBtn("Удалить") { s.steps.removeAt(i); render(s, steps, search) })
                steps.addView(row, lp(MATCH, WRAP, 0f, 0, 0, 0, 6))
            }
            if (st.t == "if" || st.t == "repeat" || st.t == "else") depth++
        }
        if (s.steps.isEmpty()) steps.addView(tv("Шагов пока нет", 13f, C.sub))
    }

    private fun stepDialog(init: Step?, ok: (Step) -> Unit) {
        pick("Тип шага", Scenarios.TYPES.map { it.second }) { i ->
            val t = Scenarios.TYPES[i].first
            params(t, if (init != null && init.t == t) init else null, ok)
        }
    }

    private fun params(t: String, init: Step?, ok: (Step) -> Unit) {
        if (t == "else" || t == "endif" || t == "endrepeat") { ok(Step(t)); return }
        val box = vbox()
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val hint = when (t) {
            "cmd" -> "Команда, как вы бы её сказали: отправь маме доброе утро"
            "reply" -> "Что ответить: отлично, а у тебя?"
            "open" -> "Название приложения"
            "tap" -> "Подпись элемента на экране"
            "point" -> "Координаты: 50%,80% или 540,1800"
            "type" -> "Текст (можно {time}, {date}, {переменная})"
            "swipe" -> "вверх / вниз / влево / вправо"
            "wait", "if" -> "Текст на экране"
            "run" -> "Название другого сценария"
            else -> "Имя переменной"
        }
        val a = edt(hint, init?.a ?: "")
        val b = edt("Значение", init?.b ?: "")
        val n = edt(if (t == "wait") "Секунд (1–12)" else if (t == "pause") "Секунд (1–30)" else "Раз (1–10)",
            (init?.n ?: (if (t == "wait") 8 else if (t == "pause") 2 else 3)).toString())
        n.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        when (t) {
            "pause", "repeat" -> box.addView(n, lp())
            "wait" -> { box.addView(a, lp(MATCH, WRAP, 0f, 0, 0, 0, 8)); box.addView(n, lp()) }
            "var" -> { box.addView(a, lp(MATCH, WRAP, 0f, 0, 0, 0, 8)); box.addView(b, lp()) }
            else -> box.addView(a, lp())
        }
        AlertDialog.Builder(act, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle(Scenarios.typeName(t)).setView(box)
            .setPositiveButton("OK") { _, _ -> ok(Step(t, a.text.toString().trim(), b.text.toString().trim(), n.text.toString().toIntOrNull() ?: 0)) }
            .setNegativeButton("Отмена", null).show()
    }
}
