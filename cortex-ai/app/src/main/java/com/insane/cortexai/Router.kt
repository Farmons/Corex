package com.insane.cortexai

import android.Manifest
import android.content.Intent
import android.provider.AlarmClock
import android.view.KeyEvent
import java.util.Calendar

class Reply(val text: String, val confirm: Confirm? = null, val ai: String? = null)

/** Локальные команды: выполняются самим приложением, без ИИ и без интернета. */
object Router {
    @Volatile var pending: Confirm? = null

    private val YES = setOf("да", "ага", "угу", "конечно", "подтверждаю", "давай", "ок", "окей", "отправляй", "отправь",
        "выполняй", "yes", "ok", "okay", "верно", "точно", "хорошо")
    private val NO = setOf("нет", "не надо", "не нужно", "отмена", "отмени", "стоп", "no", "cancel", "неа")
    private val SECRET = rx("парол|пин-?код|cvv|токен|api.?key|секретн|одноразов|код из смс|номер карт")
    private const val LISTRX = "(покупок|покупки|продуктов|продукты|дел|задач|заметок|заметки)"

    private fun String.has(vararg s: String): Boolean = s.any { this.contains(it) }
    private fun String.hasW(vararg w: String): Boolean {
        val set = this.split(' ').toSet()
        return w.any { it in set }
    }

    /** Только свои команды пользователя (фразы и ответы со вкладки «Команды») — для полного ИИ-режима. */
    fun ownCommand(text0: String): Reply? {
        val t = Tx.numbers(Tx.lc(text0.trim()).replace(rx("[\"«»“”!?;,]"), " ").replace(rx("\\s+"), " ").trim()).trim(' ', '.')
        if (t.isEmpty()) return null
        pendingAnswer(t)?.let { return it }
        // Свои команды + простые однозначные команды (музыка, громкость, фонарик, время, будильник, калькулятор) — мгновенно, без ИИ
        return tryAlias(t) ?: tryScenario(t) ?: tryMedia(t) ?: tryVolume(t) ?: tryTorch(t) ?: tryTime(t) ?: tryInfo(t) ?: tryCalc(t) ?: tryOpenFast(t)
    }

    /** «Открой ютуб» — если приложение точно нашлось без ИИ, открываем мгновенно (составные просьбы остаются ИИ). */
    private fun tryOpenFast(t: String): Reply? {
        val m = rx("^(?:открой|запусти|открыть|зайди в)\\s+(?:приложение\\s+)?(.+)$").find(t) ?: return null
        val q = m.groupValues[1].trim()
        if (rx("(?:^|\\s)(?:и|а|затем|потом|после|чтобы|где|там)(?:\\s|$)|чат|переписк|диалог|сайт|ссылк|настройк|файл|фото|видео|канал|групп").containsMatchIn(q)) return null
        if (q.split(' ').size > 4) return null
        val a = Act.findAppLocal(pron(q)) ?: return null
        return Reply(Act.openApp(a.label))
    }

    fun route(text0: String, scn: Boolean = true): Reply? {
        val text = text0.trim()
        val lc = Tx.lc(text)
        val t = Tx.numbers(lc.replace(rx("[\"«»“”!?;,]"), " ").replace(rx("\\s+"), " ").trim()).trim(' ', '.')
        if (t.isEmpty()) return null
        pendingAnswer(t)?.let { return it }
        if (scn) tryAlias(t)?.let { return it }
        if (scn) tryChain(t)?.let { return it }
        tryOpenChat(t)?.let { return it }
        tryHere(t)?.let { return it }
        tryTools(t)?.let { return it }
        if (!t.startsWith("запомни")) autoMemory(text)
        return tryMemory(text, lc, t) ?: tryIsland(t) ?: (if (scn) tryScenario(t) else null) ?: tryLists(text, lc, t) ?: tryReminder(t)
            ?: tryTime(t) ?: tryCalls(text, lc, t) ?: tryMedia(t) ?: tryVolume(t) ?: tryScreen(t) ?: tryTorch(t)
            ?: tryToggles(t) ?: tryInfo(t) ?: tryNotifs(text, lc, t) ?: tryNav(text, lc, t) ?: tryCamera(t)
            ?: tryWeb(t) ?: tryFiles(t) ?: tryCalc(t) ?: tryApps(t) ?: tryHelp(t)
    }

    private fun pendingAnswer(t: String): Reply? {
        val p = pending ?: return null
        if (t in YES) { pending = null; return Reply(p.action()) }
        if (t in NO) { pending = null; return Reply("Хорошо, отменил.") }
        pending = null
        return null
    }

    // ───────────── память ─────────────
    private fun autoMemory(text: String) {
        val lc = Tx.lc(text)
        if (SECRET.containsMatchIn(lc)) return
        val pats = listOf("меня зовут" to "Зовут", "я работаю" to "Работает", "я живу" to "Живёт", "я учусь" to "Учится",
            "мой проект" to "Проект", "мне нравится" to "Нравится")
        for ((p, label) in pats) {
            val i = lc.indexOf(p)
            if (i == 0 || (i > 0 && lc[i - 1] == ' ')) {
                val rest = text.substring(i + p.length).trim(' ', '.', '!', ',', ':', '-').take(100)
                if (rest.length < 2) continue
                val f = "$label: $rest"
                val l = Store.facts()
                if (l.none { Tx.lc(it) == Tx.lc(f) } && l.size < 200) { l.add(f); Store.saveFacts(l) }
                if (p == "меня зовут" && Prefs.userName.isBlank()) Prefs.userName = Tx.cap(rest.split(' ')[0])
            }
        }
    }

    private fun tryMemory(text: String, lc: String, t: String): Reply? {
        val m = rx("^(?:запомни|запиши в память)\\s*[,:]?\\s*(?:что\\s+)?(.+)").find(lc)
        if (m != null) {
            if (SECRET.containsMatchIn(lc)) return Reply("Пароли, коды и ключи я не запоминаю.")
            val fact = text.substring(m.groups[1]!!.range.first).trim().trimEnd('.')
            val l = Store.facts()
            if (l.size >= 200) return Reply("Память заполнена (200 записей). Скажите «забудь …».")
            l.add(fact)
            Store.saveFacts(l)
            return Reply("Запомнил: $fact")
        }
        if (rx("что ты помнишь|покажи память|что в памяти|что ты знаешь обо мне").containsMatchIn(t)) {
            val l = Store.facts()
            return Reply(if (l.isEmpty()) "Память пуста." else "Я помню:\n" + l.joinToString("\n") { "• $it" })
        }
        if (rx("^(?:забудь все|забудь всё|очисти память|сотри память)").containsMatchIn(t)) {
            Store.saveFacts(emptyList())
            return Reply("Память очищена.")
        }
        val f = rx("^(?:забудь|удали из памяти)\\s+(?:что\\s+|про\\s+|о\\s+)?(.+)").find(t)
        if (f != null) {
            val q = f.groupValues[1].trim()
            val stem = if (q.length > 4) q.dropLast(1) else q
            val l = Store.facts()
            val keep = l.filter { !Tx.lc(it).contains(stem) }
            if (keep.size == l.size) return Reply("В памяти нет ничего про «$q».")
            Store.saveFacts(keep)
            return Reply("Забыл (${l.size - keep.size}).")
        }
        return null
    }

    // ───────────── островок ─────────────
    private fun tryIsland(t: String): Reply? {
        if (!t.contains("остров")) return null
        val p = Prefs
        fun done(s: String): Reply { Island.refresh(); return Reply(s) }
        if (t.has("стандарт", "по умолчанию", "сбрось")) {
            p.isSize = 100; p.isAlpha = 95; p.isW = 100; p.isH = 100; p.isRadius = 22; p.isBorder = false
            p.isColor = "графит"; p.isAnim = "плавная"; p.isContent = "статус"; p.isX = 0; p.isY = 28
            return done("Вернул стандартное оформление островка.")
        }
        if (t.has("выключи", "отключи")) { p.islandMode = 2; Island.hide(); return Reply("Островок выключен.") }
        if (t.has("убери", "скрой", "спрячь") && !t.has("рамк")) {
            if (p.islandMode == 0) p.islandMode = 1
            Island.hide()
            return Reply("Скрыл островок — он появится при команде.")
        }
        if (t.has("включи", "покажи", "верни") && !t.has("рамк") && !t.has("цвет") && !t.has("прогресс", "статус", "результат", "смайлик", "символ")) {
            p.islandMode = 0
            Island.idle()
            return done("Островок включён." + (if (!Island.can()) " Нужно разрешение «Поверх других приложений»." else ""))
        }
        if (t.has("рамк")) {
            val off = t.has("убери", "выключи", "без")
            p.isBorder = !off
            return done(if (off) "Рамку убрал." else "Рамку включил.")
        }
        if (t.has("сдвинь", "подвинь", "передвинь", "перемести")) {
            when {
                t.has("влево") -> p.isX = p.isX - 40
                t.has("вправо") -> p.isX = p.isX + 40
                t.has("выше", "вверх") -> p.isY = Math.max(0, p.isY - 16)
                t.has("ниже", "вниз") -> p.isY = p.isY + 16
                else -> return Reply("Куда сдвинуть: влево, вправо, выше или ниже?")
            }
            return done("Сдвинул островок.")
        }
        if (t.has("менее прозрачн", "непрозрачн")) { p.isAlpha = Math.min(100, p.isAlpha + 10); return done("Прозрачность: ${p.isAlpha}%.") }
        if (t.has("прозрачнее")) { p.isAlpha = Math.max(20, p.isAlpha - 10); return done("Прозрачность: ${p.isAlpha}%.") }
        val sz = rx("размер\\s+(\\d{2,3})").find(t)
        if (sz != null) { p.isSize = sz.groupValues[1].toInt().coerceIn(50, 125); return done("Размер островка: ${p.isSize}%.") }
        if (t.has("увеличь")) { p.isSize = Math.min(125, p.isSize + 10); return done("Размер островка: ${p.isSize}%.") }
        if (t.has("уменьши")) { p.isSize = Math.max(50, p.isSize - 10); return done("Размер островка: ${p.isSize}%.") }
        if (t.has("скругли")) { p.isRadius = 30; return done("Скруглил углы.") }
        if (t.has("строже")) { p.isRadius = 6; return done("Сделал строже.") }
        if (t.has("без анимации")) { p.isAnim = "без анимации"; return done("Анимацию отключил.") }
        if (t.has("плавн")) { p.isAnim = "плавная"; return done("Плавная анимация.") }
        if (t.has("коротк")) { p.isAnim = "короткая"; return done("Короткая анимация.") }
        if (t.has("шире")) { p.isW = Math.min(200, p.isW + 10); return done("Шире.") }
        if (t.hasW("уже")) { p.isW = Math.max(50, p.isW - 10); return done("Уже.") }
        if (t.has("выше")) { p.isH = Math.min(200, p.isH + 10); return done("Выше.") }
        if (t.has("ниже")) { p.isH = Math.max(50, p.isH - 10); return done("Ниже.") }
        for (c in listOf("прогресс", "статус", "результат", "смайлик", "символ")) {
            if (t.contains(c)) { p.isContent = c; return done("Островок показывает: $c.") }
        }
        val col = when {
            t.has("светл") -> "светлый"; t.has("темн") -> "темный"; t.has("графит") -> "графит"
            t.hasW("лед", "льда", "ледяной") || t.has("ледян") -> "лед"
            t.has("мят") -> "мята"; t.has("песочн") -> "песочный"; t.has("янтар") -> "янтарь"
            t.has("изумруд") -> "изумруд"; t.has("розов") -> "розовый"; t.has("фиолетов") -> "фиолетовый"
            else -> null
        }
        if (col != null) { p.isColor = col; return done("Цвет островка: $col.") }
        return null
    }

    // ───────────── сценарии ─────────────
    /** «Когда я говорю доброе утро — отправь маме доброе утро и хорошего дня» → своя голосовая команда. */
    private fun tryAlias(t: String): Reply? {
        // «Теперь тебя зовут Джарвис», «смени имя на Пятница», «как тебя зовут»
        val rn = rx("^(?:теперь\\s+)?(?:тебя зовут|зови себя|называй себя|называйся|твое имя|твоё имя|смени(?:\\s+сво[её])?\\s+имя на|поменяй(?:\\s+сво[её])?\\s+имя на|переименуйся в|я буду звать тебя|буду звать тебя)\\s+(.+)$").find(t)
        if (rn != null) {
            val err = Bot.rename(rn.groupValues[1])
            if (err != null) return Reply(err)
            if (Voice.running) bg { Voice.stop(); Voice.start() }
            return Reply("Теперь меня зовут ${Bot.name()}. Зовите: «${Bot.spoken()}, …». Если не буду откликаться — Настройки → Голос → «Научить произношению».")
        }
        if (rx("^(?:как тебя зовут|как твое имя|как твоё имя|кто ты)$").matches(t)) return Reply("Меня зовут ${Bot.name()}.")
        if (rx("^(?:история(?: команд)?|покажи историю(?: команд)?|что я говорил|последние команды)$").matches(t)) {
            val h = History.all().take(10)
            if (h.isEmpty()) return Reply("История пока пустая.")
            return Reply("Последние команды (полная история — вкладка «Команды»):\n" + h.joinToString("\n") { "• ${History.time(it.at)} — ${it.q}" })
        }
        if (rx("^(?:какие|покажи|список)\\s+(?:мои\\s+)?команды по времени").containsMatchIn(t)) {
            val l = Reminders.timed()
            return Reply(if (l.isEmpty()) "Команд по времени нет." else
                "Команды по времени:\n" + l.joinToString("\n") { "• " + Reminders.clock(it.at) + (if (it.repeat == 1) " каждый день" else if (it.repeat == 2) " каждую неделю" else " (" + Reminders.fmt(it.at) + ")") + " — " + it.text.removePrefix(Reminders.CMD) })
        }
        // «Каждый день в 8:00 отправь маме доброе утро» → команда по расписанию
        val tm = rx("^(.+?)\\s+((?:отправь|напиши|передай|скажи|включи|выключи|открой|запусти|позвони|набери|сделай|прибавь|убавь|громкость|яркость)\\s+.+)$").find(t)
        if (tm != null && !t.startsWith("напомни") && !t.startsWith("когда") && !t.startsWith("если")) {
            val pre = tm.groupValues[1].replace("каждое утро", "каждый день утром").replace("каждый вечер", "каждый день вечером")
            val isTime = rx("(?:каждый день|ежедневно|каждую неделю|еженедельно|завтра|послезавтра|сегодня|утром|вечером|(?:^|\\s)в\\s+\\d{1,2})").containsMatchIn(pre) &&
                rx("^(?:каждый|ежедневно|каждую|еженедельно|завтра|послезавтра|сегодня|утром|вечером|в\\s+\\d|во?\\s)").containsMatchIn(pre)
            val at = if (isTime) Tx.whenOf(pre) else null
            if (at != null && Tx.stripTime(pre).isBlank()) {
                val cmd = tm.groupValues[2].trim()
                val rep = if (pre.contains("каждый день") || pre.contains("ежедневно")) 1 else if (pre.contains("каждую неделю") || pre.contains("еженедельно")) 2 else 0
                val err = Reminders.add(Reminders.CMD + cmd, at, rep)
                if (err != null) return Reply(err)
                return Reply("Готово: " + (if (rep == 1) "каждый день в " + Reminders.clock(at) else if (rep == 2) "каждую неделю, " + Reminders.fmt(at) else Reminders.fmt(at)) +
                    " выполню «$cmd». Посмотреть и удалить — вкладка «Команды».")
            }
        }
        if (rx("^(?:мои команды|какие (?:у меня )?(?:есть )?(?:мои )?команды|список (?:моих )?команд|покажи (?:мои )?команды|что ты запомнил из команд)$").matches(t)) {
            val mine = Scenarios.load().filter { it.steps.size == 1 && (it.steps[0].t == "cmd" || it.steps[0].t == "reply") && it.phrases.isNotEmpty() }
            if (mine.isEmpty()) return Reply("Своих команд пока нет. Скажите, например: «Когда я говорю доброе утро, отправь маме доброе утро».")
            return Reply("Ваши команды (вкладка «Команды»):\n" + mine.joinToString("\n") { "• «${it.phrases[0]}» → ${it.steps[0].a}" })
        }
        val del = rx("^(?:удали|забудь|убери|отмени)\\s+(?:мою\\s+)?(?:команду|фразу)\\s+(.+)$").find(t)
        if (del != null) {
            val ph = del.groupValues[1].trim()
            val list = Scenarios.load()
            val gone = list.removeAll { sc -> sc.phrases.any { Tx.numbers(Tx.lc(it)).trim() == ph } }
            if (!gone) return Reply("Команды «$ph» нет.")
            Scenarios.save(list)
            return Reply("Удалил команду «$ph».")
        }
        // «Когда я говорю как дела — отвечай отлично, а у тебя?» → свой ответ Cortex
        val rp = rx("^(?:когда|если)\\s+(?:я\\s+)?(?:говорю|скажу|сказал|спрашиваю|спрошу|пишу)\\s+(.+?)\\s+(?:то\\s+|тогда\\s+)?(?:ты\\s+)?(?:отвечай|ответь|говори|скажи мне)\\s+(?:мне\\s+)?(.+)$").find(t)
        if (rp != null) {
            val phrase = rp.groupValues[1].trim().trim('-', '—', ' ')
            val ans = rp.groupValues[2].trim().replaceFirstChar { it.uppercaseChar() }
            if (phrase.length >= 2 && ans.isNotEmpty()) {
                val list = Scenarios.load()
                list.removeAll { sc -> sc.phrases.any { Tx.numbers(Tx.lc(it)).trim() == phrase } }
                if (list.size >= Scenarios.MAX_SCN) return Reply("Слишком много сценариев (${Scenarios.MAX_SCN}). Удалите лишние на вкладке «Команды».")
                list.add(Scn(phrase.replaceFirstChar { it.uppercaseChar() }, mutableListOf(phrase), mutableListOf(Step("reply", ans))))
                Scenarios.save(list)
                return Reply("Запомнил. На «$phrase» буду отвечать: «$ans».")
            }
        }
        val m = rx("^(?:когда|если)\\s+(?:я\\s+)?(?:говорю|скажу|сказал|произношу)\\s+(.+?)\\s+(?:то\\s+|тогда\\s+)?(?:ты\\s+)?((?:отправь|напиши|передай|скажи|позвони|набери|включи|выключи|открой|запусти|поставь|сделай|прибавь|убавь|найди|покажи|напомни|громкость|яркость)\\s*.*)$").find(t)
            ?: return null
        val phrase = m.groupValues[1].trim().trim('-', '—', ' ')
        val cmd = m.groupValues[2].trim()
        if (phrase.length < 2 || cmd.isEmpty()) return null
        val list = Scenarios.load()
        list.removeAll { sc -> sc.phrases.any { Tx.numbers(Tx.lc(it)).trim() == phrase } }
        if (list.size >= Scenarios.MAX_SCN) return Reply("Слишком много сценариев (${Scenarios.MAX_SCN}). Удалите лишние на вкладке «Команды».")
        val name = phrase.replaceFirstChar { it.uppercaseChar() }
        list.add(Scn(name, mutableListOf(phrase), mutableListOf(Step("cmd", cmd))))
        Scenarios.save(list)
        return Reply("Запомнил. Скажите «${Bot.spoken()}, $phrase» — и я выполню: «$cmd». Изменить или удалить можно на вкладке «Команды» или командой «удали команду $phrase».")
    }

    private fun tryScenario(t: String): Reply? {
        val list = Scenarios.load()
        val m = rx("^(?:запусти|выполни|включи|начни|запустить)\\s+(?:сценарий|автоматизацию|скрипт)\\s+(.+)").find(t)
        if (list.isEmpty() && m == null) return null
        val s: Scn? = if (m != null) {
            val q = m.groupValues[1].trim()
            list.firstOrNull { Tx.lc(it.name) == q } ?: list.firstOrNull { Tx.lc(it.name).contains(q) || q.contains(Tx.lc(it.name)) }
        } else {
            list.firstOrNull { sc ->
                sc.phrases.any { ph ->
                    val pl = Tx.numbers(Tx.lc(ph)).trim()
                    pl.isNotEmpty() && (t == pl || (pl.length >= 5 && t.startsWith("$pl ")))
                }
            }
        }
        if (m != null && s == null) return Reply("Сценарий «${m.groupValues[1]}» не найден.")
        if (s == null) return null
        Island.show("Сценарий: " + s.name, 0, true)
        val out = Scenarios.run(s)
        // Свои команды и ответы — без приписки «Сценарий …»
        if (m == null && s.steps.size == 1 && (s.steps[0].t == "cmd" || s.steps[0].t == "reply")) return Reply(out)
        return Reply("Сценарий «${s.name}»: " + out)
    }

    // ───────────── списки ─────────────
    private fun listKey(s: String): String = when {
        s.has("покуп", "продукт", "магазин") -> "shop"
        s.has("дел", "задач") -> "todo"
        else -> "notes"
    }

    private fun listTitle(k: String): String = when (k) { "shop" -> "список покупок"; "todo" -> "список дел"; else -> "заметки" }

    private fun tryLists(text: String, lc: String, t: String): Reply? {
        val verbs = "(?:добавь|запиши|положи|внеси|занеси|закинь)"
        var key: String? = null
        var item: String? = null
        var m = rx("^$verbs\\s+(?:в|во|на)\\s+(?:мой\\s+)?(?:список\\s+)?$LISTRX\\s*[:\\-]?\\s*(.+)$").find(lc)
        if (m != null) {
            key = listKey(m.groupValues[1])
            item = text.substring(m.groups[2]!!.range.first)
        } else {
            m = rx("^$verbs\\s+(.+?)\\s+(?:в|во|на)\\s+(?:мой\\s+)?(?:список\\s+)?$LISTRX$").find(lc)
            if (m != null) {
                key = listKey(m.groupValues[2])
                item = text.substring(m.groups[1]!!.range.first, m.groups[1]!!.range.last + 1)
            }
        }
        if (key != null && item != null) {
            val parts = (if (key == "shop") item.split(rx("\\s*,\\s*|\\s+и\\s+")) else listOf(item))
                .map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
            val l = Store.list(key)
            var added = 0
            for (p in parts) { if (l.size >= 30) break; l.add(Tx.cap(p)); added++ }
            Store.saveList(key, l)
            return Reply(if (added == 0) "Список полон (30 записей)." else
                "Добавил в ${listTitle(key)}: " + parts.take(added).joinToString(", ") + (if (added < parts.size) ". Лимит — 30 записей." else "."))
        }
        val sh = rx("^(?:что в|покажи|прочитай|зачитай|открой|выведи)\\s+(?:моем\\s+|мой\\s+|мои\\s+)?(?:списке?\\s+)?$LISTRX").find(t)
        if (sh != null || t.has("что купить")) {
            val k = if (sh != null) listKey(sh.groupValues[1]) else "shop"
            val l = Store.list(k)
            return Reply(if (l.isEmpty()) (if (k == "notes") "Заметки пусты." else Tx.cap(listTitle(k)) + " пуст.") else
                Tx.cap(listTitle(k)) + ":\n" + l.withIndex().joinToString("\n") { "${it.index + 1}. ${it.value}" })
        }
        val rm = rx("^(?:удали|вычеркни|убери|сотри)\\s+(.+?)\\s+из\\s+(?:списка|заметок)?\\s*(?:$LISTRX)?$").find(t)
        if (rm != null) {
            val q = rm.groupValues[1].trim()
            val k = if (rm.groupValues[2].isBlank()) "shop" else listKey(rm.groupValues[2])
            val stem = if (q.length > 4) q.dropLast(1) else q
            val l = Store.list(k)
            val idx = l.indexOfFirst { Tx.lc(it).contains(stem) }
            if (idx < 0) return Reply("В списке нет «$q».")
            val gone = l.removeAt(idx)
            Store.saveList(k, l)
            return Reply("Вычеркнул: $gone.")
        }
        val cl = rx("^(?:очисти|очистить|сотри)\\s+(?:список\\s+)?$LISTRX").find(t)
        if (cl != null) {
            val k = listKey(cl.groupValues[1])
            Store.saveList(k, emptyList())
            return Reply(Tx.cap(listTitle(k)) + " очищен.")
        }
        return null
    }

    // ───────────── напоминания ─────────────
    private fun tryReminder(t: String): Reply? {
        if (rx("(?:какие|покажи|список)\\s+(?:мои\\s+)?напоминани").containsMatchIn(t)) {
            val l = Reminders.active()
            return Reply(if (l.isEmpty()) "Активных напоминаний нет." else
                "Напоминания:\n" + l.joinToString("\n") { "• " + Reminders.fmt(it.at) + " — " + it.text })
        }
        if (rx("^(?:отмени|удали|сотри)\\s+все\\s+напоминани").containsMatchIn(t)) {
            Reminders.clearAll()
            return Reply("Все напоминания удалены.")
        }
        val one = rx("^(?:отмени|удали|сотри)\\s+напоминание\\s+(?:про\\s+|о\\s+)?(.+)").find(t)
        if (one != null) {
            val q = one.groupValues[1].trim()
            val stem = if (q.length > 4) q.dropLast(1) else q
            val r = Reminders.active().firstOrNull { Tx.lc(it.text).contains(stem) } ?: return Reply("Не нашёл напоминание «$q».")
            Reminders.remove(r.id)
            return Reply("Отменил напоминание: ${r.text}.")
        }
        val head = "^(?:напомни|напоминай|поставь напоминание|создай напоминание|добавь напоминание)(?:\\s+мне)?"
        if (!rx(head).containsMatchIn(t)) return null
        val at = Tx.whenOf(t) ?: return Reply("Когда напомнить? Например: «напомни через 10 минут достать курицу» или «напомни завтра в 8:00 позвонить маме».")
        var task = t.replace(rx(head), "")
        task = Tx.stripTime(task).replace(rx("^(?:о том,? )?что\\s+"), "").replace(rx("^(?:о|про)\\s+"), "").trim()
        if (task.isBlank()) return Reply("О чём напомнить?")
        val rep = if (t.has("каждый день", "ежедневно")) 1 else if (t.has("каждую неделю", "еженедельно")) 2 else 0
        val err = Reminders.add(Tx.cap(task), at, rep)
        if (err != null) return Reply(err)
        return Reply("Напомню " + Reminders.fmt(at) + ": " + Tx.cap(task) +
            (if (rep == 1) " (каждый день)" else if (rep == 2) " (каждую неделю)" else "") + ".")
    }

    // ───────────── будильник, таймер, события ─────────────
    /** Подпись будильника: «разбуди в 7 — на работу» → «На работу». */
    private fun alarmLabel(t: String): String {
        var s = Tx.stripTime(t)
        s = s.replace(rx("^(?:поставь|заведи|установи|сделай|создай)\\s+"), "")
            .replace(rx("(?:^|\\s)(?:будильник|разбуди меня|разбуди|подними меня|на|в|по будням|в будни|каждый день|ежедневно)(?=\\s|$)"), " ")
            .replace(rx("^\\s*(?:с подписью|подпись|с названием|название|чтобы|-|—)\\s*"), "")
            .replace(rx("\\s+"), " ").trim().trim('-', '—', ':', ' ')
        return if (s.length >= 2) s.replaceFirstChar { it.uppercaseChar() } else "Cortex"
    }

    private fun tryTime(t: String): Reply? {
        if (t.has("будильник") || rx("^(?:разбуди|подними)(?:\\s+меня)?\\s").containsMatchIn(t)) {
            if (t.has("отмени", "удали", "выключи", "покажи", "какие")) {
                return Reply(if (Act.launch(Intent(AlarmClock.ACTION_SHOW_ALARMS))) "Открыл будильники." else "Не нашёл приложение «Часы».")
            }
            val days: List<Int>? = when {
                t.has("по будням", "в будни") -> listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)
                t.has("каждый день", "ежедневно") -> listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
                    Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
                else -> null
            }
            val c = Tx.clock(t)
            if (c != null) return Reply(Act.setAlarm(c.h, c.m, alarmLabel(t), days))
            val d = Tx.duration(t)
            if (d != null) {
                val cal = Calendar.getInstance()
                cal.timeInMillis = System.currentTimeMillis() + d
                return Reply(Act.setAlarm(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), alarmLabel(t), null))
            }
            return Reply("На какое время поставить будильник? Например: «будильник на 7:30».")
        }
        if (t.has("таймер")) {
            val d = Tx.duration(t) ?: return Reply("На сколько поставить таймер? Например: «таймер на 10 минут».")
            return Reply(Act.setTimer((d / 1000).toInt(), "CORTEX"))
        }
        if (t.has("секундомер") || t.hasW("засеки")) return Reply(Act.stopwatch())
        val ev = rx("^(?:создай|добавь|запиши|поставь)\\s+(?:событие|встречу|мероприятие)\\s*(.*)").find(t)
        if (ev != null) {
            val at = Tx.whenOf(t)
            var title = Tx.stripTime(ev.groupValues[1]).replace(rx("^(?:на|в)\\s+"), "").trim()
            if (title.isBlank()) title = "Событие"
            return Reply(Act.addEvent(Tx.cap(title), at))
        }
        return null
    }

    // ───────────── звонки, SMS, мессенджеры ─────────────
    private fun splitTarget(rest: String): Pair<String, String> {
        val m = rx("^(.+?)\\s*(?:[,:]|\\s+что\\s+)\\s*(.+)$").find(rest)
        if (m != null) return Pair(m.groupValues[1].trim(), m.groupValues[2].trim())
        val i = rest.indexOf(' ')
        return if (i < 0) Pair(rest, "") else Pair(rest.substring(0, i), rest.substring(i + 1).trim())
    }

    private fun msgApp(s: String): String = when {
        s.startsWith("телег") || s == "telegram" -> "telegram"
        s.startsWith("whats") || s.startsWith("ватс") || s.startsWith("вотс") || s.startsWith("вацап") -> "whatsapp"
        s.startsWith("viber") || s.startsWith("вайбер") -> "viber"
        s.startsWith("discord") || s.startsWith("дискорд") -> "discord"
        s == "max" || s.startsWith("макс") -> "max"
        else -> "vk"
    }

    /** Название мессенджера → id, либо null, если это не мессенджер. */
    private fun messengerOf(s0: String): String? {
        val s = s0.trim()
        return when {
            s.startsWith("телег") || s == "telegram" || s == "тг" -> "telegram"
            s.startsWith("whats") || s.startsWith("ватс") || s.startsWith("вотс") || s.startsWith("вацап") -> "whatsapp"
            s.startsWith("viber") || s.startsWith("вайбер") -> "viber"
            s == "max" || s == "макс" || s == "максе" -> "max"
            s == "vk" || s == "вк" || s.startsWith("вконтакт") -> "vk"
            else -> null
        }
    }

    private val SAME = rx("^(?:тоже самое|то же самое|то же|тоже|это же|такое же|такое же сообщение|то же сообщение|его же)$")
    private val VERB = "(?:открой|отправь|напиши|передай|выйди|закрой|вернись|запусти|включи|выключи|позвони|набери|поставь|сделай|скажи|зайди|перейди)"

    @Volatile private var lastHere = ""

    /** Чат уже открыт в мессенджере: «напиши привет» → пишем прямо сюда. */
    private fun tryHere(t: String): Reply? {
        val m = rx("^(?:напиши|отправь|ответь|скажи|передай)\\s+(?:(?:ему|ей|им|сюда|тут|здесь)\\s+)?(.+)$").find(t) ?: return null
        if (!Act.inMessengerChat()) return null
        var rest = m.groupValues[1].trim().replace(rx("^(?:что\\s+)"), "")
        val w = rest.split(' ', limit = 2)
        // «напиши маме привет» — это другому человеку, пусть обработает обычная команда
        if (w.size == 2 && w[0] !in setOf("привет", "пока", "спасибо", "ок", "окей", "да", "нет") && Act.contacts(w[0]).isNotEmpty()) return null
        if (SAME.matches(rest)) rest = lastHere
        rest = wordToSymbol(rest)
        if (rest.isBlank()) return Reply("Что написать?")
        lastHere = rest
        return Reply(Act.sendHere(if (rest.length <= 2) rest else rest.replaceFirstChar { it.uppercaseChar() }))
    }

    private val OPEN_CHAT = rx("^(?:открой|зайди в|перейди в|покажи)\\s+(?:(\\S+)\\s+)?(?:(?:с|в|на)\\s+)?(?:чат|переписк|диалог|групп|канал)[а-я]*\\s+(?:с\\s+|со\\s+)?(.+?)(?:\\s+(?:в|через)\\s+(\\S+))?$")

    /** «точку» → «.», «смайлик» → «🙂» и т.п. — когда просят отправить знак, а не слово. */
    private fun wordToSymbol(s: String): String = when (s.trim().lowercase()) {
        "точку", "точка" -> "."
        "запятую", "запятая" -> ","
        "плюс", "плюсик" -> "+"
        "вопрос", "знак вопроса", "вопросительный знак" -> "?"
        "восклицательный знак" -> "!"
        "лайк", "палец вверх" -> "👍"
        "смайлик", "улыбку", "смайл" -> "🙂"
        "сердечко", "сердце" -> "❤️"
        else -> s.trim()
    }

    /** «Открой макс с чатом назар», «открой чат с олей в телеграме», «зайди в переписку с мамой». */
    private fun tryOpenChat(t: String): Reply? {
        val m = rx("^(?:открой|зайди в|перейди в|покажи)\\s+(?:(\\S+)\\s+)?(?:(?:с|в|на)\\s+)?(?:чат|переписк|диалог)[а-я]*\\s+(?:с\\s+|со\\s+)?(.+?)(?:\\s+(?:в|через)\\s+(\\S+))?$").find(t) ?: return null
        val pre = m.groupValues[1]
        val appWord = m.groupValues[3].ifBlank { pre }
        val app = messengerOf(appWord) ?: (if (pre.isNotBlank() && messengerOf(pre) == null) return null else Act.defaultMessenger())
        if (app == "sms") return null
        val who = m.groupValues[2].trim()
        if (who.isBlank()) return null
        Island.show("Открываю чат…", -1, true)
        return Reply(Act.openChat(app, who))
    }

    /** Цепочка действий: «открой макс и отправь маме спокойной ночи, затем открой чат с олей и отправь то же самое». */
    private fun tryChain(t: String): Reply? {
        if (rx("^(?:напомни|запомни|когда|если)").containsMatchIn(t)) return null
        val parts = t.split(rx("\\s+(?:а\\s+)?(?:затем|потом|после этого|после чего|дальше)\\s+(?:и\\s+)?|\\s+и\\s+(?=$VERB(?:\\s|$))"))
            .map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        var app: String? = null
        var target: String? = null
        var lastBody = ""
        var chatOpen = false
        val out = ArrayList<String>()
        for (p0 in parts) {
            if (Assistant.cancelFlag) { out.add("Остановлено."); break }
            val p = p0.replace(rx("^(?:выйди|вернись(?:\\s+назад)?|назад|закрой чат)\\s+(?=$VERB(?:\\s|$))"), "").trim()
            if (rx("^(?:выйди|назад|вернись|закрой)(?:\\s+(?:из\\s+)?(?:чата|чат|назад|оттуда))?$").matches(p)) continue
            // «открой чат картинки в телеграм» / «открой макс с чатом назар» — открываем чат сразу, дальше пишем прямо в него
            val oc = OPEN_CHAT.find(p)
            if (oc != null) {
                val pre = oc.groupValues[1]
                val a2 = messengerOf(oc.groupValues[3].ifBlank { pre }) ?: app ?: Act.defaultMessenger()
                if (a2 != "sms" && (pre.isBlank() || messengerOf(pre) != null)) {
                    app = a2
                    val r = Act.openChat(a2, oc.groupValues[2].trim())
                    out.add(r)
                    chatOpen = r.startsWith("Открыл чат") || r.startsWith("Чат с")
                    target = null
                    continue
                }
            }
            val op = rx("^(?:открой|запусти|зайди в|перейди в)\\s+(?:приложение\\s+)?(.+)$").find(p)
            if (op != null) {
                val what = op.groupValues[1].trim()
                val chat = rx("^(?:чат|переписку|диалог)\\s+с\\s+(.+)$").find(what)
                if (chat != null) { target = chat.groupValues[1].trim(); continue }
                val m = messengerOf(what)
                if (m != null) { app = m; continue }
                out.add(route(p, false)?.text ?: "Не понял: «$p».")
                continue
            }
            val snd = rx("^(?:отправь|напиши|передай|скажи)\\s+(.+)$").find(p)
            if (snd != null) {
                var rest = snd.groupValues[1].trim()
                val inApp = rx("\\s+(?:в|через)\\s+(telegram|телеграм\\S*|телег\\S*|whatsapp|ватсап\\S*|вотсап|вацап|viber|вайбер|max|макс\\S*|vk|вк)(?=\\s|$)").find(rest)
                if (inApp != null) { messengerOf(inApp.groupValues[1])?.let { app = it }; rest = rest.removeRange(inApp.range).trim() }
                // Чат уже открыт — пишем прямо в него («отправь точку», «напиши привет»)
                val w0 = rest.split(' ', limit = 2)
                val toOther = w0.size == 2 && w0[0] !in setOf("привет", "пока", "спасибо", "ок", "окей", "да", "нет") && Act.contacts(w0[0]).isNotEmpty()
                if (target == null && !toOther && (chatOpen || Act.inMessengerChat())) {
                    var b = if (SAME.matches(rest)) lastBody else rest.replace(rx("^(?:что\\s+)"), "")
                    b = wordToSymbol(b)
                    if (b.isBlank()) { out.add("Что написать?"); continue }
                    out.add(Act.sendHere(if (b.length == 1) b else b.replaceFirstChar { it.uppercaseChar() }))
                    lastBody = b
                    continue
                }
                var who = target
                var body: String
                if (SAME.matches(rest)) body = lastBody
                else {
                    val w = rest.split(' ', limit = 2)
                    if (target == null || (w.size == 2 && Act.contacts(w[0]).isNotEmpty())) {
                        who = w[0]
                        body = if (w.size == 2) w[1] else ""
                    } else body = rest
                    if (SAME.matches(body.trim())) body = lastBody
                }
                body = body.replace(rx("^(?:что\\s+)"), "").trim()
                if (who.isNullOrBlank() || body.isBlank()) { out.add("Не понял, кому и что отправить: «$p»."); continue }
                body = wordToSymbol(body)
                val c = Act.bestContact(who)
                val a = app ?: Act.defaultMessenger()
                val text = if (body.length == 1) body else body.replaceFirstChar { it.uppercaseChar() }
                // Не контакт из телефона (группа, канал) — пробуем найти чат с таким названием в мессенджере
                if (c == null) {
                    if (a == "sms") { out.add("Контакт «$who» не найден."); continue }
                    out.add(Act.messenger(a, who.replaceFirstChar { it.uppercaseChar() }, text))
                    lastBody = body
                    target = null
                    continue
                }
                Island.show("Пишу ${c.first}…", -1, true)
                out.add(if (a == "sms") Act.smsSend(c.second, text, c.first) else Act.messenger(a, c.first, text))
                lastBody = body
                target = null
                continue
            }
            out.add(route(p, false)?.text ?: "Не понял: «$p».")
        }
        if (out.isEmpty()) return null
        return Reply(out.joinToString("\n"))
    }

    private fun appTitle(a: String): String = when (a) {
        "telegram" -> "Telegram"; "whatsapp" -> "WhatsApp"; "viber" -> "Viber"; "discord" -> "Discord"; "max" -> "MAX"; else -> "VK"
    }

    private fun quickSend(name: String, body0: String): Reply {
        val body = body0.trim().replaceFirstChar { it.uppercaseChar() }
        val c = Act.bestContact(name) ?: return Reply(
            if (!Act.granted(Manifest.permission.READ_CONTACTS)) "Нужен доступ к контактам (Настройки → Разрешения)." else "Контакт «$name» не найден.")
        val app = Act.defaultMessenger()
        if (app == "sms") return Reply(Act.smsSend(c.second, body, c.first))
        return sendNow(app, c.first, body)
    }

    /** Отправка без лишних вопросов (или с подтверждением, если оно включено в настройках). */
    private fun sendNow(app: String, contact: String, body: String): Reply {
        if (Prefs.msgConfirm) {
            val q = "Отправить $contact в ${appTitle(app)}: «$body»?"
            return Reply(q, Confirm(q) { Act.messenger(app, contact, body) })
        }
        Island.show("Пишу $contact…", -1, true)
        return Reply(Act.messenger(app, contact, body))
    }

    private fun tryCalls(text: String, lc: String, t: String): Reply? {
        if (rx("(?:ответь на (?:звонок|вызов)|возьми трубку|прими (?:звонок|вызов)|подними трубку|ответить на звонок)").containsMatchIn(t))
            return Reply(Act.answerCall())
        if (rx("(?:сбрось|отклони|скинь)\\s+(?:звонок|вызов)|положи трубку").containsMatchIn(t)) return Reply(Act.rejectCall())
        if (t.has("набор номера")) return Reply(Act.openDialer())

        val sm = rx("^(?:напиши|отправь|написать)\\s+(?:смс|sms|эсэмэс)\\s+(.+)$").find(lc)
        if (sm != null) {
            val rest = text.substring(sm.groups[1]!!.range.first).trim()
            val (name, body) = splitTarget(rest)
            if (body.isBlank()) return Reply("Что написать в SMS?")
            val n = Act.numberOf(name) ?: return Reply(
                if (!Act.granted(Manifest.permission.READ_CONTACTS)) "Нужен доступ к контактам (Настройки → Разрешения)." else "Контакт «$name» не найден.")
            return Reply(Act.smsDraft(n, body))
        }

        val ms = rx("^(?:напиши|отправь|написать|скажи)\\s+(.+?)\\s+(?:в|через)\\s+(telegram|телеграм|телеграмм|телегу|телеге|whatsapp|ватсап|ватсапе|вотсап|вацап|viber|вайбер|discord|дискорд|vk|вк|max|макс|максе)\\s*[,:]?\\s*(?:что\\s+)?(.+)$").find(lc)
        if (ms != null) {
            val contact = ms.groupValues[1].trim()
            val app = msgApp(ms.groupValues[2])
            val body = text.substring(ms.groups[3]!!.range.first).trim()
            Prefs.msgApp = app
            return sendNow(app, Act.bestContact(contact)?.first ?: contact, body.replaceFirstChar { it.uppercaseChar() })
        }

        val qm = rx("^(?:скажи|передай|напиши|отправь)\\s+(привет|спасибо)\\s+(\\S+)\\s*$").find(lc)
        if (qm != null) return quickSend(qm.groupValues[2], if (qm.groupValues[1] == "привет") "Привет!" else "Спасибо!")
        val cg = rx("^поздрав(?:ь|ить)\\s+(\\S+)\\s*(?:с\\s+(.+))?$").find(lc)
        if (cg != null) {
            val occ = cg.groupValues[2].trim()
            return quickSend(cg.groupValues[1], "Поздравляю" + (if (occ.isNotEmpty()) " с $occ" else "") + "!")
        }

        val skip = setOf("текст", "пост", "письмо", "план", "сценарий", "историю", "статью", "код", "стих", "программу", "рассказ",
            "сообщение", "ответ", "заметку", "список", "речь", "резюме", "отзыв", "поздравление")
        val who = rx("^(?:напиши|отправь|написать|передай|скажи)\\s+(\\S+)\\s+(.+)").find(t)
        if (who != null && who.groupValues[1] !in skip && Act.contacts(who.groupValues[1]).isNotEmpty()) {
            // «Отправь маме доброе утро и хорошего дня» → сразу открываем чат с Мамой и отправляем текст
            val raw = text.trim().split(rx("\\s+"), 3)
            var body = if (raw.size >= 3) raw[2] else who.groupValues[2]
            body = body.replace(rx("^(?:[,:]\\s*)?(?:что\\s+)?"), "").trim()
            if (body.isBlank()) return Reply("Что написать?")
            return quickSend(who.groupValues[1], body)
        }

        val ci = rx("^(?:найди контакт|покажи номер|какой номер у|какой номер|номер телефона)\\s+(.+)").find(t)
        if (ci != null) return Reply(Act.contactInfo(ci.groupValues[1].trim()))

        val call = rx("^(?:позвони|набери|вызови|звони|позвонить)\\s+(?!текст)(?:на\\s+номер\\s+)?(.+)").find(t)
        if (call != null) return Reply(Act.dial(call.groupValues[1].trim()))
        return null
    }

    // ───────────── музыка и видео ─────────────
    private fun tryMedia(t: String): Reply? {
        if (rx("^(?:пауза|стоп|стоп музыка|pause|останови(?:сь)?(?: музыку| трек| песню| видео| плеер)?|поставь на паузу.*|выключи (?:музыку|трек|песню|плеер))$").matches(t)) {
            if (!Act.musicActive()) return Reply("Музыка уже на паузе.")
            Act.mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
            return Reply("Пауза.")
        }
        if (rx("^(?:включи|поставь|запусти|продолжи|верни)\\s+(?:мою\\s+|мой\\s+)?(?:последн[а-я]+|прошл[а-я]+|вчерашн[а-я]+)\\s+(?:песн[а-я]*|трек|музык[а-я]*|плейлист|альбом)|^(?:включи\\s+)?(?:то|что)\\s+(?:что\\s+)?играл[оа]?(?:\\s+вчера|\\s+раньше|\\s+последн[а-я]+)?$").containsMatchIn(t)) {
            if (Act.musicActive()) return Reply("Музыка уже играет.")
            Act.mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            Thread.sleep(1500)
            return Reply(if (Act.musicActive()) "Включаю последний трек." else "Плеер не ответил. Откройте приложение с музыкой один раз — потом команда будет его включать.")
        }
        if (rx("^(?:старт|play|продолжи(?: видео| музыку| трек)?|продолжай|играй дальше|возобнови.*|включи музыку|запусти музыку|играй|воспроизведи)$").matches(t)) {
            if (Act.musicActive()) return Reply("Музыка уже играет.")
            Act.mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            return Reply("Продолжаю.")
        }
        if (rx("^(?:дальше|далее|некст|следующую|следующее|следующий(?: трек| клип| видео| песня| песню)?|следующая(?: песня)?|пропусти(?: трек| песню)?|переключи(?: песню| трек)?|next|вперед)$").matches(t)) {
            Act.mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            return Reply("Следующий трек.")
        }
        if (rx("^(?:предыдущий(?: трек| клип)?|предыдущая(?: песня)?|прошлый трек|прошлая песня|верни трек|назад трек|prev|previous)$").matches(t)) {
            Act.mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            return Reply("Предыдущий трек.")
        }
        if (rx("^(?:лайк|лайкни|поставь лайк|добавь в избранное|в избранное|like)$").matches(t)) {
            if (Notifs.like()) return Reply("Лайк поставлен.")
            if (A11y.on() && (A11y.clickLabel("Нравится") || A11y.clickLabel("Мне нравится") || A11y.clickLabel("Like") || A11y.clickLabel("Лайк")))
                return Reply("Лайк поставлен.")
            return Reply("Не нашёл кнопку лайка в плеере. Дайте CORTEX доступ к уведомлениям или включите службу в спец. возможностях.")
        }
        if (rx("что (?:сейчас )?играет|какая (?:это )?песня|что за (?:песня|трек|музыка)|что это за (?:песня|трек)").containsMatchIn(t)) {
            val n = Notifs.nowPlaying()
            return Reply(if (n != null) "Сейчас играет: $n" else "Не вижу играющего трека (нужен доступ к уведомлениям).")
        }
        val fav = rx("^(?:включи|запусти|поставь)\\s+(?:мое\\s+)?(избранное|скачанное|любимое)").find(t)
        if (fav != null) {
            val q = if (fav.groupValues[1] == "скачанное") "Скачанное" else "Мне нравится"
            return Reply(Act.playSearch(q))
        }
        val pl = rx("^(?:включи|поставь|запусти|сыграй|найди и включи)\\s+(?:песню|трек|композицию|исполнителя|группу|альбом|плейлист|музыку)\\s+(.+)").find(t)
        if (pl != null) return Reply(Act.playSearch(pl.groupValues[1].trim()))
        return null
    }

    // ───────────── громкость ─────────────
    private fun volKind(t: String): String = when {
        t.has("звонк", "рингтон") -> "ring"
        t.has("будильник") -> "alarm"
        t.has("уведомлен") -> "notif"
        t.has("разговор") -> "call"
        else -> "media"
    }

    private fun tryVolume(t: String): Reply? {
        val k = volKind(t)
        if (t.has("беззвучн", "режим без звука")) return Reply(Act.ringer("silent"))
        if (t.has("режим вибрации", "режим вибро", "включи вибрацию")) return Reply(Act.ringer("vibrate"))
        if (t.has("звук звонка") && t.has("верни", "включи")) return Reply(Act.ringer("normal"))
        if (t.has("обычный режим")) return Reply(Act.ringer("normal"))
        if (t.has("звук уведомлен")) {
            if (t.has("поменяй", "смени", "измени", "выбери")) return Reply(Act.notifSound())
            if (t.has("выключи", "отключи")) return Reply(Act.volSet("notif", 0))
            if (t.has("верни", "включи")) return Reply(Act.volSet("notif", 60))
        }
        val pct = rx("(?:громкост[а-яa-z0-9]*|звук)\\s+(?:[а-я]+\\s+)?(?:на\\s+)?(\\d{1,3})\\s*(?:%|процент[а-яa-z0-9]*)?").find(t)
        if (pct != null) return Reply(Act.volSet(k, pct.groupValues[1].toInt()))
        if (t.has("максимальная громкость", "громкость на максимум", "на максимум громкость", "громкость на полную", "на полную громкость", "звук на максимум", "звук на полную"))
            return Reply(Act.volSet(k, 100))
        if (t.has("минимальная громкость", "громкость на минимум", "звук на минимум")) return Reply(Act.volSet(k, 0))
        if (t.has("громкость наполовину", "наполовину громкость", "звук наполовину")) return Reply(Act.volSet(k, 50))
        if (t.has("громче", "погромче", "прибавь звук", "увеличь громкость", "прибавь громкость", "добавь громкость", "добавь звук"))
            return Reply(Act.volStep(k, true))
        if (t.has("тише", "потише", "убавь звук", "уменьши громкость", "убавь громкость")) return Reply(Act.volStep(k, false))
        if (t.has("включи звук", "верни звук")) { Act.ringer("normal"); return Reply(Act.mediaMute(false)) }
        if (t.has("выключи звук", "отключи звук", "убери звук", "заглуши")) return Reply(Act.mediaMute(true))
        if (rx("какая (?:сейчас )?громкость").containsMatchIn(t)) return Reply("Громкость: ${Act.volPct(k)}%.")
        return null
    }

    // ───────────── яркость, частота, поворот, блокировка ─────────────
    private fun tryScreen(t: String): Reply? {
        if (t.has("яркост", "ярче", "поярче", "темнее", "потемнее", "тусклее", "затемни")) {
            if (t.has("автояркост", "авто яркост", "автоматическая яркость")) return Reply(Act.autoBrightness(!t.has("выключи", "отключи")))
            if (t.has("какая яркость", "уровень яркости")) return Reply("Яркость: ${Act.brightnessPct()}%.")
            val delta = rx("(?:прибавь|убавь|увеличь|уменьши|добавь)\\s+яркост[а-яa-z0-9]*\\s+(?:на\\s+)?(\\d{1,3})").find(t)
            if (delta != null) {
                val d = delta.groupValues[1].toInt()
                return Reply(Act.brightnessStep(if (t.has("прибавь", "увеличь", "добавь")) d else -d))
            }
            val abs = rx("яркост[а-яa-z0-9]*\\s+(?:на\\s+)?(\\d{1,3})").find(t)
            if (abs != null) return Reply(Act.brightnessSet(abs.groupValues[1].toInt()))
            if (t.has("максим", "на максимум", "на полную")) return Reply(Act.brightnessSet(100))
            if (t.has("миним", "на минимум")) return Reply(Act.brightnessSet(1))
            if (t.has("ярче", "поярче", "прибавь яркость", "увеличь яркость", "добавь яркость")) return Reply(Act.brightnessStep(10))
            if (t.has("темнее", "потемнее", "тусклее", "убавь яркость", "уменьши яркость", "затемни")) return Reply(Act.brightnessStep(-10))
        }
        if (t.has("герц", "гц", "частота экрана", "частоту экрана", "частота обновления")) {
            val hz = rx("(\\d{2,3})\\s*(?:гц|герц)").find(t)
            if (hz != null) return Reply(Act.refreshSet(hz.groupValues[1].toInt()))
            if (t.has("высок", "максим")) return Reply(Act.refreshSet(Act.maxRefresh()))
            if (t.has("стандарт", "обычн")) return Reply(Act.refreshSet(60))
            return Reply("Сейчас ${Act.refreshNow()} Гц.")
        }
        if (t.has("автоповорот", "авто поворот", "автоматический поворот")) return Reply(Act.rotation(!t.has("выключи", "отключи")))
        if (rx("^(?:заблокируй|заблокировать|блокируй)(?: телефон| экран)?$|^выключи экран$|^погаси экран$").containsMatchIn(t)) {
            return Reply("Заблокировать телефон? (да/нет)", Confirm("Заблокировать телефон?") { Act.lock() })
        }
        return null
    }

    // ───────────── фонарик ─────────────
    private fun tryTorch(t: String): Reply? {
        if (!(t.has("фонар", "посвети", "подсвети") || t in setOf("выключи свет", "включи свет", "погаси свет"))) return null
        if (!Prefs.flashCmd) return Reply("Команды фонарика отключены в настройках.")
        val off = t.has("выключи", "выруби", "отключи", "погаси", "убери")
        val on = t.has("включи", "вруби", "посвети", "подсвети", "зажги", "активируй")
        return Reply(Act.torch(if (off) false else if (on) true else null))
    }

    // ───────────── переключатели ─────────────
    private val TOGGLES: List<Pair<String, Regex>> = listOf(
        "wifi" to rx("wi-?fi|вай-?фай|вайфай|вай фай|вифи"),
        "hotspot" to rx("точк[а-яa-z0-9]* доступа|модем|раздач[а-яa-z0-9]* (?:интернета|wi)|хотспот|hotspot"),
        "bt" to rx("bluetooth|блютуз|блютус|блутус"),
        "nfc" to rx("(?<![a-z])nfc(?![a-z])|нфс|энэфси"),
        "vpn" to rx("(?<![a-z])vpn(?![a-z])|впн"),
        "data" to rx("мобильн[а-яa-z0-9]* (?:интернет|данн[а-яa-z0-9]*)|передач[а-яa-z0-9]* данных"),
        "airplane" to rx("режим полета|режим полёта|авиарежим|режим самолета"),
        "dnd" to rx("не беспокоить|(?<![a-z])dnd(?![a-z])"),
        "saver" to rx("энергосбережен|режим экономии|экономи[а-яa-z0-9]* (?:заряда|батареи)"),
        "location" to rx("геолокаци|геопозици|местоположени|(?<![a-z])gps(?![a-z])")
    )

    private fun tryToggles(t: String): Reply? {
        val on = rx("(?:^|\\s)(?:включи|вруби|активируй|подключи|запусти|включить)(?:\\s|$)").containsMatchIn(t)
        val off = rx("(?:^|\\s)(?:выключи|выруби|отключи|деактивируй|выключить|отключить)(?:\\s|$)").containsMatchIn(t)
        if (!on && !off) return null
        for ((k, rx) in TOGGLES) if (rx.containsMatchIn(t)) return Reply(Act.toggle(k, on))
        return null
    }

    // ───────────── информация о телефоне ─────────────
    private fun tryInfo(t: String): Reply? {
        if (rx("что с (?:моим )?телефоном|проверь телефон|почини телефон|разберись с телефоном|диагностик|что не так с телефоном").containsMatchIn(t)) {
            val d = Act.diagnose()
            return Reply(d, null, "Вот состояние моего телефона:\n$d\nКратко оцени, есть ли проблемы, и посоветуй, что сделать.")
        }
        if (rx("расскажи о (?:моем )?телефоне|информация о телефоне|инфо о телефоне").containsMatchIn(t)) return Reply(Act.deviceInfo("all"))
        if (t.has("заряд", "батаре", "зарядка") && t.has("сколько", "какой", "уровень", "идет", "идёт", "заряжается")) return Reply(Act.battery())
        if (rx("сколько озу|оператив").containsMatchIn(t)) return Reply(Act.ram())
        if (rx("свободно.*(?:места|памяти)|сколько (?:свободного )?(?:места|памяти)").containsMatchIn(t)) return Reply(Act.storage())
        if (rx("есть ли интернет|какая сеть|тип подключения|активен ли vpn|к какой сети|есть ли связь|работает ли интернет").containsMatchIn(t)) return Reply(Act.network())
        if (rx("версия андроид|какая версия андроид|модель телефона|какой у меня телефон|прошивк|какой андроид").containsMatchIn(t)) return Reply(Act.system())
        if (rx("который час|сколько времени|какое сегодня число|какое число|какой сегодня день|какая сегодня дата|день недели|какая дата|скажи время").containsMatchIn(t)) return Reply(Act.timeNow())
        if (rx("^(?:где я|где я нахожусь|мое местоположение|мои координаты)").containsMatchIn(t)) return Reply(Act.location())
        return null
    }

    // ───────────── уведомления ─────────────
    private fun tryNotifs(text: String, lc: String, t: String): Reply? {
        val rep = rx("^ответь на уведомление\\s+(?:от\\s+)?(.+)$").find(lc)
        if (rep != null) {
            val rest = text.substring(rep.groups[1]!!.range.first).trim()
            val sep = rx("^(.+?)\\s*[:,]\\s*(.+)$").find(rest)
            var from: String
            var msg: String
            if (sep != null) {
                from = sep.groupValues[1].trim(); msg = sep.groupValues[2].trim()
            } else {
                val ms = Notifs.matchSender(rest)
                if (ms != null) { from = ms.first; msg = ms.second } else {
                    val sp = splitTarget(rest); from = sp.first; msg = sp.second
                }
            }
            if (msg.isBlank()) return Reply("Что ответить?")
            val target = Notifs.findReplyTarget(from) ?: return Reply(
                if (!Notifs.on()) "Дайте CORTEX доступ к уведомлениям (Настройки → Разрешения)." else "Не нашёл уведомление от «$from» с быстрым ответом.")
            val q = "Ответить $from: «$msg»?"
            return Reply(q, Confirm(q) { if (Notifs.send(target, msg)) "Ответил: $from." else "Не удалось отправить ответ." })
        }
        if (rx("что в уведомлениях|что у меня в уведомлениях|что в шторке|кто мне писал|что я пропустил|есть ли уведомления|прочитай уведомления|покажи уведомления|какие уведомления|мои уведомления|какие у меня уведомления").containsMatchIn(t))
            return Reply(Notifs.summary())
        return null
    }

    // ───────────── навигация, жесты, ввод текста, буфер ─────────────
    private fun tryNav(text: String, lc: String, t: String): Reply? {
        if (rx("^(?:домой|на рабочий стол|на главный экран|иди домой|сверни все приложения|сверни все)$").matches(t)) return Reply(Act.press("home"))
        if (rx("^(?:назад|нажми назад|вернись назад|вернись)$").matches(t)) return Reply(Act.press("back"))
        if (rx("открой недавние|недавние приложения|список окон|^недавние$").containsMatchIn(t)) return Reply(Act.press("recents"))
        if (rx("быстрые настройки|быстрых настроек").containsMatchIn(t)) return Reply(Act.press("quick_settings"))
        if (rx("(?:открой|покажи|опусти) шторк").containsMatchIn(t)) return Reply(Act.press("notifications"))
        if (rx("скриншот|снимок экрана").containsMatchIn(t) && t.has("сделай", "сними", "сделать")) return Reply(Act.press("screenshot"))

        val sw = rx("^(свайпни|свайп|пролистай|прокрути|листай|скролль|проскролль)\\s*(вверх|вниз|влево|вправо)").find(t)
        if (sw != null) {
            val d = A11y.normDir(sw.groupValues[2])
            return Reply(if (sw.groupValues[1].startsWith("свайп")) Act.swipe(d) else Act.scroll(d))
        }

        if (rx("^(?:что на экране|что на дисплее|прочитай экран|опиши экран|проанализируй экран|что у меня на экране)").containsMatchIn(t) ||
            t == "реши" || t.startsWith("реши задачу")) {
            if (!A11y.on()) return Reply(Act.NEED_A11Y)
            val s = A11y.screen(6000)
            if (s.isBlank()) return Reply("Экран пуст или защищён от чтения.")
            val q = if (t.startsWith("реши")) "Реши задачу, которая показана на экране." else "Опиши кратко, что на экране."
            return Reply("Читаю экран…", null, "$q\n\nСодержимое экрана:\n$s")
        }

        val hold = rx("^(?:зажми|удерживай|нажми и держи|долгое нажатие на)\\s+(?:на\\s+)?(.+)").find(lc)
        if (hold != null) return Reply(Act.longTap(hold.groupValues[1].trim()))
        val tap = rx("^(?:нажми|тапни|кликни|выбери|нажать|жми|ткни)\\s+(?:на\\s+)?(?:кнопку\\s+)?(.+)").find(lc)
        if (tap != null) return Reply(Act.tap(tap.groupValues[1].trim()))
        val wt = rx("^(?:подожди|жди|дождись)\\s*(?:пока\\s+)?(?:появится\\s+)?(.+)").find(lc)
        if (wt != null) {
            if (!A11y.on()) return Reply(Act.NEED_A11Y)
            val lbl = wt.groupValues[1].trim()
            return Reply(if (A11y.waitFor(lbl, 12000)) "«$lbl» появился." else "Не дождался «$lbl».")
        }

        val ty = rx("^(?:введи|впиши|напечатай|набери текст|вставь текст)\\s+(?:текст\\s+)?[\"«]?(.+?)[\"»]?(?:\\s+в\\s+поле\\s+(.+))?$").find(lc)
        if (ty != null) {
            val g1 = ty.groups[1]!!
            val msg = text.substring(g1.range.first, g1.range.last + 1)
            val field = ty.groups[2]?.value?.trim()
            val r = Act.typeText(msg, field, false)
            if (r == Act.CONFIRM) return Reply("В поле уже есть текст. Заменить его? (да/нет)", Confirm("Заменить текст в поле?") {
                val x = Act.typeText(msg, field, true)
                if (x == Act.CONFIRM) "Не удалось заменить текст." else x
            })
            return Reply(r)
        }

        if (rx("^(?:вставь из буфера|вставь буфер|вставь из буфера обмена)").containsMatchIn(t)) {
            val c = Act.clipGet() ?: return Reply("Буфер пуст или Android не даёт читать его из фона. Откройте CORTEX и повторите.")
            val r = Act.typeText(c, null, false)
            if (r == Act.CONFIRM) return Reply("В поле уже есть текст. Заменить его? (да/нет)", Confirm("Заменить текст в поле?") {
                val x = Act.typeText(c, null, true)
                if (x == Act.CONFIRM) "Не удалось заменить текст." else x
            })
            return Reply(r)
        }
        if (rx("(?:прочитай|покажи) буфер|что в буфере").containsMatchIn(t)) {
            val c = Act.clipGet() ?: return Reply("Буфер пуст или Android не даёт читать его из фона. Откройте CORTEX и повторите.")
            return Reply("В буфере: $c")
        }
        val cp = rx("^скопируй\\s+(.+)").find(lc)
        if (cp != null) {
            val s = text.substring(cp.groups[1]!!.range.first).trim()
            Act.clipSet(s)
            return Reply("Скопировал: $s")
        }
        return null
    }

    // ───────────── камера ─────────────
    private fun tryCamera(t: String): Reply? {
        if (rx("сделай (?:селфи|фото|снимок)|сфоткай|сфотографируй|^селфи$|сделать фото|сними селфи|открой камеру|запусти камеру").containsMatchIn(t))
            return Reply(Act.camera(false, t.has("селфи", "фронталь")))
        if (rx("запиши видео|запусти видеокамеру|сними видео|включи видеокамеру|начни запись видео").containsMatchIn(t))
            return Reply(Act.camera(true, false))
        return null
    }

    // ───────────── карты, интернет ─────────────
    private fun tryWeb(t: String): Reply? {
        val rt = rx("^(?:проложи|построй|проложить)\\s+(?:маршрут\\s+)?до\\s+(.+)|^как доехать до\\s+(.+)|^маршрут до\\s+(.+)").find(t)
        if (rt != null) return Reply(Act.route((rt.groupValues[1] + rt.groupValues[2] + rt.groupValues[3]).trim()))
        val mp = rx("^найди на карте\\s+(.+)").find(t)
        if (mp != null) return Reply(Act.mapSearch(mp.groupValues[1].trim()))
        val gp = rx("^найди\\s+(.+?)\\s+в\\s+(?:google play|гугл плей|плей маркете?|плее)$").find(t)
        if (gp != null) return Reply(Act.playStore(gp.groupValues[1].trim()))
        val ws = rx("^(?:найди в интернете|погугли|загугли|найди в гугле|поищи в интернете|поищи в гугле|найди в google)\\s+(.+)").find(t)
        if (ws != null) return Reply(Act.webSearch(ws.groupValues[1].trim()))
        val site = rx("^(?:открой сайт|зайди на сайт|зайди на|открой страницу|открой ссылку|перейди на сайт)\\s+(.+)").find(t)
        if (site != null) {
            val u = site.groupValues[1].trim().replace(" точка ", ".").replace(" ", "")
            return Reply(if (u.contains('.')) Act.openUrl(u) else Act.webSearch(site.groupValues[1].trim()))
        }
        return null
    }

    // ───────────── файлы ─────────────
    private fun tryFiles(t: String): Reply? {
        val sh = rx("^(?:поделись|отправь)\\s+файлом\\s+(.+)").find(t)
        if (sh != null) {
            val f = Act.findMedia("files", sh.groupValues[1].trim(), 1).firstOrNull() ?: return Reply("Файл не найден (или нет доступа к медиа).")
            return Reply(if (Act.shareMedia(f)) "Делюсь: ${f.name}" else "Не удалось поделиться файлом.")
        }
        val m = rx("^(найди|покажи|открой)\\s+(?:последн[а-яa-z0-9]+\\s+)?(файл|фото|видео|аудиофайл|аудио|картинку|изображение)\\s*(.*)").find(t)
        if (m == null) return null
        val kind = when (m.groupValues[2]) {
            "фото", "картинку", "изображение" -> "images"
            "видео" -> "video"
            "аудио", "аудиофайл" -> "audio"
            else -> "files"
        }
        val q = m.groupValues[3].trim()
        val items = Act.findMedia(kind, q, 5)
        if (items.isEmpty()) return Reply(if (Act.granted(Manifest.permission.READ_MEDIA_IMAGES) || Act.granted(Manifest.permission.READ_EXTERNAL_STORAGE))
            "Ничего не найдено." else "Нужен доступ к фото, видео и аудио (Настройки → Разрешения).")
        val open = m.groupValues[1] != "найди"
        if (open) Act.openMedia(items[0])
        return Reply((if (open) "Открываю: " else "Нашёл:\n") + items.joinToString("\n") { it.name })
    }

    // ───────────── конвертер и переводчик ─────────────
    private fun tryTools(t: String): Reply? {
        Translate.match(t)?.let { (p, l) -> Island.show("Перевожу…", -1, true); return Reply(Translate.run(p, l)) }
        Conv.fromText(t)?.let { return Reply(it) }
        if (rx("^(?:сколько будет|посчитай|вычисли|сколько получится)\\s").containsMatchIn(t) || rx("\\d\\s*(?:плюс|минус|умножить|разделить|процент)").containsMatchIn(t)) {
            Calc.fromText(more(t))?.let { return Reply("= $it") }
        }
        return null
    }

    /** Доп. слова для калькулятора: «корень из 16», «5 в квадрате», «2 в кубе». */
    private fun more(t: String): String = t
        .replace(rx("(\\d+(?:[.,]\\d+)?)\\s+в\\s+квадрате"), "($1^2)")
        .replace(rx("(\\d+(?:[.,]\\d+)?)\\s+в\\s+кубе"), "($1^3)")
        .replace(rx("(?:квадратный\\s+)?корень\\s+из\\s+(\\d+(?:[.,]\\d+)?)"), "($1^0.5)")

    // ───────────── калькулятор ─────────────
    private fun tryCalc(t: String): Reply? {
        val r = Calc.fromText(more(t)) ?: return null
        return Reply("= $r")
    }

    // ───────────── приложения ─────────────
    private fun pron(q: String): String =
        if (q in setOf("его", "ее", "её", "это", "это приложение", "его же")) Act.lastApp.ifBlank { q } else q

    private fun tryApps(t: String): Reply? {
        if (rx("^(?:покажи|какие|список)\\s+(?:установленные\\s+)?приложения|какие приложения установлены|покажи установленные приложения").containsMatchIn(t))
            return Reply(Act.listApps())
        val set = rx("^(?:открой|покажи)\\s+(?:настройки приложения|сведения о приложении|информацию о приложении)\\s+(.+)").find(t)
        if (set != null) return Reply(Act.appSettings(pron(set.groupValues[1].trim())))
        if (rx("^(?:открой|запусти)\\s+настройки$|^настройки$").containsMatchIn(t)) return Reply(Act.openSettings())
        if (t == "закрой" || t == "сверни") return Reply(Act.closeApp(null))
        val cl = rx("^(?:закрой|сверни|закрыть)\\s+(?:приложение\\s+)?(.+)").find(t)
        if (cl != null) return Reply(Act.closeApp(pron(cl.groupValues[1].trim())))
        val op = rx("^(?:открой|запусти|открыть|включи|зайди в|перейди в)\\s+(?:приложение\\s+)?(.+)").find(t)
        if (op != null) {
            val q = pron(op.groupValues[1].trim())
            // Сначала ищем сами (в т.ч. по звучанию и через ИИ-подсказку); только если совсем не нашли — отдаём задачу ИИ целиком
            val found = if (t.startsWith("включи")) Act.findApp(q) else Act.findAppSmart(q)
            if (found == null) return if (Ai.ready()) null else Reply("Не нашёл приложение «$q».")
            return Reply(Act.openApp(q))
        }
        return null
    }

    private fun tryHelp(t: String): Reply? {
        if (rx("^(?:что ты умеешь|что ты можешь|помощь|команды|help|список команд|что умеешь)").containsMatchIn(t)) return Reply(Help.short())
        return null
    }
}
