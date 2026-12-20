package com.example.math.calculator

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.theme.*

/**
 * Phase 8.1: Complete 10-Mode FX-991EX ClassWiz-inspired Scientific Calculator UI.
 * Covers COMP (with S<=>D exact fraction/surd toggle, DEG/RAD/GRAD, Ans/M), CMPLX, BASE-N,
 * MATRIX (up to 4x4), VECTOR (2D/3D), STAT & Regression, DIST, TABLE, EQUATION & Inequality, and CALCULUS (∫, d/dx, Σ, Π).
 */
@Composable
fun Fx991CalculatorSheet(
    onStampResult: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var mode by remember { mutableStateOf(Fx991Mode.CALCULATE) }
    var angleUnit by remember { mutableStateOf(AngleUnit.DEG) }
    var showExactSymbolic by remember { mutableStateOf(true) }
    var ansMemory by remember { mutableDoubleStateOf(0.0) }
    var mMemory by remember { mutableDoubleStateOf(0.0) }
    var stampOutput by remember { mutableStateOf("") }

    // Mode 1: COMP state
    var expr by remember { mutableStateOf("") }
    var compDecimal by remember { mutableStateOf<Double?>(null) }

    // Mode 2..10 compact inputs
    var fieldA by remember(mode) { mutableStateOf(defaultFieldA(mode)) }
    var fieldB by remember(mode) { mutableStateOf(defaultFieldB(mode)) }
    var fieldC by remember(mode) { mutableStateOf(defaultFieldC(mode)) }
    var subOp by remember(mode) { mutableStateOf(defaultSubOp(mode)) }
    var modeResultText by remember(mode) { mutableStateOf("") }

    fun evalComp() {
        val vars = mapOf("Ans" to ansMemory, "M" to mMemory)
        val v = Fx991MathCore.evaluateExpression(expr, angleUnit, vars)
        compDecimal = v
        if (v.isFinite()) {
            ansMemory = v
            val sym = if (showExactSymbolic) Fx991MathCore.detectSymbolicForm(v) else null
            val display = sym ?: Fx991MathCore.formatNumber(v)
            stampOutput = "$expr = $display"
        } else {
            stampOutput = ""
        }
    }

    fun evalSpecializedMode() {
        val out = runSpecializedCalculation(mode, subOp, fieldA, fieldB, fieldC, angleUnit)
        modeResultText = out
        stampOutput = out
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = NavySurface.copy(alpha = 0.98f),
        border = BorderStroke(1.5.dp, BrandBlue.copy(alpha = 0.7f)),
        shadowElevation = 14.dp,
        modifier = modifier.widthIn(min = 310.dp, max = 395.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top ClassWiz bar: Title + DEG/RAD/GRAD + S<=>D + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("حاسبة FX-991 العلمية", style = MaterialTheme.typography.titleSmall, color = TvFocusCyan)
                    Text("${mode.code}: ${mode.arabicTitle}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    AssistChip(
                        onClick = {
                            angleUnit = AngleUnit.entries[(angleUnit.ordinal + 1) % AngleUnit.entries.size]
                        },
                        label = { Text(angleUnit.label, style = MaterialTheme.typography.labelSmall) }
                    )
                    AssistChip(
                        onClick = { showExactSymbolic = !showExactSymbolic },
                        leadingIcon = { Icon(Icons.Default.SwapHoriz, null, Modifier.size(14.dp)) },
                        label = { Text("S⇔D", style = MaterialTheme.typography.labelSmall) }
                    )
                    IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary)
                    }
                }
            }

            // 10-Mode ClassWiz Selector Strip
            LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                items(Fx991Mode.entries) { m ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { mode = m },
                        label = { Text("${m.code}:${m.badge}", style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            if (mode == Fx991Mode.CALCULATE) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = NavyBackground,
                        border = BorderStroke(1.dp, NavyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.End) {
                            Text(
                                text = expr.ifBlank { "0" },
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                color = TextPrimary,
                                textAlign = TextAlign.End
                            )
                            val v = compDecimal
                            if (v != null) {
                                val exact = if (showExactSymbolic) Fx991MathCore.detectSymbolicForm(v) else null
                                Text(
                                    text = "= " + (exact ?: Fx991MathCore.formatNumber(v)),
                                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily, fontWeight = FontWeight.Bold),
                                    color = StatusGreen
                                )
                            }
                        }
                    }

                    val sci = listOf("sin(", "cos(", "tan(", "asin(", "√(", "^", "π", "e", "ln(", "log(", "Ans", "(", ")")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(sci) { t ->
                            SmallKey(t, TvFocusCyan) { expr += t }
                        }
                    }

                    val keypad = listOf(
                        listOf("7", "8", "9", "÷", "AC"),
                        listOf("4", "5", "6", "×", "M+"),
                        listOf("1", "2", "3", "-", "MR"),
                        listOf("0", ".", "(-)", "+", "=")
                    )
                    keypad.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            row.forEach { k ->
                                SmallKey(
                                    label = k,
                                    tint = when (k) {
                                        "AC" -> BrandRed
                                        "=" -> Color.White
                                        "÷", "×", "-", "+", "M+", "MR" -> TvFocusCyan
                                        else -> TextPrimary
                                    },
                                    bg = if (k == "=") BrandBlue else NavySurfaceElevated,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    when (k) {
                                        "AC" -> { expr = ""; compDecimal = null; stampOutput = "" }
                                        "(-)" -> expr += "-"
                                        "M+" -> { evalComp(); compDecimal?.takeIf { it.isFinite() }?.let { mMemory += it } }
                                        "MR" -> expr += "M"
                                        "=" -> evalComp()
                                        else -> expr += k
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Modes 2..10 Guided Structured Inputs
                val ops = subOpsForMode(mode)
                if (ops.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(ops) { op ->
                            FilterChip(selected = subOp == op, onClick = { subOp = op }, label = { Text(op, style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                }
                OutlinedTextField(
                    value = fieldA,
                    onValueChange = { fieldA = it },
                    label = { Text(labelA(mode)) },
                    singleLine = mode != Fx991Mode.MATRIX,
                    modifier = Modifier.fillMaxWidth()
                )
                if (needsFieldB(mode)) {
                    OutlinedTextField(
                        value = fieldB,
                        onValueChange = { fieldB = it },
                        label = { Text(labelB(mode)) },
                        singleLine = mode != Fx991Mode.MATRIX,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (needsFieldC(mode)) {
                    OutlinedTextField(
                        value = fieldC,
                        onValueChange = { fieldC = it },
                        label = { Text(labelC(mode)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Button(
                    onClick = { evalSpecializedMode() },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("احسب (${mode.arabicTitle})")
                }
                if (modeResultText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = NavyBackground,
                        border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = modeResultText,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                            color = StatusGreen,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            // Bottom Row: Backspace (in COMP) + Stamp Result onto PDF
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mode == Fx991Mode.CALCULATE) {
                    OutlinedButton(
                        onClick = { if (expr.isNotEmpty()) expr = expr.dropLast(1) },
                        modifier = Modifier.height(44.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "حذف", modifier = Modifier.size(18.dp))
                    }
                }
                Button(
                    onClick = {
                        if (stampOutput.isBlank()) {
                            if (mode == Fx991Mode.CALCULATE) evalComp() else evalSpecializedMode()
                        }
                        if (stampOutput.isNotBlank()) {
                            onStampResult(stampOutput)
                            onClose()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusGreen),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("إدراج على الصفحة", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun SmallKey(
    label: String,
    tint: Color,
    bg: Color = NavySurfaceElevated,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = bg,
        border = BorderStroke(1.dp, NavyBorder),
        modifier = modifier.height(42.dp).widthIn(min = 44.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
            Text(label, color = tint, style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily), maxLines = 1)
        }
    }
}

private fun subOpsForMode(m: Fx991Mode): List<String> = when (m) {
    Fx991Mode.COMPLEX -> listOf("+", "-", "×", "÷", "قطبي r∠θ", "مرافق")
    Fx991Mode.BASE_N -> listOf("تحويل", "AND", "OR", "XOR", "<<", ">>")
    Fx991Mode.MATRIX -> listOf("det(A)", "inv(A)", "trans(A)", "A + B", "A × B")
    Fx991Mode.VECTOR -> listOf("A · B", "A × B", "زاوية ∠", "|A| وحدة")
    Fx991Mode.STATISTICS -> listOf("1-Var", "انحدار خطي", "انحدار تربيعي", "أسي e")
    Fx991Mode.DISTRIBUTION -> listOf("Normal CDF", "InvNormal", "Binomial PMF", "Poisson PMF")
    Fx991Mode.TABLE -> listOf("جدول f,g")
    Fx991Mode.EQUATION -> listOf("كثيرة حدود = 0", "نظام خطي", "متباينة > 0", "متباينة ≤ 0")
    Fx991Mode.CALCULUS -> listOf("تكامل ∫", "مشتقة d/dx", "مجموع Σ", "جداء Π")
    else -> emptyList()
}

private fun defaultSubOp(m: Fx991Mode) = subOpsForMode(m).firstOrNull().orEmpty()

private fun defaultFieldA(m: Fx991Mode) = when (m) {
    Fx991Mode.COMPLEX -> "3, 4"
    Fx991Mode.BASE_N -> "255"
    Fx991Mode.MATRIX -> "2, 1; 5, 3"
    Fx991Mode.VECTOR -> "1, 2, 3"
    Fx991Mode.STATISTICS -> "10, 12, 15, 18, 20"
    Fx991Mode.DISTRIBUTION -> "1.96"
    Fx991Mode.TABLE -> "x^2 - 2*x"
    Fx991Mode.EQUATION -> "1, -5, 6"
    Fx991Mode.CALCULUS -> "x^2"
    else -> ""
}

private fun defaultFieldB(m: Fx991Mode) = when (m) {
    Fx991Mode.COMPLEX -> "1, -2"
    Fx991Mode.BASE_N -> "DEC"
    Fx991Mode.MATRIX -> "1, 0; 0, 1"
    Fx991Mode.VECTOR -> "4, -1, 2"
    Fx991Mode.STATISTICS -> "2, 4, 5, 7, 9"
    Fx991Mode.DISTRIBUTION -> "0, 1"
    Fx991Mode.TABLE -> "2*x + 1"
    Fx991Mode.EQUATION -> "2, 1; 1, -1 | 5, 1"
    Fx991Mode.CALCULUS -> "0, 3"
    else -> ""
}

private fun defaultFieldC(m: Fx991Mode) = if (m == Fx991Mode.TABLE) "-2, 3, 1" else "15"

private fun needsFieldB(m: Fx991Mode) = m != Fx991Mode.CALCULATE
private fun needsFieldC(m: Fx991Mode) = m == Fx991Mode.TABLE || m == Fx991Mode.BASE_N
private fun labelA(m: Fx991Mode) = when (m) {
    Fx991Mode.COMPLEX -> "العدد الأول (a, b)"
    Fx991Mode.BASE_N -> "العدد الأول"
    Fx991Mode.MATRIX -> "مصفوفة A (صفوف بـ ; وعناصر بـ ,)"
    Fx991Mode.VECTOR -> "متجه A (x, y, z)"
    Fx991Mode.STATISTICS -> "قيم X (مفصولة بفاصلة)"
    Fx991Mode.DISTRIBUTION -> "قيمة x أو المساحة (أو k)"
    Fx991Mode.TABLE -> "الدالة f(x)"
    Fx991Mode.EQUATION -> "معاملات كثيرة الحدود a,b,c..."
    Fx991Mode.CALCULUS -> "الدالة بدلالة x"
    else -> ""
}

private fun labelB(m: Fx991Mode) = when (m) {
    Fx991Mode.COMPLEX -> "العدد الثاني (c, d)"
    Fx991Mode.BASE_N -> "النظام الحالي (DEC / HEX / BIN / OCT)"
    Fx991Mode.MATRIX -> "مصفوفة B"
    Fx991Mode.VECTOR -> "متجه B (x, y, z)"
    Fx991Mode.STATISTICS -> "قيم Y (للانحدار)"
    Fx991Mode.DISTRIBUTION -> "المعلمات (μ,σ أو n,p أو λ)"
    Fx991Mode.TABLE -> "الدالة g(x) (اختياري)"
    Fx991Mode.EQUATION -> "للنظام الخطي: A | B (مثال 2,1;1,-1 | 5,1)"
    Fx991Mode.CALCULUS -> "الحدود (a, b) أو نقطة الاشتقاق x0"
    else -> ""
}

private fun labelC(m: Fx991Mode) = if (m == Fx991Mode.TABLE) "البداية، النهاية، الخطوة" else "العدد الثاني للعملية المنطقية"

private fun runSpecializedCalculation(
    mode: Fx991Mode,
    op: String,
    aStr: String,
    bStr: String,
    cStr: String,
    unit: AngleUnit
): String = runCatching {
    fun nums(s: String) = s.split(',').mapNotNull { it.trim().toDoubleOrNull() }
    fun parseMat(s: String) = s.split(';').filter { it.isNotBlank() }.map { nums(it).toDoubleArray() }.toTypedArray()

    when (mode) {
        Fx991Mode.COMPLEX -> {
            val a = nums(aStr); val b = nums(bStr)
            val z1 = ComplexNum(a.getOrElse(0) { 0.0 }, a.getOrElse(1) { 0.0 })
            val z2 = ComplexNum(b.getOrElse(0) { 0.0 }, b.getOrElse(1) { 0.0 })
            when (op) {
                "+" -> "${(z1 + z2).formatRect()}  (${(z1 + z2).formatPolar(unit)})"
                "-" -> (z1 - z2).formatRect()
                "×" -> "${(z1 * z2).formatRect()}  (${(z1 * z2).formatPolar(unit)})"
                "÷" -> (z1 / z2).formatRect()
                "قطبي r∠θ" -> z1.formatPolar(unit)
                else -> z1.conjugate().formatRect()
            }
        }
        Fx991Mode.BASE_N -> {
            val radix = BaseNRadix.entries.firstOrNull { it.label.equals(bStr.trim(), true) } ?: BaseNRadix.DEC
            val v1 = Fx991StatsAndModes.parseBaseN(aStr, radix).getOrThrow()
            val v = if (op == "تحويل") v1 else {
                val v2 = Fx991StatsAndModes.parseBaseN(cStr, radix).getOrDefault(0)
                Fx991StatsAndModes.evalBaseNOp(v1, v2, op)
            }
            "DEC=${Fx991StatsAndModes.formatBaseN(v, BaseNRadix.DEC)} | HEX=${Fx991StatsAndModes.formatBaseN(v, BaseNRadix.HEX)}\nBIN=${Fx991StatsAndModes.formatBaseN(v, BaseNRadix.BIN)} | OCT=${Fx991StatsAndModes.formatBaseN(v, BaseNRadix.OCT)}"
        }
        Fx991Mode.MATRIX -> {
            val mA = parseMat(aStr)
            fun fmtM(m: Array<DoubleArray>) = m.joinToString("\n") { r -> r.joinToString("  ") { Fx991MathCore.formatNumber(it) } }
            when (op) {
                "det(A)" -> "det(A) = ${Fx991MathCore.formatNumber(Fx991Solvers.matrixDeterminant(mA).getOrThrow())}"
                "inv(A)" -> fmtM(Fx991Solvers.matrixInverse(mA).getOrThrow())
                "trans(A)" -> fmtM(Fx991Solvers.matrixTranspose(mA))
                "A + B" -> fmtM(Fx991Solvers.matrixAdd(mA, parseMat(bStr)).getOrThrow())
                else -> fmtM(Fx991Solvers.matrixMultiply(mA, parseMat(bStr)).getOrThrow())
            }
        }
        Fx991Mode.VECTOR -> {
            val vA = nums(aStr).toDoubleArray(); val vB = nums(bStr).toDoubleArray()
            when (op) {
                "A · B" -> "A · B = ${Fx991MathCore.formatNumber(Fx991Solvers.vectorDot(vA, vB))}"
                "A × B" -> "A × B = (${Fx991Solvers.vectorCross3D(vA, vB).joinToString(", ") { Fx991MathCore.formatNumber(it) }})"
                "زاوية ∠" -> "θ = ${Fx991MathCore.formatNumber(Fx991Solvers.vectorAngle(vA, vB, unit))} ${unit.label}"
                else -> "|A| = ${Fx991MathCore.formatNumber(Fx991Solvers.vectorMagnitude(vA))} | u = (${Fx991Solvers.vectorUnit(vA).joinToString(", ") { Fx991MathCore.formatNumber(it) }})"
            }
        }
        Fx991Mode.STATISTICS -> {
            val xs = nums(aStr)
            if (op == "1-Var") {
                val s = Fx991StatsAndModes.computeOneVarStats(xs).getOrThrow()
                "n=${s.n} | x̄=${Fx991MathCore.formatNumber(s.mean)} | σ=${Fx991MathCore.formatNumber(s.popStd)} | s=${Fx991MathCore.formatNumber(s.sampleStd)} | med=${Fx991MathCore.formatNumber(s.median)}"
            } else {
                val model = when (op) {
                    "انحدار تربيعي" -> RegressionModel.QUADRATIC
                    "أسي e" -> RegressionModel.EXPONENTIAL
                    else -> RegressionModel.LINEAR
                }
                val r = Fx991StatsAndModes.computeRegression(xs, nums(bStr), model).getOrThrow()
                "${model.formula}: a=${Fx991MathCore.formatNumber(r.a)}, b=${Fx991MathCore.formatNumber(r.b)}" +
                    (r.c?.let { ", c=${Fx991MathCore.formatNumber(it)}" } ?: "") +
                    (r.r?.let { " (r=${Fx991MathCore.formatNumber(it)})" } ?: "")
            }
        }
        Fx991Mode.DISTRIBUTION -> {
            val x = aStr.trim().toDouble(); val p = nums(bStr)
            val v = when (op) {
                "Normal CDF" -> Fx991StatsAndModes.normalCdf(x, p.getOrElse(0) { 0.0 }, p.getOrElse(1) { 1.0 })
                "InvNormal" -> Fx991StatsAndModes.inverseNormalCdf(x, p.getOrElse(0) { 0.0 }, p.getOrElse(1) { 1.0 })
                "Binomial PMF" -> Fx991StatsAndModes.binomialPmf(x.toInt(), p.getOrElse(0) { 10.0 }.toInt(), p.getOrElse(1) { 0.5 })
                else -> Fx991StatsAndModes.poissonPmf(x.toInt(), p.getOrElse(0) { 2.0 })
            }
            "$op = ${Fx991MathCore.formatNumber(v)}"
        }
        Fx991Mode.TABLE -> {
            val bounds = nums(cStr)
            val rows = Fx991StatsAndModes.generateTable(aStr, bStr, bounds.getOrElse(0) { -2.0 }, bounds.getOrElse(1) { 3.0 }, bounds.getOrElse(2) { 1.0 }).getOrThrow()
            rows.take(12).joinToString("\n") { r ->
                "x=${Fx991MathCore.formatNumber(r.x)} -> f=${Fx991MathCore.formatNumber(r.fx)}" +
                    (r.gx?.let { " | g=${Fx991MathCore.formatNumber(it)}" } ?: "")
            }
        }
        Fx991Mode.EQUATION -> {
            when (op) {
                "نظام خطي" -> {
                    val parts = bStr.split('|')
                    val mA = parseMat(parts[0])
                    val rhs = nums(parts.getOrElse(1) { "" }).toDoubleArray()
                    val sol = Fx991Solvers.solveLinearSystem(mA, rhs).getOrThrow()
                    sol.mapIndexed { i, v -> "x${i + 1} = ${Fx991MathCore.formatNumber(v)}" }.joinToString(" , ")
                }
                "متباينة > 0" -> Fx991Solvers.solveInequality(nums(aStr).toDoubleArray(), ">")
                "متباينة ≤ 0" -> Fx991Solvers.solveInequality(nums(aStr).toDoubleArray(), "<=")
                else -> {
                    val roots = Fx991Solvers.solvePolynomial(nums(aStr).toDoubleArray()).getOrThrow()
                    roots.mapIndexed { i, z -> "x${i + 1} = ${z.formatRect()}" }.joinToString(" , ")
                }
            }
        }
        Fx991Mode.CALCULUS -> {
            val bounds = nums(bStr)
            val v = when (op) {
                "تكامل ∫" -> Fx991MathCore.integrate(aStr, bounds.getOrElse(0) { 0.0 }, bounds.getOrElse(1) { 1.0 })
                "مشتقة d/dx" -> Fx991MathCore.derivative(aStr, bounds.getOrElse(0) { 1.0 })
                "مجموع Σ" -> Fx991MathCore.summation(aStr, bounds.getOrElse(0) { 1.0 }.toInt(), bounds.getOrElse(1) { 10.0 }.toInt())
                else -> Fx991MathCore.product(aStr, bounds.getOrElse(0) { 1.0 }.toInt(), bounds.getOrElse(1) { 5.0 }.toInt())
            }
            "$op = ${Fx991MathCore.formatNumber(v)}"
        }
        else -> ""
    }
}.getOrElse { "خطأ: ${it.message ?: "تحقق من المدخلات"}" }
