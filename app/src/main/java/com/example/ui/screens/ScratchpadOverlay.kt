package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixOff
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.ScratchpadStyle
import com.example.ui.theme.*

private data class ScratchStroke(
    val points: List<Offset>,
    val color: Color,
    val widthPx: Float
)

/**
 * Quick Scratchpad Sheet ("صفحة مسودة بيانية") overlaying the active PDF lesson so a teacher
 * can solve a math problem on Blank, Lined, or Cartesian Graph paper and return in 1 tap
 * to the exact PDF page without ever leaving the viewer.
 */
@Composable
fun ScratchpadOverlay(
    style: ScratchpadStyle,
    onSelectStyle: (ScratchpadStyle) -> Unit,
    onCloseToPdf: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strokes = remember { mutableStateListOf<ScratchStroke>() }
    var activePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var selectedColor by remember { mutableStateOf(Color(0xFF0F172A)) }
    var isEraser by remember { mutableStateOf(false) }

    val padColors = remember {
        listOf(
            Color(0xFF0F172A),
            Color(0xFF1D4ED8),
            Color(0xFFDC2626),
            Color(0xFF059669),
            Color(0xFFD97706)
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFF8FAFC))
            .testTag("scratchpad_overlay")
    ) {
        // Drawing Canvas with Blank / Lined / Cartesian Graph background
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isEraser, selectedColor) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            if (isEraser) {
                                strokes.removeAll { s -> s.points.any { p -> (p - offset).getDistance() < 34f } }
                            } else {
                                activePoints = listOf(offset)
                            }
                        },
                        onDrag = { change, _ ->
                            val pos = change.position
                            if (isEraser) {
                                strokes.removeAll { s -> s.points.any { p -> (p - pos).getDistance() < 34f } }
                            } else {
                                activePoints = activePoints + pos
                            }
                        },
                        onDragEnd = {
                            if (!isEraser && activePoints.size >= 2) {
                                strokes.add(ScratchStroke(activePoints, selectedColor, 5.5f))
                            }
                            activePoints = emptyList()
                        },
                        onDragCancel = { activePoints = emptyList() }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            when (style) {
                ScratchpadStyle.BLANK -> Unit
                ScratchpadStyle.LINED -> {
                    val step = 46f
                    var y = 110f
                    while (y < h) {
                        drawLine(Color(0xFFCBD5E1), Offset(0f, y), Offset(w, y), strokeWidth = 1.4f)
                        y += step
                    }
                    // Vertical margin line
                    drawLine(Color(0xFFFCA5A5), Offset(w - 72f, 0f), Offset(w - 72f, h), strokeWidth = 2f)
                }
                ScratchpadStyle.GRAPH -> {
                    val step = 40f
                    val cx = w / 2f
                    val cy = h / 2f
                    var x = cx % step
                    while (x < w) {
                        drawLine(Color(0xFFE2E8F0), Offset(x, 0f), Offset(x, h), strokeWidth = 1.2f)
                        x += step
                    }
                    var y = cy % step
                    while (y < h) {
                        drawLine(Color(0xFFE2E8F0), Offset(0f, y), Offset(w, y), strokeWidth = 1.2f)
                        y += step
                    }
                    // Bold Cartesian X and Y axes
                    drawLine(Color(0xFF334155), Offset(0f, cy), Offset(w, cy), strokeWidth = 2.6f)
                    drawLine(Color(0xFF334155), Offset(cx, 0f), Offset(cx, h), strokeWidth = 2.6f)
                }
            }

            // Saved strokes
            strokes.forEach { s ->
                drawScratchPath(s.points, s.color, s.widthPx)
            }
            // Live active stroke
            if (activePoints.size >= 2) {
                drawScratchPath(activePoints, selectedColor, 5.5f)
            }
        }

        // Top Floating Control Bar (1-Tap Return to PDF + Background Style Chips)
        Surface(
            color = NavyBackground.copy(alpha = 0.94f),
            shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Button(
                    onClick = onCloseToPdf,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("scratchpad_return_pdf_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("العودة للصفحة", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScratchpadStyle.entries.forEach { st ->
                        val selected = style == st
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectStyle(st) },
                            label = { Text(st.arabicLabel, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BrandBlue.copy(alpha = 0.25f),
                                selectedLabelColor = Color.White,
                                containerColor = NavySurface,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }
            }
        }

        // Bottom Compact Pen / Colors / Eraser / Undo / Clear Pill
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = NavySurface.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, NavyBorderHighlight),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 14.dp, start = 12.dp, end = 12.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                padColors.forEach { color ->
                    val sel = !isEraser && selectedColor == color
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(if (sel) 2.5.dp else 1.dp, if (sel) TvFocusCyan else Color.White, CircleShape)
                            .clickable {
                                isEraser = false
                                selectedColor = color
                            }
                    )
                }

                IconButton(onClick = { isEraser = !isEraser }) {
                    Icon(
                        imageVector = if (isEraser) Icons.Default.Edit else Icons.Default.AutoFixOff,
                        contentDescription = if (isEraser) "قلم" else "ممحاة",
                        tint = if (isEraser) TvFocusCyan else TextPrimary
                    )
                }
                IconButton(
                    onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) },
                    enabled = strokes.isNotEmpty()
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "تراجع", tint = if (strokes.isNotEmpty()) TextPrimary else TextMuted)
                }
                IconButton(
                    onClick = { strokes.clear() },
                    enabled = strokes.isNotEmpty()
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "مسح المسودة", tint = StatusRed)
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawScratchPath(
    pts: List<Offset>,
    color: Color,
    widthPx: Float
) {
    val path = Path().apply {
        moveTo(pts.first().x, pts.first().y)
        for (i in 1 until pts.size) {
            lineTo(pts[i].x, pts[i].y)
        }
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = widthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}
