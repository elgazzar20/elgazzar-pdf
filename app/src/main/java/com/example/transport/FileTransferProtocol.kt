package com.example.transport

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.CRC32
import kotlin.coroutines.coroutineContext

data class TransferProgress(
    val fileName: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val resumedFromOffset: Long = 0L,
    val isApk: Boolean = false
) {
    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

/**
 * Phase 5: Unified Chunked, CRC32-Verified, Resumable File Transfer Protocol.
 * Works identically over TCP sockets (Hotspot, Wi-Fi Direct, LocalOnlyHotspot, Same Wi-Fi),
 * USB AOA bulk pipes, or Bluetooth RFCOMM streams!
 * - Chunk size: 256 KB (targets ≥ 5 MB/s on Hotspot, ≥ 10 MB/s on USB).
 * - Resumes automatically from the partial `.part` byte offset after any drop!
 * - Supports ALL file types (PDF, images, video, Office, and `.apk` with 1-tap installer).
 */
object FileTransferProtocol {

    const val MAGIC = 0x45474654 // "EGFT"
    const val CHUNK_SIZE = 256 * 1024
    const val DEFAULT_TRANSFER_PORT = 8081

    private const val ACK_RESUME_Ready = 0x01
    private const val ACK_COMPLETE_OK = 0x02
    private const val ACK_CRC_MISMATCH = 0x03

    suspend fun sendFileOverStream(
        file: File,
        displayName: String = file.name,
        pin: String,
        out: OutputStream,
        ins: InputStream,
        onProgress: (TransferProgress) -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val totalSize = file.length()
            val fullCrc = computeFileCrc32(file)
            val dos = DataOutputStream(out)
            val dis = DataInputStream(ins)

            // 1. Handshake header
            dos.writeInt(MAGIC)
            dos.writeUTF(pin)
            dos.writeUTF(displayName)
            dos.writeLong(totalSize)
            dos.writeLong(fullCrc)
            dos.flush()

            // 2. Receiver responds with ACK + resume offset (0..totalSize)
            val status = dis.readByte().toInt()
            if (status != ACK_RESUME_Ready) {
                throw IllegalStateException("رفض الجهاز المستقبل بدء النقل (تحقق من رمز الربط)")
            }
            val resumeOffset = dis.readLong().coerceIn(0L, totalSize)
            val isApk = displayName.endsWith(".apk", ignoreCase = true)

            // 3. Stream remaining bytes in 256 KB chunks
            val startTime = System.currentTimeMillis()
            var sent = resumeOffset
            val buf = ByteArray(CHUNK_SIZE)

            RandomAccessFile(file, "r").use { raf ->
                raf.seek(resumeOffset)
                while (sent < totalSize) {
                    coroutineContext.ensureActive()
                    val toRead = minOf(CHUNK_SIZE.toLong(), totalSize - sent).toInt()
                    val r = raf.read(buf, 0, toRead)
                    if (r <= 0) break
                    dos.writeInt(r)
                    dos.write(buf, 0, r)
                    sent += r

                    val elapsedSec = ((System.currentTimeMillis() - startTime) / 1000.0).coerceAtLeast(0.05)
                    val speed = ((sent - resumeOffset) / elapsedSec).toLong()
                    onProgress(
                        TransferProgress(
                            fileName = displayName,
                            bytesTransferred = sent,
                            totalBytes = totalSize,
                            speedBytesPerSec = speed,
                            resumedFromOffset = resumeOffset,
                            isApk = isApk
                        )
                    )
                }
            }
            dos.writeInt(0) // End-of-chunks marker
            dos.flush()

            val finalAck = dis.readByte().toInt()
            if (finalAck != ACK_COMPLETE_OK) {
                throw IllegalStateException("فشل التحقق من سلامة الملف (CRC32 mismatch)")
            }
        }
    }

    suspend fun receiveFileFromStream(
        destDir: File,
        expectedPin: String,
        ins: InputStream,
        out: OutputStream,
        onProgress: (TransferProgress) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            destDir.mkdirs()
            val dis = DataInputStream(ins)
            val dos = DataOutputStream(out)

            val magic = dis.readInt()
            if (magic != MAGIC) throw IllegalStateException("بروتوكول نقل غير صالح")
            val pin = dis.readUTF()
            if (expectedPin.isNotBlank() && pin != expectedPin) {
                dos.writeByte(0xFF)
                dos.flush()
                throw SecurityException("رمز الربط غير متطابق")
            }

            val rawName = dis.readUTF()
            val safeName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "received_${System.currentTimeMillis()}.pdf" }
            val totalSize = dis.readLong()
            val expectedCrc = dis.readLong()

            val partFile = File(destDir, "$safeName.part")
            val finalFile = File(destDir, safeName)

            val resumeOffset = if (partFile.exists() && partFile.length() < totalSize) {
                partFile.length()
            } else {
                if (partFile.exists()) partFile.delete()
                0L
            }

            dos.writeByte(ACK_RESUME_Ready)
            dos.writeLong(resumeOffset)
            dos.flush()

            val isApk = safeName.endsWith(".apk", ignoreCase = true)
            val startTime = System.currentTimeMillis()
            var received = resumeOffset
            val buf = ByteArray(CHUNK_SIZE)

            RandomAccessFile(partFile, "rw").use { raf ->
                raf.seek(resumeOffset)
                while (true) {
                    coroutineContext.ensureActive()
                    val chunkLen = dis.readInt()
                    if (chunkLen <= 0) break
                    if (chunkLen > CHUNK_SIZE * 2) throw IllegalStateException("حجم جزء غير صالح: $chunkLen")
                    var rem = chunkLen
                    while (rem > 0) {
                        val step = minOf(rem, buf.size)
                        dis.readFully(buf, 0, step)
                        raf.write(buf, 0, step)
                        rem -= step
                    }
                    received += chunkLen
                    val elapsedSec = ((System.currentTimeMillis() - startTime) / 1000.0).coerceAtLeast(0.05)
                    val speed = ((received - resumeOffset) / elapsedSec).toLong()
                    onProgress(
                        TransferProgress(
                            fileName = safeName,
                            bytesTransferred = received,
                            totalBytes = totalSize,
                            speedBytesPerSec = speed,
                            resumedFromOffset = resumeOffset,
                            isApk = isApk
                        )
                    )
                }
                raf.fd.sync()
            }

            val actualCrc = computeFileCrc32(partFile)
            if (actualCrc != expectedCrc || partFile.length() != totalSize) {
                dos.writeByte(ACK_CRC_MISMATCH)
                dos.flush()
                throw IllegalStateException("الملف المستلم غير مكتمل — أعد المحاولة للاستكمال التلقائي")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            dos.writeByte(ACK_COMPLETE_OK)
            dos.flush()
            finalFile
        }
    }

    private fun computeFileCrc32(file: File): Long {
        val crc = CRC32()
        val buf = ByteArray(64 * 1024)
        file.inputStream().use { ins ->
            while (true) {
                val r = ins.read(buf)
                if (r <= 0) break
                crc.update(buf, 0, r)
            }
        }
        return crc.value
    }
}
