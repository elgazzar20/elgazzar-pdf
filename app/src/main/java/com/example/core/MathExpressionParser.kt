package com.example.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-Kotlin safe recursive descent mathematical expression parser & evaluator.
 * Supports: +, -, *, /, ^, parentheses, implicit multiplication (2x, 3sin(x)),
 * variables (x), constants (pi, π, e), and functions (sin, cos, tan, abs, sqrt, log, ln, exp).
 */
class MathExpressionParser(rawExpression: String) {

    private val input: String = normalize(rawExpression)
    private var pos = 0

    fun evaluate(xVal: Double): Double {
        pos = 0
        if (input.isEmpty()) return Double.NaN
        return try {
            val value = parseExpression(xVal)
            if (pos < input.length) Double.NaN else value
        } catch (_: Exception) {
            Double.NaN
        }
    }

    fun isValid(): Boolean {
        val sample = listOf(0.5, 1.0, 2.0, -1.0, 0.25).map { evaluate(it) }
        return sample.any { !it.isNaN() }
    }

    fun findApproximateRoots(xMin: Double, xMax: Double, samples: Int = 400): List<Double> {
        val roots = mutableListOf<Double>()
        val step = (xMax - xMin) / samples
        var prevX = xMin
        var prevY = evaluate(prevX)
        for (i in 1..samples) {
            val curX = xMin + i * step
            val curY = evaluate(curX)
            if (!prevY.isNaN() && !curY.isNaN() && !prevY.isInfinite() && !curY.isInfinite()) {
                if (abs(curY) < 1e-4) {
                    addDistinctRoot(roots, curX)
                } else if (prevY * curY < 0.0 && abs(curY - prevY) < 20.0) {
                    // Bisection refinement
                    var lo = prevX
                    var hi = curX
                    var loY = prevY
                    repeat(18) {
                        val mid = (lo + hi) * 0.5
                        val midY = evaluate(mid)
                        if (loY * midY <= 0.0) {
                            hi = mid
                        } else {
                            lo = mid
                            loY = midY
                        }
                    }
                    addDistinctRoot(roots, (lo + hi) * 0.5)
                }
            }
            prevX = curX
            prevY = curY
        }
        return roots.take(6)
    }

    private fun addDistinctRoot(list: MutableList<Double>, candidate: Double) {
        if (list.none { abs(it - candidate) < 0.05 }) {
            list.add(candidate)
        }
    }

    private fun parseExpression(xVal: Double): Double {
        var result = parseTerm(xVal)
        while (pos < input.length) {
            when (input[pos]) {
                '+' -> {
                    pos++
                    result += parseTerm(xVal)
                }
                '-' -> {
                    pos++
                    result -= parseTerm(xVal)
                }
                else -> return result
            }
        }
        return result
    }

    private fun parseTerm(xVal: Double): Double {
        var result = parsePower(xVal)
        while (pos < input.length) {
            when (input[pos]) {
                '*' -> {
                    pos++
                    result *= parsePower(xVal)
                }
                '/' -> {
                    pos++
                    val denom = parsePower(xVal)
                    result = if (abs(denom) < 1e-12) Double.NaN else result / denom
                }
                else -> {
                    // Implicit multiplication: e.g. 2x, 2(x+1), (x+1)(x-1), 2sin(x)
                    val ch = input[pos]
                    if (ch == '(' || ch.isLetter()) {
                        result *= parsePower(xVal)
                    } else {
                        return result
                    }
                }
            }
        }
        return result
    }

    private fun parsePower(xVal: Double): Double {
        val base = parseUnary(xVal)
        return if (pos < input.length && input[pos] == '^') {
            pos++
            val exponent = parsePower(xVal)
            base.pow(exponent)
        } else {
            base
        }
    }

    private fun parseUnary(xVal: Double): Double {
        if (pos < input.length) {
            if (input[pos] == '+') {
                pos++
                return parseUnary(xVal)
            }
            if (input[pos] == '-') {
                pos++
                return -parseUnary(xVal)
            }
        }
        return parsePrimary(xVal)
    }

    private fun parsePrimary(xVal: Double): Double {
        if (pos >= input.length) return Double.NaN
        val ch = input[pos]

        if (ch == '(') {
            pos++
            val inner = parseExpression(xVal)
            if (pos < input.length && input[pos] == ')') pos++
            return inner
        }

        if (ch.isDigit() || ch == '.') {
            val start = pos
            while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) pos++
            return input.substring(start, pos).toDoubleOrNull() ?: Double.NaN
        }

        if (ch.isLetter()) {
            val start = pos
            while (pos < input.length && input[pos].isLetter()) pos++
            val ident = input.substring(start, pos).lowercase()
            return when (ident) {
                "x" -> xVal
                "pi" -> Math.PI
                "e" -> Math.E
                "sin" -> sin(parseFuncArg(xVal))
                "cos" -> cos(parseFuncArg(xVal))
                "tan" -> tan(parseFuncArg(xVal))
                "asin" -> asin(parseFuncArg(xVal))
                "acos" -> acos(parseFuncArg(xVal))
                "atan" -> atan(parseFuncArg(xVal))
                "abs" -> abs(parseFuncArg(xVal))
                "sqrt" -> {
                    val v = parseFuncArg(xVal)
                    if (v < 0.0) Double.NaN else sqrt(v)
                }
                "log" -> {
                    val v = parseFuncArg(xVal)
                    if (v <= 0.0) Double.NaN else log10(v)
                }
                "ln" -> {
                    val v = parseFuncArg(xVal)
                    if (v <= 0.0) Double.NaN else ln(v)
                }
                "exp" -> exp(parseFuncArg(xVal))
                else -> Double.NaN
            }
        }

        return Double.NaN
    }

    private fun parseFuncArg(xVal: Double): Double {
        return if (pos < input.length && input[pos] == '(') {
            pos++
            val v = parseExpression(xVal)
            if (pos < input.length && input[pos] == ')') pos++
            v
        } else {
            parseUnary(xVal)
        }
    }

    companion object {
        private fun normalize(raw: String): String {
            return raw.trim()
                .replace(" ", "")
                .replace("×", "*")
                .replace("·", "*")
                .replace("÷", "/")
                .replace("−", "-")
                .replace("π", "pi")
                .replace("²", "^2")
                .replace("³", "^3")
                .replace("√", "sqrt")
                .removePrefix("y=")
                .removePrefix("f(x)=")
        }
    }
}
