package com.example.projector.bridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Phase 2.4 - 2.7: High-Level HY300A Hardware & System Projector Commands via [AdbBridge].
 * Executes verified vendor commands discovered in [CapabilityRegistry] with graceful fallbacks
 * to hidden OEM activities (`am start -n ...`) and IR/remote key injection (`input keyevent`).
 */
class ProjectorCommands(private val bridge: AdbBridge) {

    suspend fun setSystemAndHardwareBrightness(percent: Int): Result<String> = withContext(Dispatchers.IO) {
        val clamped = percent.coerceIn(5, 100)
        val sysVal = ((clamped / 100.0) * 255.0).toInt().coerceIn(10, 255)
        val caps = bridge.capabilityRegistry.load()

        val cmds = mutableListOf(
            "settings put system screen_brightness_mode 0",
            "settings put system screen_brightness $sysVal"
        )
        caps.globalBrightnessSettingKey?.let { key ->
            cmds.add("settings put global $key $clamped")
        }
        caps.backlightSysfsPath?.let { path ->
            cmds.add("echo $sysVal > $path 2>/dev/null")
        }
        bridge.exec(cmds.joinToString(" ; ")).map {
            if (caps.globalBrightnessSettingKey != null || caps.backlightSysfsPath != null) {
                "تم ضبط إضاءة البروجكتور إلى $clamped%"
            } else {
                "تم ضبط سطوع النظام إلى $clamped% (إضاءة مصباح LED محكومة بهاردوير الجهاز)"
            }
        }
    }

    suspend fun setHardwareContrast(percent: Int): Result<String> = withContext(Dispatchers.IO) {
        val clamped = percent.coerceIn(20, 100)
        val caps = bridge.capabilityRegistry.load()
        val key = caps.globalContrastSettingKey
            ?: return@withContext Result.failure(UnsupportedOperationException("تباين المصنع غير مكشوف كإعداد مباشر — تم تطبيق معايرة التباين الفورية"))
        bridge.exec("settings put global $key $clamped").map { "تم ضبط تباين البروجكتور إلى $clamped%" }
    }

    suspend fun setHardwareDigitalZoom(percent: Int): Result<String> = withContext(Dispatchers.IO) {
        val clamped = percent.coerceIn(50, 100)
        val caps = bridge.capabilityRegistry.load()
        val key = caps.globalZoomSettingKey
            ?: return@withContext Result.failure(UnsupportedOperationException("الزوم الرقمي للمصنع غير مكشوف — استخدم زوم الإطار داخل التطبيق"))
        bridge.exec("settings put global $key $clamped").map { "تم ضبط زوم البروجكتور إلى $clamped%" }
    }

    /**
     * Opens the manufacturer's hidden Keystone / Projection settings panel directly (Task 2.5).
     */
    suspend fun openVendorKeystoneSettings(): Result<String> = withContext(Dispatchers.IO) {
        val caps = bridge.capabilityRegistry.load()
        val candidates = listOfNotNull(
            caps.keystoneActivityComponent,
            "com.hotack.settings/.projector.ProjectorSettingActivity",
            "com.android.settings/.HtcSettingsActivity",
            "com.android.tv.settings/.MainSettings"
        ).distinct()

        for (comp in candidates) {
            val res = bridge.exec("am start -n $comp")
            val out = res.getOrNull().orEmpty()
            if (res.isSuccess && !out.contains("Error", ignoreCase = true) && !out.contains("Exception", ignoreCase = true)) {
                return@withContext Result.success("تم فتح شاشة تصحيح الزوايا الأصلية ($comp)")
            }
        }
        Result.failure(IllegalStateException("لم يتم العثور على شاشة زوايا المصنع المخفية"))
    }

    /**
     * Steps motorized focus lens if supported by the HY300 sub-model (Task 2.4).
     */
    suspend fun stepMotorizedFocus(nearer: Boolean, steps: Int = 1): Result<String> = withContext(Dispatchers.IO) {
        val caps = bridge.capabilityRegistry.load()
        if (!caps.hasMotorizedFocusKeys) {
            return@withContext Result.failure(
                UnsupportedOperationException("موديل HY300 القياسي يعتمد على عجلة فوكس يدوية بجانب العدسة (لا يوجد موتور إلكتروني)")
            )
        }
        val code = if (nearer) caps.focusNearKeyCode else caps.focusFarKeyCode
        val count = steps.coerceIn(1, 10)
        val cmd = (1..count).joinToString(" ; ") { "input keyevent $code" }
        bridge.exec(cmd).map { "تم تحريك موتور العدسة ($count خطوة)" }
    }

    suspend fun sendKeyEvent(keyCode: Int): Result<String> =
        bridge.exec("input keyevent $keyCode")

    /**
     * Task 2.7: Enables persistent local TCP port 5555 until reboot so reconnecting takes 1 tap.
     */
    suspend fun enableLocalTcp5555(): Result<String> =
        bridge.exec("setprop service.adb.tcp.port 5555")
}
