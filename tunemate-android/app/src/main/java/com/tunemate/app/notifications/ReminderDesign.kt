package com.tunemate.app.notifications

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.max

/**
 * Pictures and text for the hobby reminder card (notif_reminder_small / notif_reminder_big).
 * Notification layouts cannot clip or round views on every Android version, so the rounding
 * and the dark fade are drawn into the bitmaps here.
 */
internal object ReminderDesign {

    /** "Energetic mix · 20 songs ready"; falls back to [fallback] when nothing is known. */
    fun subtitle(mood: String?, trackCount: Int, fallback: String): String {
        val m = mood?.trim()?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }
        return when {
            m != null && trackCount > 0 -> "$m mix · $trackCount songs ready"
            m != null -> "Your $m mix is ready"
            trackCount > 0 -> "$trackCount songs ready to play"
            else -> fallback
        }
    }

    /** The cover, centre-cropped to a [size] square with rounded corners. */
    fun roundedSquare(src: Bitmap, size: Int, radius: Float): Bitmap = rounded(src, size, size, radius, fade = false)

    /** The cover as a wide banner with rounded corners and a dark fade at the bottom for the text. */
    fun banner(src: Bitmap, width: Int, height: Int, radius: Float): Bitmap = rounded(src, width, height, radius, fade = true)

    private fun rounded(src: Bitmap, w: Int, h: Int, radius: Float, fade: Boolean): Bitmap {
        val out = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val scale = max(w.toFloat() / src.width, h.toFloat() / src.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((w - src.width * scale) / 2f, (h - src.height * scale) / 2f)
        }
        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        canvas.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
        if (fade) {
            val gradient = LinearGradient(
                0f, h * 0.25f, 0f, h.toFloat(),
                intArrayOf(0x00000000, 0x99141B2B.toInt(), 0xE6141B2B.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = gradient })
        }
        return out
    }
}
