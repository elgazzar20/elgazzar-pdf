package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.AppUiState
import com.example.ui.components.AppNavigationShell
import com.example.ui.components.formatFileSize
import com.example.ui.components.tvFocusHighlight
import com.example.ui.theme.*

/**
 * Zero-Touch Automatic USB Flash Drive Explorer for Elgazzar PDF v5.0.
 * - NO manual "Search for USB" button! Drives are detected, permission-requested, and browsed automatically.
 * - Keeps only a tiny top-corner refresh icon.
 * - For NTFS drives Android kernel can't mount, displays drive name + size + "نظام NTFS" + 1-tap SAF access button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsbExplorerScreen(
    state: AppUiState,
    onNavigate: (AppScreen) -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRequestRawUsbPermission: (deviceName: String?) -> Unit,
    onRequestSafTree: (volumeUuid: String?) -> Unit,
    onBrowseVolume: (UsbVolumeInfo) -> Unit,
    onOpenEntry: (UsbFileEntry) -> Unit,
    onCopyEntryToInternal: (UsbFileEntry) -> Unit,
    onNavigateUp: () -> Unit,
    onSafeEject: () -> Unit = {}
) {
    val usb = state.usb
    BackHandler {
        if (usb.activeBrowseLabel != null) onNavigateUp() else onBack()
    }

    // Auto-open the single readable USB volume immediately without forcing extra taps
    LaunchedEffect(usb.volumes, usb.activeBrowseLabel) {
        if (usb.activeBrowseLabel == null && usb.volumes.size == 1) {
            val single = usb.volumes.first()
            if (!single.needsPermission && single.engineType != UsbEngineType.RAW_NTFS_DIAG) {
                onBrowseVolume(single)
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = state.deviceProfile.isProjectorOrTv || maxWidth >= 680.dp

        AppNavigationShell(
            currentScreen = AppScreen.USB_EXPLORER,
            isProjectorOrWide = isWide,
            usbConnectedCount = usb.volumes.size,
            discoveredPeersCount = state.network.discoveredPeers.size,
            onSelectScreen = onNavigate,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = usb.activeBrowseLabel ?: "فلاشة USB",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { if (usb.activeBrowseLabel != null) onNavigateUp() else onBack() },
                            modifier = Modifier.testTag("usb_back_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                        }
                    },
                    actions = {
                        if (usb.volumes.isNotEmpty()) {
                            IconButton(onClick = onSafeEject, modifier = Modifier.testTag("usb_safe_eject_btn")) {
                                Icon(Icons.Default.Eject, contentDescription = "إخراج الفلاشة بأمان", tint = StatusAmber)
                            }
                        }
                        IconButton(onClick = onRefresh, modifier = Modifier.testTag("usb_refresh_btn")) {
                            Icon(Icons.Default.Refresh, contentDescription = "تحديث", tint = TextSecondary)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = NavyBackground,
                        titleContentColor = TextPrimary,
                        navigationIconContentColor = TextPrimary
                    )
                )
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (usb.activeBrowseLabel != null) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${usb.entries.size} عنصر",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextSecondary
                            )
                            TextButton(
                                onClick = onNavigateUp,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("أعلى")
                            }
                        }
                    }

                    if (usb.isLoading) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = BrandBlue)
                            }
                        }
                    } else if (usb.entries.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = NavySurface,
                                border = BorderStroke(1.dp, NavyBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.FolderOff, contentDescription = null, tint = TextMuted, modifier = Modifier.size(38.dp))
                                    Text("المجلد فارغ", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
                                    OutlinedButton(
                                        onClick = { onRequestSafTree(null) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("فتح مجلد عبر النظام (SAF)")
                                    }
                                }
                            }
                        }
                    } else {
                        items(usb.entries, key = { it.uriString }) { entry ->
                            UsbEntryCard(
                                entry = entry,
                                onOpen = { onOpenEntry(entry) },
                                onCopy = { onCopyEntryToInternal(entry) }
                            )
                        }
                    }
                } else if (usb.volumes.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = NavySurface,
                            border = BorderStroke(1.dp, NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(NavySurfaceElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Usb, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(28.dp))
                                }
                                Text("أدخل فلاشة USB لتظهر ملفاتها تلقائيًا", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                Text(
                                    text = "يدعم FAT32 و exFAT و NTFS (قراءة فقط) تلقائيًا فور التوصيل",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                OutlinedButton(
                                    onClick = { onRequestSafTree(null) },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, NavyBorderHighlight),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("usb_pick_saf_tree_btn")
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("اختيار مجلد فلاشة يدويًا", color = TextPrimary)
                                }
                            }
                        }
                    }
                } else {
                    items(usb.volumes, key = { it.id }) { vol ->
                        val isNtfs = vol.engineType == UsbEngineType.RAW_NTFS_DIAG
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = NavySurface,
                            border = BorderStroke(1.dp, if (isNtfs) StatusAmber.copy(alpha = 0.55f) else NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background((if (isNtfs) StatusAmber else StatusGreen).copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Usb,
                                        contentDescription = null,
                                        tint = if (isNtfs) StatusAmber else StatusGreen
                                    )
                                }

                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(vol.label, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val sizeLabel = if (vol.totalBytes > 0L) formatFileSize(vol.totalBytes) else ""
                                    val subtitle = if (isNtfs) {
                                        listOfNotNull(sizeLabel.takeIf { it.isNotBlank() }, "نظام NTFS").joinToString(" · ")
                                    } else {
                                        listOfNotNull(sizeLabel.takeIf { it.isNotBlank() }, vol.engineType.arabicBadge).joinToString(" · ")
                                    }
                                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }

                                when {
                                    vol.needsPermission -> {
                                        Button(
                                            onClick = { onRequestRawUsbPermission(vol.rawDeviceName) },
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = StatusAmber),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) { Text("السماح", color = NavyBackground) }
                                    }
                                    isNtfs -> {
                                        Button(
                                            onClick = { onRequestSafTree(vol.uuid) },
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) { Text("فتح (SAF)") }
                                    }
                                    else -> {
                                        Button(
                                            onClick = { onBrowseVolume(vol) },
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) { Text("فتح") }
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
private fun UsbEntryCard(
    entry: UsbFileEntry,
    onOpen: () -> Unit,
    onCopy: () -> Unit
) {
    val (icon, tint) = when {
        entry.isDirectory -> Icons.Default.Folder to StatusAmber
        entry.docType == DocumentType.PDF -> Icons.Default.PictureAsPdf to BrandRed
        entry.docType == DocumentType.IMAGE -> Icons.Default.Image to StatusGreen
        entry.docType == DocumentType.TEXT -> Icons.Default.Description to TvFocusCyan
        entry.docType == DocumentType.OFFICE -> Icons.Default.Slideshow to StatusAmber
        else -> Icons.Default.InsertDriveFile to TextSecondary
    }

    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        color = NavySurface,
        border = BorderStroke(1.dp, NavyBorder),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusHighlight(RoundedCornerShape(16.dp))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = tint)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = if (entry.isDirectory) "مجلد" else formatFileSize(entry.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            if (!entry.isDirectory && entry.docType != null) {
                IconButton(onClick = onCopy) {
                    Icon(Icons.Default.SaveAlt, contentDescription = "حفظ على الجهاز", tint = BrandBlue)
                }
            }
        }
    }
}
