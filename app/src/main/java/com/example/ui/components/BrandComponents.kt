package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.AppScreen
import com.example.data.DocumentType
import com.example.data.RecentDocument
import com.example.pdf.ThumbnailCache
import com.example.ui.theme.*

/**
 * High-visibility Android TV / HY300A IR Remote Focus Highlight Modifier:
 * Shows an unmistakable 3dp bright cyan focus ring + subtle scale whenever focused by D-pad.
 */
@Composable
fun Modifier.tvFocusHighlight(
    shape: Shape = RoundedCornerShape(14.dp),
    focusedColor: Color = TvFocusCyan
): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .scale(if (focused) 1.03f else 1f)
        .onFocusChanged { focused = it.isFocused }
        .then(
            if (focused) Modifier.border(3.dp, focusedColor, shape) else Modifier
        )
}

/**
 * Geometric Brand Logo Mark for Elgazzar PDF.
 */
@Composable
fun BrandLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp
) {
    Canvas(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(9.dp))
            .semantics { contentDescription = "شعار Elgazzar PDF" }
    ) {
        val w = this.size.width
        val h = this.size.height
        drawRect(
            brush = Brush.linearGradient(listOf(Color(0xFF1D4ED8), Color(0xFF3B82F6))),
            topLeft = Offset.Zero,
            size = Size(w * 0.54f, h)
        )
        drawRect(
            brush = Brush.linearGradient(listOf(Color(0xFFDC2626), Color(0xFFEF4444))),
            topLeft = Offset(w * 0.5f, 0f),
            size = Size(w * 0.5f, h)
        )
        drawRoundRect(
            color = Color(0xFFF8FAFC),
            topLeft = Offset(w * 0.14f, h * 0.16f),
            size = Size(w * 0.44f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
        )
        drawRect(color = Color(0xFF1D4ED8), topLeft = Offset(w * 0.21f, h * 0.31f), size = Size(w * 0.28f, h * 0.07f))
        drawRect(color = Color(0xFFEF4444), topLeft = Offset(w * 0.21f, h * 0.45f), size = Size(w * 0.22f, h * 0.07f))
        val tri = Path().apply {
            moveTo(w * 0.64f, h * 0.34f)
            lineTo(w * 0.88f, h * 0.50f)
            lineTo(w * 0.64f, h * 0.66f)
            close()
        }
        drawPath(tri, Color(0xFFF8FAFC))
        drawRoundRect(
            color = Color(0xFFE2E8F0),
            topLeft = Offset(w * 0.22f, h * 0.80f),
            size = Size(w * 0.56f, h * 0.09f),
            cornerRadius = CornerRadius(h * 0.045f, h * 0.045f)
        )
    }
}

/**
 * Calm, balanced 18dp rounded action tile for Home Screen Zone 2:
 * Icon + short 2-word title ONLY — zero cluttered subtitles!
 * Optionally shows a glowing live dot + file count badge (e.g., when USB is plugged in).
 */
@Composable
fun MinimalActionTile(
    title: String,
    icon: ImageVector,
    accentColor: Color,
    tag: String,
    liveBadgeCount: Int? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.03f else 1f,
        animationSpec = spring(stiffness = 500f),
        label = "actionTileScale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) TvFocusCyan else if (liveBadgeCount != null) StatusAmber.copy(alpha = 0.65f) else NavyBorder,
        label = "actionTileBorder"
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (isFocused) NavySurfaceElevated else NavySurface,
        border = BorderStroke(if (isFocused) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .scale(scale)
            .heightIn(min = 84.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .testTag(tag)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            if (liveBadgeCount != null) {
                Row(
                    modifier = Modifier.align(Alignment.TopEnd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(StatusAmber)
                    )
                    if (liveBadgeCount > 0) {
                        Text(
                            text = "$liveBadgeCount",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = StatusAmber
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Compact Tool Tile used inside the dedicated Tools Hub ("أدوات").
 */
@Composable
fun CompactToolTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.03f else 1f,
        animationSpec = spring(stiffness = 500f),
        label = "toolTileScale"
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (isFocused) NavySurfaceElevated else NavySurface,
        border = BorderStroke(
            width = if (isFocused) 2.dp else 1.dp,
            color = if (isFocused) TvFocusCyan else NavyBorder
        ),
        modifier = modifier
            .scale(scale)
            .heightIn(min = 100.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Clean 4-Tab Navigation Shell for Elgazzar PDF:
 * 1. الملفات (HOME)
 * 2. بث ومشاركة (CAST_SHARE)
 * 3. أدوات (TOOLS)
 * 4. البروجكتور (PROJECTOR)
 * Automatically uses Bottom NavigationBar on Phone Portrait and slim RTL NavigationRail on Projector Landscape.
 */
@Composable
fun AppNavigationShell(
    currentScreen: AppScreen,
    isProjectorOrWide: Boolean,
    usbConnectedCount: Int = 0,
    discoveredPeersCount: Int = 0,
    onSelectScreen: (AppScreen) -> Unit,
    topBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    val navItems = remember(discoveredPeersCount) {
        listOf(
            NavDestinationItem(AppScreen.HOME, "الملفات", Icons.Default.Description, "nav_home"),
            NavDestinationItem(AppScreen.CAST_SHARE, "بث ومشاركة", Icons.Default.CastConnected, "nav_cast", badgeCount = discoveredPeersCount),
            NavDestinationItem(AppScreen.TOOLS, "أدوات", Icons.Default.GridView, "nav_tools"),
            NavDestinationItem(AppScreen.PROJECTOR, "البروجكتور", Icons.Default.Tune, "nav_projector")
        )
    }

    if (isProjectorOrWide) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(NavyBackground)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            NavigationRail(
                containerColor = NavySurface,
                contentColor = TextPrimary,
                header = {
                    Box(modifier = Modifier.padding(top = 10.dp, bottom = 8.dp)) {
                        BrandLogoMark(size = 32.dp)
                    }
                },
                modifier = Modifier
                    .fillMaxHeight()
                    .border(1.dp, NavyBorder)
            ) {
                Spacer(Modifier.height(8.dp))
                navItems.forEach { item ->
                    val selected = currentScreen == item.screen ||
                        (item.screen == AppScreen.HOME && currentScreen == AppScreen.USB_EXPLORER)
                    var itemFocused by remember { mutableStateOf(false) }
                    Surface(
                        onClick = { onSelectScreen(item.screen) },
                        shape = RoundedCornerShape(14.dp),
                        color = when {
                            itemFocused -> TvFocusCyan.copy(alpha = 0.24f)
                            selected -> BrandBlue.copy(alpha = 0.22f)
                            else -> Color.Transparent
                        },
                        border = when {
                            itemFocused -> BorderStroke(3.dp, TvFocusCyan)
                            selected -> BorderStroke(1.dp, BrandBlue.copy(alpha = 0.7f))
                            else -> null
                        },
                        modifier = Modifier
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .width(74.dp)
                            .onFocusChanged { itemFocused = it.isFocused }
                            .testTag(item.tag)
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.label,
                                    tint = if (itemFocused) TvFocusCyan else if (selected) BrandBlue else TextSecondary
                                )
                                if (item.badgeCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 9.dp, y = (-6).dp)
                                            .clip(CircleShape)
                                            .background(StatusGreen)
                                            .border(1.5.dp, NavySurface, CircleShape)
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (item.badgeCount > 9) "9+" else "${item.badgeCount}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                            color = NavyBackground
                                        )
                                    }
                                }
                            }
                            Text(
                                text = item.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (itemFocused || selected) TextPrimary else TextSecondary
                            )
                        }
                    }
                }
            }
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                topBar()
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    content(PaddingValues(0.dp))
                }
            }
        }
    } else {
        Scaffold(
            containerColor = NavyBackground,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = topBar,
            bottomBar = {
                NavigationBar(
                    containerColor = NavySurface,
                    tonalElevation = 0.dp,
                    windowInsets = WindowInsets.navigationBars
                ) {
                    navItems.forEach { item ->
                        val selected = currentScreen == item.screen ||
                            (item.screen == AppScreen.HOME && currentScreen == AppScreen.USB_EXPLORER)
                        NavigationBarItem(
                            selected = selected,
                            onClick = { onSelectScreen(item.screen) },
                            icon = {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(item.icon, contentDescription = item.label)
                                    if (item.badgeCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 10.dp, y = (-6).dp)
                                                .clip(CircleShape)
                                                .background(StatusGreen)
                                                .border(1.5.dp, NavySurface, CircleShape)
                                                .padding(horizontal = 4.5.dp, vertical = 1.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (item.badgeCount > 9) "9+" else "${item.badgeCount}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                                color = NavyBackground
                                            )
                                        }
                                    }
                                }
                            },
                            label = {
                                Text(
                                    text = item.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = BrandBlue,
                                selectedTextColor = TextPrimary,
                                indicatorColor = BrandBlue.copy(alpha = 0.20f),
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            ),
                            modifier = Modifier.testTag(item.tag)
                        )
                    }
                }
            },
            content = content
        )
    }
}

private data class NavDestinationItem(
    val screen: AppScreen,
    val label: String,
    val icon: ImageVector,
    val tag: String,
    val badgeCount: Int = 0
)

/**
 * Phone PDF Library Row Card with real lazy-loaded Page-1 thumbnail, crisp metadata,
 * subtle reading progress line, optional collection tags, bookmark star, and ⋮ / long-press context menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PdfLibraryCard(
    doc: RecentDocument,
    thumbnailCache: ThumbnailCache,
    onOpen: () -> Unit,
    onToggleBookmark: () -> Unit,
    onSendToProjector: () -> Unit = {},
    onShare: () -> Unit = {},
    onManageTags: () -> Unit = {},
    onRenameLabel: () -> Unit = {},
    onShowInfo: () -> Unit = {},
    onDelete: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    val thumbKey = doc.localPath ?: doc.uriString
    var thumbBitmap by remember(thumbKey) { mutableStateOf<Bitmap?>(thumbnailCache.getCached(thumbKey)) }
    var detectedPages by remember(thumbKey) { mutableStateOf(thumbnailCache.getCachedPageCount(thumbKey)) }
    var isLocked by remember(thumbKey) { mutableStateOf(thumbnailCache.isCachedPasswordProtected(thumbKey)) }
    var isCorrupt by remember(thumbKey) { mutableStateOf(thumbnailCache.isCachedCorrupt(thumbKey)) }

    LaunchedEffect(thumbKey) {
        if (thumbBitmap == null && !isLocked && !isCorrupt) {
            val res = thumbnailCache.loadThumbnail(doc)
            thumbBitmap = res.bitmap
            if (res.detectedPageCount != null) detectedPages = res.detectedPageCount
            isLocked = res.isPasswordProtected
            isCorrupt = res.isCorrupt
        }
    }

    val totalPages = detectedPages ?: doc.pageCount
    val progress = if (totalPages > 1 && doc.lastPage > 0) {
        ((doc.lastPage + 1).toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isFocused) NavySurfaceElevated else NavySurface,
        border = BorderStroke(if (isFocused) 2.dp else 1.dp, if (isFocused) TvFocusCyan else NavyBorder),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .combinedClickable(
                onClick = onOpen,
                onLongClick = { menuExpanded = true }
            )
            .testTag("pdf_card_${doc.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Real Page-1 Thumbnail Box (with graceful password-protected / corrupt placeholder)
            Box(
                modifier = Modifier
                    .size(width = 48.dp, height = 62.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1C2331))
                    .border(1.dp, NavyBorderHighlight.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumbBitmap
                when {
                    bmp != null && !bmp.isRecycled -> {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = doc.effectiveTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    isLocked -> {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "ملف محمي بكلمة مرور",
                            tint = StatusAmber,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    isCorrupt -> {
                        Icon(
                            imageVector = Icons.Default.BrokenImage,
                            contentDescription = "ملف غير صالح",
                            tint = TextMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = if (doc.type == DocumentType.IMAGE) Icons.Default.Image else Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = if (doc.type == DocumentType.IMAGE) StatusGreen else BrandRed,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = doc.effectiveTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val statusPrefix = when {
                    isLocked -> "محمي بكلمة مرور · "
                    isCorrupt -> "تعذر المعاينة · "
                    doc.type == DocumentType.PDF && totalPages > 0 -> "$totalPages ص · "
                    else -> ""
                }
                Text(
                    text = "$statusPrefix${formatFileSize(doc.fileSizeBytes)} · ${doc.sourceLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isLocked) StatusAmber else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (doc.tags.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        doc.tags.take(3).forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = BrandBlue.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TvFocusCyan,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
                if (progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth(0.75f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = BrandBlue,
                        trackColor = NavyBorder
                    )
                }
            }

            IconButton(
                onClick = onToggleBookmark,
                modifier = Modifier.testTag("bookmark_${doc.id}")
            ) {
                Icon(
                    imageVector = if (doc.isBookmarked) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = if (doc.isBookmarked) "إزالة من المفضلة" else "إضافة للمفضلة",
                    tint = if (doc.isBookmarked) StatusAmber else TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("pdf_menu_${doc.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "خيارات الملف",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                PdfCardContextMenu(
                    expanded = menuExpanded,
                    isBookmarked = doc.isBookmarked,
                    onDismiss = { menuExpanded = false },
                    onOpen = { menuExpanded = false; onOpen() },
                    onSendToProjector = { menuExpanded = false; onSendToProjector() },
                    onShare = { menuExpanded = false; onShare() },
                    onToggleBookmark = { menuExpanded = false; onToggleBookmark() },
                    onManageTags = { menuExpanded = false; onManageTags() },
                    onRenameLabel = { menuExpanded = false; onRenameLabel() },
                    onShowInfo = { menuExpanded = false; onShowInfo() },
                    onDelete = { menuExpanded = false; onDelete() }
                )
            }
        }
    }
}

@Composable
private fun PdfCardContextMenu(
    expanded: Boolean,
    isBookmarked: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onSendToProjector: () -> Unit,
    onShare: () -> Unit,
    onToggleBookmark: () -> Unit,
    onManageTags: () -> Unit,
    onRenameLabel: () -> Unit,
    onShowInfo: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = NavySurfaceElevated
    ) {
        DropdownMenuItem(
            text = { Text("فتح الملف", color = TextPrimary) },
            leadingIcon = { Icon(Icons.Default.OpenInNew, null, tint = BrandBlue) },
            onClick = onOpen
        )
        DropdownMenuItem(
            text = { Text("إرسال للبروجكتور", color = TextPrimary) },
            leadingIcon = { Icon(Icons.Default.CastConnected, null, tint = StatusGreen) },
            onClick = onSendToProjector
        )
        DropdownMenuItem(
            text = { Text("مشاركة الملف", color = TextPrimary) },
            leadingIcon = { Icon(Icons.Default.Share, null, tint = TvFocusCyan) },
            onClick = onShare
        )
        DropdownMenuItem(
            text = { Text(if (isBookmarked) "إزالة من المفضلة" else "إضافة للمفضلة", color = TextPrimary) },
            leadingIcon = { Icon(if (isBookmarked) Icons.Default.Star else Icons.Default.StarBorder, null, tint = StatusAmber) },
            onClick = onToggleBookmark
        )
        DropdownMenuItem(
            text = { Text("إضافة لتصنيف / وسم", color = TextPrimary) },
            leadingIcon = { Icon(Icons.Default.Label, null, tint = BrandBlue) },
            onClick = onManageTags
        )
        DropdownMenuItem(
            text = { Text("تغيير اسم العرض", color = TextPrimary) },
            leadingIcon = { Icon(Icons.Default.Edit, null, tint = TextSecondary) },
            onClick = onRenameLabel
        )
        DropdownMenuItem(
            text = { Text("معلومات الملف", color = TextPrimary) },
            leadingIcon = { Icon(Icons.Default.Info, null, tint = TextSecondary) },
            onClick = onShowInfo
        )
        HorizontalDivider(color = NavyBorder)
        DropdownMenuItem(
            text = { Text("حذف", color = BrandRed) },
            leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = BrandRed) },
            onClick = onDelete
        )
    }
}

/**
 * Projector 1280x720 Landscape Visual Poster Card (3-4 column grid) with real Page-1 thumbnail,
 * glowing cyan focus border for effortless HY300A D-pad navigation, and ⋮ / long-press options menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PdfPosterGridCard(
    doc: RecentDocument,
    thumbnailCache: ThumbnailCache,
    onOpen: () -> Unit,
    onToggleBookmark: () -> Unit,
    onSendToProjector: () -> Unit = {},
    onShare: () -> Unit = {},
    onManageTags: () -> Unit = {},
    onRenameLabel: () -> Unit = {},
    onShowInfo: () -> Unit = {},
    onDelete: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.03f else 1f,
        animationSpec = spring(stiffness = 480f),
        label = "posterScale"
    )
    val thumbKey = doc.localPath ?: doc.uriString
    var thumbBitmap by remember(thumbKey) { mutableStateOf<Bitmap?>(thumbnailCache.getCached(thumbKey)) }
    var detectedPages by remember(thumbKey) { mutableStateOf(thumbnailCache.getCachedPageCount(thumbKey)) }
    var isLocked by remember(thumbKey) { mutableStateOf(thumbnailCache.isCachedPasswordProtected(thumbKey)) }
    var isCorrupt by remember(thumbKey) { mutableStateOf(thumbnailCache.isCachedCorrupt(thumbKey)) }

    LaunchedEffect(thumbKey) {
        if (thumbBitmap == null && !isLocked && !isCorrupt) {
            val res = thumbnailCache.loadThumbnail(doc)
            thumbBitmap = res.bitmap
            if (res.detectedPageCount != null) detectedPages = res.detectedPageCount
            isLocked = res.isPasswordProtected
            isCorrupt = res.isCorrupt
        }
    }

    val totalPages = detectedPages ?: doc.pageCount

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isFocused) NavySurfaceElevated else NavySurface,
        border = BorderStroke(if (isFocused) 2.5.dp else 1.dp, if (isFocused) TvFocusCyan else NavyBorder),
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(18.dp))
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .combinedClickable(
                onClick = onOpen,
                onLongClick = { menuExpanded = true }
            )
            .testTag("pdf_poster_${doc.id}")
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1A2232)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumbBitmap
                when {
                    bmp != null && !bmp.isRecycled -> {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = doc.effectiveTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    isLocked -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.Lock, contentDescription = "محمي", tint = StatusAmber, modifier = Modifier.size(30.dp))
                            Text("محمي", style = MaterialTheme.typography.labelSmall, color = StatusAmber)
                        }
                    }
                    isCorrupt -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.BrokenImage, contentDescription = "تالف", tint = TextMuted, modifier = Modifier.size(30.dp))
                            Text("تعذر المعاينة", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    }
                    else -> {
                        Icon(
                            imageVector = if (doc.type == DocumentType.IMAGE) Icons.Default.Image else Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = if (doc.type == DocumentType.IMAGE) StatusGreen else BrandRed,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
                if (doc.isBookmarked) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(NavyBackground.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "مفضل",
                            tint = StatusAmber,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Box(modifier = Modifier.align(Alignment.TopStart)) {
                    IconButton(onClick = { menuExpanded = true }) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(NavyBackground.copy(alpha = 0.75f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.MoreVert, contentDescription = "خيارات", tint = TextPrimary, modifier = Modifier.size(16.dp))
                        }
                    }
                    PdfCardContextMenu(
                        expanded = menuExpanded,
                        isBookmarked = doc.isBookmarked,
                        onDismiss = { menuExpanded = false },
                        onOpen = { menuExpanded = false; onOpen() },
                        onSendToProjector = { menuExpanded = false; onSendToProjector() },
                        onShare = { menuExpanded = false; onShare() },
                        onToggleBookmark = { menuExpanded = false; onToggleBookmark() },
                        onManageTags = { menuExpanded = false; onManageTags() },
                        onRenameLabel = { menuExpanded = false; onRenameLabel() },
                        onShowInfo = { menuExpanded = false; onShowInfo() },
                        onDelete = { menuExpanded = false; onDelete() }
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = doc.effectiveTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val pagesLabel = if (doc.type == DocumentType.PDF && totalPages > 0) "$totalPages ص · " else ""
                Text(
                    text = "$pagesLabel${formatFileSize(doc.fileSizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun QrCodeCanvas(
    matrix: Array<BooleanArray>,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        modifier = modifier
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .semantics { contentDescription = "رمز QR للاتصال السريع" }
        ) {
            val n = matrix.size
            if (n <= 0) return@Canvas
            val cell = minOf(size.width, size.height) / n.toFloat()
            val offsetX = (size.width - cell * n) / 2f
            val offsetY = (size.height - cell * n) / 2f
            for (r in 0 until n) {
                for (c in 0 until n) {
                    if (matrix[r][c]) {
                        drawRect(
                            color = Color(0xFF0A0D12),
                            topLeft = Offset(offsetX + c * cell, offsetY + r * cell),
                            size = Size(cell + 0.5f, cell + 0.5f)
                        )
                    }
                }
            }
        }
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
