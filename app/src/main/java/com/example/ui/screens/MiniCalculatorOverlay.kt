package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.core.MathExpressionParser
import com.example.ui.theme.*
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Compact floating Scientific Calculator overlay inside the Math & Annotation Toolkit.
 * Reuses [MathExpressionParser] and offers a 1-tap "إدراج الناتج" stamp onto the active PDF slide.
 */
@Composable
fun MiniCalculatorOverlay(
    onStampResult: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expr by remember { mutableStateOf("") }
    var lastResult by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf<List<String>>(emptyList()) }

    val formatter = remember {
        DecimalFormat("#.######", DecimalFormatSymbols(Locale.US))
    }

    val livePreview = remember(expr) {
        if (expr.isBlank()) null
        else {
            val v = MathExpressionParser(expr).evaluate(0.0)
            if (v.isNaN() || v.isInfinite()) null else formatter.format(v)
        }
    }

    fun evaluateNow() {
        val v = MathExpressionParser(expr).evaluate(0.0)
        if (!v.isNaN() && !v.isInfinite()) {
            val formatted = formatter.format(v)
            val entry = "$expr = $formatted"
            history = (listOf(entry) + history).distinct().take(5)
            lastResult = formatted
        } else {
            lastResult = "خطأ"
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = NavySurface.copy(alpha = 0.96f),
        border = BorderStroke(1.5.dp, BrandBlue.copy(alpha = 0.65f)),
        shadowElevation = 12.dp,
        modifier = modifier
            .widthIn(min = 290.dp, max = 350.dp)
            .testTag("mini_calculator_overlay")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "آلة حاسبة علمية",
                    style = MaterialTheme.typography.titleSmall,
                    color = TvFocusCyan
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("close_mini_calc_btn")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "إغلاق الآلة الحاسبة", tint = TextSecondary)
                }
            }

            // LTR Expression + Live Result Display
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NavyBackground,
                    border = BorderStroke(1.dp, NavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = expr.ifBlank { "0" },
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.End
                        )
                        val displayRes = lastResult ?: livePreview
                        if (displayRes != null) {
                            Text(
                                text = "= $displayRes",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = StatusGreen,
                                maxLines = 1,
                                textAlign = TextAlign.End
                            )
                        }
                    }
                }
            }

            // Optional recent history pills
            if (history.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(history) { item ->
                        AssistChip(
                            onClick = {
                                expr = item.substringBefore(" =").trim()
                                lastResult = item.substringAfter("= ").trim()
                            },
                            label = {
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                    maxLines = 1
                                )
                            }
                        )
                    }
                }
            }

            // Scientific Functions Row (LTR)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    val sciTokens = listOf("sin(", "cos(", "tan(", "√(", "^", "π", "(", ")", "log(", "abs(")
                    items(sciTokens) { tok ->
                        CalcKey(
                            label = tok,
                            containerColor = NavySurfaceElevated,
                            contentColor = TvFocusCyan,
                            onClick = {
                                lastResult = null
                                expr += tok
                            },
                            modifier = Modifier.widthIn(min = 48.dp)
                        )
                    }
                }

                // 4-Column Main Numeric Keypad
                val rows = listOf(
                    listOf("7", "8", "9", "÷"),
                    listOf("4", "5", "6", "×"),
                    listOf("1", "2", "3", "-"),
                    listOf("C", "0", ".", "+")
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            row.forEach { key ->
                                val isOp = key in listOf("÷", "×", "-", "+")
                                val isClear = key == "C"
                                CalcKey(
                                    label = key,
                                    containerColor = when {
                                        isClear -> BrandRed.copy(alpha = 0.22f)
                                        isOp -> BrandBlue.copy(alpha = 0.25f)
                                        else -> NavySurfaceElevated
                                    },
                                    contentColor = when {
                                        isClear -> BrandRed
                                        isOp -> TvFocusCyan
                                        else -> TextPrimary
                                    },
                                    onClick = {
                                        if (isClear) {
                                            expr = ""
                                            lastResult = null
                                        } else {
                                            lastResult = null
                                            expr += key
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Bottom Action Row: Backspace | = | إدراج الناتج
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                if (expr.isNotEmpty()) {
                                    expr = expr.dropLast(1)
                                    lastResult = null
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = NavySurfaceElevated,
                            border = BorderStroke(1.dp, NavyBorder),
                            modifier = Modifier
                                .height(48.dp)
                                .width(52.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "حذف آخر رمز", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }

                        CalcKey(
                            label = "=",
                            containerColor = BrandBlue,
                            contentColor = Color.White,
                            onClick = { evaluateNow() },
                            modifier = Modifier.width(64.dp)
                        )

                        Button(
                            onClick = {
                                val resVal = lastResult ?: livePreview
                                if (resVal != null && resVal != "خطأ") {
                                    val stamp = if (expr.isNotBlank()) "$expr = $resVal" else resVal
                                    onStampResult(stamp)
                                    onClose()
                                } else {
                                    evaluateNow()
                                }
                            },
                            enabled = (lastResult != null && lastResult != "خطأ") || livePreview != null,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = StatusGreen),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("calc_stamp_result_btn")
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إدراج الناتج", color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalcKey(
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(1.dp, NavyBorder),
        modifier = modifier.height(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                color = contentColor,
                maxLines = 1
            )
        }
    }
}
