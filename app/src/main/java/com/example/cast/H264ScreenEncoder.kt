package com.example.cast

import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Bundle
import android.view.Surface
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Phase 7.1 & 7.2: Hardware-Accelerated H.264 (`video/avc`) Screen Capture Encoder.
 * - Zero Bitmap/JPEG CPU copies: `VirtualDisplay` renders straight into `MediaCodec.createInputSurface()`.
 * - Tuned for <150ms classroom latency over Mobile Hotspot, LAN, Wi-Fi Direct, or USB Cable.
 */
class H264ScreenEncoder(
    private val mediaProjection: MediaProjection,
    private val width: Int,
    private val height: Int,
    private val densityDpi: Int,
    private val fps: Int = 24,
    private val initialBitrateBps: Int = 2_200_000
) {
    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var drainThread: Thread? = null
    private val running = AtomicBoolean(false)

    @Volatile
    private var cachedSpsPps: ByteArray? = null

    fun start(outputStreamProvider: () -> OutputStream?, onStats: (fps: Int, kbps: Int) -> Unit = { _, _ -> }, onError: (String) -> Unit = {}) {
        if (!running.compareAndSet(false, true)) return
        try {
            // Align to 16-pixel macroblock boundaries so Qualcomm/MediaTek encoders and
            // Allwinner H713 hardware H.264 decoders never reject portrait phone dimensions.
            val evenW = ((width / 16) * 16).coerceAtLeast(320)
            val evenH = ((height / 16) * 16).coerceAtLeast(320)
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, evenW, evenH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, initialBitrateBps)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }
            }

            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()

            encoder = codec
            inputSurface = surface
            virtualDisplay = mediaProjection.createVirtualDisplay(
                "ElgazzarH264Cast",
                evenW,
                evenH,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                null
            )

            drainThread = Thread({
                drainLoop(codec, evenW, evenH, outputStreamProvider, onStats, onError)
            }, "ElgazzarH264Drain").apply { start() }
        } catch (e: Exception) {
            running.set(false)
            stop()
            onError(e.message ?: "تعذر تشغيل مشفر الفيديو H.264")
        }
    }

    fun requestSyncFrame() {
        runCatching {
            val b = Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }
            encoder?.setParameters(b)
        }
    }

    fun updateBitrate(newBitrateBps: Int) {
        runCatching {
            val b = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, newBitrateBps.coerceIn(500_000, 5_000_000))
            }
            encoder?.setParameters(b)
        }
    }

    private fun drainLoop(
        codec: MediaCodec,
        w: Int,
        h: Int,
        outputStreamProvider: () -> OutputStream?,
        onStats: (Int, Int) -> Unit,
        onError: (String) -> Unit
    ) {
        val info = MediaCodec.BufferInfo()
        var framesInSec = 0
        var bytesInSec = 0L
        var secStart = System.currentTimeMillis()
        var lastStream: OutputStream? = null

        while (running.get()) {
            try {
                val outIndex = codec.dequeueOutputBuffer(info, 15_000L)
                if (outIndex >= 0) {
                    val encoded = codec.getOutputBuffer(outIndex)
                    if (encoded != null && info.size > 0) {
                        encoded.position(info.offset)
                        encoded.limit(info.offset + info.size)
                        val data = ByteArray(info.size)
                        encoded.get(data)

                        val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        val isKey = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                        if (isConfig) {
                            cachedSpsPps = data
                        }

                        val out = outputStreamProvider()
                        if (out != null) {
                            // Re-send cached SPS/PPS automatically whenever a new client socket connects
                            if (out !== lastStream) {
                                lastStream = out
                                cachedSpsPps?.let { cfg ->
                                    H264StreamProtocol.writePacket(
                                        out,
                                        H264StreamProtocol.FLAG_CODEC_CONFIG,
                                        w,
                                        h,
                                        0L,
                                        cfg
                                    )
                                }
                                requestSyncFrame()
                            }
                            val pFlags = (if (isConfig) H264StreamProtocol.FLAG_CODEC_CONFIG else 0) or
                                (if (isKey) H264StreamProtocol.FLAG_KEY_FRAME else 0)
                            H264StreamProtocol.writePacket(out, pFlags, w, h, info.presentationTimeUs, data)
                            framesInSec++
                            bytesInSec += data.size
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                }

                val now = System.currentTimeMillis()
                if (now - secStart >= 1000L) {
                    val kbps = ((bytesInSec * 8L) / 1000L).toInt()
                    onStats(framesInSec, kbps)
                    framesInSec = 0
                    bytesInSec = 0L
                    secStart = now
                }
            } catch (e: Exception) {
                if (running.get()) {
                    onError(e.message ?: "انقطع بث H.264")
                }
                break
            }
        }
    }

    fun stop() {
        running.set(false)
        runCatching { drainThread?.join(500L) }
        runCatching { virtualDisplay?.release() }
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        runCatching { inputSurface?.release() }
        drainThread = null
        virtualDisplay = null
        encoder = null
        inputSurface = null
    }
}
