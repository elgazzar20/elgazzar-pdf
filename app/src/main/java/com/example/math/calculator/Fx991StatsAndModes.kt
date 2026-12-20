package com.example.math.calculator

import com.example.core.MathExpressionParser
import kotlin.math.*

data class OneVarStats(
    val n: Int,
    val mean: Double,
    val sumX: Double,
    val sumX2: Double,
    val popStd: Double,
    val sampleStd: Double,
    val min: Double,
    val median: Double,
    val max: Double
)

enum class RegressionModel(val arabicLabel: String, val formula: String) {
    LINEAR("خطي", "y = a + bx"),
    QUADRATIC("تربيعي", "y = a + bx + cx²"),
    LOGARITHMIC("لوغاريتمي", "y = a + b·ln(x)"),
    EXPONENTIAL("أسي e", "y = a·e^(bx)"),
    POWER("قوى", "y = a·x^b"),
    INVERSE("عكسي", "y = a + b/x")
}

data class RegressionResult(
    val model: RegressionModel,
    val a: Double,
    val b: Double,
    val c: Double? = null,
    val r: Double? = null
)

enum class BaseNRadix(val radix: Int, val label: String) {
    DEC(10, "DEC"),
    HEX(16, "HEX"),
    BIN(2, "BIN"),
    OCT(8, "OCT")
}

data class TableRowEntry(val x: Double, val fx: Double, val gx: Double?)

/**
 * FX-991EX Statistics, Regressions, Probability Distributions, Function Table, and Base-N Programmer modes.
 */
object Fx991StatsAndModes {

    fun computeOneVarStats(values: List<Double>): Result<OneVarStats> {
        if (values.isEmpty()) return Result.failure(IllegalArgumentException("أدخل قيمة واحدة على الأقل"))
        val n = values.size
        val sorted = values.sorted()
        val sumX = values.sum()
        val sumX2 = values.sumOf { it * it }
        val mean = sumX / n
        val variancePop = values.sumOf { (it - mean) * (it - mean) } / n
        val varianceSample = if (n > 1) values.sumOf { (it - mean) * (it - mean) } / (n - 1) else 0.0
        val median = if (n % 2 == 1) sorted[n / 2] else 0.5 * (sorted[n / 2 - 1] + sorted[n / 2])
        return Result.success(
            OneVarStats(
                n = n,
                mean = mean,
                sumX = sumX,
                sumX2 = sumX2,
                popStd = sqrt(variancePop),
                sampleStd = sqrt(varianceSample),
                min = sorted.first(),
                median = median,
                max = sorted.last()
            )
        )
    }

    fun computeRegression(xs: List<Double>, ys: List<Double>, model: RegressionModel): Result<RegressionResult> {
        val n = min(xs.size, ys.size)
        if (n < 2) return Result.failure(IllegalArgumentException("أدخل نقطتين (x, y) على الأقل"))
        val x = xs.take(n)
        val y = ys.take(n)

        return when (model) {
            RegressionModel.LINEAR -> fitTransformedLinear(x, y, model)
            RegressionModel.LOGARITHMIC -> {
                if (x.any { it <= 0.0 }) return Result.failure(IllegalArgumentException("يتطلب x > 0"))
                fitTransformedLinear(x.map { ln(it) }, y, model)
            }
            RegressionModel.INVERSE -> {
                if (x.any { abs(it) < 1e-12 }) return Result.failure(IllegalArgumentException("يتطلب x ≠ 0"))
                fitTransformedLinear(x.map { 1.0 / it }, y, model)
            }
            RegressionModel.EXPONENTIAL -> {
                if (y.any { it <= 0.0 }) return Result.failure(IllegalArgumentException("يتطلب y > 0"))
                fitTransformedLinear(x, y.map { ln(it) }, model).map { lin ->
                    lin.copy(a = exp(lin.a))
                }
            }
            RegressionModel.POWER -> {
                if (x.any { it <= 0.0 } || y.any { it <= 0.0 }) {
                    return Result.failure(IllegalArgumentException("يتطلب x > 0 و y > 0"))
                }
                fitTransformedLinear(x.map { ln(it) }, y.map { ln(it) }, model).map { lin ->
                    lin.copy(a = exp(lin.a))
                }
            }
            RegressionModel.QUADRATIC -> {
                if (n < 3) return Result.failure(IllegalArgumentException("الانحدار التربيعي يتطلب 3 نقاط على الأقل"))
                val s0 = n.toDouble()
                val s1 = x.sum()
                val s2 = x.sumOf { it * it }
                val s3 = x.sumOf { it * it * it }
                val s4 = x.sumOf { it * it * it * it }
                val ty0 = y.sum()
                val ty1 = x.indices.sumOf { x[it] * y[it] }
                val ty2 = x.indices.sumOf { x[it] * x[it] * y[it] }
                val mat = arrayOf(
                    doubleArrayOf(s0, s1, s2),
                    doubleArrayOf(s1, s2, s3),
                    doubleArrayOf(s2, s3, s4)
                )
                Fx991Solvers.solveLinearSystem(mat, doubleArrayOf(ty0, ty1, ty2)).map { abc ->
                    RegressionResult(model = model, a = abc[0], b = abc[1], c = abc[2])
                }
            }
        }
    }

    private fun fitTransformedLinear(tx: List<Double>, ty: List<Double>, model: RegressionModel): Result<RegressionResult> {
        val n = tx.size
        val mx = tx.average()
        val my = ty.average()
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        for (i in 0 until n) {
            val dx = tx[i] - mx; val dy = ty[i] - my
            sxx += dx * dx; syy += dy * dy; sxy += dx * dy
        }
        if (sxx < 1e-15) return Result.failure(ArithmeticException("قيم X متساوية بالكامل"))
        val b = sxy / sxx
        val a = my - b * mx
        val r = if (syy < 1e-15) 1.0 else (sxy / sqrt(sxx * syy)).coerceIn(-1.0, 1.0)
        return Result.success(RegressionResult(model = model, a = a, b = b, r = r))
    }

    // ---------------- DISTRIBUTIONS ----------------

    fun normalPdf(x: Double, mu: Double = 0.0, sigma: Double = 1.0): Double {
        if (sigma <= 0.0) return Double.NaN
        val z = (x - mu) / sigma
        return exp(-0.5 * z * z) / (sigma * sqrt(2.0 * PI))
    }

    fun normalCdf(x: Double, mu: Double = 0.0, sigma: Double = 1.0): Double {
        if (sigma <= 0.0) return Double.NaN
        val z = (x - mu) / (sigma * sqrt(2.0))
        return 0.5 * (1.0 + erfApprox(z))
    }

    /**
     * Acklam's rational approximation for Inverse Normal CDF (probit).
     */
    fun inverseNormalCdf(area: Double, mu: Double = 0.0, sigma: Double = 1.0): Double {
        if (area <= 0.0 || area >= 1.0 || sigma <= 0.0) return Double.NaN
        val a = doubleArrayOf(-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02, 1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00)
        val b = doubleArrayOf(-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02, 6.680131188771972e+01, -1.328068155288572e+01)
        val c = doubleArrayOf(-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00, -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00)
        val d = doubleArrayOf(7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00, 3.754408661907416e+00)
        val pLow = 0.02425
        val pHigh = 1.0 - pLow
        val z = when {
            area < pLow -> {
                val q = sqrt(-2.0 * ln(area))
                (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0)
            }
            area <= pHigh -> {
                val q = area - 0.5
                val r = q * q
                (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q /
                    (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1.0)
            }
            else -> {
                val q = sqrt(-2.0 * ln(1.0 - area))
                -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0)
            }
        }
        return mu + sigma * z
    }

    fun binomialPmf(k: Int, n: Int, p: Double): Double {
        if (n < 0 || k !in 0..n || p !in 0.0..1.0) return Double.NaN
        if (p == 0.0) return if (k == 0) 1.0 else 0.0
        if (p == 1.0) return if (k == n) 1.0 else 0.0
        val logC = logGamma(n + 1.0) - logGamma(k + 1.0) - logGamma(n - k + 1.0)
        return exp(logC + k * ln(p) + (n - k) * ln(1.0 - p))
    }

    fun binomialCdf(k: Int, n: Int, p: Double): Double {
        if (n < 0 || k < 0 || p !in 0.0..1.0) return Double.NaN
        val top = min(k, n)
        return (0..top).sumOf { binomialPmf(it, n, p) }.coerceIn(0.0, 1.0)
    }

    fun poissonPmf(k: Int, lambda: Double): Double {
        if (k < 0 || lambda <= 0.0) return Double.NaN
        return exp(k * ln(lambda) - lambda - logGamma(k + 1.0))
    }

    fun poissonCdf(k: Int, lambda: Double): Double {
        if (k < 0 || lambda <= 0.0) return Double.NaN
        return (0..k).sumOf { poissonPmf(it, lambda) }.coerceIn(0.0, 1.0)
    }

    // ---------------- FUNCTION TABLE ----------------

    fun generateTable(fExpr: String, gExpr: String?, start: Double, end: Double, step: Double): Result<List<TableRowEntry>> {
        if (step <= 0.0 || end < start) return Result.failure(IllegalArgumentException("تأكد أن النهاية ≥ البداية والخطوة > 0"))
        val count = ((end - start) / step).toInt() + 1
        if (count > 60) return Result.failure(IllegalArgumentException("الحد الأقصى للجدول 60 صفاً (كبّر الخطوة)"))
        val fParser = MathExpressionParser(fExpr.replace("×", "*").replace("÷", "/").replace("√(", "sqrt(").replace("π", "pi"))
        val gParser = gExpr?.takeIf { it.isNotBlank() }?.let {
            MathExpressionParser(it.replace("×", "*").replace("÷", "/").replace("√(", "sqrt(").replace("π", "pi"))
        }
        val rows = ArrayList<TableRowEntry>(count)
        for (i in 0 until count) {
            val x = start + i * step
            rows.add(TableRowEntry(x = x, fx = fParser.evaluate(x), gx = gParser?.evaluate(x)))
        }
        return Result.success(rows)
    }

    // ---------------- BASE-N (32-bit signed programmer operations) ----------------

    fun parseBaseN(input: String, base: BaseNRadix): Result<Int> = runCatching {
        val clean = input.trim().uppercase()
        java.lang.Long.parseLong(clean, base.radix).toInt()
    }

    fun formatBaseN(value: Int, base: BaseNRadix): String = when (base) {
        BaseNRadix.DEC -> value.toString()
        BaseNRadix.HEX -> Integer.toHexString(value).uppercase()
        BaseNRadix.BIN -> Integer.toBinaryString(value)
        BaseNRadix.OCT -> Integer.toOctalString(value)
    }

    fun evalBaseNOp(a: Int, b: Int, op: String): Int = when (op) {
        "+" -> a + b
        "-" -> a - b
        "×", "*" -> a * b
        "÷", "/" -> if (b == 0) 0 else a / b
        "AND" -> a and b
        "OR" -> a or b
        "XOR" -> a xor b
        "XNOR" -> (a xor b).inv()
        "NOT" -> a.inv()
        "<<" -> a shl (b and 31)
        ">>" -> a shr (b and 31)
        else -> a
    }

    private fun erfApprox(x: Double): Double {
        val sign = if (x < 0) -1.0 else 1.0
        val ax = abs(x)
        val t = 1.0 / (1.0 + 0.3275911 * ax)
        val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-ax * ax)
        return sign * y
    }

    private fun logGamma(z: Double): Double {
        val p = doubleArrayOf(
            676.5203681218851, -1259.1392167224028, 771.3234287776531,
            -176.6150291621406, 12.507343278686905, -0.13857109526572012,
            9.984369578019572e-6, 1.5056327351493116e-7
        )
        if (z < 0.5) return ln(PI) - ln(sin(PI * z)) - logGamma(1.0 - z)
        var x = 0.9999999999998099
        val zm = z - 1.0
        for (i in p.indices) x += p[i] / (zm + i + 1.0)
        val t = zm + p.size - 0.5
        return 0.5 * ln(2.0 * PI) + (zm + 0.5) * ln(t) - t + ln(x)
    }
}
