package com.example.core

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code encoder (Byte mode, Error Correction Level L, Versions 1..6).
 * Zero external library dependencies for ultra-lightweight APK size on HY300A projectors.
 */
object QrCodeGenerator {

    private data class VersionSpec(
        val version: Int,
        val size: Int,
        val dataCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val numBlocks: Int,
        val alignmentCenters: IntArray
    )

    // Standard QR Error Correction Level L capacity table (Versions 1..6)
    private val specs = listOf(
        VersionSpec(1, 21, 19, 7, 1, intArrayOf()),
        VersionSpec(2, 25, 34, 10, 1, intArrayOf(6, 18)),
        VersionSpec(3, 29, 55, 15, 1, intArrayOf(6, 22)),
        VersionSpec(4, 33, 80, 20, 1, intArrayOf(6, 26)),
        VersionSpec(5, 37, 108, 26, 1, intArrayOf(6, 30)),
        VersionSpec(6, 41, 136, 18, 2, intArrayOf(6, 34))
    )

    fun encode(text: String): Array<BooleanArray> {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val spec = specs.firstOrNull { bytes.size <= it.dataCodewords - 2 } ?: specs.last()
        val payload = bytes.take((spec.dataCodewords - 2).coerceAtLeast(1)).toByteArray()

        val dataCodewords = buildDataCodewords(payload, spec.dataCodewords)
        val finalBytes = interleaveWithEcc(dataCodewords, spec)

        val size = spec.size
        val modules = Array(size) { BooleanArray(size) }
        val isFunction = Array(size) { BooleanArray(size) }

        placeFinderPatterns(modules, isFunction, size)
        placeAlignmentPatterns(modules, isFunction, spec.alignmentCenters)
        placeTimingPatterns(modules, isFunction, size)
        // Dark module
        modules[size - 8][8] = true
        isFunction[size - 8][8] = true
        reserveFormatInfo(isFunction, size)

        placeDataBits(modules, isFunction, finalBytes, size)

        // Pick best mask (0..7)
        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestGrid = modules
        for (mask in 0..7) {
            val candidate = Array(size) { r -> modules[r].clone() }
            applyMask(candidate, isFunction, mask, size)
            writeFormatInfo(candidate, mask, size)
            val penalty = computePenalty(candidate, size)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestGrid = candidate
            }
        }
        // Ensure format info is written on winner
        writeFormatInfo(bestGrid, bestMask, size)
        return bestGrid
    }

    private fun buildDataCodewords(payload: ByteArray, capacity: Int): ByteArray {
        val bits = ArrayList<Boolean>(capacity * 8)
        // Mode indicator: Byte mode = 0100
        appendBits(bits, 0b0100, 4)
        // Character count (8 bits for versions 1..9)
        appendBits(bits, payload.size, 8)
        for (b in payload) {
            appendBits(bits, b.toInt() and 0xFF, 8)
        }
        // Terminator up to 4 zeros
        val maxBits = capacity * 8
        val termLen = minOf(4, maxBits - bits.size)
        repeat(termLen) { bits.add(false) }
        while (bits.size % 8 != 0) bits.add(false)

        val out = ByteArray(capacity)
        var idx = 0
        var bitPos = 0
        while (bitPos < bits.size && idx < capacity) {
            var v = 0
            for (i in 0 until 8) {
                v = (v shl 1) or if (bits[bitPos + i]) 1 else 0
            }
            out[idx++] = v.toByte()
            bitPos += 8
        }
        var padToggle = true
        while (idx < capacity) {
            out[idx++] = (if (padToggle) 0xEC else 0x11).toByte()
            padToggle = !padToggle
        }
        return out
    }

    private fun appendBits(bits: MutableList<Boolean>, value: Int, count: Int) {
        for (i in count - 1 downTo 0) {
            bits.add(((value ushr i) and 1) != 0)
        }
    }

    private fun interleaveWithEcc(data: ByteArray, spec: VersionSpec): ByteArray {
        val numBlocks = spec.numBlocks
        val blockLen = data.size / numBlocks
        val blocks = Array(numBlocks) { b ->
            data.copyOfRange(b * blockLen, (b + 1) * blockLen)
        }
        val genPoly = rsGeneratorPoly(spec.ecCodewordsPerBlock)
        val eccBlocks = Array(numBlocks) { b ->
            rsComputeRemainder(blocks[b], genPoly)
        }

        val total = data.size + numBlocks * spec.ecCodewordsPerBlock
        val result = ByteArray(total)
        var outIdx = 0
        for (i in 0 until blockLen) {
            for (b in 0 until numBlocks) {
                result[outIdx++] = blocks[b][i]
            }
        }
        for (i in 0 until spec.ecCodewordsPerBlock) {
            for (b in 0 until numBlocks) {
                result[outIdx++] = eccBlocks[b][i]
            }
        }
        return result
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        var root = 1
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
            root = gfMul(root, 2)
        }
        return poly
    }

    private fun rsComputeRemainder(data: ByteArray, genPoly: IntArray): ByteArray {
        val eccLen = genPoly.size - 1
        val rem = IntArray(eccLen)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor rem[0]
            System.arraycopy(rem, 1, rem, 0, eccLen - 1)
            rem[eccLen - 1] = 0
            for (i in 0 until eccLen) {
                rem[i] = rem[i] xor gfMul(genPoly[i + 1], factor)
            }
        }
        return ByteArray(eccLen) { rem[it].toByte() }
    }

    private fun gfMul(a: Int, b: Int): Int {
        var x = a
        var y = b
        var r = 0
        repeat(8) {
            if ((y and 1) != 0) r = r xor x
            val carry = (x and 0x80) != 0
            x = (x shl 1) and 0xFF
            if (carry) x = x xor 0x1D
            y = y ushr 1
        }
        return r
    }

    private fun placeFinderPatterns(m: Array<BooleanArray>, f: Array<BooleanArray>, size: Int) {
        val origins = arrayOf(0 to 0, 0 to (size - 7), (size - 7) to 0)
        for ((r0, c0) in origins) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val r = r0 + dr
                    val c = c0 + dc
                    if (r in 0 until size && c in 0 until size) {
                        val isBorder = dr == -1 || dr == 7 || dc == -1 || dc == 7
                        val dist = maxOf(kotlin.math.abs(dr - 3), kotlin.math.abs(dc - 3))
                        m[r][c] = !isBorder && (dist == 0 || dist == 1 || dist == 3)
                        f[r][c] = true
                    }
                }
            }
        }
    }

    private fun placeAlignmentPatterns(m: Array<BooleanArray>, f: Array<BooleanArray>, centers: IntArray) {
        for (r0 in centers) {
            for (c0 in centers) {
                if (f[r0][c0]) continue
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                        m[r0 + dr][c0 + dc] = (dist == 0 || dist == 2)
                        f[r0 + dr][c0 + dc] = true
                    }
                }
            }
        }
    }

    private fun placeTimingPatterns(m: Array<BooleanArray>, f: Array<BooleanArray>, size: Int) {
        for (i in 8 until size - 8) {
            val bit = (i % 2 == 0)
            if (!f[6][i]) {
                m[6][i] = bit
                f[6][i] = true
            }
            if (!f[i][6]) {
                m[i][6] = bit
                f[i][6] = true
            }
        }
    }

    private fun reserveFormatInfo(f: Array<BooleanArray>, size: Int) {
        for (i in 0..8) {
            f[8][i] = true
            f[i][8] = true
        }
        for (i in size - 8 until size) {
            f[8][i] = true
            f[i][8] = true
        }
    }

    private fun placeDataBits(m: Array<BooleanArray>, f: Array<BooleanArray>, data: ByteArray, size: Int) {
        var bitIdx = 0
        val totalBits = data.size * 8
        var col = size - 1
        var upward = true
        while (col > 0) {
            if (col == 6) col-- // Skip vertical timing column
            for (i in 0 until size) {
                val row = if (upward) size - 1 - i else i
                for (dx in 0..1) {
                    val c = col - dx
                    if (!f[row][c]) {
                        val bit = if (bitIdx < totalBits) {
                            ((data[bitIdx / 8].toInt() ushr (7 - (bitIdx % 8))) and 1) != 0
                        } else false
                        m[row][c] = bit
                        bitIdx++
                    }
                }
            }
            upward = !upward
            col -= 2
        }
    }

    private fun applyMask(m: Array<BooleanArray>, f: Array<BooleanArray>, mask: Int, size: Int) {
        for (r in 0 until size) {
            for (c in 0 until size) {
                if (f[r][c]) continue
                val invert = when (mask) {
                    0 -> (r + c) % 2 == 0
                    1 -> r % 2 == 0
                    2 -> c % 3 == 0
                    3 -> (r + c) % 3 == 0
                    4 -> ((r / 2) + (c / 3)) % 2 == 0
                    5 -> (r * c) % 2 + (r * c) % 3 == 0
                    6 -> ((r * c) % 2 + (r * c) % 3) % 2 == 0
                    else -> ((r + c) % 2 + (r * c) % 3) % 2 == 0
                }
                if (invert) m[r][c] = !m[r][c]
            }
        }
    }

    private fun writeFormatInfo(m: Array<BooleanArray>, mask: Int, size: Int) {
        // EC Level L = 01
        val data = (0b01 shl 3) or mask
        var rem = data
        repeat(10) {
            rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
        }
        val bits = ((data shl 10) or rem) xor 0x5412

        // First copy around top-left
        for (i in 0..5) m[i][8] = getBit(bits, i)
        m[7][8] = getBit(bits, 6)
        m[8][8] = getBit(bits, 7)
        m[8][7] = getBit(bits, 8)
        for (i in 9..14) m[8][14 - i] = getBit(bits, i)

        // Second copy
        for (i in 0..7) m[8][size - 1 - i] = getBit(bits, i)
        for (i in 8..14) m[size - 15 + i][8] = getBit(bits, i)
    }

    private fun getBit(bits: Int, i: Int): Boolean = ((bits ushr i) and 1) != 0

    private fun computePenalty(m: Array<BooleanArray>, size: Int): Int {
        var penalty = 0
        for (r in 0 until size) {
            var runColor = m[r][0]
            var runLen = 1
            for (c in 1 until size) {
                if (m[r][c] == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = m[r][c]
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        for (c in 0 until size) {
            var runColor = m[0][c]
            var runLen = 1
            for (r in 1 until size) {
                if (m[r][c] == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = m[r][c]
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        return penalty
    }
}
