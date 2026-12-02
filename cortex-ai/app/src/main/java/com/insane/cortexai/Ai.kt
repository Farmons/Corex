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

    /** Настроен ли ИИ (ключ для облачных сервисов; для локального сервера ключ не нужен). */
    fun ready(): Boolean = Prefs.aiKey.isNotBlank() || !Prefs.aiBase.contains("openrouter")

    fun model(): String {
        val m = Prefs.aiModel
        if (m == "auto" || m.isBlank()) return if (Prefs.aiBase.contains("openrouter")) "openrouter/auto" else ""
        return m
    }

    private fun err(txt: String, code: Int): String {
        try {
            val e = JSONObject(txt).opt("error")
            if (e is JSONObject) return "ИИ ($code): " + e.optString("message", txt.take(200))
            if (e is String) return "ИИ ($code): $e"
        } catch (x: Exception) { }
        return "ИИ ($code): " + txt.take(200)
    }

    fun call(messages: JSONArray, tools: JSONArray?, model: String): JSONObject {
        if (model.isBlank()) throw RuntimeException("Не выбрана модель ИИ (Настройки → ИИ).")
        val body = JSONObject().put("model", model).put("messages", messages)
        if (tools != null && tools.length() > 0) {
            body.put("tools", tools)
            body.put("tool_choice", "auto")
        }
        val c = URL(Prefs.aiBase.trimEnd('/') + "/chat/completions").openConnection() as HttpURLConnection
        conn = c
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 20000
            c.readTimeout = 120000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            if (Prefs.aiKey.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + Prefs.aiKey)
            if (Prefs.aiBase.contains("openrouter")) c.setRequestProperty("X-Title", "CORTEX")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val txt = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw RuntimeException(err(txt, code))
            val ch = JSONObject(txt).optJSONArray("choices")
            if (ch == null || ch.length() == 0) throw RuntimeException(err(txt, code))
            return ch.getJSONObject(0).getJSONObject("message")
        } finally {
            c.disconnect()
        }
    }

    fun models(): List<String> {
        val c = URL(Prefs.aiBase.trimEnd('/') + "/models").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 30000
            if (Prefs.aiKey.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + Prefs.aiKey)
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
        return call(m, null, model()).optString("content")
    }

    fun system(): String {
        val style = when (Prefs.aiStyle) { 0 -> "Отвечай очень кратко."; 1 -> "Отвечай сбалансированно."; else -> "Отвечай подробно." }
        val lang = when (Prefs.aiLang) { "ru" -> "Всегда отвечай по-русски."; "en" -> "Always answer in English."; else -> "Отвечай на языке пользователя." }
        val name = if (Prefs.userName.isNotBlank()) "Пользователя зовут ${Prefs.userName}." else ""
        val mem = Store.facts().joinToString("; ")
        val now = SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Tx.RU).format(Date())
        return "Ты CORTEX — голосовой ИИ-ассистент на Android-телефоне пользователя. Ты можешь управлять телефоном через инструменты: " +
            "открывать приложения, нажимать элементы, вводить текст, листать, переключать настройки и читать экран. " +
            "Перед действием на экране читай его (read_screen), после каждого шага проверяй результат. " +
            "Не выполняй необратимых действий (отправка сообщений, звонки, удаление, платежи) без явной просьбы пользователя. " +
            "Пароли и коды никогда не запоминай и не вводи. $style $lang $name Сейчас: $now. " +
            (if (mem.isNotBlank()) "Известные факты о пользователе: $mem." else "")
    }
}
