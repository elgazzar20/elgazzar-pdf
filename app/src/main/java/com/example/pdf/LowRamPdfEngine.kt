package com.example.pdf

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.example.data.DeviceProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * HY300A (1 GB RAM) safe PDF & Image rendering engine using native android.graphics.pdf.PdfRenderer.
 * - Dynamically sizes LruCache from ActivityManager.isLowRamDevice() & Runtime.maxMemory().
 * - Keeps ONLY current page + adjacent ±1 pages in memory on low-RAM projectors.
 * - Uses RGB_565 on low-RAM devices (half the memory of ARGB_8888) and cancels stale render jobs.
 */
class LowRamPdfEngine(
    private val context: Context,
    private val deviceProfile: DeviceProfile
) {
    private val renderMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var currentPfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    @Volatile
    private var openDocKey: String? = null
    @Volatile
    private var pageCountValue: Int = 0
    private var prefetchJob: Job? = null

    private val bitmapCache: LruCache<String, Bitmap> = createDynamicCache(context, deviceProfile)

    val pageCount: Int
        get() = pageCountValue

    private fun createDynamicCache(ctx: Context, profile: DeviceProfile): LruCache<String, Bitmap> {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = profile.isLowRam || (am?.isLowRamDevice == true)
        val maxMemKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        // Cap tightly on 1 GB HY300A (max ~14 MB cache = ~4 RGB_565 1280x720 pages), generous on modern phones
        val cacheSizeKb = if (isLowRam) {
            minOf(maxMemKb / 12, 14 * 1024).coerceAtLeast(6 * 1024)
        } else {
            minOf(maxMemKb / 8, 48 * 1024).coerceAtLeast(16 * 1024)
        }
        return object : LruCache<String, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    suspend fun openPdf(docKey: String, uriString: String, localPath: String?): Result<Int> =
        withContext(Dispatchers.IO) {
            renderMutex.withLock {
                var pfd: ParcelFileDescriptor? = null
                try {
                    closeInternal()
                    pfd = openDescriptor(uriString, localPath)
                        ?: return@withLock Result.failure(IllegalStateException("تعذر الوصول إلى ملف PDF"))
                    val pdfRenderer = PdfRenderer(pfd)
                    currentPfd = pfd
                    renderer = pdfRenderer
                    openDocKey = docKey
                    pageCountValue = pdfRenderer.pageCount
                    if (pageCountValue <= 0) {
                        closeInternal()
                        return@withLock Result.failure(IllegalStateException("ملف PDF فارغ أو تالف"))
                    }
                    Result.success(pageCountValue)
                } catch (_: SecurityException) {
                    try { pfd?.close() } catch (_: Exception) {}
                    closeInternal()
                    Result.failure(SecurityException("هذا الملف محمي بكلمة مرور ولا يمكن فتحه مباشرة"))
                } catch (_: java.io.IOException) {
                    try { pfd?.close() } catch (_: Exception) {}
                    closeInternal()
                    Result.failure(IllegalStateException("ملف PDF تالف أو غير صالح للقراءة"))
                } catch (e: Exception) {
                    try { pfd?.close() } catch (_: Exception) {}
                    closeInternal()
                    Result.failure(e)
                }
            }
        }

    private fun openDescriptor(uriString: String, localPath: String?): ParcelFileDescriptor? {
        if (!localPath.isNullOrBlank()) {
            try {
                val f = File(localPath)
                if (f.exists() && f.canRead()) {
                    return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
                }
            } catch (_: Exception) {
                // Fall back to MediaStore / SAF content:// URI on Android 15 scoped storage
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

    suspend fun renderPage(
        pageIndex: Int,
        targetWidthPx: Int = deviceProfile.maxRenderWidthPx,
        isThumbnail: Boolean = false
    ): Bitmap? = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val clampedWidth = if (isThumbnail) {
            targetWidthPx.coerceIn(140, 260)
        } else {
            val maxW = if (deviceProfile.isLowRam) 1440 else 2400
            targetWidthPx.coerceIn(640, maxW)
        }
        val initialDocKey = openDocKey ?: return@withContext null
        val key = cacheKey(initialDocKey, pageIndex, clampedWidth, isThumbnail)
        bitmapCache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        val renderResult: Pair<String, Bitmap>? = renderMutex.withLock {
            coroutineContext.ensureActive()
            val activeKey = openDocKey ?: return@withLock null
            if (activeKey != initialDocKey) return@withLock null
            val r = renderer ?: return@withLock null
            if (pageIndex !in 0 until r.pageCount) return@withLock null

            try {
                val bmp = renderSinglePageLocked(r, pageIndex, clampedWidth, isThumbnail)
                activeKey to bmp
            } catch (_: OutOfMemoryError) {
                // Emergency low-RAM recovery for 1 GB HY300A projectors
                bitmapCache.evictAll()
                System.gc()
                try {
                    val fallbackW = minOf(clampedWidth, 720)
                    val bmp = renderSinglePageLocked(r, pageIndex, fallbackW, isThumbnail)
                    activeKey to bmp
                } catch (_: Throwable) {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }

        val (renderedDocKey, renderedBitmap) = renderResult ?: return@withContext null
        if (openDocKey != renderedDocKey) return@withContext null

        bitmapCache.put(key, renderedBitmap)
        if (!isThumbnail) {
            trimDistantPages(renderedDocKey, pageIndex)
            prefetchAdjacent(renderedDocKey, pageIndex, clampedWidth)
        }
        renderedBitmap
    }

    private fun renderSinglePageLocked(
        r: PdfRenderer,
        pageIndex: Int,
        widthPx: Int,
        isThumbnail: Boolean
    ): Bitmap {
        return r.openPage(pageIndex).use { page ->
            val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
            val height = (widthPx * aspect).roundToInt().coerceIn(120, (widthPx * 2.2f).roundToInt())

            // PdfRenderer requires ARGB_8888 for direct render, then downsample/copy to RGB_565 on low-RAM
            val argb = Bitmap.createBitmap(widthPx, height, Bitmap.Config.ARGB_8888)
            Canvas(argb).drawColor(Color.WHITE)
            page.render(argb, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            if (deviceProfile.isLowRam && !isThumbnail) {
                val compact = argb.copy(Bitmap.Config.RGB_565, false)
                argb.recycle()
                compact
            } else {
                argb
            }
        }
    }

    fun getCachedPage(pageIndex: Int, targetWidthPx: Int = deviceProfile.maxRenderWidthPx): Bitmap? {
        val docKey = openDocKey ?: return null
        val maxW = if (deviceProfile.isLowRam) 1440 else 2400
        val clampedWidth = targetWidthPx.coerceIn(640, maxW)
        val key = cacheKey(docKey, pageIndex, clampedWidth, false)
        return bitmapCache.get(key)?.takeIf { !it.isRecycled }
    }

    private fun trimDistantPages(docKey: String, currentPage: Int) {
        if (!deviceProfile.isLowRam) return
        val prefix = "${docKey}_p_"
        val snapshot = bitmapCache.snapshot()
        snapshot.keys.forEach { key ->
            if (key.startsWith(prefix)) {
                val pageNum = key.removePrefix(prefix).substringBefore("_").toIntOrNull()
                if (pageNum != null && kotlin.math.abs(pageNum - currentPage) > 1) {
                    bitmapCache.remove(key)
                }
            }
        }
    }

    private fun prefetchAdjacent(docKey: String, currentPage: Int, widthPx: Int) {
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            val neighbors = listOf(currentPage + 1, currentPage - 1)
                .filter { it in 0 until pageCountValue }
            for (idx in neighbors) {
                ensureActive()
                if (openDocKey != docKey) return@launch
                val key = cacheKey(docKey, idx, widthPx, false)
                if (bitmapCache.get(key) == null) {
                    renderPage(idx, widthPx, isThumbnail = false)
                }
            }
        }
    }

    suspend fun decodeImageSafely(uriString: String, localPath: String?, maxDimPx: Int = deviceProfile.maxRenderWidthPx): Bitmap? =
        withContext(Dispatchers.IO) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                openImageStream(uriString, localPath)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val rawW = bounds.outWidth
                val rawH = bounds.outHeight
                if (rawW <= 0 || rawH <= 0) return@withContext null

                var sample = 1
                val maxSide = max(rawW, rawH)
                while (maxSide / (sample * 2) >= maxDimPx) {
                    sample *= 2
                }

                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = if (deviceProfile.isLowRam) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
                }
                openImageStream(uriString, localPath)?.use { BitmapFactory.decodeStream(it, null, opts) }
            } catch (_: Exception) {
                null
            }
        }

    private fun openImageStream(uriString: String, localPath: String?) =
        if (!localPath.isNullOrBlank() && File(localPath).exists()) {
            File(localPath).inputStream()
        } else {
            context.contentResolver.openInputStream(Uri.parse(uriString))
        }

    fun clearMemoryCache() {
        prefetchJob?.cancel()
        bitmapCache.evictAll()
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        renderMutex.withLock {
            closeInternal()
        }
    }

    private fun closeInternal() {
        prefetchJob?.cancel()
        bitmapCache.evictAll()
        try {
            renderer?.close()
        } catch (_: Exception) {
        }
        try {
            currentPfd?.close()
        } catch (_: Exception) {
        }
        renderer = null
        currentPfd = null
        openDocKey = null
        pageCountValue = 0
    }

    fun closeAsync() {
        scope.launch {
            renderMutex.withLock {
                closeInternal()
            }
        }
    }

    private fun cacheKey(docKey: String, pageIndex: Int, widthPx: Int, isThumb: Boolean): String =
        if (isThumb) "${docKey}_t_${pageIndex}" else "${docKey}_p_${pageIndex}_${widthPx}"
}
