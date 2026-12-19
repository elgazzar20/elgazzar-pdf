package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.KeystoneCorner
import com.example.data.KeystoneState
import com.example.projector.KeystoneProjectionEngine
import com.example.ui.theme.*
import kotlin.math.hypot

/**
 * Full-Screen 4-Corner Keystone Calibration Overlay for Elgazzar PDF.
 * - Renders a high-contrast neon green calibration rectangle, grid, and center crosshairs over the wall.
 * - Touch Mode (Phone): Drag any of the 4 glowing corner handles directly.
 * - Remote D-Pad Mode (HY300A Projector):
 *     * OK / ENTER cycles active corner (أعلى يسار -> أعلى يمين -> أسفل يمين -> أسفل يسار)
 *     * Directional Arrows move active corner smoothly with 1x (دقيق) or 5x (سريع) step toggle
 *     * BACK saves & exits immediately.
 */
@Composable
fun KeystoneCalibrationOverlayScreen(
    keystone: KeystoneState,
    onUpdateKeystone: (KeystoneState) -> Unit,
    onResetKeystone: () -> Unit,
    onDone: () -> Unit
) {
    BackHandler { onDone() }

    // 0=TL, 1=TR, 2=BR, 3=BL
    var activeCorner by remember { mutableIntStateOf(0) }
    var fastStep by remember { mutableStateOf(false) }

    val cornerNames = remember { listOf("أعلى يسار", "أعلى يمين", "أسفل يمين", "أسفل يسار") }
    val latestKeystone by rememberUpdatedState(keystone)
    val latestOnUpdate by rememberUpdatedState(onUpdateKeystone)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try { focusRequester.requestFocus() } catch (_: Exception) {}
    }

    fun nudgeActiveCorner(dx: Float, dy: Float) {
        val cur = latestKeystone
        val minSpan = KeystoneProjectionEngine.MIN_QUAD_SPAN
        val updated = when (activeCorner) {
            0 -> cur.copy(
                topLeft = KeystoneCorner(
                    (cur.topLeft.x + dx).coerceIn(0f, (cur.topRight.x - minSpan).coerceAtLeast(0f)),
                    (cur.topLeft.y + dy).coerceIn(0f, (cur.bottomLeft.y - minSpan).coerceAtLeast(0f))
                )
            )
            1 -> cur.copy(
                topRight = KeystoneCorner(
                    (cur.topRight.x + dx).coerceIn((cur.topLeft.x + minSpan).coerceAtMost(1f), 1f),
                    (cur.topRight.y + dy).coerceIn(0f, (cur.bottomRight.y - minSpan).coerceAtLeast(0f))
                )
            )
            2 -> cur.copy(
                bottomRight = KeystoneCorner(
                    (cur.bottomRight.x + dx).coerceIn((cur.bottomLeft.x + minSpan).coerceAtMost(1f), 1f),
                    (cur.bottomRight.y + dy).coerceIn((cur.topRight.y + minSpan).coerceAtMost(1f), 1f)
                )
            )
            else -> cur.copy(
                bottomLeft = KeystoneCorner(
                    (cur.bottomLeft.x + dx).coerceIn(0f, (cur.bottomRight.x - minSpan).coerceAtLeast(0f)),
                    (cur.bottomLeft.y + dy).coerceIn((cur.topLeft.y + minSpan).coerceAtMost(1f), 1f)
                )
            )
        }
        latestOnUpdate(KeystoneProjectionEngine.sanitizeKeystoneState(updated))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val step = if (fastStep) 0.022f else 0.005f
                when (ev.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        activeCorner = (activeCorner + 1) % 4; true
                    }
                    Key.DirectionLeft -> {
                        nudgeActiveCorner(-step, 0f); true
                    }
                    Key.DirectionRight -> {
                        nudgeActiveCorner(step, 0f); true
                    }
                    Key.DirectionUp -> {
                        nudgeActiveCorner(0f, -step); true
                    }
                    Key.DirectionDown -> {
                        nudgeActiveCorner(0f, step); true
                    }
                    Key.Menu -> {
                        fastStep = !fastStep; true
                    }
                    Key.Back, Key.Escape -> {
                        onDone(); true
                    }
                    else -> false
                }
            }
            .testTag("keystone_calibration_overlay")
    ) {
        // Interactive Full-Wall Green Calibration Grid & Draggable 4 Corners
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val pts = KeystoneProjectionEngine.computeDestinationCornersNorm(latestKeystone)
                            val corners = listOf(
                                Offset(pts[0] * w, pts[1] * h),
                                Offset(pts[2] * w, pts[3] * h),
                                Offset(pts[4] * w, pts[5] * h),
                                Offset(pts[6] * w, pts[7] * h)
                            )
                            activeCorner = corners.indices.minByOrNull { idx ->
                                hypot(corners[idx].x - start.x, corners[idx].y - start.y)
                            } ?: 0
                        }
                    ) { change, drag ->
                        change.consume()
                        val dx = drag.x / size.width.toFloat().coerceAtLeast(1f)
                        val dy = drag.y / size.height.toFloat().coerceAtLeast(1f)
                        nudgeActiveCorner(dx, dy)
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val dst = KeystoneProjectionEngine.computeDestinationCornersNorm(keystone)
            val tl = Offset(dst[0] * w, dst[1] * h)
            val tr = Offset(dst[2] * w, dst[3] * h)
            val br = Offset(dst[4] * w, dst[5] * h)
            val bl = Offset(dst[6] * w, dst[7] * h)

            val neonGreen = Color(0xFF22C55E)
            val activeCyan = Color(0xFF38BDF8)

            // Subtle reference full-frame outline
            drawRect(
                color = Color.White.copy(alpha = 0.16f),
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                )
            )

            // Warped calibration quadrilateral fill & neon border
            val quadPath = Path().apply {
                moveTo(tl.x, tl.y)
                lineTo(tr.x, tr.y)
                lineTo(br.x, br.y)
                lineTo(bl.x, bl.y)
                close()
            }
            drawPath(quadPath, neonGreen.copy(alpha = 0.12f))
            drawPath(quadPath, neonGreen, style = Stroke(width = 3.dp.toPx()))

            // Internal alignment grid (3x3) interpolated in perspective quad
            for (i in 1..2) {
                val t = i / 3f
                val leftPt = Offset(tl.x + (bl.x - tl.x) * t, tl.y + (bl.y - tl.y) * t)
                val rightPt = Offset(tr.x + (br.x - tr.x) * t, tr.y + (br.y - tr.y) * t)
                drawLine(neonGreen.copy(alpha = 0.45f), leftPt, rightPt, strokeWidth = 1.5.dp.toPx())

                val topPt = Offset(tl.x + (tr.x - tl.x) * t, tl.y + (tr.y - tl.y) * t)
                val botPt = Offset(bl.x + (br.x - bl.x) * t, bl.y + (br.y - bl.y) * t)
                drawLine(neonGreen.copy(alpha = 0.45f), topPt, botPt, strokeWidth = 1.5.dp.toPx())
            }

            // Center crosshairs
            val cx = (tl.x + tr.x + br.x + bl.x) / 4f
            val cy = (tl.y + tr.y + br.y + bl.y) / 4f
            drawLine(neonGreen, Offset(cx - 28f, cy), Offset(cx + 28f, cy), strokeWidth = 2.dp.toPx())
            drawLine(neonGreen, Offset(cx, cy - 28f), Offset(cx, cy + 28f), strokeWidth = 2.dp.toPx())
            drawCircle(neonGreen, radius = 16.dp.toPx(), center = Offset(cx, cy), style = Stroke(2.dp.toPx()))

            // 4 Corner Handles
            listOf(tl, tr, br, bl).forEachIndexed { idx, pt ->
                val isSelected = idx == activeCorner
                val color = if (isSelected) activeCyan else neonGreen
                if (isSelected) {
                    drawCircle(activeCyan.copy(alpha = 0.28f), radius = 34.dp.toPx(), center = pt)
                }
                drawCircle(Color.Black, radius = 17.dp.toPx(), center = pt)
                drawCircle(color, radius = 17.dp.toPx(), center = pt, style = Stroke(width = 3.5.dp.toPx()))
                drawCircle(color, radius = 5.dp.toPx(), center = pt)
            }
        }

        // Compact Floating Center/Bottom HUD Controls
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = NavySurface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, NavyBorderHighlight),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp)
                .widthIn(max = 560.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "الزاوية النشطة: ${cornerNames[activeCorner]} • اسحب الزوايا أو استخدم أسهم الريموت (OK للتبديل)",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { activeCorner = (activeCorner + 1) % 4 },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("الزاوية التالية", maxLines = 1) }

                    OutlinedButton(
                        onClick = { fastStep = !fastStep },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (fastStep) StatusAmber else NavyBorderHighlight),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text(if (fastStep) "5x سريع" else "1x دقيق", color = if (fastStep) StatusAmber else TextPrimary) }

                    IconButton(
                        onClick = onResetKeystone,
                        modifier = Modifier.testTag("keystone_overlay_reset_btn")
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = "إعادة ضبط الزوايا", tint = StatusAmber)
                    }

                    Button(
                        onClick = onDone,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = StatusGreen),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("keystone_overlay_done_btn")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = NavyBackground, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("حفظ", color = NavyBackground)
                    }
                }
            }
        }
    }
}
