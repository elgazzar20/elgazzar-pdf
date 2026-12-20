package com.example.network

import android.app.Activity
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.cast.H264ScreenEncoder
import com.example.cast.H264StreamProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

data class ScreenSenderStatus(
    val isCasting: Boolean = false,
    val targetIp: String = "",
    val resolutionLabel: String = "540p",
    val fps: Int = 0,
    val lastError: String? = null
)

/**
 * Android 14-16 compliant MediaProjection Foreground Service for smooth Hotspot Screen Mirroring
 * tuned for HY300A (720p / 540p / 480p @ adaptive 12-20 fps JPEG frames).
 */
class ScreenCastService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var h264Encoder: H264ScreenEncoder? = null
    private var h264Socket: Socket? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val isEncoding = AtomicBoolean(false)

    private var targetIp = ""
    private var targetPin = ""
    private var targetHeight = 540
    private var targetFps = 15
    private var jpegQuality = 62
    private var consecutiveFailures = 0
    private var lastFrameSentAt = 0L
    private var framesSentInSecond = 0
    private var fpsWindowStart = System.currentTimeMillis()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCasting()
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        targetIp = intent?.getStringExtra(EXTRA_TARGET_IP).orEmpty()
        targetPin = intent?.getStringExtra(EXTRA_TARGET_PIN).orEmpty()
        targetHeight = intent?.getIntExtra(EXTRA_HEIGHT, 540) ?: 540
        targetFps = intent?.getIntExtra(EXTRA_FPS, 15) ?: 15

        if (resultCode != Activity.RESULT_OK || resultData == null || targetIp.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        startProjection(resultCode, resultData)
        return START_NOT_STICKY
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mpm.getMediaProjection(resultCode, data) ?: run {
                stopSelf()
                return
            }
            mediaProjection = projection

            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val isLowRam = am?.isLowRamDevice == true
            val metrics = resources.displayMetrics
            val aspect = metrics.widthPixels.toFloat() / metrics.heightPixels.coerceAtLeast(1).toFloat()
            val maxAllowedH = if (isLowRam) 480 else 720
            val capH = ((targetHeight.coerceIn(360, maxAllowedH) / 16) * 16).coerceAtLeast(352)
            val capW = ((((capH * aspect).toInt() + 8) / 16) * 16).coerceAtLeast(320)
            jpegQuality = if (isLowRam) 50 else 62

            captureThread = HandlerThread("ElgazzarCastCapture").apply { start() }
            captureHandler = Handler(captureThread!!.looper)

            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    stopCasting()
                    stopSelf()
                }
            }
            projectionCallback = callback
            projection.registerCallback(callback, captureHandler)

            // Phase 7.1 Primary Path: Hardware H.264 MediaCodec over direct TCP port 8082 (5-10x lighter than JPEG!)
            // MUST execute socket.connect() off the main thread to avoid NetworkOnMainThreadException!
            val capHandler = captureHandler!!
            capHandler.post {
                val h264Started = tryStartHardwareH264(projection, capW, capH, metrics.densityDpi, isLowRam)
                if (!h264Started && mediaProjection != null) {
                    startJpegFallback(projection, capW, capH, metrics.densityDpi, isLowRam, capHandler)
                }
            }
        } catch (e: Exception) {
            _status.value = ScreenSenderStatus(isCasting = false, lastError = e.message)
            stopCasting()
            stopSelf()
        }
    }

    private fun startJpegFallback(
        projection: MediaProjection,
        capW: Int,
        capH: Int,
        densityDpi: Int,
        isLowRam: Boolean,
        capHandler: Handler
    ) {
        try {
            val reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2)
            imageReader = reader
            val effectiveFps = if (isLowRam) minOf(targetFps, 10) else targetFps.coerceIn(8, 24)
            val minIntervalMs = 1000L / effectiveFps.coerceAtLeast(6)

            reader.setOnImageAvailableListener({ ir ->
                val image = try {
                    ir.acquireLatestImage()
                } catch (_: Exception) {
                    null
                } ?: return@setOnImageAvailableListener
                val now = System.currentTimeMillis()
                if (now - lastFrameSentAt < minIntervalMs || !isEncoding.compareAndSet(false, true)) {
                    image.close()
                    return@setOnImageAvailableListener
                }
                lastFrameSentAt = now
                try {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * image.width
                    val paddedW = image.width + rowPadding / pixelStride

                    val fullBmp = Bitmap.createBitmap(paddedW, image.height, Bitmap.Config.ARGB_8888)
                    fullBmp.copyPixelsFromBuffer(buffer)
                    val cropped = if (paddedW != image.width) {
                        Bitmap.createBitmap(fullBmp, 0, 0, image.width, image.height).also { fullBmp.recycle() }
                    } else {
                        fullBmp
                    }
                    val baos = ByteArrayOutputStream(40 * 1024)
                    cropped.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
                    cropped.recycle()

                    val ok = LanClient.pushScreenFrameSync(targetIp, targetPin, baos.toByteArray())
                    if (ok) {
                        consecutiveFailures = 0
                        if (!isLowRam && jpegQuality < 64) jpegQuality = (jpegQuality + 2).coerceAtMost(64)
                    } else {
                        consecutiveFailures++
                        if (consecutiveFailures >= 3) jpegQuality = (jpegQuality - 6).coerceAtLeast(42)
                    }
                    framesSentInSecond++
                    val elapsed = System.currentTimeMillis() - fpsWindowStart
                    if (elapsed >= 1000L) {
                        _status.value = ScreenSenderStatus(
                            isCasting = true,
                            targetIp = targetIp,
                            resolutionLabel = "${image.width}x${image.height}",
                            fps = framesSentInSecond,
                            lastError = if (ok) null else "إعادة محاولة الاتصال بـ $targetIp..."
                        )
                        framesSentInSecond = 0
                        fpsWindowStart = System.currentTimeMillis()
                    }
                } catch (e: Exception) {
                    _status.value = _status.value.copy(lastError = e.message)
                } finally {
                    try { image.close() } catch (_: Exception) {}
                    isEncoding.set(false)
                }
            }, capHandler)

            virtualDisplay = projection.createVirtualDisplay(
                "ElgazzarCastVirtualDisplay",
                capW,
                capH,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                capHandler
            )

            _status.value = ScreenSenderStatus(
                isCasting = true,
                targetIp = targetIp,
                resolutionLabel = "${capW}x${capH}",
                fps = 0
            )
        } catch (e: Exception) {
            _status.value = ScreenSenderStatus(isCasting = false, lastError = e.message)
            stopCasting()
            stopSelf()
        }
    }

    private fun tryStartHardwareH264(
        projection: MediaProjection,
        capW: Int,
        capH: Int,
        densityDpi: Int,
        isLowRam: Boolean
    ): Boolean {
        return try {
            val sock = Socket()
            sock.tcpNoDelay = true
            sock.sendBufferSize = 256 * 1024
            sock.connect(InetSocketAddress(targetIp, H264StreamProtocol.DEFAULT_H264_PORT), 1800)
            h264Socket = sock
            val outStream: OutputStream = sock.getOutputStream()
            val encFps = if (isLowRam) 20 else targetFps.coerceIn(20, 30)
            val bitrate = if (isLowRam) 1_600_000 else 2_500_000
            val enc = H264ScreenEncoder(
                mediaProjection = projection,
                width = capW,
                height = capH,
                densityDpi = densityDpi,
                fps = encFps,
                initialBitrateBps = bitrate
            )
            h264Encoder = enc
            val startedAt = System.currentTimeMillis()
            val fallbackTriggered = AtomicBoolean(false)
            enc.start(
                outputStreamProvider = { if (sock.isConnected && !sock.isClosed) outStream else null },
                onStats = { fpsNow, kbps ->
                    _status.value = ScreenSenderStatus(
                        isCasting = true,
                        targetIp = targetIp,
                        resolutionLabel = "H.264 ${capW}x${capH} (${kbps}kbps)",
                        fps = fpsNow
                    )
                },
                onError = { err ->
                    _status.value = _status.value.copy(lastError = err)
                    // If projector rejected H.264 within first 5 seconds, switch cleanly to HTTP JPEG!
                    if (System.currentTimeMillis() - startedAt < 5_000L && fallbackTriggered.compareAndSet(false, true)) {
                        runCatching { h264Encoder?.stop() }
                        runCatching { h264Socket?.close() }
                        h264Encoder = null
                        h264Socket = null
                        val handler = captureHandler
                        if (handler != null && mediaProjection != null) {
                            handler.post {
                                startJpegFallback(projection, capW, capH, densityDpi, isLowRam, handler)
                            }
                        }
                    }
                }
            )
            _status.value = ScreenSenderStatus(
                isCasting = true,
                targetIp = targetIp,
                resolutionLabel = "H.264 ${capW}x${capH}",
                fps = encFps
            )
            true
        } catch (_: Exception) {
            runCatching { h264Socket?.close() }
            h264Socket = null
            false
        }
    }

    private fun stopCasting() {
        try { h264Encoder?.stop() } catch (_: Exception) {}
        try { h264Socket?.close() } catch (_: Exception) {}
        h264Encoder = null
        h264Socket = null
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { imageReader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        try {
            projectionCallback?.let { cb -> mediaProjection?.unregisterCallback(cb) }
        } catch (_: Exception) {}
        try { mediaProjection?.stop() } catch (_: Exception) {}
        try { captureThread?.quitSafely() } catch (_: Exception) {}
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        } else {
            @Suppress("DEPRECATION")
            try { stopForeground(true) } catch (_: Exception) {}
        }
        virtualDisplay = null
        imageReader = null
        projectionCallback = null
        mediaProjection = null
        captureThread = null
        captureHandler = null
        isEncoding.set(false)
        _status.value = ScreenSenderStatus(isCasting = false)
    }

    override fun onDestroy() {
        stopCasting()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.cast_service_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenCastService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.cast_service_notification_title))
            .setContentText(getString(R.string.cast_service_notification_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, getString(R.string.cast_stop_action), stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "elgazzar_screen_cast"
        private const val NOTIF_ID = 4080
        const val ACTION_STOP = "com.example.network.STOP_CAST"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_TARGET_IP = "target_ip"
        const val EXTRA_TARGET_PIN = "target_pin"
        const val EXTRA_HEIGHT = "target_height"
        const val EXTRA_FPS = "target_fps"

        private val _status = MutableStateFlow(ScreenSenderStatus())
        val status: StateFlow<ScreenSenderStatus> = _status.asStateFlow()

        fun start(
            context: Context,
            resultCode: Int,
            data: Intent,
            targetIp: String,
            pin: String,
            heightPx: Int,
            fps: Int
        ) {
            val intent = Intent(context, ScreenCastService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
                putExtra(EXTRA_TARGET_IP, targetIp)
                putExtra(EXTRA_TARGET_PIN, pin)
                putExtra(EXTRA_HEIGHT, heightPx)
                putExtra(EXTRA_FPS, fps)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ScreenCastService::class.java).setAction(ACTION_STOP))
        }
    }
}
