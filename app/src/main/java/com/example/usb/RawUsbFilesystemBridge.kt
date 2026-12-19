package com.example.usb

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.util.Log
import com.example.data.UsbEngineType
import com.example.data.UsbFileEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-Kotlin Raw USB Mass Storage Driver (SCSI Bulk-Only Transport + MBR/GPT + FAT32 + exFAT + NTFS Detector).
 * Engineered for HY300A / Allwinner H713 smart projectors where Android 9/11 often fails to mount
 * 16GB/32GB/64GB FAT32 or exFAT USB flash drives.
 *
 * Uses zero-copy 64 KB chunked reads directly over Android's official UsbManager API (no root, no external bloat).
 */
class RawUsbFilesystemBridge(private val context: Context) {

    data class RawVolumeProbe(
        val deviceName: String,
        val vendorName: String,
        val productName: String,
        val vendorIdHex: String,
        val productIdHex: String,
        val capacityBytes: Long,
        val blockSize: Int,
        val partitionStartLba: Long,
        val engineType: UsbEngineType,
        val volumeLabel: String,
        val fsSummary: String,
        val rootCluster: Long
    )

    private val usbMutex = Mutex()
    private val cbwTagGen = AtomicInteger(1)

    // Active mounted geometry cache per deviceName
    private val mountedGeometries = mutableMapOf<String, FsGeometry>()

    private sealed class FsGeometry {
        abstract val deviceName: String
        abstract val blockSize: Int
        abstract val partitionStartLba: Long
        abstract val volumeLabel: String
        abstract val capacityBytes: Long

        data class Fat32(
            override val deviceName: String,
            override val blockSize: Int,
            override val partitionStartLba: Long,
            override val volumeLabel: String,
            override val capacityBytes: Long,
            val bytesPerSector: Int,
            val sectorsPerCluster: Int,
            val reservedSectors: Int,
            val numFats: Int,
            val fatSizeSectors: Long,
            val rootCluster: Long
        ) : FsGeometry() {
            val fatStartLba: Long get() = partitionStartLba + reservedSectors.toLong()
            val dataStartLba: Long get() = fatStartLba + numFats.toLong() * fatSizeSectors
            val clusterSizeBytes: Int get() = bytesPerSector * sectorsPerCluster
            fun clusterToLba(cluster: Long): Long = dataStartLba + (cluster - 2L) * sectorsPerCluster.toLong()
        }

        data class ExFat(
            override val deviceName: String,
            override val blockSize: Int,
            override val partitionStartLba: Long,
            override val volumeLabel: String,
            override val capacityBytes: Long,
            val bytesPerSector: Int,
            val sectorsPerCluster: Int,
            val fatOffsetSectors: Long,
            val fatLengthSectors: Long,
            val clusterHeapOffsetSectors: Long,
            val clusterCount: Long,
            val rootCluster: Long
        ) : FsGeometry() {
            val fatStartLba: Long get() = partitionStartLba + fatOffsetSectors
            val clusterHeapStartLba: Long get() = partitionStartLba + clusterHeapOffsetSectors
            val clusterSizeBytes: Int get() = bytesPerSector * sectorsPerCluster
            fun clusterToLba(cluster: Long): Long = clusterHeapStartLba + (cluster - 2L) * sectorsPerCluster.toLong()
        }

        data class NtfsOnly(
            override val deviceName: String,
            override val blockSize: Int,
            override val partitionStartLba: Long,
            override val volumeLabel: String,
            override val capacityBytes: Long,
            val bytesPerSector: Int,
            val sectorsPerCluster: Int
        ) : FsGeometry()
    }

    /**
     * Probes a connected USB Mass Storage device that already has UsbManager permission granted.
     * Parses MBR/GPT partition table and detects FAT32, exFAT, or NTFS.
     */
    suspend fun probeDevice(device: UsbDevice): RawVolumeProbe? = withContext(Dispatchers.IO) {
        usbMutex.withLock {
            val session = openScsiSession(device) ?: return@withLock null
            try {
                // Spin up & clear UNIT ATTENTION (common on real 16GB/64GB flash drives on first probe)
                session.waitUntilUnitReady(maxAttempts = 6)

                val (totalBlocks, blockSize) = session.readCapacity10() ?: (0L to 512)
                val safeBlockSize = if (blockSize in 512..4096 && (blockSize and (blockSize - 1)) == 0) blockSize else 512
                val totalBytes = if (totalBlocks > 0L) totalBlocks * safeBlockSize.toLong() else 0L

                val sector0 = session.readSectors(0L, 1, safeBlockSize) ?: return@withLock null
                val partitionLba = detectFirstPartitionLba(session, sector0, safeBlockSize)
                val bootSector = if (partitionLba == 0L) {
                    sector0
                } else {
                    session.readSectors(partitionLba, 1, safeBlockSize) ?: return@withLock null
                }

                val geom = parseBootSector(
                    deviceName = device.deviceName,
                    boot = bootSector,
                    blockSize = safeBlockSize,
                    partitionStartLba = partitionLba,
                    capacityBytes = totalBytes
                ) ?: return@withLock null

                mountedGeometries[device.deviceName] = geom

                val (engineType, summary, rootCluster) = when (geom) {
                    is FsGeometry.Fat32 -> Triple(
                        UsbEngineType.RAW_FAT32,
                        "FAT32 مباشر • عنقود ${geom.clusterSizeBytes / 1024}KB • LBA $partitionLba",
                        geom.rootCluster
                    )
                    is FsGeometry.ExFat -> Triple(
                        UsbEngineType.RAW_EXFAT,
                        "exFAT مباشر (قراءة فقط) • عنقود ${geom.clusterSizeBytes / 1024}KB • LBA $partitionLba",
                        geom.rootCluster
                    )
                    is FsGeometry.NtfsOnly -> Triple(
                        UsbEngineType.RAW_NTFS_DIAG,
                        "تم اكتشاف الفلاشة (NTFS) — استخدم SAF أو هيّئها FAT32/exFAT للتوافق الكامل",
                        0L
                    )
                }

                RawVolumeProbe(
                    deviceName = device.deviceName,
                    vendorName = device.manufacturerName ?: "USB",
                    productName = device.productName ?: "فلاشة USB",
                    vendorIdHex = String.format("%04X", device.vendorId),
                    productIdHex = String.format("%04X", device.productId),
                    capacityBytes = totalBytes,
                    blockSize = safeBlockSize,
                    partitionStartLba = partitionLba,
                    engineType = engineType,
                    volumeLabel = geom.volumeLabel.ifBlank { device.productName ?: "فلاشة USB" },
                    fsSummary = summary,
                    rootCluster = rootCluster
                )
            } catch (e: Exception) {
                Log.w("RawUsbBridge", "Probe failed for ${device.deviceName}: ${e.message}")
                null
            } finally {
                session.close()
            }
        }
    }

    /**
     * Lists files and directories inside a FAT32 or exFAT cluster on a raw USB mass storage drive.
     */
    suspend fun listDirectory(deviceName: String, dirCluster: Long? = null): List<UsbFileEntry> = withContext(Dispatchers.IO) {
        usbMutex.withLock {
            val geom = mountedGeometries[deviceName] ?: return@withLock emptyList()
            val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return@withLock emptyList()
            val device = usbManager.deviceList[deviceName] ?: return@withLock emptyList()
            if (!usbManager.hasPermission(device)) return@withLock emptyList()

            val session = openScsiSession(device) ?: return@withLock emptyList()
            try {
                session.waitUntilUnitReady(maxAttempts = 3)
                when (geom) {
                    is FsGeometry.Fat32 -> readFat32Directory(session, geom, dirCluster ?: geom.rootCluster)
                    is FsGeometry.ExFat -> readExFatDirectory(session, geom, dirCluster ?: geom.rootCluster)
                    is FsGeometry.NtfsOnly -> emptyList()
                }
            } catch (e: Exception) {
                Log.w("RawUsbBridge", "listDirectory error: ${e.message}")
                emptyList()
            } finally {
                session.close()
            }
        }
    }

    /**
     * Streams a file from raw FAT32 or exFAT USB storage directly into app cache / internal storage
     * in bounded 64 KB chunks so large 100 MB PDFs open on 1 GB RAM HY300A with zero OOM.
     */
    suspend fun streamFileToLocal(entry: UsbFileEntry, destFile: File): Result<File> = withContext(Dispatchers.IO) {
        usbMutex.withLock {
            val devName = entry.rawDeviceName ?: return@withLock Result.failure(IllegalArgumentException("لا يوجد مسار جهاز USB"))
            val geom = mountedGeometries[devName] ?: return@withLock Result.failure(IllegalStateException("لم يتم تهيئة قسم الفلاشة"))
            val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
                ?: return@withLock Result.failure(IllegalStateException("خدمة USB غير متوفرة"))
            val device = usbManager.deviceList[devName]
                ?: return@withLock Result.failure(IllegalStateException("تم فصل فلاشة USB"))
            if (!usbManager.hasPermission(device)) {
                return@withLock Result.failure(SecurityException("يرجى منح إذن الوصول إلى فلاشة USB"))
            }

            val session = openScsiSession(device)
                ?: return@withLock Result.failure(IllegalStateException("تعذر فتح قناة SCSI مع الفلاشة"))
            try {
                session.waitUntilUnitReady(maxAttempts = 3)
                destFile.parentFile?.mkdirs()
                when (geom) {
                    is FsGeometry.Fat32 -> streamFat32File(session, geom, entry.rawCluster, entry.sizeBytes, destFile)
                    is FsGeometry.ExFat -> streamExFatFile(session, geom, entry.rawCluster, entry.sizeBytes, entry.rawNoFatChain, destFile)
                    is FsGeometry.NtfsOnly -> return@withLock Result.failure(UnsupportedOperationException("نظام NTFS يتطلب فتح الفلاشة عبر SAF أو تهيئتها FAT32/exFAT"))
                }
                Result.success(destFile)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                session.close()
            }
        }
    }

    // =========================================================================
    // Partition Table (MBR & GPT) + Boot Sector Detection
    // =========================================================================

    private fun detectFirstPartitionLba(session: ScsiBotSession, sector0: ByteArray, blockSize: Int): Long {
        // Check if sector 0 is already a superfloppy VBR (EXFAT / NTFS / FAT32)
        val oem0 = String(sector0, 3, 8, Charsets.US_ASCII)
        if (oem0.startsWith("EXFAT") || oem0.startsWith("NTFS") || isFat32BootSector(sector0)) {
            return 0L
        }
        // Check MBR signature 0x55AA
        if (sector0.size >= 512 && (sector0[510].toInt() and 0xFF) == 0x55 && (sector0[511].toInt() and 0xFF) == 0xAA) {
            var isGptProtective = false
            for (i in 0 until 4) {
                val off = 446 + i * 16
                val partType = sector0[off + 4].toInt() and 0xFF
                val startLba = le32(sector0, off + 8)
                val sizeLba = le32(sector0, off + 12)
                if (partType == 0xEE) {
                    isGptProtective = true
                } else if (partType != 0x00 && startLba > 0L && sizeLba > 0L) {
                    return startLba
                }
            }
            if (isGptProtective) {
                val gptHeader = session.readSectors(1L, 1, blockSize)
                if (gptHeader != null && gptHeader.size >= 92 && String(gptHeader, 0, 8, Charsets.US_ASCII) == "EFI PART") {
                    val entriesLba = le64(gptHeader, 72)
                    val entrySize = le32(gptHeader, 84).toInt().coerceAtLeast(128)
                    val partSector = session.readSectors(entriesLba, 1, blockSize)
                    if (partSector != null && partSector.size >= entrySize) {
                        val firstLba = le64(partSector, 32)
                        if (firstLba > 0L) return firstLba
                    }
                }
            }
        }
        return 0L
    }

    private fun isFat32BootSector(sec: ByteArray): Boolean {
        if (sec.size < 90) return false
        val fsType32 = String(sec, 82, 8, Charsets.US_ASCII)
        val fsType16 = String(sec, 54, 8, Charsets.US_ASCII)
        return fsType32.startsWith("FAT32") || fsType16.startsWith("FAT16") || fsType16.startsWith("FAT12")
    }

    private fun parseBootSector(
        deviceName: String,
        boot: ByteArray,
        blockSize: Int,
        partitionStartLba: Long,
        capacityBytes: Long
    ): FsGeometry? {
        if (boot.size < 512) return null
        val oem = String(boot, 3, 8, Charsets.US_ASCII)

        // 1. exFAT detection
        if (oem == "EXFAT   ") {
            val bytesPerSectorShift = boot[108].toInt() and 0xFF
            val sectorsPerClusterShift = boot[109].toInt() and 0xFF
            val bytesPerSector = 1 shl bytesPerSectorShift.coerceIn(9, 12)
            val sectorsPerCluster = 1 shl sectorsPerClusterShift.coerceIn(0, 16)
            val fatOffset = le32(boot, 80)
            val fatLength = le32(boot, 84)
            val clusterHeapOffset = le32(boot, 88)
            val clusterCount = le32(boot, 92)
            val rootCluster = le32(boot, 96)
            return FsGeometry.ExFat(
                deviceName = deviceName,
                blockSize = blockSize,
                partitionStartLba = partitionStartLba,
                volumeLabel = "فلاشة exFAT",
                capacityBytes = capacityBytes,
                bytesPerSector = bytesPerSector,
                sectorsPerCluster = sectorsPerCluster,
                fatOffsetSectors = fatOffset,
                fatLengthSectors = fatLength,
                clusterHeapOffsetSectors = clusterHeapOffset,
                clusterCount = clusterCount,
                rootCluster = rootCluster.coerceAtLeast(2L)
            )
        }

        // 2. NTFS detection
        if (oem == "NTFS    ") {
            val bps = le16(boot, 11).coerceAtLeast(512)
            val spc = (boot[13].toInt() and 0xFF).coerceAtLeast(1)
            return FsGeometry.NtfsOnly(
                deviceName = deviceName,
                blockSize = blockSize,
                partitionStartLba = partitionStartLba,
                volumeLabel = "فلاشة NTFS",
                capacityBytes = capacityBytes,
                bytesPerSector = bps,
                sectorsPerCluster = spc
            )
        }

        // 3. FAT32 detection
        val bps = le16(boot, 11)
        val spc = boot[13].toInt() and 0xFF
        val reserved = le16(boot, 14)
        val numFats = boot[16].toInt() and 0xFF
        val fatSize16 = le16(boot, 22)
        val fatSize32 = le32(boot, 36)
        val rootCluster = le32(boot, 44)
        if (bps in 512..4096 && spc > 0 && numFats in 1..4 && (fatSize32 > 0L || fatSize16 > 0)) {
            val rawLabel = String(boot, 71, 11, Charsets.US_ASCII).trim()
            val label = if (rawLabel.isBlank() || rawLabel == "NO NAME") "فلاشة FAT32" else rawLabel
            return FsGeometry.Fat32(
                deviceName = deviceName,
                blockSize = blockSize,
                partitionStartLba = partitionStartLba,
                volumeLabel = label,
                capacityBytes = capacityBytes,
                bytesPerSector = bps,
                sectorsPerCluster = spc,
                reservedSectors = reserved,
                numFats = numFats,
                fatSizeSectors = if (fatSize32 > 0L) fatSize32 else fatSize16.toLong(),
                rootCluster = rootCluster.coerceAtLeast(2L)
            )
        }
        return null
    }

    // =========================================================================
    // FAT32 Directory & Chunked File Streaming
    // =========================================================================

    private fun readFat32Directory(
        session: ScsiBotSession,
        geom: FsGeometry.Fat32,
        startCluster: Long
    ): List<UsbFileEntry> {
        val entries = mutableListOf<UsbFileEntry>()
        val lfnParts = mutableListOf<Pair<Int, String>>()
        var cluster = startCluster
        var guard = 0
        while (cluster >= 2L && cluster < 0x0FFFFFF8L && guard < 128) {
            guard++
            val data = readCluster(session, geom.clusterToLba(cluster), geom.sectorsPerCluster, geom.bytesPerSector, geom.blockSize) ?: break
            var off = 0
            while (off + 32 <= data.size) {
                val first = data[off].toInt() and 0xFF
                if (first == 0x00) {
                    return sortEntries(entries)
                }
                if (first == 0xE5) {
                    lfnParts.clear()
                    off += 32
                    continue
                }
                val attr = data[off + 11].toInt() and 0xFF
                if (attr == 0x0F) {
                    val seq = first and 0x1F
                    if (seq in 1..20) {
                        if ((first and 0x40) != 0) lfnParts.clear()
                        lfnParts.add(seq to extractFatLfnChunk(data, off))
                    } else {
                        lfnParts.clear()
                    }
                } else {
                    val isVolumeLabel = (attr and 0x08) != 0
                    val isHiddenOrSys = (attr and 0x02) != 0 || (attr and 0x04) != 0
                    val isDir = (attr and 0x10) != 0
                    val name = if (lfnParts.isNotEmpty()) {
                        lfnParts.sortedBy { it.first }
                            .joinToString("") { it.second }
                            .replace("\u0000", "")
                            .replace("\uFFFF", "")
                            .trim()
                    } else {
                        extractFat83Name(data, off)
                    }
                    lfnParts.clear()

                    if (!isVolumeLabel && !isHiddenOrSys && name.isNotBlank() && name != "." && name != ".." && !name.startsWith(".")) {
                        val hi = le16(data, off + 20).toLong()
                        val lo = le16(data, off + 26).toLong()
                        val fileCluster = (hi shl 16) or lo
                        val size = le32(data, off + 28)
                        entries.add(
                            UsbFileEntry(
                                name = name,
                                uriString = "rawusb://${geom.deviceName}/fat32/$fileCluster/$name",
                                localPath = null,
                                isDirectory = isDir,
                                sizeBytes = if (isDir) 0L else size,
                                mimeType = null,
                                docType = if (isDir) null else UsbMonitorAndExplorer.inferDocType(name, null),
                                rawDeviceName = geom.deviceName,
                                rawCluster = fileCluster,
                                rawNoFatChain = false,
                                engineType = UsbEngineType.RAW_FAT32
                            )
                        )
                    }
                }
                off += 32
            }
            cluster = nextFat32Cluster(session, geom, cluster)
        }
        return sortEntries(entries)
    }

    private fun nextFat32Cluster(session: ScsiBotSession, geom: FsGeometry.Fat32, cluster: Long): Long {
        if (geom.bytesPerSector < 512) return 0x0FFFFFFFL
        val fatByteOffset = cluster * 4L
        val fatSector = geom.fatStartLba + (fatByteOffset / geom.bytesPerSector)
        val offsetInSector = (fatByteOffset % geom.bytesPerSector).toInt()
        val sec = readFsSectors(session, fatSector, 1, geom.bytesPerSector, geom.blockSize) ?: return 0x0FFFFFFFL
        if (offsetInSector < 0 || offsetInSector + 4 > sec.size) return 0x0FFFFFFFL
        return le32(sec, offsetInSector) and 0x0FFFFFFFL
    }

    private fun streamFat32File(
        session: ScsiBotSession,
        geom: FsGeometry.Fat32,
        startCluster: Long,
        fileSize: Long,
        destFile: File
    ) {
        FileOutputStream(destFile).use { fos ->
            var remaining = fileSize
            var cluster = startCluster
            var guard = 0
            while (remaining > 0L && cluster >= 2L && cluster < 0x0FFFFFF8L && guard < 200_000) {
                guard++
                val lba = geom.clusterToLba(cluster)
                remaining = streamSectorsToFos(session, lba, geom.sectorsPerCluster, geom.bytesPerSector, geom.blockSize, remaining, fos)
                if (remaining <= 0L) break
                cluster = nextFat32Cluster(session, geom, cluster)
            }
            fos.flush()
        }
    }

    // =========================================================================
    // exFAT Read-Only Directory (0x85 / 0xC0 / 0xC1) & Chunked File Streaming
    // =========================================================================

    private fun readExFatDirectory(
        session: ScsiBotSession,
        geom: FsGeometry.ExFat,
        startCluster: Long
    ): List<UsbFileEntry> {
        val entries = mutableListOf<UsbFileEntry>()
        var cluster = startCluster
        var guard = 0
        while (cluster >= 2L && cluster < 0xFFFFFFF8L && guard < 128) {
            guard++
            val data = readCluster(session, geom.clusterToLba(cluster), geom.sectorsPerCluster, geom.bytesPerSector, geom.blockSize) ?: break
            var off = 0
            while (off + 32 <= data.size) {
                val type = data[off].toInt() and 0xFF
                if (type == 0x00) return sortEntries(entries)
                if (type == 0x85) {
                    val secondaryCount = (data[off + 1].toInt() and 0xFF).coerceIn(1, 20)
                    val attrs = le16(data, off + 4)
                    val isDir = (attrs and 0x10) != 0
                    val isHiddenOrSys = (attrs and 0x02) != 0 || (attrs and 0x04) != 0

                    var firstCluster = 0L
                    var dataLength = 0L
                    var noFatChain = false
                    var expectedNameLength = -1
                    val nameBuilder = StringBuilder()

                    for (s in 1..secondaryCount) {
                        val sOff = off + s * 32
                        if (sOff + 32 > data.size) break
                        val sType = data[sOff].toInt() and 0xFF
                        when (sType) {
                            0xC0 -> {
                                val flags = data[sOff + 1].toInt() and 0xFF
                                noFatChain = (flags and 0x02) != 0
                                expectedNameLength = data[sOff + 3].toInt() and 0xFF
                                firstCluster = le32(data, sOff + 20)
                                dataLength = le64(data, sOff + 24)
                            }
                            0xC1 -> {
                                for (k in 0 until 15) {
                                    val pos = sOff + 2 + k * 2
                                    if (pos + 1 >= data.size) break
                                    val ch = le16(data, pos)
                                    if (ch == 0x0000 || ch == 0xFFFF) break
                                    nameBuilder.append(ch.toChar())
                                }
                            }
                        }
                    }

                    val rawName = nameBuilder.toString()
                    val clippedName = if (expectedNameLength in 1..rawName.length) {
                        rawName.substring(0, expectedNameLength)
                    } else rawName
                    val name = clippedName.replace("\u0000", "").replace("\uFFFF", "").trim()
                    if (!isHiddenOrSys && name.isNotBlank() && !name.startsWith(".")) {
                        entries.add(
                            UsbFileEntry(
                                name = name,
                                uriString = "rawusb://${geom.deviceName}/exfat/$firstCluster/$name",
                                localPath = null,
                                isDirectory = isDir,
                                sizeBytes = if (isDir) 0L else dataLength.coerceAtLeast(0L),
                                mimeType = null,
                                docType = if (isDir) null else UsbMonitorAndExplorer.inferDocType(name, null),
                                rawDeviceName = geom.deviceName,
                                rawCluster = firstCluster,
                                rawNoFatChain = noFatChain,
                                engineType = UsbEngineType.RAW_EXFAT
                            )
                        )
                    }
                    off += (secondaryCount + 1) * 32
                } else {
                    off += 32
                }
            }
            cluster = nextExFatCluster(session, geom, cluster)
        }
        return sortEntries(entries)
    }

    private fun nextExFatCluster(session: ScsiBotSession, geom: FsGeometry.ExFat, cluster: Long): Long {
        if (geom.bytesPerSector < 512) return 0xFFFFFFFFL
        val fatByteOffset = cluster * 4L
        val fatSector = geom.fatStartLba + (fatByteOffset / geom.bytesPerSector)
        val offsetInSector = (fatByteOffset % geom.bytesPerSector).toInt()
        val sec = readFsSectors(session, fatSector, 1, geom.bytesPerSector, geom.blockSize) ?: return 0xFFFFFFFFL
        if (offsetInSector < 0 || offsetInSector + 4 > sec.size) return 0xFFFFFFFFL
        return le32(sec, offsetInSector)
    }

    private fun streamExFatFile(
        session: ScsiBotSession,
        geom: FsGeometry.ExFat,
        startCluster: Long,
        fileSize: Long,
        noFatChain: Boolean,
        destFile: File
    ) {
        FileOutputStream(destFile).use { fos ->
            var remaining = fileSize
            var cluster = startCluster
            var guard = 0
            while (remaining > 0L && cluster >= 2L && cluster < 0xFFFFFFF8L && guard < 200_000) {
                guard++
                val lba = geom.clusterToLba(cluster)
                remaining = streamSectorsToFos(session, lba, geom.sectorsPerCluster, geom.bytesPerSector, geom.blockSize, remaining, fos)
                if (remaining <= 0L) break
                cluster = if (noFatChain) cluster + 1L else nextExFatCluster(session, geom, cluster)
            }
            fos.flush()
        }
    }

    // =========================================================================
    // Bounded 64 KB Sector Streaming Helper (safe when FS sector != 512B SCSI block)
    // =========================================================================

    private fun readFsSectors(
        session: ScsiBotSession,
        fsStartSector: Long,
        fsSectorCount: Int,
        fsBytesPerSector: Int,
        scsiBlockSize: Int
    ): ByteArray? {
        if (fsSectorCount <= 0 || fsBytesPerSector < 512 || scsiBlockSize < 512) return null
        return if (fsBytesPerSector >= scsiBlockSize && fsBytesPerSector % scsiBlockSize == 0) {
            val scale = fsBytesPerSector / scsiBlockSize
            session.readSectors(fsStartSector * scale.toLong(), fsSectorCount * scale, scsiBlockSize)
        } else if (scsiBlockSize > fsBytesPerSector && scsiBlockSize % fsBytesPerSector == 0) {
            val ratio = scsiBlockSize / fsBytesPerSector
            val startBlock = fsStartSector / ratio
            val startOffsetBytes = ((fsStartSector % ratio) * fsBytesPerSector).toInt()
            val totalNeededBytes = fsSectorCount * fsBytesPerSector
            val blocksNeeded = ((startOffsetBytes + totalNeededBytes + scsiBlockSize - 1) / scsiBlockSize).coerceAtLeast(1)
            val raw = session.readSectors(startBlock, blocksNeeded, scsiBlockSize) ?: return null
            if (startOffsetBytes + totalNeededBytes > raw.size) return null
            raw.copyOfRange(startOffsetBytes, startOffsetBytes + totalNeededBytes)
        } else {
            null
        }
    }

    private fun readCluster(
        session: ScsiBotSession,
        startFsSector: Long,
        sectorsPerCluster: Int,
        bytesPerSector: Int,
        scsiBlockSize: Int
    ): ByteArray? {
        if (sectorsPerCluster <= 0 || bytesPerSector < 512) return null
        val totalBytesLong = sectorsPerCluster.toLong() * bytesPerSector.toLong()
        // Cap directory cluster allocation at 2 MB to protect 1 GB RAM HY300A from corrupt boot sectors
        if (totalBytesLong <= 0L || totalBytesLong > 2L * 1024L * 1024L) return null
        val totalBytes = totalBytesLong.toInt()
        val maxChunkSectors = (65_536 / bytesPerSector).coerceAtLeast(1)
        val out = ByteArray(totalBytes)
        var doneSectors = 0
        while (doneSectors < sectorsPerCluster) {
            val count = minOf(maxChunkSectors, sectorsPerCluster - doneSectors)
            val chunk = readFsSectors(session, startFsSector + doneSectors.toLong(), count, bytesPerSector, scsiBlockSize) ?: return null
            val destOff = doneSectors * bytesPerSector
            val copyLen = minOf(chunk.size, totalBytes - destOff)
            if (copyLen > 0) System.arraycopy(chunk, 0, out, destOff, copyLen)
            doneSectors += count
        }
        return out
    }

    private fun streamSectorsToFos(
        session: ScsiBotSession,
        startFsSector: Long,
        sectorsCount: Int,
        bytesPerSector: Int,
        scsiBlockSize: Int,
        remainingBytes: Long,
        fos: FileOutputStream
    ): Long {
        if (sectorsCount <= 0 || bytesPerSector < 512) return remainingBytes
        val maxChunkSectors = (65_536 / bytesPerSector).coerceAtLeast(1)
        var remaining = remainingBytes
        var doneSectors = 0
        while (doneSectors < sectorsCount && remaining > 0L) {
            val count = minOf(maxChunkSectors, sectorsCount - doneSectors)
            val chunk = readFsSectors(session, startFsSector + doneSectors.toLong(), count, bytesPerSector, scsiBlockSize) ?: break
            val toWrite = minOf(chunk.size.toLong(), remaining).toInt()
            if (toWrite > 0) {
                fos.write(chunk, 0, toWrite)
                remaining -= toWrite
            }
            doneSectors += count
        }
        return remaining
    }

    // =========================================================================
    // SCSI Bulk-Only Transport (BOT) Session over UsbDeviceConnection
    // =========================================================================

    private fun openScsiSession(device: UsbDevice): ScsiBotSession? {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return null
        if (!usbManager.hasPermission(device)) return null
        var targetIface: UsbInterface? = null
        var epIn: UsbEndpoint? = null
        var epOut: UsbEndpoint? = null

        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE) {
                var inEp: UsbEndpoint? = null
                var outEp: UsbEndpoint? = null
                for (e in 0 until iface.endpointCount) {
                    val ep = iface.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep
                        else if (ep.direction == UsbConstants.USB_DIR_OUT) outEp = ep
                    }
                }
                if (inEp != null && outEp != null) {
                    targetIface = iface
                    epIn = inEp
                    epOut = outEp
                    break
                }
            }
        }
        if (targetIface == null || epIn == null || epOut == null) return null
        val conn = usbManager.openDevice(device) ?: return null
        if (!conn.claimInterface(targetIface, true)) {
            conn.close()
            return null
        }
        return ScsiBotSession(conn, targetIface, epIn, epOut, cbwTagGen)
    }

    private class ScsiBotSession(
        private val conn: UsbDeviceConnection,
        private val iface: UsbInterface,
        private val epIn: UsbEndpoint,
        private val epOut: UsbEndpoint,
        private val tagGen: AtomicInteger
    ) {
        private data class ScsiResponse(val data: ByteArray, val status: Int)

        /**
         * Sends TEST UNIT READY with backoff retries and issues REQUEST SENSE (0x03)
         * whenever the flash drive returns CHECK CONDITION (e.g. UNIT ATTENTION on first probe).
         */
        fun waitUntilUnitReady(maxAttempts: Int = 6): Boolean {
            for (attempt in 0 until maxAttempts) {
                val resp = executeScsiInRaw(ByteArray(6), 0)
                if (resp != null && resp.status == 0) return true
                // Clear UNIT ATTENTION / CHECK CONDITION via REQUEST SENSE (18 bytes)
                requestSense()
                try {
                    Thread.sleep(90L + attempt * 60L)
                } catch (_: InterruptedException) {
                    return false
                }
            }
            return false
        }

        fun requestSense(): ByteArray? {
            val cmd = ByteArray(6)
            cmd[0] = 0x03 // REQUEST SENSE
            cmd[4] = 18   // Allocation length
            return executeScsiInRaw(cmd, 18)?.data
        }

        fun readCapacity10(): Pair<Long, Int>? {
            val cmd = ByteArray(10)
            cmd[0] = 0x25 // READ CAPACITY (10)
            var resp = executeScsiInRaw(cmd, 8)
            if (resp != null && resp.status == 1) {
                requestSense()
                resp = executeScsiInRaw(cmd, 8)
            }
            val data = resp?.takeIf { it.status == 0 }?.data ?: return null
            if (data.size < 8) return null
            val lastLba = be32(data, 0)
            val blockLen = be32(data, 4).toInt()
            return (lastLba + 1L) to blockLen
        }

        fun readSectors(lba: Long, count: Int, blockSize: Int): ByteArray? {
            if (lba < 0L || count <= 0 || count > 0xFFFF || blockSize < 512) return null
            val cmd = ByteArray(10)
            cmd[0] = 0x28 // READ (10)
            cmd[2] = ((lba shr 24) and 0xFF).toByte()
            cmd[3] = ((lba shr 16) and 0xFF).toByte()
            cmd[4] = ((lba shr 8) and 0xFF).toByte()
            cmd[5] = (lba and 0xFF).toByte()
            cmd[7] = ((count shr 8) and 0xFF).toByte()
            cmd[8] = (count and 0xFF).toByte()
            val expected = count * blockSize
            var resp = executeScsiInRaw(cmd, expected)
            if (resp != null && resp.status == 1) {
                requestSense()
                resp = executeScsiInRaw(cmd, expected)
            }
            return resp?.takeIf { it.status == 0 }?.data
        }

        private fun executeScsiInRaw(scsiCmd: ByteArray, expectedBytes: Int): ScsiResponse? {
            if (scsiCmd.isEmpty() || scsiCmd.size > 16) return null
            val tag = tagGen.incrementAndGet()
            val cbw = ByteBuffer.allocate(31).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(0x43425355) // 'USBC'
                putInt(tag)
                putInt(expectedBytes)
                put(if (expectedBytes > 0) 0x80.toByte() else 0x00.toByte()) // Data-In flag
                put(0x00.toByte()) // LUN 0
                put(scsiCmd.size.toByte())
                put(scsiCmd)
            }.array()

            val sent = conn.bulkTransfer(epOut, cbw, cbw.size, 4000)
            if (sent != cbw.size) return null

            val dataBuf = if (expectedBytes > 0) ByteArray(expectedBytes) else ByteArray(0)
            if (expectedBytes > 0) {
                var offset = 0
                while (offset < expectedBytes) {
                    val toRead = minOf(16_384, expectedBytes - offset)
                    val tmp = ByteArray(toRead)
                    val n = conn.bulkTransfer(epIn, tmp, toRead, 5000)
                    if (n < 0) {
                        // Endpoint may have stalled on CHECK CONDITION; attempt to clear halt and read CSW
                        clearEndpointHalt(epIn)
                        break
                    }
                    if (n == 0) break
                    System.arraycopy(tmp, 0, dataBuf, offset, n)
                    offset += n
                }
            }

            val csw = ByteArray(13)
            var cswRead = conn.bulkTransfer(epIn, csw, csw.size, 4000)
            if (cswRead < 13) {
                clearEndpointHalt(epIn)
                cswRead = conn.bulkTransfer(epIn, csw, csw.size, 4000)
            }
            if (cswRead < 13) return null
            val sig = le32(csw, 0)
            val status = csw[12].toInt() and 0xFF
            if (sig != 0x53425355L) return null
            return ScsiResponse(dataBuf, status)
        }

        private fun clearEndpointHalt(ep: UsbEndpoint) {
            try {
                // Standard USB CLEAR_FEATURE(ENDPOINT_HALT = 0)
                conn.controlTransfer(0x02, 0x01, 0x0000, ep.address, null, 0, 1500)
            } catch (_: Exception) {
            }
        }

        fun close() {
            try {
                conn.releaseInterface(iface)
            } catch (_: Exception) {
            }
            try {
                conn.close()
            } catch (_: Exception) {
            }
        }
    }

    // =========================================================================
    // Little/Big Endian & FAT String Helpers (Bounds-Safe for Corrupt Entries)
    // =========================================================================

    private fun extractFatLfnChunk(buf: ByteArray, off: Int): String {
        val sb = StringBuilder(13)
        val positions = intArrayOf(1, 3, 5, 7, 9, 14, 16, 18, 20, 22, 24, 28, 30)
        for (p in positions) {
            if (off + p + 1 >= buf.size) break
            val ch = le16(buf, off + p)
            if (ch == 0x0000 || ch == 0xFFFF) break
            sb.append(ch.toChar())
        }
        return sb.toString()
    }

    private fun extractFat83Name(buf: ByteArray, off: Int): String {
        if (off < 0 || off + 11 > buf.size) return ""
        val base = String(buf, off, 8, Charsets.US_ASCII).trim()
        val ext = String(buf, off + 8, 3, Charsets.US_ASCII).trim()
        return if (ext.isBlank()) base else "$base.$ext"
    }

    private fun sortEntries(list: List<UsbFileEntry>): List<UsbFileEntry> =
        list.sortedWith(compareByDescending<UsbFileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })

    companion object {
        private fun le16(b: ByteArray, o: Int): Int {
            if (o < 0 || o + 1 >= b.size) return 0
            return (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
        }

        private fun le32(b: ByteArray, o: Int): Long {
            if (o < 0 || o + 3 >= b.size) return 0L
            return (b[o].toLong() and 0xFFL) or
                ((b[o + 1].toLong() and 0xFFL) shl 8) or
                ((b[o + 2].toLong() and 0xFFL) shl 16) or
                ((b[o + 3].toLong() and 0xFFL) shl 24)
        }

        private fun le64(b: ByteArray, o: Int): Long {
            if (o < 0 || o + 7 >= b.size) return 0L
            return le32(b, o) or (le32(b, o + 4) shl 32)
        }

        private fun be32(b: ByteArray, o: Int): Long {
            if (o < 0 || o + 3 >= b.size) return 0L
            return ((b[o].toLong() and 0xFFL) shl 24) or
                ((b[o + 1].toLong() and 0xFFL) shl 16) or
                ((b[o + 2].toLong() and 0xFFL) shl 8) or
                (b[o + 3].toLong() and 0xFFL)
        }
    }
}
