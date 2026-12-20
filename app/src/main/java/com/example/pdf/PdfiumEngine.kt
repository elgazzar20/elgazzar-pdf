package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.data.DeviceProfile
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfiumCore
import io.legere.pdfiumandroid.api.Bookmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

data class PdfSearchHit(
    val pageIndex: Int,
    val snippet: String,
    val matchCountOnPage: Int
)

data class PdfOutlineNode(
    val title: String,
    val pageIndex: Int,
    val depth: Int
)

/**
 * Phase 6: Primary PDFium Engine (`io.legere:pdfiumandroid`) with automatic fallback to `LowRamPdfEngine`.
 * Adds:
 * - Full Arabic & English text extraction and fast background search across 100+ page textbooks.
 * - PDF Table of Contents (Outline / Bookmarks tree) extraction.
 * - Fast native rendering on `armeabi-v7a` (HY300A) and `arm64-v8a` (Android 15).
 */
class PdfiumEngine(
    private val context: Context,
    private val deviceProfile: DeviceProfile
) {
    private val mutex = Mutex()
    private var pdfiumCore: PdfiumCore? = null
    private var pdfDocument: PdfDocument? = null
    private var currentPfd: ParcelFileDescriptor? = null

    @Volatile
    var isAvailable: Boolean = true
        private set

    @Volatile
    var cachedPageCount: Int = 0
        private set

    private fun ensureCore(): PdfiumCore? {
        if (!isAvailable) return null
        pdfiumCore?.let { return it }
        return try {
            PdfiumCore(context).also { pdfiumCore = it }
        } catch (_: Throwable) {
            isAvailable = false
            null
        }
    }

    suspend fun openDocument(uriString: String, localPath: String?): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            closeLocked()
            val core = ensureCore() ?: return@withLock Result.failure(IllegalStateException("PDFium unavailable"))
            var pfd: ParcelFileDescriptor? = null
            try {
                pfd = openPfd(uriString, localPath)
                    ?: return@withLock Result.failure(IllegalStateException("تعذر فتح ملف PDF"))
                val doc = core.newDocument(pfd)
                val count = doc.getPageCount()
                if (count <= 0) {
                    runCatching { doc.close() }
                    runCatching { pfd.close() }
                    return@withLock Result.failure(IllegalStateException("ملف PDF فارغ"))
                }
                currentPfd = pfd
                pdfDocument = doc
                cachedPageCount = count
                Result.success(count)
            } catch (t: Throwable) {
                runCatching { pfd?.close() }
                closeLocked()
                Result.failure(t)
            }
        }
    }

    suspend fun renderPageBitmap(
        pageIndex: Int,
        targetWidthPx: Int,
        autoCropMargins: Boolean = false
    ): Bitmap? = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val rawBmp = mutex.withLock {
            val doc = pdfDocument ?: return@withLock null
            if (pageIndex !in 0 until doc.getPageCount()) return@withLock null
            try {
                doc.openPage(pageIndex)?.use { page ->
                    val pw = page.getPageWidthPoint().coerceAtLeast(1)
                    val ph = page.getPageHeightPoint().coerceAtLeast(1)
                    val aspect = ph.toFloat() / pw.toFloat()
                    val heightPx = (targetWidthPx * aspect).roundToInt().coerceIn(120, (targetWidthPx * 2.3f).roundToInt())
                    val config = if (deviceProfile.isLowRam) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
                    val bmp = Bitmap.createBitmap(targetWidthPx, heightPx, config)
                    bmp.eraseColor(Color.WHITE)
                    page.renderPageBitmap(bmp, 0, 0, targetWidthPx, heightPx, true)
                    bmp
                }
            } catch (_: OutOfMemoryError) {
                System.gc()
                null
            } catch (_: Throwable) {
                null
            }
        } ?: return@withContext null

        if (autoCropMargins) {
            PdfAutoCropper.cropWhitespaceMargins(rawBmp, recycleOriginal = true)
        } else {
            rawBmp
        }
    }

    /**
     * Extracts Table of Contents / Outline flattened with indentation depth (Task 6.4).
     */
    suspend fun extractOutline(): List<PdfOutlineNode> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val doc = pdfDocument ?: return@withLock emptyList()
            try {
                val out = mutableListOf<PdfOutlineNode>()
                fun walk(items: List<Bookmark>, depth: Int) {
                    if (depth > 6) return
                    for (b in items) {
                        val title = b.title?.trim().orEmpty()
                        if (title.isNotEmpty()) {
                            out.add(PdfOutlineNode(title = title, pageIndex = b.pageIdx.toInt().coerceAtLeast(0), depth = depth))
                        }
                        if (b.children.isNotEmpty()) {
                            walk(b.children, depth + 1)
                        }
                    }
                }
                walk(doc.getTableOfContents(), 0)
                out
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }

    /**
     * Full-text search in Arabic & English across all pages (Task 6.3).
     * Target: < 5 seconds for a 100-page PDF on HY300A.
     */
    suspend fun searchText(query: String, maxResults: Int = 120): List<PdfSearchHit> = withContext(Dispatchers.IO) {
        val needle = normalizeArabicForSearch(query.trim())
        if (needle.isEmpty()) return@withContext emptyList()
        val hits = mutableListOf<PdfSearchHit>()

        val totalPages = mutex.withLock { pdfDocument?.getPageCount() ?: 0 }
        for (pageIdx in 0 until totalPages) {
            coroutineContext.ensureActive()
            if (hits.size >= maxResults) break
            val pageText = mutex.withLock {
                val doc = pdfDocument ?: return@withLock null
                try {
                    doc.openPage(pageIdx)?.use { page ->
                        page.openTextPage()?.use { tp ->
                            val count = tp.textPageCountChars()
                            if (count > 0) tp.textPageGetText(0, count) else ""
                        }
                    }
                } catch (_: Throwable) {
                    null
                }
            } ?: continue

            if (pageText.isBlank()) continue
            val normalizedPage = normalizeArabicForSearch(pageText)
            var idx = normalizedPage.indexOf(needle)
            if (idx >= 0) {
                var countOnPage = 0
                var cursor = idx
                while (cursor >= 0) {
                    countOnPage++
                    cursor = normalizedPage.indexOf(needle, cursor + needle.length)
                }
                val start = (idx - 36).coerceAtLeast(0)
                val end = (idx + needle.length + 48).coerceAtMost(pageText.length)
                val snippet = pageText.substring(start, end).replace(Regex("\\s+"), " ").trim()
                hits.add(
                    PdfSearchHit(
                        pageIndex = pageIdx,
                        snippet = if (start > 0) "…$snippet…" else "$snippet…",
                        matchCountOnPage = countOnPage
                    )
                )
            }
        }
        hits
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock { closeLocked() }
    }

    private fun closeLocked() {
        runCatching { pdfDocument?.close() }
        runCatching { currentPfd?.close() }
        pdfDocument = null
        currentPfd = null
        cachedPageCount = 0
    }

    private fun openPfd(uriString: String, localPath: String?): ParcelFileDescriptor? {
        if (!localPath.isNullOrBlank()) {
            val f = File(localPath)
            if (f.exists() && f.canRead()) {
                return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
        val uri = Uri.parse(uriString)
        return if (uri.scheme == "file") {
            val f = File(uri.path ?: return null)
            if (f.exists() && f.canRead()) ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY) else null
        } else {
            context.contentResolver.openFileDescriptor(uri, "r")
        }
    }

    companion object {
        /**
         * Normalizes Arabic diacritics (tashkeel), tatweel, and Alef/Yeh variants for forgiving classroom search.
         */
        fun normalizeArabicForSearch(text: String): String {
            val sb = StringBuilder(text.length)
            for (ch in text) {
                when (ch) {
                    in '\u064B'..'\u065F', '\u0670', '\u0640' -> continue // Strip tashkeel & tatweel
                    'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
                    'ى' -> sb.append('ي')
                    'ة' -> sb.append('ه')
                    else -> sb.append(ch.lowercaseChar())
                }
            }
            return sb.toString()
        }
    }
}
