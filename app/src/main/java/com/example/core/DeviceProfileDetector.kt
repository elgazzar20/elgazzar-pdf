package com.example.core

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import com.example.data.DeviceProfile

object DeviceProfileDetector {

    private val projectorKeywords = listOf(
        "hy300", "a300", "hy320", "hy350", "h713", "allwinner", "magcubic",
        "hotack", "lumina", "projector", "tvbox", "apollo", "dolphin",
        "sun50iw", "salange", "transpeed"
    )

    fun detect(context: Context): DeviceProfile {
        val pm = context.packageManager
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

        val isTvUiMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        val hasTouchscreen = pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        val hasTelephony = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        val smallestWidthDp = context.resources.configuration.smallestScreenWidthDp

        val hardwareFingerprint = listOf(
            Build.MODEL,
            Build.DEVICE,
            Build.MANUFACTURER,
            Build.HARDWARE,
            Build.PRODUCT,
            Build.BOARD
        ).joinToString(" ").lowercase()

        val matchedKeyword = projectorKeywords.firstOrNull { hardwareFingerprint.contains(it) }

        val reasons = mutableListOf<String>()
        if (isTvUiMode) reasons.add("TV UI Mode")
        if (hasLeanback) reasons.add("Leanback")
        if (!hasTouchscreen) reasons.add("No Touchscreen")
        if (matchedKeyword != null) reasons.add("Hardware:$matchedKeyword")
        if (!hasTelephony && smallestWidthDp >= 600) reasons.add("Large Non-Phone")

        val isProjectorOrTv = isTvUiMode ||
            hasLeanback ||
            !hasTouchscreen ||
            matchedKeyword != null ||
            (!hasTelephony && smallestWidthDp >= 600)

        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)
        val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(512L)
        val availRamMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(128L)
        val isLowRam = (activityManager?.isLowRamDevice == true) || totalRamMb <= 1600L

        val maxRenderWidthPx = when {
            isLowRam && isProjectorOrTv -> 1280
            isLowRam -> 1200
            isProjectorOrTv -> 1600
            else -> 2048
        }

        val modelLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val reasonSummary = if (reasons.isEmpty()) "Touchscreen Phone" else reasons.joinToString(" • ")

        return DeviceProfile(
            isProjectorOrTv = isProjectorOrTv,
            isLowRam = isLowRam,
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            maxRenderWidthPx = maxRenderWidthPx,
            detectionReason = reasonSummary,
            modelLabel = modelLabel
        )
    }
}
