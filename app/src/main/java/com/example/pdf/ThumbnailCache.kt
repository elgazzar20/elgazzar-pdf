package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.example.data.DocumentType
import com.example.data.RecentDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class ThumbnailResult(
    val bitmap: Bitmap?,
    val detectedPageCount: Int? = null,
    val isPasswordProtected: Boolean = false,
    val isCorrupt: Boolean = false
)

/**
 * Low-RAM Page-1 PDF & Image Thumbnail Cache engineered for 1 GB RAM HY300A smart projectors.
 * - Uses strict Mutex serialization (never opens 2 PdfRenderer instances simultaneously).
 * - Renders at max 180px wide in RGB_565 (approx. 60-90 KB per thumbnail!).
 * - Handles password-protected (SecurityException) and corrupt PDFs gracefully with zero FD leaks.
 * - Bounded LruCache (~6 MB on low-RAM projectors, ~16 MB on smartphones).
 */
class ThumbnailCache(
    private val context: Context,
    isLowRamDevice: Boolean
) {
    private enum class FailureState { PASSWORD_PROTECTED, CORRUPT }

    private val renderMutex = Mutex()
    private val maxCacheBytes = if (isLowRamDevice) 6 * 1024 * 1024 else 16 * 1024 * 1024

    private val memoryCache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    private val pageCountCache = HashMap<String, Int>()
    private val failureCache = HashMap<String, FailureState>()

    fun getCached(docKey: String): Bitmap? = memoryCache.get(docKey)?.takeIf { !it.isRecycled }

    fun getCachedPageCount(docKey: String): Int? = pageCountCache[docKey]

    fun isCachedPasswordProtected(docKey: String): Boolean = failureCache[docKey] == FailureState.PASSWORD_PROTECTED

    fun isCachedCorrupt(docKey: String): Boolean = failureCache[docKey] == FailureState.CORRUPT

    suspend fun loadThumbnail(doc: RecentDocument): ThumbnailResult {
        val key = doc.localPath ?: doc.uriString
        getCached(key)?.let {
            return ThumbnailResult(it, pageCountCache[key])
        }
        failureCache[key]?.let { fail ->
            return ThumbnailResult(
                bitmap = null,
                detectedPageCount = null,
                isPasswordProtected = fail == FailureState.PASSWORD_PROTECTED,
                isCorrupt = fail == FailureState.CORRUPT
            )
        }

        return withContext(Dispatchers.IO) {
            renderMutex.withLock {
                getCached(key)?.let {
                    return@withLock ThumbnailResult(it, pageCountCache[key])
                }
                failureCache[key]?.let { fail ->
                    return@withLock ThumbnailResult(
                        bitmap = null,
                        detectedPageCount = null,
                        isPasswordProtected = fail == FailureState.PASSWORD_PROTECTED,
                        isCorrupt = fail == FailureState.CORRUPT
                    )
                }
                when (doc.type) {
                    DocumentType.PDF -> renderPdfPageOne(doc, key)
                    DocumentType.IMAGE -> decodeImageThumb(doc, key)
                    else -> ThumbnailResult(null, null)
                }
            }
        }
    }

    private fun renderPdfPageOne(doc: RecentDocument, key: String): ThumbnailResult {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = openPfd(doc) ?: run {
                failureCache[key] = FailureState.CORRUPT
                return ThumbnailResult(null, null, isCorrupt = true)
            }
            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount
            if (totalPages <= 0) {
                failureCache[key] = FailureState.CORRUPT
                return ThumbnailResult(null, 0, isCorrupt = true)
            }
            pageCountCache[key] = totalPages

            renderer.openPage(0).use { page ->
                val targetW = 180
                val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                val targetH = (targetW * aspect).toInt().coerceIn(110, 260)

                val argb = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                try {
                    argb.eraseColor(Color.WHITE)
                    page.render(argb, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val compact = argb.copy(Bitmap.Config.RGB_565, false) ?: argb
                    if (compact !== argb) argb.recycle()
                    memoryCache.put(key, compact)
                    return ThumbnailResult(compact, totalPages)
                } catch (_: Throwable) {
                    if (!argb.isRecycled) argb.recycle()
                    return ThumbnailResult(null, totalPages)
                }
            }
        } catch (_: SecurityException) {
            // Password-protected PDF or revoked URI permission
            failureCache[key] = FailureState.PASSWORD_PROTECTED
            return ThumbnailResult(null, null, isPasswordProtected = true)
        } catch (_: Throwable) {
            // Corrupt or malformed PDF file
            failureCache[key] = FailureState.CORRUPT
            return ThumbnailResult(null, null, isCorrupt = true)
        } finally {
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
        }
    }

    private fun decodeImageThumb(doc: RecentDocument, key: String): ThumbnailResult {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream(doc)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 0) return ThumbnailResult(null, 1)
            var sample = 1
            while (maxDim / (sample * 2) >= 180) sample *= 2
            val bmp = openStream(doc)?.use {
                BitmapFactory.decodeStream(
                    it,
                    null,
                    BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                )
            }
            if (bmp != null) memoryCache.put(key, bmp)
            ThumbnailResult(bmp, 1)
        } catch (_: Throwable) {
            ThumbnailResult(null, 1)
        }
    }

    private fun openPfd(doc: RecentDocument): ParcelFileDescriptor? {
        val local = doc.localPath
        if (!local.isNullOrBlank()) {
            try {
                val f = File(local)
                if (f.exists() && f.canRead()) {
                    return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
                }
            } catch (_: Exception) {
                // Fall back to MediaStore / SAF content:// URI on Android 15 scoped storage
            }
        }
        val uri = Uri.parse(doc.uriString)
        return if (uri.scheme == "file") {
            val f = File(uri.path ?: return null)
            if (f.exists() && f.canRead()) ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY) else null
        } else {
            context.contentResolver.openFileDescriptor(uri, "r")
        }
    }

    private fun openStream(doc: RecentDocument) = try {
        doc.localPath?.let { File(it) }?.takeIf { it.exists() && it.canRead() }?.inputStream()
    } catch (_: Exception) {
        null
    } ?: context.contentResolver.openInputStream(Uri.parse(doc.uriString))

    fun clear() {
        memoryCache.evictAll()
        pageCountCache.clear()
        failureCache.clear()
    }
}
