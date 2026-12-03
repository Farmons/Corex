package com.insane.cortexai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date

/** Клиент любого OpenAI-совместимого API (OpenRouter, OpenAI, DeepSeek, Groq, Gemini-compat и т.д.). */
object Ai {
    @Volatile private var conn: HttpURLConnection? = null

    fun abort() { try { conn?.disconnect() } catch (e: Exception) { } }

    @Volatile private var warmAt = 0L

    /** Заранее открываем соединение с сервером ИИ (DNS + TLS), пока пользователь ещё договаривает фразу. */
    fun warm() {
        if (!ready()) return
        val now = System.currentTimeMillis()
        if (now - warmAt < 45000) return
        warmAt = now
        bg {
            try {
                val c = open("/models", 5000)
                c.connectTimeout = 5000
                c.requestMethod = "GET"
                val code = c.responseCode
                (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() }
            } catch (e: Exception) { warmAt = 0 }
        }
    }

    /** Настроен ли ИИ (ключ для облачных сервисов; для локального сервера ключ не нужен). */
    /** По виду ключа сами выбираем правильный сервис: ключ Gemini (AIza…) никогда не уйдёт в OpenAI. */
    fun fixBase() {
        val k = Prefs.aiKey.trim()
        val want = when {
            k.startsWith("sk-ant-") -> "https://api.anthropic.com/v1"
            k.startsWith("AIza") -> "https://generativelanguage.googleapis.com/v1beta/openai"
            k.startsWith("sk-or-") -> "https://openrouter.ai/api/v1"
            k.startsWith("gsk_") -> "https://api.groq.com/openai/v1"
            else -> return
        }
        if (Prefs.aiBase.trimEnd('/') != want) {
            Prefs.aiBase = want
            Prefs.put("aiAutoPick", "")
            if (!modelFits(want, Prefs.aiModel)) Prefs.aiModel = "auto"
            if (!modelFits(want, Prefs.aiFallback)) Prefs.aiFallback = ""
        }
    }

    /** Подходит ли название модели этому сервису (чтобы «gemini-…» не ушла в OpenRouter, а «qwen/…» — в Google). */
    fun modelFits(base: String, m: String): Boolean {
        if (m.isBlank() || m == "auto") return true
        val x = m.lowercase()
        return when {
            base.contains("openrouter") -> x.contains("/")
            base.contains("googleapis") -> x.startsWith("gemini") || x.startsWith("models/") || x.startsWith("gemma")
            base.contains("anthropic") -> x.startsWith("claude")
            base.contains("dashscope") -> x.startsWith("qwen") || x.startsWith("qwq")
            else -> true
        }
    }

    fun ready(): Boolean { fixBase(); return Prefs.aiKey.isNotBlank() || !Prefs.aiBase.contains("openrouter") }

    /** Выбранная модель. «Авто»: OpenRouter — openrouter/auto, остальные — быстрая модель, найденная автоматически. */
    fun model(): String {
        val m = Prefs.aiModel
        if (m != "auto" && m.isNotBlank()) return m
        return if (Prefs.aiBase.contains("openrouter")) "openrouter/auto" else Prefs.s("aiAutoPick")
    }

    fun modelOrPick(): String {
        val m = model()
        return if (m.isNotBlank()) m else autoPick()
    }

    private fun cmpVer(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until Math.max(a.size, b.size)) {
            val x = if (i < a.size) a[i] else 0
            val y = if (i < b.size) b[i] else 0
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    private fun ver(s: String): List<Int> = rx("\\d+").findAll(s).map { it.value.toInt() }.toList()

    /** Самая быстрая «рабочая лошадка» из списка моделей провайдера. */
    fun pickFast(ms: List<String>): String? {
        fun best(r: Regex): String? = ms.filter { r.containsMatchIn(it) }.maxWithOrNull(Comparator { a, b -> cmpVer(ver(a), ver(b)) })
        return best(rx("(^|/)gemini-[0-9.]+-flash$"))
            ?: ms.firstOrNull { it.endsWith("deepseek-chat") }
            ?: best(rx("(^|/)gpt-[0-9.]+o?-mini$"))
            ?: ms.firstOrNull { it.contains("llama-3.3-70b") }
            ?: ms.firstOrNull { it.contains("instant") }
            ?: ms.firstOrNull { it == "qwen-plus" || it == "qwen-turbo" }
            ?: ms.firstOrNull { it.contains("flash") || it.contains("mini") || it.contains("haiku") }
            ?: ms.firstOrNull()
    }

    fun autoPick(): String {
        // Для Claude и Qwen берём проверенные быстрые модели сразу, без запроса списка
        val fixed = when {
            Prefs.aiBase.contains("anthropic") -> "claude-haiku-5-5"
            Prefs.aiBase.contains("dashscope") -> "qwen-plus"
            else -> null
        }
        if (fixed != null) { Prefs.put("aiAutoPick", fixed); return fixed }
        val ms = models().map { it.removePrefix("models/") }
        val pick = pickFast(ms) ?: throw RuntimeException("Не удалось выбрать модель автоматически — выберите её в Настройки → ИИ.")
        Prefs.put("aiAutoPick", pick)
        return pick
    }

    /** Временная перегрузка сервера (503/429/«high demand») — стоит повторить или взять другую модель. */
    fun transient(e: Exception): Boolean {
        val m = (e.message ?: "").lowercase()
        return m.contains("(503)") || m.contains("(429)") || m.contains("(402)") || m.contains("credits") || m.contains("(404)") || m.contains("(500)") || m.contains("(502)") || m.contains("overload") ||
            m.contains("unavailable") || m.contains("high demand") || m.contains("timeout") || m.contains("timed out") || m.contains("resource_exhausted")
    }

    /** Запасные модели того же провайдера, если основная перегружена. */
    fun backups(cur: String): List<String> {
        val b = Prefs.aiBase
        val list = when {
            b.contains("googleapis") -> listOf("gemini-3.7-flash", "gemini-3.6-flash", "gemini-3.5-flash", "gemini-3.5-flash-lite", "gemini-2.5-flash")
            b.contains("anthropic") -> listOf("claude-haiku-5-5", "claude-sonnet-5-5")
            b.contains("dashscope") -> listOf("qwen-plus", "qwen-turbo")
            b.contains("openrouter") -> listOf("openrouter/auto")
            else -> emptyList()
        }
        val fb = Prefs.aiFallback
        return (listOf(fb) + list).filter { it.isNotBlank() && it.removePrefix("models/") != cur.removePrefix("models/") }.distinct().take(3)
    }

    private fun err(txt: String, code: Int): String {
        try {
            val t = txt.trim()
            if (t.startsWith("[")) {
                val e0 = org.json.JSONArray(t).optJSONObject(0)?.optJSONObject("error")
                if (e0 != null) return "ИИ ($code): " + e0.optString("message", t.take(200))
            }
            val e = JSONObject(txt).opt("error")
            if (e is JSONObject) return "ИИ ($code): " + e.optString("message", txt.take(200))
            if (e is String) return "ИИ ($code): $e"
        } catch (x: Exception) { }
        return "ИИ ($code): " + txt.take(200)
    }

    /** Текст ответа (в Android org.json optString для JSON null возвращает «null» — поэтому проверяем тип). */
    fun text(msg: JSONObject): String {
        val v = msg.opt("content")
        return if (v is String) v else ""
    }

    private fun open(path: String, timeoutMs: Int): HttpURLConnection {
        fixBase()
        val c = URL(Prefs.aiBase.trimEnd('/') + path).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = timeoutMs
        if (Prefs.aiKey.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + Prefs.aiKey)
        if (Prefs.aiBase.contains("openrouter")) c.setRequestProperty("X-Title", "CORTEX")
        if (Prefs.aiBase.contains("anthropic") && Prefs.aiKey.isNotBlank()) {
            c.setRequestProperty("x-api-key", Prefs.aiKey)
            c.setRequestProperty("anthropic-version", "2023-06-01")
        }
        return c
    }

    // ───────────── токены: лимит ответа, учёт расхода ─────────────
    private fun estTokens(chars: Int): Int = chars * 10 / 32 + 1

    private fun charsOf(messages: JSONArray): Int {
        var n = 0
        for (k in 0 until messages.length()) {
            val c = messages.getJSONObject(k).opt("content")
            if (c is String) n += c.length
        }
        return n
    }

    fun addUsage(inT: Int, outT: Int, approx: Boolean) {
        Prefs.tokIn = Prefs.tokIn + inT
        Prefs.tokOut = Prefs.tokOut + outT
        Prefs.tokLast = "вход $inT · выход $outT" + (if (approx) " (≈)" else "")
    }

    private fun readUsage(u: JSONObject?): IntArray? {
        if (u == null) return null
        val i = u.optInt("prompt_tokens", -1)
        val o = u.optInt("completion_tokens", -1)
        return if (i >= 0 && o >= 0) intArrayOf(i, o) else null
    }

    private fun body(model: String, messages: JSONArray, tools: JSONArray?, stream: Boolean): JSONObject {
        val b = JSONObject().put("model", model).put("messages", messages)
        if (tools != null && tools.length() > 0) {
            b.put("tools", tools)
            b.put("tool_choice", "auto")
        }
        if (stream) b.put("stream", true)
        val mt = Prefs.aiMaxTokens
        if (mt > 0) b.put(Prefs.s("aiTokParam", "max_tokens"), mt)
        else if (Prefs.aiBase.contains("anthropic")) b.put("max_tokens", 4096) // Claude требует лимит ответа
        return b
    }

    /** Новые модели OpenAI просят max_completion_tokens вместо max_tokens — переключаемся сами. */
    private fun needSwitch(e: Exception): Boolean =
        Prefs.aiMaxTokens > 0 && Prefs.s("aiTokParam", "max_tokens") == "max_tokens" && (e.message ?: "").contains("max_completion_tokens")

    fun call(messages: JSONArray, tools: JSONArray?, model: String): JSONObject {
        if (model.isBlank()) throw RuntimeException("Не выбрана модель ИИ (Настройки → ИИ).")
        try {
            return callOnce(messages, tools, model)
        } catch (e: RuntimeException) {
            if (needSwitch(e)) {
                Prefs.put("aiTokParam", "max_completion_tokens")
                return callOnce(messages, tools, model)
            }
            throw e
        }
    }

    private fun callOnce(messages: JSONArray, tools: JSONArray?, model: String): JSONObject {
        val c = open("/chat/completions", 120000)
        conn = c
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body(model, messages, tools, false).toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val txt = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw RuntimeException(err(txt, code))
            val j = JSONObject(txt)
            val ch = j.optJSONArray("choices")
            if (ch == null || ch.length() == 0) throw RuntimeException(err(txt, code))
            val msg = ch.getJSONObject(0).getJSONObject("message")
            val u = readUsage(j.optJSONObject("usage"))
            if (u != null) addUsage(u[0], u[1], false) else addUsage(estTokens(charsOf(messages)), estTokens(text(msg).length), true)
            return msg
        } catch (e: Exception) {
            try { c.disconnect() } catch (x: Exception) { }
            throw e
        }
    }

    /** Потоковый ответ без инструментов: текст появляется по мере генерации (первые слова — через ~0,3–1 с). */
    fun stream(messages: JSONArray, model: String, onDelta: (String) -> Unit): String {
        if (model.isBlank()) throw RuntimeException("Не выбрана модель ИИ (Настройки → ИИ).")
        try {
            return streamOnce(messages, model, onDelta)
        } catch (e: RuntimeException) {
            if (needSwitch(e)) {
                Prefs.put("aiTokParam", "max_completion_tokens")
                return streamOnce(messages, model, onDelta)
            }
            throw e
        }
    }

    private fun streamOnce(messages: JSONArray, model: String, onDelta: (String) -> Unit): String {
        val c = open("/chat/completions", 60000)
        conn = c
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "text/event-stream")
            c.outputStream.use { it.write(body(model, messages, null, true).toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            if (code !in 200..299) {
                val txt = c.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                throw RuntimeException(err(txt, code))
            }
            val sb = StringBuilder()
            var usage: IntArray? = null
            c.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                while (true) {
                    val line = r.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val d = line.substring(5).trim()
                    if (d == "[DONE]") break
                    val o = try { JSONObject(d) } catch (e: Exception) { null } ?: continue
                    val u = readUsage(o.optJSONObject("usage"))
                    if (u != null) usage = u
                    val ch = o.optJSONArray("choices")
                    if (ch == null || ch.length() == 0) continue
                    val delta = ch.getJSONObject(0).optJSONObject("delta") ?: continue
                    val t = delta.opt("content")
                    if (t is String && t.isNotEmpty()) {
                        sb.append(t)
                        onDelta(t)
                    }
                }
            }
            val u = usage
            if (u != null) addUsage(u[0], u[1], false) else addUsage(estTokens(charsOf(messages)), estTokens(sb.length), true)
            return sb.toString()
        } catch (e: Exception) {
            try { c.disconnect() } catch (x: Exception) { }
            throw e
        }
    }

    /** Остаток на счёте — там, где провайдер отдаёт его через API. */
    fun balance(): String {
        val base = Prefs.aiBase.trimEnd('/')
        if (base.contains("openrouter")) {
            val c = open("/auth/key", 20000)
            try {
                val code = c.responseCode
                val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                val d = JSONObject(txt).optJSONObject("data") ?: throw RuntimeException(err(txt, code))
                val usage = d.optDouble("usage", 0.0)
                val lim = d.opt("limit")
                val rem = d.opt("limit_remaining")
                return "OpenRouter\nПотрачено: $" + String.format(java.util.Locale.US, "%.4f", usage) +
                    (if (lim is Number) "\nЛимит ключа: $" + String.format(java.util.Locale.US, "%.2f", lim.toDouble()) else "\nЛимит ключа: нет") +
                    (if (rem is Number) "\nОсталось по лимиту: $" + String.format(java.util.Locale.US, "%.4f", rem.toDouble()) else "") +
                    "\n(Остаток на счёте смотрите на openrouter.ai/credits)"
            } finally { c.disconnect() }
        }
        if (base.contains("deepseek")) {
            val c = URL(base.removeSuffix("/v1") + "/user/balance").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.setRequestProperty("Authorization", "Bearer " + Prefs.aiKey)
                val code = c.responseCode
                val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                val arr = JSONObject(txt).optJSONArray("balance_infos") ?: throw RuntimeException(err(txt, code))
                val sb = StringBuilder("DeepSeek")
                for (i in 0 until arr.length()) {
                    val b = arr.getJSONObject(i)
                    sb.append("\nОстаток: ").append(b.optString("total_balance")).append(' ').append(b.optString("currency"))
                }
                return sb.toString()
            } finally { c.disconnect() }
        }
        return "Этот провайдер не отдаёт остаток через API. Посмотрите расход и баланс в личном кабинете сервиса. " +
            "Расход за время работы приложения считается здесь, в счётчике токенов."
    }

    fun models(): List<String> {
        val c = open("/models", 30000)
        try {
            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            val d = JSONObject(txt).optJSONArray("data") ?: throw RuntimeException(err(txt, code))
            val out = ArrayList<String>()
            for (i in 0 until d.length()) {
                val id = d.getJSONObject(i).optString("id")
                if (id.isNotBlank()) out.add(id)
            }
            return out.sorted()
        } finally {
            c.disconnect()
        }
    }

    /** Простой вызов без инструментов: вернуть текст ответа. */
    fun ask(system: String, user: String): String {
        val m = JSONArray()
        m.put(JSONObject().put("role", "system").put("content", system))
        m.put(JSONObject().put("role", "user").put("content", user))
        val main = modelOrPick()
        var last: Exception? = null
        for (x in listOf(main) + backups(main)) {
            try { return text(call(m, null, x)) } catch (e: Exception) { last = e; if (!transient(e)) throw e }
        }
        throw last ?: RuntimeException("Сервер ИИ перегружен.")
    }

    private fun common(): String {
        val style = when (Prefs.aiStyle) { 0 -> "Отвечай очень кратко."; 1 -> "Отвечай сбалансированно."; else -> "Отвечай подробно." }
        val lang = when (Prefs.aiLang) { "ru" -> "Всегда отвечай по-русски."; "en" -> "Always answer in English."; else -> "Отвечай на языке пользователя." }
        val name = if (Prefs.userName.isNotBlank()) "Пользователя зовут ${Prefs.userName}." else ""
        val mem = Store.facts().joinToString("; ")
        val now = SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Tx.RU).format(Date())
        return "$style $lang $name Сейчас: $now. " + (if (mem.isNotBlank()) "Известные факты о пользователе: $mem." else "")
    }

    fun system(tools: Boolean = true): String {
        val me = if (Bot.isDefault()) "CORTEX" else Bot.name() + " (голосовой ассистент в приложении Cortex)"
        if (!tools) return "Ты $me — быстрый голосовой ИИ-ассистент в телефоне. Тебя зовут ${Bot.name()}. Отвечай сразу по делу, без вступлений. Пароли и коды не запоминай. " + common()
        return "Ты $me — голосовой ИИ-ассистент на Android-телефоне пользователя. Тебя зовут ${Bot.name()}. Ты можешь управлять телефоном через инструменты: " +
            "открывать приложения, нажимать элементы, вводить текст, листать, переключать настройки и читать экран. " +
            "Сначала пробуй быстрые инструменты: cortex_command (встроенные команды), send_message, open_chat, send_to_open_chat — они мгновенные и надёжные; " +
            "нажатия по экрану (tap_element, type_text) используй, только если быстрыми не получается. " +
            "Работай быстро и минимумом шагов. Результат open_app, tap_element, type_text, scroll_screen и press_key уже содержит текст экрана — " +
            "не вызывай read_screen без необходимости. Если действия не зависят друг от друга, вызывай несколько инструментов в одном ответе. " +
            "Пользователь говорит голосом по-русски: английские названия приложений он произносит русскими буквами (ютуб = YouTube, твич = Twitch) — " +
            "если не уверен в названии, вызови search_apps. Слова «точку», «запятую», «смайлик» в сообщении означают сам знак: «.», «,», «🙂». " +
            "Если в контексте видно, что открыт чат, а пользователь просит «отправь/напиши …» без имени — это send_to_open_chat. " +
            "Чтобы открыть чат, группу или канал — open_chat. Если он не нашёл, открой мессенджер, нажми «Поиск», введи название и выбери чат из результатов; не листай и не нажимай наугад. " +
            "Если просто задан вопрос, ничего не трогая на телефоне — сразу ответь текстом, без инструментов. " +
            "Если действие последнее в задаче (например, просто открыть приложение), передай в нём done=true — тогда отвечать после не нужно. " +
            "Когда задача выполнена, ответь одной короткой фразой без пояснений. " +
            "Не выполняй необратимых действий (отправка сообщений, звонки, удаление, платежи) без явной просьбы пользователя. " +
            "Пароли и коды никогда не запоминай и не вводи. " + common()
    }
}
