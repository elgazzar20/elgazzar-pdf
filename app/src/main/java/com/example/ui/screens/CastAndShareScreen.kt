package com.example.ui.screens

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.cast.H264ReceiverServer
import com.example.core.QrCodeGenerator
import com.example.data.*
import com.example.projector.KeystoneProjectionEngine
import com.example.ui.AppUiState
import com.example.ui.components.AppNavigationShell
import com.example.ui.components.QrCodeCanvas
import com.example.ui.components.buildCombinedColorMatrixValues
import com.example.ui.theme.*
import com.example.ui.viewer.ImmersiveFullscreenEffect

/**
 * Elgazzar PDF v5.0 — Ultra-Simple 1-Tap "بث ومشاركة" Screen.
 * - ZERO Bluetooth mentions, ZERO 50-method overload, ZERO manual IP typing by default!
 * - Phone: 2-option segmented pill (عرض PDF والشرح vs مشاركة الشاشة) + ONE big primary button
 *   ("اتصال وبث تلقائي") with smooth radar discovery + ONE secondary button ("إرسال ملف").
 * - Projector: ONE large crisp QR Code + calm text ("جاهز لاستقبال البث أو الملفات من هاتفك").
 * - ONE collapsed small link at the bottom: "خيارات أخرى" (reveals manual PIN, IP, Web URL, Wi-Fi Direct, Remote Pad).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastAndShareScreen(
    state: AppUiState,
    onNavigate: (AppScreen) -> Unit,
    onBack: () -> Unit,
    onAutoDiscoverProjector: () -> Unit,
    onConnectDiscoveredPeer: (DiscoveredPeer) -> Unit,
    onStartLivePdfSync: (ip: String, pin: String) -> Unit,
    onStopLivePdfSync: () -> Unit,
    onStartScreenCast: (targetIp: String, pin: String) -> Unit,
    onStopScreenCast: () -> Unit,
    onSendFileToProjector: (targetIp: String, pin: String) -> Unit,
    onSendRemoteAction: (targetIp: String, pin: String, action: String, x: Float?, y: Float?) -> Unit,
    onOpenWifiDirectSettings: () -> Unit,
    onStartWifiDirectP2p: () -> Unit = {},
    onScanProjectorQr: () -> Unit = {},
    onInstallReceivedApk: () -> Unit = {},
    onOpenCastReceiverFullscreen: () -> Unit
) {
    BackHandler { onBack() }

    val isProjector = state.deviceProfile.isProjectorOrTv
    val net = state.network
    val bestPeer = net.discoveredPeers.firstOrNull()

    // 0 = عرض PDF والشرح (Live PDF + annotations), 1 = مشاركة الشاشة (MediaProjection)
    var castModeIndex by remember { mutableIntStateOf(0) }
    var showAdvancedOptions by remember { mutableStateOf(false) }

    var manualIp by remember(bestPeer?.ip, state.preferences.lastRemoteTargetIp) {
        mutableStateOf(bestPeer?.ip ?: net.hotspotGatewayIp ?: state.preferences.lastRemoteTargetIp)
    }
    var manualPin by remember(bestPeer?.pinHint, net.pairingPin) {
        mutableStateOf(bestPeer?.pinHint?.takeIf { it.isNotBlank() } ?: net.pairingPin)
    }

    val portalUrl = remember(net.localIp, net.serverPort, net.pairingPin) {
        "http://${net.localIp ?: "192.168.43.1"}:${net.serverPort}/?pin=${net.pairingPin}"
    }
    val qrMatrix = remember(portalUrl) { QrCodeGenerator.encode(portalUrl) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = isProjector || maxWidth >= 680.dp

        AppNavigationShell(
            currentScreen = AppScreen.CAST_SHARE,
            isProjectorOrWide = isWide,
            usbConnectedCount = state.usb.volumes.size,
            discoveredPeersCount = net.discoveredPeers.size,
            onSelectScreen = onNavigate,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("بث ومشاركة", style = MaterialTheme.typography.titleLarge)
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = BrandBlue.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, TvFocusCyan.copy(alpha = 0.6f))
                            ) {
                                Text(
                                    text = state.activeTransportChannel.arabicBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TvFocusCyan,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    },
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                state.pendingReceivedApkPath?.let { apkPath ->
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = NavySurfaceElevated,
                            border = BorderStroke(1.5.dp, StatusGreen),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("تم استلام تطبيق APK جاهز للتثبيت", style = MaterialTheme.typography.titleSmall, color = StatusGreen)
                                    Text(apkPath.substringAfterLast('\\').substringAfterLast('/'), style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                                }
                                Button(
                                    onClick = onInstallReceivedApk,
                                    colors = ButtonDefaults.buttonColors(containerColor = StatusGreen)
                                ) {
                                    Text("تثبيت الآن", color = Color.White)
                                }
                            }
                        }
                    }
                }

                if (isProjector) {
                    // PROJECTOR DEFAULT VIEW: Calm single QR card ready to receive cast or files!
                    item {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = NavySurface,
                            border = BorderStroke(1.dp, NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(24.dp)
                            ) {
                                QrCodeCanvas(
                                    matrix = qrMatrix,
                                    modifier = Modifier.size(210.dp)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(StatusGreen)
                                        )
                                        Text(
                                            text = "جاهز لاستقبال البث أو الملفات من هاتفك",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = TextPrimary
                                        )
                                    }
                                    Text(
                                        text = "افتح Elgazzar PDF على هاتفك واضغط (مسح QR) أو (اتصال وبث تلقائي).",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = NavyBackground,
                                            border = BorderStroke(1.dp, TvFocusCyan.copy(alpha = 0.5f))
                                        ) {
                                            Text(
                                                text = "IP: ${net.localIp ?: "غير متصل بالشبكة"}  •  PIN: ${net.pairingPin}",
                                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                                                color = TvFocusCyan,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                            )
                                        }
                                    }
                                    if (state.castReceiver.isReceiving) {
                                        Button(
                                            onClick = onOpenCastReceiverFullscreen,
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = StatusGreen),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Default.Fullscreen, contentDescription = null, tint = NavyBackground)
                                            Spacer(Modifier.width(8.dp))
                                            Text("عرض البث المباشر بملء الشاشة", color = NavyBackground)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // PHONE DEFAULT VIEW: Ultra-simple 2-option pill + 1 big Connect button + 1 Send File button
                    item {
                        // Segmented 2-option pill
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = NavySurface,
                            border = BorderStroke(1.dp, NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                listOf(
                                    0 to "عرض PDF والشرح",
                                    1 to "مشاركة الشاشة"
                                ).forEach { (idx, label) ->
                                    val selected = castModeIndex == idx
                                    Surface(
                                        onClick = { castModeIndex = idx },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) BrandBlue else Color.Transparent,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("cast_mode_$idx")
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (selected) Color.White else TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Active session banner OR 1-tap automatic radar discovery card
                    item {
                        val isBroadcasting = state.liveSync.isTeacherBroadcasting || state.isScreenCastingActive
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = NavySurface,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isBroadcasting) StatusGreen.copy(alpha = 0.7f)
                                else if (bestPeer != null) BrandBlue.copy(alpha = 0.7f)
                                else NavyBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                // Smooth Radar Pulse Circle (disabled in Lite Mode for weak HY300A)
                                RadarPulseIcon(
                                    isScanning = state.isAutoDiscoveringProjector,
                                    isConnected = isBroadcasting || bestPeer != null,
                                    liteMode = state.preferences.liteMode
                                )

                                when {
                                    isBroadcasting -> {
                                        Text(
                                            text = if (state.liveSync.isTeacherBroadcasting) {
                                                "مزامنة PDF والشرح تعمل الآن"
                                            } else {
                                                "بث شاشة الهاتف يعمل الآن"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            color = StatusGreen,
                                            textAlign = TextAlign.Center
                                        )
                                        Button(
                                            onClick = {
                                                if (state.liveSync.isTeacherBroadcasting) onStopLivePdfSync()
                                                if (state.isScreenCastingActive) onStopScreenCast()
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 52.dp)
                                                .testTag("stop_cast_btn")
                                        ) {
                                            Icon(Icons.Default.Stop, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text("إيقاف البث")
                                        }
                                    }

                                    bestPeer != null -> {
                                        Text(
                                            text = "تم العثور على البروجكتور",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary
                                        )
                                        Text(
                                            text = bestPeer.deviceName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StatusGreen
                                        )
                                        Button(
                                            onClick = {
                                                onConnectDiscoveredPeer(bestPeer)
                                                val pin = bestPeer.pinHint.ifBlank { manualPin }
                                                if (castModeIndex == 0) {
                                                    onStartLivePdfSync(bestPeer.ip, pin)
                                                } else {
                                                    onStartScreenCast(bestPeer.ip, pin)
                                                }
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 54.dp)
                                                .testTag("start_found_projector_btn")
                                        ) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text("تم العثور على البروجكتور — بدء")
                                        }
                                    }

                                    else -> {
                                        Text(
                                            text = if (state.isAutoDiscoveringProjector) {
                                                "جاري البحث عن البروجكتور تلقائيًا..."
                                            } else {
                                                "اتصال فوري بضغطة واحدة"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary,
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            text = "تأكد أن البروجكتور متصل بنفس الشبكة أو بنقطة اتصال هاتفك.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                            textAlign = TextAlign.Center
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Button(
                                                onClick = onAutoDiscoverProjector,
                                                enabled = !state.isAutoDiscoveringProjector,
                                                shape = RoundedCornerShape(14.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                                modifier = Modifier
                                                    .weight(1.15f)
                                                    .heightIn(min = 54.dp)
                                                    .testTag("auto_connect_cast_btn")
                                            ) {
                                                if (state.isAutoDiscoveringProjector) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(18.dp),
                                                        strokeWidth = 2.dp,
                                                        color = Color.White
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text("جاري البحث...", maxLines = 1)
                                                } else {
                                                    Icon(Icons.Default.CastConnected, contentDescription = null)
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("بحث تلقائي", maxLines = 1)
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = onScanProjectorQr,
                                                shape = RoundedCornerShape(14.dp),
                                                border = BorderStroke(1.5.dp, TvFocusCyan),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 54.dp)
                                                    .testTag("scan_projector_qr_btn")
                                            ) {
                                                Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = TvFocusCyan)
                                                Spacer(Modifier.width(6.dp))
                                                Text("مسح QR", color = TextPrimary, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ONE clean secondary button: إرسال ملف
                    item {
                        OutlinedButton(
                            onClick = { onSendFileToProjector(bestPeer?.ip ?: manualIp, bestPeer?.pinHint?.ifBlank { manualPin } ?: manualPin) },
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, NavyBorderHighlight),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = NavySurface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp)
                                .testTag("send_file_primary_btn")
                        ) {
                            Icon(Icons.Default.Send, contentDescription = null, tint = StatusGreen)
                            Spacer(Modifier.width(8.dp))
                            Text("إرسال ملف إلى البروجكتور", color = TextPrimary, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }

                // Upload progress indicator if active
                if (state.uploadProgress != null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = NavySurface,
                            border = BorderStroke(1.dp, NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("جاري إرسال الملف (${((state.uploadProgress) * 100).toInt()}%)", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                LinearProgressIndicator(
                                    progress = { state.uploadProgress },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                    color = StatusGreen,
                                    trackColor = NavyBorder
                                )
                            }
                        }
                    }
                }

                // ONE collapsed subtle link at bottom: "خيارات أخرى"
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        TextButton(
                            onClick = { showAdvancedOptions = !showAdvancedOptions },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cast_other_options_toggle")
                        ) {
                            Text(
                                text = if (showAdvancedOptions) "إخفاء الخيارات الأخرى" else "خيارات أخرى",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = if (showAdvancedOptions) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        AnimatedVisibility(visible = showAdvancedOptions) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = NavySurface,
                                border = BorderStroke(1.dp, NavyBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text("الاتصال اليدوي / رابط المتصفح", style = MaterialTheme.typography.titleSmall, color = TextPrimary)

                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = "$portalUrl  •  PIN: ${net.pairingPin}",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                            color = TvFocusCyan
                                        )
                                    }

                                    if (!isProjector) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = manualIp,
                                                onValueChange = { manualIp = it },
                                                label = { Text("IP البروجكتور") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1.5f)
                                            )
                                            OutlinedTextField(
                                                value = manualPin,
                                                onValueChange = { if (it.length <= 4) manualPin = it },
                                                label = { Text("PIN") },
                                                singleLine = true,
                                                modifier = Modifier.weight(0.8f)
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            Button(
                                                onClick = {
                                                    if (castModeIndex == 0) onStartLivePdfSync(manualIp.trim(), manualPin.trim())
                                                    else onStartScreenCast(manualIp.trim(), manualPin.trim())
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                            ) { Text("بدء بالـ IP") }

                                            OutlinedButton(
                                                onClick = onStartWifiDirectP2p,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                            ) { Text("Wi-Fi Direct مباشر") }
                                        }

                                        HorizontalDivider(color = NavyBorder)
                                        Text("ريموت ومؤشر ليزر سريع", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            OutlinedButton(
                                                onClick = { onSendRemoteAction(manualIp.trim(), manualPin.trim(), "prev", null, null) },
                                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                            ) { Text("السابق") }
                                            OutlinedButton(
                                                onClick = { onSendRemoteAction(manualIp.trim(), manualPin.trim(), "next", null, null) },
                                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                            ) { Text("التالي") }
                                        }

                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(110.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(NavyBackground)
                                                .border(1.dp, NavyBorderHighlight, RoundedCornerShape(14.dp))
                                                .pointerInput(manualIp, manualPin) {
                                                    detectDragGestures(
                                                        onDragEnd = { onSendRemoteAction(manualIp.trim(), manualPin.trim(), "laser_off", null, null) },
                                                        onDragCancel = { onSendRemoteAction(manualIp.trim(), manualPin.trim(), "laser_off", null, null) }
                                                    ) { change, _ ->
                                                        change.consume()
                                                        val nx = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                        val ny = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                        onSendRemoteAction(manualIp.trim(), manualPin.trim(), "laser", nx, ny)
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("حرّك إصبعك هنا لتحريك الليزر", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = onOpenWifiDirectSettings,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        ) {
                                            Text("فتح إعدادات Wi-Fi Direct / البث بالنظام")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadarPulseIcon(
    isScanning: Boolean,
    isConnected: Boolean,
    liteMode: Boolean = false
) {
    val ringColor = if (isConnected) StatusGreen else BrandBlue
    val pulse = if (liteMode || !isScanning) {
        0.92f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "radar")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(1100, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pulseRadius"
        )
        animated
    }

    Box(
        modifier = Modifier.size(84.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isScanning || isConnected) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = (size.minDimension / 2f) * if (isScanning) pulse else 0.92f
                val alpha = if (isScanning) (1f - pulse) * 0.65f + 0.1f else 0.18f
                drawCircle(color = ringColor.copy(alpha = alpha), radius = r)
            }
        }
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(ringColor.copy(alpha = 0.18f))
                .border(1.5.dp, ringColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isConnected) Icons.Default.CastConnected else Icons.Default.WifiTethering,
                contentDescription = null,
                tint = ringColor,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}
