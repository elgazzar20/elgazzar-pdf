package com.example.math.calculator

import kotlin.math.*

data class ComplexNum(val re: Double, val im: Double = 0.0) {
    val magnitude: Double get() = hypot(re, im)
    val phaseRad: Double get() = atan2(im, re)

    operator fun plus(o: ComplexNum) = ComplexNum(re + o.re, im + o.im)
    operator fun minus(o: ComplexNum) = ComplexNum(re - o.re, im - o.im)
    operator fun times(o: ComplexNum) = ComplexNum(re * o.re - im * o.im, re * o.im + im * o.re)
    operator fun div(o: ComplexNum): ComplexNum {
        val d = o.re * o.re + o.im * o.im
        if (d < 1e-24) return ComplexNum(Double.NaN, Double.NaN)
        return ComplexNum((re * o.re + im * o.im) / d, (im * o.re - re * o.im) / d)
    }

    fun conjugate() = ComplexNum(re, -im)

    fun formatRect(): String {
        val r = Fx991MathCore.formatNumber(re)
        if (abs(im) < 1e-9) return r
        val iAbs = Fx991MathCore.formatNumber(abs(im))
        val sign = if (im >= 0) "+" else "-"
        return if (abs(re) < 1e-9) {
            if (im >= 0) "${iAbs}i" else "-${iAbs}i"
        } else {
            "$r $sign ${iAbs}i"
        }
    }

    fun formatPolar(angleUnit: AngleUnit = AngleUnit.DEG): String {
        val r = Fx991MathCore.formatNumber(magnitude)
        val ang = Fx991MathCore.formatNumber(angleUnit.fromRadians(phaseRad))
        return "$r ∠ $ang°"
    }
}

/**
 * FX-991EX Solvers:
 * - Simultaneous Linear Equations (2 to 4 unknowns)
 * - Polynomial roots (degree 2, 3, 4 — real & complex via Durand-Kerner + closed-form) & Inequalities
 * - Matrix 1×1..4×4 operations (Add, Sub, Mul, Det, Transpose, Inverse)
 * - Vector 2D/3D operations (Add, Sub, Dot, Cross, Angle, Unit Vector)
 */
object Fx991Solvers {

    /**
     * Solves A * x = b for n in 2..4 via Gaussian elimination with partial pivoting.
     */
    fun solveLinearSystem(matrixA: Array<DoubleArray>, rhsB: DoubleArray): Result<DoubleArray> {
        val n = rhsB.size
        if (n !in 2..4 || matrixA.size != n || matrixA.any { it.size != n }) {
            return Result.failure(IllegalArgumentException("أبعاد المعادلات غير صالحة"))
        }
        val aug = Array(n) { r -> DoubleArray(n + 1) { c -> if (c < n) matrixA[r][c] else rhsB[r] } }

        for (col in 0 until n) {
            var pivot = col
            var maxVal = abs(aug[col][col])
            for (r in col + 1 until n) {
                if (abs(aug[r][col]) > maxVal) {
                    maxVal = abs(aug[r][col])
                    pivot = r
                }
            }
            if (maxVal < 1e-12) {
                return Result.failure(ArithmeticException("لا يوجد حل وحيد (المحدد = 0)"))
            }
            if (pivot != col) {
                val tmp = aug[col]; aug[col] = aug[pivot]; aug[pivot] = tmp
            }
            val div = aug[col][col]
            for (j in col..n) aug[col][j] /= div
            for (r in 0 until n) {
                if (r != col) {
                    val factor = aug[r][col]
                    for (j in col..n) aug[r][j] -= factor * aug[col][j]
                }
            }
        }
        return Result.success(DoubleArray(n) { r -> aug[r][n] })
    }

    /**
     * Finds all complex/real roots of c[0]*x^d + c[1]*x^(d-1) + ... + c[d] = 0 for degree d in 2..4.
     */
    fun solvePolynomial(coeffs: DoubleArray): Result<List<ComplexNum>> {
        var start = 0
        while (start < coeffs.size - 1 && abs(coeffs[start]) < 1e-12) start++
        val c = coeffs.sliceArray(start until coeffs.size)
        val deg = c.size - 1
        if (deg < 1) return Result.failure(IllegalArgumentException("معامل أعلى أس يساوي صفر"))
        if (deg == 1) return Result.success(listOf(ComplexNum(-c[1] / c[0], 0.0)))
        if (deg == 2) {
            val a = c[0]; val b = c[1]; val d = c[2]
            val disc = b * b - 4.0 * a * d
            return if (disc >= 0.0) {
                val s = sqrt(disc)
                val r1 = (-b - s) / (2 * a)
                val r2 = (-b + s) / (2 * a)
                Result.success(listOf(ComplexNum(minOf(r1, r2)), ComplexNum(maxOf(r1, r2))))
            } else {
                val s = sqrt(-disc)
                Result.success(listOf(ComplexNum(-b / (2 * a), s / (2 * a)), ComplexNum(-b / (2 * a), -s / (2 * a))))
            }
        }

        // Normalize monic polynomial for Durand-Kerner high-precision iteration (handles degree 3 & 4 cleanly)
        val monic = DoubleArray(deg + 1) { i -> c[i] / c[0] }
        val radius = 1.0 + (1..deg).maxOf { abs(monic[it]) }
        val roots = Array(deg) { k ->
            val angle = 2.0 * PI * k / deg + 0.37
            ComplexNum(radius * 0.6 * cos(angle), radius * 0.6 * sin(angle))
        }

        for (iter in 0 until 200) {
            var maxDelta = 0.0
            for (i in 0 until deg) {
                val z = roots[i]
                var pVal = ComplexNum(1.0, 0.0)
                for (k in 1..deg) {
                    pVal = pVal * z + ComplexNum(monic[k], 0.0)
                }
                var denom = ComplexNum(1.0, 0.0)
                for (j in 0 until deg) {
                    if (i != j) {
                        val diff = z - roots[j]
                        denom *= if (diff.magnitude < 1e-14) ComplexNum(1e-7, 1e-7) else diff
                    }
                }
                val delta = pVal / denom
                roots[i] = z - delta
                maxDelta = max(maxDelta, delta.magnitude)
            }
            if (maxDelta < 1e-12) break
        }

        val cleaned = roots.map { r ->
            ComplexNum(
                if (abs(r.re) < 1e-9) 0.0 else r.re,
                if (abs(r.im) < 1e-8) 0.0 else r.im
            )
        }.sortedWith(compareByDescending<ComplexNum> { abs(it.im) < 1e-8 }.thenBy { it.re })
        return Result.success(cleaned)
    }

    /**
     * Solves polynomial inequality P(x) [op] 0 where op in {">", ">=", "<", "<="} over real x.
     */
    fun solveInequality(coeffs: DoubleArray, op: String): String {
        val rootsRes = solvePolynomial(coeffs)
        val roots = rootsRes.getOrNull() ?: return "خطأ في المعاملات"
        val realRoots = roots
            .filter { abs(it.im) < 1e-7 }
            .map { it.re }
            .sorted()
            .fold(mutableListOf<Double>()) { acc, r ->
                if (acc.isEmpty() || abs(acc.last() - r) > 1e-6) acc.add(r)
                acc
            }

        fun evalPoly(x: Double): Double {
            var v = 0.0
            for (coef in coeffs) v = v * x + coef
            return v
        }

        val inclusive = op == ">=" || op == "<="
        val wantPositive = op == ">" || op == ">="

        val points = mutableListOf<Double>()
        if (realRoots.isEmpty()) {
            points.add(0.0)
        } else {
            points.add(realRoots.first() - 2.0)
            for (i in 0 until realRoots.size - 1) {
                points.add(0.5 * (realRoots[i] + realRoots[i + 1]))
            }
            points.add(realRoots.last() + 2.0)
        }

        val intervals = mutableListOf<String>()
        for (idx in points.indices) {
            val v = evalPoly(points[idx])
            val ok = if (wantPositive) v > 1e-11 else v < -1e-11
            if (ok) {
                val left = if (idx == 0) "-∞" else Fx991MathCore.formatNumber(realRoots[idx - 1])
                val right = if (idx == realRoots.size) "∞" else Fx991MathCore.formatNumber(realRoots[idx])
                val lBr = if (idx == 0 || !inclusive) "(" else "["
                val rBr = if (idx == realRoots.size || !inclusive) ")" else "]"
                intervals.add("$lBr$left, $right$rBr")
            }
        }
        if (intervals.isEmpty()) {
            if (inclusive && realRoots.isNotEmpty()) {
                return "x ∈ {" + realRoots.joinToString(", ") { Fx991MathCore.formatNumber(it) } + "}"
            }
            return "لا يوجد حل حقيقي (∅)"
        }
        return intervals.joinToString(" ∪ ")
    }

    // ---------------- MATRIX (up to 4x4) ----------------

    fun matrixAdd(a: Array<DoubleArray>, b: Array<DoubleArray>, sign: Double = 1.0): Result<Array<DoubleArray>> {
        if (a.size != b.size || a[0].size != b[0].size) return Result.failure(IllegalArgumentException("أبعاد المصفوفتين غير متطابقة"))
        return Result.success(Array(a.size) { r -> DoubleArray(a[0].size) { c -> a[r][c] + sign * b[r][c] } })
    }

    fun matrixMultiply(a: Array<DoubleArray>, b: Array<DoubleArray>): Result<Array<DoubleArray>> {
        val m = a.size; val k = a[0].size; val n = b[0].size
        if (b.size != k) return Result.failure(IllegalArgumentException("أعمدة A لا تساوي صفوف B"))
        val res = Array(m) { r ->
            DoubleArray(n) { c ->
                var sum = 0.0
                for (i in 0 until k) sum += a[r][i] * b[i][c]
                sum
            }
        }
        return Result.success(res)
    }

    fun matrixTranspose(a: Array<DoubleArray>): Array<DoubleArray> =
        Array(a[0].size) { c -> DoubleArray(a.size) { r -> a[r][c] } }

    fun matrixDeterminant(a: Array<DoubleArray>): Result<Double> {
        val n = a.size
        if (n !in 1..4 || a.any { it.size != n }) return Result.failure(IllegalArgumentException("المحدد يتطلب مصفوفة مربعة"))
        val m = Array(n) { r -> a[r].clone() }
        var det = 1.0
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) if (abs(m[r][col]) > abs(m[pivot][col])) pivot = r
            if (abs(m[pivot][col]) < 1e-12) return Result.success(0.0)
            if (pivot != col) {
                val tmp = m[col]; m[col] = m[pivot]; m[pivot] = tmp
                det = -det
            }
            det *= m[col][col]
            for (r in col + 1 until n) {
                val f = m[r][col] / m[col][col]
                for (j in col until n) m[r][j] -= f * m[col][j]
            }
        }
        return Result.success(det)
    }

    fun matrixInverse(a: Array<DoubleArray>): Result<Array<DoubleArray>> {
        val n = a.size
        if (n !in 1..4 || a.any { it.size != n }) return Result.failure(IllegalArgumentException("المعكوس يتطلب مصفوفة مربعة"))
        val aug = Array(n) { r ->
            DoubleArray(2 * n) { c -> if (c < n) a[r][c] else if (c - n == r) 1.0 else 0.0 }
        }
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) if (abs(aug[r][col]) > abs(aug[pivot][col])) pivot = r
            if (abs(aug[pivot][col]) < 1e-12) return Result.failure(ArithmeticException("المصفوفة منفردة (المحدد = 0)"))
            if (pivot != col) {
                val tmp = aug[col]; aug[col] = aug[pivot]; aug[pivot] = tmp
            }
            val div = aug[col][col]
            for (j in 0 until 2 * n) aug[col][j] /= div
            for (r in 0 until n) {
                if (r != col) {
                    val f = aug[r][col]
                    for (j in 0 until 2 * n) aug[r][j] -= f * aug[col][j]
                }
            }
        }
        return Result.success(Array(n) { r -> DoubleArray(n) { c -> aug[r][n + c] } })
    }

    // ---------------- VECTOR (2D / 3D) ----------------

    fun vectorDot(a: DoubleArray, b: DoubleArray): Double =
        a.indices.sumOf { i -> a[i] * b.getOrElse(i) { 0.0 } }

    fun vectorCross3D(a: DoubleArray, b: DoubleArray): DoubleArray {
        val ax = a.getOrElse(0) { 0.0 }; val ay = a.getOrElse(1) { 0.0 }; val az = a.getOrElse(2) { 0.0 }
        val bx = b.getOrElse(0) { 0.0 }; val by = b.getOrElse(1) { 0.0 }; val bz = b.getOrElse(2) { 0.0 }
        return doubleArrayOf(ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx)
    }

    fun vectorMagnitude(a: DoubleArray): Double = sqrt(a.sumOf { it * it })

    fun vectorAngle(a: DoubleArray, b: DoubleArray, unit: AngleUnit = AngleUnit.DEG): Double {
        val denom = vectorMagnitude(a) * vectorMagnitude(b)
        if (denom < 1e-14) return Double.NaN
        val cosTheta = (vectorDot(a, b) / denom).coerceIn(-1.0, 1.0)
        return unit.fromRadians(acos(cosTheta))
    }

    fun vectorUnit(a: DoubleArray): DoubleArray {
        val mag = vectorMagnitude(a)
        return if (mag < 1e-14) DoubleArray(a.size) else DoubleArray(a.size) { a[it] / mag }
    }
}
