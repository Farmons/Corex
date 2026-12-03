package com.insane.cortexai

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

class Rem(val id: Int, var text: String, var at: Long, var repeat: Int, var done: Boolean = false)

object Reminders {
    const val MAX = 100
    const val ACT_SNOOZE = "com.insane.cortexai.SNOOZE"
    const val ACT_DONE = "com.insane.cortexai.DONE"
    const val ACT_FIRE = "com.insane.cortexai.FIRE"
    /** Напоминание с таким началом текста — это команда по времени: её выполняют, а не показывают. */
    const val CMD = "⚡ "

    fun isCmd(r: Rem): Boolean = r.text.startsWith(CMD)
    fun timed(): List<Rem> = active().filter { isCmd(it) }

    fun all(): MutableList<Rem> {
        val out = ArrayList<Rem>()
        try {
            val a = JSONArray(Prefs.s("reminders", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Rem(o.getInt("id"), o.optString("text"), o.optLong("at"), o.optInt("repeat"), o.optBoolean("done")))
            }
        } catch (e: Exception) { }
        return out
    }

    private fun save(l: List<Rem>) {
        val a = JSONArray()
        for (r in l) a.put(JSONObject().put("id", r.id).put("text", r.text).put("at", r.at).put("repeat", r.repeat).put("done", r.done))
        Prefs.put("reminders", a.toString())
    }

    fun active(): List<Rem> = all().filter { !it.done }.sortedBy { it.at }

    fun add(text: String, at: Long, repeat: Int): String? {
        val l = all()
        if (l.count { !it.done } >= MAX) return "Лимит: $MAX активных напоминаний."
        val r = Rem((l.maxOfOrNull { it.id } ?: 0) + 1, text, at, repeat)
        l.add(r)
        save(l)
        schedule(r)
        return null
    }

    fun update(id: Int, text: String, at: Long, repeat: Int) {
        val l = all()
        val r = l.firstOrNull { it.id == id } ?: return
        r.text = text; r.at = at; r.repeat = repeat; r.done = false
        save(l)
        schedule(r)
    }

    fun remove(id: Int) {
        val l = all()
        l.firstOrNull { it.id == id }?.let { cancel(it) }
        save(l.filter { it.id != id })
    }

    fun clearAll() {
        val l = all()
        l.forEach { cancel(it) }
        save(emptyList())
    }

    fun done(id: Int) {
        val l = all()
        val r = l.firstOrNull { it.id == id } ?: return
        r.done = true
        cancel(r)
        save(l)
    }

    fun snooze(id: Int, min: Int) {
        val l = all()
        val r = l.firstOrNull { it.id == id } ?: return
        r.at = System.currentTimeMillis() + min * 60000L
        r.done = false
        save(l)
        schedule(r)
    }

    fun rescheduleAll() {
        val now = System.currentTimeMillis()
        val l = all()
        for (r in l) if (!r.done) {
            if (r.at <= now) {
                if (r.repeat == 0) { r.at = now + 5000 } else {
                    val step = if (r.repeat == 1) 86400000L else 604800000L
                    while (r.at <= now) r.at += step
                }
            }
            schedule(r)
        }
        save(l)
    }

    private fun pending(id: Int): PendingIntent {
        val c = App.inst
        val i = Intent(c, ReminderReceiver::class.java).setAction(ACT_FIRE).putExtra("id", id)
        return PendingIntent.getBroadcast(c, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun cancel(r: Rem) {
        try { App.inst.getSystemService(AlarmManager::class.java).cancel(pending(r.id)) } catch (e: Exception) { }
    }

    fun schedule(r: Rem) {
        val am = App.inst.getSystemService(AlarmManager::class.java)
        val pi = pending(r.id)
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
        }
    }

    fun fire(id: Int) {
        val l = all()
        val r = l.firstOrNull { it.id == id && !it.done } ?: return
        val cmd = if (isCmd(r)) r.text.removePrefix(CMD).trim() else null
        if (cmd == null) notifyUser(r)
        if (r.repeat == 0) {
            r.done = true
        } else {
            val step = if (r.repeat == 1) 86400000L else 604800000L
            var next = r.at
            while (next <= System.currentTimeMillis()) next += step
            r.at = next
            schedule(r)
        }
        save(l)
        if (cmd != null) { ui { Assistant.submit(cmd, false) }; return }
        if (Prefs.speak) Voice.say("Напоминание: " + r.text)
    }

    /** Ближайший момент HH:mm (сегодня или завтра). */
    fun nextAt(h: Int, m: Int): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, m); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun clock(ms: Long): String = SimpleDateFormat("HH:mm", Tx.RU).format(Date(ms))

    private fun notifyUser(r: Rem) {
        val c = App.inst
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun act(a: String, t: String, rc: Int): Notification.Action {
            val i = Intent(c, ReminderReceiver::class.java).setAction(a).putExtra("id", r.id)
            val pi = PendingIntent.getBroadcast(c, r.id * 10 + rc, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_stat), t, pi).build()
        }
        val n = Notification.Builder(c, "reminders")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Напоминание")
            .setContentText(r.text)
            .setStyle(Notification.BigTextStyle().bigText(r.text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(act(ACT_SNOOZE, "Отложить 5 мин", 1))
            .addAction(act(ACT_DONE, "Выполнено", 2))
            .build()
        try { c.getSystemService(NotificationManager::class.java).notify(1000 + r.id, n) } catch (e: Exception) { }
    }

    fun fmt(ms: Long): String {
        val now = Calendar.getInstance()
        val t = Calendar.getInstance()
        t.timeInMillis = ms
        val time = SimpleDateFormat("HH:mm", Tx.RU).format(Date(ms))
        val dd = t.get(Calendar.DAY_OF_YEAR) - now.get(Calendar.DAY_OF_YEAR)
        val sameYear = t.get(Calendar.YEAR) == now.get(Calendar.YEAR)
        return when {
            sameYear && dd == 0 -> "сегодня в $time"
            sameYear && dd == 1 -> "завтра в $time"
            else -> SimpleDateFormat("d MMMM, HH:mm", Tx.RU).format(Date(ms))
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getIntExtra("id", -1)
        val nm = c.getSystemService(NotificationManager::class.java)
        when (i.action) {
            Reminders.ACT_SNOOZE -> { nm.cancel(1000 + id); Reminders.snooze(id, 5) }
            Reminders.ACT_DONE -> { nm.cancel(1000 + id); Reminders.done(id) }
            else -> Reminders.fire(id)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Reminders.rescheduleAll()
        if (Prefs.wake) {
            // Android 14+ может запретить старт микрофонной службы из фона — тогда включите прослушивание в приложении.
            try { c.startForegroundService(Intent(c, VoiceService::class.java)) } catch (e: Exception) { }
        }
    }
}
