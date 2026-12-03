package com.insane.cortexai

import android.Manifest
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView

class SettingsScreen(val act: MainActivity) : Screen(act) {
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
        hcol.addView(DotText(act, "НАСТРОЙКИ", 2.4f), lp(WRAP, WRAP, 0f, 0, 2, 0, 6))
        hcol.addView(tv("ГОЛОС, ИИ, РАЗРЕШЕНИЯ И ВИД", 11.5f, C.sub).also { it.typeface = MONO; it.letterSpacing = 0.08f })
        head.addView(hcol, lp(0, WRAP, 1f))
        r.addView(head, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        body.setPadding(dp(12), 0, dp(12), dp(24))
        r.addView(scroll(body), lp(MATCH, 0, 1f))
        return r
    }

    private fun fill() {
        body.removeAllViews()
        profile()
        ai()
        tokens()
        voice()
        island()
        permissions()
        data()
        about()
    }

    private fun gap(v: View) { body.addView(v, lp(MATCH, WRAP, 0f, 0, 0, 0, 10)) }

    // ───────────── профиль ─────────────
    private fun profile() {
        val c1 = card("ПРОФИЛЬ")
        c1.addView(inputRow("Как к вам обращаться", "Имя", { Prefs.userName }, { Prefs.userName = it }))
        gap(c1)
    }

    // ───────────── ИИ ─────────────
    private fun ai() {
        val c1 = card("ИИ (любой OpenAI‑совместимый сервис)")
        c1.addView(tv("Провайдер", 13f, C.sub), lp(MATCH, WRAP, 0f, 0, 0, 0, 4))
        val presets = listOf(
            "OpenRouter" to "https://openrouter.ai/api/v1",
            "OpenAI" to "https://api.openai.com/v1",
            "DeepSeek" to "https://api.deepseek.com/v1",
            "Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai",
            "Claude" to "https://api.anthropic.com/v1",
            "Qwen" to "https://dashscope-intl.aliyuncs.com/compatible-mode/v1",
            "Groq" to "https://api.groq.com/openai/v1"
        )
        val row = hbox()
        for ((n, u) in presets) {
            row.addView(btn(n, Prefs.aiBase == u) { Prefs.aiBase = u; Prefs.aiModel = "auto"; Prefs.aiFallback = ""; Prefs.put("aiAutoPick", ""); fill() }, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
        }
        val hs = android.widget.HorizontalScrollView(act)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(row)
        c1.addView(hs)
        c1.addView(inputRow("Адрес API", "https://…/v1", { Prefs.aiBase }, { Prefs.aiBase = it.trim() }))
        c1.addView(inputRow("Ключ API (хранится только на телефоне)", "sk-…", { Prefs.aiKey }, { Prefs.aiKey = it.trim() }, true))
        val pick = Prefs.s("aiAutoPick")
        val label = if (Prefs.aiModel != "auto") Prefs.aiModel
        else if (Prefs.aiBase.contains("openrouter")) "Авто (OpenRouter)"
        else if (pick.isNotBlank()) "Авто → $pick" else "Авто (выберется сама)"
        c1.addView(tv("Модель: $label", 14f, C.text, true), lp(MATCH, WRAP, 0f, 0, 8, 0, 4))
        val mr = hbox()
        mr.addView(btn("Из списка") { pickModel(false) }, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
        mr.addView(btn("Авто") { Prefs.aiModel = "auto"; Prefs.put("aiAutoPick", ""); fill() }, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
        mr.addView(btn("Вручную") { ask("ID модели", "например: deepseek/deepseek-chat", if (Prefs.aiModel == "auto") "" else Prefs.aiModel) { m -> if (m.isNotBlank()) { Prefs.aiModel = m.trim(); fill() } } })
        c1.addView(mr)
        c1.addView(btn("Выбрать самую быструю", true) { fastPick() }, lp(WRAP, WRAP, 0f, 0, 8, 0, 0))
        c1.addView(tv("Резервная модель: " + (Prefs.aiFallback.ifBlank { "нет" }), 14f, C.text, true), lp(MATCH, WRAP, 0f, 0, 10, 0, 4))
        val fr = hbox()
        fr.addView(btn("Из списка") { pickModel(true) }, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
        fr.addView(btn("Убрать") { Prefs.aiFallback = ""; fill() })
        c1.addView(fr)
        c1.addView(choiceRow("Стиль ответов", listOf("0" to "Кратко", "1" to "Сбалансированно", "2" to "Подробно"),
            { Prefs.aiStyle.toString() }, { Prefs.aiStyle = it.toInt() }))
        c1.addView(choiceRow("Язык ответов", listOf("auto" to "Авто", "ru" to "Русский", "en" to "English"),
            { Prefs.aiLang }, { Prefs.aiLang = it }))
        c1.addView(switchRow("Полный ИИ-режим", "Любую фразу понимает ИИ и сам управляет телефоном: открывает чаты, пишет, нажимает, ставит будильники. Умнее, но нужен интернет и ответ на 1–3 с дольше.",
            { Prefs.aiFirst }, { Prefs.aiFirst = it }))
        c1.addView(switchRow("Управление телефоном через ИИ", "Модель сама открывает приложения, нажимает и вводит текст (инструменты). Если модель не поддерживает инструменты — отключится автоматически.",
            { Prefs.agentTools }, { Prefs.agentTools = it }))
        c1.addView(btn("Проверить подключение", true) { testAi() }, lp(WRAP, WRAP, 0f, 0, 8, 0, 0))
        gap(c1)
    }

    private fun usageText(): String =
        "Использовано с начала учёта: вход ${Prefs.tokIn} · выход ${Prefs.tokOut} (всего ${Prefs.tokIn + Prefs.tokOut})\n" +
            "Последний запрос: " + Prefs.tokLast.ifBlank { "—" }

    private fun tokens() {
        val c1 = card("ТОКЕНЫ И РАСХОД")
        c1.addView(tv("Токен — это кусочек текста (≈3–4 символа). Чем меньше лимит ответа и память диалога, тем быстрее и дешевле ответы.", 12f, C.sub), lp(MATCH, WRAP, 0f, 0, 0, 0, 4))
        val custom = edt("Своё значение, 0 — без лимита", Prefs.aiMaxTokens.toString())
        custom.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        c1.addView(choiceRow("Максимум токенов в ответе",
            listOf("256" to "256", "512" to "512", "1024" to "1024", "2048" to "2048", "4096" to "4096", "8192" to "8192", "0" to "Без лимита"),
            { Prefs.aiMaxTokens.toString() }, { v -> Prefs.aiMaxTokens = v.toInt(); custom.setText(v) }))
        custom.onChange { t ->
            val n = t.toIntOrNull()
            if (n != null && n in 0..200000) Prefs.aiMaxTokens = n
        }
        c1.addView(custom, lp(MATCH, WRAP, 0f, 0, 2, 0, 6))
        c1.addView(choiceRow("Память диалога (сколько прошлых сообщений отправлять)",
            listOf("0" to "Нет", "4" to "4", "10" to "10", "20" to "20"),
            { Prefs.aiHistory.toString() }, { Prefs.aiHistory = it.toInt() }))
        val use = tv(usageText(), 13f, C.text)
        c1.addView(use, lp(MATCH, WRAP, 0f, 0, 8, 0, 6))
        val row = hbox()
        row.addView(btn("Остаток на счёте", true) { checkBalance() }, lp(WRAP, WRAP, 0f, 0, 0, 8, 0))
        row.addView(btn("Сбросить счётчик") { Prefs.tokIn = 0; Prefs.tokOut = 0; Prefs.tokLast = ""; use.text = usageText() })
        c1.addView(row)
        c1.addView(tv("«≈» — оценка по длине текста: не все провайдеры присылают точный расход в потоковом режиме.", 11f, C.sub), lp(MATCH, WRAP, 0f, 0, 6, 0, 0))
        gap(c1)
    }

    private fun checkBalance() {
        toast("Проверяю…")
        bg {
            try {
                val r = Ai.balance()
                ui { AlertDialog.Builder(act, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle("Остаток и расход").setMessage(r).setPositiveButton("OK", null).show() }
            } catch (e: Exception) { ui { toast(e.message ?: "Ошибка") } }
        }
    }

    private fun fastPick() {
        toast("Ищу быструю модель…")
        bg {
            try {
                val id = Ai.autoPick()
                ui { Prefs.aiModel = id; toast("Выбрана быстрая модель: $id"); fill() }
            } catch (e: Exception) { ui { toast(e.message ?: "Ошибка") } }
        }
    }

    private fun testAi() {
        toast("Проверяю…")
        bg {
            try {
                val a = Ai.ask("Отвечай одним словом.", "Скажи: работает")
                ui { toast("ИИ ответил: " + a.take(60)) }
            } catch (e: Exception) { ui { toast(e.message ?: "Ошибка") } }
        }
    }

    private fun pickModel(fallback: Boolean) {
        toast("Загружаю список моделей…")
        bg {
            try {
                val ms = Ai.models()
                ui { modelDialog(ms, fallback) }
            } catch (e: Exception) { ui { toast("Не удалось получить список: " + (e.message ?: "")) } }
        }
    }

    private fun modelDialog(ms: List<String>, fallback: Boolean) {
        val box = vbox()
        box.setPadding(dp(16), dp(8), dp(16), 0)
        val q = edt("Поиск среди ${ms.size} моделей")
        box.addView(q, lp())
        val lv = ListView(act)
        box.addView(lv, lp(MATCH, dp(320)))
        var shown: List<String> = ms
        val ad = ArrayAdapter<String>(act, android.R.layout.simple_list_item_1, ArrayList(ms))
        lv.adapter = ad
        val dlg = AlertDialog.Builder(act, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle(if (fallback) "Резервная модель" else "Модель").setView(box).setNegativeButton("Отмена", null).create()
        q.onChange { s ->
            val f = ms.filter { it.lowercase().contains(s.lowercase().trim()) }
            shown = f
            ad.clear()
            ad.addAll(f)
            ad.notifyDataSetChanged()
        }
        lv.setOnItemClickListener { _, _, pos, _ ->
            if (pos < shown.size) {
                if (fallback) Prefs.aiFallback = shown[pos] else Prefs.aiModel = shown[pos]
                dlg.dismiss()
                fill()
            }
        }
        dlg.show()
    }

    // ───────────── голос ─────────────
    private fun voice() {
        // Имя ассистента: на него он откликается и так себя называет
        val cn = card("ИМЯ АССИСТЕНТА")
        val nameRow = hbox()
        val nameTv = tv(Bot.name(), 20f, C.text, true)
        nameRow.addView(nameTv, lp(0, WRAP, 1f))
        nameRow.addView(btn("Изменить", true) {
            ask("Как зовут ассистента?", "Например: Джарвис", Bot.name()) { n ->
                val err = Bot.rename(n)
                if (err != null) toast(err) else { toast("Теперь меня зовут ${Bot.name()}"); if (Voice.running) bg { Voice.stop(); Voice.start() }; fill() }
            }
        })
        cn.addView(nameRow)
        cn.addView(tv("Откликается на «${Bot.spoken()}». Если не слышит имя — нажмите «Научить произношению» и скажите его пару раз.", 12f, C.sub), lp(MATCH, WRAP, 0f, 0, 6, 0, 8))
        val nr2 = hbox()
        nr2.addView(btn("Научить произношению") {
            if (!Voice.hasModel()) { toast("Сначала скачайте модель распознавания ниже"); return@btn }
            toast("Скажите имя: «${Bot.spoken()}»")
            Voice.learnName { r -> ui { toast(r) } }
        }, lp(WRAP, WRAP, 0f, 0, 0, 6, 0))
        if (Bot.extras().isNotEmpty()) nr2.addView(btn("Сбросить") { Prefs.wakeExtra = ""; fill() })
        cn.addView(nr2)
        if (!Bot.isDefault()) cn.addView(btn("Вернуть «Cortex»") { Bot.rename("Cortex"); fill() }, lp(WRAP, WRAP, 0f, 0, 6, 0, 0))
        body.addView(cn, lp(MATCH, WRAP, 0f, 0, 0, 0, 12))

        val c1 = card("ГОЛОС")
        c1.addView(switchRow("Слово-активация «${Bot.spoken()}»", "Слушает в фоне (офлайн). Говорите команду целиком: «${Bot.spoken()}, громче».",
            { Prefs.wake }, { v ->
                if (v) {
                    val e = VoiceCtl.start(act)
                    if (e != null) { toast(e); Prefs.wake = false; fill() }
                } else VoiceCtl.stop(act)
            }))
        c1.addView(switchRow("Ждать команду после «${Bot.spoken()}»", "Если сказали только слово-активацию — слушать следующую фразу",
            { Prefs.wakeTwoStep }, { Prefs.wakeTwoStep = it }))
        c1.addView(choiceRow("Язык распознавания", listOf("ru" to "Русский", "en" to "English"), { Prefs.voiceLang }, { v ->
            Prefs.voiceLang = v
            if (Voice.running) bg { Voice.stop(); Voice.start() }
            fill()
        }))
        val st = tv(if (Voice.hasModel()) "Модель распознавания установлена ✓" else "Модель не скачана (≈45 МБ, нужен интернет один раз)", 13f,
            if (Voice.hasModel()) C.acc else C.bad)
        c1.addView(st, lp(MATCH, WRAP, 0f, 0, 4, 0, 6))
        if (!Voice.hasModel()) {
            c1.addView(btn("Скачать модель", true) { download(st) })
        }
        c1.addView(choiceRow("Мессенджер для «Отправь маме …»", listOf("" to "Авто", "telegram" to "Telegram", "ayugram" to "AyuGram", "whatsapp" to "WhatsApp", "max" to "MAX", "vk" to "VK", "viber" to "Viber", "sms" to "SMS"),
            { Prefs.msgApp }, { Prefs.msgApp = it }))
        c1.addView(choiceRow("Пауза перед отправкой (можно сказать «стоп»)", listOf("0" to "Нет", "3" to "3 с", "5" to "5 с"),
            { Prefs.sendDelay.toString() }, { Prefs.sendDelay = it.toInt() }))
        c1.addView(switchRow("Спрашивать перед отправкой", "Выключено — сообщение уходит сразу", { Prefs.msgConfirm }, { Prefs.msgConfirm = it }))
        c1.addView(switchRow("Озвучивать ответы", "Читать ответы вслух", { Prefs.speak }, { Prefs.speak = it }))
        c1.addView(switchRow("Продолжать диалог без нажатий", "После ответа снова слушать (кнопка «Диалог» в чате)", { Prefs.contDialog }, { Prefs.contDialog = it }))
        c1.addView(switchRow("Команды фонарика", "«Включи фонарик», «посвети», «выключи свет»", { Prefs.flashCmd }, { Prefs.flashCmd = it }))
        c1.addView(choiceRow("Энергопотребление прослушивания", listOf("0" to "Экономный", "1" to "Сбалансированный", "2" to "Максимальный"),
            { Prefs.power.toString() }, { Prefs.power = it.toInt() }))
        c1.addView(tv("Экономный: не слушает при выключенном экране.", 12f, C.sub))
        gap(c1)
    }

    private fun download(st: TextView) {
        st.text = "Скачиваю… 0%"
        Voice.download(Prefs.voiceLang, { p -> st.text = "Скачиваю и распаковываю… $p%" }, { err ->
            if (err == null) { toast("Модель установлена"); fill() } else { st.text = err; st.setTextColor(C.bad) }
        })
    }

    // ───────────── островок ─────────────
    private fun island() {
        val c1 = card("ОСТРОВОК")
        c1.addView(choiceRow("Режим", listOf("0" to "Постоянный", "1" to "По вызову", "2" to "Выключен"),
            { Prefs.islandMode.toString() }, { v ->
                Prefs.islandMode = v.toInt()
                if (v == "0") Island.idle() else if (v == "2") Island.hide()
            }))
        c1.addView(btn("Показать пример", true) { if (Island.can()) Island.preview() else toast("Нужно разрешение «Поверх других приложений» (раздел ниже)") },
            lp(WRAP, WRAP, 0f, 0, 4, 0, 6))
        c1.addView(choiceRow("Цвет", Island.COLORS.keys.map { it to Tx.cap(it) }, { Prefs.isColor }, { Prefs.isColor = it; Island.preview() }))
        c1.addView(seekRow("Размер, %", 50, 125, { Prefs.isSize }, { Prefs.isSize = it; Island.preview() }))
        c1.addView(seekRow("Непрозрачность, %", 20, 100, { Prefs.isAlpha }, { Prefs.isAlpha = it; Island.preview() }))
        c1.addView(seekRow("Ширина, %", 50, 200, { Prefs.isW }, { Prefs.isW = it; Island.preview() }))
        c1.addView(seekRow("Высота, %", 50, 200, { Prefs.isH }, { Prefs.isH = it; Island.preview() }))
        c1.addView(seekRow("Скругление углов", 0, 40, { Prefs.isRadius }, { Prefs.isRadius = it; Island.preview() }))
        c1.addView(seekRow("Смещение по горизонтали", -200, 200, { Prefs.isX }, { Prefs.isX = it; Island.preview() }))
        c1.addView(seekRow("Отступ сверху", 0, 300, { Prefs.isY }, { Prefs.isY = it; Island.preview() }))
        c1.addView(switchRow("Рамка", null, { Prefs.isBorder }, { Prefs.isBorder = it; Island.preview() }))
        c1.addView(choiceRow("Анимация", listOf("плавная" to "Плавная", "короткая" to "Короткая", "без анимации" to "Без анимации"),
            { Prefs.isAnim }, { Prefs.isAnim = it }))
        c1.addView(choiceRow("Что показывать", listOf("статус" to "Статус", "прогресс" to "Прогресс", "результат" to "Результат", "смайлик" to "Смайлик", "символ" to "Символ"),
            { Prefs.isContent }, { Prefs.isContent = it; Island.preview() }))
        c1.addView(btn("Вернуть стандартное оформление") {
            Prefs.isSize = 100; Prefs.isAlpha = 95; Prefs.isW = 100; Prefs.isH = 100; Prefs.isRadius = 22; Prefs.isBorder = false
            Prefs.isColor = "графит"; Prefs.isAnim = "плавная"; Prefs.isContent = "статус"; Prefs.isX = 0; Prefs.isY = 28
            Island.refresh(); fill()
        }, lp(WRAP, WRAP, 0f, 0, 8, 0, 0))
        c1.addView(tv("Островок скрывается в альбомной ориентации. Голосом: «сдвинь островок влево», «прозрачнее», «цвет мята», «размер 80%».", 12f, C.sub), lp(MATCH, WRAP, 0f, 0, 8, 0, 0))
        gap(c1)
    }

    // ───────────── разрешения ─────────────
    private class P(val title: String, val sub: String, val ok: () -> Boolean, val fix: () -> Unit)

    private fun req(vararg p: String) { act.requestPermissions(arrayOf(*p), 21) }

    private fun open(action: String, pkg: Boolean = false) {
        val i = Intent(action)
        if (pkg) i.data = Uri.parse("package:" + act.packageName)
        try { act.startActivity(i) } catch (e: Exception) {
            try { act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + act.packageName))) } catch (e2: Exception) { }
        }
    }

    private fun secure(key: String): String = Settings.Secure.getString(act.contentResolver, key) ?: ""

    private fun perms(): List<P> {
        val l = ArrayList<P>()
        val media = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        l.add(P("Микрофон", "Голосовые команды, слово-активация", { Act.granted(Manifest.permission.RECORD_AUDIO) }) { req(Manifest.permission.RECORD_AUDIO) })
        l.add(P("Уведомления (показ)", "Напоминания и значок прослушивания",
            { Build.VERSION.SDK_INT < 33 || Act.granted(Manifest.permission.POST_NOTIFICATIONS) }) { req(Manifest.permission.POST_NOTIFICATIONS) })
        l.add(P("Поверх других приложений", "«Островок»", { Island.can() }) { open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true) })
        l.add(P("Спец. возможности → CORTEX", "Нажатия, ввод текста, жесты, чтение экрана, переключатели",
            { A11y.on() || secure(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).contains(act.packageName + "/") }) { open(Settings.ACTION_ACCESSIBILITY_SETTINGS) })
        l.add(P("Доступ к уведомлениям", "Чтение, ответы, «что играет», «лайк»",
            { Notifs.on() || secure("enabled_notification_listeners").contains(act.packageName) }) { open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) })
        l.add(P("Изменение системных настроек", "Яркость, частота экрана, автоповорот",
            { Settings.System.canWrite(act) }) { open(Settings.ACTION_MANAGE_WRITE_SETTINGS, true) })
        l.add(P("Контакты", "Звонки и SMS по имени", { Act.granted(Manifest.permission.READ_CONTACTS) }) { req(Manifest.permission.READ_CONTACTS) })
        l.add(P("Отправка SMS", "SMS уходят сами, даже на заблокированном экране", { Act.granted(Manifest.permission.SEND_SMS) }) { req(Manifest.permission.SEND_SMS) })
        l.add(P("Ответы на звонки", "«Ответь на звонок», «сбрось»", { Act.granted(Manifest.permission.ANSWER_PHONE_CALLS) }) { req(Manifest.permission.ANSWER_PHONE_CALLS) })
        l.add(P("Геолокация", "«Где я»", { Act.granted(Manifest.permission.ACCESS_FINE_LOCATION) }) { req(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) })
        l.add(P("Фото, видео, аудио", "Поиск и открытие файлов",
            { Act.granted(Manifest.permission.READ_MEDIA_IMAGES) || Act.granted(Manifest.permission.READ_EXTERNAL_STORAGE) }) { req(*media) })
        l.add(P("Точные будильники", "Напоминания ровно в срок",
            { Build.VERSION.SDK_INT < 31 || act.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() }) { open(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, true) })
        l.add(P("«Не беспокоить»", "Беззвучный режим и переключение DND",
            { act.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted }) { open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) })
        l.add(P("Без ограничений батареи", "Чтобы прослушивание не засыпало",
            { act.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(act.packageName) }) { open(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, true) })
        l.add(P("Цифровой помощник Android", "Вызов CORTEX долгим нажатием кнопки питания/домой",
            { secure("assistant").contains(act.packageName) }) { open(Settings.ACTION_VOICE_INPUT_SETTINGS) })
        return l
    }

    private fun permissions() {
        val c1 = card("РАЗРЕШЕНИЯ (МАСТЕР)")
        c1.addView(tv("Нажмите на пункт, чтобы выдать доступ. Вернётесь в приложение — статус обновится.", 12f, C.sub), lp(MATCH, WRAP, 0f, 0, 0, 0, 6))
        for (p in perms()) {
            val ok = try { p.ok() } catch (e: Exception) { false }
            val row = hbox()
            row.setPadding(0, dp(7), 0, dp(7))
            row.addView(tv(if (ok) "Вкл" else "Выкл", 13f, if (ok) C.acc else C.sub, true), lp(WRAP, WRAP, 0f, 0, 0, 10, 0))
            val col = vbox()
            col.addView(tv(p.title, 14f, if (ok) C.text else C.acc, true))
            col.addView(tv(p.sub, 12f, C.sub))
            row.addView(col, lp(0, WRAP, 1f))
            if (!ok) row.setOnClickListener { p.fix() }
            c1.addView(row)
        }
        c1.addView(actionRow("Фон и автозапуск (iQOO / vivo / Xiaomi и др.)",
            "Откройте «О приложении» и включите: Автозапуск, Работа в фоне / Без ограничений, Всплывающие окна в фоне.") {
            open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true)
        })
        gap(c1)
    }

    // ───────────── данные ─────────────
    private fun data() {
        val c1 = card("ДАННЫЕ")
        c1.addView(actionRow("Очистить историю чатов", null) { confirmDlg("Удалить все сохранённые чаты?") { ChatStore.clearAll(); toast("Готово") } })
        c1.addView(actionRow("Очистить память ассистента", null) { confirmDlg("Забыть всё, что я о вас помню?") { Store.saveFacts(emptyList()); toast("Готово") } })
        c1.addView(actionRow("Экспортировать текущий чат", null) {
            act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ChatStore.export(ChatStore.cur)), "Экспорт"))
        })
        c1.addView(actionRow("Сбросить все данные и настройки", "Чаты, память, напоминания, списки, сценарии, ключ ИИ") {
            confirmDlg("Удалить ВСЕ данные CORTEX и сбросить настройки?") {
                VoiceCtl.stop(act)
                Reminders.clearAll()
                Island.hide()
                Prefs.clearAll()
                ChatStore.clearAll()
                toast("Сброшено")
                fill()
            }
        })
        gap(c1)
    }

    private fun about() {
        val c1 = card("О ПРИЛОЖЕНИИ")
        c1.addView(tv("Cortex 0.8.2 — голосовой ассистент для Android: локальные команды без интернета, ИИ-чат с управлением телефоном, сценарии, «островок».", 13f, C.sub), lp(MATCH, WRAP, 0f, 0, 0, 0, 6))
        c1.addView(tv("Приватность: ключ ИИ, чаты, память и списки хранятся только на телефоне. Тексты уведомлений нигде не сохраняются. В ИИ уходит только то, что вы пишете, и (по вашей команде) текст экрана.", 12f, C.sub))
        c1.addView(actionRow("Что умею (полный список команд)", null) {
            val t = tv(Help.FULL, 14f)
            t.setPadding(dp(16), dp(8), dp(16), dp(24))
            val r = vbox()
            val h = hbox()
            h.setPadding(dp(8), dp(12), dp(8), dp(8))
            h.addView(iconBtn("←") { act.popOverlay() })
            h.addView(tv("Что умею", 18f, C.text, true))
            r.addView(h, lp())
            r.addView(scroll(t), lp(MATCH, 0, 1f))
            act.pushOverlay(r)
        })
        gap(c1)
    }
}
