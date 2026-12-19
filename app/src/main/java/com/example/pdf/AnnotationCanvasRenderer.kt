package com.example.pdf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.example.core.MathExpressionParser
import com.example.data.GeometryShapeType
import com.example.data.GraphStampAnnotation
import com.example.data.GridOverlayType
import com.example.data.PageAnnotationState
import com.example.data.ShapeAnnotation
import com.example.data.StrokeAnnotation
import com.example.data.TextStampAnnotation
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure Android Canvas renderer for Grids, Vector Strokes, 2D/3D Geometry Shapes,
 * Math Text Stamps, and Stamped Function Graphs.
 * Used for lossless PDF/PNG flattening export so saved exports match the screen pixel-for-pixel.
 */
object AnnotationCanvasRenderer {

    fun drawAnnotationsOnCanvas(
        canvas: Canvas,
        width: Float,
        height: Float,
        state: PageAnnotationState
    ) {
        if (state.gridOverlay != GridOverlayType.NONE) {
            drawGrid(canvas, width, height, state.gridOverlay)
        }
        state.items.forEach { item ->
            when (item) {
                is StrokeAnnotation -> drawStroke(canvas, width, height, item)
                is ShapeAnnotation -> drawShape(canvas, width, height, item)
                is TextStampAnnotation -> drawTextStamp(canvas, width, height, item)
                is GraphStampAnnotation -> drawGraphStamp(canvas, width, height, item)
            }
        }
    }

    private fun drawGrid(canvas: Canvas, w: Float, h: Float, type: GridOverlayType) {
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 56, 189, 248)
            strokeWidth = maxOf(1f, w * 0.0012f)
            style = Paint.Style.STROKE
        }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 37, 99, 235)
            strokeWidth = maxOf(2f, w * 0.0025f)
            style = Paint.Style.STROKE
        }
        val step = min(w, h) / 14f

        when (type) {
            GridOverlayType.SQUARE_GRAPH -> {
                var x = step
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, gridPaint)
                    x += step
                }
                var y = step
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, gridPaint)
                    y += step
                }
            }
            GridOverlayType.CARTESIAN_XY -> {
                val cx = w / 2f
                val cy = h / 2f
                var dx = step
                while (cx + dx < w || cx - dx > 0) {
                    canvas.drawLine(cx + dx, 0f, cx + dx, h, gridPaint)
                    canvas.drawLine(cx - dx, 0f, cx - dx, h, gridPaint)
                    dx += step
                }
                var dy = step
                while (cy + dy < h || cy - dy > 0) {
                    canvas.drawLine(0f, cy + dy, w, cy + dy, gridPaint)
                    canvas.drawLine(0f, cy - dy, w, cy - dy, gridPaint)
                    dy += step
                }
                canvas.drawLine(0f, cy, w, cy, axisPaint)
                canvas.drawLine(cx, 0f, cx, h, axisPaint)

                val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(220, 30, 64, 175)
                    textSize = maxOf(12f, step * 0.34f)
                    typeface = Typeface.MONOSPACE
                }
                for (i in -6..6) {
                    if (i != 0) {
                        val px = cx + i * step
                        if (px in 12f..(w - 24f)) canvas.drawText("$i", px - 6f, cy + step * 0.42f, numPaint)
                        val py = cy - i * step
                        if (py in 20f..(h - 12f)) canvas.drawText("$i", cx + 6f, py + 5f, numPaint)
                    }
                }
            }
            GridOverlayType.ISOMETRIC -> {
                val angle = Math.toRadians(30.0)
                val tan30 = (sin(angle) / cos(angle)).toFloat()
                var offset = -h
                while (offset < w + h) {
                    canvas.drawLine(offset, 0f, offset + h / tan30, h, gridPaint)
                    canvas.drawLine(offset, 0f, offset - h / tan30, h, gridPaint)
                    offset += step * 1.4f
                }
                var x = step
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, gridPaint)
                    x += step * 1.2f
                }
            }
            GridOverlayType.POLAR -> {
                val cx = w / 2f
                val cy = h / 2f
                val maxR = hypot(cx, cy)
                var r = step
                while (r < maxR) {
                    canvas.drawCircle(cx, cy, r, gridPaint)
                    r += step
                }
                for (deg in 0 until 360 step 30) {
                    val rad = Math.toRadians(deg.toDouble())
                    canvas.drawLine(cx, cy, cx + (maxR * cos(rad)).toFloat(), cy + (maxR * sin(rad)).toFloat(), gridPaint)
                }
            }
            GridOverlayType.NONE -> Unit
        }
    }

    private fun drawStroke(canvas: Canvas, w: Float, h: Float, stroke: StrokeAnnotation) {
        if (stroke.points.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke.colorArgb.toInt()
            if (stroke.isHighlighter) alpha = 95
            style = Paint.Style.STROKE
            strokeWidth = (stroke.widthNorm * min(w, h)).coerceAtLeast(2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (stroke.points.size == 1) {
            val p = stroke.points.first()
            canvas.drawPoint(p.x * w, p.y * h, paint)
            return
        }
        val path = Path()
        val first = stroke.points.first()
        path.moveTo(first.x * w, first.y * h)
        for (i in 1 until stroke.points.size) {
            val prev = stroke.points[i - 1]
            val cur = stroke.points[i]
            val midX = (prev.x + cur.x) * 0.5f * w
            val midY = (prev.y + cur.y) * 0.5f * h
            path.quadTo(prev.x * w, prev.y * h, midX, midY)
        }
        val last = stroke.points.last()
        path.lineTo(last.x * w, last.y * h)
        canvas.drawPath(path, paint)
    }

    private fun drawShape(canvas: Canvas, w: Float, h: Float, shape: ShapeAnnotation) {
        val x1 = shape.start.x * w
        val y1 = shape.start.y * h
        val x2 = shape.end.x * w
        val y2 = shape.end.y * h
        val left = minOf(x1, x2)
        val right = maxOf(x1, x2)
        val top = minOf(y1, y2)
        val bottom = maxOf(y1, y2)
        val sw = (shape.widthNorm * min(w, h)).coerceAtLeast(2.5f)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = shape.colorArgb.toInt()
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val dashPaint = Paint(paint).apply {
            pathEffect = DashPathEffect(floatArrayOf(sw * 3f, sw * 2.5f), 0f)
        }

        when (shape.shapeType) {
            GeometryShapeType.LINE -> canvas.drawLine(x1, y1, x2, y2, paint)
            GeometryShapeType.DASHED_LINE -> canvas.drawLine(x1, y1, x2, y2, dashPaint)
            GeometryShapeType.ARROW -> {
                canvas.drawLine(x1, y1, x2, y2, paint)
                drawArrowHead(canvas, x1, y1, x2, y2, sw * 4f, paint)
            }
            GeometryShapeType.DOUBLE_ARROW -> {
                canvas.drawLine(x1, y1, x2, y2, paint)
                drawArrowHead(canvas, x1, y1, x2, y2, sw * 4f, paint)
                drawArrowHead(canvas, x2, y2, x1, y1, sw * 4f, paint)
            }
            GeometryShapeType.RECTANGLE -> canvas.drawRect(left, top, right, bottom, paint)
            GeometryShapeType.SQUARE -> {
                val side = minOf(right - left, bottom - top)
                canvas.drawRect(left, top, left + side, top + side, paint)
            }
            GeometryShapeType.CIRCLE -> {
                val r = hypot(x2 - x1, y2 - y1) * 0.5f
                canvas.drawCircle((x1 + x2) * 0.5f, (y1 + y2) * 0.5f, r, paint)
            }
            GeometryShapeType.ELLIPSE -> canvas.drawOval(RectF(left, top, right, bottom), paint)
            GeometryShapeType.RIGHT_TRIANGLE -> {
                val p = Path().apply {
                    moveTo(left, top)
                    lineTo(left, bottom)
                    lineTo(right, bottom)
                    close()
                }
                canvas.drawPath(p, paint)
            }
            GeometryShapeType.ISOSCELES_TRIANGLE -> {
                val p = Path().apply {
                    moveTo((left + right) * 0.5f, top)
                    lineTo(left, bottom)
                    lineTo(right, bottom)
                    close()
                }
                canvas.drawPath(p, paint)
            }
            GeometryShapeType.ANGLE_ARC -> {
                canvas.drawLine(x1, y1, x2, y2, paint)
                val len = hypot(x2 - x1, y2 - y1)
                canvas.drawLine(x1, y1, x1 + len, y1, paint)
                val arcR = len * 0.35f
                val angleDeg = Math.toDegrees(atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())).toFloat()
                canvas.drawArc(RectF(x1 - arcR, y1 - arcR, x1 + arcR, y1 + arcR), 0f, angleDeg, false, paint)
            }
            GeometryShapeType.PARALLELOGRAM -> {
                val shift = (right - left) * 0.22f
                val p = Path().apply {
                    moveTo(left + shift, top)
                    lineTo(right, top)
                    lineTo(right - shift, bottom)
                    lineTo(left, bottom)
                    close()
                }
                canvas.drawPath(p, paint)
            }
            GeometryShapeType.CUBE_3D -> {
                val bw = (right - left) * 0.72f
                val bh = (bottom - top) * 0.72f
                val dx = (right - left) - bw
                val dy = (bottom - top) - bh
                canvas.drawRect(left, top + dy, left + bw, bottom, paint)
                canvas.drawRect(left + dx, top, right, top + bh, dashPaint)
                canvas.drawLine(left, top + dy, left + dx, top, paint)
                canvas.drawLine(left + bw, top + dy, right, top, paint)
                canvas.drawLine(left + bw, bottom, right, top + bh, paint)
                canvas.drawLine(left, bottom, left + dx, top + bh, dashPaint)
            }
            GeometryShapeType.CYLINDER_3D -> {
                val rx = (right - left) * 0.5f
                val ry = ((bottom - top) * 0.16f).coerceAtLeast(8f)
                canvas.drawOval(RectF(left, top, right, top + ry * 2f), paint)
                canvas.drawLine(left, top + ry, left, bottom - ry, paint)
                canvas.drawLine(right, top + ry, right, bottom - ry, paint)
                canvas.drawArc(RectF(left, bottom - ry * 2f, right, bottom), 0f, 180f, false, paint)
                canvas.drawArc(RectF(left, bottom - ry * 2f, right, bottom), 180f, 180f, false, dashPaint)
            }
            GeometryShapeType.CONE_3D -> {
                val ry = ((bottom - top) * 0.16f).coerceAtLeast(8f)
                val apexX = (left + right) * 0.5f
                canvas.drawLine(apexX, top, left, bottom - ry, paint)
                canvas.drawLine(apexX, top, right, bottom - ry, paint)
                canvas.drawArc(RectF(left, bottom - ry * 2f, right, bottom), 0f, 180f, false, paint)
                canvas.drawArc(RectF(left, bottom - ry * 2f, right, bottom), 180f, 180f, false, dashPaint)
            }
            GeometryShapeType.SPHERE_3D -> {
                val cx = (left + right) * 0.5f
                val cy = (top + bottom) * 0.5f
                val r = minOf(right - left, bottom - top) * 0.5f
                canvas.drawCircle(cx, cy, r, paint)
                canvas.drawOval(RectF(cx - r, cy - r * 0.32f, cx + r, cy + r * 0.32f), dashPaint)
                canvas.drawOval(RectF(cx - r * 0.32f, cy - r, cx + r * 0.32f, cy + r), dashPaint)
            }
            GeometryShapeType.PYRAMID_3D -> {
                val apexX = (left + right) * 0.5f
                val baseBackY = bottom - (bottom - top) * 0.25f
                val baseShift = (right - left) * 0.2f
                val p = Path().apply {
                    moveTo(left, bottom)
                    lineTo(right - baseShift, bottom)
                    lineTo(right, baseBackY)
                }
                canvas.drawPath(p, paint)
                canvas.drawLine(left, bottom, left + baseShift, baseBackY, dashPaint)
                canvas.drawLine(left + baseShift, baseBackY, right, baseBackY, dashPaint)
                canvas.drawLine(apexX, top, left, bottom, paint)
                canvas.drawLine(apexX, top, right - baseShift, bottom, paint)
                canvas.drawLine(apexX, top, right, baseBackY, paint)
                canvas.drawLine(apexX, top, left + baseShift, baseBackY, dashPaint)
            }
        }
    }

    private fun drawArrowHead(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, len: Float, paint: Paint) {
        val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
        val a1 = angle - PI * 0.82
        val a2 = angle + PI * 0.82
        canvas.drawLine(x2, y2, (x2 + len * cos(a1)).toFloat(), (y2 + len * sin(a1)).toFloat(), paint)
        canvas.drawLine(x2, y2, (x2 + len * cos(a2)).toFloat(), (y2 + len * sin(a2)).toFloat(), paint)
    }

    private fun drawTextStamp(canvas: Canvas, w: Float, h: Float, stamp: TextStampAnnotation) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stamp.colorArgb.toInt()
            textSize = (stamp.fontSizeSp * (w / 420f)).coerceIn(18f, 96f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(stamp.text, stamp.position.x * w, stamp.position.y * h, paint)
    }

    private fun drawGraphStamp(canvas: Canvas, w: Float, h: Float, graph: GraphStampAnnotation) {
        val gw = graph.widthNorm * w
        val gh = graph.heightNorm * h
        val left = (graph.center.x * w - gw / 2f).coerceIn(8f, (w - gw - 8f).coerceAtLeast(8f))
        val top = (graph.center.y * h - gh / 2f).coerceIn(8f, (h - gh - 8f).coerceAtLeast(8f))
        val rect = RectF(left, top, left + gw, top + gh)

        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 15, 23, 42) }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = graph.colorArgb.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(rect, 16f, 16f, bg)
        canvas.drawRoundRect(rect, 16f, 16f, border)

        val pad = 18f
        val plotRect = RectF(left + pad, top + pad + 20f, rect.right - pad, rect.bottom - pad)
        val gridP = Paint().apply { color = Color.argb(70, 148, 163, 184); strokeWidth = 1f }
        val axisP = Paint().apply { color = Color.argb(210, 226, 232, 240); strokeWidth = 2f }

        val mapX: (Double) -> Float = { x ->
            (plotRect.left + ((x - graph.xMin) / (graph.xMax - graph.xMin)) * plotRect.width()).toFloat()
        }
        val mapY: (Double) -> Float = { y ->
            (plotRect.bottom - ((y - graph.yMin) / (graph.yMax - graph.yMin)) * plotRect.height()).toFloat()
        }

        for (gx in graph.xMin.toInt()..graph.xMax.toInt()) {
            val px = mapX(gx.toDouble())
            if (px in plotRect.left..plotRect.right) canvas.drawLine(px, plotRect.top, px, plotRect.bottom, gridP)
        }
        for (gy in graph.yMin.toInt()..graph.yMax.toInt()) {
            val py = mapY(gy.toDouble())
            if (py in plotRect.top..plotRect.bottom) canvas.drawLine(plotRect.left, py, plotRect.right, py, gridP)
        }

        val y0 = mapY(0.0)
        if (y0 in plotRect.top..plotRect.bottom) canvas.drawLine(plotRect.left, y0, plotRect.right, y0, axisP)
        val x0 = mapX(0.0)
        if (x0 in plotRect.left..plotRect.right) canvas.drawLine(x0, plotRect.top, x0, plotRect.bottom, axisP)

        val parser = MathExpressionParser(graph.expression)
        val curveP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = graph.colorArgb.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
        }
        val path = Path()
        var started = false
        val steps = 160
        for (i in 0..steps) {
            val x = graph.xMin + (graph.xMax - graph.xMin) * i / steps
            val y = parser.evaluate(x)
            if (y.isNaN() || y.isInfinite() || y < graph.yMin - 5 || y > graph.yMax + 5) {
                started = false
                continue
            }
            val px = mapX(x)
            val py = mapY(y).coerceIn(plotRect.top, plotRect.bottom)
            if (!started) {
                path.moveTo(px, py)
                started = true
            } else {
                path.lineTo(px, py)
            }
        }
        canvas.drawPath(path, curveP)

        val labelP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = maxOf(14f, gw * 0.045f)
            typeface = Typeface.MONOSPACE
        }
        canvas.drawText("f(x) = ${graph.expression}", left + pad, top + pad + 10f, labelP)
    }
}
