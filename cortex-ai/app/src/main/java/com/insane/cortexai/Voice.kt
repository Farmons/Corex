package com.insane.cortexai

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.zip.ZipInputStream

private class CountIn(i: InputStream, val cb: (Long) -> Unit) : FilterInputStream(i) {
    var n = 0L
    override fun read(): Int {
        val r = super.read()
        if (r >= 0) { n++; cb(n) }
        return r
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val r = super.read(b, off, len)
        if (r > 0) { n += r; cb(n) }
        return r
    }
}

/** Офлайн-распознавание речи (Vosk), слово-активация «Кортекс», озвучивание (TTS). */
object Voice {
    private var model: Model? = null
    private var modelLang = ""
    private var svc: SpeechService? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val ttsQueue = ArrayList<() -> Unit>()

    @Volatile var running = false
    @Volatile var expectFollowUp = false
    @Volatile private var followUntil = 0L
    @Volatile private var once: ((String) -> Unit)? = null
    @Volatile private var onceStop = false
    @Volatile var lastError = ""

    private val WAKE = listOf("кортекс", "кортэкс", "кортекст", "картекс", "кортес", "кортех", "cortex", "кортикс", "куртекс", "кортекз")

    fun modelName(lang: String): String = if (lang == "en") "vosk-model-small-en-us-0.15" else "vosk-model-small-ru-0.22"
    fun modelDir(lang: String): File = File(App.inst.filesDir, "models/" + modelName(lang))
    fun hasModel(lang: String = Prefs.voiceLang): Boolean = File(modelDir(lang), "am").isDirectory

    fun download(lang: String, onProgress: (Int) -> Unit, onDone: (String?) -> Unit) {
        bg {
            try {
                val base = File(App.inst.filesDir, "models")
                base.mkdirs()
                val c = URL("https://alphacephei.com/vosk/models/" + modelName(lang) + ".zip").openConnection() as HttpURLConnection
                c.connectTimeout = 20000
                c.readTimeout = 60000
                val total = c.contentLengthLong
                var lastPct = -1
                val zin = ZipInputStream(BufferedInputStream(CountIn(c.inputStream) { n ->
                    val p = if (total > 0) (n * 100 / total).toInt() else 0
                    if (p != lastPct) { lastPct = p; ui { onProgress(p) } }
                }))
                val canon = base.canonicalPath
                var e = zin.nextEntry
                while (e != null) {
                    val out = File(base, e.name)
                    if (!out.canonicalPath.startsWith(canon)) throw RuntimeException("bad zip entry")
                    if (e.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { zin.copyTo(it) }
                    }
                    e = zin.nextEntry
                }
                zin.close()
                c.disconnect()
                ui { onDone(if (hasModel(lang)) null else "Архив распакован, но модель не найдена.") }
            } catch (e: Exception) {
                ui { onDone("Ошибка загрузки: " + e.message) }
            }
        }
    }

    @Synchronized
    fun start(): String? {
        if (running) return null
        if (!Act.granted(Manifest.permission.RECORD_AUDIO)) return "Нет доступа к микрофону."
        val lang = Prefs.voiceLang
        if (!hasModel(lang)) return "Не скачана модель распознавания (Настройки → Голос)."
        return try {
            val cached = model
            val m: Model = if (cached != null && modelLang == lang) cached else {
                cached?.close()
                val x = Model(modelDir(lang).absolutePath)
                model = x
                modelLang = lang
                x
            }
            val rec = Recognizer(m, 16000.0f)
            // Быстрее заканчиваем фразу: короткая пауза после речи (через рефлексию — безопасно для любых версий Vosk)
            try { rec.javaClass.getMethod("setEndpointerMode", Int::class.javaPrimitiveType).invoke(rec, 1) } catch (e: Throwable) { }
            try {
                rec.javaClass.getMethod("setEndpointerDelays", Float::class.javaPrimitiveType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
                    .invoke(rec, 5.0f, 0.4f, 15.0f)
            } catch (e: Throwable) { }
            val s = SpeechService(rec, 16000.0f)
            s.startListening(listener)
            svc = s
            running = true
            null
        } catch (e: Throwable) {
            lastError = e.message ?: e.toString()
            "Ошибка запуска распознавания: $lastError"
        }
    }

    @Synchronized
    fun stop() {
        try { svc?.stop(); svc?.shutdown() } catch (e: Exception) { }
        svc = null
        running = false
    }

    fun pause(p: Boolean) {
        try { svc?.setPause(p) } catch (e: Exception) { }
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {
            if (hypothesis == null || hypothesis.length < 20) return
            val t = try { JSONObject(hypothesis).optString("partial") } catch (e: Exception) { "" }
            if (t.isNotBlank() && (once != null || findWake(Tx.lc(t)) != null)) Ai.warm()
        }

        override fun onResult(hypothesis: String?) {
            val t = try { JSONObject(hypothesis ?: "{}").optString("text") } catch (e: Exception) { "" }
            if (t.isNotBlank()) handle(t)
        }

        override fun onFinalResult(hypothesis: String?) { }
        override fun onError(exception: Exception?) {
            lastError = exception?.message ?: "ошибка распознавания"
            // Микрофон забрал звонок/другое приложение — перезапускаем прослушивание сами
            bg {
                stop()
                for (k in 0 until 20) {
                    Thread.sleep(3000)
                    if (running || !Prefs.wake) return@bg
                    if (start() == null) return@bg
                }
            }
        }
        override fun onTimeout() { }
    }

    /** Похоже ли слово (или склейка слов) на имя ассистента. */
    fun isName(w0: String): Boolean {
        val w = Tx.lc(w0).replace(" ", "")
        if (w.isEmpty()) return false
        if (Bot.extras().any { it.replace(" ", "") == w }) return true
        if (Bot.isDefault() && WAKE.any { it == w || (w.length >= 6 && Tx.lev(it, w) <= 1) }) return true
        val pn = Tx.phon(Bot.name())
        val pw = Tx.phon(w)
        if (pn.length < 3 || pw.isEmpty()) return false
        return pw == pn || (pn.length >= 5 && Tx.lev(pw, pn) <= 1)
    }

    private fun findWake(t: String): String? {
        val toks = t.split(' ').filter { it.isNotEmpty() }
        for (i in toks.indices) {
            // имя может распознаться одним, двумя или тремя словами («джар вис»)
            for (k in 1..3) {
                if (i + k > toks.size) break
                if (isName(toks.subList(i, i + k).joinToString(""))) return toks.drop(i + k).joinToString(" ")
            }
        }
        return null
    }

    /** Научить узнавать имя: пользователь произносит его, запоминаем, как его слышит распознаватель. */
    fun learnName(cb: (String) -> Unit) {
        listenOnce { heard0 ->
            val heard = Tx.lc(heard0).trim()
            when {
                heard.isEmpty() -> cb("Не расслышал. Попробуйте ещё раз, чуть громче.")
                isName(heard.replace(" ", "")) -> cb("Слышу «$heard» — узнаю ✓")
                else -> {
                    val ex = (Bot.extras() + heard).distinct().takeLast(6)
                    Prefs.wakeExtra = ex.joinToString("|")
                    cb("Запомнил: «$heard» — теперь это тоже ${Bot.name()}.")
                }
            }
        }
    }

    private fun handle(text: String) {
        val cb = once
        if (cb != null) {
            once = null
            if (onceStop) { onceStop = false; bg { stop() } }
            cb(text)
            return
        }
        val t = Tx.lc(text).trim()
        if (Assistant.busy && t.trim(' ', '.', '!') in setOf("стоп", "отмена", "отмени", "не надо", "не отправляй", "хватит", "кортекс стоп")) {
            Assistant.cancel()
            return
        }
        val now = System.currentTimeMillis()
        if (now < followUntil) {
            followUntil = 0
            Assistant.submit(t, true)
            return
        }
        val cmd = findWake(t) ?: return
        if (cmd.isNotBlank()) {
            Assistant.submit(cmd, true)
        } else if (Prefs.wakeTwoStep) {
            Island.show("Слушаю…", -1, false, 7000)
            listenOnce { x -> if (x.isNotBlank()) Assistant.submit(x, true) }
        }
    }

    /** Разовое распознавание фразы (диктовка, голосовой разговор). Пустая строка — не расслышал. */
    fun listenOnce(cb: (String) -> Unit) {
        bg {
            val was = running
            if (!was) {
                val e = start()
                if (e != null) { lastError = e; ui { cb("") }; return@bg }
            }
            onceStop = !was
            once = cb
            uiDelayed(12000) {
                if (once === cb) {
                    once = null
                    if (onceStop) { onceStop = false; bg { stop() } }
                    cb("")
                }
            }
        }
    }

    // ── озвучивание ──
    private fun withTts(f: (TextToSpeech) -> Unit) {
        val t = tts
        if (t != null && ttsReady) { f(t); return }
        ttsQueue.add { tts?.let { f(it) } }
        if (t == null) {
            tts = TextToSpeech(App.inst) { st ->
                if (st == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    val q = ArrayList(ttsQueue)
                    ttsQueue.clear()
                    ui { q.forEach { it() } }
                } else {
                    ui { ttsQueue.clear() }
                }
            }
        }
    }

    fun say(text: String, onDone: (() -> Unit)? = null) {
        if (text.isBlank()) { onDone?.invoke(); return }
        ui {
            withTts { t ->
                val cyr = text.any { it in 'а'..'я' || it in 'А'..'Я' }
                t.setLanguage(if (cyr) Tx.RU else Locale.US)
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { }
                    override fun onDone(utteranceId: String?) { finishSpeak(onDone) }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { finishSpeak(onDone) }
                })
                pause(true)
                t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime())
            }
        }
    }

    /** Заранее поднимает движок озвучивания, чтобы первый ответ вслух не ждал инициализации. */
    fun warmup() { ui { withTts { } } }

    private fun finishSpeak(cb: (() -> Unit)?) {
        pause(false)
        if (expectFollowUp) {
            followUntil = System.currentTimeMillis() + 9000
            expectFollowUp = false
        }
        ui { cb?.invoke() }
    }

    fun stopSpeaking() {
        try { tts?.stop() } catch (e: Exception) { }
        pause(false)
    }
}

object VoiceCtl {
    fun start(ctx: Context): String? {
        if (!Act.granted(Manifest.permission.RECORD_AUDIO)) return "Нет доступа к микрофону."
        if (!Voice.hasModel()) return "Сначала скачайте модель распознавания."
        return try {
            ctx.startForegroundService(Intent(ctx, VoiceService::class.java))
            Prefs.wake = true
            null
        } catch (e: Exception) { "Не удалось запустить прослушивание: " + e.message }
    }

    fun stop(ctx: Context) {
        Prefs.wake = false
        try { ctx.startService(Intent(ctx, VoiceService::class.java).setAction("stop")) } catch (e: Exception) { Voice.stop() }
    }
}

class VoiceService : Service() {
    private var rcv: BroadcastReceiver? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            Prefs.wake = false
            Voice.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val stopPi = PendingIntent.getService(this, 1, Intent(this, VoiceService::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "service")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(Bot.name() + " слушает")
            .setContentText("Скажите «" + Bot.spoken() + "» и команду целиком")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat), "Стоп", stopPi).build())
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(7, n)
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        bg {
            val e = Voice.start()
            if (e != null) ui { Island.show(e, -1, false, 5000) }
        }
        registerScreen()
        return START_STICKY
    }

    private fun registerScreen() {
        if (rcv != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                when (i?.action) {
                    Intent.ACTION_SCREEN_OFF -> if (Prefs.power == 0) Voice.pause(true)
                    Intent.ACTION_SCREEN_ON -> Voice.pause(false)
                }
            }
        }
        val f = IntentFilter()
        f.addAction(Intent.ACTION_SCREEN_OFF)
        f.addAction(Intent.ACTION_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(r, f)
        rcv = r
    }

    override fun onDestroy() {
        rcv?.let { try { unregisterReceiver(it) } catch (e: Exception) { } }
        rcv = null
        Voice.stop()
        super.onDestroy()
    }
}
