package com.example.projector

import android.content.Context
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.example.data.KeystoneCorner
import com.example.data.KeystoneState
import com.example.data.NormPoint
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * True 4-Corner Perspective Homography Engine for Elgazzar PDF.
 * Computes Matrix.setPolyToPoly(src4 -> dst4) with inverse touch-coordinate mapping
 * so PDF pages, images, screen mirroring, and interactive math annotations all warp
 * cleanly onto skewed projector walls (e.g. HY300A angled off-axis or ceiling-mounted).
 */
object KeystoneProjectionEngine {

    const val MIN_QUAD_SPAN = 0.15f
    private const val MIN_QUAD_AREA = 0.02f

    /**
     * Enforces valid 0..1 corner bounds, minimum 15% horizontal/vertical span,
     * and non-crossed clockwise TL -> TR -> BR -> BL ordering.
     */
    fun sanitizeKeystoneState(state: KeystoneState): KeystoneState {
        var tlx = state.topLeft.x.coerceIn(0f, 1f - MIN_QUAD_SPAN)
        var tly = state.topLeft.y.coerceIn(0f, 1f - MIN_QUAD_SPAN)
        var trx = state.topRight.x.coerceIn(MIN_QUAD_SPAN, 1f)
        var tryY = state.topRight.y.coerceIn(0f, 1f - MIN_QUAD_SPAN)
        var blx = state.bottomLeft.x.coerceIn(0f, 1f - MIN_QUAD_SPAN)
        var bly = state.bottomLeft.y.coerceIn(MIN_QUAD_SPAN, 1f)
        var brx = state.bottomRight.x.coerceIn(MIN_QUAD_SPAN, 1f)
        var bry = state.bottomRight.y.coerceIn(MIN_QUAD_SPAN, 1f)

        if (trx - tlx < MIN_QUAD_SPAN) {
            val mid = ((tlx + trx) * 0.5f).coerceIn(MIN_QUAD_SPAN * 0.5f, 1f - MIN_QUAD_SPAN * 0.5f)
            tlx = (mid - MIN_QUAD_SPAN * 0.5f).coerceIn(0f, 1f - MIN_QUAD_SPAN)
            trx = (tlx + MIN_QUAD_SPAN).coerceIn(MIN_QUAD_SPAN, 1f)
        }
        if (brx - blx < MIN_QUAD_SPAN) {
            val mid = ((blx + brx) * 0.5f).coerceIn(MIN_QUAD_SPAN * 0.5f, 1f - MIN_QUAD_SPAN * 0.5f)
            blx = (mid - MIN_QUAD_SPAN * 0.5f).coerceIn(0f, 1f - MIN_QUAD_SPAN)
            brx = (blx + MIN_QUAD_SPAN).coerceIn(MIN_QUAD_SPAN, 1f)
        }
        if (bly - tly < MIN_QUAD_SPAN) {
            val mid = ((tly + bly) * 0.5f).coerceIn(MIN_QUAD_SPAN * 0.5f, 1f - MIN_QUAD_SPAN * 0.5f)
            tly = (mid - MIN_QUAD_SPAN * 0.5f).coerceIn(0f, 1f - MIN_QUAD_SPAN)
            bly = (tly + MIN_QUAD_SPAN).coerceIn(MIN_QUAD_SPAN, 1f)
        }
        if (bry - tryY < MIN_QUAD_SPAN) {
            val mid = ((tryY + bry) * 0.5f).coerceIn(MIN_QUAD_SPAN * 0.5f, 1f - MIN_QUAD_SPAN * 0.5f)
            tryY = (mid - MIN_QUAD_SPAN * 0.5f).coerceIn(0f, 1f - MIN_QUAD_SPAN)
            bry = (tryY + MIN_QUAD_SPAN).coerceIn(MIN_QUAD_SPAN, 1f)
        }

        val normalizedRot = when (((state.rotationDeg % 360) + 360) % 360) {
            90 -> 90
            180 -> 180
            270 -> 270
            else -> 0
        }

        return state.copy(
            topLeft = KeystoneCorner(tlx, tly),
            topRight = KeystoneCorner(trx, tryY),
            bottomLeft = KeystoneCorner(blx, bly),
            bottomRight = KeystoneCorner(brx, bry),
            verticalKeystone = state.verticalKeystone.coerceIn(-0.35f, 0.35f),
            horizontalKeystone = state.horizontalKeystone.coerceIn(-0.35f, 0.35f),
            frameZoom = state.frameZoom.coerceIn(0.60f, 1.0f),
            overscanPercent = state.overscanPercent.coerceIn(0f, 12f),
            rotationDeg = normalizedRot
        )
    }

    /**
     * Checks that a normalized 8-float quad [tlX, tlY, trX, trY, brX, brY, blX, blY]
     * is strictly convex in screen clockwise order (+Y down) and has non-degenerate area.
     */
    fun isValidConvexQuad(pts: FloatArray): Boolean {
        if (pts.size < 8) return false
        for (v in pts) {
            if (!v.isFinite() || v < 0f || v > 1f) return false
        }
        val xs = floatArrayOf(pts[0], pts[2], pts[4], pts[6])
        val ys = floatArrayOf(pts[1], pts[3], pts[5], pts[7])

        // Check minimum horizontal/vertical spans
        if ((xs[1] - xs[0]) < MIN_QUAD_SPAN * 0.7f || (xs[2] - xs[3]) < MIN_QUAD_SPAN * 0.7f) return false
        if ((ys[3] - ys[0]) < MIN_QUAD_SPAN * 0.7f || (ys[2] - ys[1]) < MIN_QUAD_SPAN * 0.7f) return false

        // All 4 consecutive edge cross-products must be strictly positive (clockwise in +Y down coords)
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            val k = (i + 2) % 4
            val abx = xs[j] - xs[i]
            val aby = ys[j] - ys[i]
            val bcx = xs[k] - xs[j]
            val bcy = ys[k] - ys[j]
            val cross = abx * bcy - aby * bcx
            if (cross <= 0.002f) return false
        }

        // Shoelace signed area check
        var area2 = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            area2 += xs[i] * ys[j] - xs[j] * ys[i]
        }
        return (area2 * 0.5f) >= MIN_QUAD_AREA
    }

    /**
     * Resolves the final normalized [0..1] 4 destination corners after applying:
     * 1) Manual 4-corner positions (sanitized)
     * 2) Vertical & Horizontal trapezoid keystone sliders
     * 3) Frame Zoom (60%..100%) and Overscan edge inset (0%..12%)
     * Returns floatArrayOf(tlX, tlY, trX, trY, brX, brY, blX, blY) guaranteed valid & convex.
     */
    fun computeDestinationCornersNorm(state: KeystoneState): FloatArray {
        val safe = sanitizeKeystoneState(state)
        val vk = safe.verticalKeystone
        val hk = safe.horizontalKeystone

        var tlx = safe.topLeft.x
        var tly = safe.topLeft.y
        var trx = safe.topRight.x
        var tryY = safe.topRight.y
        var blx = safe.bottomLeft.x
        var bly = safe.bottomLeft.y
        var brx = safe.bottomRight.x
        var bry = safe.bottomRight.y

        // Apply vertical trapezoid (vk > 0 narrows top, vk < 0 narrows bottom)
        if (vk > 0f) {
            val maxShift = ((trx - tlx - MIN_QUAD_SPAN) * 0.5f).coerceAtLeast(0f)
            val shift = (vk * 0.55f).coerceAtMost(maxShift)
            tlx += shift
            trx -= shift
        } else if (vk < 0f) {
            val maxShift = ((brx - blx - MIN_QUAD_SPAN) * 0.5f).coerceAtLeast(0f)
            val shift = ((-vk) * 0.55f).coerceAtMost(maxShift)
            blx += shift
            brx -= shift
        }

        // Apply horizontal trapezoid (hk > 0 narrows left side vertically, hk < 0 narrows right side)
        if (hk > 0f) {
            val maxShift = ((bly - tly - MIN_QUAD_SPAN) * 0.5f).coerceAtLeast(0f)
            val shift = (hk * 0.55f).coerceAtMost(maxShift)
            tly += shift
            bly -= shift
        } else if (hk < 0f) {
            val maxShift = ((bry - tryY - MIN_QUAD_SPAN) * 0.5f).coerceAtLeast(0f)
            val shift = ((-hk) * 0.55f).coerceAtMost(maxShift)
            tryY += shift
            bry -= shift
        }

        // Apply Frame Zoom + Overscan margin uniformly around center (0.5, 0.5)
        val overscanScale = (1f - (safe.overscanPercent / 100f) * 2f).coerceIn(0.76f, 1f)
        val totalScale = (safe.frameZoom * overscanScale).coerceIn(0.48f, 1.0f)

        fun scaleAroundCenter(v: Float): Float = (0.5f + (v - 0.5f) * totalScale).coerceIn(0f, 1f)

        val candidate = floatArrayOf(
            scaleAroundCenter(tlx), scaleAroundCenter(tly),
            scaleAroundCenter(trx), scaleAroundCenter(tryY),
            scaleAroundCenter(brx), scaleAroundCenter(bry),
            scaleAroundCenter(blx), scaleAroundCenter(bly)
        )

        return if (isValidConvexQuad(candidate)) {
            candidate
        } else {
            val inset = ((1f - totalScale) * 0.5f).coerceIn(0f, 0.25f)
            floatArrayOf(
                inset, inset,
                1f - inset, inset,
                1f - inset, 1f - inset,
                inset, 1f - inset
            )
        }
    }

    /**
     * Builds the perspective Matrix transforming a [width x height] source frame
     * through optional Rotation (0/90/180/270), Flip H/V (ceiling mount), and 4-corner homography.
     */
    fun buildWarpMatrix(width: Float, height: Float, state: KeystoneState): Matrix {
        val matrix = Matrix()
        if (width <= 1f || height <= 1f || state.isIdentity) return matrix

        // 1. Pre-transform: rotation & ceiling-mount flip in source space
        val pre = Matrix()
        val cx = width / 2f
        val cy = height / 2f
        val rot = ((state.rotationDeg % 360) + 360) % 360
        if (rot != 0) {
            pre.postRotate(rot.toFloat(), cx, cy)
            if (rot == 90 || rot == 270) {
                val fitScale = minOf(width / height, height / width)
                pre.postScale(fitScale, fitScale, cx, cy)
            }
        }
        if (state.flipHorizontal || state.flipVertical) {
            pre.postScale(
                if (state.flipHorizontal) -1f else 1f,
                if (state.flipVertical) -1f else 1f,
                cx,
                cy
            )
        }

        // 2. 4-Corner Perspective Homography (TL, TR, BR, BL) guarded against degenerate quads
        val dstNorm = computeDestinationCornersNorm(state)
        matrix.set(pre)
        if (!isValidConvexQuad(dstNorm)) return matrix

        val src = floatArrayOf(
            0f, 0f,
            width, 0f,
            width, height,
            0f, height
        )
        val dst = floatArrayOf(
            dstNorm[0] * width, dstNorm[1] * height,
            dstNorm[2] * width, dstNorm[3] * height,
            dstNorm[4] * width, dstNorm[5] * height,
            dstNorm[6] * width, dstNorm[7] * height
        )
        val poly = Matrix()
        val ok = poly.setPolyToPoly(src, 0, dst, 0, 4)
        if (ok) {
            // Verify invertibility so warp never collapses to zero-area singularity
            val invCheck = Matrix()
            if (poly.invert(invCheck)) {
                matrix.postConcat(poly)
            }
        }
        return matrix
    }

    /**
     * Inverse maps a local canvas touch position (screenX, screenY) back into
     * exact normalized [0..1] document coordinates so pen/highlighter/shapes/ruler/laser
     * stay pixel-accurate under both 4-corner keystone warp and zoom/pan.
     */
    fun mapScreenToNorm(
        screenX: Float,
        screenY: Float,
        width: Float,
        height: Float,
        state: KeystoneState
    ): NormPoint {
        if (width <= 1f || height <= 1f) return NormPoint(0.5f, 0.5f)
        if (state.isIdentity) {
            return NormPoint(
                (screenX / width).coerceIn(0f, 1f),
                (screenY / height).coerceIn(0f, 1f)
            )
        }
        val warp = buildWarpMatrix(width, height, state)
        val inv = Matrix()
        if (!warp.invert(inv)) {
            return NormPoint(
                (screenX / width).coerceIn(0f, 1f),
                (screenY / height).coerceIn(0f, 1f)
            )
        }
        val pts = floatArrayOf(screenX, screenY)
        inv.mapPoints(pts)
        val nx = if (pts[0].isFinite()) (pts[0] / width).coerceIn(0f, 1f) else 0.5f
        val ny = if (pts[1].isFinite()) (pts[1] / height).coerceIn(0f, 1f) else 0.5f
        return NormPoint(nx, ny)
    }

    /**
     * Forward maps a normalized [0..1] document point through the active keystone warp
     * into canvas pixels (used by laser pointer, spotlight, and magnifier overlays).
     */
    fun mapNormToScreen(
        pt: NormPoint,
        width: Float,
        height: Float,
        state: KeystoneState
    ): Pair<Float, Float> {
        val rawX = pt.x * width
        val rawY = pt.y * height
        if (state.isIdentity || width <= 1f || height <= 1f) return rawX to rawY
        val warp = buildWarpMatrix(width, height, state)
        val pts = floatArrayOf(rawX, rawY)
        warp.mapPoints(pts)
        val sx = if (pts[0].isFinite()) pts[0] else rawX
        val sy = if (pts[1].isFinite()) pts[1] else rawY
        return sx to sy
    }

    fun toJson(state: KeystoneState): String {
        val safe = sanitizeKeystoneState(state)
        return JSONObject().apply {
            put("tlx", safe.topLeft.x.toDouble())
            put("tly", safe.topLeft.y.toDouble())
            put("trx", safe.topRight.x.toDouble())
            put("try", safe.topRight.y.toDouble())
            put("blx", safe.bottomLeft.x.toDouble())
            put("bly", safe.bottomLeft.y.toDouble())
            put("brx", safe.bottomRight.x.toDouble())
            put("bry", safe.bottomRight.y.toDouble())
            put("vk", safe.verticalKeystone.toDouble())
            put("hk", safe.horizontalKeystone.toDouble())
            put("zoom", safe.frameZoom.toDouble())
            put("overscan", safe.overscanPercent.toDouble())
            put("rot", safe.rotationDeg)
            put("flipH", safe.flipHorizontal)
            put("flipV", safe.flipVertical)
        }.toString()
    }

    fun validateKeystoneJson(jsonStr: String): Boolean {
        val candidate = applyJsonToState(jsonStr, KeystoneState()) ?: return false
        return isValidConvexQuad(computeDestinationCornersNorm(candidate))
    }

    fun applyJsonToState(jsonStr: String, current: KeystoneState): KeystoneState? {
        return try {
            val o = JSONObject(jsonStr)
            val hasAnyKnownKey = listOf("tlx", "tly", "trx", "try", "blx", "bly", "brx", "bry", "vk", "hk", "zoom", "overscan", "rot", "flipH", "flipV")
                .any { o.has(it) }
            if (!hasAnyKnownKey) return null

            fun safeFloat(key: String, fallback: Float): Float {
                val d = o.optDouble(key, fallback.toDouble())
                return if (d.isFinite()) d.toFloat() else fallback
            }

            val raw = current.copy(
                topLeft = KeystoneCorner(
                    safeFloat("tlx", current.topLeft.x).coerceIn(0f, 1f - MIN_QUAD_SPAN),
                    safeFloat("tly", current.topLeft.y).coerceIn(0f, 1f - MIN_QUAD_SPAN)
                ),
                topRight = KeystoneCorner(
                    safeFloat("trx", current.topRight.x).coerceIn(MIN_QUAD_SPAN, 1f),
                    safeFloat("try", current.topRight.y).coerceIn(0f, 1f - MIN_QUAD_SPAN)
                ),
                bottomLeft = KeystoneCorner(
                    safeFloat("blx", current.bottomLeft.x).coerceIn(0f, 1f - MIN_QUAD_SPAN),
                    safeFloat("bly", current.bottomLeft.y).coerceIn(MIN_QUAD_SPAN, 1f)
                ),
                bottomRight = KeystoneCorner(
                    safeFloat("brx", current.bottomRight.x).coerceIn(MIN_QUAD_SPAN, 1f),
                    safeFloat("bry", current.bottomRight.y).coerceIn(MIN_QUAD_SPAN, 1f)
                ),
                verticalKeystone = safeFloat("vk", current.verticalKeystone).coerceIn(-0.35f, 0.35f),
                horizontalKeystone = safeFloat("hk", current.horizontalKeystone).coerceIn(-0.35f, 0.35f),
                frameZoom = safeFloat("zoom", current.frameZoom).coerceIn(0.60f, 1.0f),
                overscanPercent = safeFloat("overscan", current.overscanPercent).coerceIn(0f, 12f),
                rotationDeg = o.optInt("rot", current.rotationDeg),
                flipHorizontal = o.optBoolean("flipH", current.flipHorizontal),
                flipVertical = o.optBoolean("flipV", current.flipVertical)
            )
            sanitizeKeystoneState(raw)
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Live Gravity / Accelerometer Auto-Keystone Helper.
 * Reads device pitch & roll via SensorManager to compute vertical/horizontal trapezoid compensation.
 * Gracefully reports availability on budget projectors (some HY300A units lack an internal accelerometer).
 */
class GravityKeystoneMonitor(private val context: Context) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val sensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var listener: SensorEventListener? = null

    fun hasTiltSensor(): Boolean = sensor != null

    fun start(onTiltKeystone: (verticalKeystone: Float, horizontalKeystone: Float, pitchDeg: Float, rollDeg: Float) -> Unit): Boolean {
        val sm = sensorManager ?: return false
        val s = sensor ?: return false
        stop()

        var smoothPitch = 0f
        var smoothRoll = 0f
        var initialized = false

        val l = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val gx = event.values[0]
                val gy = event.values[1]
                val gz = event.values[2]
                val norm = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(0.1f)
                val pitchDeg = Math.toDegrees(atan2(gy.toDouble(), sqrt((gx * gx + gz * gz).toDouble()))).toFloat()
                val rollDeg = Math.toDegrees(atan2(gx.toDouble(), norm.toDouble())).toFloat()

                if (!initialized) {
                    smoothPitch = pitchDeg
                    smoothRoll = rollDeg
                    initialized = true
                } else {
                    smoothPitch = smoothPitch * 0.85f + pitchDeg * 0.15f
                    smoothRoll = smoothRoll * 0.85f + rollDeg * 0.15f
                }

                // Map +-35° pitch/roll into smooth trapezoid keystone (-0.30..+0.30)
                val vk = (smoothPitch / 110f).coerceIn(-0.30f, 0.30f)
                val hk = (smoothRoll / 110f).coerceIn(-0.30f, 0.30f)
                onTiltKeystone(vk, hk, smoothPitch, smoothRoll)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        listener = l
        return sm.registerListener(l, s, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        listener?.let { sensorManager?.unregisterListener(it) }
        listener = null
    }
}
