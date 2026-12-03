package com.insane.cortexai

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** Фон в стиле Nothing: ровная сетка еле заметных точек. */
class Wallpaper(private val base: Int) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x17FFFFFF; style = Paint.Style.FILL }
    private val d = App.inst.resources.displayMetrics.density

    override fun draw(c: Canvas) {
        val b = bounds
        c.drawColor(base)
        val step = 18 * d
        val r = 0.9f * d
        var y = b.top + step / 2
        while (y < b.bottom) {
            var x = b.left + step / 2
            while (x < b.right) { c.drawCircle(x, y, r, p); x += step }
            y += step
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/** Текст «точечной матрицей», как на дисплеях и в шрифте телефонов Nothing. Работает с кириллицей. */
class DotText(ctx: Context, text: String, private val cellDp: Float = 2.6f, private val color: Int = 0xFFFFFFFF.toInt(), private val rows: Int = 12) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@DotText.color; style = Paint.Style.FILL }
    private val cell = cellDp * resources.displayMetrics.density
    private var grid: Array<BooleanArray> = emptyArray()
    private var cols = 0

    var text: String = ""
        set(v) { field = v; build(); requestLayout(); invalidate() }

    init { this.text = text }

    private fun build() {
        val tp = Paint()
        tp.isAntiAlias = false
        tp.typeface = Typeface.create(MONO, Typeface.BOLD)
        tp.textSize = rows.toFloat()
        val w = Math.max(1, Math.ceil(tp.measureText(text).toDouble()).toInt() + 1)
        val h = rows + 4
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        Canvas(bmp).drawText(text, 0f, rows.toFloat(), tp)
        cols = w
        grid = Array(h) { y -> BooleanArray(w) { x -> (bmp.getPixel(x, y) ushr 24) > 100 } }
        bmp.recycle()
    }

    override fun onMeasure(wm: Int, hm: Int) {
        setMeasuredDimension((cols * cell).toInt() + 1, (grid.size * cell).toInt() + 1)
    }

    override fun onDraw(c: Canvas) {
        val r = cell * 0.42f
        for (y in grid.indices) for (x in 0 until cols) if (grid[y][x]) c.drawCircle(x * cell + cell / 2, y * cell + cell / 2, r, p)
    }
}

/** «Облачко» с настоящим хвостиком, как в мессенджерах. */
class TailBubble(private val color: Int, private val me: Boolean, private val tail: Boolean = true) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@TailBubble.color; style = Paint.Style.FILL }
    private val d = App.inst.resources.displayMetrics.density
    val tailW = (7 * d).toInt()

    override fun draw(c: Canvas) {
        val b = bounds
        val r = 17 * d
        val small = 6 * d
        val left = b.left + (if (!me) tailW else 0).toFloat()
        val right = b.right - (if (me) tailW else 0).toFloat()
        val top = b.top.toFloat()
        val bot = b.bottom.toFloat()
        val path = Path()
        val radii = if (!tail) floatArrayOf(r, r, r, r, r, r, r, r)
            else if (me) floatArrayOf(r, r, r, r, small, small, r, r) else floatArrayOf(r, r, r, r, r, r, small, small)
        path.addRoundRect(RectF(left, top, right, bot), radii, Path.Direction.CW)
        if (tail) {
            val t = Path()
            if (me) {
                t.moveTo(right - 1, bot - 14 * d)
                t.quadTo(right, bot - 2 * d, b.right.toFloat(), bot)
                t.quadTo(right - 6 * d, bot, right - 10 * d, bot - 1)
                t.close()
            } else {
                t.moveTo(left + 1, bot - 14 * d)
                t.quadTo(left, bot - 2 * d, b.left.toFloat(), bot)
                t.quadTo(left + 6 * d, bot, left + 10 * d, bot - 1)
                t.close()
            }
            path.op(t, Path.Op.UNION)
        }
        c.drawPath(path, p)
    }

    override fun getPadding(padding: Rect): Boolean {
        padding.set(if (!me) tailW else 0, 0, if (me) tailW else 0, 0)
        return true
    }

    override fun setAlpha(alpha: Int) { p.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { p.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Нажатие с «волной» поверх любого фона. */
fun ripple(bg: Drawable?, radius: Int = 12, color: Int = 0x26FFFFFF): RippleDrawable {
    val mask = GradientDrawable()
    mask.setColor(0xFFFFFFFF.toInt())
    mask.cornerRadius = dp(radius).toFloat()
    return RippleDrawable(ColorStateList.valueOf(color), bg, mask)
}

fun circle(color: Int, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable {
    val g = GradientDrawable()
    g.shape = GradientDrawable.OVAL
    g.setColor(color)
    if (stroke > 0) g.setStroke(dp(stroke), strokeColor)
    return g
}

/** Три прыгающие точки «печатает…». */
class TypingDots(ctx: Context) : LinearLayout(ctx) {
    private val anims = ArrayList<ValueAnimator>()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        for (i in 0 until 3) {
            val v = View(ctx)
            v.background = circle(C.red)
            val lp = LayoutParams(dp(7), dp(7))
            lp.setMargins(dp(2), 0, dp(2), 0)
            addView(v, lp)
            val a = ValueAnimator.ofFloat(0f, 1f, 0f)
            a.duration = 900
            a.startDelay = i * 150L
            a.repeatCount = ValueAnimator.INFINITE
            a.addUpdateListener { x ->
                val f = x.animatedValue as Float
                v.alpha = 0.35f + 0.65f * f
                v.translationY = -dp(3) * f
            }
            anims.add(a)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anims.forEach { it.start() } }
    override fun onDetachedFromWindow() { anims.forEach { it.cancel() }; super.onDetachedFromWindow() }
}
