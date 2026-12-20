package com.example.usb

import me.jahnen.libaums.core.driver.BlockDeviceDriver
import me.jahnen.libaums.core.driver.ByteBlockDevice
import me.jahnen.libaums.core.fs.FileSystem
import me.jahnen.libaums.core.fs.FileSystemCreator
import me.jahnen.libaums.core.fs.UsbFile
import me.jahnen.libaums.core.partition.PartitionTableEntry
import org.jnode.driver.Device
import org.jnode.driver.block.BlockDeviceAPI
import org.jnode.driver.block.FSBlockDeviceAPI
import org.jnode.fs.FSDirectory
import org.jnode.fs.FSEntry
import org.jnode.fs.exfat.ExFatFileSystemType
import org.jnode.fs.ntfs.NTFSFileSystemType
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Bridges `me.jahnen.libaums:core:0.10.0` [BlockDeviceDriver] directly into `me.jahnen:java-fs:0.1.4`
 * (JNode user-space **NTFS** and **exFAT** read-only drivers) so HY300A reads NTFS & exFAT flash drives without root!
 */
class JNodeFsBridgeCreator : FileSystemCreator {

    override fun read(entry: PartitionTableEntry, blockDevice: BlockDeviceDriver): FileSystem? {
        return try {
            val byteDev = if (blockDevice is ByteBlockDevice) blockDevice else ByteBlockDevice(blockDevice)
            val boot = ByteBuffer.allocate(512)
            byteDev.read(0L, boot)
            val bootBytes = boot.array()

            val jnodeDevice = Device("usb_${entry.logicalBlockAddress}").apply {
                val api = object : FSBlockDeviceAPI {
                    override fun getSectorSize(): Int = byteDev.blockSize.coerceAtLeast(512)
                    override fun getPartitionTableEntry(): org.jnode.partitions.PartitionTableEntry? = null
                    override fun getLength(): Long = entry.totalNumberOfSectors.toLong() * byteDev.blockSize.toLong()
                    override fun read(devOffset: Long, dest: ByteBuffer) = byteDev.read(devOffset, dest)
                    override fun write(devOffset: Long, src: ByteBuffer) {
                        throw IOException("Read-only NTFS/exFAT USB mount")
                    }
                    override fun flush() {}
                }
                registerAPI(BlockDeviceAPI::class.java, api)
                registerAPI(FSBlockDeviceAPI::class.java, api)
            }

            val apiRef = jnodeDevice.getAPI(FSBlockDeviceAPI::class.java)
            val ntfsType = NTFSFileSystemType()
            if (ntfsType.supports(null, bootBytes, apiRef)) {
                val jfs = ntfsType.create(jnodeDevice, true)
                return JNodeUsbFileSystemAdapter(jfs, isNtfs = true)
            }

            val exfatType = ExFatFileSystemType()
            if (exfatType.supports(null, bootBytes, apiRef)) {
                val jfs = exfatType.create(jnodeDevice, true)
                return JNodeUsbFileSystemAdapter(jfs, isNtfs = false)
            }

            null
        } catch (_: Throwable) {
            null
        }
    }
}

internal class JNodeUsbFileSystemAdapter(
    private val jfs: org.jnode.fs.FileSystem<*>,
    val isNtfs: Boolean
) : FileSystem {
    override val rootDirectory: UsbFile
        get() = JNodeUsbFileAdapter(jfs.rootEntry, null, "/")

    override val volumeLabel: String
        get() = if (isNtfs) "NTFS USB" else "exFAT USB"

    override val capacity: Long
        get() = runCatching { jfs.totalSpace }.getOrDefault(0L)

    override val occupiedSpace: Long
        get() = (capacity - freeSpace).coerceAtLeast(0L)

    override val freeSpace: Long
        get() = runCatching { jfs.freeSpace }.getOrDefault(0L)

    override val chunkSize: Int
        get() = 64 * 1024

    override val type: Int
        get() = if (isNtfs) 0x07 else 0x07
}

private class JNodeUsbFileAdapter(
    private val entry: FSEntry,
    private val parentFile: UsbFile?,
    private val absPath: String
) : UsbFile {

    override val isDirectory: Boolean
        get() = runCatching { entry.isDirectory }.getOrDefault(false)

    override var name: String
        get() = if (parentFile == null) "" else (entry.name ?: "")
        set(_) { throw IOException("Read-only USB filesystem") }

    override val absolutePath: String
        get() = absPath

    override val parent: UsbFile?
        get() = parentFile

    override var length: Long
        get() = if (isDirectory) 0L else runCatching { entry.file.length }.getOrDefault(0L)
        set(_) { throw IOException("Read-only USB filesystem") }

    override val isRoot: Boolean
        get() = parentFile == null

    override fun createdAt(): Long = lastModified()
    override fun lastModified(): Long = runCatching { entry.lastModified }.getOrDefault(0L)
    override fun lastAccessed(): Long = lastModified()

    override fun list(): Array<String> = listFiles().map { it.name }.toTypedArray()

    override fun listFiles(): Array<UsbFile> {
        if (!isDirectory) return emptyArray()
        val dir: FSDirectory = entry.directory ?: return emptyArray()
        val out = mutableListOf<UsbFile>()
        val it = dir.iterator()
        while (it.hasNext()) {
            val child = it.next() ?: continue
            val n = child.name ?: continue
            if (n == "." || n == ".." || n.startsWith("$")) continue
            val childPath = if (absPath == "/") "/$n" else "$absPath/$n"
            out.add(JNodeUsbFileAdapter(child, this, childPath))
        }
        return out.toTypedArray()
    }

    override fun search(path: String): UsbFile? {
        val segments = path.trim('/').split('/').filter { it.isNotBlank() }
        var cur: UsbFile = this
        for (seg in segments) {
            cur = cur.listFiles().firstOrNull { it.name == seg } ?: return null
        }
        return cur
    }

    override fun read(offset: Long, destination: ByteBuffer) {
        if (isDirectory) throw IOException("Cannot read directory as file")
        entry.file.read(offset, destination)
    }

    override fun write(offset: Long, source: ByteBuffer) {
        throw IOException("Read-only NTFS/exFAT USB drive")
    }

    override fun flush() {}
    override fun close() {}
    override fun createDirectory(name: String): UsbFile = throw IOException("Read-only USB drive")
    override fun createFile(name: String): UsbFile = throw IOException("Read-only USB drive")
    override fun moveTo(destination: UsbFile) = throw IOException("Read-only USB drive")
    override fun delete() = throw IOException("Read-only USB drive")
}
