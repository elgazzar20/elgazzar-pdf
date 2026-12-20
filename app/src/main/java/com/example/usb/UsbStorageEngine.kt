package com.example.usb

import android.content.Context
import com.example.data.UsbEngineType
import com.example.data.UsbFileEntry
import com.example.data.UsbHardwareInfo
import com.example.data.UsbVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Phase 4 Unified USB Storage Engine:
 * Priority order (Task 4.1):
 * 1) Android System Mount (`StorageManager` / `/mnt/media_rw` / persisted SAF) if OS already mounted it.
 * 2) `LibaumsBackend` (`libaums` + JNode `java-fs`: FAT32 R/W + exFAT Read-Only + **NTFS Read-Only**!).
 * 3) `RawUsbFilesystemBridge` (pure-Kotlin SCSI BOT fallback for FAT32 / exFAT if `libaums` declines a drive).
 */
class UsbStorageEngine(
    private val context: Context,
    val legacyExplorer: UsbMonitorAndExplorer = UsbMonitorAndExplorer(context)
) {
    val libaumsBackend = LibaumsBackend(context)

    suspend fun discoverAllVolumes(persistedTrees: List<String>): Pair<List<UsbVolumeInfo>, List<UsbHardwareInfo>> =
        withContext(Dispatchers.IO) {
            // 1. Check OS-mounted volumes first
            val osVolumes = legacyExplorer.listAndroidStorageVolumes(persistedTrees)

            // 2. Mount via libaums + java-fs (gives us real NTFS read-only + exFAT + FAT32!)
            val libaumsVolumes = runCatching { libaumsBackend.probeAndMountAll() }.getOrDefault(emptyList())

            // 3. Hardware list & raw fallback only for USB devices NOT already mounted by libaums or OS
            val (rawAndSaf, hwList) = if (libaumsVolumes.isEmpty()) {
                legacyExplorer.discoverAllVolumesAndHardware(persistedTrees)
            } else {
                val hw = legacyExplorer.listHardwareUsbDevices().map { item ->
                    val match = libaumsVolumes.firstOrNull { it.rawDeviceName?.startsWith(item.deviceName) == true }
                    if (match != null) {
                        item.copy(
                            hasPermission = true,
                            detectedFs = match.engineType.arabicBadge,
                            capacityBytes = match.totalBytes
                        )
                    } else {
                        item
                    }
                }
                emptyList<UsbVolumeInfo>() to hw
            }

            val combined = buildList {
                addAll(libaumsVolumes)
                addAll(osVolumes)
                rawAndSaf.filter { v ->
                    v.engineType != UsbEngineType.ANDROID_SAF &&
                        libaumsVolumes.none { lv -> lv.rawDeviceName?.startsWith(v.rawDeviceName ?: "___") == true }
                }.forEach { add(it) }
            }
            combined to hwList
        }

    suspend fun browseVolumeRoot(volume: UsbVolumeInfo): List<UsbFileEntry> = withContext(Dispatchers.IO) {
        when {
            volume.id.startsWith("libaums_") && volume.rawDeviceName != null -> {
                libaumsBackend.listDirectory(volume.rawDeviceName, "/")
            }
            volume.rawDeviceName != null && volume.engineType in setOf(UsbEngineType.RAW_FAT32, UsbEngineType.RAW_EXFAT) -> {
                legacyExplorer.rawBridge.listDirectory(volume.rawDeviceName, null)
            }
            !volume.path.isNullOrBlank() && File(volume.path).canRead() -> {
                legacyExplorer.listFilesInDirectPath(volume.path)
            }
            !volume.persistedTreeUri.isNullOrBlank() -> {
                legacyExplorer.listFilesInSafTree(volume.persistedTreeUri, null)
            }
            else -> emptyList()
        }
    }

    suspend fun browseChildFolder(entry: UsbFileEntry): List<UsbFileEntry> = withContext(Dispatchers.IO) {
        when {
            entry.uriString.startsWith("libaums://") && entry.rawDeviceName != null -> {
                libaumsBackend.listDirectory(entry.rawDeviceName, entry.localPath ?: "/")
            }
            entry.rawDeviceName != null -> {
                legacyExplorer.rawBridge.listDirectory(entry.rawDeviceName, entry.rawCluster)
            }
            !entry.localPath.isNullOrBlank() -> {
                legacyExplorer.listFilesInDirectPath(entry.localPath)
            }
            else -> emptyList()
        }
    }

    suspend fun streamEntryToCache(
        entry: UsbFileEntry,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        if (entry.uriString.startsWith("libaums://") && entry.rawDeviceName != null) {
            val cacheDir = File(context.cacheDir, "usb_raw_stream").apply { mkdirs() }
            val safeName = entry.name.replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF -]"), "_")
            val dest = File(cacheDir, "lib_${safeName.hashCode()}_$safeName")
            if (dest.exists() && dest.length() == entry.sizeBytes && entry.sizeBytes > 0L) {
                return@withContext Result.success(dest)
            }
            return@withContext libaumsBackend.streamToFile(
                mountKey = entry.rawDeviceName,
                relativePath = entry.localPath ?: "/${entry.name}",
                destFile = dest,
                onProgress = onProgress
            )
        }
        legacyExplorer.streamRawEntryToCache(entry)
    }

    suspend fun copyEntryToInternalStorage(entry: UsbFileEntry): Result<File> = withContext(Dispatchers.IO) {
        if (entry.uriString.startsWith("libaums://") && entry.rawDeviceName != null) {
            val destDir = File(context.filesDir, "usb_imports").apply { mkdirs() }
            val safeName = entry.name.replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF -]"), "_")
            val destFile = File(destDir, safeName)
            return@withContext libaumsBackend.streamToFile(
                mountKey = entry.rawDeviceName,
                relativePath = entry.localPath ?: "/${entry.name}",
                destFile = destFile
            )
        }
        legacyExplorer.copyEntryToInternalStorage(entry)
    }

    suspend fun safeEjectAll() {
        libaumsBackend.safeEjectAll()
    }
}
