package com.example

import com.example.math.calculator.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Phase 8 Acceptance Criterion:
 * Verifies 50+ distinct mathematical problems across ALL 10 FX-991EX ClassWiz modes.
 */
class Fx991CalculatorVerificationTest {

    private fun assertClose(expected: Double, actual: Double, eps: Double = 1e-6) {
        assertTrue("Expected $expected but got $actual", abs(expected - actual) <= eps)
    }

    @Test
    fun verifyMode1_CompAndSymbolicFractions_12Problems() {
        // 1-4: Basic & Trig DEG/RAD/GRAD
        assertClose(0.5, Fx991MathCore.evaluateExpression("sin(30)", AngleUnit.DEG))
        assertClose(0.5, Fx991MathCore.evaluateExpression("cos(60)", AngleUnit.DEG))
        assertClose(1.0, Fx991MathCore.evaluateExpression("tan(45)", AngleUnit.DEG))
        assertClose(1.0, Fx991MathCore.evaluateExpression("sin(100)", AngleUnit.GRAD))

        // 5-8: Roots, powers, logs, memory variables
        assertClose(25.0, Fx991MathCore.evaluateExpression("3^2 + 4^2"))
        assertClose(7.0, Fx991MathCore.evaluateExpression("√(49)"))
        assertClose(3.0, Fx991MathCore.evaluateExpression("log(1000)"))
        assertClose(19.0, Fx991MathCore.evaluateExpression("2*Ans + M", vars = mapOf("Ans" to 7.0, "M" to 5.0)))

        // 9-12: Exact fractions & surd detection (S<=>D)
        assertEquals(ExactFraction(3, 4), Fx991MathCore.toExactFraction(0.75))
        assertEquals(ExactFraction(22, 7), Fx991MathCore.toExactFraction(22.0 / 7.0))
        assertEquals("√2", Fx991MathCore.detectSymbolicForm(sqrt(2.0)))
        assertEquals("π/3", Fx991MathCore.detectSymbolicForm(PI / 3.0))
    }

    @Test
    fun verifyMode2_ComplexNumbers_6Problems() {
        val z1 = ComplexNum(3.0, 4.0)
        val z2 = ComplexNum(1.0, -2.0)
        // 13-18
        assertClose(5.0, z1.magnitude)
        assertEquals(ComplexNum(4.0, 2.0), z1 + z2)
        assertEquals(ComplexNum(2.0, 6.0), z1 - z2)
        assertEquals(ComplexNum(11.0, -2.0), z1 * z2)
        val q = z1 / z2 // (3+4i)/(1-2i) = (-5+10i)/5 = -1 + 2i
        assertClose(-1.0, q.re)
        assertClose(2.0, q.im)
    }

    @Test
    fun verifyMode3_BaseN_6Problems() {
        // 19-24
        assertEquals(255, Fx991StatsAndModes.parseBaseN("FF", BaseNRadix.HEX).getOrThrow())
        assertEquals("11111111", Fx991StatsAndModes.formatBaseN(255, BaseNRadix.BIN))
        assertEquals("377", Fx991StatsAndModes.formatBaseN(255, BaseNRadix.OCT))
        assertEquals(0x0F, Fx991StatsAndModes.evalBaseNOp(0xFF, 0x0F, "AND"))
        assertEquals(0xFF, Fx991StatsAndModes.evalBaseNOp(0xF0, 0x0F, "OR"))
        assertEquals(0xF0, Fx991StatsAndModes.evalBaseNOp(0xFF, 0x0F, "XOR"))
    }

    @Test
    fun verifyMode4_MatrixUpTo4x4_5Problems() {
        val a = arrayOf(doubleArrayOf(4.0, 7.0), doubleArrayOf(2.0, 6.0))
        val b = arrayOf(doubleArrayOf(1.0, 2.0), doubleArrayOf(3.0, 4.0))
        // 25-29
        assertClose(10.0, Fx991Solvers.matrixDeterminant(a).getOrThrow())
        val inv = Fx991Solvers.matrixInverse(a).getOrThrow()
        assertClose(0.6, inv[0][0])
        assertClose(-0.7, inv[0][1])
        val prod = Fx991Solvers.matrixMultiply(a, b).getOrThrow()
        assertClose(25.0, prod[0][0])
        val m4 = arrayOf(
            doubleArrayOf(2.0, 0.0, 0.0, 0.0),
            doubleArrayOf(0.0, 3.0, 0.0, 0.0),
            doubleArrayOf(0.0, 0.0, 4.0, 0.0),
            doubleArrayOf(0.0, 0.0, 0.0, 5.0)
        )
        assertClose(120.0, Fx991Solvers.matrixDeterminant(m4).getOrThrow())
    }

    @Test
    fun verifyMode5_Vector3D_4Problems() {
        val u = doubleArrayOf(1.0, 0.0, 0.0)
        val v = doubleArrayOf(0.0, 1.0, 0.0)
        // 30-33
        assertClose(0.0, Fx991Solvers.vectorDot(u, v))
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 1.0), Fx991Solvers.vectorCross3D(u, v), 1e-9)
        assertClose(90.0, Fx991Solvers.vectorAngle(u, v, AngleUnit.DEG))
        assertClose(5.0, Fx991Solvers.vectorMagnitude(doubleArrayOf(3.0, 4.0, 0.0)))
    }

    @Test
    fun verifyMode6_7_8_StatsDistributionsTable_8Problems() {
        // 34-41
        val st = Fx991StatsAndModes.computeOneVarStats(listOf(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0)).getOrThrow()
        assertClose(5.0, st.mean)
        assertClose(2.0, st.popStd)
        val reg = Fx991StatsAndModes.computeRegression(listOf(1.0, 2.0, 3.0, 4.0), listOf(3.0, 5.0, 7.0, 9.0), RegressionModel.LINEAR).getOrThrow()
        assertClose(1.0, reg.a)
        assertClose(2.0, reg.b)
        assertClose(0.975002, Fx991StatsAndModes.normalCdf(1.96, 0.0, 1.0), 1e-4)
        assertClose(1.96, Fx991StatsAndModes.inverseNormalCdf(0.975002, 0.0, 1.0), 1e-3)
        assertClose(0.24609375, Fx991StatsAndModes.binomialPmf(5, 10, 0.5), 1e-5)
        val tbl = Fx991StatsAndModes.generateTable("x^2", "x+1", 0.0, 2.0, 1.0).getOrThrow()
        assertEquals(3, tbl.size)
    }

    @Test
    fun verifyMode9_10_EquationsInequalitiesCalculus_9Problems() {
        // 42-50
        // 2x + y = 5, x - y = 1 -> x=2, y=1
        val lin = Fx991Solvers.solveLinearSystem(
            arrayOf(doubleArrayOf(2.0, 1.0), doubleArrayOf(1.0, -1.0)),
            doubleArrayOf(5.0, 1.0)
        ).getOrThrow()
        assertClose(2.0, lin[0])
        assertClose(1.0, lin[1])

        // x^2 - 5x + 6 = 0 -> 2, 3
        val quad = Fx991Solvers.solvePolynomial(doubleArrayOf(1.0, -5.0, 6.0)).getOrThrow()
        assertClose(2.0, quad[0].re)
        assertClose(3.0, quad[1].re)

        // Cubic (x-1)(x-2)(x-3) = x^3 - 6x^2 + 11x - 6 = 0
        val cubic = Fx991Solvers.solvePolynomial(doubleArrayOf(1.0, -6.0, 11.0, -6.0)).getOrThrow()
        assertClose(1.0, cubic[0].re, 1e-5)
        assertClose(3.0, cubic[2].re, 1e-5)

        // Inequality x^2 - 4 < 0 -> (-2, 2)
        assertEquals("(-2, 2)", Fx991Solvers.solveInequality(doubleArrayOf(1.0, 0.0, -4.0), "<"))

        // Definite integral ∫_0^3 x^2 dx = 9, derivative d/dx(x^3) at x=2 = 12, Σ_{k=1}^{10} k = 55
        assertClose(9.0, Fx991MathCore.integrate("x^2", 0.0, 3.0), 1e-5)
        assertClose(12.0, Fx991MathCore.derivative("x^3", 2.0), 1e-4)
        assertClose(55.0, Fx991MathCore.summation("x", 1, 10))
    }
}
