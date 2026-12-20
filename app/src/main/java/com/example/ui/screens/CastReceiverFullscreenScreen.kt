package com.example.ui.screens

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.cast.H264ReceiverServer
import com.example.data.DisplayFilter
import com.example.projector.KeystoneProjectionEngine
import com.example.ui.AppUiState
import com.example.ui.components.buildCombinedColorMatrixValues
import com.example.ui.theme.BrandBlue
import com.example.ui.theme.NavySurface
import com.example.ui.theme.TextPrimary
import com.example.ui.viewer.ImmersiveFullscreenEffect

/**
 * Fullscreen Screen-Mirroring Receiver with REAL 4-Corner Keystone Perspective Warp
 * AND live Picture Calibration ColorMatrix filter (Hardware H.264 primary + JPEG fallback).
 */
@Composable
fun CastReceiverFullscreenScreen(
    state: AppUiState,
    h264Receiver: H264ReceiverServer? = null,
    onExit: () -> Unit
) {
    ImmersiveFullscreenEffect(enabled = true)
    BackHandler { onExit() }
    val bmp = state.castReceiverFrame
    val isH264Active = state.h264ReceiverStatus.isStreaming && h264Receiver != null
    val colorMatrixVals = remember(state.calibration) {
        buildCombinedColorMatrixValues(DisplayFilter.NORMAL, state.calibration)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable { onExit() }
    ) {
        if (isH264Active && h264Receiver != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    TextureView(context).apply {
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                h264Receiver.attachSurface(Surface(st))
                                if (width > 0 && height > 0) {
                                    setTransform(KeystoneProjectionEngine.buildWarpMatrix(width.toFloat(), height.toFloat(), state.keystone))
                                }
                            }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                                if (width > 0 && height > 0) {
                                    setTransform(KeystoneProjectionEngine.buildWarpMatrix(width.toFloat(), height.toFloat(), state.keystone))
                                }
                            }
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                h264Receiver.detachSurface()
                                return true
                            }
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                        }
                    }
                },
                update = { tv ->
                    if (tv.width > 0 && tv.height > 0) {
                        tv.setTransform(KeystoneProjectionEngine.buildWarpMatrix(tv.width.toFloat(), tv.height.toFloat(), state.keystone))
                    }
                }
            )
        } else if (bmp != null && !bmp.isRecycled) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cw = size.width
                val ch = size.height
                val warp = KeystoneProjectionEngine.buildWarpMatrix(cw, ch, state.keystone)
                val scale = minOf(cw / bmp.width.coerceAtLeast(1), ch / bmp.height.coerceAtLeast(1))
                val drawW = bmp.width * scale
                val drawH = bmp.height * scale
                val left = (cw - drawW) / 2f
                val top = (ch - drawH) / 2f

                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    native.save()
                    native.concat(warp)
                    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                    colorMatrixVals?.let { vals ->
                        paint.colorFilter = android.graphics.ColorMatrixColorFilter(vals)
                    }
                    native.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), paint)
                    native.restore()
                }
            }
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(color = BrandBlue)
                Text("بانتظار إطار البث من الهاتف...", color = TextPrimary)
            }
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = NavySurface.copy(alpha = 0.72f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(12.dp)
        ) {
            Text(
                text = "Elgazzar PDF · ${state.castReceiver.fps} FPS · اضغط للخروج",
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}
