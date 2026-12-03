package com.insane.cortexai

import org.json.JSONArray
import org.json.JSONObject

/** Цикл «модель → инструменты → результат», максимум ~80 шагов. */
object Agent {
    private fun p(type: String, desc: String): JSONObject = JSONObject().put("type", type).put("description", desc)

    /** Инструменты только для чтения: после них ИИ всё равно нужно продолжить. */
    private val READ_ONLY = setOf("read_screen", "read_device", "read_location", "read_clipboard", "read_media", "file_search", "search_apps")

    private fun fn(name: String, desc: String, props: JSONObject = JSONObject(), req: List<String> = emptyList()): JSONObject {
        // «done» — ИИ сразу помечает последнее действие, и мы не ждём от него ещё одного ответа (в 2 раза быстрее)
        if (name !in READ_ONLY) props.put("done", JSONObject().put("type", "boolean")
            .put("description", "true, если этим действием задача пользователя полностью выполнена и больше ничего делать не нужно"))
        val params = JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(req))
        return JSONObject().put("type", "function")
            .put("function", JSONObject().put("name", name).put("description", desc).put("parameters", params))
    }

    private val tools: JSONArray by lazy {
        val t = JSONArray()
        t.put(fn("open_app", "Открыть приложение по названию", JSONObject().put("name", p("string", "Название приложения")), listOf("name")))
        t.put(fn("search_apps", "Найти установленные приложения по названию", JSONObject().put("query", p("string", "Часть названия")), listOf("query")))
        t.put(fn("open_web", "Открыть ссылку в браузере", JSONObject().put("url", p("string", "URL")), listOf("url")))
        t.put(fn("open_quick_settings", "Открыть шторку быстрых настроек"))
        t.put(fn("press_key", "Системная кнопка", JSONObject().put("key", p("string", "home | back | recents | notifications | quick_settings | screenshot")), listOf("key")))
        t.put(fn("tap_element", "Нажать элемент на экране по подписи", JSONObject().put("label", p("string", "Текст или описание элемента")), listOf("label")))
        t.put(fn("type_text", "Ввести текст в поле ввода", JSONObject()
            .put("text", p("string", "Текст"))
            .put("field", p("string", "Название поля (необязательно)"))
            .put("replace", p("boolean", "Заменить уже введённый текст")), listOf("text")))
        t.put(fn("scroll_screen", "Прокрутить экран", JSONObject().put("direction", p("string", "up | down | left | right")), listOf("direction")))
        t.put(fn("set_switch", "Включить/выключить переключатель на текущем экране настроек", JSONObject()
            .put("label", p("string", "Подпись переключателя (необязательно)"))
            .put("on", p("boolean", "Включить?")), listOf("on")))
        t.put(fn("set_brightness", "Яркость экрана", JSONObject().put("percent", p("integer", "0-100")), listOf("percent")))
        t.put(fn("set_media_volume", "Громкость мультимедиа", JSONObject().put("percent", p("integer", "0-100")), listOf("percent")))
        t.put(fn("set_refresh_rate", "Частота экрана", JSONObject().put("hz", p("integer", "60, 90, 120")), listOf("hz")))
        t.put(fn("read_device", "Состояние телефона", JSONObject().put("what", p("string", "battery | storage | memory | network | system | time | all"))))
        t.put(fn("read_location", "Текущее местоположение"))
        t.put(fn("read_clipboard", "Содержимое буфера обмена"))
        t.put(fn("read_media", "Последние фото/видео/аудио на телефоне", JSONObject()
            .put("kind", p("string", "images | video | audio"))
            .put("limit", p("integer", "Сколько записей"))))
        t.put(fn("file_search", "Найти файл по имени", JSONObject().put("query", p("string", "Часть имени")), listOf("query")))
        t.put(fn("media_search", "Найти и включить музыку в плеере", JSONObject().put("query", p("string", "Трек, исполнитель, альбом")), listOf("query")))
        t.put(fn("camera_photo", "Открыть камеру для фото", JSONObject().put("selfie", p("boolean", "Фронтальная камера"))))
        t.put(fn("camera_video", "Открыть видеокамеру"))
        t.put(fn("lock_screen", "Заблокировать телефон"))
        t.put(fn("notification_reply", "Ответить на уведомление мессенджера", JSONObject()
            .put("from", p("string", "Имя отправителя"))
            .put("text", p("string", "Текст ответа")), listOf("from", "text")))
        t.put(fn("read_screen", "Прочитать текст текущего экрана"))
        t.put(fn("cortex_command", "Выполнить встроенную быструю команду Cortex по-русски, как её сказал бы человек. Работает мгновенно и надёжно: " +
            "громкость, яркость, фонарик, Wi-Fi/Bluetooth, будильник, таймер, напоминание, списки, заметки, музыка (пауза/дальше/включи песню), " +
            "звонок контакту, SMS, погода/время/заряд, калькулятор, конвертер, перевод, свои команды пользователя. Пример: «поставь будильник на 7:30».",
            JSONObject().put("text", p("string", "Команда по-русски")), listOf("text")))
        t.put(fn("send_message", "Отправить сообщение человеку или в чат в мессенджере (сам откроет нужный чат и нажмёт «Отправить»)", JSONObject()
            .put("app", p("string", "telegram | whatsapp | max | vk | viber | sms (если не сказано — пусто)"))
            .put("chat", p("string", "Имя контакта или название чата/группы, например «Мама» или «Картинки»"))
            .put("text", p("string", "Текст сообщения")), listOf("chat", "text")))
        t.put(fn("open_chat", "Открыть чат с человеком или группой в мессенджере (без отправки)", JSONObject()
            .put("app", p("string", "telegram | whatsapp | max | vk | viber"))
            .put("chat", p("string", "Имя или название чата")), listOf("chat")))
        t.put(fn("send_to_open_chat", "Написать и отправить текст в чат, который сейчас открыт на экране", JSONObject()
            .put("text", p("string", "Текст")), listOf("text")))
        t
    }

    private fun label(name: String, a: JSONObject): String = when (name) {
        "cortex_command" -> a.optString("text").replaceFirstChar { it.uppercaseChar() }
        "send_message" -> "Пишу «" + a.optString("chat") + "»"
        "open_chat" -> "Открываю чат «" + a.optString("chat") + "»"
        "send_to_open_chat" -> "Отправляю в чат"
        "open_app" -> "Открываю " + a.optString("name")
        "tap_element" -> "Нажимаю «" + a.optString("label") + "»"
        "type_text" -> "Ввожу текст"
        "read_screen" -> "Читаю экран"
        "scroll_screen" -> "Листаю"
        "set_switch" -> "Переключаю"
        else -> "Выполняю: $name"
    }

    private fun afterUi(r: String): String {
        val s = if (A11y.on()) A11y.waitStable(700) else ""
        return r + (if (s.isNotBlank()) "\nЭкран:\n$s" else "")
    }

    /** Открыли приложение — сразу ждём его окно и отдаём модели экран, чтобы ей не нужен был лишний шаг read_screen. */
    private fun afterOpen(r: String): String {
        val p = Act.lastPkg
        if (!A11y.on() || p == null || !r.startsWith("Открываю")) return r
        A11y.waitPkg(p, 3000)
        return afterUi(r)
    }

    /** Что сейчас на экране (если пользователь не в самом Cortex) — чтобы ИИ понимал «отправь сюда», «нажми это». */
    private fun screenContext(): String {
        if (!A11y.on()) return ""
        val p = A11y.pkg() ?: return ""
        if (p == App.inst.packageName || Lock.locked()) return ""
        val label = Act.apps().firstOrNull { it.pkg == p }?.label ?: p
        val s = A11y.screen(1200)
        return "\n\n[Контекст: сейчас на экране открыто приложение «$label»" + (if (A11y.hasInput()) ", есть поле ввода (вероятно, открыт чат)" else "") +
            ". Текст экрана:\n$s]"
    }

    private val UI_TOOLS = setOf("tap_element", "type_text", "scroll_screen", "set_switch", "press_key", "read_screen", "send_to_open_chat", "open_quick_settings")

    private fun exec(name: String, a: JSONObject): String {
        if (name !in setOf("read_screen", "read_device", "read_location", "read_clipboard", "read_media", "file_search", "search_apps")) acted = true
        if (name in UI_TOOLS && !Lock.ensure()) return Lock.deferCurrent()
        return try {
            when (name) {
                "open_app" -> { Act.lastPkg = null; afterOpen(Act.openApp(a.optString("name"))) }
                "search_apps" -> Act.searchApps(a.optString("query")).joinToString(", ").ifBlank { "Ничего не найдено" }
                "open_web" -> Act.openUrl(a.optString("url"))
                "open_quick_settings" -> Act.press("quick_settings")
                "press_key" -> afterUi(Act.press(a.optString("key")))
                "tap_element" -> afterUi(Act.tap(a.optString("label")))
                "type_text" -> {
                    val r = Act.typeText(a.optString("text"), a.optString("field").ifBlank { null }, a.optBoolean("replace"))
                    if (r == Act.CONFIRM) "Поле не пустое. Повторите вызов с replace=true, если нужно заменить текст." else afterUi(r)
                }
                "scroll_screen" -> afterUi(Act.scroll(a.optString("direction", "down")))
                "set_switch" -> afterUi(Act.setSwitch(a.optString("label").ifBlank { null }, a.optBoolean("on", true)))
                "set_brightness" -> Act.brightnessSet(a.optInt("percent", 50))
                "set_media_volume" -> Act.volSet("media", a.optInt("percent", 50))
                "set_refresh_rate" -> Act.refreshSet(a.optInt("hz", 60))
                "read_device" -> Act.deviceInfo(a.optString("what", "all"))
                "read_location" -> Act.location()
                "read_clipboard" -> Act.clipGet() ?: "Буфер пуст или недоступен (Android 10+ даёт читать его только приложению на переднем плане)."
                "read_media" -> {
                    val items = Act.findMedia(a.optString("kind", "images"), "", a.optInt("limit", 5).coerceIn(1, 15))
                    if (items.isEmpty()) "Ничего не найдено или нет доступа к медиа." else items.joinToString("\n") { it.name }
                }
                "file_search" -> {
                    val items = Act.findMedia("files", a.optString("query"), 8)
                    if (items.isEmpty()) "Ничего не найдено или нет доступа к файлам." else items.joinToString("\n") { it.name }
                }
                "media_search" -> Act.playSearch(a.optString("query"))
                "camera_photo" -> Act.camera(false, a.optBoolean("selfie"))
                "camera_video" -> Act.camera(true, false)
                "lock_screen" -> Act.lock()
                "notification_reply" -> {
                    val t = Notifs.findReplyTarget(a.optString("from"))
                    if (t == null) "Не нашёл уведомление от «${a.optString("from")}» с быстрым ответом."
                    else if (Notifs.send(t, a.optString("text"))) "Ответ отправлен." else "Не удалось отправить ответ."
                }
                "read_screen" -> Act.readScreen().take(3000)
                "cortex_command" -> {
                    val r = Router.route(a.optString("text"), false)
                    if (r == null) "Встроенной команды для этого нет — сделай задачу другими инструментами." else r.text
                }
                "send_message" -> {
                    val app = a.optString("app").lowercase().ifBlank { Act.defaultMessenger() }
                    val chat = a.optString("chat")
                    val text = a.optString("text")
                    if (app == "sms") {
                        val c = Act.bestContact(chat)
                        if (c == null) "Контакт «$chat» не найден." else Act.smsSend(c.second, text, c.first)
                    } else Act.messenger(app, chat, text)
                }
                "open_chat" -> afterUi(Act.openChat(a.optString("app").lowercase().ifBlank { Act.defaultMessenger() }, a.optString("chat")))
                "send_to_open_chat" -> Act.sendHere(a.optString("text"))
                else -> "Неизвестный инструмент: $name"
            }
        } catch (e: Exception) {
            "Ошибка: " + e.message
        }
    }

    private fun callModel(msgs: JSONArray, useTools: Boolean): JSONObject {
        val t = if (useTools) tools else null
        val main = Ai.modelOrPick()
        var last: Exception? = null
        for ((i, m) in (listOf(main, main) + Ai.backups(main)).withIndex()) {
            if (Assistant.cancelFlag) break
            try {
                return Ai.call(msgs, t, m)
            } catch (e: Exception) {
                last = e
                if (!Ai.transient(e) && !(i == 0 && Prefs.aiFallback.isNotBlank())) throw e
                if (i == 0) Thread.sleep(700)
            }
        }
        throw last ?: RuntimeException("Сервер ИИ перегружен, попробуйте чуть позже.")
    }

    fun baseMessages(prompt: String, tools: Boolean): JSONArray {
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", Ai.system(tools)))
        var hist = ChatStore.cur.msgs.filter { (it.role == "user" || it.role == "assistant") && it.text.isNotBlank() }.takeLast(Math.max(0, Prefs.aiHistory) + 1)
        if (hist.isNotEmpty() && hist.last().role == "user") hist = hist.dropLast(1)
        if (hist.size > Prefs.aiHistory) hist = hist.takeLast(Math.max(0, Prefs.aiHistory))
        for (m in hist) msgs.put(JSONObject().put("role", m.role).put("content", m.text.take(1500)))
        msgs.put(JSONObject().put("role", "user").put("content", prompt))
        return msgs
    }

    private val ACT = rx("(открой|запусти|нажми|тапни|кликни|введи|впиши|включи|выключи|отключи|настрой|перейди|зайди|скриншот|прокрути|пролистай|свайп|удали|установи|скачай|отправь|позвони|набери|измени|смени|поставь|скопируй|вставь|в приложении|в настройках|open |tap |click )")

    /** Инструменты нужны только для задач на телефоне; обычные вопросы идут быстрым потоковым путём. */
    fun needsTools(p: String): Boolean {
        if (!Prefs.agentTools) return false
        if (Prefs.aiFirst) return true
        if (p.contains("Содержимое экрана:") || p.startsWith("Вот состояние")) return false
        return ACT.containsMatchIn(Tx.lc(p))
    }

    /** Потоковый ответ (основная модель, затем резервная — если основная упала до первого слова). */
    fun streamAnswer(msgs: JSONArray, onDelta: (String) -> Unit): String {
        var got = false
        val main = Ai.modelOrPick()
        var last: Exception? = null
        // Основная модель (с одним повтором при перегрузке), потом запасные
        for ((i, m) in (listOf(main, main) + Ai.backups(main)).withIndex()) {
            if (Assistant.cancelFlag) break
            try {
                return Ai.stream(msgs, m) { d -> got = true; onDelta(d) }
            } catch (e: Exception) {
                last = e
                if (got || !Ai.transient(e)) throw e
                if (i == 0) Thread.sleep(700) else Island.show("Сервер занят — пробую $m…", -1, true)
            }
        }
        throw last ?: RuntimeException("Сервер ИИ перегружен, попробуйте чуть позже.")
    }

    /** ИИ уже успел что-то сделать на телефоне в этом запросе (чтобы при ошибке не повторить действие дважды). */
    @Volatile var acted = false

    fun run(prompt: String, step: (String) -> Unit): String {
        acted = false
        val msgs = baseMessages(prompt + screenContext(), true)
        var useTools = Prefs.agentTools
        val seen = HashMap<String, Int>()
        var n = 0
        while (n < 80) {
            n++
            if (Assistant.cancelFlag) return "Остановлено."
            val msg: JSONObject
            try {
                msg = callModel(msgs, useTools)
            } catch (e: Exception) {
                if (Assistant.cancelFlag) return "Остановлено."
                if (useTools && (e.message ?: "").contains("tool", true)) { useTools = false; continue }
                throw e
            }
            val calls = msg.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) return Ai.text(msg).ifBlank { "Готово." }
            msgs.put(msg)
            var allDone = true
            var lastRes = ""
            for (k in 0 until calls.length()) {
                val call = calls.getJSONObject(k)
                val f = call.getJSONObject("function")
                val name = f.optString("name")
                val args = try { JSONObject(f.optString("arguments", "{}").ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
                step(label(name, args))
                val sig = name + args.toString()
                val cnt = (seen[sig] ?: 0) + 1
                seen[sig] = cnt
                val res = if (cnt > 2 && name != "read_screen") "Повтор заблокирован: это же действие уже выполнялось дважды. Измените подход или завершите задачу." else exec(name, args)
                msgs.put(JSONObject().put("role", "tool").put("tool_call_id", call.optString("id")).put("content", res.take(3500)))
                if (Assistant.cancelFlag) return "Остановлено."
                val ok = !rx("^(?:не |ошибка|повтор|телефон заблокирован)|не нашёл|не нашел|не найден|не удалось|не могу").containsMatchIn(Tx.lc(res))
                if (!args.optBoolean("done", false) || !ok || name in READ_ONLY) allDone = false
                lastRes = res.substringBefore("\nЭкран:").trim()
            }
            // ИИ сам сказал, что это был последний шаг, и всё прошло успешно — отвечаем сразу, без ещё одного запроса
            if (allDone && lastRes.isNotBlank()) return lastRes
        }
        return "Достигнут лимит шагов (80). Могу продолжить, если напишете «продолжи»."
    }
}
