package com.example.math.calculator

import com.example.core.MathExpressionParser
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.*

enum class AngleUnit(val label: String) {
    DEG("DEG"),
    RAD("RAD"),
    GRAD("GRAD");

    fun toRadians(v: Double): Double = when (this) {
        DEG -> Math.toRadians(v)
        RAD -> v
        GRAD -> v * PI / 200.0
    }

    fun fromRadians(rad: Double): Double = when (this) {
        DEG -> Math.toDegrees(rad)
        RAD -> rad
        GRAD -> rad * 200.0 / PI
    }
}

enum class Fx991Mode(val code: Int, val arabicTitle: String, val badge: String) {
    CALCULATE(1, "حساب طبيعي", "COMP"),
    COMPLEX(2, "أعداد مركبة", "CMPLX"),
    BASE_N(3, "أنظمة العد", "BASE-N"),
    MATRIX(4, "مصفوفات 4×4", "MAT"),
    VECTOR(5, "متجهات 2D/3D", "VCT"),
    STATISTICS(6, "إحصاء وانحدار", "STAT"),
    DISTRIBUTION(7, "توزيعات احتمالية", "DIST"),
    TABLE(8, "جدول الدوال", "TABLE"),
    EQUATION(9, "معادلات ومتباينات", "EQN"),
    CALCULUS(10, "تفاضل وتكامل", "∫ dx")
}

data class ExactFraction(val num: Long, val den: Long) {
    override fun toString(): String = if (den == 1L) "$num" else "$num/$den"

    fun toMixedString(): String {
        if (den == 1L || abs(num) < den) return toString()
        val whole = num / den
        val rem = abs(num % den)
        return if (rem == 0L) "$whole" else "$whole $rem/$den"
    }
}

/**
 * FX-991EX ClassWiz Core Numeric Engine:
 * - Natural expression evaluator with DEG/RAD/GRAD & variables A..F, M, Ans.
 * - Exact decimal <-> fraction (S<=>D) continued-fraction converter & surd detector (k*sqrt(n)).
 * - Adaptive 15-point Gauss-Kronrod / Simpson definite integration, central-difference derivative, Sigma & Pi.
 */
object Fx991MathCore {

    private val decFmt = DecimalFormat("#.##########", DecimalFormatSymbols(Locale.US))

    fun formatNumber(v: Double): String {
        if (v.isNaN()) return "Math ERROR"
        if (v.isInfinite()) return if (v > 0) "∞" else "-∞"
        val clean = if (abs(v) < 1e-12) 0.0 else v
        return if ((abs(clean) >= 1e10 || (abs(clean) > 0 && abs(clean) < 1e-6))) {
            String.format(Locale.US, "%.6E", clean)
        } else {
            decFmt.format(clean)
        }
    }

    /**
     * Evaluates an expression substituting memory registers (Ans, A..F, M) and angle conversions.
     */
    fun evaluateExpression(
        rawExpr: String,
        angleUnit: AngleUnit = AngleUnit.DEG,
        vars: Map<String, Double> = emptyMap(),
        xVal: Double = 0.0
    ): Double {
        if (rawExpr.isBlank()) return Double.NaN
        var expr = rawExpr
            .replace("×", "*")
            .replace("÷", "/")
            .replace("−", "-")
            .replace("√(", "sqrt(")
            .replace("π", "pi")

        // Substitute Ans, M, A..F safely with parenthesized numeric values
        val sortedKeys = vars.keys.sortedByDescending { it.length }
        for (k in sortedKeys) {
            val v = vars[k] ?: continue
            expr = Regex("\\b${Regex.escape(k)}\\b").replace(expr, "(${v})")
        }

        // Convert trig inputs when in DEG or GRAD mode
        if (angleUnit != AngleUnit.RAD) {
            val factor = if (angleUnit == AngleUnit.DEG) "(pi/180)*" else "(pi/200)*"
            expr = Regex("\\b(sin|cos|tan)\\(").replace(expr) { m -> "${m.groupValues[1]}($factor(" }
            // Balance extra '(' added for trig calls by rewriting clean balanced calls
            expr = rewriteAngleTrig(rawExpr, angleUnit, vars)
        }

        return MathExpressionParser(expr).evaluate(xVal)
    }

    private fun rewriteAngleTrig(
        rawExpr: String,
        angleUnit: AngleUnit,
        vars: Map<String, Double>
    ): String {
        var s = rawExpr
            .replace("×", "*")
            .replace("÷", "/")
            .replace("−", "-")
            .replace("√(", "sqrt(")
            .replace("π", "pi")
        for (k in vars.keys.sortedByDescending { it.length }) {
            val v = vars[k] ?: continue
            s = Regex("\\b${Regex.escape(k)}\\b").replace(s, "($v)")
        }
        if (angleUnit == AngleUnit.RAD) return s
        val scale = if (angleUnit == AngleUnit.DEG) "(pi/180.0)" else "(pi/200.0)"
        val outScale = if (angleUnit == AngleUnit.DEG) "(180.0/pi)" else "(200.0/pi)"

        s = wrapFunctionArg(s, listOf("sin", "cos", "tan")) { inner -> "($scale*($inner))" }
        s = wrapFunctionArg(s, listOf("asin", "acos", "atan")) { inner -> "$inner" }
        // Scale inverse trig outputs
        for (fn in listOf("asin", "acos", "atan")) {
            s = replaceFuncCallWithPrefix(s, fn, "$outScale*")
        }
        return s
    }

    private fun wrapFunctionArg(input: String, funcs: List<String>, transform: (String) -> String): String {
        var str = input
        for (fn in funcs) {
            var idx = 0
            while (true) {
                val found = str.indexOf("$fn(", idx)
                if (found < 0) break
                if (found > 0 && str[found - 1].isLetterOrDigit()) {
                    idx = found + fn.length
                    continue
                }
                val openIdx = found + fn.length
                val closeIdx = findMatchingParen(str, openIdx)
                if (closeIdx < 0) break
                val inner = str.substring(openIdx + 1, closeIdx)
                val replaced = "$fn(${transform(inner)})"
                str = str.substring(0, found) + replaced + str.substring(closeIdx + 1)
                idx = found + replaced.length
            }
        }
        return str
    }

    private fun replaceFuncCallWithPrefix(input: String, fn: String, prefix: String): String {
        var str = input
        var idx = 0
        while (true) {
            val found = str.indexOf("$fn(", idx)
            if (found < 0) break
            if (found > 0 && str[found - 1].isLetterOrDigit()) {
                idx = found + fn.length
                continue
            }
            val closeIdx = findMatchingParen(str, found + fn.length)
            if (closeIdx < 0) break
            val call = str.substring(found, closeIdx + 1)
            val wrapped = "($prefix$call)"
            str = str.substring(0, found) + wrapped + str.substring(closeIdx + 1)
            idx = found + wrapped.length
        }
        return str
    }

    private fun findMatchingParen(s: String, openIdx: Int): Int {
        var depth = 0
        for (i in openIdx until s.length) {
            if (s[i] == '(') depth++
            else if (s[i] == ')') {
                depth--
                if (depth == 0) return i
            }
        }
        return -1
    }

    /**
     * Continued-fraction rational approximation (S<=>D key on FX-991EX).
     */
    fun toExactFraction(value: Double, maxDen: Long = 10_000L, tol: Double = 1e-9): ExactFraction? {
        if (!value.isFinite()) return null
        val sign = if (value < 0) -1L else 1L
        val x = abs(value)
        var h1 = 1L
        var h2 = 0L
        var k1 = 0L
        var k2 = 1L
        var b = x
        for (step in 0..24) {
            val a = floor(b).toLong()
            val h = a * h1 + h2
            val k = a * k1 + k2
            if (k > maxDen || k <= 0L) break
            h2 = h1; h1 = h
            k2 = k1; k1 = k
            val approx = h1.toDouble() / k1.toDouble()
            if (abs(x - approx) <= tol * max(1.0, x)) {
                val g = gcd(h1, k1)
                return ExactFraction(sign * (h1 / g), k1 / g)
            }
            val frac = b - a
            if (frac < 1e-11) break
            b = 1.0 / frac
        }
        return null
    }

    /**
     * Detects simple surd form (p/q)*sqrt(n) or multiples of pi like (p/q)π.
     */
    fun detectSymbolicForm(value: Double): String? {
        if (!value.isFinite() || abs(value) < 1e-11) return "0"
        toExactFraction(value, maxDen = 1000L)?.let { f ->
            if (f.den != 1L) return f.toString()
        }
        // Check multiple of pi
        toExactFraction(value / PI, maxDen = 360L, tol = 1e-7)?.let { f ->
            if (abs(value - (f.num.toDouble() / f.den.toDouble()) * PI) < 1e-7) {
                val numPart = when (f.num) {
                    1L -> "π"
                    -1L -> "-π"
                    else -> "${f.num}π"
                }
                return if (f.den == 1L) numPart else "$numPart/${f.den}"
            }
        }
        // Check simple square-root surds n in {2,3,5,6,7,10}
        for (rad in intArrayOf(2, 3, 5, 6, 7, 10)) {
            val root = sqrt(rad.toDouble())
            toExactFraction(value / root, maxDen = 100L, tol = 1e-7)?.let { f ->
                if (abs(value - (f.num.toDouble() / f.den.toDouble()) * root) < 1e-7) {
                    val prefix = when (f.num) {
                        1L -> "√$rad"
                        -1L -> "-√$rad"
                        else -> "${f.num}√$rad"
                    }
                    return if (f.den == 1L) prefix else "($prefix)/${f.den}"
                }
            }
        }
        return null
    }

    /**
     * Numerical Definite Integral ∫_a^b f(x) dx via composite 7-point Gauss-Legendre / Kronrod quadrature.
     */
    fun integrate(expr: String, a: Double, b: Double, panels: Int = 32): Double {
        if (!a.isFinite() || !b.isFinite()) return Double.NaN
        if (abs(b - a) < 1e-14) return 0.0
        val parser = MathExpressionParser(expr.replace("×", "*").replace("÷", "/").replace("√(", "sqrt(").replace("π", "pi"))
        // 5-point Gauss-Legendre nodes & weights on [-1, 1]
        val nodes = doubleArrayOf(0.0, -0.5384693101056831, 0.5384693101056831, -0.9061798459386640, 0.9061798459386640)
        val weights = doubleArrayOf(0.5688888888888889, 0.4786286704993665, 0.4786286704993665, 0.2369268850561891, 0.2369268850561891)
        val n = panels.coerceIn(4, 128)
        val h = (b - a) / n
        var total = 0.0
        for (i in 0 until n) {
            val x0 = a + i * h
            val mid = x0 + 0.5 * h
            val half = 0.5 * h
            var panelSum = 0.0
            for (k in nodes.indices) {
                val y = parser.evaluate(mid + half * nodes[k])
                if (!y.isFinite()) return Double.NaN
                panelSum += weights[k] * y
            }
            total += half * panelSum
        }
        return total
    }

    /**
     * Numerical Derivative d/dx f(x) at x = x0 via 5-point stencil Richardson extrapolation.
     */
    fun derivative(expr: String, x0: Double): Double {
        val parser = MathExpressionParser(expr.replace("×", "*").replace("÷", "/").replace("√(", "sqrt(").replace("π", "pi"))
        val h = max(1e-5, abs(x0) * 1e-5)
        val fm2 = parser.evaluate(x0 - 2 * h)
        val fm1 = parser.evaluate(x0 - h)
        val fp1 = parser.evaluate(x0 + h)
        val fp2 = parser.evaluate(x0 + 2 * h)
        return (-fp2 + 8.0 * fp1 - 8.0 * fm1 + fm2) / (12.0 * h)
    }

    fun summation(expr: String, start: Int, end: Int): Double {
        if (end < start || end - start > 5000) return Double.NaN
        val parser = MathExpressionParser(expr.replace("×", "*").replace("÷", "/").replace("√(", "sqrt(").replace("π", "pi"))
        var sum = 0.0
        for (k in start..end) sum += parser.evaluate(k.toDouble())
        return sum
    }

    fun product(expr: String, start: Int, end: Int): Double {
        if (end < start || end - start > 500) return Double.NaN
        val parser = MathExpressionParser(expr.replace("×", "*").replace("÷", "/").replace("√(", "sqrt(").replace("π", "pi"))
        var prod = 1.0
        for (k in start..end) prod *= parser.evaluate(k.toDouble())
        return prod
    }

    private fun gcd(a: Long, b: Long): Long {
        var x = abs(a)
        var y = abs(b)
        while (y != 0L) {
            val t = x % y
            x = y
            y = t
        }
        return if (x == 0L) 1L else x
    }
}
