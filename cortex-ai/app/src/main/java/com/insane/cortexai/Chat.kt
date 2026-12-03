package com.insane.cortexai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.UUID

class Confirm(val question: String, val action: () -> String)

class Msg(val role: String, var text: String, val ts: Long = System.currentTimeMillis()) {
    var confirm: Confirm? = null
    var fb: Int = 0
    var streaming: Boolean = false
    var cache: CharSequence? = null
    var cacheFor: String? = null
}

class Session(val id: String, var title: String, var pinned: Boolean, var temp: Boolean, var ts: Long = System.currentTimeMillis()) {
    val msgs: MutableList<Msg> = java.util.concurrent.CopyOnWriteArrayList()
}

object ChatStore {
    const val NEW = "Новый чат"
    private lateinit var dir: File
    var cur: Session = Session("tmp", NEW, false, true)
    var onChange: (() -> Unit)? = null
    var onStream: ((Msg) -> Unit)? = null

    private val saveH = android.os.Handler(android.os.Looper.getMainLooper())
    private var pending: Session? = null
    private val saveR = Runnable {
        val s = pending
        pending = null
        if (s != null) bg { save(s) }
    }
    private val streamPending = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Обновление «живого» сообщения при потоковом ответе (не чаще одного раза за кадр). */
    fun stream(m: Msg) {
        if (streamPending.compareAndSet(false, true)) ui { streamPending.set(false); onStream?.invoke(m) }
    }

    private fun scheduleSave(s: Session) {
        pending = s
        saveH.removeCallbacks(saveR)
        saveH.postDelayed(saveR, 600)
    }

    private fun flush() {
        saveH.removeCallbacks(saveR)
        val s = pending
        pending = null
        if (s != null) save(s)
    }

    fun init(c: Context) {
        dir = File(c.filesDir, "chats")
        dir.mkdirs()
        cur = fresh(false)
    }

    private fun fresh(temp: Boolean) = Session(UUID.randomUUID().toString(), NEW, false, temp)
    fun startNew(temp: Boolean) { flush(); cur = fresh(temp); changed() }
    fun changed() { ui { onChange?.invoke() } }

    fun add(m: Msg) {
        cur.msgs.add(m)
        cur.ts = m.ts
        if (m.role == "user" && cur.title == NEW) cur.title = m.text.take(40)
        scheduleSave(cur)
        changed()
    }

    fun save(s: Session) {
        if (s.temp || s.msgs.isEmpty()) return
        try {
            val o = JSONObject().put("id", s.id).put("title", s.title).put("pinned", s.pinned).put("ts", s.ts)
            val a = JSONArray()
            for (m in s.msgs) a.put(JSONObject().put("r", m.role).put("t", m.text).put("ts", m.ts).put("fb", m.fb))
            o.put("msgs", a)
            File(dir, s.id + ".json").writeText(o.toString())
        } catch (e: Exception) { }
    }

    private fun parse(txt: String): Session {
        val o = JSONObject(txt)
        val s = Session(o.getString("id"), o.optString("title", NEW), o.optBoolean("pinned"), false, o.optLong("ts"))
        val a = o.optJSONArray("msgs") ?: JSONArray()
        for (i in 0 until a.length()) {
            val m = a.getJSONObject(i)
            val x = Msg(m.optString("r"), m.optString("t"), m.optLong("ts"))
            x.fb = m.optInt("fb")
            s.msgs.add(x)
        }
        return s
    }

    fun all(): List<Session> {
        val files = dir.listFiles() ?: return emptyList()
        val l = ArrayList<Session>()
        for (f in files) try { l.add(parse(f.readText())) } catch (e: Exception) { }
        return l.sortedWith(compareByDescending<Session> { it.pinned }.thenByDescending { it.ts })
    }

    fun open(s: Session) { flush(); cur = s; changed() }

    fun delete(s: Session) {
        flush()
        File(dir, s.id + ".json").delete()
        if (cur.id == s.id) startNew(false) else changed()
    }

    fun clearAll() {
        saveH.removeCallbacks(saveR)
        pending = null
        dir.listFiles()?.forEach { it.delete() }
        startNew(false)
    }

    fun export(s: Session): String {
        val f = SimpleDateFormat("dd.MM.yyyy HH:mm", Tx.RU)
        val sb = StringBuilder("CORTEX — ").append(s.title).append("\n\n")
        for (m in s.msgs) {
            sb.append(if (m.role == "user") "Вы" else "CORTEX").append(" (").append(f.format(Date(m.ts))).append("):\n")
                .append(m.text).append("\n\n")
        }
        return sb.toString()
    }
}
