package com.example.math

import com.example.data.GeometryShapeType
import com.example.data.NormPoint
import com.example.data.ShapeAnnotation
import java.util.UUID
import kotlin.math.*

/**
 * Phase 8.2: Auto-Shape Recognizer for freehand teacher drawings.
 * Converts rough hand-drawn lines, circles, rectangles, and triangles into clean geometric shapes.
 */
object ShapeAutoRecognizer {

    fun tryRecognizeShape(
        points: List<NormPoint>,
        colorArgb: Long,
        widthNorm: Float
    ): ShapeAnnotation? {
        if (points.size < 8) return null
        val pathLen = totalLength(points)
        if (pathLen < 0.05f) return null

        val first = points.first()
        val last = points.last()
        val chord = dist(first, last)

        // 1. Straight Line check (end-to-end chord is ≥ 94% of total path length)
        if (chord / pathLen >= 0.94f) {
            return ShapeAnnotation(
                id = UUID.randomUUID().toString(),
                shapeType = GeometryShapeType.LINE,
                start = first,
                end = last,
                colorArgb = colorArgb,
                widthNorm = widthNorm
            )
        }

        // Closed-shape checks require start & end within 22% of path length
        if (chord > pathLen * 0.22f) return null

        val minX = points.minOf { it.x }
        val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }
        val maxY = points.maxOf { it.y }
        val boxW = maxX - minX
        val boxH = maxY - minY
        if (boxW < 0.03f || boxH < 0.03f) return null

        // 2. Circle / Ellipse check: low radial variance around bounding-box center
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val rx = (boxW * 0.5f).coerceAtLeast(1e-4f)
        val ry = (boxH * 0.5f).coerceAtLeast(1e-4f)
        val normRadii = points.map { p -> hypot((p.x - cx) / rx, (p.y - cy) / ry) }
        val meanR = normRadii.average().toFloat()
        val stdR = sqrt(normRadii.map { (it - meanR) * (it - meanR) }.average()).toFloat()

        if (meanR in 0.80f..1.20f && stdR <= 0.13f) {
            val isCircle = abs(boxW - boxH) / max(boxW, boxH) <= 0.22f
            return ShapeAnnotation(
                id = UUID.randomUUID().toString(),
                shapeType = if (isCircle) GeometryShapeType.CIRCLE else GeometryShapeType.ELLIPSE,
                start = NormPoint(minX, minY),
                end = NormPoint(maxX, maxY),
                colorArgb = colorArgb,
                widthNorm = widthNorm
            )
        }

        // 3. Polygon simplification via Ramer-Douglas-Peucker
        val closed = points + first
        val simplified = rdp(closed, epsilon = max(boxW, boxH) * 0.085f)
        val vertices = if (simplified.size > 1 && dist(simplified.first(), simplified.last()) < 0.05f) {
            simplified.dropLast(1)
        } else {
            simplified
        }

        return when (vertices.size) {
            3 -> ShapeAnnotation(
                id = UUID.randomUUID().toString(),
                shapeType = GeometryShapeType.ISOSCELES_TRIANGLE,
                start = NormPoint(minX, minY),
                end = NormPoint(maxX, maxY),
                colorArgb = colorArgb,
                widthNorm = widthNorm
            )
            4 -> {
                val isSquare = abs(boxW - boxH) / max(boxW, boxH) <= 0.16f
                ShapeAnnotation(
                    id = UUID.randomUUID().toString(),
                    shapeType = if (isSquare) GeometryShapeType.SQUARE else GeometryShapeType.RECTANGLE,
                    start = NormPoint(minX, minY),
                    end = NormPoint(maxX, maxY),
                    colorArgb = colorArgb,
                    widthNorm = widthNorm
                )
            }
            else -> null
        }
    }

    private fun rdp(pts: List<NormPoint>, epsilon: Float): List<NormPoint> {
        if (pts.size < 3) return pts
        var maxDist = 0f
        var index = 0
        val a = pts.first()
        val b = pts.last()
        for (i in 1 until pts.size - 1) {
            val d = pointToSegmentDistance(pts[i], a, b)
            if (d > maxDist) {
                maxDist = d
                index = i
            }
        }
        return if (maxDist > epsilon) {
            val left = rdp(pts.subList(0, index + 1), epsilon)
            val right = rdp(pts.subList(index, pts.size), epsilon)
            left.dropLast(1) + right
        } else {
            listOf(a, b)
        }
    }

    private fun pointToSegmentDistance(p: NormPoint, a: NormPoint, b: NormPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-8f) return dist(p, a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    private fun totalLength(pts: List<NormPoint>): Float {
        var sum = 0f
        for (i in 1 until pts.size) sum += dist(pts[i - 1], pts[i])
        return sum
    }

    private fun dist(a: NormPoint, b: NormPoint): Float = hypot(b.x - a.x, b.y - a.y)
}
