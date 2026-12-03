package com.insane.cortexai

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date

class HItem(val at: Long, val q: String, val r: String)

/** История выполненных команд: что сказали, когда и что ответил CORTEX. */
object History {
    private const val MAX = 150

    @Synchronized
    fun add(q: String, r: String) {
        val a = try { JSONArray(Prefs.s("cmdHistory", "[]")) } catch (e: Exception) { JSONArray() }
        a.put(JSONObject().put("at", System.currentTimeMillis()).put("q", q.take(300)).put("r", r.take(300)))
        val out = JSONArray()
        val from = maxOf(0, a.length() - MAX)
        for (i in from until a.length()) out.put(a.get(i))
        Prefs.put("cmdHistory", out.toString())
    }

    fun all(): List<HItem> {
        val out = ArrayList<HItem>()
        try {
            val a = JSONArray(Prefs.s("cmdHistory", "[]"))
            for (i in a.length() - 1 downTo 0) {
                val o = a.getJSONObject(i)
                out.add(HItem(o.optLong("at"), o.optString("q"), o.optString("r")))
            }
        } catch (e: Exception) { }
        return out
    }

    fun clear() { Prefs.put("cmdHistory", "[]") }

    fun time(ms: Long): String {
        val d = SimpleDateFormat("dd.MM", Tx.RU).format(Date(ms))
        val today = SimpleDateFormat("dd.MM", Tx.RU).format(Date())
        val t = SimpleDateFormat("HH:mm", Tx.RU).format(Date(ms))
        return if (d == today) "сегодня $t" else "$d $t"
    }
}
