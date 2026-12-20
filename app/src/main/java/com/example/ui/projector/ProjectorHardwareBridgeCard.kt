package com.example.ui.projector

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.KeystoneState
import com.example.projector.WallFitCalculator
import com.example.projector.bridge.AdbBridgeState
import com.example.projector.bridge.ProjectorHardwareCapabilities
import com.example.ui.components.tvFocusHighlight
import com.example.ui.theme.*

/**
 * TV-Remote-First Projector Hardware Bridge & Whiteboard Size Fitter:
 * - ZERO text input fields shown by default (no keyboard popups or D-pad traps on HY300A!).
 * - Whiteboard dimensions use instant `−10 / +10 سم` remote stepper buttons.
 * - Advanced ADB pairing fields stay collapsed behind a single button until explicitly opened.
 */
@Composable
fun ProjectorHardwareAndWallFitCards(
    bridgeState: AdbBridgeState,
    capabilities: ProjectorHardwareCapabilities,
    currentKeystone: KeystoneState,
    onPairAdb: (host: String, pairPort: Int, code: String) -> Unit,
    onConnectAdb: (host: String, connectPort: Int) -> Unit,
    onRunHardwareProbe: () -> Unit,
    onOpenVendorKeystone: () -> Unit,
    onStepFocus: (nearer: Boolean) -> Unit,
    onSetHardwareBrightness: (Int) -> Unit,
    onUpdateKeystone: (KeystoneState) -> Unit,
    onToast: (String) -> Unit
) {
    var host by remember(bridgeState.host) { mutableStateOf(bridgeState.host) }
    var pairPortText by remember { mutableStateOf("") }
    var pairCodeText by remember { mutableStateOf("") }
    var connectPortText by remember(bridgeState.port) { mutableStateOf(bridgeState.port.toString()) }
    var showAdbAdvanced by remember { mutableStateOf(false) }
    var showPairFields by remember { mutableStateOf(false) }
    var hwBrightness by remember { mutableIntStateOf(80) }

    // Zero-typing remote stepper state for Whiteboard / Wall Dimensions (cm)
    var boardWidthCm by remember { mutableIntStateOf(180) }
    var boardHeightCm by remember { mutableIntStateOf(110) }
    var distanceCm by remember { mutableIntStateOf(210) }
    var wallFitAdvice by remember { mutableStateOf<String?>(null) }

    // CARD 1: Zero-Typing Physical Whiteboard / Wall Size Fitting
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = NavySurface,
        border = BorderStroke(1.dp, NavyBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Straighten, contentDescription = null, tint = StatusAmber)
                Column {
                    Text("ضبط العرض على مقاس السبورة / الحائط", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("عدّل المقاس بأزرار (− / +) بالريموت بدون أي كتابة", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }

            RemoteStepperRow(
                label = "عرض السبورة",
                valueLabel = "$boardWidthCm سم",
                onMinus = { boardWidthCm = (boardWidthCm - 10).coerceAtLeast(60) },
                onPlus = { boardWidthCm = (boardWidthCm + 10).coerceAtMost(400) }
            )
            RemoteStepperRow(
                label = "ارتفاع السبورة",
                valueLabel = "$boardHeightCm سم",
                onMinus = { boardHeightCm = (boardHeightCm - 10).coerceAtLeast(40) },
                onPlus = { boardHeightCm = (boardHeightCm + 10).coerceAtMost(260) }
            )
            RemoteStepperRow(
                label = "مسافة البروجكتور",
                valueLabel = "$distanceCm سم",
                onMinus = { distanceCm = (distanceCm - 10).coerceAtLeast(80) },
                onPlus = { distanceCm = (distanceCm + 10).coerceAtMost(500) }
            )

            Button(
                onClick = {
                    WallFitCalculator.fitToBoard(
                        currentKeystone,
                        boardWidthCm.toFloat(),
                        boardHeightCm.toFloat(),
                        distanceCm.toFloat()
                    ).onSuccess { res ->
                        onUpdateKeystone(res.updatedKeystone)
                        wallFitAdvice = res.guidanceArabic
                        onToast("تم ضبط الإطار (${res.recommendedScalePercent}%) على مقاس السبورة")
                    }.onFailure { e -> onToast(e.message ?: "تحقق من الأرقام") }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .tvFocusHighlight(RoundedCornerShape(14.dp))
            ) {
                Text("تطبيق مقاس السبورة تلقائياً")
            }
            wallFitAdvice?.let { tip ->
                Text(tip, style = MaterialTheme.typography.bodySmall, color = StatusGreen)
            }
        }
    }

    // CARD 2: Collapsible ADB Projector Hardware Bridge (NEVER traps remote focus by default!)
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = NavySurface,
        border = BorderStroke(1.dp, if (bridgeState.isConnected) StatusGreen.copy(alpha = 0.7f) else NavyBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Link, contentDescription = null, tint = if (bridgeState.isConnected) StatusGreen else TvFocusCyan)
                Column(Modifier.weight(1f)) {
                    Text("جسر التحكم العميق (ADB Shell)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(bridgeState.statusArabic, style = MaterialTheme.typography.bodySmall, color = if (bridgeState.isConnected) StatusGreen else TextSecondary)
                }
                OutlinedButton(
                    onClick = { showAdbAdvanced = !showAdbAdvanced },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(12.dp))
                ) {
                    Text(if (showAdbAdvanced || bridgeState.isConnected) "إخفاء" else "إعداد")
                    Icon(
                        imageVector = if (showAdbAdvanced || bridgeState.isConnected) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (bridgeState.isConnected) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onRunHardwareProbe,
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                        modifier = Modifier.weight(1f).tvFocusHighlight()
                    ) {
                        Icon(Icons.Default.Build, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("فحص قدرات HY300A")
                    }
                    OutlinedButton(
                        onClick = onOpenVendorKeystone,
                        modifier = Modifier.weight(1f).tvFocusHighlight()
                    ) {
                        Icon(Icons.Default.Tune, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("زوايا المصنع الأصلية")
                    }
                }

                RemoteStepperRow(
                    label = "إضاءة النظام والمصباح",
                    valueLabel = "$hwBrightness%",
                    onMinus = {
                        hwBrightness = (hwBrightness - 10).coerceAtLeast(10)
                        onSetHardwareBrightness(hwBrightness)
                    },
                    onPlus = {
                        hwBrightness = (hwBrightness + 10).coerceAtMost(100)
                        onSetHardwareBrightness(hwBrightness)
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (capabilities.hasMotorizedFocusKeys) "ضبط موتور العدسة (الفوكس):" else "العدسة (عجلة فوكس يدوية):",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { onStepFocus(true) }, enabled = capabilities.hasMotorizedFocusKeys, modifier = Modifier.tvFocusHighlight()) {
                            Text("فوكس +")
                        }
                        OutlinedButton(onClick = { onStepFocus(false) }, enabled = capabilities.hasMotorizedFocusKeys, modifier = Modifier.tvFocusHighlight()) {
                            Text("فوكس -")
                        }
                    }
                }
            } else if (showAdbAdvanced) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onConnectAdb(host, connectPortText.toIntOrNull() ?: 5555) },
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                        modifier = Modifier.weight(1f).tvFocusHighlight()
                    ) {
                        Text("اتصال تلقائي بـ ADB")
                    }
                    OutlinedButton(
                        onClick = { showPairFields = !showPairFields },
                        modifier = Modifier.tvFocusHighlight()
                    ) {
                        Text(if (showPairFields) "إخفاء الحقول" else "اقتران بكود")
                    }
                }
                if (showPairFields) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text("IP (127.0.0.1)") },
                            singleLine = true,
                            modifier = Modifier.weight(1.2f)
                        )
                        OutlinedTextField(
                            value = connectPortText,
                            onValueChange = { connectPortText = it },
                            label = { Text("المنفذ") },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = pairPortText,
                            onValueChange = { pairPortText = it },
                            label = { Text("منفذ الاقتران") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = pairCodeText,
                            onValueChange = { pairCodeText = it },
                            label = { Text("كود 6 أرقام") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = {
                            val p = pairPortText.toIntOrNull()
                            if (p == null || pairCodeText.length < 6) {
                                onToast("أدخل منفذ الاقتران وكود الـ 6 أرقام من شاشة Wireless Debugging")
                            } else {
                                onPairAdb(host, p, pairCodeText)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusGreen),
                        modifier = Modifier.fillMaxWidth().tvFocusHighlight()
                    ) {
                        Text("تأكيد الاقتران", color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteStepperRow(
    label: String,
    valueLabel: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, modifier = Modifier.weight(1f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = onMinus,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 44.dp).tvFocusHighlight(RoundedCornerShape(10.dp))
            ) { Text("−", style = MaterialTheme.typography.titleMedium) }

            Text(
                text = valueLabel,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                color = TvFocusCyan
            )

            FilledTonalButton(
                onClick = onPlus,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 44.dp).tvFocusHighlight(RoundedCornerShape(10.dp))
            ) { Text("+", style = MaterialTheme.typography.titleMedium) }
        }
    }
}
