package com.example.ui.projector

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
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
import com.example.ui.theme.*

/**
 * Phase 2 & Phase 3.6 UI Card for the `البروجكتور` Tab:
 * 1) Shizuku-style Wireless Debugging Pairing & ADB Shell Hardware Bridge (HY300A full permissions + Phase 1 Probe).
 * 2) Direct Vendor Keystone / Focus / Brightness Triggers (`ProjectorCommands`).
 * 3) Physical Whiteboard / Wall Dimensions Calculator (`WallFitCalculator`).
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
    var showPairFields by remember { mutableStateOf(false) }
    var hwBrightness by remember { mutableFloatStateOf(80f) }

    // Wall-fit inputs
    var boardWidthCm by remember { mutableStateOf("180") }
    var boardHeightCm by remember { mutableStateOf("110") }
    var distanceCm by remember { mutableStateOf("210") }
    var wallFitAdvice by remember { mutableStateOf<String?>(null) }

    // CARD 1: Phase 2 ADB Projector Hardware Bridge
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = NavySurface,
        border = BorderStroke(1.dp, if (bridgeState.isConnected) StatusGreen.copy(alpha = 0.7f) else TvFocusCyan.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Link, contentDescription = null, tint = if (bridgeState.isConnected) StatusGreen else TvFocusCyan)
                Column(Modifier.weight(1f)) {
                    Text("جسر التحكم العميق في البروجكتور (ADB Shell)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(bridgeState.statusArabic, style = MaterialTheme.typography.bodySmall, color = if (bridgeState.isConnected) StatusGreen else TextSecondary)
                }
            }

            if (!bridgeState.isConnected) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("عنوان الجهاز (127.0.0.1)") },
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
                    Button(
                        onClick = { onConnectAdb(host, connectPortText.toIntOrNull() ?: 5555) },
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("اتصال ومنح الصلاحيات تلقائياً")
                    }
                    OutlinedButton(onClick = { showPairFields = !showPairFields }) {
                        Text(if (showPairFields) "إخفاء الاقتران" else "اقتران بكود 6 أرقام")
                    }
                }
                if (showPairFields) {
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
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("تأكيد الاقتران", color = Color.White)
                    }
                }
            } else {
                // Connected Hardware Controls
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onRunHardwareProbe,
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Build, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("فحص قدرات HY300A")
                    }
                    OutlinedButton(onClick = onOpenVendorKeystone, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Tune, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("زوايا المصنع الأصلية")
                    }
                }

                Text("إضاءة النظام والمصباح (${hwBrightness.toInt()}%):", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Slider(
                    value = hwBrightness,
                    onValueChange = { hwBrightness = it },
                    onValueChangeFinished = { onSetHardwareBrightness(hwBrightness.toInt()) },
                    valueRange = 10f..100f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (capabilities.hasMotorizedFocusKeys) "ضبط موتور العدسة (الفوكس):" else "العدسة (HY300 عجلة فوكس يدوية):",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { onStepFocus(true) }, enabled = capabilities.hasMotorizedFocusKeys) {
                            Text("فوكس +")
                        }
                        OutlinedButton(onClick = { onStepFocus(false) }, enabled = capabilities.hasMotorizedFocusKeys) {
                            Text("فوكس -")
                        }
                    }
                }
            }
        }
    }

    // CARD 2: Phase 3.6 Physical Whiteboard / Wall Size Fitting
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
                    Text("أدخل أبعاد السبورة والمسافة بالسنتيمتر لضبط الإطار تلقائياً", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = boardWidthCm,
                    onValueChange = { boardWidthCm = it },
                    label = { Text("العرض (سم)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = boardHeightCm,
                    onValueChange = { boardHeightCm = it },
                    label = { Text("الارتفاع (سم)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = distanceCm,
                    onValueChange = { distanceCm = it },
                    label = { Text("المسافة (سم)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Button(
                onClick = {
                    val w = boardWidthCm.toFloatOrNull() ?: 0f
                    val h = boardHeightCm.toFloatOrNull() ?: 0f
                    val d = distanceCm.toFloatOrNull() ?: 200f
                    WallFitCalculator.fitToBoard(currentKeystone, w, h, d)
                        .onSuccess { res ->
                            onUpdateKeystone(res.updatedKeystone)
                            wallFitAdvice = res.guidanceArabic
                            onToast("تم ضبط الإطار (${res.recommendedScalePercent}%) على مقاس السبورة")
                        }
                        .onFailure { e -> onToast(e.message ?: "تحقق من الأرقام") }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("تطبيق مقاس السبورة تلقائياً")
            }
            wallFitAdvice?.let { tip ->
                Text(tip, style = MaterialTheme.typography.bodySmall, color = StatusGreen)
            }
        }
    }
}
