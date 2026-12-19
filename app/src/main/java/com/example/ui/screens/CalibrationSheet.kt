package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.CalibrationPreset
import com.example.data.PictureCalibrationState
import com.example.ui.components.presetToCalibration
import com.example.ui.theme.*
import kotlin.math.roundToInt

/**
 * Full-featured Projector Brightness, Contrast & Picture Calibration Panel.
 * Used inline inside Settings & Display screen AND inside the live Viewer/Home Calibration modal.
 */
@Composable
fun CalibrationPanel(
    calibration: PictureCalibrationState,
    onUpdateCalibration: (PictureCalibrationState) -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = NavySurface,
        border = BorderStroke(1.dp, NavyBorderHighlight.copy(alpha = 0.65f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = TvFocusCyan)
                    Column {
                        Text("إضاءة ومعايرة شاشة البروجكتور", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text("تُطبَّق فوراً على PDF والصور وبث الشاشة", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
                TextButton(
                    onClick = { onUpdateCalibration(presetToCalibration(CalibrationPreset.DEFAULT, calibration)) },
                    modifier = Modifier.testTag("calibration_reset_btn")
                ) {
                    Text("إعادة ضبط", color = StatusAmber)
                }
            }

            // 1-Tap Presets
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("أوضاع جاهزة بضغطة واحدة:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                CalibrationPreset.entries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { preset ->
                            FilterChip(
                                selected = calibration.activePreset == preset,
                                onClick = { onUpdateCalibration(presetToCalibration(preset, calibration)) },
                                label = { Text(preset.arabicLabel, maxLines = 1) },
                                modifier = Modifier.weight(1f).testTag("cal_preset_${preset.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = NavyBorder)

            // Live Picture Sliders
            CalibrationSliderRow(
                label = "السطوع الرقمي للصورة",
                valueText = "${(calibration.brightness * 100).roundToInt()}%",
                value = calibration.brightness,
                range = -0.5f..0.8f,
                onValueChange = { onUpdateCalibration(calibration.copy(brightness = it, activePreset = CalibrationPreset.DEFAULT)) }
            )

            CalibrationSliderRow(
                label = "التباين (وضوح النصوص والرسوم)",
                valueText = String.format("%.2fx", calibration.contrast),
                value = calibration.contrast,
                range = 0.6f..1.8f,
                onValueChange = { onUpdateCalibration(calibration.copy(contrast = it, activePreset = CalibrationPreset.DEFAULT)) }
            )

            CalibrationSliderRow(
                label = "حرارة اللون (بارد ←→ دافئ)",
                valueText = when {
                    calibration.warmth > 0.15f -> "دافئ +${(calibration.warmth * 100).roundToInt()}"
                    calibration.warmth < -0.15f -> "بارد ${(calibration.warmth * 100).roundToInt()}"
                    else -> "متوازن"
                },
                value = calibration.warmth,
                range = -1.0f..1.0f,
                onValueChange = { onUpdateCalibration(calibration.copy(warmth = it, activePreset = CalibrationPreset.DEFAULT)) }
            )

            CalibrationSliderRow(
                label = "تشبع الألوان",
                valueText = "${(calibration.saturation * 100).roundToInt()}%",
                value = calibration.saturation,
                range = 0f..1.6f,
                onValueChange = { onUpdateCalibration(calibration.copy(saturation = it, activePreset = CalibrationPreset.DEFAULT)) }
            )

            CalibrationSliderRow(
                label = "هامش الحواف الآمن (Overscan للبروجكتور)",
                valueText = "${calibration.overscanPercent.roundToInt()}%",
                value = calibration.overscanPercent,
                range = 0f..10f,
                onValueChange = { onUpdateCalibration(calibration.copy(overscanPercent = it)) }
            )

            // Invert Colors Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("عكس الألوان (الوضع الليلي العكسي)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text("ممتاز للقاعات المظلمة وتخفيف إجهاد العين", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Switch(
                    checked = calibration.invertColors,
                    onCheckedChange = { onUpdateCalibration(calibration.copy(invertColors = it)) }
                )
            }

            HorizontalDivider(color = NavyBorder)

            // App Window Brightness Slider
            val winVal = if (calibration.windowBrightness < 0f) 0.85f else calibration.windowBrightness
            CalibrationSliderRow(
                label = "سطوع نافذة التطبيق",
                valueText = if (calibration.windowBrightness < 0f) "تلقائي" else "${(winVal * 100).roundToInt()}%",
                value = winVal,
                range = 0.1f..1.0f,
                onValueChange = { v ->
                    onUpdateCalibration(calibration.copy(windowBrightness = v))
                    if (calibration.applySystemBrightness) {
                        applyGlobalSystemBrightness(ctx, v, onToast)
                    }
                }
            )

            // Optional Global System Brightness Toggle (uses Settings.System.canWrite)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("تطبيق السطوع على النظام بالكامل (اختياري)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text("يضبط سطوع أندرويد العام عند منح إذن تعديل إعدادات النظام", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Switch(
                    checked = calibration.applySystemBrightness,
                    onCheckedChange = { enable ->
                        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(ctx)) {
                            try {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                    Uri.parse("package:${ctx.packageName}")
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                ctx.startActivity(intent)
                                onToast("امنح إذن (تعديل إعدادات النظام) ثم فعّل الخيار مرة أخرى")
                            } catch (_: Exception) {
                                onToast("تعذر فتح صفحة إذن إعدادات النظام على هذا الجهاز")
                            }
                        } else {
                            onUpdateCalibration(calibration.copy(applySystemBrightness = enable))
                            if (enable) applyGlobalSystemBrightness(ctx, winVal, onToast)
                        }
                    }
                )
            }

            // Direct System Shortcuts (Display, Cast, Wi-Fi)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { launchSettingsIntent(ctx, Settings.ACTION_DISPLAY_SETTINGS, onToast) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.DisplaySettings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("الشاشة", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { launchSettingsIntent(ctx, Settings.ACTION_CAST_SETTINGS, onToast) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Cast, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("البث", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { launchSettingsIntent(ctx, Settings.ACTION_WIFI_SETTINGS, onToast) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("الواي فاي", maxLines = 1)
                }
            }

            // Honest hardware note about HY300A firmware LED lamp & keystone
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.horizontalGradient(listOf(NavyBackground, NavySurfaceElevated)))
                    .padding(12.dp)
            ) {
                Text(
                    text = "ملاحظة تقنية: تعديل شدة مصباح LED الفيزيائي وتصحيح الزوايا (Keystone) في بروجكتور HY300A يتحكم بها نظام الجهاز (Firmware)؛ بينما تمنحك أدوات المعايرة أعلاه تحسيناً فورياً وملموساً لسطوع وتباين وحواف العرض داخل التطبيق.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
fun CalibrationModalDialog(
    calibration: PictureCalibrationState,
    onUpdateCalibration: (PictureCalibrationState) -> Unit,
    onToast: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = NavyBackground,
            border = BorderStroke(1.dp, TvFocusCyan.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .heightIn(max = 640.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("معايرة إضاءة وعرض البروجكتور", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_calibration_dialog_btn")) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextPrimary)
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    CalibrationPanel(
                        calibration = calibration,
                        onUpdateCalibration = onUpdateCalibration,
                        onToast = onToast
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun CalibrationSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                color = TvFocusCyan
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = TvFocusCyan,
                activeTrackColor = BrandBlue,
                inactiveTrackColor = NavyBorder
            )
        )
    }
}

private fun applyGlobalSystemBrightness(context: Context, normalized: Float, onToast: (String) -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) return
    try {
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        val level = (normalized.coerceIn(0.08f, 1.0f) * 255f).roundToInt()
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, level)
    } catch (_: Exception) {
        onToast("تعذر تحديث سطوع النظام تلقائياً")
    }
}

private fun launchSettingsIntent(context: Context, action: String, onToast: (String) -> Unit) {
    try {
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            onToast("تعذر فتح إعدادات النظام")
        }
    }
}
