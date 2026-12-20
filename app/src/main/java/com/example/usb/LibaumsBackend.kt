package com.example.usb

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.util.Log
import com.example.data.DocumentType
import com.example.data.UsbEngineType
import com.example.data.UsbFileEntry
import com.example.data.UsbVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.jahnen.libaums.core.UsbMassStorageDevice
import me.jahnen.libaums.core.fs.FileSystem
import me.jahnen.libaums.core.fs.FileSystemFactory
import me.jahnen.libaums.core.fs.UsbFile
import me.jahnen.libaums.core.fs.UsbFileInputStream
import me.jahnen.libaums.core.fs.UsbFileOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Phase 4: libaums + JNode java-fs User-Space USB Mass Storage Backend.
 * - Supports FAT12/FAT16/FAT32 (read & write) via libaums core.
 * - Supports NTFS & exFAT (read-only) via JavaFsFileSystemCreator (JNode drivers) without root!
 * - Streams large PDFs in 64 KB chunks so HY300A's 1 GB RAM stays well below budget.
 */
class LibaumsBackend(private val context: Context) {

    private val mutex = Mutex()

    private data class MountedPartition(
        val massDevice: UsbMassStorageDevice,
        val fs: FileSystem,
        val partitionIndex: Int,
        val isReadOnly: Boolean,
        val fsTypeLabel: String,
        val volumeInfo: UsbVolumeInfo
    )

    private val activeMounts = LinkedHashMap<String, MountedPartition>()

    @Volatile
    var lastMountError: String? = null
        private set

    init {
        runCatching {
            FileSystemFactory.registerFileSystem(JNodeFsBridgeCreator())
        }.onFailure {
            Log.w("LibaumsBackend", "JNodeFs registration note: ${it.message}")
        }
    }

    suspend fun probeAndMountAll(): List<UsbVolumeInfo> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return@withLock emptyList()
            val results = mutableListOf<UsbVolumeInfo>()
            val devices = runCatching { UsbMassStorageDevice.getMassStorageDevices(context) }.getOrDefault(emptyArray())

            // Clean detached mounts
            val liveNames = devices.map { it.usbDevice.deviceName }.toSet()
            val staleKeys = activeMounts.keys.filter { key -> liveNames.none { key.startsWith(it) } }
            staleKeys.forEach { k ->
                runCatching { activeMounts.remove(k)?.massDevice?.close() }
            }

            for (massDev in devices) {
                val usbDev: UsbDevice = massDev.usbDevice
                if (!usbManager.hasPermission(usbDev)) continue

                // CRITICAL: Reuse already-mounted partitions instead of calling massDev.init() again!
                // Re-initializing an already-claimed USB Mass Storage interface on HY300A (Android 9/11)
                // causes claimInterface / SCSI reset failure and kills the active drive.
                val existingForDevice = activeMounts.entries
                    .filter { it.key.startsWith("${usbDev.deviceName}#") }
                    .map { it.value.volumeInfo }
                if (existingForDevice.isNotEmpty()) {
                    results.addAll(existingForDevice)
                    continue
                }

                var mountedOk = false
                var lastErr: Exception? = null
                for (attempt in 0..1) {
                    try {
                        massDev.init()
                        val partitions = massDev.partitions
                        if (partitions.isEmpty()) {
                            runCatching { massDev.close() }
                            lastErr = IllegalStateException("لم يُعثر على أقسام صالحة على الفلاشة")
                            break
                        }
                        partitions.forEachIndexed { pIdx, part ->
                            val fs = part.fileSystem
                            val key = "${usbDev.deviceName}#p$pIdx"
                            val fsClassName = fs.javaClass.simpleName.lowercase(Locale.US)
                            val isNtfs = (fs is JNodeUsbFileSystemAdapter && fs.isNtfs) ||
                                fsClassName.contains("ntfs") || fs.volumeLabel.contains("NTFS", true)
                            val isExfat = (fs is JNodeUsbFileSystemAdapter && !fs.isNtfs) ||
                                fsClassName.contains("exfat")
                            val isFat = !isNtfs && !isExfat

                            val engineType = when {
                                isNtfs -> UsbEngineType.LIBAUMS_NTFS_RO
                                isExfat -> UsbEngineType.RAW_EXFAT
                                else -> UsbEngineType.RAW_FAT32
                            }
                            val fsLabel = when {
                                isNtfs -> "NTFS مباشر (قراءة فقط)"
                                isExfat -> "exFAT مباشر (قراءة فقط)"
                                else -> "FAT32 مباشر (قراءة وكتابة)"
                            }

                            val cap = runCatching { fs.capacity }.getOrDefault(0L)
                            val free = runCatching { fs.freeSpace }.getOrDefault(0L)
                            val label = runCatching { fs.volumeLabel }.getOrNull()
                                ?.takeIf { it.isNotBlank() }
                                ?: usbDev.productName
                                ?: "فلاشة USB"

                            val volInfo = UsbVolumeInfo(
                                id = "libaums_$key",
                                label = label,
                                uuid = String.format("VID:%04X PID:%04X", usbDev.vendorId, usbDev.productId),
                                state = "mounted",
                                path = "libaums://$key/",
                                totalBytes = cap,
                                freeBytes = free,
                                isRemovable = true,
                                engineType = engineType,
                                rawDeviceName = key,
                                fsSummary = fsLabel,
                                needsPermission = false
                            )

                            activeMounts[key] = MountedPartition(
                                massDevice = massDev,
                                fs = fs,
                                partitionIndex = pIdx,
                                isReadOnly = !isFat,
                                fsTypeLabel = fsLabel,
                                volumeInfo = volInfo
                            )
                            results.add(volInfo)
                        }
                        mountedOk = true
                        lastMountError = null
                        break
                    } catch (e: Exception) {
                        lastErr = e
                        runCatching { massDev.close() }
                        if (attempt == 0) {
                            kotlinx.coroutines.delay(350L)
                        }
                    }
                }
                if (!mountedOk && lastErr != null) {
                    lastMountError = lastErr.message
                    Log.w("LibaumsBackend", "Mount failed on ${usbDev.deviceName}: ${lastErr.message}")
                }
            }
            results
        }
    }

    suspend fun listDirectory(mountKey: String, relativePath: String = "/"): List<UsbFileEntry> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val mounted = activeMounts[mountKey] ?: return@withLock emptyList()
                try {
                    val targetDir = resolveUsbFile(mounted.fs.rootDirectory, relativePath) ?: return@withLock emptyList()
                    if (!targetDir.isDirectory) return@withLock emptyList()
                    val engine = when {
                        mounted.fsTypeLabel.startsWith("NTFS") -> UsbEngineType.LIBAUMS_NTFS_RO
                        mounted.fsTypeLabel.startsWith("exFAT") -> UsbEngineType.RAW_EXFAT
                        else -> UsbEngineType.RAW_FAT32
                    }
                    targetDir.listFiles()
                        .filter { !it.name.startsWith(".") && !it.name.equals("System Volume Information", true) }
                        .sortedWith(compareByDescending<UsbFile> { it.isDirectory }.thenBy { it.name.lowercase() })
                        .map { f ->
                            val cleanParent = relativePath.trimEnd('/')
                            val childPath = "$cleanParent/${f.name}"
                            val len = if (f.isDirectory) 0L else runCatching { f.length }.getOrDefault(0L)
                            UsbFileEntry(
                                name = f.name,
                                uriString = "libaums://$mountKey$childPath",
                                localPath = childPath,
                                isDirectory = f.isDirectory,
                                sizeBytes = len,
                                mimeType = null,
                                docType = if (f.isDirectory) null else inferDocType(f.name),
                                rawDeviceName = mountKey,
                                engineType = engine
                            )
                        }
                } catch (e: Exception) {
                    Log.w("LibaumsBackend", "listDirectory failed ($mountKey, $relativePath): ${e.message}")
                    emptyList()
                }
            }
        }

    suspend fun streamToFile(
        mountKey: String,
        relativePath: String,
        destFile: File,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val mounted = activeMounts[mountKey]
                ?: return@withLock Result.failure(IllegalStateException("الفلاشة غير متصلة حالياً"))
            try {
                val target = resolveUsbFile(mounted.fs.rootDirectory, relativePath)
                    ?: return@withLock Result.failure(IllegalArgumentException("الملف غير موجود على الفلاشة"))
                if (target.isDirectory) {
                    return@withLock Result.failure(IllegalArgumentException("لا يمكن فتح مجلد كملف"))
                }
                val total = runCatching { target.length }.getOrDefault(0L)
                destFile.parentFile?.mkdirs()
                val chunkSize = mounted.fs.chunkSize.coerceIn(16 * 1024, 64 * 1024)
                val buf = ByteArray(chunkSize)
                var copied = 0L
                UsbFileInputStream(target).use { ins ->
                    FileOutputStream(destFile).use { fos ->
                        while (true) {
                            val r = ins.read(buf)
                            if (r <= 0) break
                            fos.write(buf, 0, r)
                            copied += r
                            onProgress(copied, total)
                        }
                        fos.fd.sync()
                    }
                }
                Result.success(destFile)
            } catch (e: Exception) {
                runCatching { destFile.delete() }
                Result.failure(e)
            }
        }
    }

    /**
     * Writes an exported/annotated PDF directly back onto a writable FAT32 USB flash drive (Task 4.5).
     */
    suspend fun writeFileToFat32Usb(mountKey: String, fileName: String, sourceFile: File): Result<String> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val mounted = activeMounts[mountKey]
                    ?: return@withLock Result.failure(IllegalStateException("الفلاشة غير متصلة"))
                if (mounted.isReadOnly) {
                    return@withLock Result.failure(
                        UnsupportedOperationException("هذه الفلاشة (${mounted.fsTypeLabel}) تدعم القراءة فقط — احفظ على الجهاز أو استخدم فلاشة FAT32")
                    )
                }
                try {
                    val root = mounted.fs.rootDirectory
                    val safeName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    root.search(safeName)?.let { existing ->
                        if (!existing.isDirectory) runCatching { existing.delete() }
                    }
                    val created = root.createFile(safeName)
                    val buf = ByteArray(64 * 1024)
                    sourceFile.inputStream().use { ins ->
                        UsbFileOutputStream(created).use { out ->
                            while (true) {
                                val r = ins.read(buf)
                                if (r <= 0) break
                                out.write(buf, 0, r)
                            }
                            out.flush()
                        }
                    }
                    Result.success(safeName)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

    suspend fun safeEjectAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            activeMounts.values.map { it.massDevice }.distinct().forEach { dev ->
                runCatching { dev.close() }
            }
            activeMounts.clear()
        }
    }

    private fun resolveUsbFile(root: UsbFile, relativePath: String): UsbFile? {
        val parts = relativePath.trim('/').split('/').filter { it.isNotBlank() }
        var cur: UsbFile = root
        for (segment in parts) {
            cur = cur.listFiles().firstOrNull { it.name == segment } ?: return null
        }
        return cur
    }

    private fun inferDocType(name: String): DocumentType {
        val lower = name.lowercase(Locale.US)
        return when {
            lower.endsWith(".pdf") -> DocumentType.PDF
            lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                lower.endsWith(".webp") || lower.endsWith(".bmp") -> DocumentType.IMAGE
            lower.endsWith(".txt") || lower.endsWith(".md") -> DocumentType.TEXT
            else -> DocumentType.OFFICE
        }
    }
}
