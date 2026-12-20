package com.example.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import com.example.data.DocumentType
import com.example.data.UsbEngineType
import com.example.data.UsbFileEntry
import com.example.data.UsbHardwareInfo
import com.example.data.UsbVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Universal 4-Layer USB Flash Drive Detector & Explorer engineered specifically for HY300A / Android TV projectors.
 * Layer 1 & 3: Direct Raw USB Mass Storage SCSI BOT + FAT32 + exFAT + NTFS Diagnostic Bridge (bypasses Android 9/11 mount bugs)
 * Layer 2: Automatic ACTION_USB_DEVICE_ATTACHED + UsbManager.requestPermission() BroadcastReceiver
 * Layer 4: Parallel Android StorageManager.storageVolumes + direct mount scanner + persisted SAF OpenDocumentTree
 */
class UsbMonitorAndExplorer(private val context: Context) {

    val rawBridge = RawUsbFilesystemBridge(context)
    private var receiver: BroadcastReceiver? = null

    fun registerReceiver(
        onUsbChanged: (attached: Boolean, label: String) -> Unit,
        onPermissionResult: (granted: Boolean, deviceName: String) -> Unit = { _, _ -> }
    ) {
        unregisterReceiver()
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                        val dev = extractUsbDevice(intent)
                        if (dev != null && isMassStorageDevice(dev)) {
                            requestUsbPermission(dev)
                        }
                        onUsbChanged(true, dev?.productName ?: "فلاشة USB")
                    }
                    Intent.ACTION_MEDIA_MOUNTED -> {
                        onUsbChanged(true, "فلاشة USB")
                    }
                    UsbManager.ACTION_USB_DEVICE_DETACHED,
                    Intent.ACTION_MEDIA_UNMOUNTED,
                    Intent.ACTION_MEDIA_EJECT -> {
                        onUsbChanged(false, "فلاشة USB")
                    }
                    ACTION_USB_PERMISSION -> {
                        val dev = extractUsbDevice(intent)
                        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                        onPermissionResult(granted, dev?.productName ?: "فلاشة USB")
                    }
                }
            }
        }
        val usbFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }
        val mediaFilter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(context, r, usbFilter, ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(context, r, mediaFilter, ContextCompat.RECEIVER_EXPORTED)
        receiver = r
    }

    fun unregisterReceiver() {
        receiver?.let {
            try {
                context.unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        receiver = null
    }

    fun requestUsbPermissionByDeviceName(deviceName: String): Boolean {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        val dev = usbManager.deviceList[deviceName] ?: return false
        return requestUsbPermission(dev)
    }

    fun requestUsbPermissionForAllMassStorage(): Int {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return 0
        var requested = 0
        usbManager.deviceList.values.forEach { dev ->
            if (isMassStorageDevice(dev) && !usbManager.hasPermission(dev)) {
                if (requestUsbPermission(dev)) requested++
            }
        }
        return requested
    }

    private fun requestUsbPermission(device: UsbDevice): Boolean {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        if (usbManager.hasPermission(device)) return true
        return try {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pi = PendingIntent.getBroadcast(
                context,
                device.deviceId,
                Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
                flags
            )
            usbManager.requestPermission(device, pi)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun listHardwareUsbDevices(): List<UsbHardwareInfo> {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
        return try {
            usbManager.deviceList.values.map { dev ->
                UsbHardwareInfo(
                    deviceName = dev.deviceName,
                    productName = dev.productName ?: "جهاز USB",
                    manufacturerName = dev.manufacturerName ?: "غير معروف",
                    vendorIdHex = String.format("%04X", dev.vendorId),
                    productIdHex = String.format("%04X", dev.productId),
                    isMassStorage = isMassStorageDevice(dev),
                    hasPermission = usbManager.hasPermission(dev)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Unified 4-layer discovery returning Raw FAT32/exFAT/NTFS drives AND Android StorageManager / SAF volumes.
     */
    suspend fun discoverAllVolumesAndHardware(persistedTrees: List<String>): Pair<List<UsbVolumeInfo>, List<UsbHardwareInfo>> =
        withContext(Dispatchers.IO) {
            val volumes = mutableListOf<UsbVolumeInfo>()
            val hwList = mutableListOf<UsbHardwareInfo>()
            val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager

            // LAYER 1 & 3: Direct Raw USB Mass Storage Driver (FAT32 + exFAT + NTFS diagnostics)
            usbManager?.deviceList?.values?.forEach { dev ->
                val isMass = isMassStorageDevice(dev)
                val hasPerm = usbManager.hasPermission(dev)
                var detectedFs: String? = null
                var capBytes = 0L

                if (isMass) {
                    if (hasPerm) {
                        val probe = rawBridge.probeDevice(dev)
                        if (probe != null) {
                            detectedFs = probe.engineType.arabicBadge
                            capBytes = probe.capacityBytes
                            volumes.add(
                                UsbVolumeInfo(
                                    id = "raw_${dev.deviceName}",
                                    label = probe.volumeLabel,
                                    uuid = "VID:${probe.vendorIdHex} PID:${probe.productIdHex}",
                                    state = if (probe.engineType == UsbEngineType.RAW_NTFS_DIAG) "ntfs_diag" else "raw_ready",
                                    path = dev.deviceName,
                                    totalBytes = probe.capacityBytes,
                                    freeBytes = 0L,
                                    isRemovable = true,
                                    engineType = probe.engineType,
                                    rawDeviceName = dev.deviceName,
                                    partitionStartLba = probe.partitionStartLba,
                                    fsSummary = probe.fsSummary,
                                    needsPermission = false
                                )
                            )
                        }
                    } else {
                        volumes.add(
                            UsbVolumeInfo(
                                id = "raw_perm_${dev.deviceName}",
                                label = dev.productName ?: "فلاشة USB (بحاجة لإذن قراءة مباشر)",
                                uuid = String.format("VID:%04X PID:%04X", dev.vendorId, dev.productId),
                                state = "needs_permission",
                                path = dev.deviceName,
                                totalBytes = 0L,
                                freeBytes = 0L,
                                isRemovable = true,
                                engineType = UsbEngineType.RAW_FAT32,
                                rawDeviceName = dev.deviceName,
                                fsSummary = "اضغط (منح إذن USB المباشر) لقراءة الفلاشة فوراً حتى لو لم يركّبها أندرويد",
                                needsPermission = true
                            )
                        )
                    }
                }

                hwList.add(
                    UsbHardwareInfo(
                        deviceName = dev.deviceName,
                        productName = dev.productName ?: "جهاز USB",
                        manufacturerName = dev.manufacturerName ?: "غير معروف",
                        vendorIdHex = String.format("%04X", dev.vendorId),
                        productIdHex = String.format("%04X", dev.productId),
                        isMassStorage = isMass,
                        hasPermission = hasPerm,
                        detectedFs = detectedFs,
                        capacityBytes = capBytes
                    )
                )
            }

            // LAYER 4: Android StorageManager.storageVolumes + direct mount paths + SAF persisted trees
            volumes.addAll(listAndroidStorageVolumes(persistedTrees))
            volumes to hwList
        }

    fun listAndroidStorageVolumes(persistedTrees: List<String>): List<UsbVolumeInfo> {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
        val volumes = mutableListOf<UsbVolumeInfo>()

        sm.storageVolumes.forEachIndexed { idx, vol ->
            if (!vol.isRemovable) return@forEachIndexed
            val dir: File? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) vol.directory else null
            val path = dir?.absolutePath ?: vol.uuid?.let { "/storage/$it" }
            val matchedTree = persistedTrees.firstOrNull { tree ->
                val uuid = vol.uuid
                uuid != null && tree.contains(uuid, ignoreCase = true)
            }
            val directReadable = path != null && runCatching {
                val f = File(path)
                f.exists() && f.isDirectory && f.canRead() && f.listFiles() != null
            }.getOrDefault(false)
            // Skip phantom/unreadable Android OS mounts on HY300A so our direct libaums/raw USB driver takes priority!
            if (!directReadable && matchedTree == null) return@forEachIndexed
            val (total, free) = statPath(path)
            volumes.add(
                UsbVolumeInfo(
                    id = vol.uuid ?: "vol_$idx",
                    label = vol.getDescription(context).ifBlank { "فلاشة USB" },
                    uuid = vol.uuid,
                    state = vol.state,
                    path = path,
                    totalBytes = total,
                    freeBytes = free,
                    isRemovable = true,
                    persistedTreeUri = matchedTree,
                    engineType = UsbEngineType.ANDROID_SAF,
                    fsSummary = "مثبّتة عبر نظام أندرويد"
                )
            )
        }

        val probeRoots = listOf("/storage", "/mnt/media_rw", "/mnt/usb", "/mnt/usb_storage", "/mnt/udisk")
        val existingPaths = volumes.mapNotNull { it.path }.toSet()
        probeRoots.forEach { rootPath ->
            val root = File(rootPath)
            if (root.exists() && root.isDirectory) {
                val candidates = if (rootPath == "/storage" || rootPath == "/mnt/media_rw") {
                    root.listFiles()?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" }.orEmpty()
                } else {
                    listOf(root)
                }
                candidates.forEach { dir ->
                    if (dir.absolutePath !in existingPaths && dir.canRead()) {
                        val (total, free) = statPath(dir.absolutePath)
                        volumes.add(
                            UsbVolumeInfo(
                                id = "probe_${dir.name}",
                                label = "USB (${dir.name})",
                                uuid = dir.name,
                                state = "mounted",
                                path = dir.absolutePath,
                                totalBytes = total,
                                freeBytes = free,
                                isRemovable = true,
                                persistedTreeUri = persistedTrees.firstOrNull { it.contains(dir.name, true) },
                                engineType = UsbEngineType.ANDROID_SAF,
                                fsSummary = "مسار نظام مباشر: ${dir.absolutePath}"
                            )
                        )
                    }
                }
            }
        }
        return volumes
    }

    fun buildOpenDocumentTreeIntentForVolume(volumeUuid: String?): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && volumeUuid != null) {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            val match: StorageVolume? = sm?.storageVolumes?.firstOrNull { it.uuid == volumeUuid }
            if (match != null) {
                return match.createOpenDocumentTreeIntent()
            }
        }
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
    }

    suspend fun listFilesInDirectPath(path: String): List<UsbFileEntry> = withContext(Dispatchers.IO) {
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return@withContext emptyList()
        dir.listFiles().orEmpty()
            .filter { !it.name.startsWith(".") }
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            .map { file ->
                UsbFileEntry(
                    name = file.name,
                    uriString = Uri.fromFile(file).toString(),
                    localPath = file.absolutePath,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isDirectory) 0L else file.length(),
                    mimeType = null,
                    docType = if (file.isDirectory) null else inferDocType(file.name, null),
                    engineType = UsbEngineType.ANDROID_SAF
                )
            }
    }

    suspend fun listFilesInSafTree(treeUriString: String, folderDocumentId: String? = null): List<UsbFileEntry> =
        withContext(Dispatchers.IO) {
            try {
                val treeUri = Uri.parse(treeUriString)
                val docId = folderDocumentId ?: DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                )
                val results = mutableListOf<UsbFileEntry>()
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext()) {
                        val childDocId = cursor.getString(idIdx) ?: continue
                        val name = cursor.getString(nameIdx) ?: "ملف"
                        if (name.startsWith(".")) continue
                        val mime = cursor.getString(mimeIdx)
                        val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                        val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                        results.add(
                            UsbFileEntry(
                                name = name,
                                uriString = childUri.toString(),
                                localPath = null,
                                isDirectory = isDir,
                                sizeBytes = size,
                                mimeType = mime,
                                docType = if (isDir) null else inferDocType(name, mime),
                                engineType = UsbEngineType.ANDROID_SAF
                            )
                        )
                    }
                }
                results.sortedWith(compareByDescending<UsbFileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
            } catch (_: Exception) {
                emptyList()
            }
        }

    suspend fun streamRawEntryToCache(entry: UsbFileEntry): Result<File> = withContext(Dispatchers.IO) {
        val cacheDir = File(context.cacheDir, "raw_usb_stream").apply { mkdirs() }
        val safeName = entry.name.replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF -]"), "_")
        val dest = File(cacheDir, "${entry.rawCluster}_$safeName")
        if (dest.exists() && dest.length() == entry.sizeBytes && entry.sizeBytes > 0L) {
            return@withContext Result.success(dest)
        }
        rawBridge.streamFileToLocal(entry, dest)
    }

    suspend fun copyEntryToInternalStorage(entry: UsbFileEntry): Result<File> = withContext(Dispatchers.IO) {
        try {
            val destDir = File(context.filesDir, "usb_imports").apply { mkdirs() }
            val safeName = entry.name.replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF -]"), "_")
            val destFile = File(destDir, safeName)

            if (entry.rawDeviceName != null) {
                return@withContext rawBridge.streamFileToLocal(entry, destFile)
            }

            val input = if (!entry.localPath.isNullOrBlank() && File(entry.localPath).exists()) {
                File(entry.localPath).inputStream()
            } else {
                context.contentResolver.openInputStream(Uri.parse(entry.uriString))
            } ?: return@withContext Result.failure(IllegalStateException("تعذر قراءة الملف من الفلاشة"))

            input.use { ins ->
                FileOutputStream(destFile).use { fos ->
                    ins.copyTo(fos, 64 * 1024)
                }
            }
            Result.success(destFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun isMassStorageDevice(dev: UsbDevice): Boolean {
        if (dev.deviceClass == UsbConstants.USB_CLASS_MASS_STORAGE) return true
        for (i in 0 until dev.interfaceCount) {
            if (dev.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE) return true
        }
        return false
    }

    @Suppress("DEPRECATION")
    private fun extractUsbDevice(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    private fun statPath(path: String?): Pair<Long, Long> {
        if (path.isNullOrBlank()) return 0L to 0L
        return try {
            val sf = StatFs(path)
            sf.totalBytes to sf.availableBytes
        } catch (_: Exception) {
            0L to 0L
        }
    }

    companion object {
        const val ACTION_USB_PERMISSION = "com.pdfpro.projector.USB_PERMISSION"

        fun inferDocType(name: String, mime: String?): DocumentType? {
            val lower = name.lowercase()
            return when {
                lower.endsWith(".pdf") || mime == "application/pdf" -> DocumentType.PDF
                lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                    lower.endsWith(".webp") || lower.endsWith(".bmp") || mime?.startsWith("image/") == true -> DocumentType.IMAGE
                lower.endsWith(".txt") || lower.endsWith(".md") || mime?.startsWith("text/") == true -> DocumentType.TEXT
                lower.endsWith(".pptx") || lower.endsWith(".ppt") || lower.endsWith(".docx") || lower.endsWith(".doc") -> DocumentType.OFFICE
                else -> null
            }
        }
    }
}
