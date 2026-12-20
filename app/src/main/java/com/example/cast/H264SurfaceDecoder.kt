package com.example.cast

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Phase 7.1: Hardware-Accelerated H.264 (`video/avc`) Surface Decoder for HY300A Projector.
 * Uses Allwinner H713 / Mali-G31 hardware VPU directly onto a Surface (TextureView / SurfaceView),
 * keeping CPU usage well under 50% and RAM footprint minimal on 1 GB RAM projectors.
 */
class H264SurfaceDecoder {

    private var decoder: MediaCodec? = null
    private var configuredW = 0
    private var configuredH = 0
    private var lastSpsPps: ByteArray? = null
    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null

    fun startDecodingStream(
        inputStream: InputStream,
        outputSurface: Surface,
        onResolutionChanged: (width: Int, height: Int, fps: Int) -> Unit = { _, _, _ -> },
        onStreamClosed: () -> Unit = {}
    ) {
        stop()
        lastSpsPps = null
        running.set(true)
        workerThread = Thread({
            var frames = 0
            var secStart = System.currentTimeMillis()
            val outInfo = MediaCodec.BufferInfo()
            try {
                while (running.get()) {
                    val pkt = H264StreamProtocol.readPacket(inputStream) ?: break
                    if (pkt.isConfig) {
                        lastSpsPps = pkt.data
                        ensureConfigured(pkt.width, pkt.height, outputSurface, pkt.data, forceReconfigure = true)
                        onResolutionChanged(pkt.width, pkt.height, 0)
                        // Skip re-queuing the exact same SPS/PPS already supplied in csd-0
                        // (prevents faults on Allwinner H713 OMX.allwinner.video.decoder.avc).
                        continue
                    }
                    val cfgBytes = lastSpsPps ?: continue
                    val codec = ensureConfigured(pkt.width, pkt.height, outputSurface, cfgBytes, forceReconfigure = false)
                        ?: continue

                    val inIdx = codec.dequeueInputBuffer(15_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        inBuf?.clear()
                        inBuf?.put(pkt.data)
                        val codecFlags = if (pkt.isKeyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        codec.queueInputBuffer(inIdx, 0, pkt.data.size, pkt.ptsMicros, codecFlags)
                    }

                    // Drain decoded frames immediately onto the projector surface (zero-copy!)
                    while (running.get()) {
                        val outIdx = codec.dequeueOutputBuffer(outInfo, 0L)
                        if (outIdx >= 0) {
                            codec.releaseOutputBuffer(outIdx, true)
                            frames++
                        } else {
                            break
                        }
                    }

                    val now = System.currentTimeMillis()
                    if (now - secStart >= 1000L) {
                        onResolutionChanged(configuredW, configuredH, frames)
                        frames = 0
                        secStart = now
                    }
                }
            } catch (_: Exception) {
            } finally {
                releaseCodec()
                running.set(false)
                onStreamClosed()
            }
        }, "ElgazzarH264Decoder").apply { start() }
    }

    private fun ensureConfigured(
        w: Int,
        h: Int,
        surface: Surface,
        spsPps: ByteArray,
        forceReconfigure: Boolean
    ): MediaCodec? {
        if (!forceReconfigure && decoder != null && w == configuredW && h == configuredH) return decoder
        releaseCodec()
        if (w <= 0 || h <= 0) return null
        return try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }
                setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(spsPps))
            }
            val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, surface, null, 0)
            codec.start()
            configuredW = w
            configuredH = h
            decoder = codec
            codec
        } catch (_: Exception) {
            null
        }
    }

    fun stop() {
        running.set(false)
        runCatching { workerThread?.interrupt() }
        runCatching { workerThread?.join(400L) }
        releaseCodec()
        workerThread = null
    }

    private fun releaseCodec() {
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        decoder = null
        configuredW = 0
        configuredH = 0
    }
}
