package com.insane.cortexai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.reflect.KProperty

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        inst = this
        Prefs.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("service", "Прослушивание", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("reminders", "Напоминания", NotificationManager.IMPORTANCE_HIGH))
        ChatStore.init(this)
        if (Prefs.speak) Voice.warmup()
    }

    companion object {
        lateinit var inst: App
    }
}

object Runner {
    private val ex = Executors.newSingleThreadExecutor()
    fun exec(f: () -> Unit) {
        ex.execute {
            try { f() } catch (e: Throwable) { android.util.Log.e("cortex", "task", e) }
        }
    }
}

private val mainH = Handler(Looper.getMainLooper())
fun ui(f: () -> Unit) { mainH.post { f() } }
fun uiDelayed(ms: Long, f: () -> Unit) { mainH.postDelayed({ f() }, ms) }
fun bg(f: () -> Unit) {
    Thread {
        try { f() } catch (e: Throwable) { android.util.Log.e("cortex", "bg", e) }
    }.start()
}

class PS(private val k: String, private val d: String = "") {
    operator fun getValue(o: Any?, p: KProperty<*>): String = Prefs.s(k, d)
    operator fun setValue(o: Any?, p: KProperty<*>, v: String) { Prefs.put(k, v) }
}

class PI(private val k: String, private val d: Int = 0) {
    operator fun getValue(o: Any?, p: KProperty<*>): Int = Prefs.i(k, d)
    operator fun setValue(o: Any?, p: KProperty<*>, v: Int) { Prefs.put(k, v) }
}

class PB(private val k: String, private val d: Boolean = false) {
    operator fun getValue(o: Any?, p: KProperty<*>): Boolean = Prefs.b(k, d)
    operator fun setValue(o: Any?, p: KProperty<*>, v: Boolean) { Prefs.put(k, v) }
}

object Prefs {
    private lateinit var sp: SharedPreferences
    fun init(c: Context) { sp = c.getSharedPreferences("cortex", Context.MODE_PRIVATE) }
    fun s(k: String, d: String = ""): String = sp.getString(k, d) ?: d
    fun i(k: String, d: Int = 0): Int = sp.getInt(k, d)
    fun b(k: String, d: Boolean = false): Boolean = sp.getBoolean(k, d)
    fun put(k: String, v: String) { sp.edit().putString(k, v).apply() }
    fun put(k: String, v: Int) { sp.edit().putInt(k, v).apply() }
    fun put(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply() }
    fun clearAll() { sp.edit().clear().apply() }

    var userName by PS("userName")
    var aiBase by PS("aiBase", "https://openrouter.ai/api/v1")
    var aiKey by PS("aiKey")
    var aiModel by PS("aiModel", "auto")
    var aiFallback by PS("aiFallback")
    var aiStyle by PI("aiStyle", 1)
    var aiLang by PS("aiLang", "auto")
    var agentTools by PB("agentTools", true)
    /** Полный ИИ-режим: любую фразу понимает ИИ и сам управляет телефоном. */
    var aiFirst by PB("aiFirst", true)
    /** Имя ассистента (на него же он откликается голосом). */
    var botName by PS("botName", "Cortex")
    /** Как распознаватель слышит имя у этого пользователя (варианты через «|»). */
    var wakeExtra by PS("wakeExtra", "")
    var aiMaxTokens by PI("aiMaxTokens", 2048)
    var aiHistory by PI("aiHistory", 10)
    var tokIn by PI("tokIn", 0)
    var tokOut by PI("tokOut", 0)
    var tokLast by PS("tokLast", "")
    var speak by PB("speak", false)
    var msgApp by PS("lastMsgApp", "")
    var msgConfirm by PB("msgConfirm", false)
    var sendDelay by PI("sendDelay", 3)
    var wake by PB("wake", false)
    var wakeTwoStep by PB("wakeTwoStep", false)
    var voiceLang by PS("voiceLang", "ru")
    var contDialog by PB("contDialog", false)
    var power by PI("power", 1)
    var flashCmd by PB("flashCmd", true)
    var islandMode by PI("islandMode", 1)
    var isSize by PI("isSize", 100)
    var isAlpha by PI("isAlpha", 95)
    var isW by PI("isW", 100)
    var isH by PI("isH", 100)
    var isRadius by PI("isRadius", 22)
    var isBorder by PB("isBorder", false)
    var isColor by PS("isColor", "фиолетовый")
    var isAnim by PS("isAnim", "плавная")
    var isContent by PS("isContent", "статус")
    var isX by PI("isX", 0)
    var isY by PI("isY", 28)
}

object Store {
    private fun arr(k: String): JSONArray =
        try { JSONArray(Prefs.s(k, "[]")) } catch (e: Exception) { JSONArray() }

    fun list(name: String): MutableList<String> {
        val a = arr("list_$name")
        return MutableList(a.length()) { a.optString(it) }
    }

    fun saveList(name: String, l: List<String>) { Prefs.put("list_$name", JSONArray(l).toString()) }
    fun facts(): MutableList<String> = list("facts")
    fun saveFacts(l: List<String>) { saveList("facts", l) }
}

object Tx {
    val RU: Locale = Locale("ru")
    fun lc(s: String): String = s.lowercase(RU).replace('ё', 'е')
    fun cap(s: String): String = if (s.isEmpty()) s else s.substring(0, 1).uppercase(RU) + s.substring(1)

    private val U = mapOf(
        "ноль" to 0, "нуль" to 0, "один" to 1, "одна" to 1, "одну" to 1, "два" to 2, "две" to 2, "три" to 3,
        "четыре" to 4, "пять" to 5, "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9, "десять" to 10,
        "одиннадцать" to 11, "двенадцать" to 12, "тринадцать" to 13, "четырнадцать" to 14, "пятнадцать" to 15,
        "шестнадцать" to 16, "семнадцать" to 17, "восемнадцать" to 18, "девятнадцать" to 19
    )
    private val T = mapOf(
        "двадцать" to 20, "тридцать" to 30, "сорок" to 40, "пятьдесят" to 50,
        "шестьдесят" to 60, "семьдесят" to 70, "восемьдесят" to 80, "девяносто" to 90
    )
    private val H = mapOf(
        "сто" to 100, "двести" to 200, "триста" to 300, "четыреста" to 400, "пятьсот" to 500,
        "шестьсот" to 600, "семьсот" to 700, "восемьсот" to 800, "девятьсот" to 900,
        "двухсот" to 200, "трехсот" to 300, "четырехсот" to 400, "пятисот" to 500, "шестисот" to 600,
        "семисот" to 700, "восьмисот" to 800, "девятисот" to 900
    )

    private fun rank(w: String): Int = when {
        H.containsKey(w) -> 3
        T.containsKey(w) -> 2
        U.containsKey(w) -> 1
        else -> 0
    }

    private fun value(w: String): Int = H[w] ?: T[w] ?: U[w] ?: 0

    /** Слова-числа -> цифры; «полчаса» и т.п. */
    fun numbers(s0: String): String {
        val s = s0.replace(rx("пол\\s?часа"), "30 минут").replace("полтора часа", "90 минут")
            .replace("полторы минуты", "90 секунд").replace("четверть часа", "15 минут")
        val toks = s.split(' ')
        val out = ArrayList<String>()
        var i = 0
        while (i < toks.size) {
            if (rank(toks[i]) > 0) {
                var total = 0L
                var cur = 0L
                var prev = 99
                var j = i
                while (j < toks.size) {
                    val w = toks[j]
                    val r = rank(w)
                    if (r in 1 until prev) {
                        cur += value(w); prev = r; j++
                    } else if (r == 0 && j > i && (w.startsWith("тысяч") || w.startsWith("миллион"))) {
                        val mul = if (w.startsWith("тысяч")) 1000L else 1000000L
                        total += (if (cur == 0L) 1L else cur) * mul
                        cur = 0; prev = 99; j++
                    } else break
                }
                out.add((total + cur).toString())
                i = j
            } else {
                out.add(toks[i]); i++
            }
        }
        return out.joinToString(" ")
    }

    fun duration(t: String): Long? {
        var total = 0L
        var found = false
        for (m in rx("(\\d+(?:[.,]\\d+)?)\\s*(сек|мин|час)[а-я]*").findAll(t)) {
            val n = m.groupValues[1].replace(',', '.').toDouble()
            val u = when (m.groupValues[2]) { "сек" -> 1000L; "мин" -> 60000L; else -> 3600000L }
            total += (n * u).toLong(); found = true
        }
        if (!found) {
            val m = rx("(?:на|через)\\s+(час|минуту|секунду)").find(t)
            if (m != null) {
                total = when (m.groupValues[1]) { "час" -> 3600000L; "минуту" -> 60000L; else -> 1000L }
                found = true
            }
        }
        return if (found) total else null
    }

    class Clock(val h: Int, val m: Int)

    private fun dayPart(h0: Int, part: String): Int {
        var h = h0
        when (part) {
            "вечера" -> if (h < 12) h += 12
            "дня" -> if (h in 1..11) h += 12
            "ночи", "утра" -> if (h == 12) h = 0
        }
        return h % 24
    }

    fun clock(t: String): Clock? {
        val m1 = rx("(?:в|к|на|около)\\s+(\\d{1,2})[:.\\s](\\d{2})(?!\\d)(?:\\s*(утра|дня|вечера|ночи))?").find(t)
        if (m1 != null) {
            val h = m1.groupValues[1].toInt()
            val mi = m1.groupValues[2].toInt()
            if (h in 0..24 && mi in 0..59) return Clock(dayPart(h, m1.groupValues[3]), mi)
        }
        val m2 = rx("(?:в|к|на|около)\\s+(\\d{1,2})(?!\\d)(?:\\s*час[а-я]*)?(?:\\s*(утра|дня|вечера|ночи))?").find(t)
        if (m2 != null) {
            val h = m2.groupValues[1].toInt()
            if (h in 0..24) return Clock(dayPart(h, m2.groupValues[2]), 0)
        }
        return null
    }

    private val WD = listOf("понедельник", "вторник", "сред", "четверг", "пятниц", "суббот", "воскресень")

    fun whenOf(t: String, now: Long = System.currentTimeMillis()): Long? {
        if (t.contains("через")) {
            val d = duration(t)
            if (d != null) return now + d
        }
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        var shift = -1
        if (t.contains("послезавтра")) shift = 2 else if (t.contains("завтра")) shift = 1 else if (t.contains("сегодня")) shift = 0
        for ((i, w) in WD.withIndex()) {
            if (rx("(?:в|во|на)\\s+$w").containsMatchIn(t)) {
                val target = if (i == 6) 1 else i + 2
                var diff = (target - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                if (diff == 0) diff = 7
                shift = diff
            }
        }
        var h = -1
        var mi = 0
        val c = clock(t)
        if (c != null) { h = c.h; mi = c.m }
        else if (t.contains("утром")) h = 8
        else if (t.contains("днем")) h = 13
        else if (t.contains("вечером")) h = 19
        else if (t.contains("ночью")) h = 23
        else if (shift >= 0) h = 9
        if (h < 0) return null
        cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, mi)
        if (shift > 0) cal.add(Calendar.DAY_OF_YEAR, shift)
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    fun stripTime(t: String): String {
        var s = t
        s = s.replace(rx("через\\s+(?:час|минуту|секунду)(?![а-я])"), " ")
        s = s.replace(rx("через\\s+(?:\\d+(?:[.,]\\d+)?\\s*[а-я]+\\s*)+"), " ")
        s = s.replace(rx("(?:в|к|на|около)\\s+\\d{1,2}(?:[:.\\s]\\d{2})?(?!\\d)(?:\\s*час[а-я]*)?(?:\\s*(?:утра|дня|вечера|ночи))?"), " ")
        s = s.replace(rx("(?:в|во|на)\\s+(?:понедельник|вторник|среду|четверг|пятницу|субботу|воскресенье)"), " ")
        s = s.replace(rx("послезавтра|завтра|сегодня|утром|днем|вечером|ночью"), " ")
        s = s.replace(rx("каждый день|ежедневно|каждую неделю|еженедельно|один раз"), " ")
        return s.replace(rx("\\s+"), " ").trim()
    }

    private val TR = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ж' to "zh", 'з' to "z", 'и' to "i",
        'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s",
        'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "h", 'ц' to "c", 'ч' to "ch", 'ш' to "sh", 'щ' to "sh", 'ъ' to "",
        'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya", 'ё' to "e"
    )

    /**
     * «Звучание» слова латиницей: «ютуб» и «YouTube», «твич» и «Twitch», «роблокс» и «Roblox» дают одинаковый результат.
     * Русская речь распознаётся кириллицей, а приложения часто подписаны по-английски — так их можно сравнить.
     */
    fun phon(s0: String): String {
        var s = translit(s0.lowercase()).replace(rx("[^a-z]"), "")
        for ((a, b) in listOf("dzh" to "j", "dj" to "j", "zh" to "j", "tch" to "c", "ch" to "c", "sch" to "s", "sh" to "s",
                "ph" to "f", "th" to "t", "ck" to "k", "kh" to "h", "x" to "ks", "q" to "k", "w" to "v", "z" to "s"))
            s = s.replace(a, b)
        s = s.replace(rx("g(?=[eiy])"), "j").replace(rx("c(?=[eiy])"), "s").replace("c", "k")
        s = s.replace(rx("(?<=[^aeiouy])h"), "").replace(rx("^h"), "")
        s = s.replace(rx("[aeiouy]+"), "a").replace(rx("(.)\\1+"), "$1")
        return s
    }

    /** Насколько похоже звучат запрос и название: 74 — одинаково, 72 — начинается так же, 66 — почти, 0 — нет. */
    fun soundsLike(q: String, label: String): Int {
        val pq = phon(q)
        val pl = phon(label)
        if (pq.length < 3) return 0
        if (pl == pq) return 74
        if (pl.startsWith(pq) || pl.contains(pq)) return 72
        val tol = if (pq.length >= 7) pq.length / 3 else Math.max(1, pq.length / 4)
        var best = lev(pq, pl)
        for (n in Math.max(1, pq.length - 1)..(pq.length + 2)) best = Math.min(best, lev(pq, pl.take(n)))
        return if (best <= tol) 66 else 0
    }

    fun translit(s: String): String {
        val sb = StringBuilder()
        for (ch in s) sb.append(TR[ch] ?: ch.toString())
        return sb.toString()
    }

    fun lev(a: String, b: String): Int {
        if (a == b) return 0
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }
}

object Calc {
    private class P(val s: String) {
        var i = 0
        fun expr(): Double {
            var v = term()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                val op = s[i++]
                val r = term()
                v = if (op == '+') v + r else v - r
            }
            return v
        }
        fun term(): Double {
            var v = pow()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val op = s[i++]
                val r = pow()
                if (op == '*') v *= r else { if (r == 0.0) throw ArithmeticException("div0"); v /= r }
            }
            return v
        }
        fun pow(): Double {
            val b = unary()
            if (i < s.length && s[i] == '^') { i++; return Math.pow(b, pow()) }
            return b
        }
        fun unary(): Double {
            if (i < s.length && s[i] == '-') { i++; return -unary() }
            if (i < s.length && s[i] == '+') { i++; return unary() }
            var v = atom()
            while (i < s.length && s[i] == '%') { i++; v /= 100.0 }
            return v
        }
        fun atom(): Double {
            if (i < s.length && s[i] == '(') {
                i++
                val v = expr()
                if (i >= s.length || s[i] != ')') throw IllegalArgumentException("paren")
                i++
                return v
            }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            return s.substring(st, i).toDouble()
        }
    }

    fun eval(expr: String): Double? {
        return try {
            val p = P(expr.replace(" ", "").replace(',', '.'))
            val v = p.expr()
            if (p.i != p.s.length || v.isNaN() || v.isInfinite()) null else v
        } catch (e: Exception) { null }
    }

    fun fmt(d: Double): String {
        if (d == Math.floor(d) && Math.abs(d) < 1e15) return d.toLong().toString()
        return String.format(Locale.US, "%.6f", d).trimEnd('0').trimEnd('.')
    }

    /** Разбирает голосовое арифметическое выражение; null если это не арифметика. */
    fun fromText(t0: String): String? {
        var t = t0
        t = t.replace(rx("(\\d+(?:[.,]\\d+)?)\\s*процент[а-яa-z0-9]*\\s+от\\s+(\\d+(?:[.,]\\d+)?)"), "($2*$1/100)")
        t = t.replace(rx("умножить на|помножить на|умножь на|умноженное на"), "*")
            .replace(rx("разделить на|поделить на|делить на|раздели на|подели на"), "/")
            .replace("в степени", "^").replace("плюс", "+").replace("минус", "-")
            .replace("×", "*").replace("÷", "/").replace(rx("(?<=\\d)\\s*х\\s*(?=\\d)"), "*")
        t = t.replace(rx("^(?:посчитай|вычисли|сколько будет|сколько получится|реши|подсчитай|calculate)\\s*"), "")
        t = t.replace("=", "").trim()
        if (!rx("^[\\d\\s+\\-*/^().,%]+$").matches(t)) return null
        if (!rx("\\d").containsMatchIn(t) || !rx("[+\\-*/^%]").containsMatchIn(t)) return null
        val v = eval(t) ?: return null
        return fmt(v)
    }
}

/** Имя ассистента: показывается в интерфейсе, на него он откликается и так себя называет в ответах ИИ. */
object Bot {
    fun name(): String = Prefs.botName.trim().ifBlank { "Cortex" }
    fun upper(): String = name().uppercase()
    /** Имя по умолчанию — для него есть готовые варианты распознавания «кортекс/картекс/…». */
    fun isDefault(): Boolean = Tx.phon(name()) == Tx.phon("cortex")
    /** Как имя звучит по-русски (для подсказок «Скажите «…»»). */
    fun spoken(): String = if (isDefault()) "Кортекс" else name()
    fun extras(): List<String> = Prefs.wakeExtra.split('|').map { Tx.lc(it).trim() }.filter { it.isNotEmpty() }

    fun rename(n0: String): String? {
        val n = n0.trim().trim('.', '!', '«', '»', '"', ' ').replace(rx("\\s+"), " ")
        if (n.length < 2 || n.length > 24) return "Имя должно быть от 2 до 24 символов."
        if (Tx.phon(n).length < 3) return "Слишком короткое имя — его будет трудно отличить от других слов. Выберите подлиннее."
        Prefs.botName = n.replaceFirstChar { it.uppercaseChar() }
        Prefs.wakeExtra = ""
        return null
    }
}
