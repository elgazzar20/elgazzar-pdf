package com.example.projector

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.data.KeystoneCorner
import com.example.data.KeystoneState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class DetectedWallQuad(
    val previewBitmap: Bitmap,
    val topLeft: KeystoneCorner,
    val topRight: KeystoneCorner,
    val bottomLeft: KeystoneCorner,
    val bottomRight: KeystoneCorner,
    val confidenceHint: String
)

/**
 * Pure-Kotlin Camera-Assisted Auto-Keystone Analyzer.
 * Analyzes a photo of the projected screen on the wall (zero OpenCV / ML bloat):
 * 1) Decodes a memory-safe downscaled preview bitmap (~480px wide).
 * 2) Computes luminance histogram and adaptive bright-projection threshold (top ~18% bright pixels).
 * 3) Extracts the 4 extreme corners of the projected bright quadrilateral:
 *    TL = min(x + y), TR = max(x - y), BL = min(x - y), BR = max(x + y).
 * 4) Computes inverse perspective corner offsets so the projector pre-warps the image into a crisp rectangle!
 */
object CameraKeystoneAnalyzer {

    suspend fun analyzeWallPhoto(context: Context, imageUri: Uri): Result<DetectedWallQuad> =
        withContext(Dispatchers.IO) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(imageUri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return@withContext Result.failure(IllegalArgumentException("تعذر قراءة الصورة"))
                }
                var sample = 1
                while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 540) sample *= 2

                val preview = context.contentResolver.openInputStream(imageUri)?.use {
                    BitmapFactory.decodeStream(
                        it,
                        null,
                        BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                    )
                } ?: return@withContext Result.failure(IllegalStateException("تعذر فتح الصورة"))

                val w = preview.width
                val h = preview.height
                val pixels = IntArray(w * h)
                preview.getPixels(pixels, 0, w, 0, 0, w, h)

                // Luminance histogram on 2x2 strided grid for instant speed
                val hist = IntArray(256)
                var sampledCount = 0
                for (y in 0 until h step 2) {
                    val rowOff = y * w
                    for (x in 0 until w step 2) {
                        val c = pixels[rowOff + x]
                        val r = (c shr 16) and 0xFF
                        val g = (c shr 8) and 0xFF
                        val b = c and 0xFF
                        val luma = (77 * r + 150 * g + 29 * b) shr 8
                        hist[luma]++
                        sampledCount++
                    }
                }

                // Threshold at top 18% brightest pixels (projected wall area stands out strongly)
                val targetBrightPixels = (sampledCount * 0.18f).toInt().coerceAtLeast(30)
                var accum = 0
                var threshold = 165
                for (lum in 255 downTo 60) {
                    accum += hist[lum]
                    if (accum >= targetBrightPixels) {
                        threshold = lum.coerceIn(110, 230)
                        break
                    }
                }

                // Ignore extreme 4% photo border noise
                val padX = (w * 0.04f).toInt()
                val padY = (h * 0.04f).toInt()

                var minSum = Int.MAX_VALUE
                var maxSum = Int.MIN_VALUE
                var maxDiff = Int.MIN_VALUE // x - y -> TR
                var minDiff = Int.MAX_VALUE // x - y -> BL

                var tlX = (w * 0.14f).toInt(); var tlY = (h * 0.16f).toInt()
                var trX = (w * 0.86f).toInt(); var trY = (h * 0.16f).toInt()
                var blX = (w * 0.14f).toInt(); var blY = (h * 0.84f).toInt()
                var brX = (w * 0.86f).toInt(); var brY = (h * 0.84f).toInt()
                var brightHits = 0

                for (y in padY until (h - padY) step 2) {
                    val rowOff = y * w
                    for (x in padX until (w - padX) step 2) {
                        val c = pixels[rowOff + x]
                        val r = (c shr 16) and 0xFF
                        val g = (c shr 8) and 0xFF
                        val b = c and 0xFF
                        val luma = (77 * r + 150 * g + 29 * b) shr 8
                        if (luma >= threshold) {
                            brightHits++
                            val sum = x + y
                            val diff = x - y
                            if (sum < minSum) {
                                minSum = sum; tlX = x; tlY = y
                            }
                            if (sum > maxSum) {
                                maxSum = sum; brX = x; brY = y
                            }
                            if (diff > maxDiff) {
                                maxDiff = diff; trX = x; trY = y
                            }
                            if (diff < minDiff) {
                                minDiff = diff; blX = x; blY = y
                            }
                        }
                    }
                }

                val wf = w.toFloat().coerceAtLeast(1f)
                val hf = h.toFloat().coerceAtLeast(1f)
                val hasGoodQuad = brightHits > 80 &&
                    (trX - tlX) > w * 0.25f &&
                    (brY - trY) > h * 0.20f

                val result = if (hasGoodQuad) {
                    val ordered = orderCornersClockwise(
                        listOf(
                            KeystoneCorner((tlX / wf).coerceIn(0.03f, 0.97f), (tlY / hf).coerceIn(0.03f, 0.97f)),
                            KeystoneCorner((trX / wf).coerceIn(0.03f, 0.97f), (trY / hf).coerceIn(0.03f, 0.97f)),
                            KeystoneCorner((brX / wf).coerceIn(0.03f, 0.97f), (brY / hf).coerceIn(0.03f, 0.97f)),
                            KeystoneCorner((blX / wf).coerceIn(0.03f, 0.97f), (blY / hf).coerceIn(0.03f, 0.97f))
                        )
                    )
                    DetectedWallQuad(
                        previewBitmap = preview,
                        topLeft = ordered[0],
                        topRight = ordered[1],
                        bottomRight = ordered[2],
                        bottomLeft = ordered[3],
                        confidenceHint = "تم رصد حدود شاشة البروجكتور تلقائياً — يمكنك تعديل أي زاوية خضراء ثم التطبيق"
                    )
                } else {
                    DetectedWallQuad(
                        previewBitmap = preview,
                        topLeft = KeystoneCorner(0.15f, 0.16f),
                        topRight = KeystoneCorner(0.85f, 0.16f),
                        bottomLeft = KeystoneCorner(0.12f, 0.84f),
                        bottomRight = KeystoneCorner(0.88f, 0.84f),
                        confidenceHint = "اسحب النقاط الأربع الخضراء على زوايا شاشة العرض الظاهرة على الحائط"
                    )
                }
                Result.success(result)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Strictly sorts any 4 corners into clockwise [TL, TR, BR, BL] order in screen space (+Y down)
     * so Matrix.setPolyToPoly never twists or folds the projection.
     */
    fun orderCornersClockwise(points: List<KeystoneCorner>): List<KeystoneCorner> {
        if (points.size != 4) {
            return listOf(
                KeystoneCorner(0.15f, 0.16f),
                KeystoneCorner(0.85f, 0.16f),
                KeystoneCorner(0.88f, 0.84f),
                KeystoneCorner(0.12f, 0.84f)
            )
        }
        val cx = points.sumOf { it.x.toDouble() }.toFloat() / 4f
        val cy = points.sumOf { it.y.toDouble() }.toFloat() / 4f
        // In screen coords (+Y down), increasing atan2(y - cy, x - cx) goes clockwise
        val cw = points.sortedBy { kotlin.math.atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
        // Rotate clockwise cycle so index 0 is Top-Left (smallest x + y)
        val tlIndex = cw.indices.minByOrNull { cw[it].x + cw[it].y } ?: 0
        val rotated = List(4) { i -> cw[(tlIndex + i) % 4] }
        return listOf(
            KeystoneCorner(rotated[0].x.coerceIn(0.02f, 0.48f), rotated[0].y.coerceIn(0.02f, 0.48f)),
            KeystoneCorner(rotated[1].x.coerceIn(0.52f, 0.98f), rotated[1].y.coerceIn(0.02f, 0.48f)),
            KeystoneCorner(rotated[2].x.coerceIn(0.52f, 0.98f), rotated[2].y.coerceIn(0.52f, 0.98f)),
            KeystoneCorner(rotated[3].x.coerceIn(0.02f, 0.48f), rotated[3].y.coerceIn(0.52f, 0.98f))
        )
    }

    /**
     * Converts the 4 detected wall-screen corners (as seen by the phone camera) into
     * inverse projector pre-warp 4-corner offsets for KeystoneState.
     */
    fun computeCompensationKeystone(
        wallTL: KeystoneCorner,
        wallTR: KeystoneCorner,
        wallBL: KeystoneCorner,
        wallBR: KeystoneCorner,
        base: KeystoneState
    ): KeystoneState {
        val ordered = orderCornersClockwise(listOf(wallTL, wallTR, wallBR, wallBL))
        val oTL = ordered[0]
        val oTR = ordered[1]
        val oBR = ordered[2]
        val oBL = ordered[3]

        val topW = abs(oTR.x - oTL.x).coerceAtLeast(0.05f)
        val botW = abs(oBR.x - oBL.x).coerceAtLeast(0.05f)
        val leftH = abs(oBL.y - oTL.y).coerceAtLeast(0.05f)
        val rightH = abs(oBR.y - oTR.y).coerceAtLeast(0.05f)

        val maxW = max(topW, botW)
        val maxH = max(leftH, rightH)

        // Pull the wider/taller side inward proportionally so projected wall output becomes rectangular
        val topInset = ((topW - min(topW, botW)) / maxW * 0.48f).coerceIn(0f, 0.30f)
        val botInset = ((botW - min(topW, botW)) / maxW * 0.48f).coerceIn(0f, 0.30f)
        val leftInsetY = ((leftH - min(leftH, rightH)) / maxH * 0.48f).coerceIn(0f, 0.30f)
        val rightInsetY = ((rightH - min(leftH, rightH)) / maxH * 0.48f).coerceIn(0f, 0.30f)

        val topTilt = ((oTR.y - oTL.y) * 0.35f).coerceIn(-0.15f, 0.15f)
        val botTilt = ((oBR.y - oBL.y) * 0.35f).coerceIn(-0.15f, 0.15f)

        return KeystoneProjectionEngine.sanitizeKeystoneState(
            base.copy(
                topLeft = KeystoneCorner(
                    x = topInset.coerceIn(0f, 0.35f),
                    y = (leftInsetY + max(0f, -topTilt)).coerceIn(0f, 0.35f)
                ),
                topRight = KeystoneCorner(
                    x = (1f - topInset).coerceIn(0.65f, 1f),
                    y = (rightInsetY + max(0f, topTilt)).coerceIn(0f, 0.35f)
                ),
                bottomLeft = KeystoneCorner(
                    x = botInset.coerceIn(0f, 0.35f),
                    y = (1f - leftInsetY - max(0f, botTilt)).coerceIn(0.65f, 1f)
                ),
                bottomRight = KeystoneCorner(
                    x = (1f - botInset).coerceIn(0.65f, 1f),
                    y = (1f - rightInsetY - max(0f, -botTilt)).coerceIn(0.65f, 1f)
                ),
                verticalKeystone = 0f,
                horizontalKeystone = 0f
            )
        )
    }
}
