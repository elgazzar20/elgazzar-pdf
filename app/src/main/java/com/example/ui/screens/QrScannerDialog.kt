package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.atomic.AtomicBoolean

data class ParsedProjectorQr(
    val ip: String,
    val port: Int,
    val pin: String
)

fun parseProjectorQrPayload(raw: String): ParsedProjectorQr? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    return try {
        val uri = Uri.parse(if (trimmed.startsWith("http")) trimmed else "http://$trimmed")
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val port = if (uri.port > 0) uri.port else 8080
        val pin = uri.getQueryParameter("pin").orEmpty()
        ParsedProjectorQr(ip = host, port = port, pin = pin)
    } catch (_: Exception) {
        null
    }
}

/**
 * Lightweight in-app Camera2 + ZXing QR Code Scanner (zero CameraX / Play Services bloat).
 * Scans the Projector's `http://IP:8080/?pin=XXXX` QR code in < 0.5s and pairs immediately.
 */
@SuppressLint("MissingPermission")
@Composable
fun QrScannerDialog(
    onQrParsed: (ParsedProjectorQr) -> Unit,
    onDismiss: () -> Unit
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val scannedOnce = remember { AtomicBoolean(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    var cameraDevice by remember { mutableStateOf<CameraDevice?>(null) }
    var captureSession by remember { mutableStateOf<CameraCaptureSession?>(null) }
    var imageReader by remember { mutableStateOf<ImageReader?>(null) }
    var bgThread by remember { mutableStateOf<HandlerThread?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { captureSession?.close() }
            runCatching { cameraDevice?.close() }
            runCatching { imageReader?.close() }
            runCatching { bgThread?.quitSafely() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = NavyBackground,
            border = BorderStroke(1.dp, NavyBorderHighlight),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 480.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = TvFocusCyan)
                        Text("مسح رمز QR من البروجكتور", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(310.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    if (cameraError != null) {
                        Text(cameraError!!, color = StatusAmber, modifier = Modifier.padding(16.dp))
                    } else {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { context ->
                                val reader = MultiFormatReader().apply {
                                    setHints(
                                        mapOf(
                                            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                                            DecodeHintType.TRY_HARDER to true
                                        )
                                    )
                                }
                                TextureView(context).apply {
                                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                            st.setDefaultBufferSize(640, 480)
                                            val previewSurface = Surface(st)
                                            val thread = HandlerThread("ElgazzarQrCam").apply { start() }
                                            bgThread = thread
                                            val handler = Handler(thread.looper)

                                            val ir = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2)
                                            imageReader = ir
                                            var lastScanAt = 0L
                                            ir.setOnImageAvailableListener({ r ->
                                                val img = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return@setOnImageAvailableListener
                                                try {
                                                    val now = System.currentTimeMillis()
                                                    if (scannedOnce.get() || now - lastScanAt < 180L) return@setOnImageAvailableListener
                                                    lastScanAt = now
                                                    val yPlane = img.planes[0]
                                                    val yBuf = yPlane.buffer
                                                    val rowStride = yPlane.rowStride
                                                    val w = img.width
                                                    val h = img.height
                                                    val yBytes = ByteArray(w * h)
                                                    if (rowStride == w) {
                                                        yBuf.get(yBytes)
                                                    } else {
                                                        val row = ByteArray(rowStride)
                                                        for (y in 0 until h) {
                                                            val toRead = minOf(rowStride, yBuf.remaining())
                                                            yBuf.get(row, 0, toRead)
                                                            System.arraycopy(row, 0, yBytes, y * w, w)
                                                        }
                                                    }
                                                    val src = PlanarYUVLuminanceSource(yBytes, w, h, 0, 0, w, h, false)
                                                    val res = runCatching {
                                                        reader.decodeWithState(BinaryBitmap(HybridBinarizer(src)))
                                                    }.getOrNull()
                                                    reader.reset()
                                                    val text = res?.text
                                                    if (!text.isNullOrBlank()) {
                                                        val parsed = parseProjectorQrPayload(text)
                                                        if (parsed != null && scannedOnce.compareAndSet(false, true)) {
                                                            mainHandler.post { onQrParsed(parsed) }
                                                        }
                                                    }
                                                } finally {
                                                    img.close()
                                                }
                                            }, handler)

                                            try {
                                                val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                                                val camId = cm.cameraIdList.firstOrNull { id ->
                                                    cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                                                        CameraCharacteristics.LENS_FACING_BACK
                                                } ?: cm.cameraIdList.firstOrNull()
                                                if (camId == null) {
                                                    mainHandler.post { cameraError = "لا توجد كاميرا متاحة على هذا الجهاز" }
                                                    return
                                                }
                                                cm.openCamera(camId, object : CameraDevice.StateCallback() {
                                                    override fun onOpened(camera: CameraDevice) {
                                                        cameraDevice = camera
                                                        try {
                                                            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                                                addTarget(previewSurface)
                                                                addTarget(ir.surface)
                                                                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                                            }
                                                            @Suppress("DEPRECATION")
                                                            camera.createCaptureSession(
                                                                listOf(previewSurface, ir.surface),
                                                                object : CameraCaptureSession.StateCallback() {
                                                                    override fun onConfigured(session: CameraCaptureSession) {
                                                                        captureSession = session
                                                                        runCatching { session.setRepeatingRequest(req.build(), null, handler) }
                                                                    }
                                                                    override fun onConfigureFailed(session: CameraCaptureSession) {
                                                                        mainHandler.post { cameraError = "تعذر تشغيل معاينة الكاميرا" }
                                                                    }
                                                                },
                                                                handler
                                                            )
                                                        } catch (e: Exception) {
                                                            mainHandler.post { cameraError = e.message ?: "خطأ في الكاميرا" }
                                                        }
                                                    }

                                                    override fun onDisconnected(camera: CameraDevice) {
                                                        runCatching { camera.close() }
                                                    }

                                                    override fun onError(camera: CameraDevice, error: Int) {
                                                        runCatching { camera.close() }
                                                        mainHandler.post { cameraError = "تعذر فتح الكاميرا (كود $error)" }
                                                    }
                                                }, handler)
                                            } catch (e: Exception) {
                                                mainHandler.post { cameraError = e.message ?: "امنح صلاحية الكاميرا أولاً" }
                                            }
                                        }

                                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true
                                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                                    }
                                }
                            }
                        )

                        // Target alignment box
                        Box(
                            modifier = Modifier
                                .size(190.dp)
                                .border(2.5.dp, TvFocusCyan, RoundedCornerShape(18.dp))
                        )
                    }
                }

                Text(
                    text = "افتح تبويب (بث ومشاركة) على البروجكتور ووجّه الكاميرا نحو رمز QR للربط الفوري بدون كتابة IP.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}
