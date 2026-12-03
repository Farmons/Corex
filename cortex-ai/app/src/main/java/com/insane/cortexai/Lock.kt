package com.insane.cortexai

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.PowerManager

/**
 * Работа при заблокированном экране.
 * Команды без экрана (громкость, фонарик, музыка, таймеры, SMS) выполняются сразу.
 * Для действий в других приложениях будим экран и показываем системный запрос разблокировки:
 * пароль Android обойти нельзя, но как только вы его введёте — команда продолжится сама.
 * Если не разблокировали за ~25 с, команда выполнится сразу после следующей разблокировки.
 */
object Lock {
    @Volatile var current: String? = null
    @Volatile private var pending: String? = null
    @Volatile private var registered = false

    private fun km(): KeyguardManager = App.inst.getSystemService(KeyguardManager::class.java)

    fun locked(): Boolean = try { km().isKeyguardLocked } catch (e: Exception) { false }

    fun wakeScreen() {
        try {
            val pm = App.inst.getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "cortex:wake")
            wl.acquire(10000)
        } catch (e: Exception) { }
    }

    /** Нужен разблокированный экран. true — можно продолжать. Вызывать только из фонового потока. */
    fun ensure(): Boolean {
        if (!locked()) return true
        register()
        wakeScreen()
        Island.show("Разблокируйте телефон — и я продолжу", -1, true, 25000)
        try {
            App.inst.startActivity(Intent(App.inst, UnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (e: Exception) { }
        val end = System.currentTimeMillis() + 25000
        while (System.currentTimeMillis() < end) {
            if (Assistant.cancelFlag) return false
            if (!locked()) { Thread.sleep(500); return true }
            Thread.sleep(200)
        }
        return false
    }

    /** Отложить текущую команду до разблокировки. */
    fun deferCurrent(): String {
        val c = current
        if (c != null) { pending = c; register() }
        return "Телефон заблокирован. Как только разблокируете — выполню: «${c ?: "команду"}»."
    }

    fun register() {
        if (registered) return
        registered = true
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val p = pending ?: return
                pending = null
                uiDelayed(700) { Assistant.submit(p, false) }
            }
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) App.inst.registerReceiver(r, IntentFilter(Intent.ACTION_USER_PRESENT), Context.RECEIVER_EXPORTED)
            else App.inst.registerReceiver(r, IntentFilter(Intent.ACTION_USER_PRESENT))
        } catch (e: Exception) { registered = false }
    }
}

/** Прозрачный экран поверх блокировки: будит дисплей и показывает системный запрос пароля/отпечатка. */
class UnlockActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) { finish(); return }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { finish() }
            override fun onDismissCancelled() { finish() }
            override fun onDismissError() { finish() }
        })
    }
}
