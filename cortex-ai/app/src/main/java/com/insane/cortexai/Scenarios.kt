package com.insane.cortexai

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date

class Step(var t: String, var a: String = "", var b: String = "", var n: Int = 0)

class Scn(var name: String, var phrases: MutableList<String> = mutableListOf(), var steps: MutableList<Step> = mutableListOf(), var draft: Boolean = false)

/** Свой конструктор автоматизаций: шаги, условия, повторы, переменные, вложенные сценарии. */
object Scenarios {
    const val MAX_SCN = 40
    const val MAX_STEPS = 60
    const val MAX_PHRASES = 12

    val TYPES: List<Pair<String, String>> = listOf(
        "cmd" to "Выполнить команду",
        "reply" to "Ответить текстом",
        "open" to "Открыть приложение",
        "tap" to "Нажать элемент",
        "point" to "Нажать точку (x%,y%)",
        "type" to "Ввести текст",
        "swipe" to "Свайп",
        "wait" to "Ждать элемент",
        "pause" to "Пауза (с)",
        "if" to "Если на экране есть…",
        "else" to "Иначе",
        "endif" to "Конец условия",
        "repeat" to "Повторить (раз)",
        "endrepeat" to "Конец повтора",
        "run" to "Запустить сценарий",
        "var" to "Задать переменную"
    )

    fun typeName(t: String): String = TYPES.firstOrNull { it.first == t }?.second ?: t

    fun describe(s: Step): String = when (s.t) {
        "pause" -> "Пауза ${s.n} с"
        "repeat" -> "Повторить ${s.n} раз"
        "wait" -> "Ждать «${s.a}» до ${if (s.n in 1..12) s.n else 12} с"
        "var" -> "{${s.a}} = ${s.b}"
        "else", "endif", "endrepeat" -> typeName(s.t)
        else -> typeName(s.t) + ": " + s.a
    }

    fun toJson(s: Scn): JSONObject {
        val st = JSONArray()
        for (x in s.steps) st.put(JSONObject().put("t", x.t).put("a", x.a).put("b", x.b).put("n", x.n))
        return JSONObject().put("name", s.name).put("phrases", JSONArray(s.phrases)).put("steps", st).put("draft", s.draft)
    }

    fun fromJson(o: JSONObject): Scn {
        val s = Scn(o.optString("name", "Без названия"))
        val ph = o.optJSONArray("phrases") ?: JSONArray()
        for (i in 0 until ph.length()) if (s.phrases.size < MAX_PHRASES) s.phrases.add(ph.optString(i))
        val st = o.optJSONArray("steps") ?: JSONArray()
        for (i in 0 until st.length()) {
            if (s.steps.size >= MAX_STEPS) break
            val x = st.getJSONObject(i)
            s.steps.add(Step(x.optString("t"), x.optString("a"), x.optString("b"), x.optInt("n")))
        }
        s.draft = o.optBoolean("draft")
        return s
    }

    fun load(): MutableList<Scn> {
        val out = ArrayList<Scn>()
        try {
            val a = JSONArray(Prefs.s("scenarios", "[]"))
            for (i in 0 until a.length()) out.add(fromJson(a.getJSONObject(i)))
        } catch (e: Exception) { }
        return out
    }

    fun save(l: List<Scn>) {
        val a = JSONArray()
        for (s in l) a.put(toJson(s))
        Prefs.put("scenarios", a.toString())
    }

    fun validate(s: Scn): List<String> {
        val e = ArrayList<String>()
        if (s.name.isBlank()) e.add("Нет названия")
        if (s.steps.isEmpty()) e.add("Нет шагов")
        if (s.steps.size > MAX_STEPS) e.add("Больше $MAX_STEPS шагов")
        var ifs = 0
        var reps = 0
        val dirs = setOf("вверх", "вниз", "влево", "вправо", "up", "down", "left", "right")
        for ((i, st) in s.steps.withIndex()) {
            val n = i + 1
            when (st.t) {
                "cmd", "reply", "open", "tap", "type", "wait", "run" -> if (st.a.isBlank()) e.add("Шаг $n: пустой параметр")
                "swipe" -> if (st.a.trim().lowercase() !in dirs) e.add("Шаг $n: направление (вверх/вниз/влево/вправо)")
                "point" -> if (!Regex("^\\s*\\d+(\\.\\d+)?%?\\s*,\\s*\\d+(\\.\\d+)?%?\\s*$").matches(st.a)) e.add("Шаг $n: формат «x,y» или «x%,y%»")
                "pause" -> if (st.n !in 1..30) e.add("Шаг $n: пауза 1–30 с")
                "var" -> if (st.a.isBlank()) e.add("Шаг $n: нет имени переменной")
                "if" -> { ifs++; if (st.a.isBlank()) e.add("Шаг $n: пустое условие") }
                "else" -> if (ifs <= 0) e.add("Шаг $n: «Иначе» без условия")
                "endif" -> { ifs--; if (ifs < 0) e.add("Шаг $n: лишний «Конец условия»") }
                "repeat" -> { reps++; if (st.n !in 1..10) e.add("Шаг $n: повтор 1–10") }
                "endrepeat" -> { reps--; if (reps < 0) e.add("Шаг $n: лишний «Конец повтора»") }
                else -> e.add("Шаг $n: неизвестный тип «${st.t}»")
            }
        }
        if (ifs > 0) e.add("Не закрыто условие")
        if (reps > 0) e.add("Не закрыт повтор")
        return e
    }

    private fun sub(s: String, vars: Map<String, String>): String {
        var r = s
        for ((k, v) in vars) r = r.replace("{$k}", v)
        val d = Date()
        return r.replace("{time}", SimpleDateFormat("HH:mm", Tx.RU).format(d)).replace("{date}", SimpleDateFormat("dd.MM.yyyy", Tx.RU).format(d))
    }

    fun run(s: Scn, depth: Int = 0, vars: MutableMap<String, String> = HashMap()): String {
        if (depth > 3) return "Слишком глубокая вложенность сценариев."
        val errs = validate(s)
        if (errs.isNotEmpty()) return "Ошибка в сценарии: " + errs.first()
        if (!A11y.on() && s.steps.any { it.t != "cmd" && it.t != "reply" && it.t != "open" && it.t != "pause" && it.t != "var" && it.t != "run" }) return Act.NEED_A11Y
        if (s.steps.any { it.t != "cmd" && it.t != "reply" && it.t != "pause" && it.t != "var" && it.t != "run" } && !Lock.ensure()) return Lock.deferCurrent()
        return exec(s.steps, 0, s.steps.size, depth, vars, s.name) ?: (vars.remove("_out") ?: "Готово.")
    }

    private fun block(st: List<Step>, start: Int, open: String, close: String, allowElse: Boolean): Pair<Int, Int> {
        var depth = 0
        var els = -1
        for (j in start + 1 until st.size) {
            val t = st[j].t
            if (t == open) depth++
            else if (t == close) { if (depth == 0) return Pair(els, j); depth-- }
            else if (allowElse && t == "else" && depth == 0 && els < 0) els = j
        }
        return Pair(els, st.size - 1)
    }

    private fun sleepCancelable(ms: Long): Boolean {
        var left = ms
        while (left > 0) {
            if (Assistant.cancelFlag) return false
            val d = minOf(250L, left)
            Thread.sleep(d)
            left -= d
        }
        return true
    }

    private fun exec(st: List<Step>, from: Int, to: Int, depth: Int, vars: MutableMap<String, String>, name: String): String? {
        var i = from
        while (i < to) {
            if (Assistant.cancelFlag) return "Остановлено."
            val s = st[i]
            val num = i + 1
            Island.show("$name: шаг $num/${st.size}", num * 100 / st.size, true)
            when (s.t) {
                "open" -> {
                    val r = Act.openApp(sub(s.a, vars))
                    if (r.startsWith("Не")) return "Шаг $num: $r"
                    if (!sleepCancelable(1600)) return "Остановлено."
                }
                "tap" -> {
                    val lbl = sub(s.a, vars)
                    if (!A11y.clickLabel(lbl)) return "Шаг $num: не нашёл «$lbl» на экране."
                    if (!sleepCancelable(600)) return "Остановлено."
                }
                "point" -> {
                    val m = Regex("^\\s*(\\d+(?:\\.\\d+)?)(%?)\\s*,\\s*(\\d+(?:\\.\\d+)?)(%?)\\s*$").find(s.a)
                    if (m != null) {
                        val dm = App.inst.resources.displayMetrics
                        val x = m.groupValues[1].toFloat().let { if (m.groupValues[2] == "%") it / 100f * dm.widthPixels else it }
                        val y = m.groupValues[3].toFloat().let { if (m.groupValues[4] == "%") it / 100f * dm.heightPixels else it }
                        A11y.tapPoint(x, y)
                    }
                    if (!sleepCancelable(600)) return "Остановлено."
                }
                "type" -> {
                    val r = Act.typeText(sub(s.a, vars), null, true)
                    if (r.startsWith("Не")) return "Шаг $num: $r"
                    if (!sleepCancelable(400)) return "Остановлено."
                }
                "swipe" -> {
                    A11y.swipe(s.a)
                    if (!sleepCancelable(500)) return "Остановлено."
                }
                "wait" -> {
                    val sec = if (s.n in 1..12) s.n else 12
                    val lbl = sub(s.a, vars)
                    if (!A11y.waitFor(lbl, sec * 1000L)) return "Шаг $num: не дождался «$lbl»."
                }
                "pause" -> if (!sleepCancelable(s.n.coerceIn(1, 30) * 1000L)) return "Остановлено."
                "var" -> vars[s.a.trim()] = sub(s.b, vars)
                "run" -> {
                    val target = load().firstOrNull { Tx.lc(it.name) == Tx.lc(s.a).trim() } ?: return "Шаг $num: сценарий «${s.a}» не найден."
                    if (depth + 1 > 3) return "Слишком глубокая вложенность сценариев."
                    val errs = validate(target)
                    if (errs.isNotEmpty()) return "Ошибка в сценарии «${target.name}»: " + errs.first()
                    val r = exec(target.steps, 0, target.steps.size, depth + 1, vars, target.name)
                    if (r != null) return r
                }
                "reply" -> vars["_out"] = (vars["_out"]?.let { "$it\n" } ?: "") + sub(s.a, vars)
                "cmd" -> {
                    val c = sub(s.a, vars)
                    val r = Router.route(c, false) ?: return "Шаг $num: не понял команду «$c»."
                    if (r.confirm != null) return r.text
                    vars["_out"] = r.text
                }
                "if" -> {
                    val (els, end) = block(st, i, "if", "endif", true)
                    val cond = Tx.lc(A11y.screen(6000)).contains(Tx.lc(sub(s.a, vars)))
                    val r = if (cond) exec(st, i + 1, if (els >= 0) els else end, depth, vars, name)
                    else if (els >= 0) exec(st, els + 1, end, depth, vars, name) else null
                    if (r != null) return r
                    i = end
                }
                "repeat" -> {
                    val (_, end) = block(st, i, "repeat", "endrepeat", false)
                    for (k in 1..s.n.coerceIn(1, 10)) {
                        val r = exec(st, i + 1, end, depth, vars, name)
                        if (r != null) return r
                    }
                    i = end
                }
            }
            i++
        }
        return null
    }

    /** Черновик сценария от ИИ (сохраняется как черновик — проверьте перед запуском). */
    fun draftFromAi(request: String): Scn {
        val sys = "Ты проектируешь сценарий автоматизации Android. Верни ТОЛЬКО JSON без пояснений и без markdown: " +
            "{\"name\":\"...\",\"phrases\":[\"голосовая фраза\"],\"steps\":[{\"t\":\"тип\",\"a\":\"параметр\",\"b\":\"\",\"n\":0}]}. " +
            "Типы шагов: open (a=название приложения), tap (a=подпись элемента на экране), point (a=\"x%,y%\"), type (a=текст), " +
            "swipe (a=вверх|вниз|влево|вправо), wait (a=подпись элемента, n=секунды до 12), pause (n=1..30 секунд), " +
            "if (a=текст на экране) … else … endif, repeat (n=1..10) … endrepeat, run (a=имя другого сценария), var (a=имя, b=значение). " +
            "Не больше 30 шагов. Названия и подписи — на языке запроса."
        var txt = Ai.ask(sys, request).trim()
        val i = txt.indexOf('{')
        val j = txt.lastIndexOf('}')
        if (i < 0 || j <= i) throw RuntimeException("ИИ не вернул сценарий")
        txt = txt.substring(i, j + 1)
        val s = fromJson(JSONObject(txt))
        s.draft = true
        return s
    }
}
