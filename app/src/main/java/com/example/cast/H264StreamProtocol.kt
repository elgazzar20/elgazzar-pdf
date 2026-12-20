package com.example.cast

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/**
 * Phase 7.1: Low-Latency Length-Prefixed H.264 Stream Framing over TCP / AOA Bulk Sockets.
 * Header = 24 bytes:
 * - magic: Int (0x454C475A = "ELGZ")
 * - flags: Int (bit 0 = config SPS/PPS, bit 1 = keyframe IDR)
 * - width: Short, height: Short
 * - ptsMicros: Long
 * - payloadLength: Int
 */
object H264StreamProtocol {

    const val MAGIC = 0x454C475A
    const val DEFAULT_H264_PORT = 8082
    const val FLAG_CODEC_CONFIG = 1
    const val FLAG_KEY_FRAME = 2
    private const val MAX_FRAME_BYTES = 2 * 1024 * 1024

    data class H264Packet(
        val flags: Int,
        val width: Int,
        val height: Int,
        val ptsMicros: Long,
        val data: ByteArray
    ) {
        val isConfig: Boolean get() = (flags and FLAG_CODEC_CONFIG) != 0
        val isKeyFrame: Boolean get() = (flags and FLAG_KEY_FRAME) != 0
    }

    fun writePacket(
        out: OutputStream,
        flags: Int,
        width: Int,
        height: Int,
        ptsMicros: Long,
        payload: ByteArray,
        offset: Int = 0,
        length: Int = payload.size
    ) {
        val dos = DataOutputStream(out)
        dos.writeInt(MAGIC)
        dos.writeInt(flags)
        dos.writeShort(width)
        dos.writeShort(height)
        dos.writeLong(ptsMicros)
        dos.writeInt(length)
        dos.write(payload, offset, length)
        dos.flush()
    }

    fun readPacket(ins: InputStream): H264Packet? {
        val dis = DataInputStream(ins)
        val magic = try {
            dis.readInt()
        } catch (_: EOFException) {
            return null
        }
        if (magic != MAGIC) {
            throw IllegalStateException("Invalid H.264 frame header magic: 0x${Integer.toHexString(magic)}")
        }
        val flags = dis.readInt()
        val width = dis.readUnsignedShort()
        val height = dis.readUnsignedShort()
        val pts = dis.readLong()
        val len = dis.readInt()
        if (len <= 0 || len > MAX_FRAME_BYTES) {
            throw IllegalStateException("Invalid H.264 frame length: $len")
        }
        val buf = ByteArray(len)
        dis.readFully(buf)
        return H264Packet(flags = flags, width = width, height = height, ptsMicros = pts, data = buf)
    }
}
