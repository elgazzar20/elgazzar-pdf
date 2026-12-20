package com.example.projector.bridge

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ProjectorHardwareCapabilities(
    val probedAtMillis: Long = 0L,
    val boardModel: String = "",
    val socPlatform: String = "",
    val firmwarePackage: String? = null,
    val keystoneActivityComponent: String? = null,
    val displayActivityComponent: String? = null,
    val tvSettingsComponent: String? = null,
    val backlightSysfsPath: String? = null,
    val hasMotorizedFocusKeys: Boolean = false,
    val focusNearKeyCode: Int = 0,
    val focusFarKeyCode: Int = 0,
    val globalBrightnessSettingKey: String? = null,
    val globalContrastSettingKey: String? = null,
    val globalZoomSettingKey: String? = null,
    val rawDetectedPackages: List<String> = emptyList()
) {
    val isProbed: Boolean get() = probedAtMillis > 0L
}

/**
 * Phase 1 & 2: Stores and resolves discovered vendor capabilities (`projector_capabilities.json`)
 * for Allwinner H713 / Magcubic / Hotack / LuminaOS projectors.
 */
class CapabilityRegistry(private val context: Context) {

    private val capFile: File
        get() = File(context.filesDir, "projector_capabilities.json")

    fun load(): ProjectorHardwareCapabilities {
        if (!capFile.exists()) return defaultKnownH713Fallbacks()
        return runCatching {
            val o = JSONObject(capFile.readText(Charsets.UTF_8))
            val pkgs = mutableListOf<String>()
            val arr = o.optJSONArray("rawDetectedPackages")
            if (arr != null) {
                for (i in 0 until arr.length()) pkgs.add(arr.optString(i))
            }
            ProjectorHardwareCapabilities(
                probedAtMillis = o.optLong("probedAtMillis", 0L),
                boardModel = o.optString("boardModel", ""),
                socPlatform = o.optString("socPlatform", ""),
                firmwarePackage = o.optString("firmwarePackage").takeIf { it.isNotBlank() },
                keystoneActivityComponent = o.optString("keystoneActivityComponent").takeIf { it.isNotBlank() },
                displayActivityComponent = o.optString("displayActivityComponent").takeIf { it.isNotBlank() },
                tvSettingsComponent = o.optString("tvSettingsComponent").takeIf { it.isNotBlank() },
                backlightSysfsPath = o.optString("backlightSysfsPath").takeIf { it.isNotBlank() },
                hasMotorizedFocusKeys = o.optBoolean("hasMotorizedFocusKeys", false),
                focusNearKeyCode = o.optInt("focusNearKeyCode", 0),
                focusFarKeyCode = o.optInt("focusFarKeyCode", 0),
                globalBrightnessSettingKey = o.optString("globalBrightnessSettingKey").takeIf { it.isNotBlank() },
                globalContrastSettingKey = o.optString("globalContrastSettingKey").takeIf { it.isNotBlank() },
                globalZoomSettingKey = o.optString("globalZoomSettingKey").takeIf { it.isNotBlank() },
                rawDetectedPackages = pkgs
            )
        }.getOrElse { defaultKnownH713Fallbacks() }
    }

    fun save(caps: ProjectorHardwareCapabilities) {
        val o = JSONObject().apply {
            put("probedAtMillis", caps.probedAtMillis)
            put("boardModel", caps.boardModel)
            put("socPlatform", caps.socPlatform)
            put("firmwarePackage", caps.firmwarePackage ?: "")
            put("keystoneActivityComponent", caps.keystoneActivityComponent ?: "")
            put("displayActivityComponent", caps.displayActivityComponent ?: "")
            put("tvSettingsComponent", caps.tvSettingsComponent ?: "")
            put("backlightSysfsPath", caps.backlightSysfsPath ?: "")
            put("hasMotorizedFocusKeys", caps.hasMotorizedFocusKeys)
            put("focusNearKeyCode", caps.focusNearKeyCode)
            put("focusFarKeyCode", caps.focusFarKeyCode)
            put("globalBrightnessSettingKey", caps.globalBrightnessSettingKey ?: "")
            put("globalContrastSettingKey", caps.globalContrastSettingKey ?: "")
            put("globalZoomSettingKey", caps.globalZoomSettingKey ?: "")
            put("rawDetectedPackages", JSONArray(caps.rawDetectedPackages))
        }
        capFile.writeText(o.toString(2), Charsets.UTF_8)
    }

    /**
     * Parses read-only ADB probe output collected from HY300A (`getprop`, `pm list packages`, `settings list`, `/sys/class`).
     */
    fun parseFromProbeOutput(
        propsOut: String,
        packagesOut: String,
        globalSettingsOut: String,
        sysfsOut: String
    ): ProjectorHardwareCapabilities {
        val model = extractProp(propsOut, "ro.product.model").ifBlank { extractProp(propsOut, "ro.product.device") }
        val platform = extractProp(propsOut, "ro.board.platform").ifBlank { extractProp(propsOut, "ro.hardware") }

        val vendorPkgs = packagesOut.lineSequence()
            .map { it.removePrefix("package:").trim() }
            .filter { line ->
                listOf("hotack", "lumina", "softwinner", "allwinner", "projector", "keystone", "htc", "magcubic", "tv.settings")
                    .any { kw -> line.contains(kw, ignoreCase = true) }
            }
            .toList()

        val keystoneComp = when {
            vendorPkgs.any { it.contains("com.hotack.settings", true) } ->
                "com.hotack.settings/.projector.ProjectorSettingActivity"
            vendorPkgs.any { it.contains("HtcSettings", true) || it.contains("com.htc", true) } ->
                "com.android.settings/.HtcSettingsActivity"
            vendorPkgs.any { it.contains("LuminaOS", true) } ->
                "com.hotack.Transfer/.MainActivity"
            else -> null
        }

        val tvSettings = if (packagesOut.contains("com.android.tv.settings")) {
            "com.android.tv.settings/.MainSettings"
        } else {
            "com.android.settings/.Settings"
        }

        val backlight = sysfsOut.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("/sys/class/backlight/") && it.endsWith("brightness") }

        val brightKey = findSettingKey(globalSettingsOut, listOf("pic_brightness", "pq_brightness", "projector_brightness", "backlight_level"))
        val contrastKey = findSettingKey(globalSettingsOut, listOf("pic_contrast", "pq_contrast", "projector_contrast"))
        val zoomKey = findSettingKey(globalSettingsOut, listOf("projector_zoom", "display_zoom", "screen_scale", "scale_rate"))
        val hasFocusMotor = propsOut.contains("motor_focus", true) || vendorPkgs.any { it.contains("focus", true) }

        val caps = ProjectorHardwareCapabilities(
            probedAtMillis = System.currentTimeMillis(),
            boardModel = model,
            socPlatform = platform,
            firmwarePackage = vendorPkgs.firstOrNull(),
            keystoneActivityComponent = keystoneComp,
            displayActivityComponent = tvSettings,
            tvSettingsComponent = tvSettings,
            backlightSysfsPath = backlight,
            hasMotorizedFocusKeys = hasFocusMotor,
            focusNearKeyCode = if (hasFocusMotor) 301 else 0,
            focusFarKeyCode = if (hasFocusMotor) 302 else 0,
            globalBrightnessSettingKey = brightKey,
            globalContrastSettingKey = contrastKey,
            globalZoomSettingKey = zoomKey,
            rawDetectedPackages = vendorPkgs.take(25)
        )
        save(caps)
        return caps
    }

    private fun extractProp(props: String, key: String): String {
        val regex = Regex("\\[${Regex.escape(key)}]: \\[(.*?)]")
        return regex.find(props)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun findSettingKey(dump: String, candidates: List<String>): String? {
        for (c in candidates) {
            val found = dump.lineSequence().firstOrNull { it.substringBefore('=').trim().equals(c, ignoreCase = true) }
            if (found != null) return found.substringBefore('=').trim()
        }
        return null
    }

    companion object {
        fun defaultKnownH713Fallbacks() = ProjectorHardwareCapabilities(
            probedAtMillis = 0L,
            boardModel = "HY300 / H713 Default",
            socPlatform = "sun50iw12p1",
            keystoneActivityComponent = "com.hotack.settings/.projector.ProjectorSettingActivity",
            displayActivityComponent = "com.android.tv.settings/.MainSettings",
            tvSettingsComponent = "com.android.tv.settings/.MainSettings"
        )
    }
}
