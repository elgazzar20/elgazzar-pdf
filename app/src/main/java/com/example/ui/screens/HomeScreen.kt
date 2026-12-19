package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.pdf.ThumbnailCache
import com.example.ui.AppUiState
import com.example.ui.components.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Elgazzar PDF v4.0 — Calm, Minimalist Flagship Home Screen ("الملفات")
 * Preserves the ultra-clean 3-zone layout while adding high-value teacher organization tools:
 * - Instant search across filename, display label, tags, and USB source
 * - Subtle Sort toggle (الأحدث / الاسم / الحجم / عدد الصفحات)
 * - Custom Collections/Tags chips (رياضيات · مراجعة · امتحانات · + تصنيف)
 * - Card ⋮ + long-press context menu (Open, Send to Projector, Share, Tags, Rename Label, Info, Delete)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: AppUiState,
    thumbnailCache: ThumbnailCache,
    onNavigate: (AppScreen) -> Unit,
    onImportFile: () -> Unit,
    onOpenDocument: (RecentDocument) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onSelectFilter: (LibraryFilter) -> Unit,
    onSelectCollection: (String?) -> Unit,
    onCreateCollection: (String) -> Unit,
    onSelectSortMode: (LibrarySortMode) -> Unit,
    onSendDocToProjector: (RecentDocument) -> Unit,
    onShareDoc: (RecentDocument) -> Unit,
    onToggleDocTag: (RecentDocument, String) -> Unit,
    onRenameDocLabel: (RecentDocument, String) -> Unit,
    onDeleteDoc: (RecentDocument) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onOpenUsbDirect: () -> Unit,
    onDismissUsbBanner: () -> Unit
) {
    val hasUsbConnected = state.usb.volumes.isNotEmpty()
    val usbPdfCount = remember(state.devicePdfs, state.usb.volumes) {
        state.devicePdfs.count { it.category == FileSourceCategory.USB }
    }

    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showNewCollectionDialog by remember { mutableStateOf(false) }
    var tagTargetDoc by remember { mutableStateOf<RecentDocument?>(null) }
    var renameTargetDoc by remember { mutableStateOf<RecentDocument?>(null) }
    var infoTargetDoc by remember { mutableStateOf<RecentDocument?>(null) }
    var deleteTargetDoc by remember { mutableStateOf<RecentDocument?>(null) }

    val sortMode = state.preferences.librarySortMode

    // Merge scanned device PDFs + recent/imported documents seamlessly without duplicates,
    // then apply filter, custom collection tag, instant search, and user sort mode.
    val combinedLibrary = remember(
        state.devicePdfs,
        state.recentDocuments,
        state.searchQuery,
        state.libraryFilter,
        state.selectedCollection,
        sortMode
    ) {
        val mergedMap = LinkedHashMap<String, RecentDocument>()
        state.recentDocuments.forEach { doc ->
            val key = doc.localPath?.lowercase() ?: doc.uriString
            mergedMap[key] = doc
        }
        state.devicePdfs.forEach { doc ->
            val key = doc.localPath?.lowercase() ?: doc.uriString
            if (!mergedMap.containsKey(key)) {
                mergedMap[key] = doc
            }
        }
        val allDocs = mergedMap.values.toList()
        val filteredByTab = when {
            state.selectedCollection != null -> allDocs.filter { it.tags.contains(state.selectedCollection) }
            state.libraryFilter == LibraryFilter.ALL -> allDocs
            state.libraryFilter == LibraryFilter.RECENT -> state.recentDocuments
            state.libraryFilter == LibraryFilter.FAVORITES -> allDocs.filter { it.isBookmarked }
            state.libraryFilter == LibraryFilter.WHATSAPP -> allDocs.filter { it.category == FileSourceCategory.WHATSAPP }
            state.libraryFilter == LibraryFilter.USB -> allDocs.filter { it.category == FileSourceCategory.USB }
            else -> allDocs
        }
        val q = state.searchQuery.trim()
        val searched = if (q.isEmpty()) {
            filteredByTab
        } else {
            filteredByTab.filter { doc ->
                doc.effectiveTitle.contains(q, ignoreCase = true) ||
                    doc.name.contains(q, ignoreCase = true) ||
                    doc.sourceLabel.contains(q, ignoreCase = true) ||
                    doc.tags.any { it.contains(q, ignoreCase = true) }
            }
        }
        when (sortMode) {
            LibrarySortMode.RECENT -> searched.sortedByDescending { it.lastOpenedMillis }
            LibrarySortMode.NAME -> searched.sortedBy { it.effectiveTitle.lowercase() }
            LibrarySortMode.SIZE -> searched.sortedByDescending { it.fileSizeBytes }
            LibrarySortMode.PAGES -> searched.sortedByDescending { it.pageCount }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = state.deviceProfile.isProjectorOrTv || maxWidth >= 680.dp

        AppNavigationShell(
            currentScreen = AppScreen.HOME,
            isProjectorOrWide = isWide,
            usbConnectedCount = state.usb.volumes.size,
            discoveredPeersCount = state.network.discoveredPeers.size,
            onSelectScreen = onNavigate,
            topBar = {
                // ZONE 1: Clean Minimal Top Bar (ZERO raw IP / engineering status clutter!)
                Surface(color = NavyBackground, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                BrandLogoMark(size = 32.dp)
                                Text(
                                    text = "Elgazzar PDF",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = TextPrimary,
                                    maxLines = 1
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = onToggleSearch,
                                    modifier = Modifier.testTag("top_search_button")
                                ) {
                                    Icon(
                                        imageVector = if (state.searchActive) Icons.Default.Close else Icons.Default.Search,
                                        contentDescription = "بحث في الملفات",
                                        tint = TextPrimary
                                    )
                                }
                                IconButton(
                                    onClick = { onNavigate(AppScreen.PROJECTOR) },
                                    modifier = Modifier.testTag("top_settings_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "إعدادات البروجكتور",
                                        tint = TextSecondary
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = state.searchActive) {
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = onSearchChange,
                                placeholder = { Text("ابحث بالاسم أو التصنيف أو USB...", color = TextMuted) },
                                singleLine = true,
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
                                trailingIcon = {
                                    if (state.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { onSearchChange("") }) {
                                            Icon(Icons.Default.Clear, contentDescription = "مسح البحث", tint = TextSecondary)
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = BrandBlue,
                                    unfocusedBorderColor = NavyBorder,
                                    focusedContainerColor = NavySurface,
                                    unfocusedContainerColor = NavySurface,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .testTag("home_search_input")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Zero-Touch Automatic USB Plugged-In Banner (appears ONLY when a drive is attached)
                if (state.usb.showAutoAttachBanner && hasUsbConnected) {
                    item(key = "usb_auto_banner") {
                        val firstVol = state.usb.volumes.first()
                        val sizeText = if (firstVol.totalBytes > 0L) " (${formatFileSize(firstVol.totalBytes)})" else ""
                        Surface(
                            onClick = onOpenUsbDirect,
                            shape = RoundedCornerShape(16.dp),
                            color = HeroAmberStart.copy(alpha = 0.25f),
                            border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.70f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("usb_auto_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(StatusAmber)
                                )
                                Text(
                                    text = "تم توصيل الفلاشة$sizeText — عرض الملفات",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                IconButton(onClick = onDismissUsbBanner) {
                                    Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                // ZONE 2: 3 Simple Balanced Action Tiles (Icon + 2-word Title ONLY)
                item(key = "zone_3_tiles") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MinimalActionTile(
                            title = "بث وعرض",
                            icon = Icons.Default.CastConnected,
                            accentColor = BrandBlue,
                            tag = "tile_cast_present",
                            onClick = { onNavigate(AppScreen.CAST_SHARE) },
                            modifier = Modifier.weight(1f)
                        )
                        MinimalActionTile(
                            title = "إرسال واستلام",
                            icon = Icons.Default.SwapHoriz,
                            accentColor = StatusGreen,
                            tag = "tile_send_receive",
                            onClick = { onNavigate(AppScreen.CAST_SHARE) },
                            modifier = Modifier.weight(1f)
                        )
                        MinimalActionTile(
                            title = "فلاشة USB",
                            icon = Icons.Default.Usb,
                            accentColor = if (hasUsbConnected) StatusAmber else TextSecondary,
                            tag = "tile_usb_direct",
                            liveBadgeCount = if (hasUsbConnected) usbPdfCount else null,
                            onClick = onOpenUsbDirect,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // ZONE 3: "ملفات الـ PDF على الجهاز" (HERO ~70% of the screen!)
                item(key = "zone_library_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "ملفات الـ PDF على الجهاز",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (state.isScanningDevicePdfs) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = BrandBlue
                                    )
                                } else {
                                    Text(
                                        text = "(${combinedLibrary.size})",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                        color = TextSecondary
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // Subtle Smart Sort Toggle Button
                                Box {
                                    IconButton(
                                        onClick = { sortMenuExpanded = true },
                                        modifier = Modifier.testTag("home_sort_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Sort,
                                            contentDescription = "ترتيب الملفات: ${sortMode.arabicLabel}",
                                            tint = if (sortMode != LibrarySortMode.RECENT) BrandBlue else TextSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = sortMenuExpanded,
                                        onDismissRequest = { sortMenuExpanded = false },
                                        containerColor = NavySurfaceElevated
                                    ) {
                                        LibrarySortMode.entries.forEach { mode ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        mode.arabicLabel,
                                                        color = if (sortMode == mode) BrandBlue else TextPrimary
                                                    )
                                                },
                                                leadingIcon = {
                                                    if (sortMode == mode) {
                                                        Icon(Icons.Default.Check, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                                    }
                                                },
                                                onClick = {
                                                    sortMenuExpanded = false
                                                    onSelectSortMode(mode)
                                                }
                                            )
                                        }
                                    }
                                }

                                // Tiny subtle "+ استيراد" pill (min 48dp accessible touch height via minWidth/padding)
                                Surface(
                                    onClick = onImportFile,
                                    shape = RoundedCornerShape(50),
                                    color = NavySurface,
                                    border = BorderStroke(1.dp, NavyBorderHighlight),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("home_import_pill")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(16.dp))
                                        Text("استيراد", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                                    }
                                }
                            }
                        }

                        // Clean Horizontal Filter & Custom Collection Chips in ONE sleek row
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(LibraryFilter.entries) { filter ->
                                val selected = state.selectedCollection == null && state.libraryFilter == filter
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectFilter(filter) },
                                    label = { Text(filter.arabicLabel, style = MaterialTheme.typography.labelMedium) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = BrandBlue.copy(alpha = 0.22f),
                                        selectedLabelColor = TextPrimary,
                                        containerColor = NavySurface,
                                        labelColor = TextSecondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = NavyBorder,
                                        selectedBorderColor = BrandBlue
                                    ),
                                    modifier = Modifier.testTag("filter_${filter.name.lowercase()}")
                                )
                            }

                            items(state.collections) { tag ->
                                val selected = state.selectedCollection == tag
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectCollection(tag) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Label,
                                            contentDescription = null,
                                            tint = if (selected) TvFocusCyan else TextMuted,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    label = { Text(tag, style = MaterialTheme.typography.labelMedium) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = TvFocusCyan.copy(alpha = 0.18f),
                                        selectedLabelColor = TextPrimary,
                                        containerColor = NavySurface,
                                        labelColor = TextSecondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = NavyBorder,
                                        selectedBorderColor = TvFocusCyan
                                    ),
                                    modifier = Modifier.testTag("collection_$tag")
                                )
                            }

                            item(key = "add_collection_chip") {
                                AssistChip(
                                    onClick = { showNewCollectionDialog = true },
                                    leadingIcon = { Icon(Icons.Default.Add, null, tint = BrandBlue, modifier = Modifier.size(16.dp)) },
                                    label = { Text("تصنيف", style = MaterialTheme.typography.labelMedium, color = TextSecondary) },
                                    colors = AssistChipDefaults.assistChipColors(containerColor = NavySurface),
                                    border = BorderStroke(1.dp, NavyBorder),
                                    modifier = Modifier.testTag("add_collection_chip")
                                )
                            }
                        }
                    }
                }

                // ONE clean inline permission card ONLY if storage permission is not yet granted
                if (!state.hasAllFilesPermission) {
                    item(key = "storage_permission_inline_card") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = NavySurfaceElevated,
                            border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("storage_permission_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    tint = TvFocusCyan,
                                    modifier = Modifier.size(26.dp)
                                )
                                Text(
                                    text = "اسمح بالوصول للملفات لعرض جميع الـ PDF تلقائيًا",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = TextUnit(13.5f, TextUnitType.Sp),
                                        lineHeight = TextUnit(19f, TextUnitType.Sp),
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = Color(0xFFF8FAFC),
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = onRequestStoragePermission,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("grant_storage_permission_btn")
                                ) {
                                    Text("السماح", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }

                // PDF List (Phone) or Spacious 3-4 Column Visual Poster Grid (Projector Landscape)
                if (combinedLibrary.isEmpty()) {
                    item(key = "empty_library_state") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = NavySurface,
                            border = BorderStroke(1.dp, NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PictureAsPdf,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(38.dp)
                                )
                                Text(
                                    text = when {
                                        state.selectedCollection != null -> "لا توجد ملفات في تصنيف (${state.selectedCollection}) بعد — استخدم قائمة ⋮ لإضافة ملفات"
                                        state.libraryFilter == LibraryFilter.USB -> "لا توجد ملفات PDF على فلاشة USB حالياً"
                                        else -> "لا توجد ملفات مطابقة في هذا التصنيف"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextSecondary
                                )
                                OutlinedButton(
                                    onClick = onImportFile,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, BrandBlue),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("فتح ملف PDF", color = TextPrimary)
                                }
                            }
                        }
                    }
                } else if (isWide) {
                    val cols = if (maxWidth >= 960.dp) 4 else 3
                    items(combinedLibrary.chunked(cols), key = { row -> row.joinToString("_") { it.id } }) { rowDocs ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            rowDocs.forEach { doc ->
                                PdfPosterGridCard(
                                    doc = doc,
                                    thumbnailCache = thumbnailCache,
                                    onOpen = { onOpenDocument(doc) },
                                    onToggleBookmark = { onToggleBookmark(doc.id) },
                                    onSendToProjector = { onSendDocToProjector(doc) },
                                    onShare = { onShareDoc(doc) },
                                    onManageTags = { tagTargetDoc = doc },
                                    onRenameLabel = { renameTargetDoc = doc },
                                    onShowInfo = { infoTargetDoc = doc },
                                    onDelete = { deleteTargetDoc = doc },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(cols - rowDocs.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    items(combinedLibrary, key = { it.id }) { doc ->
                        PdfLibraryCard(
                            doc = doc,
                            thumbnailCache = thumbnailCache,
                            onOpen = { onOpenDocument(doc) },
                            onToggleBookmark = { onToggleBookmark(doc.id) },
                            onSendToProjector = { onSendDocToProjector(doc) },
                            onShare = { onShareDoc(doc) },
                            onManageTags = { tagTargetDoc = doc },
                            onRenameLabel = { renameTargetDoc = doc },
                            onShowInfo = { infoTargetDoc = doc },
                            onDelete = { deleteTargetDoc = doc }
                        )
                    }
                }

                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }

    // --- Clean Lightweight Dialogs for Collections, Tag Assignment, Rename Label, File Info & Delete ---
    if (showNewCollectionDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewCollectionDialog = false },
            containerColor = NavySurfaceElevated,
            title = { Text("إنشاء تصنيف جديد", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم التصنيف (مثل: فيزياء، الصف الثالث)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateCollection(name)
                        showNewCollectionDialog = false
                    },
                    enabled = name.isNotBlank()
                ) { Text("إضافة") }
            },
            dismissButton = {
                TextButton(onClick = { showNewCollectionDialog = false }) { Text("إلغاء") }
            }
        )
    }

    tagTargetDoc?.let { target ->
        // Refresh tags live from state
        val liveTags = remember(target, state.docTagsMap) {
            state.recentDocuments.firstOrNull { it.id == target.id }?.tags
                ?: state.devicePdfs.firstOrNull { it.id == target.id }?.tags
                ?: target.tags
        }
        AlertDialog(
            onDismissRequest = { tagTargetDoc = null },
            containerColor = NavySurfaceElevated,
            title = { Text("تصنيفات: ${target.effectiveTitle}", color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.collections.forEach { tag ->
                        val checked = liveTags.contains(tag)
                        Surface(
                            onClick = { onToggleDocTag(target, tag) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (checked) BrandBlue.copy(alpha = 0.18f) else NavySurface,
                            border = BorderStroke(1.dp, if (checked) BrandBlue else NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(tag, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
                                Checkbox(checked = checked, onCheckedChange = { onToggleDocTag(target, tag) })
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { tagTargetDoc = null }) { Text("تم") }
            }
        )
    }

    renameTargetDoc?.let { target ->
        var labelText by remember(target.id) { mutableStateOf(target.effectiveTitle) }
        AlertDialog(
            onDismissRequest = { renameTargetDoc = null },
            containerColor = NavySurfaceElevated,
            title = { Text("تغيير اسم العرض", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "يغيّر الاسم الظاهر داخل Elgazzar PDF دون تعديل أو نقل الملف الأصلي.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = labelText,
                        onValueChange = { labelText = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRenameDocLabel(target, labelText)
                    renameTargetDoc = null
                }) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetDoc = null }) { Text("إلغاء") }
            }
        )
    }

    infoTargetDoc?.let { target ->
        val dateStr = remember(target.lastOpenedMillis) {
            SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(target.lastOpenedMillis))
        }
        AlertDialog(
            onDismissRequest = { infoTargetDoc = null },
            containerColor = NavySurfaceElevated,
            title = { Text("معلومات الملف", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("الاسم: ${target.effectiveTitle}", color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                    if (target.displayLabel != null) {
                        Text("الاسم الأصلي: ${target.name}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("الحجم: ${formatFileSize(target.fileSizeBytes)}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    if (target.type == DocumentType.PDF && target.pageCount > 0) {
                        Text("عدد الصفحات: ${target.pageCount} (آخر صفحة: ${target.lastPage + 1})", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("المصدر: ${target.sourceLabel}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Text("آخر فتح: $dateStr", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    if (!target.localPath.isNullOrBlank()) {
                        Text("المسار: ${target.localPath}", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { infoTargetDoc = null }) { Text("إغلاق") }
            }
        )
    }

    deleteTargetDoc?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTargetDoc = null },
            containerColor = NavySurfaceElevated,
            title = { Text("تأكيد الحذف", color = TextPrimary) },
            text = {
                Text(
                    "هل تريد حذف «${target.effectiveTitle}» من القائمة (ومسح النسخة المحلية إن كانت قابلة للكتابة)؟",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteDoc(target)
                        deleteTargetDoc = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandRed)
                ) { Text("حذف", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargetDoc = null }) { Text("إلغاء") }
            }
        )
    }
}
