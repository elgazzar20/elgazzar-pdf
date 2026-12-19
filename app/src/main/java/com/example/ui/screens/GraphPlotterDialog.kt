package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.MathExpressionParser
import com.example.data.GraphStampAnnotation
import com.example.data.NormPoint
import com.example.ui.theme.*
import java.util.UUID

/**
 * Interactive Function Graph Plotter (راسم الدوال البيانية) with pure-Kotlin safe parser,
 * numbered axes, grid, zoom, root & y-intercept calculation, and "تثبيت على الصفحة" stamping.
 */
@Composable
fun GraphPlotterDialog(
    canStampOnPage: Boolean,
    onStampOnPage: (GraphStampAnnotation) -> Unit,
    onDismiss: () -> Unit
) {
    var expression by remember { mutableStateOf("x^2 - 2") }
    var rangeHalf by remember { mutableStateOf(6.0) }
    var selectedCurveColor by remember { mutableStateOf(TvFocusCyan) }

    val parser = remember(expression) { MathExpressionParser(expression) }
    val valid = remember(expression) { parser.isValid() }
    val yIntercept = remember(expression) { parser.evaluate(0.0) }
    val roots = remember(expression, rangeHalf) {
        if (valid) parser.findApproximateRoots(-rangeHalf, rangeHalf) else emptyList()
    }

    val presets = remember {
        listOf("x^2 - 2", "sin(x)", "cos(x)", "tan(x)", "abs(x)", "sqrt(x)", "1/x", "log(x)", "exp(x)", "x^3 - 3x")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = NavySurface,
            border = BorderStroke(1.dp, NavyBorderHighlight),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 680.dp)
                .padding(12.dp)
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
                    Text("راسم الدوال البيانية", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary)
                    }
                }

                // LTR Math Expression Input
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = expression,
                        onValueChange = { expression = it },
                        label = { Text("f(x) =") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                        isError = !valid && expression.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("graph_expression_input")
                    )
                }

                // Preset Functions Strip
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(presets) { fn ->
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            FilterChip(
                                selected = expression == fn,
                                onClick = { expression = fn },
                                label = { Text(fn, fontFamily = MonoFontFamily) }
                            )
                        }
                    }
                }

                // Live Interactive Graph Canvas
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = NavyBackground,
                    border = BorderStroke(1.dp, NavyBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(230.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        val w = size.width
                        val h = size.height
                        val xMin = -rangeHalf
                        val xMax = rangeHalf
                        val yMin = -rangeHalf * (h / w.coerceAtLeast(1f))
                        val yMax = -yMin

                        val mapX: (Double) -> Float = { x -> (((x - xMin) / (xMax - xMin)) * w).toFloat() }
                        val mapY: (Double) -> Float = { y -> (h - ((y - yMin) / (yMax - yMin)) * h).toFloat() }

                        // Grid
                        val step = if (rangeHalf > 10) 2 else 1
                        for (gx in xMin.toInt()..xMax.toInt() step step) {
                            val px = mapX(gx.toDouble())
                            drawLine(NavyBorder, Offset(px, 0f), Offset(px, h), strokeWidth = 1f)
                        }
                        for (gy in yMin.toInt()..yMax.toInt() step step) {
                            val py = mapY(gy.toDouble())
                            drawLine(NavyBorder, Offset(0f, py), Offset(w, py), strokeWidth = 1f)
                        }

                        // Axes
                        val x0 = mapX(0.0)
                        val y0 = mapY(0.0)
                        drawLine(TextSecondary, Offset(0f, y0), Offset(w, y0), strokeWidth = 2.dp.toPx())
                        drawLine(TextSecondary, Offset(x0, 0f), Offset(x0, h), strokeWidth = 2.dp.toPx())

                        // Curve
                        if (valid) {
                            val path = Path()
                            var started = false
                            val samples = 260
                            for (i in 0..samples) {
                                val x = xMin + (xMax - xMin) * i / samples
                                val y = parser.evaluate(x)
                                if (y.isNaN() || y.isInfinite() || y < yMin * 2.5 || y > yMax * 2.5) {
                                    started = false
                                    continue
                                }
                                val px = mapX(x)
                                val py = mapY(y).coerceIn(0f, h)
                                if (!started) {
                                    path.moveTo(px, py)
                                    started = true
                                } else {
                                    path.lineTo(px, py)
                                }
                            }
                            drawPath(path, selectedCurveColor, style = Stroke(width = 3.dp.toPx()))

                            // Highlight roots on X-axis
                            roots.forEach { r ->
                                drawCircle(StatusAmber, radius = 5.dp.toPx(), center = Offset(mapX(r), y0))
                            }
                            // Highlight Y-intercept
                            if (!yIntercept.isNaN() && !yIntercept.isInfinite() && yIntercept in yMin..yMax) {
                                drawCircle(StatusGreen, radius = 5.dp.toPx(), center = Offset(x0, mapY(yIntercept)))
                            }
                        }
                    }
                }

                // Roots & Y-Intercept readout + Zoom
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            val yText = if (yIntercept.isNaN() || yIntercept.isInfinite()) "—" else String.format("%.2f", yIntercept)
                            val rText = if (roots.isEmpty()) "—" else roots.joinToString(", ") { String.format("%.2f", it) }
                            Text("f(0) = $yText   |   Roots: $rText", style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily), color = TextSecondary)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { rangeHalf = (rangeHalf * 0.75).coerceAtLeast(2.0) }) {
                            Icon(Icons.Default.Add, contentDescription = "تكبير الرسم البياني", tint = TvFocusCyan)
                        }
                        IconButton(onClick = { rangeHalf = (rangeHalf * 1.35).coerceAtMost(24.0) }) {
                            Icon(Icons.Default.Remove, contentDescription = "تصغير الرسم البياني", tint = TvFocusCyan)
                        }
                    }
                }

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("إغلاق")
                    }
                    if (canStampOnPage) {
                        Button(
                            onClick = {
                                onStampOnPage(
                                    GraphStampAnnotation(
                                        id = UUID.randomUUID().toString(),
                                        expression = expression,
                                        center = NormPoint(0.5f, 0.5f),
                                        xMin = -rangeHalf,
                                        xMax = rangeHalf,
                                        yMin = -rangeHalf * 0.7,
                                        yMax = rangeHalf * 0.7,
                                        colorArgb = selectedCurveColor.toArgb().toLong()
                                    )
                                )
                                onDismiss()
                            },
                            enabled = valid,
                            colors = ButtonDefaults.buttonColors(containerColor = HeroEmeraldEnd),
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("stamp_graph_on_page_btn")
                        ) {
                            Icon(Icons.Default.PushPin, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تثبيت على الصفحة")
                        }
                    }
                }
            }
        }
    }
}
