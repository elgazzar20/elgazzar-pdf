package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.KeystoneCorner
import com.example.data.KeystoneState
import com.example.projector.CameraKeystoneAnalyzer
import com.example.projector.DetectedWallQuad
import com.example.ui.theme.*
import kotlin.math.hypot

/**
 * Phone Camera-Assisted Auto-Keystone Dialog.
 * 1. Captures a photo of the projected screen on the wall (or picks an existing wall photo).
 * 2. Detects the bright quadrilateral automatically and displays 4 draggable green corners.
 * 3. Computes inverse perspective offsets and applies locally + sends wirelessly to projector!
 */
@Composable
fun CameraKeystoneDialog(
    detectedQuad: DetectedWallQuad?,
    isAnalyzing: Boolean,
    hasConnectedProjector: Boolean,
    currentKeystone: KeystoneState,
    onCapturePhoto: () -> Unit,
    onPickPhoto: () -> Unit,
    onApplyAndSend: (KeystoneState, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var tl by remember(detectedQuad) { mutableStateOf(detectedQuad?.topLeft ?: KeystoneCorner(0.15f, 0.15f)) }
    var tr by remember(detectedQuad) { mutableStateOf(detectedQuad?.topRight ?: KeystoneCorner(0.85f, 0.15f)) }
    var bl by remember(detectedQuad) { mutableStateOf(detectedQuad?.bottomLeft ?: KeystoneCorner(0.12f, 0.85f)) }
    var br by remember(detectedQuad) { mutableStateOf(detectedQuad?.bottomRight ?: KeystoneCorner(0.88f, 0.85f)) }
    var activeHandle by remember { mutableIntStateOf(0) }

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
                .widthIn(max = 560.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("التصحيح التلقائي بكاميرا الهاتف", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary)
                    }
                }

                if (isAnalyzing) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(color = BrandBlue)
                            Text("جاري رصد زوايا شاشة العرض على الحائط...", color = TextSecondary)
                        }
                    }
                } else if (detectedQuad == null) {
                    Text(
                        text = "وجّه كاميرا هاتفك نحو شاشة البروجكتور المعروضة على الحائط، وسيقوم Elgazzar PDF برصد الزوايا الأربع وحساب التصحيح الهندسي تلقائيًا.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onCapturePhoto,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .testTag("camera_keystone_capture_btn")
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("تصوير الحائط")
                        }
                        OutlinedButton(
                            onClick = onPickPhoto,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, NavyBorderHighlight),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .testTag("camera_keystone_gallery_btn")
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = TextPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("اختيار صورة", color = TextPrimary)
                        }
                    }
                } else {
                    Text(
                        text = detectedQuad.confidenceHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusGreen
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black)
                    ) {
                        if (!detectedQuad.previewBitmap.isRecycled) {
                            Image(
                                bitmap = detectedQuad.previewBitmap.asImageBitmap(),
                                contentDescription = "صورة شاشة العرض على الحائط",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(detectedQuad) {
                                    detectDragGestures(
                                        onDragStart = { start ->
                                            val w = size.width.toFloat().coerceAtLeast(1f)
                                            val h = size.height.toFloat().coerceAtLeast(1f)
                                            val pts = listOf(
                                                Offset(tl.x * w, tl.y * h),
                                                Offset(tr.x * w, tr.y * h),
                                                Offset(br.x * w, br.y * h),
                                                Offset(bl.x * w, bl.y * h)
                                            )
                                            activeHandle = pts.indices.minByOrNull { i ->
                                                hypot(pts[i].x - start.x, pts[i].y - start.y)
                                            } ?: 0
                                        }
                                    ) { change, drag ->
                                        change.consume()
                                        val dx = drag.x / size.width.toFloat().coerceAtLeast(1f)
                                        val dy = drag.y / size.height.toFloat().coerceAtLeast(1f)
                                        val minSpan = 0.15f
                                        when (activeHandle) {
                                            0 -> tl = KeystoneCorner(
                                                (tl.x + dx).coerceIn(0.02f, (tr.x - minSpan).coerceAtLeast(0.02f)),
                                                (tl.y + dy).coerceIn(0.02f, (bl.y - minSpan).coerceAtLeast(0.02f))
                                            )
                                            1 -> tr = KeystoneCorner(
                                                (tr.x + dx).coerceIn((tl.x + minSpan).coerceAtMost(0.98f), 0.98f),
                                                (tr.y + dy).coerceIn(0.02f, (br.y - minSpan).coerceAtLeast(0.02f))
                                            )
                                            2 -> br = KeystoneCorner(
                                                (br.x + dx).coerceIn((bl.x + minSpan).coerceAtMost(0.98f), 0.98f),
                                                (br.y + dy).coerceIn((tr.y + minSpan).coerceAtMost(0.98f), 0.98f)
                                            )
                                            else -> bl = KeystoneCorner(
                                                (bl.x + dx).coerceIn(0.02f, (br.x - minSpan).coerceAtLeast(0.02f)),
                                                (bl.y + dy).coerceIn((tl.y + minSpan).coerceAtMost(0.98f), 0.98f)
                                            )
                                        }
                                    }
                                }
                        ) {
                            val w = size.width
                            val h = size.height
                            val pTL = Offset(tl.x * w, tl.y * h)
                            val pTR = Offset(tr.x * w, tr.y * h)
                            val pBR = Offset(br.x * w, br.y * h)
                            val pBL = Offset(bl.x * w, bl.y * h)

                            val quad = Path().apply {
                                moveTo(pTL.x, pTL.y)
                                lineTo(pTR.x, pTR.y)
                                lineTo(pBR.x, pBR.y)
                                lineTo(pBL.x, pBL.y)
                                close()
                            }
                            drawPath(quad, Color(0xFF22C55E).copy(alpha = 0.16f))
                            drawPath(quad, Color(0xFF22C55E), style = Stroke(3.dp.toPx()))
                            listOf(pTL, pTR, pBR, pBL).forEachIndexed { i, pt ->
                                val c = if (i == activeHandle) TvFocusCyan else Color(0xFF22C55E)
                                drawCircle(Color.Black, radius = 14.dp.toPx(), center = pt)
                                drawCircle(c, radius = 14.dp.toPx(), center = pt, style = Stroke(3.dp.toPx()))
                                drawCircle(c, radius = 4.dp.toPx(), center = pt)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCapturePhoto,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(0.85f).heightIn(min = 50.dp)
                        ) { Text("إعادة التصوير") }

                        Button(
                            onClick = {
                                val compensated = CameraKeystoneAnalyzer.computeCompensationKeystone(
                                    wallTL = tl,
                                    wallTR = tr,
                                    wallBL = bl,
                                    wallBR = br,
                                    base = currentKeystone
                                )
                                onApplyAndSend(compensated, hasConnectedProjector)
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = StatusGreen),
                            modifier = Modifier
                                .weight(1.35f)
                                .heightIn(min = 50.dp)
                                .testTag("camera_keystone_apply_btn")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = NavyBackground)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (hasConnectedProjector) "تطبيق وإرسال للبروجكتور" else "تطبيق التصحيح",
                                color = NavyBackground,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
