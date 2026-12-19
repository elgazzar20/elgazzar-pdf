package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import com.example.data.PageAnnotationState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfExportEngine {

    private fun exportsDir(context: Context): File =
        File(context.filesDir, "exports").apply { mkdirs() }

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    /**
     * Exports the current page bitmap + normalized vector annotations to a crisp PNG file.
     */
    suspend fun exportAnnotatedPageAsPng(
        context: Context,
        baseBitmap: Bitmap,
        annotations: PageAnnotationState,
        baseName: String,
        pageNumber1Based: Int
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val outBitmap = Bitmap.createBitmap(baseBitmap.width, baseBitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(outBitmap)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(baseBitmap, 0f, 0f, null)
            AnnotationCanvasRenderer.drawAnnotationsOnCanvas(
                canvas,
                outBitmap.width.toFloat(),
                outBitmap.height.toFloat(),
                annotations
            )
            val safeName = baseName.substringBeforeLast(".").replace(Regex("[^a-zA-Z0-9_\\u0600-\\u06FF-]"), "_")
            val outFile = File(exportsDir(context), "ElgazzarPDF_${safeName}_p${pageNumber1Based}_${timestamp()}.png")
            FileOutputStream(outFile).use { fos ->
                outBitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            outBitmap.recycle()
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Flattens an entire PDF (plus any extra blank graph slides and annotations per page) into a real new PDF copy.
     */
    suspend fun exportFlattenedPdf(
        context: Context,
        sourceUriString: String,
        sourceLocalPath: String?,
        sourceName: String,
        annotationsByPage: Map<Int, PageAnnotationState>,
        extraBlankPages: Int
    ): Result<File> = withContext(Dispatchers.IO) {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        val pdfOut = PdfDocument()
        try {
            pfd = if (!sourceLocalPath.isNullOrBlank() && File(sourceLocalPath).exists()) {
                ParcelFileDescriptor.open(File(sourceLocalPath), ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                val uri = Uri.parse(sourceUriString)
                context.contentResolver.openFileDescriptor(uri, "r")
            } ?: return@withContext Result.failure(IllegalStateException("تعذر قراءة الملف الأصلي"))

            renderer = PdfRenderer(pfd)
            val totalSource = renderer.pageCount
            for (i in 0 until totalSource) {
                renderer.openPage(i).use { srcPage ->
                    val targetW = srcPage.width.coerceIn(720, 1280)
                    val targetH = ((srcPage.height.toFloat() / srcPage.width.coerceAtLeast(1)) * targetW).toInt().coerceAtLeast(400)
                    val pageBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    Canvas(pageBitmap).drawColor(Color.WHITE)
                    srcPage.render(pageBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                    val pageInfo = PdfDocument.PageInfo.Builder(targetW, targetH, i + 1).create()
                    val outPage = pdfOut.startPage(pageInfo)
                    outPage.canvas.drawBitmap(pageBitmap, 0f, 0f, null)
                    annotationsByPage[i]?.let { ann ->
                        AnnotationCanvasRenderer.drawAnnotationsOnCanvas(
                            outPage.canvas,
                            targetW.toFloat(),
                            targetH.toFloat(),
                            ann
                        )
                    }
                    pdfOut.finishPage(outPage)
                    pageBitmap.recycle()
                }
            }

            // Append any inserted blank graph sheet slides
            for (extra in 0 until extraBlankPages) {
                val idx = totalSource + extra
                val pageInfo = PdfDocument.PageInfo.Builder(1280, 720, idx + 1).create()
                val outPage = pdfOut.startPage(pageInfo)
                outPage.canvas.drawColor(Color.WHITE)
                annotationsByPage[idx]?.let { ann ->
                    AnnotationCanvasRenderer.drawAnnotationsOnCanvas(outPage.canvas, 1280f, 720f, ann)
                }
                pdfOut.finishPage(outPage)
            }

            val safeName = sourceName.substringBeforeLast(".").replace(Regex("[^a-zA-Z0-9_\\u0600-\\u06FF-]"), "_")
            val outFile = File(exportsDir(context), "ElgazzarPDF_${safeName}_annotated_${timestamp()}.pdf")
            FileOutputStream(outFile).use { fos ->
                pdfOut.writeTo(fos)
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try { pdfOut.close() } catch (_: Exception) {}
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Copies an exported PDF/PNG directly to a connected writable USB path or persisted SAF USB tree.
     */
    suspend fun saveFileToUsbOrSaf(
        context: Context,
        sourceFile: File,
        directUsbRootPath: String?,
        safTreeUriString: String?,
        mimeType: String = "application/pdf"
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!directUsbRootPath.isNullOrBlank()) {
                val root = File(directUsbRootPath)
                if (root.exists() && root.canWrite()) {
                    val outDir = File(root, "ElgazzarPDF").apply { mkdirs() }
                    val target = File(if (outDir.canWrite()) outDir else root, sourceFile.name)
                    FileInputStream(sourceFile).use { fis ->
                        FileOutputStream(target).use { fos -> fis.copyTo(fos, 32 * 1024) }
                    }
                    return@withContext Result.success(target.absolutePath)
                }
            }
            if (!safTreeUriString.isNullOrBlank()) {
                val treeUri = Uri.parse(safTreeUriString)
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(
                    treeUri,
                    DocumentsContract.getTreeDocumentId(treeUri)
                )
                val created = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentDocUri,
                    mimeType,
                    sourceFile.name
                ) ?: return@withContext Result.failure(IllegalStateException("تعذر إنشاء الملف على فلاشة USB (SAF)"))
                context.contentResolver.openOutputStream(created)?.use { os ->
                    FileInputStream(sourceFile).use { fis -> fis.copyTo(os, 32 * 1024) }
                } ?: return@withContext Result.failure(IllegalStateException("تعذر الكتابة إلى فلاشة USB"))
                return@withContext Result.success("USB/${sourceFile.name}")
            }
            Result.failure(IllegalStateException("لم يتم العثور على فلاشة USB قابلة للكتابة — افتح مجلد الفلاشة عبر SAF أولاً"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
