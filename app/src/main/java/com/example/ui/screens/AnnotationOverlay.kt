package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.pdf.AnnotationCanvasRenderer
import com.example.projector.KeystoneProjectionEngine
import com.example.ui.theme.*
import java.util.UUID
import kotlin.math.*

/**
 * Full vector annotation + coordinate grid + interactive math instruments + teacher presentation helpers
 * overlaid cleanly in normalized 0..1 page coordinates on top of any PDF or Image page.
 */
@Composable
fun AnnotationOverlayLayer(
    pageAnnotations: PageAnnotationState,
    toolbar: AnnotationToolbarState,
    instruments: MathInstrumentState,
    helpers: PresentationHelpersState,
    pageBitmap: Bitmap?,
    onAddItem: (PageAnnotationItem) -> Unit,
    onEraseNear: (Float, Float) -> Unit,
    onRequestTextStamp: (NormPoint) -> Unit,
    onUpdateInstruments: ((MathInstrumentState) -> MathInstrumentState) -> Unit,
    onUpdateHelpers: ((PresentationHelpersState) -> PresentationHelpersState) -> Unit,
    onTapPassive: () -> Unit,
    keystone: KeystoneState = KeystoneState(),
    modifier: Modifier = Modifier
) {
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    var liveStrokePoints by remember { mutableStateOf<List<NormPoint>>(emptyList()) }
    var liveShapeStart by remember { mutableStateOf<NormPoint?>(null) }
    var liveShapeEnd by remember { mutableStateOf<NormPoint?>(null) }

    val strokeWidths = remember { listOf(0.0045f, 0.0085f, 0.015f) }
    val activeWidthNorm = strokeWidths[toolbar.strokeWidthIndex.coerceIn(0, 2)]

    val isInteractiveDrawTool = toolbar.activeTool != AnnotationTool.NONE
    val latestToolbar by rememberUpdatedState(toolbar)
    val latestInstruments by rememberUpdatedState(instruments)
    val latestKeystone by rememberUpdatedState(keystone)
    val latestActiveWidth by rememberUpdatedState(activeWidthNorm)

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { canvasSize = it }
    ) {
        // 1. Vector Ink, Grid, Shapes, Stamped Graphs, Laser, Spotlight & Magnifier Canvas
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isInteractiveDrawTool) {
                        Modifier
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    val mapped = KeystoneProjectionEngine.mapScreenToNorm(
                                        offset.x,
                                        offset.y,
                                        size.width.toFloat().coerceAtLeast(1f),
                                        size.height.toFloat().coerceAtLeast(1f),
                                        latestKeystone
                                    )
                                    val nx = mapped.x
                                    val ny = mapped.y
                                    when (latestToolbar.activeTool) {
                                        AnnotationTool.TEXT -> onRequestTextStamp(NormPoint(nx, ny))
                                        AnnotationTool.ERASER -> onEraseNear(nx, ny)
                                        AnnotationTool.SPOTLIGHT -> onUpdateHelpers { it.copy(spotlightActive = true, spotlightCenter = NormPoint(nx, ny)) }
                                        AnnotationTool.MAGNIFIER -> onUpdateHelpers { it.copy(magnifierActive = true, magnifierCenter = NormPoint(nx, ny)) }
                                        else -> Unit
                                    }
                                }
                            }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        val raw = KeystoneProjectionEngine.mapScreenToNorm(
                                            start.x,
                                            start.y,
                                            size.width.toFloat().coerceAtLeast(1f),
                                            size.height.toFloat().coerceAtLeast(1f),
                                            latestKeystone
                                        )
                                        val pt = maybeSnapToRuler(raw, latestInstruments)
                                        when (latestToolbar.activeTool) {
                                            AnnotationTool.PEN, AnnotationTool.HIGHLIGHTER -> {
                                                liveStrokePoints = listOf(pt)
                                            }
                                            AnnotationTool.SHAPE -> {
                                                liveShapeStart = pt
                                                liveShapeEnd = pt
                                            }
                                            AnnotationTool.ERASER -> onEraseNear(raw.x, raw.y)
                                            AnnotationTool.LASER -> onUpdateHelpers { it.copy(laserPoint = raw, laserTrail = listOf(raw)) }
                                            AnnotationTool.SPOTLIGHT -> onUpdateHelpers { it.copy(spotlightActive = true, spotlightCenter = raw) }
                                            AnnotationTool.MAGNIFIER -> onUpdateHelpers { it.copy(magnifierActive = true, magnifierCenter = raw) }
                                            else -> Unit
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val pos = change.position
                                        val raw = KeystoneProjectionEngine.mapScreenToNorm(
                                            pos.x,
                                            pos.y,
                                            size.width.toFloat().coerceAtLeast(1f),
                                            size.height.toFloat().coerceAtLeast(1f),
                                            latestKeystone
                                        )
                                        val pt = maybeSnapToRuler(raw, latestInstruments)
                                        when (latestToolbar.activeTool) {
                                            AnnotationTool.PEN, AnnotationTool.HIGHLIGHTER -> {
                                                liveStrokePoints = liveStrokePoints + pt
                                            }
                                            AnnotationTool.SHAPE -> {
                                                liveShapeEnd = pt
                                            }
                                            AnnotationTool.ERASER -> onEraseNear(raw.x, raw.y)
                                            AnnotationTool.LASER -> onUpdateHelpers {
                                                it.copy(laserPoint = raw, laserTrail = (it.laserTrail + raw).takeLast(14))
                                            }
                                            AnnotationTool.SPOTLIGHT -> onUpdateHelpers { it.copy(spotlightCenter = raw) }
                                            AnnotationTool.MAGNIFIER -> onUpdateHelpers { it.copy(magnifierCenter = raw) }
                                            else -> Unit
                                        }
                                    },
                                    onDragEnd = {
                                        val tb = latestToolbar
                                        val wNorm = latestActiveWidth
                                        when (tb.activeTool) {
                                            AnnotationTool.PEN, AnnotationTool.HIGHLIGHTER -> {
                                                if (liveStrokePoints.isNotEmpty()) {
                                                    val isHl = tb.activeTool == AnnotationTool.HIGHLIGHTER
                                                    onAddItem(
                                                        StrokeAnnotation(
                                                            id = UUID.randomUUID().toString(),
                                                            points = liveStrokePoints,
                                                            colorArgb = tb.selectedColor.toArgb().toLong(),
                                                            widthNorm = if (isHl) wNorm * 2.8f else wNorm,
                                                            isHighlighter = isHl
                                                        )
                                                    )
                                                }
                                                liveStrokePoints = emptyList()
                                            }
                                            AnnotationTool.SHAPE -> {
                                                val s = liveShapeStart
                                                val e = liveShapeEnd
                                                if (s != null && e != null) {
                                                    onAddItem(
                                                        ShapeAnnotation(
                                                            id = UUID.randomUUID().toString(),
                                                            shapeType = tb.activeShape,
                                                            start = s,
                                                            end = e,
                                                            colorArgb = tb.selectedColor.toArgb().toLong(),
                                                            widthNorm = wNorm
                                                        )
                                                    )
                                                }
                                                liveShapeStart = null
                                                liveShapeEnd = null
                                            }
                                            AnnotationTool.LASER -> {
                                                onUpdateHelpers { it.copy(laserPoint = null, laserTrail = emptyList()) }
                                            }
                                            else -> Unit
                                        }
                                    },
                                    onDragCancel = {
                                        liveStrokePoints = emptyList()
                                        liveShapeStart = null
                                        liveShapeEnd = null
                                    }
                                )
                            }
                    } else {
                        Modifier.pointerInput(Unit) {
                            detectTapGestures(onTap = { onTapPassive() })
                        }
                    }
                )
        ) {
            val w = size.width
            val h = size.height
            val warpMatrix = if (keystone.isIdentity) null else KeystoneProjectionEngine.buildWarpMatrix(w, h, keystone)

            // Draw committed grid + annotations via shared lossless renderer (through 4-corner keystone warp!)
            if (toolbar.showInk || pageAnnotations.gridOverlay != GridOverlayType.NONE) {
                val renderState = if (toolbar.showInk) pageAnnotations else pageAnnotations.copy(items = emptyList())
                drawIntoCanvas { composeCanvas ->
                    val native = composeCanvas.nativeCanvas
                    native.save()
                    warpMatrix?.let { native.concat(it) }
                    AnnotationCanvasRenderer.drawAnnotationsOnCanvas(
                        native,
                        w,
                        h,
                        renderState
                    )
                    native.restore()
                }
            }

            // Live stroke preview
            if (liveStrokePoints.size >= 2) {
                val isHl = toolbar.activeTool == AnnotationTool.HIGHLIGHTER
                val preview = StrokeAnnotation(
                    id = "preview",
                    points = liveStrokePoints,
                    colorArgb = toolbar.selectedColor.toArgb().toLong(),
                    widthNorm = if (isHl) activeWidthNorm * 2.8f else activeWidthNorm,
                    isHighlighter = isHl
                )
                drawIntoCanvas { c ->
                    val native = c.nativeCanvas
                    native.save()
                    warpMatrix?.let { native.concat(it) }
                    AnnotationCanvasRenderer.drawAnnotationsOnCanvas(
                        native,
                        w,
                        h,
                        PageAnnotationState(items = listOf(preview))
                    )
                    native.restore()
                }
            }

            // Live 2D/3D shape preview
            val shStart = liveShapeStart
            val shEnd = liveShapeEnd
            if (shStart != null && shEnd != null) {
                val previewShape = ShapeAnnotation(
                    id = "preview_shape",
                    shapeType = toolbar.activeShape,
                    start = shStart,
                    end = shEnd,
                    colorArgb = toolbar.selectedColor.toArgb().toLong(),
                    widthNorm = activeWidthNorm
                )
                drawIntoCanvas { c ->
                    val native = c.nativeCanvas
                    native.save()
                    warpMatrix?.let { native.concat(it) }
                    AnnotationCanvasRenderer.drawAnnotationsOnCanvas(
                        native,
                        w,
                        h,
                        PageAnnotationState(items = listOf(previewShape))
                    )
                    native.restore()
                }
            }

            // Spotlight / Curtain Reveal Mask (mapped through active keystone warp!)
            if (helpers.spotlightActive) {
                drawSpotlightMask(helpers, w, h, keystone)
            }

            // Glowing Laser Pointer with Smooth Trail (Local OR Remote Phone, mapped through keystone!)
            if (helpers.laserPoint != null) {
                drawLaserPointer(helpers.laserPoint, helpers.laserTrail, w, h, keystone)
            }

            // 2.5x Magnifier Lens (mapped through keystone!)
            if (helpers.magnifierActive && pageBitmap != null && !pageBitmap.isRecycled) {
                drawMagnifierLens(pageBitmap, helpers.magnifierCenter, w, h, keystone)
            }
        }

        // 2. INTERACTIVE FLOATING MATH INSTRUMENTS OVER THE PDF
        if (instruments.showRuler) {
            VirtualRulerWidget(
                state = instruments,
                parentSize = canvasSize,
                onUpdate = onUpdateInstruments
            )
        }
        if (instruments.showProtractor) {
            VirtualProtractorWidget(
                state = instruments,
                parentSize = canvasSize,
                onUpdate = onUpdateInstruments
            )
        }
        if (instruments.showSetSquare) {
            VirtualSetSquareWidget(
                state = instruments,
                parentSize = canvasSize,
                onUpdate = onUpdateInstruments
            )
        }
        if (instruments.showCompass) {
            VirtualCompassWidget(
                state = instruments,
                parentSize = canvasSize,
                inkColor = toolbar.selectedColor,
                onUpdate = onUpdateInstruments,
                onStampCircle = { cx, cy, rNorm ->
                    onAddItem(
                        ShapeAnnotation(
                            id = UUID.randomUUID().toString(),
                            shapeType = GeometryShapeType.CIRCLE,
                            start = NormPoint((cx - rNorm).coerceIn(0f, 1f), (cy - rNorm).coerceIn(0f, 1f)),
                            end = NormPoint((cx + rNorm).coerceIn(0f, 1f), (cy + rNorm).coerceIn(0f, 1f)),
                            colorArgb = toolbar.selectedColor.toArgb().toLong(),
                            widthNorm = activeWidthNorm
                        )
                    )
                }
            )
        }
    }
}

/**
 * Snaps pen points cleanly onto the Virtual Ruler's top edge when drawing near it!
 */
private fun maybeSnapToRuler(pt: NormPoint, inst: MathInstrumentState): NormPoint {
    if (!inst.showRuler) return pt
    val rad = Math.toRadians(inst.rulerAngleDeg.toDouble())
    val cosA = cos(rad).toFloat()
    val sinA = sin(rad).toFloat()
    val dx = pt.x - inst.rulerX
    val dy = pt.y - inst.rulerY
    // Project onto ruler local axes (along = u, perpendicular = v)
    val u = dx * cosA + dy * sinA
    val v = -dx * sinA + dy * cosA
    // Ruler half-length ~0.28, top edge around v = -0.045
    if (abs(u) <= 0.30f && abs(v + 0.045f) <= 0.038f) {
        val snappedV = -0.045f
        val sx = inst.rulerX + u * cosA - snappedV * sinA
        val sy = inst.rulerY + u * sinA + snappedV * cosA
        return NormPoint(sx.coerceIn(0f, 1f), sy.coerceIn(0f, 1f))
    }
    return pt
}

private fun DrawScope.drawSpotlightMask(helpers: PresentationHelpersState, w: Float, h: Float, keystone: KeystoneState) {
    val (cx, cy) = KeystoneProjectionEngine.mapNormToScreen(helpers.spotlightCenter, w, h, keystone)
    val maskColor = Color(0xCC060910)

    if (helpers.spotlightMode == SpotlightMode.HORIZONTAL_BAND) {
        val bandHalf = h * 0.12f
        val topH = (cy - bandHalf).coerceAtLeast(0f)
        val botY = (cy + bandHalf).coerceAtMost(h)
        drawRect(maskColor, topLeft = Offset.Zero, size = Size(w, topH))
        drawRect(maskColor, topLeft = Offset(0f, botY), size = Size(w, h - botY))
        drawLine(TvFocusCyan, Offset(0f, topH), Offset(w, topH), strokeWidth = 2.dp.toPx())
        drawLine(TvFocusCyan, Offset(0f, botY), Offset(w, botY), strokeWidth = 2.dp.toPx())
    } else {
        val radius = minOf(w, h) * helpers.spotlightRadiusNorm
        val path = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(0f, 0f, w, h))
            addOval(Rect(cx - radius, cy - radius, cx + radius, cy + radius))
        }
        drawPath(path, maskColor)
        drawCircle(TvFocusCyan, radius = radius, center = Offset(cx, cy), style = Stroke(width = 2.5.dp.toPx()))
    }
}

private fun DrawScope.drawLaserPointer(
    point: NormPoint,
    trail: List<NormPoint>,
    w: Float,
    h: Float,
    keystone: KeystoneState
) {
    if (trail.size >= 2) {
        for (i in 1 until trail.size) {
            val alpha = (i.toFloat() / trail.size.toFloat()) * 0.7f
            val (sx, sy) = KeystoneProjectionEngine.mapNormToScreen(trail[i - 1], w, h, keystone)
            val (ex, ey) = KeystoneProjectionEngine.mapNormToScreen(trail[i], w, h, keystone)
            drawLine(
                color = Color(0xFFEF4444).copy(alpha = alpha),
                start = Offset(sx, sy),
                end = Offset(ex, ey),
                strokeWidth = (3f + i * 0.45f).dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
    val (cx, cy) = KeystoneProjectionEngine.mapNormToScreen(point, w, h, keystone)
    val center = Offset(cx, cy)
    drawCircle(Color(0x55EF4444), radius = 18.dp.toPx(), center = center)
    drawCircle(Color(0xFFEF4444), radius = 8.dp.toPx(), center = center)
    drawCircle(Color.White, radius = 3.5.dp.toPx(), center = center)
}

private fun DrawScope.drawMagnifierLens(
    bitmap: Bitmap,
    centerNorm: NormPoint,
    w: Float,
    h: Float,
    keystone: KeystoneState
) {
    val (cx, cy) = KeystoneProjectionEngine.mapNormToScreen(centerNorm, w, h, keystone)
    val lensRadius = (minOf(w, h) * 0.16f).coerceIn(72.dp.toPx(), 130.dp.toPx())
    val imgBitmap = bitmap.asImageBitmap()

    val srcHalfW = (bitmap.width / 5f).toInt().coerceAtLeast(32)
    val srcHalfH = (bitmap.height / 5f).toInt().coerceAtLeast(32)
    val srcCx = (centerNorm.x * bitmap.width).toInt().coerceIn(srcHalfW, (bitmap.width - srcHalfW).coerceAtLeast(srcHalfW))
    val srcCy = (centerNorm.y * bitmap.height).toInt().coerceIn(srcHalfH, (bitmap.height - srcHalfH).coerceAtLeast(srcHalfH))

    val clipPath = Path().apply {
        addOval(Rect(cx - lensRadius, cy - lensRadius, cx + lensRadius, cy + lensRadius))
    }
    drawIntoCanvas { canvas ->
        canvas.save()
        canvas.clipPath(clipPath)
        drawImage(
            image = imgBitmap,
            srcOffset = IntOffset((srcCx - srcHalfW).coerceAtLeast(0), (srcCy - srcHalfH).coerceAtLeast(0)),
            srcSize = IntSize((srcHalfW * 2).coerceAtMost(bitmap.width), (srcHalfH * 2).coerceAtMost(bitmap.height)),
            dstOffset = IntOffset((cx - lensRadius).toInt(), (cy - lensRadius).toInt()),
            dstSize = IntSize((lensRadius * 2).toInt(), (lensRadius * 2).toInt())
        )
        canvas.restore()
    }
    drawCircle(TvFocusCyan, radius = lensRadius, center = Offset(cx, cy), style = Stroke(width = 3.dp.toPx()))
}

@Composable
private fun VirtualRulerWidget(
    state: MathInstrumentState,
    parentSize: IntSize,
    onUpdate: ((MathInstrumentState) -> MathInstrumentState) -> Unit
) {
    val rulerW = 300.dp
    val rulerH = 68.dp
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (state.rulerX * parentSize.width - 150.dp.toPx()).toInt(),
                    (state.rulerY * parentSize.height - 34.dp.toPx()).toInt()
                )
            }
            .size(rulerW, rulerH)
            .graphicsLayer { rotationZ = state.rulerAngleDeg }
            .pointerInput(parentSize) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val rad = Math.toRadians(state.rulerAngleDeg.toDouble())
                    val dx = (dragAmount.x * cos(rad) - dragAmount.y * sin(rad)).toFloat()
                    val dy = (dragAmount.x * sin(rad) + dragAmount.y * cos(rad)).toFloat()
                    onUpdate {
                        it.copy(
                            rulerX = (it.rulerX + dx / parentSize.width.coerceAtLeast(1)).coerceIn(0.1f, 0.9f),
                            rulerY = (it.rulerY + dy / parentSize.height.coerceAtLeast(1)).coerceIn(0.1f, 0.9f)
                        )
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRoundRect(
                color = Color(0xCC1E293B),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f)
            )
            drawRoundRect(
                color = TvFocusCyan,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f),
                style = Stroke(width = 2.dp.toPx())
            )
            // cm & mm ruler ticks along top edge (snapping edge)
            val totalCm = 15
            val stepPx = (size.width - 20f) / (totalCm * 5)
            for (i in 0..(totalCm * 5)) {
                val x = 10f + i * stepPx
                val tickH = when {
                    i % 5 == 0 -> 20.dp.toPx()
                    i % 5 == 2 || i % 5 == 3 -> 11.dp.toPx()
                    else -> 8.dp.toPx()
                }
                drawLine(Color(0xFFF8FAFC), Offset(x, 0f), Offset(x, tickH), strokeWidth = if (i % 5 == 0) 2f else 1f)
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "مسطرة 15cm (${state.rulerAngleDeg.toInt()}°) • جذب تلقائي",
                style = MaterialTheme.typography.labelSmall,
                color = TvFocusCyan
            )
            Row {
                IconButton(onClick = { onUpdate { it.copy(rulerAngleDeg = (it.rulerAngleDeg + 15f) % 360f) } }) {
                    Icon(Icons.Default.RotateRight, contentDescription = "تدوير المسطرة", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { onUpdate { it.copy(showRuler = false) } }) {
                    Icon(Icons.Default.Close, contentDescription = "إغلاق المسطرة", tint = StatusRed, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun VirtualProtractorWidget(
    state: MathInstrumentState,
    parentSize: IntSize,
    onUpdate: ((MathInstrumentState) -> MathInstrumentState) -> Unit
) {
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (state.protractorX * parentSize.width - 125.dp.toPx()).toInt(),
                    (state.protractorY * parentSize.height - 95.dp.toPx()).toInt()
                )
            }
            .size(250.dp, 165.dp)
            .pointerInput(parentSize) {
                detectDragGestures { change, drag ->
                    change.consume()
                    onUpdate {
                        it.copy(
                            protractorX = (it.protractorX + drag.x / parentSize.width.coerceAtLeast(1)).coerceIn(0.1f, 0.9f),
                            protractorY = (it.protractorY + drag.y / parentSize.height.coerceAtLeast(1)).coerceIn(0.1f, 0.9f)
                        )
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = minOf(size.width * 0.46f, size.height * 0.72f)
            val cx = size.width / 2f
            val cy = size.height * 0.78f
            val arcRect = Rect(cx - r, cy - r, cx + r, cy + r)
            drawArc(Color(0xBB151A24), startAngle = 180f, sweepAngle = 180f, useCenter = true, topLeft = arcRect.topLeft, size = arcRect.size)
            drawArc(StatusAmber, startAngle = 180f, sweepAngle = 180f, useCenter = true, topLeft = arcRect.topLeft, size = arcRect.size, style = Stroke(2.dp.toPx()))

            // Degree ticks 0..180
            for (deg in 0..180 step 10) {
                val rad = Math.toRadians((180 + deg).toDouble())
                val inner = if (deg % 30 == 0) r * 0.80f else r * 0.88f
                drawLine(
                    color = Color.White,
                    start = Offset(cx + inner * cos(rad).toFloat(), cy + inner * sin(rad).toFloat()),
                    end = Offset(cx + r * cos(rad).toFloat(), cy + r * sin(rad).toFloat()),
                    strokeWidth = if (deg % 30 == 0) 2f else 1f
                )
            }
            // Live angle indicator arm
            val armRad = Math.toRadians((360.0 - state.protractorMeasureDeg.toDouble()))
            drawLine(
                color = TvFocusCyan,
                start = Offset(cx, cy),
                end = Offset(cx + r * cos(armRad).toFloat(), cy + r * sin(armRad).toFloat()),
                strokeWidth = 3.dp.toPx()
            )
            drawCircle(StatusAmber, radius = 5.dp.toPx(), center = Offset(cx, cy))
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(NavySurface.copy(alpha = 0.88f), RoundedCornerShape(10.dp))
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "منقلة: ${state.protractorMeasureDeg.toInt()}°",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = StatusAmber
            )
            Row {
                TextButton(
                    onClick = { onUpdate { it.copy(protractorMeasureDeg = (it.protractorMeasureDeg + 15f) % 181f) } },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Text("+15°", color = TvFocusCyan)
                }
                IconButton(onClick = { onUpdate { it.copy(showProtractor = false) } }) {
                    Icon(Icons.Default.Close, contentDescription = "إغلاق المنقلة", tint = StatusRed, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun VirtualSetSquareWidget(
    state: MathInstrumentState,
    parentSize: IntSize,
    onUpdate: ((MathInstrumentState) -> MathInstrumentState) -> Unit
) {
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (state.setSquareX * parentSize.width - 95.dp.toPx()).toInt(),
                    (state.setSquareY * parentSize.height - 95.dp.toPx()).toInt()
                )
            }
            .size(190.dp)
            .graphicsLayer { rotationZ = state.setSquareAngleDeg }
            .pointerInput(parentSize) {
                detectDragGestures { change, drag ->
                    change.consume()
                    onUpdate {
                        it.copy(
                            setSquareX = (it.setSquareX + drag.x / parentSize.width.coerceAtLeast(1)).coerceIn(0.1f, 0.9f),
                            setSquareY = (it.setSquareY + drag.y / parentSize.height.coerceAtLeast(1)).coerceIn(0.1f, 0.9f)
                        )
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val tri = Path().apply {
                moveTo(12f, 12f)
                lineTo(12f, size.height - 12f)
                lineTo(size.width - 12f, size.height - 12f)
                close()
            }
            drawPath(tri, HeroEmeraldStart.copy(alpha = 0.35f))
            drawPath(tri, HeroEmeraldEnd, style = Stroke(2.5.dp.toPx()))
            // 90° corner marker
            drawRect(HeroEmeraldEnd, topLeft = Offset(12f, size.height - 34f), size = Size(22f, 22f), style = Stroke(2f))
        }
        Row(modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            IconButton(onClick = { onUpdate { it.copy(setSquareAngleDeg = (it.setSquareAngleDeg + 30f) % 360f) } }) {
                Icon(Icons.Default.RotateRight, contentDescription = "تدوير المثلث القائم", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { onUpdate { it.copy(showSetSquare = false) } }) {
                Icon(Icons.Default.Close, contentDescription = "إغلاق المثلث", tint = StatusRed, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun VirtualCompassWidget(
    state: MathInstrumentState,
    parentSize: IntSize,
    inkColor: Color,
    onUpdate: ((MathInstrumentState) -> MathInstrumentState) -> Unit,
    onStampCircle: (Float, Float, Float) -> Unit
) {
    val minSide = minOf(parentSize.width, parentSize.height).coerceAtLeast(200)
    val radiusPx = state.compassRadiusNorm * minSide

    Box(
        modifier = Modifier
            .fillMaxSize()
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = state.compassX * size.width
            val cy = state.compassY * size.height
            val r = state.compassRadiusNorm * minOf(size.width, size.height)
            drawCircle(
                color = inkColor.copy(alpha = 0.75f),
                radius = r,
                center = Offset(cx, cy),
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                )
            )
            // Compass legs & center pin
            drawLine(StatusAmber, Offset(cx, cy), Offset(cx + r, cy), strokeWidth = 2.dp.toPx())
            drawCircle(StatusAmber, radius = 6.dp.toPx(), center = Offset(cx, cy))
            drawCircle(TvFocusCyan, radius = 6.dp.toPx(), center = Offset(cx + r, cy))
        }

        // Draggable compass control capsule near center
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = NavySurface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, StatusAmber),
            modifier = Modifier
                .offset {
                    IntOffset(
                        (state.compassX * parentSize.width - 110.dp.toPx()).toInt().coerceAtLeast(8),
                        (state.compassY * parentSize.height + radiusPx + 8f).toInt().coerceIn(16, (parentSize.height - 96).coerceAtLeast(16))
                    )
                }
                .pointerInput(parentSize) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        onUpdate {
                            it.copy(
                                compassX = (it.compassX + drag.x / parentSize.width.coerceAtLeast(1)).coerceIn(0.15f, 0.85f),
                                compassY = (it.compassY + drag.y / parentSize.height.coerceAtLeast(1)).coerceIn(0.15f, 0.85f)
                            )
                        }
                    }
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "فرجار r=${(state.compassRadiusNorm * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = TextPrimary
                )
                TextButton(
                    onClick = { onUpdate { it.copy(compassRadiusNorm = (it.compassRadiusNorm - 0.03f).coerceAtLeast(0.05f)) } },
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) { Text("-", color = TvFocusCyan) }
                TextButton(
                    onClick = { onUpdate { it.copy(compassRadiusNorm = (it.compassRadiusNorm + 0.03f).coerceAtMost(0.42f)) } },
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) { Text("+", color = TvFocusCyan) }
                IconButton(onClick = { onStampCircle(state.compassX, state.compassY, state.compassRadiusNorm) }) {
                    Icon(Icons.Default.AddCircle, contentDescription = "تثبيت الدائرة على الصفحة", tint = StatusGreen)
                }
                IconButton(onClick = { onUpdate { it.copy(showCompass = false) } }) {
                    Icon(Icons.Default.Close, contentDescription = "إغلاق الفرجار", tint = StatusRed)
                }
            }
        }
    }
}
