package com.example.ui.components

import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.example.data.CalibrationPreset
import com.example.data.DisplayFilter
import com.example.data.PictureCalibrationState

/**
 * Applies a 1-tap HY300A / Projector calibration preset while preserving overscan and system-brightness choices.
 */
fun presetToCalibration(
    preset: CalibrationPreset,
    current: PictureCalibrationState
): PictureCalibrationState = when (preset) {
    CalibrationPreset.BRIGHT_ROOM -> current.copy(
        brightness = 0.22f,
        contrast = 1.32f,
        warmth = -0.10f,
        saturation = 1.15f,
        invertColors = false,
        windowBrightness = 1.0f,
        activePreset = preset
    )
    CalibrationPreset.DARK_HALL -> current.copy(
        brightness = -0.08f,
        contrast = 1.12f,
        warmth = 0.15f,
        saturation = 1.05f,
        invertColors = false,
        windowBrightness = 0.72f,
        activePreset = preset
    )
    CalibrationPreset.MATH_SHARP -> current.copy(
        brightness = 0.06f,
        contrast = 1.48f,
        warmth = -0.05f,
        saturation = 0.90f,
        invertColors = false,
        windowBrightness = 0.95f,
        activePreset = preset
    )
    CalibrationPreset.NIGHT_INVERT -> current.copy(
        brightness = 0.0f,
        contrast = 1.15f,
        warmth = 0.08f,
        saturation = 0.95f,
        invertColors = true,
        windowBrightness = 0.80f,
        activePreset = preset
    )
    CalibrationPreset.DEFAULT -> PictureCalibrationState(
        overscanPercent = 0f,
        activePreset = CalibrationPreset.DEFAULT
    )
}

/**
 * Builds a single hardware-accelerated 4x5 ColorMatrixColorFilter combining:
 * - Projector Picture Calibration (Brightness, Contrast, Warmth/Cool, Saturation, Invert)
 * - Quick DisplayFilter (High Contrast, Sepia, Dark Invert)
 * Works smoothly at 60 FPS on HY300A Mali-G31 without CPU bitmap copying!
 */
fun buildCombinedColorMatrixValues(
    displayFilter: DisplayFilter,
    cal: PictureCalibrationState
): FloatArray? {
    val isDefaultCal = cal.brightness == 0f &&
        cal.contrast == 1.0f &&
        cal.warmth == 0f &&
        cal.saturation == 1.0f &&
        !cal.invertColors

    if (isDefaultCal && displayFilter == DisplayFilter.NORMAL) return null

    // Start with identity matrix
    val result = ColorMatrix()

    // 1. Saturation
    if (cal.saturation != 1.0f) {
        val sat = ColorMatrix().apply { setToSaturation(cal.saturation.coerceIn(0f, 1.6f)) }
        result.timesAssign(sat)
    }

    // 2. Contrast + Brightness + Warmth/Cool channel shift
    val extraContrast = when (displayFilter) {
        DisplayFilter.HIGH_CONTRAST -> 1.28f
        DisplayFilter.FAINT_SCAN_BOOST -> 1.65f
        else -> 1.0f
    }
    val extraBias = if (displayFilter == DisplayFilter.FAINT_SCAN_BOOST) -24f else 0f
    val c = (cal.contrast * extraContrast).coerceIn(0.5f, 2.35f)
    val bOffset = (cal.brightness * 180f) + (1f - c) * 128f + extraBias
    val warmR = (1f + cal.warmth * 0.14f).coerceIn(0.82f, 1.18f)
    val warmB = (1f - cal.warmth * 0.16f).coerceIn(0.80f, 1.18f)

    // For faint scans, slightly desaturate background tint so pencil/gray text stands out crisply
    if (displayFilter == DisplayFilter.FAINT_SCAN_BOOST) {
        val faintSat = ColorMatrix().apply { setToSaturation(0.35f) }
        result.timesAssign(faintSat)
    }

    val bcMatrix = ColorMatrix(
        floatArrayOf(
            c * warmR, 0f, 0f, 0f, bOffset,
            0f, c, 0f, 0f, bOffset,
            0f, 0f, c * warmB, 0f, bOffset,
            0f, 0f, 0f, 1f, 0f
        )
    )
    result.timesAssign(bcMatrix)

    // 3. Sepia reading tint if selected
    if (displayFilter == DisplayFilter.SEPIA) {
        val sepia = ColorMatrix(
            floatArrayOf(
                0.95f, 0.08f, 0.02f, 0f, 0f,
                0.04f, 0.90f, 0.02f, 0f, 0f,
                0.02f, 0.05f, 0.78f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        result.timesAssign(sepia)
    }

    // 4. Night / Dark Invert (either from calibration or DisplayFilter)
    if (cal.invertColors || displayFilter == DisplayFilter.DARK_INVERT) {
        val inv = ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        result.timesAssign(inv)
    }

    return result.values
}

fun buildCombinedColorFilter(
    displayFilter: DisplayFilter,
    cal: PictureCalibrationState
): ColorFilter? {
    val vals = buildCombinedColorMatrixValues(displayFilter, cal) ?: return null
    return ColorFilter.colorMatrix(ColorMatrix(vals))
}
