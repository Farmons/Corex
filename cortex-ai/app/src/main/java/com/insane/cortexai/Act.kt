package com.insane.cortexai

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.NotificationManager
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.Display
import android.view.KeyEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Все действия на телефоне. Каждая функция возвращает человекочитаемый результат. */
object Act {
    const val CONFIRM = "@@CONFIRM@@"
    const val NEED_A11Y = "Включите службу «CORTEX» в Настройки → Спец. возможности — без неё я не управляю экраном."

    val ctx: Context get() = App.inst
    @Volatile var lastApp: String = ""

    fun launch(i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        true
    } catch (e: Exception) { false }

    fun granted(p: String): Boolean = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun am(): AudioManager = ctx.getSystemService(AudioManager::class.java)

    // ───────────── приложения ─────────────
    class AppInfo(val label: String, val pkg: String, val user: Boolean)

    private var appCache: List<AppInfo>? = null
    private var appCacheT = 0L

    fun apps(): List<AppInfo> {
        val c = appCache
        if (c != null && System.currentTimeMillis() - appCacheT < 60000) return c
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val l = pm.queryIntentActivities(q, 0).map {
            AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName,
                (it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0)
        }.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
        appCache = l
        appCacheT = System.currentTimeMillis()
        return l
    }

    private val ALIASES: List<Pair<List<String>, List<String>>> = listOf(
        listOf("телега", "телеграм", "телеграмм", "telegram", "тг") to listOf("telegram", "телеграм"),
        listOf("ватсап", "вотсап", "вацап", "ватцап", "whatsapp", "ватсапп", "вотсапп", "вацапп") to listOf("whatsapp", "ватсап"),
        listOf("ютуб", "ютюб", "youtube") to listOf("youtube", "ютуб"),
        listOf("тикток", "тик ток", "tiktok") to listOf("tiktok", "тик"),
        listOf("вк", "вконтакте", "vk") to listOf("вконтакте", "vk"),
        listOf("инстаграм", "инста", "instagram") to listOf("instagram", "инстаграм"),
        listOf("дискорд", "discord") to listOf("discord", "дискорд"),
        listOf("хром", "chrome", "браузер") to listOf("chrome", "хром", "браузер", "browser"),
        listOf("яндекс") to listOf("яндекс", "yandex"),
        listOf("макс", "max") to listOf("max", "макс"),
        listOf("чат джипити", "чатджипити", "чат гпт", "чатгпт", "гпт", "джипити") to listOf("chatgpt"),
        listOf("мобла", "млбб", "мобайл", "мобайл легенд", "мобайл легендс") to listOf("mobile legends"),
        listOf("плей маркет", "плеймаркет", "гугл плей", "маркет") to listOf("play маркет", "play store", "google play"),
        listOf("гугл") to listOf("google"),
        listOf("ютуб музыка", "ютуб мьюзик") to listOf("youtube music"),
        listOf("яндекс музыка") to listOf("яндекс музыка", "yandex music"),
        listOf("камера", "камеру") to listOf("camera", "камера"),
        listOf("галерея", "галерею") to listOf("gallery", "галерея", "photos", "фото"),
        listOf("настройки") to listOf("settings", "настройки"),
        listOf("часы") to listOf("clock", "часы"),
        listOf("калькулятор") to listOf("calculator", "калькулятор"),
        listOf("карты", "карту") to listOf("maps", "карты")
    )

    private fun score(keys: List<String>, label0: String): Int {
        val lab = Tx.lc(label0).replace(" ", "")
        var best = 0
        for (k0 in keys) {
            val k = k0.replace(" ", "")
            if (k.isEmpty()) continue
            val s = when {
                lab == k -> 100
                lab.startsWith(k) -> 90
                lab.contains(k) -> 80
                k.length >= 4 && lab.length >= 3 && k.startsWith(lab) -> 75
                k.length >= 5 && lab.contains(k.dropLast(1)) -> 70
                else -> {
                    val tl = Tx.translit(k)
                    val ll = Tx.translit(lab)
                    if (tl.length >= 4 && ll.contains(tl)) 68
                    else if (tl.length >= 4 && Tx.lev(tl, ll) <= tl.length / 4) 65
                    else Tx.soundsLike(k, label0)
                }
            }
            if (s > best) best = s
        }
        return best
    }

    private fun keysFor(q: String): List<String> {
        val keys = ArrayList<String>()
        keys.add(q)
        for ((sp, lb) in ALIASES) {
            if (sp.any { s -> q == s || (s.length > 3 && q.startsWith(s.dropLast(1))) }) keys.addAll(lb)
        }
        return keys
    }

    fun findApp(q0: String): AppInfo? {
        val q = Tx.lc(q0).trim()
        if (q.isEmpty()) return null
        val keys = keysFor(q)
        var best: AppInfo? = null
        var bs = 0
        for (a in apps()) {
            val s = score(keys, a.label)
            if (s > bs || (s == bs && s > 0 && best != null && a.label.length < best.label.length)) { best = a; bs = s }
        }
        return if (bs >= 60) best else null
    }

    /** Только без ИИ: по названию/звучанию или по ранее запомненному ответу ИИ. */
    fun findAppLocal(q0: String): AppInfo? {
        findApp(q0)?.let { return it }
        val cached = Prefs.s("appMap_" + Tx.lc(q0).trim())
        return if (cached.isNotBlank()) apps().firstOrNull { it.pkg == cached } else null
    }

    /** Найти приложение; если по звучанию не нашлось — спросить ИИ и запомнить ответ (второй раз будет мгновенно). */
    fun findAppSmart(q0: String): AppInfo? {
        findApp(q0)?.let { return it }
        val q = Tx.lc(q0).trim()
        if (q.length < 2) return null
        val cached = Prefs.s("appMap_$q")
        if (cached.isNotBlank()) apps().firstOrNull { it.pkg == cached }?.let { return it }
        if (!Ai.ready()) return null
        Island.show("Ищу приложение «$q0»…", -1, true)
        return try {
            val list = apps().filter { it.user || it.label.length <= 30 }.joinToString("\n") { it.label }
            val ans = Ai.ask(
                "Пользователь назвал приложение голосом по-русски; английские названия он мог произнести русскими буквами " +
                    "(«ютуб» = YouTube, «твич» = Twitch, «мобла» = Mobile Legends). Выбери из списка установленных приложений то, " +
                    "которое он имел в виду. Ответь ТОЛЬКО точным названием из списка, без кавычек и пояснений. Если ничего не подходит — ответь NONE.",
                "Запрос: $q0\n\nСписок приложений:\n$list").trim().trim('"', '«', '»', '.', ' ')
            if (ans.isBlank() || ans.equals("NONE", true)) null
            else {
                val a = apps().firstOrNull { it.label.equals(ans, true) } ?: apps().firstOrNull { Tx.lc(it.label).contains(Tx.lc(ans)) }
                if (a != null) Prefs.put("appMap_$q", a.pkg)
                a
            }
        } catch (e: Exception) { null }
    }

    fun searchApps(q0: String): List<String> {
        val q = Tx.lc(q0).trim()
        val keys = keysFor(q)
        return apps().map { Pair(it, score(keys, it.label)) }.filter { it.second >= 50 }
            .sortedByDescending { it.second }.take(8).map { it.first.label + " (" + it.first.pkg + ")" }
    }

    @Volatile var lastPkg: String? = null

    fun openApp(q: String): String {
        val a = findAppSmart(q) ?: return "Не нашёл приложение «$q»."
        if (!Lock.ensure()) return Lock.deferCurrent()
        val i = ctx.packageManager.getLaunchIntentForPackage(a.pkg) ?: return "Не могу открыть ${a.label}."
        lastApp = a.label
        lastPkg = a.pkg
        return if (launch(i)) "Открываю ${a.label}." else "Не удалось открыть ${a.label} (Android блокирует запуск из фона — откройте CORTEX и повторите)."
    }

    fun closeApp(q: String?): String {
        val a = if (q.isNullOrBlank()) null else findApp(q)
        if (!q.isNullOrBlank() && a == null) return "Не нашёл приложение «$q»."
        val now = A11y.pkg()
        if (A11y.on()) A11y.global(AccessibilityService.GLOBAL_ACTION_HOME)
        else launch(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        val target = a?.pkg ?: now
        if (target != null && target != ctx.packageName) {
            Thread.sleep(250)
            try { ctx.getSystemService(ActivityManager::class.java).killBackgroundProcesses(target) } catch (e: Exception) { }
        }
        return "Закрыл" + (if (a != null) " ${a.label}" else " приложение") + " (свернул и завершил фон)."
    }

    fun minimizeAll(): String = press("home")

    fun listApps(): String {
        val u = apps().filter { it.user }.map { it.label }
        return "Установлено приложений: ${apps().size}. Ваши: " + u.take(40).joinToString(", ") + (if (u.size > 40) "…" else "")
    }

    fun appSettings(q: String): String {
        val a = findApp(q) ?: return "Не нашёл приложение «$q»."
        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg))
        return if (launch(i)) "Открыл настройки ${a.label}." else "Не удалось открыть настройки."
    }

    fun playStore(q: String): String {
        val ok = launch(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(q) + "&c=apps"))) ||
            launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=" + Uri.encode(q) + "&c=apps")))
        return if (ok) "Ищу «$q» в Google Play — установку подтвердите сами." else "Не удалось открыть Google Play."
    }

    // ───────────── звук ─────────────
    fun stream(kind: String): Int = when (kind) {
        "ring" -> AudioManager.STREAM_RING
        "alarm" -> AudioManager.STREAM_ALARM
        "notif" -> AudioManager.STREAM_NOTIFICATION
        "call" -> AudioManager.STREAM_VOICE_CALL
        else -> AudioManager.STREAM_MUSIC
    }

    private fun streamName(kind: String): String = when (kind) {
        "ring" -> "звонка"; "alarm" -> "будильника"; "notif" -> "уведомлений"; "call" -> "разговора"; else -> "мультимедиа"
    }

    fun volPct(kind: String): Int {
        val a = am()
        val s = stream(kind)
        val max = a.getStreamMaxVolume(s)
        return if (max == 0) 0 else a.getStreamVolume(s) * 100 / max
    }

    private fun setRaw(kind: String, v: Int): String = try {
        am().setStreamVolume(stream(kind), v, AudioManager.FLAG_SHOW_UI)
        "Громкость ${streamName(kind)}: ${volPct(kind)}%."
    } catch (e: SecurityException) {
        "Android не разрешает менять эту громкость сейчас (режим «Не беспокоить»)."
    }

    fun volSet(kind: String, pct: Int): String {
        val max = am().getStreamMaxVolume(stream(kind))
        return setRaw(kind, Math.round(max * pct.coerceIn(0, 100) / 100f))
    }

    fun volStep(kind: String, up: Boolean): String {
        val a = am()
        val s = stream(kind)
        val max = a.getStreamMaxVolume(s)
        val step = Math.max(1, Math.round(max / 10f))
        val cur = a.getStreamVolume(s)
        return setRaw(kind, (if (up) cur + step else cur - step).coerceIn(0, max))
    }

    fun mediaMute(on: Boolean): String {
        am().adjustStreamVolume(AudioManager.STREAM_MUSIC, if (on) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
        return if (on) "Звук мультимедиа выключен." else "Звук мультимедиа включён."
    }

    fun ringer(mode: String): String {
        val a = am()
        return try {
            when (mode) {
                "normal" -> { a.ringerMode = AudioManager.RINGER_MODE_NORMAL; "Звук звонка включён." }
                "vibrate" -> { a.ringerMode = AudioManager.RINGER_MODE_VIBRATE; "Режим вибрации." }
                else -> { a.ringerMode = AudioManager.RINGER_MODE_SILENT; "Беззвучный режим." }
            }
        } catch (e: SecurityException) {
            if (mode == "silent") {
                try { a.ringerMode = AudioManager.RINGER_MODE_VIBRATE; "Полный беззвучный режим требует доступа к «Не беспокоить» — включил вибрацию." }
                catch (e2: Exception) {
                    launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    "Выдайте CORTEX доступ к «Не беспокоить», чтобы управлять беззвучным режимом."
                }
            } else "Не удалось сменить режим звука."
        }
    }

    fun notifSound(): String {
        launch(Intent(Settings.ACTION_SOUND_SETTINGS))
        return "Открыл настройки звука — мелодию уведомлений выберите там."
    }

    // ───────────── экран ─────────────
    fun canWrite(): Boolean = Settings.System.canWrite(ctx)

    private fun needWrite(): String {
        launch(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
        return "Разрешите CORTEX менять системные настройки и повторите команду."
    }

    fun brightnessPct(): Int = try {
        Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255
    } catch (e: Exception) { -1 }

    fun brightnessSet(pct: Int): String {
        if (!canWrite()) return needWrite()
        val v = Math.max(1, Math.round(255 * pct.coerceIn(0, 100) / 100f))
        return try {
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
            "Яркость: ${brightnessPct()}%."
        } catch (e: Exception) { "Не удалось изменить яркость." }
    }

    fun brightnessStep(delta: Int): String {
        val cur = brightnessPct()
        return brightnessSet((if (cur < 0) 50 else cur) + delta)
    }

    fun autoBrightness(on: Boolean): String {
        if (!canWrite()) return needWrite()
        return try {
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (on) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            if (on) "Автояркость включена." else "Автояркость выключена."
        } catch (e: Exception) { "Не удалось переключить автояркость." }
    }

    fun refreshNow(): Int {
        val d = ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return 0
        return Math.round(d.refreshRate)
    }

    fun maxRefresh(): Int {
        val d = ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return 60
        return Math.round(d.supportedModes.maxOf { it.refreshRate })
    }

    fun refreshSet(hz: Int): String {
        if (!canWrite()) return needWrite()
        return try {
            Settings.System.putFloat(ctx.contentResolver, "peak_refresh_rate", hz.toFloat())
            Settings.System.putFloat(ctx.contentResolver, "min_refresh_rate", hz.toFloat())
            "Запросил частоту $hz Гц (сейчас ${refreshNow()} Гц). Если не изменилась — на этой прошивке её меняют только в настройках дисплея."
        } catch (e: Exception) {
            launch(Intent(Settings.ACTION_DISPLAY_SETTINGS))
            "Открыл настройки дисплея — частоту на этой прошивке меняет только система."
        }
    }

    fun rotation(on: Boolean): String {
        if (!canWrite()) return needWrite()
        return try {
            Settings.System.putInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0)
            if (on) "Автоповорот включён." else "Автоповорот выключен."
        } catch (e: Exception) { "Не удалось переключить автоповорот." }
    }

    fun lock(): String {
        if (!A11y.on()) return NEED_A11Y
        if (Build.VERSION.SDK_INT < 28) return "Блокировка через CORTEX требует Android 9+."
        return if (A11y.global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) "Блокирую телефон." else "Не удалось заблокировать экран."
    }

    // ───────────── фонарик ─────────────
    private var torchOn = false

    fun torch(on: Boolean?): String {
        return try {
            val cm = ctx.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull {
                val c = cm.getCameraCharacteristics(it)
                c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: return "На этом телефоне нет вспышки."
            val v = on ?: !torchOn
            cm.setTorchMode(id, v)
            torchOn = v
            if (v) "Фонарик включён." else "Фонарик выключен."
        } catch (e: Exception) { "Не удалось управлять фонариком: ${e.message}" }
    }

    // ───────────── переключатели ─────────────
    private fun toggleName(kind: String): String = when (kind) {
        "wifi" -> "Wi‑Fi"; "bt" -> "Bluetooth"; "nfc" -> "NFC"; "vpn" -> "VPN"; "data" -> "мобильные данные"
        "airplane" -> "режим полёта"; "saver" -> "энергосбережение"; "location" -> "геолокация"; "hotspot" -> "точка доступа"
        else -> kind
    }

    fun toggle(kind: String, on: Boolean?): String {
        if (kind == "dnd") {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (!nm.isNotificationPolicyAccessGranted) {
                launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                return "Выдайте CORTEX доступ к «Не беспокоить» и повторите команду."
            }
            val enable = on ?: (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL)
            nm.setInterruptionFilter(if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
            return if (enable) "«Не беспокоить» включён." else "«Не беспокоить» выключен."
        }
        val i: Intent = when (kind) {
            "wifi" -> if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
            "bt" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "nfc" -> Intent(Settings.ACTION_NFC_SETTINGS)
            "vpn" -> Intent(Settings.ACTION_VPN_SETTINGS)
            "data" -> Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
            "airplane" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "saver" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "hotspot" -> Intent("android.settings.TETHER_SETTINGS")
            else -> return "Не знаю такой переключатель."
        }
        if (!launch(i)) launch(Intent(Settings.ACTION_SETTINGS))
        val name = toggleName(kind)
        if (on == null || kind == "vpn") return "Открыл настройки: $name."
        if (!A11y.on()) return "Открыл настройки: $name. Переключите вручную (или включите службу CORTEX — тогда переключу сам)."
        A11y.waitCheckable(2500)
        val label = when (kind) { "data" -> "Мобильн"; "wifi" -> null; else -> null }
        val r = A11y.setSwitch(label, on)
        if (r == "ok" || r == "same") {
            Thread.sleep(200)
            A11y.global(AccessibilityService.GLOBAL_ACTION_BACK)
            return (if (on) "Включил: " else "Выключил: ") + name + "."
        }
        return "Открыл настройки: $name, но переключатель не нашёл — нажмите вручную."
    }

    // ───────────── информация ─────────────
    fun battery(): String {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return "Не удалось прочитать батарею."
        val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val chg = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        val ps = ctx.getSystemService(PowerManager::class.java).isPowerSaveMode
        return "Заряд ${lvl * 100 / sc}%" + (if (chg) ", идёт зарядка" else ", не заряжается") +
            (if (ps) ", включено энергосбережение." else ".")
    }

    private fun gb(b: Long): String = String.format(Locale.US, "%.1f", b / 1e9)

    fun storage(): String {
        val s = StatFs(Environment.getDataDirectory().path)
        return "Свободно ${gb(s.availableBytes)} ГБ из ${gb(s.totalBytes)} ГБ."
    }

    fun ram(): String {
        val mi = ActivityManager.MemoryInfo()
        ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        return "ОЗУ: свободно ${gb(mi.availMem)} ГБ из ${gb(mi.totalMem)} ГБ."
    }

    fun network(): String {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val n = cm.activeNetwork ?: return "Интернета нет."
        val c = cm.getNetworkCapabilities(n) ?: return "Интернета нет."
        val type = when {
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi‑Fi"
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "мобильная сеть"
            c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "сеть"
        }
        var ssid = ""
        if (type == "Wi‑Fi") {
            try {
                @Suppress("DEPRECATION")
                val s = ctx.applicationContext.getSystemService(WifiManager::class.java).connectionInfo?.ssid
                if (!s.isNullOrBlank() && !s.contains("unknown")) ssid = " «" + s.trim('"') + "»"
            } catch (e: Exception) { }
        }
        @Suppress("DEPRECATION")
        val vpn = cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        val ok = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return "Подключение: $type$ssid, интернет " + (if (ok) "есть" else "не подтверждён") + ". VPN " + (if (vpn) "активен." else "не активен.")
    }

    fun system(): String =
        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}, прошивка ${Build.DISPLAY}."

    fun timeNow(): String {
        val d = Date()
        return "Сейчас " + SimpleDateFormat("HH:mm", Tx.RU).format(d) + ", " + SimpleDateFormat("EEEE, d MMMM yyyy", Tx.RU).format(d) + "."
    }

    fun deviceInfo(what: String): String = when (what) {
        "battery" -> battery()
        "storage" -> storage()
        "memory" -> ram()
        "network" -> network()
        "system" -> system()
        "time" -> timeNow()
        else -> listOf(battery(), storage(), ram(), network(), system(), timeNow()).joinToString("\n")
    }

    fun location(): String {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION) && !granted(Manifest.permission.ACCESS_COARSE_LOCATION))
            return "Нужен доступ к геолокации (Настройки → Разрешения)."
        val lm = ctx.getSystemService(LocationManager::class.java)
        var best: Location? = null
        for (p in lm.getProviders(true)) {
            val l = try { lm.getLastKnownLocation(p) } catch (e: SecurityException) { null } ?: continue
            if (best == null || l.time > best.time) best = l
        }
        val b = best ?: return "Не удалось определить местоположение (включите геолокацию и откройте карты на пару секунд)."
        var addr = ""
        try {
            @Suppress("DEPRECATION")
            val r = Geocoder(ctx, Tx.RU).getFromLocation(b.latitude, b.longitude, 1)
            if (!r.isNullOrEmpty()) addr = r[0].getAddressLine(0) ?: ""
        } catch (e: Exception) { }
        return "Вы здесь: " + (if (addr.isNotEmpty()) "$addr " else "") + String.format(Locale.US, "(%.5f, %.5f)", b.latitude, b.longitude)
    }

    // ───────────── буфер обмена ─────────────
    fun clipGet(): String? {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        val c = cm.primaryClip ?: return null
        return if (c.itemCount > 0) c.getItemAt(0).coerceToText(ctx)?.toString() else null
    }

    fun clipSet(s: String) {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("CORTEX", s))
    }

    // ───────────── контакты и связь ─────────────
    fun contacts(q: String): List<Pair<String, String>> {
        if (!granted(Manifest.permission.READ_CONTACTS)) return emptyList()
        val l = Tx.lc(q).trim()
        if (l.isEmpty()) return emptyList()
        val stems = ArrayList<String>()
        stems.add(l)
        if (l.length >= 4) stems.add(l.dropLast(1))
        if (l.length >= 5) stems.add(l.dropLast(2))
        val out = ArrayList<Pair<String, String>>()
        val cur = ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        ) ?: return out
        cur.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                val num = c.getString(1) ?: continue
                val nl = Tx.lc(name)
                if (stems.any { nl.contains(it) }) out.add(Pair(name, num))
            }
        }
        return out.distinctBy { it.first + it.second.filter { ch -> ch.isDigit() } }
    }

    /** Лучший контакт по имени в любом падеже: «маме» → «Мама». */
    fun bestContact(q: String): Pair<String, String>? {
        val f = contacts(q)
        if (f.isEmpty()) return null
        val l = Tx.lc(q).trim()
        val stem = if (l.length >= 4) l.dropLast(1) else l
        return f.firstOrNull { Tx.lc(it.first) == l }
            ?: f.filter { Tx.lc(it.first).startsWith(stem) }.minByOrNull { it.first.length }
            ?: f.minByOrNull { it.first.length }
    }

    /** Мессенджер для быстрых сообщений: выбранный в настройках/последний, иначе первый установленный. */
    fun defaultMessenger(): String {
        val saved = Prefs.msgApp
        if (saved.isNotBlank() && saved != "sms") return saved
        if (saved == "sms") return "sms"
        val all = apps()
        for ((key, id) in listOf("telegram" to "telegram", "whatsapp" to "whatsapp", "oneme" to "max", "vkontakte" to "vk", "viber" to "viber"))
            if (all.any { it.pkg.lowercase().contains(key) }) return id
        return "sms"
    }

    fun numberOf(target: String): String? {
        if (target.count { it.isLetter() } == 0 && target.count { it.isDigit() } >= 3) return target.filter { it.isDigit() || it == '+' }
        return contacts(target).firstOrNull()?.second
    }

    fun dial(target: String): String {
        if (target.count { it.isLetter() } == 0 && target.count { it.isDigit() } >= 3) {
            val n = target.filter { it.isDigit() || it == '+' }
            return if (launch(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$n")))) "Набираю $n — нажмите «Вызов»." else "Не удалось открыть набор номера."
        }
        if (!granted(Manifest.permission.READ_CONTACTS)) return "Нужен доступ к контактам (Настройки → Разрешения)."
        val found = contacts(target)
        if (found.isEmpty()) return "Контакт «$target» не найден."
        val names = found.map { it.first }.distinct()
        if (names.size > 1) return "Нашёл несколько контактов: " + names.take(5).joinToString(", ") + ". Уточните, кому звонить."
        val f = found[0]
        return if (launch(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + f.second.filter { it.isDigit() || it == '+' }))))
            "Набираю ${f.first} (${f.second}) — нажмите «Вызов»." else "Не удалось открыть набор номера."
    }

    fun openDialer(): String = if (launch(Intent(Intent.ACTION_DIAL))) "Открыл набор номера." else "Не удалось открыть набор номера."

    fun contactInfo(q: String): String {
        if (!granted(Manifest.permission.READ_CONTACTS)) return "Нужен доступ к контактам (Настройки → Разрешения)."
        val f = contacts(q)
        if (f.isEmpty()) return "Контакт «$q» не найден."
        return f.take(5).joinToString("\n") { it.first + ": " + it.second }
    }

    /** SMS сразу, без открытия приложений — работает даже при заблокированном экране. */
    fun smsSend(number: String, text: String, name: String = number): String {
        if (!granted(Manifest.permission.SEND_SMS)) {
            if (!Lock.ensure()) return Lock.deferCurrent()
            return smsDraft(number, text)
        }
        if (!graceWait(name, text)) return "Отменил: SMS для $name не отправлено."
        return try {
            @Suppress("DEPRECATION")
            val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(android.telephony.SmsManager::class.java) else android.telephony.SmsManager.getDefault()
            val parts = sm.divideMessage(text)
            if (parts.size > 1) sm.sendMultipartTextMessage(number, null, parts, null, null) else sm.sendTextMessage(number, null, text, null, null)
            sentText(name, text, " SMS")
        } catch (e: Exception) { "Не удалось отправить SMS: ${e.message}" }
    }

    fun smsDraft(number: String, text: String): String {
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + number.filter { it.isDigit() || it == '+' })).putExtra("sms_body", text)
        return if (launch(i)) "Открыл черновик SMS — нажмите «Отправить»." else "Не нашёл приложение SMS."
    }

    fun answerCall(): String {
        if (!granted(Manifest.permission.ANSWER_PHONE_CALLS)) return "Нужно разрешение «Ответы на звонки» (Настройки → Разрешения)."
        return try {
            ctx.getSystemService(TelecomManager::class.java).acceptRingingCall()
            "Отвечаю на звонок."
        } catch (e: Exception) { "Не удалось ответить: ${e.message}" }
    }

    fun rejectCall(): String {
        if (!granted(Manifest.permission.ANSWER_PHONE_CALLS)) return "Нужно разрешение «Ответы на звонки» (Настройки → Разрешения)."
        if (Build.VERSION.SDK_INT < 28) return "Сброс звонка требует Android 9+."
        return try {
            if (ctx.getSystemService(TelecomManager::class.java).endCall()) "Сбросил звонок." else "Нет активного звонка."
        } catch (e: Exception) { "Не удалось сбросить: ${e.message}" }
    }

    // ───────────── сообщения в мессенджерах ─────────────
    /** Пауза перед отправкой: можно сказать «стоп» или нажать ✕ на островке. true — отправлять. */
    fun graceWait(who: String, text: String): Boolean {
        val sec = Prefs.sendDelay
        if (sec <= 0) return true
        try {
            val v = ctx.getSystemService(android.os.Vibrator::class.java)
            v?.vibrate(android.os.VibrationEffect.createOneShot(60, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) { }
        for (s in sec downTo 1) {
            Island.show("Отправлю $who через $s… «$text» — скажите «стоп»", (sec - s) * 100 / sec, true, 1500)
            for (k in 0 until 10) {
                if (Assistant.cancelFlag) return false
                Thread.sleep(100)
            }
        }
        return !Assistant.cancelFlag
    }

    fun sentText(who: String, text: String, via: String = ""): String =
        if (via.isNotEmpty()) "Отправил$via: «$text» ($who)." else "Отправил сообщение: «$text» ($who)."

    private val MSG_PKGS = listOf("telegram", "whatsapp", "oneme", "vkontakte", "viber", "messenger")

    /** Сейчас на экране открыт чат в мессенджере. */
    fun inMessengerChat(): Boolean {
        if (!A11y.on()) return false
        val p = A11y.pkg()?.lowercase() ?: return false
        return MSG_PKGS.any { p.contains(it) } && A11y.hasInput()
    }

    /** Написать в уже открытый чат и отправить. */
    fun sendHere(text: String): String {
        if (A11y.type(text, null, true) != "ok") return "Не нашёл поле ввода в открытом чате."
        if (!graceWait("в этот чат", text)) return "Отменил отправку — текст остался в поле ввода."
        A11y.waitAny(SEND, 1500)
        val sent = SEND.any { A11y.clickItem(it) } || A11y.clickLabel("send")
        return if (sent) sentText("в открытый чат", text) else "Вписал текст — кнопку «Отправить» не нашёл, нажмите сами."
    }

    private val SEND = listOf("Отправить", "Send", "Отправка", "Поделиться", "Готово")

    private fun messengerApp(app0: String): AppInfo? {
        // Если основным клиентом Telegram выбран AyuGram — «тг/телеграм» открывает его
        val app = if (app0 == "telegram" && Prefs.msgApp == "ayugram" && apps().any { it.pkg.contains("ayugram") }) "ayugram" else app0
        val pkgKey = when (app) { "whatsapp" -> "whatsapp"; "telegram" -> "telegram"; "viber" -> "viber"; "vk" -> "vkontakte"; "max" -> "oneme"; "ayugram" -> "ayugram"; else -> app }
        return apps().firstOrNull { it.pkg.lowercase().contains(pkgKey) }
            ?: if (app == "max") apps().firstOrNull { Tx.lc(it.label) == "max" || Tx.lc(it.label) == "макс" } else null
    }

    /** Открыть чат с человеком в мессенджере (без отправки). */
    fun openChat(app: String, contact0: String): String {
        val a = messengerApp(app) ?: return "Не нашёл приложение для «$app»."
        val c = bestContact(contact0)?.first ?: contact0.replaceFirstChar { it.uppercaseChar() }
        if (!Lock.ensure()) return Lock.deferCurrent()
        val i = ctx.packageManager.getLaunchIntentForPackage(a.pkg) ?: return "Не могу открыть ${a.label}."
        // Всегда начинаем с главного списка чатов, а не с того экрана, где мессенджер был закрыт (канал, настройки, чужой чат)
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (!launch(i)) return "Не удалось открыть ${a.label}."
        lastApp = a.label
        if (!A11y.on()) return "Открыл ${a.label} — найдите чат «$c» сами (или включите службу CORTEX в спецвозможностях, тогда открою сам)."
        A11y.waitPkg(a.pkg, 5000)
        Thread.sleep(700)
        // Если всё же открылся не главный экран — выходим назад до списка чатов
        for (k in 0 until 4) {
            if (!A11y.hasInput() && !A11y.hasBack()) break
            A11y.global(AccessibilityService.GLOBAL_ACTION_BACK)
            Thread.sleep(450)
        }
        // 1) Чат виден в списке
        if (A11y.waitItem(c, 1200)) { Thread.sleep(500); return "Открыл чат «$c» в ${a.label}." }
        // 2) Ищем через поиск мессенджера
        val searched = listOf("Поиск", "Search", "Искать").any { A11y.clickItem(it) } || A11y.clickLabel("search")
        if (searched) {
            Thread.sleep(600)
            typeText(c, null, true)
            Thread.sleep(400)
            if (A11y.waitItem(c, 4500)) { Thread.sleep(500); return "Открыл чат «$c» в ${a.label}." }
            A11y.global(AccessibilityService.GLOBAL_ACTION_BACK)
        }
        return "Не нашёл чат «$c» в ${a.label} — ни в списке, ни в поиске. Проверьте, как он называется в ${a.label}."
    }

    fun messenger(app: String, contact0: String, text: String): String {
        val contact = bestContact(contact0)?.first ?: contact0
        if (app == "sms") {
            val n = bestContact(contact0)?.second ?: return "Контакт «$contact0» не найден."
            return smsSend(n, text, contact)
        }
        if (!Lock.ensure()) return Lock.deferCurrent()
        val a = messengerApp(app)
        if (a == null && app != "whatsapp") return "Не нашёл приложение для «$app»."
        var started = false
        if (app == "whatsapp") {
            val n = numberOf(contact)?.filter { it.isDigit() }
            if (n != null) {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$n?text=" + Uri.encode(text)))
                if (a != null) i.setPackage(a.pkg)
                started = launch(i)
            }
        }
        if (!started) {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            if (a != null) i.setPackage(a.pkg)
            started = launch(i)
            if (started && A11y.on()) {
                val who = if (A11y.waitFor(contact, 5000)) contact else if (contact != contact0 && A11y.waitFor(contact0, 800)) contact0 else null
                if (who != null) { A11y.clickItem(who); A11y.waitAny(SEND, 2500) }
            }
        }
        if (!started) return "Не удалось открыть чат."
        if (!A11y.on()) return "Открыл переписку с текстом — нажмите «Отправить» сами."
        A11y.waitAny(SEND, 3500)
        if (!graceWait(contact, text)) return "Отменил отправку для $contact — текст остался в поле ввода."
        val sent = SEND.any { A11y.clickItem(it) } || A11y.clickLabel("send")
        return if (sent) sentText(contact, text) else "Открыл переписку с текстом — кнопку «Отправить» не нашёл, нажмите сами."
    }

    // ───────────── медиа ─────────────
    fun mediaKey(code: Int) {
        val a = am()
        a.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        a.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    fun musicActive(): Boolean = am().isMusicActive

    fun playSearch(q: String): String {
        val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
        i.putExtra(SearchManager.QUERY, q)
        i.putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        return if (launch(i)) "Ищу и включаю: $q." else "Нет плеера, который умеет искать по голосу."
    }

    // ───────────── камера, веб, карты ─────────────
    fun camera(video: Boolean, selfie: Boolean): String {
        val i = Intent(if (video) MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        if (selfie) {
            i.putExtra("android.intent.extras.CAMERA_FACING", 1)
            i.putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
        }
        return if (launch(i)) (if (video) "Открыл видеокамеру — нажмите запись." else "Открыл камеру — нажмите затвор.") else "Не нашёл приложение камеры."
    }

    fun openUrl(u0: String): String {
        var u = u0.trim()
        if (!u.startsWith("http")) u = "https://$u"
        return if (launch(Intent(Intent.ACTION_VIEW, Uri.parse(u)))) "Открываю $u" else "Не удалось открыть ссылку."
    }

    fun webSearch(q: String): String {
        val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)
        return if (launch(i)) "Ищу: $q" else openUrl("https://www.google.com/search?q=" + Uri.encode(q))
    }

    fun route(q: String): String {
        if (launch(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(q))))) return "Строю маршрут до $q."
        return if (launch(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q))))) "Открыл карту: $q." else "Нет приложения карт."
    }

    fun mapSearch(q: String): String =
        if (launch(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q))))) "Ищу на карте: $q." else "Нет приложения карт."

    fun openSettings(): String = if (launch(Intent(Settings.ACTION_SETTINGS))) "Открыл настройки." else "Не удалось открыть настройки."

    // ───────────── время ─────────────
    fun setAlarm(h: Int, m: Int, msg: String, days: List<Int>?): String {
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, msg).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (days != null) i.putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(days))
        val rep = if (days == null) "" else if (days.size == 7) " (каждый день)" else " (по будням)"
        return if (launch(i)) String.format(Locale.US, "Будильник на %02d:%02d — «%s»%s.", h, m, msg, rep) else "Не нашёл приложение «Часы»."
    }

    fun setTimer(seconds: Int, msg: String): String {
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceIn(1, 86400))
            .putExtra(AlarmClock.EXTRA_MESSAGE, msg).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val mins = seconds / 60
        val human = if (seconds < 60) "$seconds с" else if (seconds % 60 == 0) "$mins мин" else "$mins мин ${seconds % 60} с"
        return if (launch(i)) "Таймер на $human запущен." else "Не нашёл приложение «Часы»."
    }

    fun stopwatch(): String {
        val a = apps().firstOrNull { Tx.lc(it.label).let { l -> l.contains("секундомер") || l.contains("часы") || l.contains("clock") } }
        if (a != null) {
            val i = ctx.packageManager.getLaunchIntentForPackage(a.pkg)
            if (i != null && launch(i)) return "Открыл «${a.label}» — запустите секундомер."
        }
        return if (launch(Intent(AlarmClock.ACTION_SHOW_ALARMS))) "Открыл часы." else "Не нашёл приложение «Часы»."
    }

    fun addEvent(title: String, startMs: Long?): String {
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, title)
        if (startMs != null) {
            i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            i.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMs + 3600000L)
        }
        return if (launch(i)) "Открыл календарь: «$title» — сохраните событие там." else "Не нашёл приложение календаря."
    }

    // ───────────── файлы ─────────────
    class MediaItem(val name: String, val uri: Uri, val mime: String)

    fun findMedia(kind: String, q: String, limit: Int): List<MediaItem> {
        val ok = granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VIDEO) ||
            granted(Manifest.permission.READ_MEDIA_AUDIO) || granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (!ok) return emptyList()
        val uri = when (kind) {
            "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            "images" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Files.getContentUri("external")
        }
        val proj = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE)
        val out = ArrayList<MediaItem>()
        val ql = Tx.lc(q).trim()
        try {
            ctx.contentResolver.query(uri, proj, null, null, MediaStore.MediaColumns.DATE_ADDED + " DESC")?.use { c ->
                var rows = 0
                while (c.moveToNext() && out.size < limit && rows < 4000) {
                    rows++
                    val name = c.getString(1) ?: continue
                    if (ql.isNotEmpty() && !Tx.lc(name).contains(ql)) continue
                    out.add(MediaItem(name, ContentUris.withAppendedId(uri, c.getLong(0)), c.getString(2) ?: "*/*"))
                }
            }
        } catch (e: Exception) { }
        return out
    }

    fun openMedia(m: MediaItem): Boolean =
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(m.uri, m.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))

    fun shareMedia(m: MediaItem): Boolean {
        val i = Intent(Intent.ACTION_SEND).setType(m.mime).putExtra(Intent.EXTRA_STREAM, m.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return launch(Intent.createChooser(i, "Поделиться"))
    }

    // ───────────── управление экраном (через службу спец. возможностей) ─────────────
    fun tap(label: String): String = if (!A11y.on()) NEED_A11Y else if (A11y.clickLabel(label)) "Нажал «$label»." else "Не нашёл на экране «$label»."

    fun longTap(label: String): String = if (!A11y.on()) NEED_A11Y else if (A11y.longClickLabel(label)) "Удерживаю «$label»." else "Не нашёл на экране «$label»."

    fun scroll(dir: String): String {
        if (!A11y.on()) return NEED_A11Y
        A11y.scroll(dir)
        return "Прокрутил ($dir)."
    }

    fun swipe(dir: String): String {
        if (!A11y.on()) return NEED_A11Y
        A11y.swipe(dir)
        return "Свайп ($dir)."
    }

    fun press(key: String): String {
        if (!A11y.on()) {
            if (key == "home") { launch(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); return "Иду на рабочий стол." }
            return NEED_A11Y
        }
        val a: Int = when (key) {
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            "screenshot" -> if (Build.VERSION.SDK_INT >= 28) AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT else return "Скриншот требует Android 9+."
            else -> return "Неизвестная кнопка: $key"
        }
        return if (A11y.global(a)) "Готово." else "Не удалось выполнить."
    }

    fun typeText(text: String, field: String?, replace: Boolean): String {
        if (!A11y.on()) return NEED_A11Y
        return when (A11y.type(text, field, replace)) {
            "ok" -> "Ввёл текст."
            "confirm" -> CONFIRM
            else -> "Не нашёл поле ввода."
        }
    }

    fun setSwitch(label: String?, on: Boolean): String {
        if (!A11y.on()) return NEED_A11Y
        return when (A11y.setSwitch(label, on)) {
            "ok" -> if (on) "Включил." else "Выключил."
            "same" -> if (on) "Уже включено." else "Уже выключено."
            else -> "Переключатель не найден на экране."
        }
    }

    fun readScreen(): String {
        if (!A11y.on()) return NEED_A11Y
        val s = A11y.screen()
        return if (s.isBlank()) "Экран пуст или защищён от чтения." else s
    }

    fun diagnose(): String = listOf(battery(), storage(), ram(), network(), system()).joinToString("\n")
}
