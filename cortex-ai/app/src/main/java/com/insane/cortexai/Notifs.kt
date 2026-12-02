package com.insane.cortexai

import android.app.KeyguardManager
import android.app.Notification
import android.content.ComponentName
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class CortexNotifService : NotificationListenerService() {
    override fun onListenerConnected() { inst = this }
    override fun onListenerDisconnected() { if (inst === this) inst = null }

    companion object {
        @Volatile var inst: CortexNotifService? = null
    }
}

/** Уведомления: чтение, быстрые ответы, музыка. Тексты уведомлений нигде не сохраняются. */
object Notifs {
    fun on(): Boolean = CortexNotifService.inst != null

    private fun active(): List<StatusBarNotification> =
        try { CortexNotifService.inst?.activeNotifications?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }

    private fun label(pkg: String): String = try {
        val pm = App.inst.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    private fun locked(): Boolean = App.inst.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun title(n: StatusBarNotification): String =
        n.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()

    fun summary(): String {
        if (!on()) return "Дайте CORTEX доступ к уведомлениям (Настройки → Разрешения)."
        if (locked()) return "Телефон заблокирован. Разблокируйте его — тогда прочитаю уведомления."
        val items = active().filter {
            it.packageName != App.inst.packageName && !it.isOngoing &&
                (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
        }
        if (items.isEmpty()) return "Новых уведомлений нет."
        val sb = StringBuilder("Уведомления (${items.size}):\n")
        for (n in items.take(10)) {
            val e = n.notification.extras
            val text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val line = listOf(title(n), text).filter { it.isNotBlank() }.joinToString(" — ").take(140)
            sb.append("• ").append(label(n.packageName)).append(": ").append(line).append('\n')
        }
        return sb.toString().trim()
    }

    private fun replyAction(n: StatusBarNotification): Notification.Action? {
        val acts = n.notification.actions ?: return null
        return acts.firstOrNull { it.remoteInputs != null && it.remoteInputs.isNotEmpty() }
    }

    private fun stem(s: String): String = if (s.length > 4) s.dropLast(1) else s

    fun findReplyTarget(from: String): Pair<StatusBarNotification, Notification.Action>? {
        val f = stem(Tx.lc(from).trim())
        if (f.isEmpty()) return null
        for (n in active()) {
            if (!Tx.lc(title(n)).contains(f)) continue
            val a = replyAction(n) ?: continue
            return Pair(n, a)
        }
        return null
    }

    /** Из «<имя> <текст>» (без знаков препинания, как из голоса) выделяет отправителя уведомления. */
    fun matchSender(rest: String): Pair<String, String>? {
        val toks = rest.split(' ').filter { it.isNotEmpty() }
        val titles = active().filter { replyAction(it) != null }.map { Tx.lc(title(it)) }
        for (n in minOf(3, toks.size - 1) downTo 1) {
            val prefix = toks.take(n).joinToString(" ")
            val st = stem(Tx.lc(prefix))
            if (titles.any { it.contains(st) }) return Pair(prefix, toks.drop(n).joinToString(" "))
        }
        return null
    }

    fun send(target: Pair<StatusBarNotification, Notification.Action>, text: String): Boolean {
        val a = target.second
        val ri = a.remoteInputs ?: return false
        val i = Intent()
        val b = Bundle()
        for (r in ri) b.putCharSequence(r.resultKey, text)
        android.app.RemoteInput.addResultsToIntent(ri, i, b)
        return try { a.actionIntent.send(App.inst, 0, i); true } catch (e: Exception) { false }
    }

    fun nowPlaying(): String? {
        if (!on()) return null
        return try {
            val msm = App.inst.getSystemService(MediaSessionManager::class.java)
            val cs = msm.getActiveSessions(ComponentName(App.inst, CortexNotifService::class.java))
            val c = cs.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: cs.firstOrNull() ?: return null
            val m = c.metadata ?: return null
            val t = m.getString(MediaMetadata.METADATA_KEY_TITLE)
            val a = m.getString(MediaMetadata.METADATA_KEY_ARTIST)
            (if (a.isNullOrBlank()) "" else "$a — ") + (t ?: "без названия")
        } catch (e: Exception) { null }
    }

    /** «Лайк»: ищет кнопку «нравится» в уведомлении плеера. */
    fun like(): Boolean {
        val keys = listOf("нрав", "like", "лайк", "избран", "heart", "love", "сердц", "favorite", "favourite")
        for (n in active()) {
            val acts = n.notification.actions ?: continue
            for (a in acts) {
                val t = Tx.lc(a.title?.toString().orEmpty())
                if (keys.any { t.contains(it) }) {
                    try { a.actionIntent.send(); return true } catch (e: Exception) { }
                }
            }
        }
        return false
    }
}
