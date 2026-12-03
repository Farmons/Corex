package com.insane.cortexai

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Конвертер единиц и валют голосом: «сколько 500 долларов в рублях», «10 километров в мили», «30 градусов цельсия в фаренгейты». */
object Conv {
    private class U(val stems: List<String>, val kind: String, val k: Double, val name: String)

    private val UNITS = listOf(
        U(listOf("миллиметр", "мм"), "len", 0.001, "мм"), U(listOf("сантиметр", "см"), "len", 0.01, "см"),
        U(listOf("километр", "км"), "len", 1000.0, "км"), U(listOf("метр", "м"), "len", 1.0, "м"),
        U(listOf("дюйм"), "len", 0.0254, "дюйм."), U(listOf("фут", "футов"), "len", 0.3048, "фут."),
        U(listOf("ярд"), "len", 0.9144, "ярд."), U(listOf("мил"), "len", 1609.344, "миль"),
        U(listOf("миллиграмм", "мг"), "mass", 0.000001, "мг"), U(listOf("килограмм", "кило", "кг"), "mass", 1.0, "кг"),
        U(listOf("грамм", "г"), "mass", 0.001, "г"), U(listOf("тонн"), "mass", 1000.0, "т"),
        U(listOf("фунт"), "mass", 0.45359237, "фунт."), U(listOf("унци"), "mass", 0.0283495, "унц."),
        U(listOf("миллилитр", "мл"), "vol", 0.001, "мл"), U(listOf("литр", "л"), "vol", 1.0, "л"),
        U(listOf("галлон"), "vol", 3.78541, "галл."),
        U(listOf("секунд", "сек"), "time", 1.0, "с"), U(listOf("минут", "мин"), "time", 60.0, "мин"),
        U(listOf("час"), "time", 3600.0, "ч"), U(listOf("сут", "день", "дня", "дней"), "time", 86400.0, "дн."),
        U(listOf("недел"), "time", 604800.0, "нед."),
        U(listOf("килобайт", "кб"), "data", 1024.0, "КБ"), U(listOf("мегабайт", "мб"), "data", 1048576.0, "МБ"),
        U(listOf("гигабайт", "гб", "гиг"), "data", 1073741824.0, "ГБ"), U(listOf("терабайт", "тб"), "data", 1099511627776.0, "ТБ")
    )

    private val CUR = listOf(
        "доллар" to "USD", "бакс" to "USD", "евро" to "EUR", "рубл" to "RUB", "юан" to "CNY", "тенге" to "KZT",
        "гривн" to "UAH", "стерлинг" to "GBP", "иен" to "JPY", "йен" to "JPY", "вон" to "KRW", "лир" to "TRY",
        "сом" to "KGS", "сум" to "UZS", "драм" to "AMD", "лари" to "GEL", "злот" to "PLN", "дирхам" to "AED", "бат" to "THB"
    )

    private fun unit(w: String): U? {
        val x = w.trim().trimEnd('.')
        for (u in UNITS) for (s in u.stems) if (x == s || (s.length >= 3 && x.startsWith(s))) return u
        return null
    }

    private fun cur(w: String): String? = CUR.firstOrNull { w.contains(it.first) }?.second

    private fun temp(w: String): String? = when {
        w.contains("цельс") -> "C"; w.contains("фаренг") -> "F"; w.contains("кельв") -> "K"; else -> null
    }

    private fun fmt(v: Double): String {
        val a = Math.abs(v)
        val s = if (a >= 1000 || a == Math.floor(a)) String.format(Locale.US, "%,.2f", v) else if (a >= 1) String.format(Locale.US, "%.3f", v) else String.format(Locale.US, "%.5f", v)
        return s.trimEnd('0').trimEnd('.').replace(",", " ").replace(".", ",")
    }

    private val RX = rx("^(?:сколько(?:\\s+будет)?|переведи|конвертируй|посчитай)?\\s*(\\d+(?:[.,]\\d+)?)\\s+(.+?)\\s+(?:в|во|это сколько)\\s+(.+?)\\s*$")

    fun fromText(t: String): String? {
        val m = RX.find(t) ?: return null
        val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val a = m.groupValues[2].trim()
        val b = m.groupValues[3].trim()
        val ta = temp(a); val tb = temp(b)
        if (ta != null && tb != null) {
            val c = when (ta) { "F" -> (v - 32) * 5 / 9; "K" -> v - 273.15; else -> v }
            val r = when (tb) { "F" -> c * 9 / 5 + 32; "K" -> c + 273.15; else -> c }
            return "${fmt(v)} °$ta = ${fmt(r)} °$tb"
        }
        val ca = if (a.contains("фунт") && !a.contains("стерлинг")) null else cur(a)
        val cb = if (b.contains("фунт") && !b.contains("стерлинг")) null else cur(b)
        if (ca != null && cb != null) {
            val rate = rate(ca, cb) ?: return "Не удалось получить курс валют (нужен интернет)."
            return "${fmt(v)} $ca = ${fmt(v * rate)} $cb (курс ${fmt(rate)})"
        }
        val ua = unit(a.split(' ').last()) ?: unit(a) ?: return null
        val ub = unit(b.split(' ').first()) ?: unit(b) ?: return null
        if (ua.kind != ub.kind) return null
        return "${fmt(v)} ${ua.name} = ${fmt(v * ua.k / ub.k)} ${ub.name}"
    }

    /** Курс с кешем на 6 часов (open.er-api.com, без ключа). */
    private fun rate(from: String, to: String): Double? {
        val key = "fx_$from"
        val now = System.currentTimeMillis()
        var js = Prefs.s(key)
        val at = Prefs.s(key + "_at").toLongOrNull() ?: 0L
        if (js.isBlank() || now - at > 6 * 3600000L) {
            try {
                val c = URL("https://open.er-api.com/v6/latest/$from").openConnection() as HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 6000
                val txt = c.inputStream.bufferedReader().use { it.readText() }
                if (JSONObject(txt).optString("result") == "success") {
                    js = txt
                    Prefs.put(key, txt); Prefs.put(key + "_at", now.toString())
                }
            } catch (e: Exception) { }
        }
        if (js.isBlank()) return null
        return try { JSONObject(js).getJSONObject("rates").getDouble(to) } catch (e: Exception) { null }
    }
}

/** Перевод фраз: «как будет спасибо по-японски», «переведи доброе утро на английский». */
object Translate {
    private val LANGS = listOf(
        "англ" to ("en" to "английский"), "немец" to ("de" to "немецкий"), "немецк" to ("de" to "немецкий"), "франц" to ("fr" to "французский"),
        "испан" to ("es" to "испанский"), "итальян" to ("it" to "итальянский"), "япон" to ("ja" to "японский"), "китай" to ("zh-CN" to "китайский"),
        "корей" to ("ko" to "корейский"), "турец" to ("tr" to "турецкий"), "арабск" to ("ar" to "арабский"), "португал" to ("pt" to "португальский"),
        "польск" to ("pl" to "польский"), "украин" to ("uk" to "украинский"), "казах" to ("kk" to "казахский"), "узбек" to ("uz" to "узбекский"),
        "грузин" to ("ka" to "грузинский"), "армян" to ("hy" to "армянский"), "хинди" to ("hi" to "хинди"), "тайск" to ("th" to "тайский"),
        "вьетнам" to ("vi" to "вьетнамский"), "греческ" to ("el" to "греческий"), "чешск" to ("cs" to "чешский"), "финск" to ("fi" to "финский"),
        "шведск" to ("sv" to "шведский"), "норвеж" to ("no" to "норвежский"), "нидерланд" to ("nl" to "нидерландский"), "голланд" to ("nl" to "нидерландский"),
        "латин" to ("la" to "латынь"), "русск" to ("ru" to "русский")
    )

    private fun lang(w: String): Pair<String, String>? = LANGS.firstOrNull { w.contains(it.first) }?.second

    private val R1 = rx("^(?:как\\s+(?:будет|сказать|пишется|перевести)|переведи|перевод)\\s+(?:слово\\s+|фразу\\s+)?(.+?)\\s+(?:на\\s+([а-я]+)(?:\\s+язык)?|по-([а-я]+))$")
    private val R2 = rx("^как\\s+по-([а-я]+)\\s+(?:будет|сказать|пишется)\\s+(.+)$")

    fun match(t: String): Pair<String, Pair<String, String>>? {
        R1.find(t)?.let { m ->
            val l = lang(m.groupValues[2].ifBlank { m.groupValues[3] }) ?: return null
            return Pair(m.groupValues[1].trim(), l)
        }
        R2.find(t)?.let { m ->
            val l = lang(m.groupValues[1]) ?: return null
            return Pair(m.groupValues[2].trim(), l)
        }
        return null
    }

    fun run(phrase: String, l: Pair<String, String>): String {
        if (Ai.ready()) {
            return try {
                Ai.ask("Ты переводчик. Переведи фразу пользователя на ${l.second} язык. Ответь только переводом. " +
                    "Если язык пишется не латиницей, добавь в скобках произношение русскими буквами. Без пояснений.", phrase).trim()
            } catch (e: Exception) { openWeb(phrase, l) }
        }
        return openWeb(phrase, l)
    }

    private fun openWeb(phrase: String, l: Pair<String, String>): String {
        val url = "https://translate.google.com/?sl=auto&tl=${l.first}&text=" + android.net.Uri.encode(phrase) + "&op=translate"
        if (!Lock.ensure()) return Lock.deferCurrent()
        Act.openUrl(url)
        return "Открыл переводчик: «$phrase» → ${l.second}. (С ключом ИИ переведу сразу в чате.)"
    }
}
