package com.example.pdf

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min

/**
 * Phase 6.2: Automatic White-Margin Cropper for Classroom Projectors.
 * Detects and trims wasted white page margins so equations and diagrams appear as large and readable
 * as possible on a 1280×720 HY300A projection wall.
 */
object PdfAutoCropper {

    fun cropWhitespaceMargins(
        src: Bitmap,
        paddingRatio: Float = 0.02f,
        whiteThreshold: Int = 242,
        recycleOriginal: Boolean = false
    ): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 64 || h < 64) return src

        val stepX = (w / 160).coerceAtLeast(2)
        val stepY = (h / 200).coerceAtLeast(2)

        var minX = w
        var maxX = 0
        var minY = h
        var maxY = 0

        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                val px = src.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                if (r < whiteThreshold || g < whiteThreshold || b < whiteThreshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        // Blank page or negligible margins (< 4% savings) -> keep original untouched
        if (maxX <= minX || maxY <= minY) return src
        val padX = (w * paddingRatio).toInt()
        val padY = (h * paddingRatio).toInt()
        val left = max(0, minX - padX)
        val top = max(0, minY - padY)
        val right = min(w, maxX + padX)
        val bottom = min(h, maxY + padY)

        val cropW = right - left
        val cropH = bottom - top
        if (cropW >= w * 0.95f && cropH >= h * 0.95f) return src
        if (cropW < w * 0.35f || cropH < h * 0.35f) return src

        return try {
            val cropped = Bitmap.createBitmap(src, left, top, cropW, cropH)
            if (recycleOriginal && cropped !== src) {
                src.recycle()
            }
            cropped
        } catch (_: OutOfMemoryError) {
            src
        }
    }
}
