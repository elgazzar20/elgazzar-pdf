package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.data.PdfCompressionPreset
import com.example.data.RecentDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Low-RAM Offline PDF Utilities Suite engineered for 1 GB RAM / 8 GB eMMC HY300A projectors & Android smartphones.
 * Opens strictly ONE PdfRenderer.Page at a time, recycles every bitmap immediately after drawing,
 * supports cooperative cancellation, and reports live progress.
 */
object PdfUtilitiesEngine {

    /**
     * Parses human page ranges like "1-3, 5, 7-9" into 0-based distinct sorted page indices within [0, pageCount - 1].
     */
    fun parsePageRange(expression: String, pageCount: Int): List<Int> {
        if (pageCount <= 0) return emptyList()
        val result = LinkedHashSet<Int>()
        val parts = expression.replace("،", ",").split(",")
        for (raw in parts) {
            val token = raw.trim()
            if (token.isEmpty()) continue
            if (token.contains("-")) {
                val bounds = token.split("-")
                val start = bounds.getOrNull(0)?.trim()?.toIntOrNull() ?: continue
                val end = bounds.getOrNull(1)?.trim()?.toIntOrNull() ?: continue
                val lo = minOf(start, end).coerceIn(1, pageCount)
                val hi = maxOf(start, end).coerceIn(1, pageCount)
                for (p in lo..hi) result.add(p - 1)
            } else {
                val single = token.toIntOrNull() ?: continue
                if (single in 1..pageCount) result.add(single - 1)
            }
        }
        return result.toList()
    }

    suspend fun getPdfPageCount(context: Context, source: RecentDocument): Int = withContext(Dispatchers.IO) {
        try {
            openPfd(context, source.uriString, source.localPath)?.use { fd ->
                PdfRenderer(fd).use { it.pageCount }
            } ?: source.pageCount.coerceAtLeast(1)
        } catch (_: Exception) {
            source.pageCount.coerceAtLeast(1)
        }
    }

    /**
     * Merges 2+ PDF documents sequentially into one new PDF file without loading multiple pages into RAM.
     */
    suspend fun mergePdfs(
        context: Context,
        sources: List<RecentDocument>,
        outputTitle: String,
        maxWidthPx: Int = 1120,
        cancelFlag: AtomicBoolean? = null,
        onProgress: ((Float) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        if (sources.size < 2) {
            return@withContext Result.failure(IllegalArgumentException("اختر ملفّي PDF على الأقل للدمج"))
        }
        val outDoc = PdfDocument()
        try {
            // Quick pre-pass for accurate progress
            var totalPagesEstimate = 0
            for (src in sources) {
                totalPagesEstimate += getPdfPageCount(context, src).coerceAtLeast(1)
            }
            val denom = totalPagesEstimate.coerceAtLeast(1).toFloat()

            var outPageNum = 1
            for (src in sources) {
                if (cancelFlag?.get() == true) return@withContext Result.failure(CancellationException("تم إلغاء الدمج"))
                val pfd = openPfd(context, src.uriString, src.localPath) ?: continue
                pfd.use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        for (i in 0 until renderer.pageCount) {
                            if (cancelFlag?.get() == true) {
                                return@withContext Result.failure(CancellationException("تم إلغاء الدمج"))
                            }
                            renderer.openPage(i).use { page ->
                                val scale = (maxWidthPx.toFloat() / page.width.coerceAtLeast(1)).coerceIn(0.6f, 2f)
                                val w = (page.width * scale).toInt().coerceIn(360, maxWidthPx)
                                val h = (page.height * scale).toInt().coerceIn(360, 1600)
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                try {
                                    bmp.eraseColor(Color.WHITE)
                                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    val info = PdfDocument.PageInfo.Builder(w, h, outPageNum++).create()
                                    val outPage = outDoc.startPage(info)
                                    outPage.canvas.drawBitmap(bmp, 0f, 0f, null)
                                    outDoc.finishPage(outPage)
                                } finally {
                                    bmp.recycle()
                                }
                            }
                            onProgress?.invoke(((outPageNum - 1) / denom).coerceIn(0.05f, 0.95f))
                        }
                    }
                }
            }
            if (outPageNum == 1) {
                return@withContext Result.failure(IllegalStateException("لم يتم العثور على صفحات صالحة للدمج"))
            }
            val dir = File(context.filesDir, "exports").apply { mkdirs() }
            val safe = sanitize(outputTitle.ifBlank { "ملف_مدمج" })
            val outFile = File(dir, "ElgazzarPDF_${safe}_merged_${System.currentTimeMillis() % 10000}.pdf")
            FileOutputStream(outFile).use { outDoc.writeTo(it) }
            onProgress?.invoke(1f)
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            outDoc.close()
        }
    }

    /**
     * Splits / extracts selected pages (e.g. "1-3, 5") from a PDF into a new PDF file.
     */
    suspend fun splitPdf(
        context: Context,
        source: RecentDocument,
        rangeExpression: String,
        outputTitle: String,
        maxWidthPx: Int = 1120,
        cancelFlag: AtomicBoolean? = null,
        onProgress: ((Float) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val pfd = openPfd(context, source.uriString, source.localPath)
            ?: return@withContext Result.failure(IllegalStateException("تعذر فتح ملف PDF المصدر"))
        val outDoc = PdfDocument()
        try {
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val pages = parsePageRange(rangeExpression, renderer.pageCount)
                    if (pages.isEmpty()) {
                        return@withContext Result.failure(IllegalArgumentException("نطاق الصفحات غير صالح (الصفحات المتاحة: 1-${renderer.pageCount})"))
                    }
                    var outNum = 1
                    val denom = pages.size.coerceAtLeast(1).toFloat()
                    for (idx in pages) {
                        if (cancelFlag?.get() == true) {
                            return@withContext Result.failure(CancellationException("تم إلغاء التقسيم"))
                        }
                        renderer.openPage(idx).use { page ->
                            val scale = (maxWidthPx.toFloat() / page.width.coerceAtLeast(1)).coerceIn(0.6f, 2f)
                            val w = (page.width * scale).toInt().coerceIn(360, maxWidthPx)
                            val h = (page.height * scale).toInt().coerceIn(360, 1600)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            try {
                                bmp.eraseColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val info = PdfDocument.PageInfo.Builder(w, h, outNum++).create()
                                val outPage = outDoc.startPage(info)
                                outPage.canvas.drawBitmap(bmp, 0f, 0f, null)
                                outDoc.finishPage(outPage)
                            } finally {
                                bmp.recycle()
                            }
                        }
                        onProgress?.invoke(((outNum - 1) / denom).coerceIn(0.05f, 0.95f))
                    }
                }
            }
            val dir = File(context.filesDir, "exports").apply { mkdirs() }
            val safe = sanitize(outputTitle.ifBlank { source.name.substringBeforeLast(".") + "_split" })
            val outFile = File(dir, "ElgazzarPDF_${safe}_${System.currentTimeMillis() % 10000}.pdf")
            FileOutputStream(outFile).use { outDoc.writeTo(it) }
            onProgress?.invoke(1f)
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            outDoc.close()
        }
    }

    /**
     * Rebuilds a PDF using a custom ordered subset of 0-based page indices (Page Manager: Delete & Reorder).
     */
    suspend fun rebuildPdfWithPages(
        context: Context,
        source: RecentDocument,
        zeroBasedPageOrder: List<Int>,
        outputTitle: String,
        maxWidthPx: Int = 1120,
        cancelFlag: AtomicBoolean? = null,
        onProgress: ((Float) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        if (zeroBasedPageOrder.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("يجب الإبقاء على صفحة واحدة على الأقل"))
        }
        val pfd = openPfd(context, source.uriString, source.localPath)
            ?: return@withContext Result.failure(IllegalStateException("تعذر فتح ملف PDF المصدر"))
        val outDoc = PdfDocument()
        try {
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val validPages = zeroBasedPageOrder.filter { it in 0 until renderer.pageCount }
                    if (validPages.isEmpty()) {
                        return@withContext Result.failure(IllegalArgumentException("لا توجد صفحات صالحة للحفظ"))
                    }
                    var outNum = 1
                    val denom = validPages.size.toFloat()
                    for (idx in validPages) {
                        if (cancelFlag?.get() == true) {
                            return@withContext Result.failure(CancellationException("تم إلغاء تعديل الصفحات"))
                        }
                        renderer.openPage(idx).use { page ->
                            val scale = (maxWidthPx.toFloat() / page.width.coerceAtLeast(1)).coerceIn(0.6f, 2f)
                            val w = (page.width * scale).toInt().coerceIn(360, maxWidthPx)
                            val h = (page.height * scale).toInt().coerceIn(360, 1600)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            try {
                                bmp.eraseColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val info = PdfDocument.PageInfo.Builder(w, h, outNum++).create()
                                val outPage = outDoc.startPage(info)
                                outPage.canvas.drawBitmap(bmp, 0f, 0f, null)
                                outDoc.finishPage(outPage)
                            } finally {
                                bmp.recycle()
                            }
                        }
                        onProgress?.invoke(((outNum - 1) / denom).coerceIn(0.05f, 0.95f))
                    }
                }
            }
            val dir = File(context.filesDir, "exports").apply { mkdirs() }
            val safe = sanitize(outputTitle.ifBlank { source.name.substringBeforeLast(".") + "_pages" })
            val outFile = File(dir, "ElgazzarPDF_${safe}_${System.currentTimeMillis() % 10000}.pdf")
            FileOutputStream(outFile).use { outDoc.writeTo(it) }
            onProgress?.invoke(1f)
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            outDoc.close()
        }
    }

    /**
     * Extracts a single PDF page directly as a crisp PNG image file.
     */
    suspend fun extractSinglePagePng(
        context: Context,
        source: RecentDocument,
        pageIndex: Int,
        maxWidthPx: Int = 1280
    ): Result<File> = withContext(Dispatchers.IO) {
        val pfd = openPfd(context, source.uriString, source.localPath)
            ?: return@withContext Result.failure(IllegalStateException("تعذر فتح ملف PDF"))
        try {
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val idx = pageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                    renderer.openPage(idx).use { page ->
                        val scale = (maxWidthPx.toFloat() / page.width.coerceAtLeast(1)).coerceIn(0.8f, 2.2f)
                        val w = (page.width * scale).toInt().coerceIn(400, maxWidthPx)
                        val h = (page.height * scale).toInt().coerceIn(400, 1920)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val dir = File(context.filesDir, "exports").apply { mkdirs() }
                            val safe = sanitize(source.name.substringBeforeLast("."))
                            val outFile = File(dir, "ElgazzarPDF_${safe}_p${idx + 1}_${System.currentTimeMillis() % 10000}.png")
                            FileOutputStream(outFile).use { fos ->
                                bmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
                            }
                            Result.success(outFile)
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Compresses a PDF for 8 GB HY300A storage by re-rendering each page at the chosen resolution preset
     * and JPEG-quantizing the raster image stream before embedding into a lightweight PDF.
     */
    suspend fun compressPdf(
        context: Context,
        source: RecentDocument,
        preset: PdfCompressionPreset,
        outputTitle: String,
        cancelFlag: AtomicBoolean? = null,
        onProgress: ((Float) -> Unit)? = null
    ): Result<Pair<File, Long>> = withContext(Dispatchers.IO) {
        val pfd = openPfd(context, source.uriString, source.localPath)
            ?: return@withContext Result.failure(IllegalStateException("تعذر فتح ملف PDF للضغط"))
        val outDoc = PdfDocument()
        try {
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val total = renderer.pageCount.coerceAtLeast(1).toFloat()
                    for (i in 0 until renderer.pageCount) {
                        if (cancelFlag?.get() == true) {
                            return@withContext Result.failure(CancellationException("تم إلغاء الضغط"))
                        }
                        renderer.openPage(i).use { page ->
                            val scale = (preset.maxWidthPx.toFloat() / page.width.coerceAtLeast(1)).coerceAtMost(1.5f)
                            val w = (page.width * scale).toInt().coerceIn(320, preset.maxWidthPx)
                            val h = (page.height * scale).toInt().coerceIn(320, (preset.maxWidthPx * 1.5f).toInt())
                            val rawBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            try {
                                rawBmp.eraseColor(Color.WHITE)
                                page.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                val baos = ByteArrayOutputStream()
                                rawBmp.compress(Bitmap.CompressFormat.JPEG, preset.jpegQuality, baos)
                                val jpegBytes = baos.toByteArray()
                                val compactBmp = BitmapFactory.decodeByteArray(
                                    jpegBytes,
                                    0,
                                    jpegBytes.size,
                                    BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                                ) ?: rawBmp

                                try {
                                    val info = PdfDocument.PageInfo.Builder(w, h, i + 1).create()
                                    val outPage = outDoc.startPage(info)
                                    outPage.canvas.drawBitmap(compactBmp, 0f, 0f, null)
                                    outDoc.finishPage(outPage)
                                } finally {
                                    if (compactBmp !== rawBmp) compactBmp.recycle()
                                }
                            } finally {
                                rawBmp.recycle()
                            }
                        }
                        onProgress?.invoke(((i + 1) / total).coerceIn(0.05f, 0.95f))
                    }
                }
            }
            val dir = File(context.filesDir, "exports").apply { mkdirs() }
            val safe = sanitize(outputTitle.ifBlank { source.name.substringBeforeLast(".") + "_lite" })
            val outFile = File(dir, "ElgazzarPDF_${safe}_${System.currentTimeMillis() % 10000}.pdf")
            FileOutputStream(outFile).use { outDoc.writeTo(it) }
            onProgress?.invoke(1f)
            Result.success(outFile to outFile.length())
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            outDoc.close()
        }
    }

    /**
     * Enhanced Images -> PDF converter supporting custom page margin, fit vs fill mode, progress, and cancel.
     */
    suspend fun imagesToPdfAdvanced(
        context: Context,
        imageUris: List<Uri>,
        outputTitle: String,
        landscape: Boolean,
        marginPx: Int = 24,
        fillPage: Boolean = false,
        cancelFlag: AtomicBoolean? = null,
        onProgress: ((Float) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        if (imageUris.isEmpty()) return@withContext Result.failure(IllegalArgumentException("لم يتم اختيار صور"))
        val pdfDoc = PdfDocument()
        try {
            val pageW = if (landscape) 1280 else 842
            val pageH = if (landscape) 720 else 1190
            val pad = marginPx.coerceIn(0, 80)
            val availW = (pageW - pad * 2).coerceAtLeast(100)
            val availH = (pageH - pad * 2).coerceAtLeast(100)
            val denom = imageUris.size.toFloat()

            imageUris.forEachIndexed { idx, uri ->
                if (cancelFlag?.get() == true) {
                    return@withContext Result.failure(CancellationException("تم إلغاء التحويل"))
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / sample > pageW * 2 || bounds.outHeight / sample > pageH * 2) sample *= 2

                val bmp = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.RGB_565
                    })
                } ?: return@forEachIndexed

                try {
                    val info = PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
                    val page = pdfDoc.startPage(info)
                    page.canvas.drawColor(Color.WHITE)

                    val scale = if (fillPage) {
                        maxOf(availW.toFloat() / bmp.width, availH.toFloat() / bmp.height)
                    } else {
                        minOf(availW.toFloat() / bmp.width, availH.toFloat() / bmp.height)
                    }
                    val drawW = (bmp.width * scale).toInt()
                    val drawH = (bmp.height * scale).toInt()
                    val left = (pageW - drawW) / 2
                    val top = (pageH - drawH) / 2
                    page.canvas.save()
                    page.canvas.clipRect(pad, pad, pageW - pad, pageH - pad)
                    page.canvas.drawBitmap(
                        bmp,
                        null,
                        Rect(left, top, left + drawW, top + drawH),
                        Paint(Paint.FILTER_BITMAP_FLAG)
                    )
                    page.canvas.restore()
                    pdfDoc.finishPage(page)
                } finally {
                    bmp.recycle()
                }
                onProgress?.invoke(((idx + 1) / denom).coerceIn(0.05f, 0.95f))
            }
            val dir = File(context.filesDir, "exports").apply { mkdirs() }
            val safe = sanitize(outputTitle.ifBlank { "صور_إلى_PDF" })
            val outFile = File(dir, "ElgazzarPDF_${safe}_${System.currentTimeMillis() % 10000}.pdf")
            FileOutputStream(outFile).use { pdfDoc.writeTo(it) }
            onProgress?.invoke(1f)
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            pdfDoc.close()
        }
    }

    private fun openPfd(context: Context, uriString: String, localPath: String?): ParcelFileDescriptor? {
        if (!localPath.isNullOrBlank()) {
            val f = File(localPath)
            if (f.exists() && f.canRead()) {
                return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
        return context.contentResolver.openFileDescriptor(Uri.parse(uriString), "r")
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF -]"), "_").trim().ifBlank { "document" }
}
