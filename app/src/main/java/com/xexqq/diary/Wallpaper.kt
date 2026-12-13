package com.xexqq.diary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import kotlin.math.max

/**
 * Свои обои. Выбранная картинка один раз копируется в filesDir (уменьшенной и с поправкой на EXIF-поворот),
 * поэтому доступ к исходному файлу потом не нужен и разрешения на хранилище не требуются.
 */
object Wallpaper {
    private const val FILE = "wallpaper.jpg"
    private const val STORE_SIDE = 2560

    fun file(ctx: Context) = File(ctx.filesDir, FILE)

    fun exists(ctx: Context) = file(ctx).exists()

    fun remove(ctx: Context) {
        file(ctx).delete()
    }

    private fun exifRotation(open: () -> InputStream?): Int = try {
        open()?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    } catch (e: Throwable) {
        0
    }

    /** Декодирует картинку так, чтобы длинная сторона не превышала [maxSide]. open() должен отдавать новый поток при каждом вызове. */
    fun decodeBitmap(open: () -> InputStream?, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bmp = open()?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val longSide = max(bmp.width, bmp.height)
        val rot = exifRotation(open)
        if (longSide > maxSide || rot != 0) {
            val m = Matrix()
            if (longSide > maxSide) {
                val k = maxSide.toFloat() / longSide
                m.postScale(k, k)
            }
            if (rot != 0) m.postRotate(rot.toFloat())
            val t = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (t !== bmp) bmp.recycle()
            bmp = t
        }
        return bmp
    }

    /** Сохраняет картинку как обои. Возвращает false, если файл не удалось прочитать как изображение. */
    suspend fun import(ctx: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val bmp = decodeBitmap({ ctx.contentResolver.openInputStream(uri) }, STORE_SIDE) ?: return@withContext false
            val tmp = File(ctx.filesDir, "$FILE.tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()
            val dst = file(ctx)
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
            true
        } catch (e: Throwable) {
            false
        }
    }

    /** Картинка для показа: не больше [maxSide], размытая на [blur] (0..25). Блюр делаем на уменьшенной копии: так он быстрый и не требует API 31+. */
    suspend fun load(ctx: Context, maxSide: Int, blur: Int): Bitmap? = withContext(Dispatchers.Default) {
        try {
            if (!exists(ctx)) return@withContext null
            val side = if (blur > 0) minOf(maxSide, 900) else maxSide
            val bmp = decodeBitmap({ file(ctx).inputStream() }, side) ?: return@withContext null
            blurred(bmp, blur)
        } catch (e: Throwable) {
            null
        }
    }

    /** Простое размытие: многократное уменьшение вдвое и обратное увеличение с интерполяцией. */
    fun blurred(src: Bitmap, radius: Int): Bitmap {
        if (radius <= 0) return src
        val f = 1f + radius / 2f
        val tw = max(4, (src.width / f).toInt())
        val th = max(4, (src.height / f).toInt())
        var cur = src
        while (cur.width / 2 >= tw && cur.height / 2 >= th) {
            val next = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
            if (cur !== src) cur.recycle()
            cur = next
        }
        val small = Bitmap.createScaledBitmap(cur, tw, th, true)
        if (cur !== src && cur !== small) cur.recycle()
        val up = Bitmap.createScaledBitmap(small, src.width, src.height, true)
        if (small !== up) small.recycle()
        if (up !== src) src.recycle()
        return up
    }

    private fun pixels(bmp: Bitmap): IntArray {
        val w = bmp.width
        val h = bmp.height
        val s = Bitmap.createScaledBitmap(bmp, minOf(w, 64), minOf(h, 64), true)
        val px = IntArray(s.width * s.height)
        s.getPixels(px, 0, s.width, 0, 0, s.width, s.height)
        if (s !== bmp) s.recycle()
        return px
    }

    /** Пиксели уменьшенной копии выбранной картинки для построения палитры. */
    suspend fun sample(ctx: Context, uri: Uri): IntArray? = withContext(Dispatchers.IO) {
        try {
            val bmp = decodeBitmap({ ctx.contentResolver.openInputStream(uri) }, 256) ?: return@withContext null
            pixels(bmp).also { bmp.recycle() }
        } catch (e: Throwable) {
            null
        }
    }

    /** То же для текущих обоев. */
    suspend fun sampleStored(ctx: Context): IntArray? = withContext(Dispatchers.IO) {
        try {
            if (!exists(ctx)) return@withContext null
            val bmp = decodeBitmap({ file(ctx).inputStream() }, 256) ?: return@withContext null
            pixels(bmp).also { bmp.recycle() }
        } catch (e: Throwable) {
            null
        }
    }
}
