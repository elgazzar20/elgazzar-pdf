package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.example.data.DeviceProfile
import com.example.data.FitMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * Phase 6 Unified PDF Engine:
 * - Primary: `PdfiumEngine` (`io.legere:pdfiumandroid`) for fast native rendering, Arabic/English Text Search,
 *   and PDF Outline (Table of Contents).
 * - Automatic Fallback: `LowRamPdfEngine` (`android.graphics.pdf.PdfRenderer`) if PDFium native init is unavailable.
 * - Supports `FitMode.AUTO_CROP_MARGINS` and `FitMode.TWO_PAGE_SPREAD` (2 pages side-by-side in RTL/LTR order!).
 */
class UnifiedPdfEngine(
    context: Context,
    private val deviceProfile: DeviceProfile,
    val fallbackEngine: LowRamPdfEngine = LowRamPdfEngine(context, deviceProfile)
) {
    val pdfiumEngine = PdfiumEngine(context, deviceProfile)

    @Volatile
    private var usingPdfium = false

    val pageCount: Int
        get() = maxOf(fallbackEngine.pageCount, pdfiumEngine.cachedPageCount)

    suspend fun openPdf(docKey: String, uriString: String, localPath: String?): Result<Int> {
        val fallbackRes = fallbackEngine.openPdf(docKey, uriString, localPath)
        val pdfiumRes = pdfiumEngine.openDocument(uriString, localPath)
        usingPdfium = pdfiumRes.isSuccess
        return if (fallbackRes.isSuccess) fallbackRes else pdfiumRes
    }

    suspend fun renderForMode(
        pageIndex: Int,
        fitMode: FitMode,
        isRtlReading: Boolean,
        targetWidthPx: Int = deviceProfile.maxRenderWidthPx
    ): Bitmap? = withContext(Dispatchers.IO) {
        when (fitMode) {
            FitMode.AUTO_CROP_MARGINS -> {
                if (usingPdfium) {
                    pdfiumEngine.renderPageBitmap(pageIndex, targetWidthPx, autoCropMargins = true)
                        ?: fallbackEngine.renderPage(pageIndex, targetWidthPx, false)
                            ?.let { PdfAutoCropper.cropWhitespaceMargins(it, recycleOriginal = false) }
                } else {
                    fallbackEngine.renderPage(pageIndex, targetWidthPx, false)
                        ?.let { PdfAutoCropper.cropWhitespaceMargins(it, recycleOriginal = false) }
                }
            }
            FitMode.TWO_PAGE_SPREAD -> {
                val perPageW = (targetWidthPx / 2).coerceAtLeast(420)
                val first = renderSingle(pageIndex, perPageW) ?: return@withContext null
                val secondIdx = pageIndex + 1
                val second = if (secondIdx < pageCount) renderSingle(secondIdx, perPageW) else null
                if (second == null) return@withContext first

                val leftBmp = if (isRtlReading) second else first
                val rightBmp = if (isRtlReading) first else second
                val gap = 12
                val totalW = leftBmp.width + rightBmp.width + gap
                val totalH = max(leftBmp.height, rightBmp.height)
                val cfg = if (deviceProfile.isLowRam) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
                Bitmap.createBitmap(totalW, totalH, cfg).also { spread ->
                    val c = Canvas(spread)
                    c.drawColor(Color.rgb(15, 20, 30))
                    c.drawBitmap(leftBmp, 0f, ((totalH - leftBmp.height) / 2f), null)
                    c.drawBitmap(rightBmp, (leftBmp.width + gap).toFloat(), ((totalH - rightBmp.height) / 2f), null)
                }
            }
            else -> renderSingle(pageIndex, targetWidthPx)
        }
    }

    private suspend fun renderSingle(pageIndex: Int, widthPx: Int): Bitmap? {
        return if (usingPdfium) {
            pdfiumEngine.renderPageBitmap(pageIndex, widthPx, autoCropMargins = false)
                ?: fallbackEngine.renderPage(pageIndex, widthPx, isThumbnail = false)
        } else {
            fallbackEngine.renderPage(pageIndex, widthPx, isThumbnail = false)
        }
    }

    suspend fun extractOutline(): List<PdfOutlineNode> =
        if (usingPdfium) pdfiumEngine.extractOutline() else emptyList()

    suspend fun searchText(query: String): List<PdfSearchHit> =
        if (usingPdfium) pdfiumEngine.searchText(query) else emptyList()

    suspend fun close() {
        pdfiumEngine.close()
        fallbackEngine.close()
    }
}
