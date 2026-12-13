package com.xexqq.diary

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Фон виджета рисуется картинкой так же, как фон приложения: градиент темы, клетка («Клетка»), цветные пятна («жидкое стекло»),
 * свои обои с приглушением. Скруглённые углы вшиты в саму картинку, поэтому выглядят одинаково на любой версии Android.
 * Размер ограничен: картинки в виджетах учитываются в лимите памяти системы.
 */
object WidgetBackdrop {
    private fun alpha(c: Color, a: Float) = c.copy(alpha = a).toArgb()

    private fun mix(a: Color, b: Color, t: Float): Int {
        val x = a.toArgb()
        val y = b.toArgb()
        fun ch(shift: Int) = (((x shr shift) and 0xFF) * (1 - t) + ((y shr shift) and 0xFF) * t).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** [hero] = акцентная карточка (как главная карточка приложения) вместо фона темы. */
    fun render(st: WidgetStyle, wDp: Float, hDp: Float, density: Float, hero: Boolean): Bitmap {
        val scale = min(density, 2f)
        val w = (wDp * scale).roundToInt().coerceIn(64, 760)
        val h = (hDp * scale).roundToInt().coerceIn(64, 760)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = min(st.corner * scale + 4f * scale, min(w, h) / 2f)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        c.save()
        c.clipPath(Path().apply { addRoundRect(rect, r, r, Path.Direction.CW) })
        when {
            hero -> {
                val end = if (st.glass) mix(st.accent, st.blob2, .55f) else st.accent.toArgb()
                p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), st.accent.toArgb(), end, Shader.TileMode.CLAMP)
                c.drawRect(rect, p)
                p.shader = null
                // мягкий блик в углу, как у главной карточки
                p.shader = RadialGradient(w * .9f, h * .1f, max(w, h) * .7f, alpha(Color.White, .22f), alpha(Color.White, 0f), Shader.TileMode.CLAMP)
                c.drawRect(rect, p)
            }
            st.wall != null -> {
                val iw = st.wall.width.toFloat()
                val ih = st.wall.height.toFloat()
                val k = max(w / iw, h / ih)
                val dw = iw * k
                val dh = ih * k
                c.drawBitmap(st.wall, null, RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f), Paint(Paint.FILTER_BITMAP_FLAG))
                p.color = alpha(st.bg, st.wallDim.coerceIn(0f, .85f))
                c.drawRect(rect, p)
            }
            else -> {
                p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), st.bg.toArgb(), st.bg2.toArgb(), Shader.TileMode.CLAMP)
                c.drawRect(rect, p)
                p.shader = null
                if (st.grid && !st.glass) {
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = max(1f, scale * .8f)
                    p.color = st.line.toArgb()
                    val step = 22f * scale
                    var x = step
                    while (x < w) { c.drawLine(x, 0f, x, h.toFloat(), p); x += step }
                    var y = step
                    while (y < h) { c.drawLine(0f, y, w.toFloat(), y, p); y += step }
                    p.style = Paint.Style.FILL
                }
                if (st.glass) {
                    fun blob(cx: Float, cy: Float, rad: Float, col: Color) {
                        p.shader = RadialGradient(cx, cy, rad, alpha(col, .55f), alpha(col, 0f), Shader.TileMode.CLAMP)
                        c.drawRect(rect, p)
                    }
                    blob(w * .1f, h * .15f, max(w, h) * .75f, st.blob1)
                    blob(w * .95f, h * .5f, max(w, h) * .65f, st.blob2)
                    blob(w * .15f, h * .95f, max(w, h) * .6f, st.accent)
                    p.shader = null
                }
            }
        }
        c.restore()

        // тонкая рамка по контуру
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = scale
        p.color = if (hero) alpha(Color.White, .35f) else alpha(st.line, .9f)
        val half = scale / 2f
        c.drawRoundRect(RectF(half, half, w - half, h - half), r, r, p)
        return bmp
    }
}
