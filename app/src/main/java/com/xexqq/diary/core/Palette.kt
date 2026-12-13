package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Цвета темы в ARGB. Без зависимости от Compose, чтобы логику можно было проверять тестами. */
@Immutable
data class ThemeColors(
    val bg: Int, val bg2: Int, val card: Int, val ink: Int, val muted: Int,
    val accent: Int, val onAccent: Int, val line: Int,
    val blob1: Int, val blob2: Int, val dark: Boolean
)

enum class PaletteMode { AUTO, LIGHT, DARK }

object Wcag {
    private fun lin(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    fun luminance(argb: Int): Double {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    const val AA_TEXT = 4.5
    const val AA_UI = 3.0
}

private class Hsl(var h: Double, var s: Double, var l: Double)

private fun rgbToHsl(argb: Int): Hsl {
    val r = ((argb shr 16) and 0xFF) / 255.0
    val g = ((argb shr 8) and 0xFF) / 255.0
    val b = (argb and 0xFF) / 255.0
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val l = (mx + mn) / 2
    val d = mx - mn
    if (d < 1e-9) return Hsl(0.0, 0.0, l)
    val s = d / (1 - abs(2 * l - 1))
    val h = when (mx) {
        r -> ((g - b) / d) % 6
        g -> (b - r) / d + 2
        else -> (r - g) / d + 4
    } * 60
    return Hsl((h + 360) % 360, s.coerceIn(0.0, 1.0), l)
}

private fun hslToRgb(h: Double, s: Double, l: Double): Int {
    val hh = ((h % 360) + 360) % 360
    val ss = s.coerceIn(0.0, 1.0)
    val ll = l.coerceIn(0.0, 1.0)
    val c = (1 - abs(2 * ll - 1)) * ss
    val x = c * (1 - abs((hh / 60) % 2 - 1))
    val m = ll - c / 2
    val (r, g, b) = when {
        hh < 60 -> Triple(c, x, 0.0)
        hh < 120 -> Triple(x, c, 0.0)
        hh < 180 -> Triple(0.0, c, x)
        hh < 240 -> Triple(0.0, x, c)
        hh < 300 -> Triple(x, 0.0, c)
        else -> Triple(c, 0.0, x)
    }
    fun ch(v: Double) = ((v + m) * 255).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}

private fun blend(fg: Int, bg: Int, a: Double): Int {
    fun ch(s: Int) = (((fg shr s) and 0xFF) * a + ((bg shr s) and 0xFF) * (1 - a)).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

private class Cluster(var r: Double, var g: Double, var b: Double, var n: Int = 0) {
    fun argb() = (0xFF shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
}

object PaletteBuilder {

    /** k-means в RGB с детерминированной инициализацией (k-means++ на фиксированном генераторе). */
    private fun kmeans(px: IntArray, k: Int, iters: Int = 12): List<Cluster> {
        val n = px.size
        if (n == 0) return emptyList()
        val rnd = java.util.Random(42)
        val centers = ArrayList<Cluster>()
        fun cl(c: Int) = Cluster(((c shr 16) and 0xFF).toDouble(), ((c shr 8) and 0xFF).toDouble(), (c and 0xFF).toDouble())
        centers.add(cl(px[rnd.nextInt(n)]))
        val d2 = DoubleArray(n) { Double.MAX_VALUE }
        while (centers.size < k) {
            val last = centers.last()
            var sum = 0.0
            for (i in 0 until n) {
                val c = px[i]
                val dr = ((c shr 16) and 0xFF) - last.r
                val dg = ((c shr 8) and 0xFF) - last.g
                val db = (c and 0xFF) - last.b
                d2[i] = min(d2[i], dr * dr + dg * dg + db * db)
                sum += d2[i]
            }
            if (sum <= 0.0) break
            var pick = rnd.nextDouble() * sum
            var idx = n - 1
            for (i in 0 until n) {
                pick -= d2[i]
                if (pick <= 0) { idx = i; break }
            }
            centers.add(cl(px[idx]))
        }
        val assign = IntArray(n)
        repeat(iters) {
            val sr = DoubleArray(centers.size); val sg = DoubleArray(centers.size); val sb = DoubleArray(centers.size)
            val cnt = IntArray(centers.size)
            for (i in 0 until n) {
                val c = px[i]
                val r = ((c shr 16) and 0xFF).toDouble(); val g = ((c shr 8) and 0xFF).toDouble(); val b = (c and 0xFF).toDouble()
                var best = 0; var bd = Double.MAX_VALUE
                for (j in centers.indices) {
                    val ct = centers[j]
                    val d = (r - ct.r) * (r - ct.r) + (g - ct.g) * (g - ct.g) + (b - ct.b) * (b - ct.b)
                    if (d < bd) { bd = d; best = j }
                }
                assign[i] = best
                sr[best] += r; sg[best] += g; sb[best] += b; cnt[best]++
            }
            for (j in centers.indices) {
                if (cnt[j] > 0) {
                    centers[j].r = sr[j] / cnt[j]; centers[j].g = sg[j] / cnt[j]; centers[j].b = sb[j] / cnt[j]
                }
                centers[j].n = cnt[j]
            }
        }
        return centers.filter { it.n > 0 }
    }

    /** Подбирает яркость [h] так, чтобы контраст со всеми [bgs] был не ниже [min]; двигаемся от [l0] в сторону [towardDark]. */
    private fun fit(h: Double, s: Double, l0: Double, bgs: List<Int>, minRatio: Double, towardDark: Boolean): Int {
        var l = l0
        while (l in 0.0..1.0) {
            val c = hslToRgb(h, s, l)
            if (bgs.all { Wcag.contrast(c, it) >= minRatio }) return c
            l += if (towardDark) -0.01 else 0.01
        }
        return if (towardDark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }

    /**
     * Строит тему из пикселей картинки. [pixels] — ARGB уменьшенного изображения (достаточно ~4000 точек).
     * Гарантии: ink/muted читаются на bg, bg2 и card (WCAG AA, 4.5:1), onAccent на accent (4.5:1),
     * accent отличим от фона как элемент интерфейса (3:1).
     */
    fun build(pixels: IntArray, mode: PaletteMode = PaletteMode.AUTO): ThemeColors {
        val px = pixels.filter { (it ushr 24) >= 128 }.toIntArray()
        val clusters = kmeans(px, 6)
        val total = clusters.sumOf { it.n }.coerceAtLeast(1)
        val meanLum = if (px.isEmpty()) 0.8 else px.sumOf { Wcag.luminance(it) } / px.size
        val dark = when (mode) {
            PaletteMode.LIGHT -> false
            PaletteMode.DARK -> true
            PaletteMode.AUTO -> meanLum < 0.22
        }

        // Фоновый оттенок: самый крупный кластер, у которого есть заметная насыщенность; иначе нейтральный синеватый.
        val hsls = clusters.map { it to rgbToHsl(it.argb()) }
        val tinted = hsls.filter { it.second.s > 0.12 && it.second.l in 0.08..0.95 }
        val base = tinted.maxByOrNull { it.first.n }?.second
        val hue = base?.h ?: 220.0
        val bgSat = ((base?.s ?: 0.25) * 0.55).coerceIn(0.08, 0.45)

        // Акцент: насыщенный кластер, вес = доля * насыщенность.
        val accentCand = hsls.filter { it.second.s > 0.25 }
            .maxByOrNull { (it.first.n.toDouble() / total) * it.second.s * (1 - abs(it.second.l - 0.5)) }?.second
        val accHue = accentCand?.h ?: ((hue + 150) % 360)
        val accSat = (accentCand?.s ?: 0.6).coerceIn(0.45, 0.9)

        val bg: Int; val bg2: Int; val card: Int
        if (dark) {
            bg = hslToRgb(hue, bgSat * 0.8, 0.09)
            bg2 = hslToRgb((hue + 12) % 360, bgSat * 0.8, 0.14)
            card = hslToRgb(hue, bgSat * 0.7, 0.17)
        } else {
            bg = hslToRgb(hue, bgSat, 0.96)
            bg2 = hslToRgb((hue + 12) % 360, bgSat, 0.92)
            card = hslToRgb(hue, bgSat * 0.4, 0.99)
        }
        val surfaces = listOf(bg, bg2, card)
        val ink = fit(hue, 0.3, if (dark) 0.94 else 0.12, surfaces, 7.0, !dark)
        val muted = fit(hue, 0.18, if (dark) 0.72 else 0.38, surfaces, Wcag.AA_TEXT, !dark)

        // Акцент: ищем яркость ближе всего к предпочтительной, где одновременно выполняются оба условия.
        val prefL = (accentCand?.l ?: 0.5).let { if (dark) it.coerceIn(0.5, 0.75) else it.coerceIn(0.3, 0.55) }
        var accent = 0
        var onAccent = 0
        var bestDist = Double.MAX_VALUE
        var li = 0
        while (li <= 100) {
            val l = li / 100.0
            val c = hslToRgb(accHue, accSat, l)
            val white = Wcag.contrast(0xFFFFFFFF.toInt(), c)
            val black = Wcag.contrast(0xFF000000.toInt(), c)
            val ui = surfaces.all { Wcag.contrast(c, it) >= Wcag.AA_UI }
            if (ui && max(white, black) >= Wcag.AA_TEXT && abs(l - prefL) < bestDist) {
                bestDist = abs(l - prefL)
                accent = c
                onAccent = if (white >= black) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
                if (onAccent == 0xFF111111.toInt() && Wcag.contrast(onAccent, c) < Wcag.AA_TEXT) onAccent = 0xFF000000.toInt()
            }
            li++
        }
        if (accent == 0) {
            // Практически недостижимо, но гарантируем читаемость безусловно.
            accent = if (dark) 0xFFFFC857.toInt() else 0xFF1F3FBF.toInt()
            onAccent = if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }

        val line = blend(ink, card, if (dark) 0.22 else 0.14)
        val blob1 = hslToRgb((accHue + 30) % 360, 0.75, if (dark) 0.5 else 0.7)
        val blob2 = hslToRgb((hue + 180) % 360, 0.7, if (dark) 0.45 else 0.75)
        return ThemeColors(bg, bg2, card, ink, muted, accent, onAccent, line, blob1, blob2, dark)
    }

    /** Проверка всех требований контраста; используется в тестах и перед сохранением темы. */
    fun violations(t: ThemeColors): List<String> {
        val out = ArrayList<String>()
        val s = listOf(t.bg, t.bg2, t.card)
        for (b in s) {
            if (Wcag.contrast(t.ink, b) < Wcag.AA_TEXT) out.add("ink/surface")
            if (Wcag.contrast(t.muted, b) < Wcag.AA_TEXT) out.add("muted/surface")
            if (Wcag.contrast(t.accent, b) < Wcag.AA_UI) out.add("accent/surface")
        }
        if (Wcag.contrast(t.onAccent, t.accent) < Wcag.AA_TEXT) out.add("onAccent/accent")
        return out
    }

    /** Меняет только акцент готовой темы и заново проверяет контраст (ручной выбор акцента). */
    fun withAccent(t: ThemeColors, accentArgb: Int): ThemeColors {
        val h = rgbToHsl(accentArgb)
        val surfaces = listOf(t.bg, t.bg2, t.card)
        var best = -1
        var bestD = Double.MAX_VALUE
        for (li in 0..100) {
            val l = li / 100.0
            val c = hslToRgb(h.h, max(h.s, 0.35), l)
            val ok = surfaces.all { Wcag.contrast(c, it) >= Wcag.AA_UI } &&
                max(Wcag.contrast(0xFFFFFFFF.toInt(), c), Wcag.contrast(0xFF000000.toInt(), c)) >= Wcag.AA_TEXT
            if (ok && abs(l - h.l) < bestD) { bestD = abs(l - h.l); best = c }
        }
        if (best == -1) return t
        val on = if (Wcag.contrast(0xFFFFFFFF.toInt(), best) >= Wcag.contrast(0xFF000000.toInt(), best)) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        return t.copy(accent = best, onAccent = on)
    }
}

/** Среднеквадратичная разница двух цветов; нужна, чтобы отсеивать почти одинаковые акценты. */
fun colorDistance(a: Int, b: Int): Double {
    val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
    val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
    val db = (a and 0xFF) - (b and 0xFF)
    return sqrt((dr * dr + dg * dg + db * db).toDouble())
}
