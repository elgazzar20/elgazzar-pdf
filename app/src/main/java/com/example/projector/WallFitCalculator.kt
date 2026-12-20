package com.example.projector

import com.example.data.KeystoneCorner
import com.example.data.KeystoneState
import kotlin.math.min

data class WallFitResult(
    val updatedKeystone: KeystoneState,
    val projectedWidthCm: Float,
    val projectedHeightCm: Float,
    val fittedWidthCm: Float,
    val fittedHeightCm: Float,
    val recommendedScalePercent: Int,
    val guidanceArabic: String
)

/**
 * Phase 3.6: Physical Wall / Whiteboard Size Fitting Calculator for HY300A.
 * HY300A native aspect ratio = 16:9 (1280×720) with ~0.9:1 - 1.25:1 throw ratio.
 * Computes exact corner zoom & aspect bounds so the projection fits cleanly inside a teacher's board.
 */
object WallFitCalculator {

    private const val HY300_NATIVE_ASPECT = 16f / 9f
    private const val HY300_THROW_RATIO = 1.15f // Typical real throw width = distance / 1.15

    fun fitToBoard(
        current: KeystoneState,
        boardWidthCm: Float,
        boardHeightCm: Float,
        distanceCm: Float
    ): Result<WallFitResult> {
        if (boardWidthCm < 30f || boardHeightCm < 25f) {
            return Result.failure(IllegalArgumentException("أدخل عرض وارتفاع السبورة بالسنتيمتر (30 سم على الأقل)"))
        }
        val safeDist = distanceCm.coerceIn(80f, 500f)
        val rawProjW = safeDist / HY300_THROW_RATIO
        val rawProjH = rawProjW / HY300_NATIVE_ASPECT

        // Compute horizontal & vertical scale ratios needed to fit inside the physical board
        val scaleX = (boardWidthCm / rawProjW).coerceIn(0.45f, 1.0f)
        val scaleY = (boardHeightCm / rawProjH).coerceIn(0.45f, 1.0f)

        // Preserve 16:9 undistorted aspect ratio inside the board
        val uniformScale = min(scaleX, scaleY).coerceIn(0.50f, 1.0f)
        val fittedW = rawProjW * uniformScale
        val fittedH = rawProjH * uniformScale

        val halfX = uniformScale * 0.5f
        val halfY = uniformScale * 0.5f
        val updated = KeystoneProjectionEngine.sanitizeKeystoneState(
            current.copy(
                topLeft = KeystoneCorner(0.5f - halfX, 0.5f - halfY),
                topRight = KeystoneCorner(0.5f + halfX, 0.5f - halfY),
                bottomLeft = KeystoneCorner(0.5f - halfX, 0.5f + halfY),
                bottomRight = KeystoneCorner(0.5f + halfX, 0.5f + halfY),
                frameZoom = 1.0f
            )
        )

        val advice = when {
            rawProjW < boardWidthCm * 0.85f && rawProjH < boardHeightCm * 0.85f ->
                "الصورة أصغر من السبورة؛ قرّب أو ابعد البروجكتور لمسافة ${(boardWidthCm * HY300_THROW_RATIO).toInt()} سم لملء السبورة بالكامل."
            uniformScale < 0.62f ->
                "تم تصغير الإطار إلى ${(uniformScale * 100).toInt()}%؛ للحصول على إضاءة أقوى قرّب البروجكتور إلى ${(boardWidthCm * HY300_THROW_RATIO).toInt()} سم."
            else ->
                "تم ضبط أبعاد العرض تلقائياً (${fittedW.toInt()}×${fittedH.toInt()} سم) داخل السبورة بدقة 16:9."
        }

        return Result.success(
            WallFitResult(
                updatedKeystone = updated,
                projectedWidthCm = rawProjW,
                projectedHeightCm = rawProjH,
                fittedWidthCm = fittedW,
                fittedHeightCm = fittedH,
                recommendedScalePercent = (uniformScale * 100f).toInt(),
                guidanceArabic = advice
            )
        )
    }
}
