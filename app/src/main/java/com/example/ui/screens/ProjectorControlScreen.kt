package com.example.ui.screens

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.CrashLogger
import com.example.data.*
import com.example.ui.AppUiState
import com.example.ui.components.AppNavigationShell
import com.example.ui.components.formatFileSize
import com.example.ui.components.tvFocusHighlight
import com.example.ui.projector.ProjectorHardwareAndWallFitCards
import com.example.ui.theme.*
import kotlin.math.roundToInt

/**
 * Elgazzar PDF v5.0 — Dedicated 4th Tab: "البروجكتور" (Projector Command Center)
 * 1. Real 4-Corner Keystone Perspective Correction (Manual Overlay + Sliders + Zoom + Overscan + Rotation + Ceiling Flip + 3 Room Presets + Gravity Auto-Keystone + Phone Camera Auto-Keystone)
 * 2. Full Brightness, Contrast & Picture Calibration
 * 3. All-Permissions Center (Storage, System Settings, Notifications, Camera, USB Auto-Access, Screen Capture)
 * 4. HY300A / Android TV Settings Bridge, Cache Cleaner & Device Diagnostics
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectorControlScreen(
    state: AppUiState,
    onNavigate: (AppScreen) -> Unit,
    onBack: () -> Unit,
    onOpenFullKeystoneOverlay: () -> Unit,
    onUpdateKeystone: (KeystoneState) -> Unit,
    onResetKeystone: () -> Unit,
    onLoadRoomPreset: (Int) -> Unit,
    onSaveRoomPreset: (Int) -> Unit,
    onToggleGravityKeystone: (Boolean) -> Unit,
    onOpenCameraAutoKeystone: () -> Unit,
    onPushKeystoneToProjector: () -> Unit,
    onUpdateCalibration: (PictureCalibrationState) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onRequestWriteSettingsPermission: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenUsbScreen: () -> Unit,
    onUpdatePrefs: (AppPreferences) -> Unit,
    onClearCache: () -> Unit,
    onClearUsbTempCache: () -> Unit = {},
    onPairAdb: (String, Int, String) -> Unit = { _, _, _ -> },
    onConnectAdb: (String, Int) -> Unit = { _, _ -> },
    onRunHardwareProbe: () -> Unit = {},
    onOpenVendorKeystone: () -> Unit = {},
    onStepFocus: (Boolean) -> Unit = {},
    onSetHardwareBrightness: (Int) -> Unit = {},
    onToast: (String) -> Unit
) {
    BackHandler { onBack() }
    val ctx = LocalContext.current
    val ks = state.keystone

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = state.deviceProfile.isProjectorOrTv || maxWidth >= 680.dp

        AppNavigationShell(
            currentScreen = AppScreen.PROJECTOR,
            isProjectorOrWide = isWide,
            usbConnectedCount = state.usb.volumes.size,
            discoveredPeersCount = state.network.discoveredPeers.size,
            onSelectScreen = onNavigate,
            topBar = {
                TopAppBar(
                    title = { Text("تحكم البروجكتور", style = MaterialTheme.typography.titleLarge) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = NavyBackground,
                        titleContentColor = TextPrimary
                    )
                )
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // =========================================================================
                // 0. PHASE 2 & 3.6: ADB SHELL HARDWARE BRIDGE + WHITEBOARD SIZE FITTER
                // =========================================================================
                item(key = "hardware_bridge_and_wallfit") {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ProjectorHardwareAndWallFitCards(
                            bridgeState = state.adbBridgeState,
                            capabilities = state.projectorCapabilities,
                            currentKeystone = ks,
                            onPairAdb = onPairAdb,
                            onConnectAdb = onConnectAdb,
                            onRunHardwareProbe = onRunHardwareProbe,
                            onOpenVendorKeystone = onOpenVendorKeystone,
                            onStepFocus = onStepFocus,
                            onSetHardwareBrightness = onSetHardwareBrightness,
                            onUpdateKeystone = onUpdateKeystone,
                            onToast = onToast
                        )
                    }
                }

                // =========================================================================
                // 1. REAL 4-CORNER KEYSTONE PERSPECTIVE CORRECTION (MANUAL + AUTO!)
                // =========================================================================
                item(key = "keystone_card") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = NavySurface,
                        border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.CropFree, contentDescription = null, tint = BrandBlue)
                                    Column {
                                        Text("تصحيح الزوايا (4-Corner Keystone)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                        Text("يُطبَّق لحظيًا على PDF والصور وبث الشاشة", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                    }
                                }
                                TextButton(
                                    onClick = onResetKeystone,
                                    modifier = Modifier.testTag("keystone_reset_btn")
                                ) {
                                    Text("إعادة ضبط", color = StatusAmber)
                                }
                            }

                            // Primary Full-Screen 4-Corner Wall Calibration Overlay CTA
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onOpenFullKeystoneOverlay,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .heightIn(min = 50.dp)
                                        .testTag("open_4corner_overlay_btn")
                                ) {
                                    Icon(Icons.Default.AspectRatio, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("ضبط الزوايا الأربع على الحائط", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onOpenCameraAutoKeystone,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .weight(0.95f)
                                        .heightIn(min = 50.dp)
                                        .testTag("open_camera_keystone_btn")
                                ) {
                                    Icon(Icons.Default.CameraAlt, contentDescription = null, tint = StatusGreen, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("تلقائي بالكاميرا", color = TextPrimary, maxLines = 1)
                                }
                            }

                            // Auto-Keystone via Gravity / Tilt Sensor
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("التصحيح التلقائي بحساس الميل (Auto-Keystone)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    Text(
                                        text = if (state.hasTiltSensor) {
                                            "يقرأ ميل الجهاز تلقائيًا ويعدّل الانحراف الرأسي والأفقي"
                                        } else {
                                            "هذا الجهاز لا يحتوي على حساس ميل داخلي — استخدم الضبط اليدوي أو كاميرا الهاتف"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                                Switch(
                                    checked = ks.autoGravityEnabled,
                                    enabled = state.hasTiltSensor,
                                    onCheckedChange = onToggleGravityKeystone,
                                    modifier = Modifier.testTag("gravity_keystone_switch")
                                )
                            }

                            HorizontalDivider(color = NavyBorder)

                            // Sliders: Vertical, Horizontal, Frame Zoom (60%-100%), Overscan (0%-12%)
                            KeystoneSlider(
                                label = "تصحيح رأسي (Vertical)",
                                valueText = "${(ks.verticalKeystone * 100).roundToInt()}%",
                                value = ks.verticalKeystone,
                                range = -0.35f..0.35f,
                                onChange = { onUpdateKeystone(ks.copy(verticalKeystone = it)) }
                            )
                            KeystoneSlider(
                                label = "تصحيح أفقي (Horizontal)",
                                valueText = "${(ks.horizontalKeystone * 100).roundToInt()}%",
                                value = ks.horizontalKeystone,
                                range = -0.35f..0.35f,
                                onChange = { onUpdateKeystone(ks.copy(horizontalKeystone = it)) }
                            )
                            KeystoneSlider(
                                label = "حجم الإطار الرقمي (Zoom)",
                                valueText = "${(ks.frameZoom * 100).roundToInt()}%",
                                value = ks.frameZoom,
                                range = 0.60f..1.00f,
                                onChange = { onUpdateKeystone(ks.copy(frameZoom = it)) }
                            )
                            KeystoneSlider(
                                label = "هامش الحواف (Overscan)",
                                valueText = "${ks.overscanPercent.roundToInt()}%",
                                value = ks.overscanPercent,
                                range = 0f..12f,
                                onChange = { onUpdateKeystone(ks.copy(overscanPercent = it)) }
                            )

                            // Rotation (0° / 90° / 180° / 270°) + Ceiling Mount Flip H / Flip V
                            Text("الدوران والتثبيت السقفي (Ceiling Mount):", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(0, 90, 180, 270).forEach { deg ->
                                    val selected = (ks.rotationDeg % 360) == deg
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onUpdateKeystone(ks.copy(rotationDeg = deg)) },
                                        label = { Text("${deg}°") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = ks.flipHorizontal,
                                    onClick = { onUpdateKeystone(ks.copy(flipHorizontal = !ks.flipHorizontal)) },
                                    leadingIcon = { Icon(Icons.Default.Flip, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("قلب أفقي") },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = ks.flipVertical,
                                    onClick = { onUpdateKeystone(ks.copy(flipVertical = !ks.flipVertical)) },
                                    leadingIcon = { Icon(Icons.Default.FlipCameraAndroid, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("قلب رأسي (سقف)") },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            HorizontalDivider(color = NavyBorder)

                            // 5 Saved Room Presets ("الفصل ١", "الفصل ٢", "السبورة", "المعمل", "البيت")
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("قوالب الغرف المحفوظة:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                TextButton(onClick = { onSaveRoomPreset(ks.activePresetIndex) }) {
                                    Text("حفظ الضبط في (${ks.roomPresets.getOrNull(ks.activePresetIndex)?.name ?: "الفصل ١"})", color = TvFocusCyan)
                                }
                            }
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(ks.roomPresets, key = { it.index }) { preset ->
                                    val selected = ks.activePresetIndex == preset.index
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onLoadRoomPreset(preset.index) },
                                        label = { Text(preset.name, maxLines = 1) },
                                        modifier = Modifier.testTag("room_preset_${preset.index}")
                                    )
                                }
                            }

                            if (!state.deviceProfile.isProjectorOrTv && state.network.discoveredPeers.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = onPushKeystoneToProjector,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, TvFocusCyan),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.Send, contentDescription = null, tint = TvFocusCyan, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("إرسال ضبط الزوايا الحالي للبروجكتور لاسلكيًا", color = TextPrimary)
                                }
                            }
                        }
                    }
                }

                // =========================================================================
                // 2. FULL BRIGHTNESS, CONTRAST & PICTURE CALIBRATION
                // =========================================================================
                item(key = "calibration_panel") {
                    CalibrationPanel(
                        calibration = state.calibration,
                        onUpdateCalibration = onUpdateCalibration,
                        onToast = onToast
                    )
                }

                // =========================================================================
                // 3. ALL-PERMISSIONS CENTER ("مركز الصلاحيات الشامل")
                // =========================================================================
                item(key = "permissions_center") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = NavySurface,
                        border = BorderStroke(1.dp, NavyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = StatusGreen)
                                Column {
                                    Text("مركز الصلاحيات الشامل", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    Text("إدارة أذونات الملفات والسطوع والكاميرا والإشعارات بضغطة واحدة", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                }
                            }

                            PermissionStatusRow(
                                title = "الوصول لجميع ملفات الجهاز (PDF)",
                                granted = state.hasAllFilesPermission,
                                tag = "perm_storage_btn",
                                onGrant = onRequestStoragePermission
                            )
                            HorizontalDivider(color = NavyBorder)
                            PermissionStatusRow(
                                title = "تعديل سطوع وإعدادات النظام",
                                granted = state.hasWriteSettingsPermission,
                                tag = "perm_write_settings_btn",
                                onGrant = onRequestWriteSettingsPermission
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                HorizontalDivider(color = NavyBorder)
                                PermissionStatusRow(
                                    title = "الإشعارات (لشريط بث الشاشة)",
                                    granted = state.hasNotificationPermission,
                                    tag = "perm_notif_btn",
                                    onGrant = onRequestNotificationsPermission
                                )
                            }
                            HorizontalDivider(color = NavyBorder)
                            PermissionStatusRow(
                                title = "الكاميرا (للتصحيح التلقائي للزوايا)",
                                granted = state.hasCameraPermission,
                                tag = "perm_camera_btn",
                                onGrant = onRequestCameraPermission
                            )
                            HorizontalDivider(color = NavyBorder)
                            PermissionStatusRow(
                                title = "فلاشة USB التلقائية",
                                granted = state.usb.volumes.any { !it.needsPermission },
                                grantedLabel = if (state.usb.volumes.isEmpty()) "جاهز تلقائيًا" else "مفعّل",
                                actionLabel = "فتح",
                                tag = "perm_usb_btn",
                                onGrant = onOpenUsbScreen
                            )
                            Text(
                                text = "• بث الشاشة (MediaProjection): يطلب أندرويد تأكيده أمنيًا عند بدء كل جلسة بث.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }

                // =========================================================================
                // 4. HIDDEN HY300A / ANDROID TV SETTINGS BRIDGE & DIAGNOSTICS
                // =========================================================================
                item(key = "hy300a_system_bridge") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = NavySurface,
                        border = BorderStroke(1.dp, NavyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("إعدادات نظام البروجكتور و HY300A", style = MaterialTheme.typography.titleMedium, color = TextPrimary)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { launchAndroidTvMainSettings(ctx, onToast) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Text("إعدادات البروجكتور (TV)", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { launchSystemAction(ctx, Settings.ACTION_DISPLAY_SETTINGS, onToast) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Text("إعدادات الشاشة", maxLines = 1)
                                }
                            }

                            // Lightweight System Health Row (HY300A 1GB RAM / 8GB Storage Guard)
                            HorizontalDivider(color = NavyBorder)
                            Text("صحة النظام والذاكرة (System Health)", style = MaterialTheme.typography.titleSmall, color = TvFocusCyan)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val freeGb = String.format("%.1f GB", state.freeStorageMb / 1024.0)
                                HealthMetricPill(
                                    label = "الرام المتاح",
                                    value = "${state.deviceProfile.availableRamMb} MB",
                                    accent = if (state.deviceProfile.availableRamMb < 220) StatusAmber else StatusGreen,
                                    modifier = Modifier.weight(1f)
                                )
                                HealthMetricPill(
                                    label = "المساحة الحرة",
                                    value = freeGb,
                                    accent = if (state.freeStorageMb < 600) StatusAmber else BrandBlue,
                                    modifier = Modifier.weight(1f)
                                )
                                HealthMetricPill(
                                    label = "الكاش المؤقت",
                                    value = formatFileSize(state.cacheSizeBytes),
                                    accent = TvFocusCyan,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onClearCache,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("health_clear_cache_btn")
                                ) {
                                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("تنظيف الكاش", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onClearUsbTempCache,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("health_clear_usb_temp_btn")
                                ) {
                                    Icon(Icons.Default.UsbOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("تنظيف مؤقت USB (${formatFileSize(state.usbTempCacheBytes)})", maxLines = 1)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("فرض اتجاه الواجهة من اليسار (LTR)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Switch(
                                    checked = state.preferences.forceLtr,
                                    onCheckedChange = { onUpdatePrefs(state.preferences.copy(forceLtr = it)) }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("وضع الأداء الخفيف (Lite Mode)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("إيقاف الحركات والتأثيرات لتسريع HY300A (1 GB RAM)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                }
                                Switch(
                                    checked = state.preferences.liteMode,
                                    onCheckedChange = { onUpdatePrefs(state.preferences.copy(liteMode = it)) },
                                    modifier = Modifier.testTag("lite_mode_switch")
                                )
                            }

                            // Optional Phase 3.5 Gemini API Key (collapsed by default so TV remote never hits keyboard!)
                            var showGeminiKeyField by remember { mutableStateOf(false) }
                            var geminiKeyDraft by remember(state.preferences.geminiApiKey) { mutableStateOf(state.preferences.geminiApiKey) }
                            OutlinedButton(
                                onClick = { showGeminiKeyField = !showGeminiKeyField },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).tvFocusHighlight(RoundedCornerShape(12.dp))
                            ) {
                                Text(
                                    text = if (showGeminiKeyField) "إخفاء مفتاح Gemini API" else if (state.preferences.geminiApiKey.isNotBlank()) "تعديل مفتاح Gemini API (مفعّل)" else "إضافة مفتاح Gemini API (اختياري)"
                                )
                            }
                            if (showGeminiKeyField) {
                                OutlinedTextField(
                                    value = geminiKeyDraft,
                                    onValueChange = { geminiKeyDraft = it },
                                    label = { Text("مفتاح Gemini API") },
                                    singleLine = true,
                                    trailingIcon = {
                                        if (geminiKeyDraft != state.preferences.geminiApiKey) {
                                            TextButton(onClick = {
                                                onUpdatePrefs(state.preferences.copy(geminiApiKey = geminiKeyDraft.trim()))
                                                showGeminiKeyField = false
                                                onToast("تم حفظ مفتاح Gemini API")
                                            }) { Text("حفظ") }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            // Phase 10 Local Crash Logger 1-tap Share
                            var hasCrash by remember { mutableStateOf(CrashLogger.hasCrashLog(ctx)) }
                            if (hasCrash) {
                                HorizontalDivider(color = NavyBorder)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("تم حفظ سجل عطل سابق", style = MaterialTheme.typography.bodySmall, color = StatusAmber, modifier = Modifier.weight(1f))
                                    OutlinedButton(onClick = {
                                        CrashLogger.buildShareIntent(ctx)?.let {
                                            runCatching { ctx.startActivity(Intent.createChooser(it, "إرسال سجل الأعطال")) }
                                        }
                                    }) { Text("إرسال") }
                                    TextButton(onClick = {
                                        CrashLogger.clear(ctx)
                                        hasCrash = false
                                        onToast("تم مسح سجل الأعطال")
                                    }) { Text("مسح", color = TextSecondary) }
                                }
                            }

                            HorizontalDivider(color = NavyBorder)
                            Text(
                                text = "Elgazzar PDF v5.0 • ${state.deviceProfile.modelLabel} • RAM ${state.deviceProfile.availableRamMb}/${state.deviceProfile.totalRamMb} MB",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = TextSecondary
                            )
                            Text(
                                text = "ملاحظة: شدة مصباح LED الفيزيائي ومحرك الفوكس الميكانيكي يتحكم بهما نظام HY300A (Firmware)، بينما تعمل جميع أدوات تصحيح الزوايا 4-Corner Keystone والسطوع والتباين والحواف أعلاه لحظيًا داخل Elgazzar PDF.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}
