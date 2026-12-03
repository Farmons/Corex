package com.insane.cortexai

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class CortexA11yService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        inst = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { }
    override fun onInterrupt() { }

    override fun onUnbind(intent: Intent?): Boolean {
        if (inst === this) inst = null
        return super.onUnbind(intent)
    }

    companion object {
        @Volatile var inst: CortexA11yService? = null
    }
}

/** Управление экраном через службу спец. возможностей. */
object A11y {
    private fun svc(): CortexA11yService? = CortexA11yService.inst
    fun on(): Boolean = svc() != null
    fun root(): AccessibilityNodeInfo? = try { svc()?.rootInActiveWindow } catch (e: Exception) { null }
    fun pkg(): String? = root()?.packageName?.toString()
    fun global(a: Int): Boolean = try { svc()?.performGlobalAction(a) ?: false } catch (e: Exception) { false }

    private fun each(n: AccessibilityNodeInfo?, depth: Int = 0, f: (AccessibilityNodeInfo) -> Unit) {
        if (n == null || depth > 60) return
        f(n)
        for (i in 0 until n.childCount) each(n.getChild(i), depth + 1, f)
    }

    fun screen(max: Int = 3500): String {
        val r = root() ?: return ""
        val sb = StringBuilder()
        each(r) { n ->
            if (sb.length < max && n.isVisibleToUser) {
                val t = n.text?.toString()?.trim().orEmpty()
                val d = n.contentDescription?.toString()?.trim().orEmpty()
                val s = if (t.isNotEmpty()) t else d
                if (s.isNotEmpty()) {
                    if (n.isClickable || n.isCheckable) sb.append('[').append(s).append(']') else sb.append(s)
                    sb.append('\n')
                }
            }
        }
        return sb.toString()
    }

    fun find(label: String): AccessibilityNodeInfo? {
        val r = root() ?: return null
        val l = Tx.lc(label).trim()
        if (l.isEmpty()) return null
        var best: AccessibilityNodeInfo? = null
        var bs = 0
        each(r) { n ->
            if (n.isVisibleToUser) {
                val cands = listOf(n.text?.toString(), n.contentDescription?.toString(), n.hintText?.toString(),
                    n.viewIdResourceName?.substringAfterLast('/'))
                for (x in cands) {
                    if (x.isNullOrBlank()) continue
                    val cl = Tx.lc(x)
                    val s = if (cl == l) 3 else if (cl.startsWith(l)) 2 else if (cl.contains(l)) 1 else 0
                    if (s > bs) { best = n; bs = s }
                }
            }
        }
        return best
    }

    fun normDir(d0: String): String {
        val d = Tx.lc(d0).trim()
        return when {
            d.startsWith("вверх") || d == "up" -> "up"
            d.startsWith("вниз") || d == "down" -> "down"
            d.startsWith("влево") || d == "left" -> "left"
            d.startsWith("вправо") || d == "right" -> "right"
            else -> d
        }
    }

    fun clickNode(n0: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = n0
        var d = 0
        while (n != null && d < 8) {
            if (n.isClickable && n.isEnabled && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = n.parent
            d++
        }
        val rc = Rect()
        n0.getBoundsInScreen(rc)
        return tapPoint(rc.exactCenterX(), rc.exactCenterY())
    }

    /** На экране есть поле ввода (например, открыт чат). */
    fun hasInput(): Boolean = firstEditable(root()) != null

    /** Нажать элемент с текстом, пропуская поля ввода (чтобы не попасть в строку поиска). */
    fun clickItem(label: String): Boolean {
        val r = root() ?: return false
        val l = Tx.lc(label).trim()
        if (l.isEmpty()) return false
        var best: AccessibilityNodeInfo? = null
        var bs = 0
        var bl = Int.MAX_VALUE
        each(r) { n ->
            if (n.isVisibleToUser && !n.isEditable) {
                for (x in listOf(n.text?.toString(), n.contentDescription?.toString())) {
                    if (x.isNullOrBlank()) continue
                    val cl = Tx.lc(x).trim()
                    // «Картинки» точно > «Картинки, 3 новых…» > «…в чате картинки…»; при равенстве — более короткая подпись (это заголовок, а не текст сообщения)
                    val s = if (cl == l) 4 else if (cl.startsWith(l) && (cl.length == l.length || !cl[l.length].isLetterOrDigit())) 3
                        else if (cl.startsWith(l)) 2 else if (rx("(?:^|[^а-яa-z0-9])" + Regex.escape(l)).containsMatchIn(cl)) 1 else 0
                    if (s > bs || (s == bs && s > 0 && cl.length < bl)) { best = n; bs = s; bl = cl.length }
                }
            }
        }
        val b = best ?: return false
        return clickNode(b)
    }

    /** Есть ли на экране кнопка «назад» (значит, мы не на главном экране приложения). */
    fun hasBack(): Boolean = listOf("Назад", "Navigate up", "Back", "Вернуться").any { lb ->
        val n = find(lb) ?: return@any false
        val d = Tx.lc((n.contentDescription ?: n.text ?: "").toString())
        d == Tx.lc(lb)
    }

    fun waitItem(label: String, ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (Assistant.cancelFlag) return false
            if (clickItem(label)) return true
            Thread.sleep(120)
        }
        return false
    }

    fun clickLabel(label: String): Boolean {
        val n = find(label) ?: return false
        return clickNode(n)
    }

    fun longClickLabel(label: String): Boolean {
        val n0 = find(label) ?: return false
        var n: AccessibilityNodeInfo? = n0
        var d = 0
        while (n != null && d < 8) {
            if (n.isLongClickable && n.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true
            n = n.parent
            d++
        }
        val rc = Rect()
        n0.getBoundsInScreen(rc)
        return tapPoint(rc.exactCenterX(), rc.exactCenterY(), 900)
    }

    fun tapPoint(x: Float, y: Float, dur: Long = 60): Boolean {
        val s = svc() ?: return false
        val p = Path()
        p.moveTo(x, y)
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, dur)).build()
        val ok = s.dispatchGesture(g, null, null)
        Thread.sleep(dur + 40)
        return ok
    }

    fun swipePx(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long = 350): Boolean {
        val s = svc() ?: return false
        val p = Path()
        p.moveTo(x1, y1)
        p.lineTo(x2, y2)
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, dur)).build()
        val ok = s.dispatchGesture(g, null, null)
        Thread.sleep(dur + 60)
        return ok
    }

    /** Палец движется в направлении dir. */
    fun swipe(dir: String): Boolean {
        val dm = App.inst.resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        return when (normDir(dir)) {
            "up" -> swipePx(w / 2, h * 0.7f, w / 2, h * 0.3f)
            "down" -> swipePx(w / 2, h * 0.3f, w / 2, h * 0.7f)
            "left" -> swipePx(w * 0.8f, h / 2, w * 0.2f, h / 2)
            "right" -> swipePx(w * 0.2f, h / 2, w * 0.8f, h / 2)
            else -> false
        }
    }

    /** Содержимое прокручивается в направлении dir (палец — в обратную сторону). */
    fun scroll(dir: String): Boolean = when (normDir(dir)) {
        "up" -> swipe("down")
        "down" -> swipe("up")
        "left" -> swipe("right")
        "right" -> swipe("left")
        else -> false
    }

    private fun firstEditable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isEditable && n.isVisibleToUser) return n
        for (i in 0 until n.childCount) {
            val r = firstEditable(n.getChild(i))
            if (r != null) return r
        }
        return null
    }

    /** "ok" | "confirm" (поле не пустое) | "nofield" */
    fun type(text: String, field: String?, replace: Boolean): String {
        val r = root() ?: return "nofield"
        var target: AccessibilityNodeInfo? = null
        if (!field.isNullOrBlank()) {
            val n = find(field)
            if (n != null) target = if (n.isEditable) n else (firstEditable(n) ?: firstEditable(n.parent))
        }
        if (target == null) {
            val f = r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (f != null && f.isEditable) target = f
        }
        if (target == null) target = firstEditable(r)
        val t = target ?: return "nofield"
        val cur = if (t.isShowingHintText) "" else t.text?.toString().orEmpty()
        if (cur.isNotEmpty() && !replace) return "confirm"
        t.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return if (t.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) "ok" else "nofield"
    }

    private fun firstCheckable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isCheckable) return n
        for (i in 0 until n.childCount) {
            val r = firstCheckable(n.getChild(i))
            if (r != null) return r
        }
        return null
    }

    /** "ok" | "same" | "none" */
    fun setSwitch(label: String?, on: Boolean): String {
        var sw: AccessibilityNodeInfo? = null
        if (!label.isNullOrBlank()) {
            var cur: AccessibilityNodeInfo? = find(label)
            var d = 0
            while (cur != null && d < 4 && sw == null) {
                sw = firstCheckable(cur)
                cur = cur.parent
                d++
            }
        }
        if (sw == null) sw = firstCheckable(root())
        val s = sw ?: return "none"
        if (s.isChecked == on) return "same"
        return if (clickNode(s)) "ok" else "none"
    }

    fun waitFor(label: String, ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (find(label) != null) return true
            if (Assistant.cancelFlag) return false
            Thread.sleep(80)
        }
        return false
    }

    /** Ждём, пока появится любая из подписей. */
    fun waitAny(labels: List<String>, ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (labels.any { find(it) != null }) return true
            if (Assistant.cancelFlag) return false
            Thread.sleep(80)
        }
        return false
    }

    /** Ждём, пока на переднем плане окажется нужное приложение. */
    fun waitPkg(pkg: String, ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (pkg() == pkg) return true
            if (Assistant.cancelFlag) return false
            Thread.sleep(60)
        }
        return false
    }

    /** Ждём на экране переключатель (экран настроек открылся). */
    fun waitCheckable(ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (firstCheckable(root()) != null) return true
            if (Assistant.cancelFlag) return false
            Thread.sleep(80)
        }
        return false
    }

    /** Ждём, пока экран перестанет меняться (вместо фиксированной паузы). */
    fun waitStable(maxMs: Long): String {
        val end = System.currentTimeMillis() + maxMs
        Thread.sleep(120)
        var prev = screen(1200)
        while (System.currentTimeMillis() < end) {
            Thread.sleep(100)
            val cur = screen(1200)
            if (cur == prev && cur.isNotBlank()) return cur
            prev = cur
        }
        return prev
    }
}
