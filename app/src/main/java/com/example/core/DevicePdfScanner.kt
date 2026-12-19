package com.example.core

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.example.data.DocumentType
import com.example.data.FileSourceCategory
import com.example.data.RecentDocument
import com.example.data.UsbVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Automatic Device PDF Scanner for Elgazzar PDF.
 * Queries MediaStore.Files + standard folders (Download, Documents, WhatsApp, Telegram, DCIM)
 * and connected USB flash drive paths, deduplicating and tagging each file cleanly.
 */
object DevicePdfScanner {

    fun hasAllFilesPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    suspend fun scanAllDevicePdfs(
        context: Context,
        usbVolumes: List<UsbVolumeInfo> = emptyList(),
        existingByUri: Map<String, RecentDocument> = emptyMap()
    ): List<RecentDocument> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, RecentDocument>()

        fun addCandidate(doc: RecentDocument) {
            val dedupKey = doc.localPath?.lowercase()
                ?: doc.uriString.lowercase()
            val existing = existingByUri[doc.uriString]
                ?: existingByUri.values.firstOrNull {
                    it.localPath != null && doc.localPath != null && it.localPath.equals(doc.localPath, ignoreCase = true)
                }
            val merged = if (existing != null) {
                doc.copy(
                    id = existing.id,
                    pageCount = maxOf(existing.pageCount, doc.pageCount),
                    lastPage = existing.lastPage,
                    isBookmarked = existing.isBookmarked,
                    lastOpenedMillis = maxOf(existing.lastOpenedMillis, doc.lastOpenedMillis)
                )
            } else {
                doc
            }
            if (!found.containsKey(dedupKey)) {
                found[dedupKey] = merged
            }
        }

        // 1. App-owned internal folders (received, exports, imported, sample)
        val appDirs = listOf(
            File(context.filesDir, "received") to ("مستلم" to FileSourceCategory.IMPORT),
            File(context.filesDir, "exports") to ("مصدّر" to FileSourceCategory.IMPORT),
            File(context.filesDir, "imported") to ("مستورد" to FileSourceCategory.IMPORT)
        )
        appDirs.forEach { (dir, meta) ->
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.endsWith(".pdf", ignoreCase = true) && file.length() > 0L) {
                        addCandidate(
                            RecentDocument(
                                id = "local_${file.absolutePath.hashCode()}",
                                name = file.name,
                                uriString = Uri.fromFile(file).toString(),
                                localPath = file.absolutePath,
                                type = DocumentType.PDF,
                                fileSizeBytes = file.length(),
                                lastOpenedMillis = file.lastModified(),
                                sourceLabel = meta.first,
                                category = meta.second
                            )
                        )
                    }
                }
            }
        }

        // 2. MediaStore.Files query (works even without MANAGE_EXTERNAL_STORAGE for app/media indexed PDFs, and full library when granted)
        try {
            val collection = MediaStore.Files.getContentUri("external")
            val projection = mutableListOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE
            ).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Files.FileColumns.RELATIVE_PATH)
                }
                @Suppress("DEPRECATION")
                add(MediaStore.Files.FileColumns.DATA)
            }.toTypedArray()

            val selection = "${MediaStore.Files.FileColumns.MIME_TYPE} = ? OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
            val selectionArgs = arrayOf("application/pdf", "%.pdf")
            val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

            context.contentResolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val modCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
                } else -1
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)

                var count = 0
                while (cursor.moveToNext() && count < 250) {
                    val id = if (idCol >= 0) cursor.getLong(idCol) else continue
                    val dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val rawName = (if (nameCol >= 0) cursor.getString(nameCol) else null)
                        ?: dataPath?.substringAfterLast('/')
                        ?: continue
                    if (!rawName.endsWith(".pdf", ignoreCase = true)) continue
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                    val modifiedMs = (if (modCol >= 0) cursor.getLong(modCol) else 0L) * 1000L
                    val relPath = if (relCol >= 0) cursor.getString(relCol).orEmpty() else ""
                    val validLocalPath = dataPath?.takeIf { path ->
                        try {
                            val f = File(path)
                            f.exists() && f.isFile && f.canRead()
                        } catch (_: Exception) {
                            false
                        }
                    }
                    val contentUri = ContentUris.withAppendedId(collection, id).toString()

                    val combinedPath = "$relPath ${dataPath.orEmpty()}".lowercase()
                    val (cat, sourceLabel) = classifyPath(combinedPath)
                    addCandidate(
                        RecentDocument(
                            id = "ms_$id",
                            name = rawName,
                            uriString = contentUri,
                            localPath = validLocalPath,
                            type = DocumentType.PDF,
                            fileSizeBytes = size,
                            lastOpenedMillis = if (modifiedMs > 0L) modifiedMs else System.currentTimeMillis(),
                            sourceLabel = sourceLabel,
                            category = cat
                        )
                    )
                    count++
                }
            }
        } catch (_: Exception) {
        }

        // 3. Direct folder scan when storage access is granted (catches WhatsApp / Telegram / Download / Documents immediately)
        if (hasAllFilesPermission(context)) {
            val extRoot = Environment.getExternalStorageDirectory()
            if (extRoot != null && extRoot.exists() && extRoot.canRead()) {
                val standardDirs = listOf(
                    File(extRoot, "Download") to ("التنزيلات" to FileSourceCategory.DEVICE),
                    File(extRoot, "Documents") to ("المستندات" to FileSourceCategory.DEVICE),
                    File(extRoot, "WhatsApp/Media/WhatsApp Documents") to ("واتساب" to FileSourceCategory.WHATSAPP),
                    File(extRoot, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents") to ("واتساب" to FileSourceCategory.WHATSAPP),
                    File(extRoot, "Telegram/Telegram Documents") to ("تيليجرام" to FileSourceCategory.DEVICE),
                    File(extRoot, "Download/Telegram") to ("تيليجرام" to FileSourceCategory.DEVICE),
                    File(extRoot, "DCIM") to ("DCIM" to FileSourceCategory.DEVICE)
                )
                for ((dir, meta) in standardDirs) {
                    if (dir.exists() && dir.isDirectory && dir.canRead()) {
                        scanDirectoryRecursive(dir, maxDepth = 3, maxFiles = 120) { file ->
                            addCandidate(
                                RecentDocument(
                                    id = "fs_${file.absolutePath.hashCode()}",
                                    name = file.name,
                                    uriString = Uri.fromFile(file).toString(),
                                    localPath = file.absolutePath,
                                    type = DocumentType.PDF,
                                    fileSizeBytes = file.length(),
                                    lastOpenedMillis = file.lastModified(),
                                    sourceLabel = meta.first,
                                    category = meta.second
                                )
                            )
                        }
                    }
                }
            }
        }

        // 4. Connected mounted USB volumes (automatic, zero manual search!)
        usbVolumes.forEach { vol ->
            val p = vol.path ?: return@forEach
            val usbDir = File(p)
            if (usbDir.exists() && usbDir.isDirectory && usbDir.canRead()) {
                scanDirectoryRecursive(usbDir, maxDepth = 3, maxFiles = 80) { file ->
                    addCandidate(
                        RecentDocument(
                            id = "usb_${file.absolutePath.hashCode()}",
                            name = file.name,
                            uriString = Uri.fromFile(file).toString(),
                            localPath = file.absolutePath,
                            type = DocumentType.PDF,
                            fileSizeBytes = file.length(),
                            lastOpenedMillis = file.lastModified(),
                            sourceLabel = "USB • ${vol.label}",
                            category = FileSourceCategory.USB
                        )
                    )
                }
            }
        }

        found.values.sortedByDescending { it.lastOpenedMillis }
    }

    private fun classifyPath(pathLower: String): Pair<FileSourceCategory, String> = when {
        pathLower.contains("whatsapp") -> FileSourceCategory.WHATSAPP to "واتساب"
        pathLower.contains("usb") || pathLower.contains("otg") || pathLower.contains("/mnt/media_rw") ->
            FileSourceCategory.USB to "USB"
        pathLower.contains("telegram") -> FileSourceCategory.DEVICE to "تيليجرام"
        pathLower.contains("download") -> FileSourceCategory.DEVICE to "التنزيلات"
        pathLower.contains("documents") -> FileSourceCategory.DEVICE to "المستندات"
        else -> FileSourceCategory.DEVICE to "الجهاز"
    }

    private fun scanDirectoryRecursive(
        dir: File,
        maxDepth: Int,
        maxFiles: Int,
        currentDepth: Int = 0,
        counter: IntArray = intArrayOf(0),
        onPdfFound: (File) -> Unit
    ) {
        if (currentDepth > maxDepth || counter[0] >= maxFiles) return
        val children = try {
            dir.listFiles()
        } catch (_: Exception) {
            null
        } ?: return

        for (child in children) {
            if (counter[0] >= maxFiles) break
            if (child.name.startsWith(".")) continue
            if (child.isDirectory) {
                if (child.name.equals("Android", ignoreCase = true) && currentDepth == 0) continue
                scanDirectoryRecursive(child, maxDepth, maxFiles, currentDepth + 1, counter, onPdfFound)
            } else if (child.isFile && child.name.endsWith(".pdf", ignoreCase = true) && child.length() > 0L) {
                onPdfFound(child)
                counter[0]++
            }
        }
    }
}
