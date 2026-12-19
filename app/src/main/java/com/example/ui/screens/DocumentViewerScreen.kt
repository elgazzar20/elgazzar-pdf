package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.pdf.LowRamPdfEngine
import com.example.projector.KeystoneProjectionEngine
import com.example.ui.ViewerUiState
import com.example.ui.components.buildCombinedColorFilter
import com.example.ui.components.buildCombinedColorMatrixValues
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import java.util.UUID

/**
 * Fullscreen clean PDF, Image & Text Presentation Reader with:
 * - Full HY300A D-pad remote control navigation (LEFT/RIGHT/PAGE_UP/PAGE_DOWN/ENTER/MENU/BACK)
 * - Auto-hiding controls, Page Jump Dialog ("X / Y"), Thumbnails Drawer, Projector Contrast Filters
 * - Horizontal Slide mode AND Continuous Vertical Scroll mode
 * - Single collapsible "أدوات الشرح والرياضيات" floating overlay toggle!
 */
@Composable
fun DocumentViewerScreen(
    viewer: ViewerUiState,
    calibration: PictureCalibrationState,
    keystone: KeystoneState,
    liveSync: LiveSyncState,
    autoHideSeconds: Int,
    pdfEngine: LowRamPdfEngine,
    onOpenCalibration: () -> Unit,
    onOpenKeystone: () -> Unit,
    onToggleLiveSync: () -> Unit,
    onBack: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onSetZoom: (Float) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onRotate90: () -> Unit,
    onSetFilter: (DisplayFilter) -> Unit,
    onSetViewerMode: (ViewerMode) -> Unit,
    onSetFitMode: (FitMode) -> Unit,
    onToggleControls: () -> Unit,
    onSetControlsVisible: (Boolean) -> Unit,
    onToggleSlideshow: () -> Unit,
    onSetSlideshowInterval: (Int) -> Unit = {},
    onToggleReadingDirection: () -> Unit = {},
    onAddPageBookmark: (Int, String) -> Unit = { _, _ -> },
    onRemovePageBookmark: (Int) -> Unit = {},
    onToggleScratchpad: (Boolean?) -> Unit = {},
    onSetScratchpadStyle: (ScratchpadStyle) -> Unit = {},
    onToggleMiniCalculator: (Boolean?) -> Unit = {},
    onToggleBookmark: () -> Unit,
    onToggleAnnotationDock: () -> Unit,
    onSelectTool: (AnnotationTool) -> Unit,
    onSelectShape: (GeometryShapeType) -> Unit,
    onSelectColor: (Color) -> Unit,
    onSelectStrokeWidth: (Int) -> Unit,
    onToggleSubBar: (String) -> Unit,
    onAddAnnotationItem: (PageAnnotationItem) -> Unit,
    onEraseNear: (Float, Float) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleInkVisibility: () -> Unit,
    onClearPage: () -> Unit,
    onSetGrid: (GridOverlayType) -> Unit,
    onInsertBlankGraphSlide: () -> Unit,
    onUpdateInstruments: ((MathInstrumentState) -> MathInstrumentState) -> Unit,
    onUpdateHelpers: ((PresentationHelpersState) -> PresentationHelpersState) -> Unit,
    onToggleTimer: () -> Unit,
    onResetTimer: () -> Unit,
    onExportPng: () -> Unit,
    onExportPdf: () -> Unit,
    onExportToUsb: () -> Unit = {},
    onShareDoc: () -> Unit
) {
    BackHandler {
        when {
            viewer.showMiniCalculator -> onToggleMiniCalculator(false)
            viewer.scratchpadVisible -> onToggleScratchpad(false)
            viewer.helpers.blackScreen -> onUpdateHelpers { it.copy(blackScreen = false) }
            viewer.helpers.freezeScreen -> onUpdateHelpers { it.copy(freezeScreen = false) }
            viewer.toolbar.isExpanded -> onToggleAnnotationDock()
            else -> onBack()
        }
    }

    val totalPages = (viewer.totalPages + viewer.extraBlankPages).coerceAtLeast(1)
    val pageAnns = viewer.annotationsByPage[viewer.currentPage] ?: PageAnnotationState()

    var showJumpDialog by remember { mutableStateOf(false) }
    var showFilterMenu by remember { mutableStateOf(false) }
    var showThumbsDrawer by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
    var showGraphPlotter by remember { mutableStateOf(false) }
    var pendingTextPos by remember { mutableStateOf<NormPoint?>(null) }
    var panOffset by remember(viewer.currentPage) { mutableStateOf(Offset.Zero) }

    // Real Freeze Screen Bitmap Snapshot: locks the visible bitmap even if teacher navigates/prepares behind the scenes
    var frozenBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(viewer.helpers.freezeScreen) {
        if (viewer.helpers.freezeScreen) {
            val src = viewer.currentPageBitmap
            if (src != null && !src.isRecycled) {
                frozenBitmap = runCatching { src.copy(src.config ?: Bitmap.Config.ARGB_8888, false) }.getOrNull()
            }
        } else {
            val old = frozenBitmap
            frozenBitmap = null
            if (old != null && !old.isRecycled) old.recycle()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            val old = frozenBitmap
            frozenBitmap = null
            if (old != null && !old.isRecycled) old.recycle()
        }
    }

    LaunchedEffect(viewer.zoomScale) {
        if (viewer.zoomScale <= 1.01f) panOffset = Offset.Zero
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try { focusRequester.requestFocus() } catch (_: Exception) {}
    }

    // Auto-hide toolbar after configured timeout when not annotating
    LaunchedEffect(viewer.controlsVisible, viewer.toolbar.isExpanded, viewer.currentPage, autoHideSeconds) {
        if (viewer.controlsVisible && !viewer.toolbar.isExpanded && autoHideSeconds > 0) {
            delay(autoHideSeconds * 1000L)
            onSetControlsVisible(false)
        }
    }

    val colorFilter = remember(viewer.displayFilter, calibration) {
        buildCombinedColorFilter(viewer.displayFilter, calibration)
    }
    val colorMatrixVals = remember(viewer.displayFilter, calibration) {
        buildCombinedColorMatrixValues(viewer.displayFilter, calibration)
    }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextZoom = (viewer.zoomScale * zoomChange).coerceIn(1f, 5f)
        onSetZoom(nextZoom)
        if (nextZoom > 1.05f) {
            panOffset += panChange
        } else {
            panOffset = Offset.Zero
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070A0F))
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.PageDown, Key.VolumeDown -> {
                        onNextPage(); true
                    }
                    Key.PageUp, Key.VolumeUp -> {
                        onPrevPage(); true
                    }
                    Key.DirectionRight -> {
                        if (viewer.isRtlReading) onPrevPage() else onNextPage()
                        true
                    }
                    Key.DirectionLeft -> {
                        if (viewer.isRtlReading) onNextPage() else onPrevPage()
                        true
                    }
                    Key.DirectionUp -> {
                        if (viewer.zoomScale > 1f) { panOffset += Offset(0f, 60f); true } else { onZoomIn(); true }
                    }
                    Key.DirectionDown -> {
                        if (viewer.zoomScale > 1f) { panOffset += Offset(0f, -60f); true } else { onZoomOut(); true }
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        onToggleControls(); true
                    }
                    Key.Menu -> {
                        onToggleAnnotationDock(); true
                    }
                    else -> false
                }
            }
    ) {
        // 1. MAIN DOCUMENT CONTENT AREA
        when {
            viewer.errorMessage != null -> {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = StatusRed, modifier = Modifier.size(48.dp))
                    Text(viewer.errorMessage, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Button(onClick = onBack) { Text("العودة للرئيسية") }
                }
            }
            viewer.document?.type == DocumentType.TEXT -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 68.dp, bottom = 24.dp, start = 16.dp, end = 16.dp)
                        .verticalScroll(rememberScrollState())
                        .clickable { onToggleControls() }
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (viewer.displayFilter == DisplayFilter.DARK_INVERT) NavySurface else Color(0xFFF8FAFC),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = viewer.textContent ?: "",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (viewer.displayFilter == DisplayFilter.DARK_INVERT) TextPrimary else Color(0xFF0F172A),
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            }
            viewer.viewerMode == ViewerMode.CONTINUOUS_VERTICAL && viewer.document?.type == DocumentType.PDF -> {
                ContinuousPdfScrollView(
                    totalPages = viewer.totalPages,
                    pdfEngine = pdfEngine,
                    colorMatrixVals = colorMatrixVals,
                    keystone = keystone,
                    onPageVisible = { onJumpToPage(it) },
                    onTap = onToggleControls
                )
            }
            else -> {
                // Slide / Single Page Presentation View (supports PDF, Blank Graph Slide, and Images)
                val isBlankGraphSlide = viewer.currentPage >= viewer.totalPages
                val swipeModifier = if (viewer.toolbar.activeTool == AnnotationTool.NONE && viewer.zoomScale <= 1.05f) {
                    var totalDrag by remember { mutableStateOf(0f) }
                    Modifier.pointerInput(viewer.currentPage, totalPages, viewer.isRtlReading) {
                        detectHorizontalDragGestures(
                            onDragStart = { totalDrag = 0f },
                            onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                            onDragEnd = {
                                if (viewer.isRtlReading) {
                                    // Arabic RTL book: swipe right -> next page, swipe left -> previous page
                                    if (totalDrag > 70f) onNextPage()
                                    else if (totalDrag < -70f) onPrevPage()
                                } else {
                                    // English LTR book: swipe left -> next page, swipe right -> previous page
                                    if (totalDrag < -70f) onNextPage()
                                    else if (totalDrag > 70f) onPrevPage()
                                }
                            }
                        )
                    }
                } else Modifier

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (viewer.toolbar.activeTool == AnnotationTool.NONE) Modifier.transformable(transformState) else Modifier)
                        .then(swipeModifier),
                    contentAlignment = Alignment.Center
                ) {
                    val overscanH = maxWidth * (calibration.overscanPercent / 100f)
                    val overscanV = maxHeight * (calibration.overscanPercent / 100f)

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = overscanH, vertical = overscanV)
                            .graphicsLayer {
                                scaleX = viewer.zoomScale
                                scaleY = viewer.zoomScale
                                translationX = panOffset.x
                                translationY = panOffset.y
                                rotationZ = viewer.rotationDegrees.toFloat()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val activeBitmap = if (viewer.helpers.freezeScreen && frozenBitmap != null && !frozenBitmap!!.isRecycled) {
                            frozenBitmap
                        } else {
                            viewer.currentPageBitmap
                        }

                        if (isBlankGraphSlide && !viewer.helpers.freezeScreen) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val warp = KeystoneProjectionEngine.buildWarpMatrix(size.width, size.height, keystone)
                                drawIntoCanvas { c ->
                                    val native = c.nativeCanvas
                                    native.save()
                                    native.concat(warp)
                                    val bgPaint = Paint().apply {
                                        color = if (viewer.displayFilter == DisplayFilter.DARK_INVERT) 0xFF0F172A.toInt() else android.graphics.Color.WHITE
                                    }
                                    native.drawRect(12f, 12f, size.width - 12f, size.height - 12f, bgPaint)
                                    native.restore()
                                }
                            }
                        } else if (activeBitmap != null && !activeBitmap.isRecycled) {
                            val bmp = activeBitmap
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cw = size.width
                                val ch = size.height
                                val warp = KeystoneProjectionEngine.buildWarpMatrix(cw, ch, keystone)
                                val scale = if (viewer.fitMode == FitMode.FIT_WIDTH) {
                                    cw / bmp.width.coerceAtLeast(1)
                                } else {
                                    minOf(cw / bmp.width.coerceAtLeast(1), ch / bmp.height.coerceAtLeast(1))
                                }
                                val drawW = bmp.width * scale
                                val drawH = bmp.height * scale
                                val left = (cw - drawW) / 2f
                                val top = (ch - drawH) / 2f

                                drawIntoCanvas { c ->
                                    val native = c.nativeCanvas
                                    native.save()
                                    native.concat(warp)
                                    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                                    colorMatrixVals?.let { vals ->
                                        paint.colorFilter = android.graphics.ColorMatrixColorFilter(vals)
                                    }
                                    native.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), paint)
                                    native.restore()
                                }
                            }
                        } else if (viewer.isLoadingPage) {
                            CircularProgressIndicator(color = TvFocusCyan)
                        }

                        // Normalized Vector Annotation + Math Instruments + Teacher Helpers Overlay (Keystone-aware!)
                        AnnotationOverlayLayer(
                            pageAnnotations = pageAnns,
                            toolbar = viewer.toolbar,
                            instruments = viewer.instruments,
                            helpers = viewer.helpers,
                            pageBitmap = viewer.currentPageBitmap,
                            onAddItem = onAddAnnotationItem,
                            onEraseNear = onEraseNear,
                            onRequestTextStamp = { pt -> pendingTextPos = pt },
                            onUpdateInstruments = onUpdateInstruments,
                            onUpdateHelpers = onUpdateHelpers,
                            onTapPassive = onToggleControls,
                            keystone = keystone
                        )
                    }
                }
            }
        }

        // 2. CLASS COUNTDOWN TIMER PILL (when enabled)
        if (viewer.helpers.timerVisible) {
            val mins = viewer.helpers.timerRemainingSeconds / 60
            val secs = viewer.helpers.timerRemainingSeconds % 60
            Surface(
                onClick = onToggleTimer,
                shape = RoundedCornerShape(50),
                color = if (viewer.helpers.timerRemainingSeconds <= 30) StatusRed else NavySurface.copy(alpha = 0.92f),
                border = BorderStroke(1.5.dp, TvFocusCyan),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(top = 68.dp, start = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Timer, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text(
                        text = String.format("%02d:%02d", mins, secs),
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                        color = Color.White
                    )
                }
            }
        }

        // 3. TOP AUTO-HIDING PRESENTATION BAR
        AnimatedVisibility(
            visible = viewer.controlsVisible || viewer.toolbar.isExpanded,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                color = NavyBackground.copy(alpha = 0.90f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("viewer_back_btn")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = TextPrimary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = viewer.document?.effectiveTitle ?: "عارض الملفات",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val dirLabel = if (viewer.isRtlReading) "عربي ⟵" else "إنجليزي ⟶"
                            Text(
                                text = "صفحة ${viewer.currentPage + 1} من $totalPages · ${(viewer.zoomScale * 100).toInt()}% · $dirLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = TvFocusCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Projector Display Filters + Reading Direction + Slideshow Timer Dropdown
                        Box {
                            IconButton(onClick = { showFilterMenu = true }, modifier = Modifier.testTag("viewer_filter_btn")) {
                                Icon(Icons.Default.Contrast, contentDescription = "فلاتر عرض البروجكتور", tint = TextPrimary)
                            }
                            DropdownMenu(
                                expanded = showFilterMenu,
                                onDismissRequest = { showFilterMenu = false },
                                containerColor = NavySurfaceElevated
                            ) {
                                DisplayFilter.entries.forEach { f ->
                                    DropdownMenuItem(
                                        text = { Text(f.arabicLabel, color = TextPrimary) },
                                        leadingIcon = {
                                            if (viewer.displayFilter == f) Icon(Icons.Default.Check, contentDescription = null, tint = TvFocusCyan)
                                        },
                                        onClick = {
                                            onSetFilter(f)
                                            showFilterMenu = false
                                        }
                                    )
                                }
                                HorizontalDivider(color = NavyBorder)
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (viewer.isRtlReading) "اتجاه القراءة: عربي ⟵ (تبديل لإنجليزي ⟶)"
                                            else "اتجاه القراءة: إنجليزي ⟶ (تبديل لعربي ⟵)",
                                            color = TextPrimary
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Default.SwapHoriz, null, tint = TvFocusCyan) },
                                    onClick = {
                                        onToggleReadingDirection()
                                        showFilterMenu = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (viewer.viewerMode == ViewerMode.SLIDE_HORIZONTAL) "تبديل إلى: تمرير عمودي"
                                            else "تبديل إلى: شرائح أفقية",
                                            color = TextPrimary
                                        )
                                    },
                                    onClick = {
                                        onSetViewerMode(
                                            if (viewer.viewerMode == ViewerMode.SLIDE_HORIZONTAL) ViewerMode.CONTINUOUS_VERTICAL
                                            else ViewerMode.SLIDE_HORIZONTAL
                                        )
                                        showFilterMenu = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(if (viewer.fitMode == FitMode.FIT_PAGE) "ملاءمة العرض" else "ملاءمة الصفحة", color = TextPrimary)
                                    },
                                    onClick = {
                                        onSetFitMode(if (viewer.fitMode == FitMode.FIT_PAGE) FitMode.FIT_WIDTH else FitMode.FIT_PAGE)
                                        showFilterMenu = false
                                    }
                                )
                                HorizontalDivider(color = NavyBorder)
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (viewer.slideshowPlaying) "إيقاف العرض التلقائي (${viewer.slideshowIntervalSec}ث)"
                                            else "تشغيل العرض التلقائي (${viewer.slideshowIntervalSec}ث)",
                                            color = if (viewer.slideshowPlaying) StatusGreen else TextPrimary
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            if (viewer.slideshowPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                                            null,
                                            tint = if (viewer.slideshowPlaying) StatusGreen else BrandBlue
                                        )
                                    },
                                    onClick = {
                                        onToggleSlideshow()
                                        showFilterMenu = false
                                    }
                                )
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf(3, 5, 10, 15, 30).forEach { sec ->
                                        val sel = viewer.slideshowIntervalSec == sec
                                        Surface(
                                            onClick = { onSetSlideshowInterval(sec) },
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (sel) BrandBlue else NavySurface,
                                            border = BorderStroke(1.dp, if (sel) TvFocusCyan else NavyBorder),
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Text(
                                                "${sec}ث",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (sel) Color.White else TextSecondary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(color = NavyBorder)
                                DropdownMenuItem(
                                    text = { Text(if (viewer.helpers.freezeScreen) "إلغاء تجميد الشاشة" else "تجميد الشاشة (Freeze)", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.PausePresentation, null, tint = if (viewer.helpers.freezeScreen) StatusAmber else TextSecondary) },
                                    onClick = {
                                        onUpdateHelpers { it.copy(freezeScreen = !it.freezeScreen) }
                                        showFilterMenu = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("إعتام الشاشة (Blackout)", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.VisibilityOff, null, tint = TextSecondary) },
                                    onClick = {
                                        onUpdateHelpers { it.copy(blackScreen = true) }
                                        showFilterMenu = false
                                    }
                                )
                            }
                        }

                        // Live Collaborative PDF Sync Toggle
                        IconButton(onClick = onToggleLiveSync, modifier = Modifier.testTag("viewer_live_sync_btn")) {
                            Icon(
                                imageVector = Icons.Default.CastConnected,
                                contentDescription = "بث ومزامنة الشرح الحي",
                                tint = if (liveSync.isTeacherBroadcasting || liveSync.isProjectorReceivingSync) StatusGreen else TextPrimary
                            )
                        }

                        // Quick 4-Corner Keystone Calibration Button
                        IconButton(onClick = onOpenKeystone, modifier = Modifier.testTag("viewer_keystone_btn")) {
                            Icon(
                                imageVector = Icons.Default.CropFree,
                                contentDescription = "تصحيح الزوايا 4-Corner Keystone",
                                tint = if (!keystone.isIdentity) StatusGreen else TextPrimary
                            )
                        }

                        // Live Projector Brightness & Color Calibration Button
                        IconButton(onClick = onOpenCalibration, modifier = Modifier.testTag("viewer_calibration_btn")) {
                            Icon(Icons.Default.Tune, contentDescription = "معايرة الإضاءة والألوان", tint = TvFocusCyan)
                        }

                        IconButton(onClick = onRotate90) {
                            Icon(Icons.Default.RotateRight, contentDescription = "تدوير 90 درجة", tint = TextPrimary)
                        }
                        if (viewer.document?.type == DocumentType.PDF) {
                            IconButton(onClick = { showThumbsDrawer = !showThumbsDrawer }) {
                                Icon(Icons.Default.ViewModule, contentDescription = "مصغرات الصفحات", tint = TextPrimary)
                            }
                        }
                        // Named Page Bookmarks Drawer + Favorite Button
                        val currentPageBookmarked = viewer.bookmarks.any { it.pageIndex == viewer.currentPage }
                        IconButton(
                            onClick = { showBookmarksDialog = true },
                            modifier = Modifier.testTag("viewer_bookmarks_btn")
                        ) {
                            Icon(
                                if (currentPageBookmarked || viewer.bookmarks.isNotEmpty()) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                contentDescription = "علامات الصفحات والمفضلة",
                                tint = if (currentPageBookmarked) StatusAmber else if (viewer.bookmarks.isNotEmpty()) TvFocusCyan else TextPrimary
                            )
                        }
                        IconButton(onClick = onShareDoc) {
                            Icon(Icons.Default.Share, contentDescription = "مشاركة الملف", tint = TextPrimary)
                        }
                    }
                }
            }
        }

        // 4. BOTTOM CONTROLS OR COLLAPSIBLE ANNOTATION & MATH DOCK
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            // Optional Thumbnails Strip Drawer
            AnimatedVisibility(visible = showThumbsDrawer && viewer.document?.type == DocumentType.PDF) {
                Surface(
                    color = NavySurface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, NavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LazyRow(
                        contentPadding = PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items((0 until totalPages).toList()) { idx ->
                            val selected = idx == viewer.currentPage
                            PageThumbnailTile(
                                pageIndex = idx,
                                isBlankExtra = idx >= viewer.totalPages,
                                selected = selected,
                                pdfEngine = pdfEngine,
                                onClick = {
                                    onJumpToPage(idx)
                                    showThumbsDrawer = false
                                }
                            )
                        }
                    }
                }
            }

            if (viewer.toolbar.isExpanded) {
                CollapsibleAnnotationDock(
                    toolbar = viewer.toolbar,
                    instruments = viewer.instruments,
                    helpers = viewer.helpers,
                    currentGrid = pageAnns.gridOverlay,
                    canUndo = pageAnns.items.isNotEmpty(),
                    canRedo = pageAnns.redoStack.isNotEmpty(),
                    onSelectTool = onSelectTool,
                    onSelectShape = onSelectShape,
                    onSelectColor = onSelectColor,
                    onSelectStrokeWidth = onSelectStrokeWidth,
                    onToggleSubBar = onToggleSubBar,
                    onStampMathSymbol = { sym ->
                        onAddAnnotationItem(
                            TextStampAnnotation(
                                id = UUID.randomUUID().toString(),
                                text = sym,
                                position = NormPoint(0.5f, 0.48f),
                                colorArgb = viewer.toolbar.selectedColor.toArgb().toLong(),
                                fontSizeSp = 28f
                            )
                        )
                    },
                    onOpenGraphPlotter = { showGraphPlotter = true },
                    onToggleMiniCalculator = { onToggleMiniCalculator(null) },
                    onToggleScratchpad = { onToggleScratchpad(true) },
                    onUpdateInstruments = onUpdateInstruments,
                    onSelectGrid = onSetGrid,
                    onInsertBlankGraphSlide = onInsertBlankGraphSlide,
                    onUpdateHelpers = onUpdateHelpers,
                    onToggleTimer = onToggleTimer,
                    onResetTimer = onResetTimer,
                    onUndo = onUndo,
                    onRedo = onRedo,
                    onToggleInkVisibility = onToggleInkVisibility,
                    onClearPage = onClearPage,
                    onExportPng = onExportPng,
                    onExportPdf = onExportPdf,
                    onExportToUsb = onExportToUsb,
                    onCloseDock = onToggleAnnotationDock
                )
            } else {
                AnimatedVisibility(visible = viewer.controlsVisible, enter = fadeIn(), exit = fadeOut()) {
                    Surface(
                        color = NavyBackground.copy(alpha = 0.90f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Prev / Page Jump "X / Y" / Next
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    onClick = onPrevPage,
                                    enabled = viewer.currentPage > 0,
                                    modifier = Modifier.testTag("viewer_prev_btn")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "الصفحة السابقة", tint = TextPrimary)
                                }
                                Surface(
                                    onClick = { showJumpDialog = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = NavySurface,
                                    border = BorderStroke(1.dp, NavyBorder),
                                    modifier = Modifier.testTag("viewer_page_jump_btn")
                                ) {
                                    Text(
                                        text = "${viewer.currentPage + 1} / $totalPages",
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                                IconButton(
                                    onClick = onNextPage,
                                    enabled = viewer.currentPage < totalPages - 1,
                                    modifier = Modifier.testTag("viewer_next_btn")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "الصفحة التالية", tint = TextPrimary)
                                }
                            }

                            // Zoom - / +
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = onZoomOut) {
                                    Icon(Icons.Default.ZoomOut, contentDescription = "تصغير", tint = TextPrimary)
                                }
                                IconButton(onClick = onZoomIn) {
                                    Icon(Icons.Default.ZoomIn, contentDescription = "تكبير", tint = TextPrimary)
                                }
                            }

                            // SINGLE COLLAPSIBLE TOGGLE: "أدوات الشرح والرياضيات"
                            Button(
                                onClick = onToggleAnnotationDock,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                modifier = Modifier.testTag("toggle_annotation_math_dock_btn")
                            ) {
                                Icon(Icons.Default.Draw, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("أدوات الشرح والرياضيات", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        // 5. FREEZE SCREEN INDICATOR PILL (clickable to unfreeze immediately)
        if (viewer.helpers.freezeScreen) {
            Surface(
                onClick = { onUpdateHelpers { it.copy(freezeScreen = false) } },
                shape = RoundedCornerShape(50),
                color = StatusAmber.copy(alpha = 0.94f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp)
                    .testTag("freeze_active_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.PausePresentation, contentDescription = null, tint = NavyBackground, modifier = Modifier.size(18.dp))
                    Text(
                        text = "الشاشة مجمّدة — اضغط لإلغاء التجميد",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = NavyBackground
                    )
                }
            }
        }

        // 6. FLOATING MINI SCIENTIFIC CALCULATOR OVERLAY
        if (viewer.showMiniCalculator) {
            MiniCalculatorOverlay(
                onStampResult = { resultText ->
                    onAddAnnotationItem(
                        TextStampAnnotation(
                            id = UUID.randomUUID().toString(),
                            text = resultText,
                            position = NormPoint(0.5f, 0.45f),
                            colorArgb = viewer.toolbar.selectedColor.toArgb().toLong(),
                            fontSizeSp = 24f
                        )
                    )
                },
                onClose = { onToggleMiniCalculator(false) },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 14.dp, bottom = 80.dp)
            )
        }

        // 7. QUICK SCRATCHPAD SHEET OVERLAY (1-tap back to exact PDF page!)
        if (viewer.scratchpadVisible) {
            ScratchpadOverlay(
                style = viewer.scratchpadStyle,
                onSelectStyle = onSetScratchpadStyle,
                onCloseToPdf = { onToggleScratchpad(false) }
            )
        }

        // 8. BLACK SCREEN CURTAIN OVERLAY
        if (viewer.helpers.blackScreen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { onUpdateHelpers { it.copy(blackScreen = false) } },
                contentAlignment = Alignment.Center
            ) {
                Text("شاشة سوداء (اضغط للعودة للعرض)", color = Color(0xFF475569), style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    // Named Page Bookmarks Drawer Dialog
    if (showBookmarksDialog) {
        val existingNote = viewer.bookmarks.firstOrNull { it.pageIndex == viewer.currentPage }?.note ?: ""
        var noteInput by remember(viewer.currentPage, existingNote) { mutableStateOf(existingNote) }
        AlertDialog(
            onDismissRequest = { showBookmarksDialog = false },
            containerColor = NavySurfaceElevated,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("علامات الصفحات", color = TextPrimary)
                    TextButton(onClick = onToggleBookmark) {
                        Icon(
                            if (viewer.document?.isBookmarked == true) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = null,
                            tint = StatusAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (viewer.document?.isBookmarked == true) "ملف مفضل" else "تفضيل الملف",
                            color = StatusAmber
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = { Text("ملاحظة لصفحة ${viewer.currentPage + 1} (مثال: تمرين مهم)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onAddPageBookmark(
                                viewer.currentPage,
                                noteInput.ifBlank { "صفحة ${viewer.currentPage + 1}" }
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("حفظ علامة للصفحة ${viewer.currentPage + 1}")
                    }

                    HorizontalDivider(color = NavyBorder)
                    if (viewer.bookmarks.isEmpty()) {
                        Text("لا توجد علامات محفوظة في هذا الملف بعد.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            viewer.bookmarks.forEach { bm ->
                                Surface(
                                    onClick = {
                                        onJumpToPage(bm.pageIndex)
                                        showBookmarksDialog = false
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = NavySurface,
                                    border = BorderStroke(1.dp, if (bm.pageIndex == viewer.currentPage) TvFocusCyan else NavyBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "صفحة ${bm.pageIndex + 1}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TvFocusCyan
                                            )
                                            if (bm.note.isNotBlank()) {
                                                Text(
                                                    bm.note,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        IconButton(onClick = { onRemovePageBookmark(bm.pageIndex) }) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف العلامة", tint = BrandRed, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBookmarksDialog = false }) { Text("إغلاق") }
            }
        )
    }

    // Page Jump Dialog
    if (showJumpDialog) {
        var pageText by remember { mutableStateOf("${viewer.currentPage + 1}") }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            containerColor = NavySurface,
            title = { Text("الانتقال إلى صفحة", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = pageText,
                    onValueChange = { pageText = it.filter(Char::isDigit) },
                    label = { Text("رقم الصفحة (1 - $totalPages)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    val target = (pageText.toIntOrNull() ?: 1) - 1
                    onJumpToPage(target)
                    showJumpDialog = false
                }) { Text("انتقال") }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text("إلغاء") }
            }
        )
    }

    // Text / Math Stamp Input Dialog
    pendingTextPos?.let { pos ->
        var stampText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingTextPos = null },
            containerColor = NavySurface,
            title = { Text("إضافة نص أو معادلة فوق الصفحة", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = stampText,
                    onValueChange = { stampText = it },
                    label = { Text("اكتب النص أو المعادلة (مثال: x² + y² = r²)") },
                    singleLine = false
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (stampText.isNotBlank()) {
                        onAddAnnotationItem(
                            TextStampAnnotation(
                                id = UUID.randomUUID().toString(),
                                text = stampText.trim(),
                                position = pos,
                                colorArgb = viewer.toolbar.selectedColor.toArgb().toLong()
                            )
                        )
                    }
                    pendingTextPos = null
                }) { Text("تثبيت") }
            },
            dismissButton = {
                TextButton(onClick = { pendingTextPos = null }) { Text("إلغاء") }
            }
        )
    }

    // Interactive Function Graph Plotter Dialog
    if (showGraphPlotter) {
        GraphPlotterDialog(
            canStampOnPage = true,
            onStampOnPage = onAddAnnotationItem,
            onDismiss = { showGraphPlotter = false }
        )
    }
}

@Composable
private fun ContinuousPdfScrollView(
    totalPages: Int,
    pdfEngine: LowRamPdfEngine,
    colorMatrixVals: FloatArray?,
    keystone: KeystoneState,
    onPageVisible: (Int) -> Unit,
    onTap: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .clickable { onTap() },
        contentPadding = PaddingValues(top = 68.dp, bottom = 72.dp, start = 10.dp, end = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items((0 until totalPages).toList(), key = { it }) { pageIdx ->
            var bmp by remember(pageIdx) { mutableStateOf(pdfEngine.getCachedPage(pageIdx)) }
            LaunchedEffect(pageIdx) {
                onPageVisible(pageIdx)
                if (bmp == null) {
                    bmp = pdfEngine.renderPage(pageIdx)
                }
            }
            val currentBmp = bmp
            val aspect = if (currentBmp != null && !currentBmp.isRecycled && currentBmp.height > 0) {
                (currentBmp.width.toFloat() / currentBmp.height.toFloat()).coerceIn(0.45f, 2.2f)
            } else 0.72f

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (keystone.isIdentity) Color.White else Color.Black,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
            ) {
                if (currentBmp != null && !currentBmp.isRecycled) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cw = size.width
                        val ch = size.height
                        val warp = KeystoneProjectionEngine.buildWarpMatrix(cw, ch, keystone)
                        drawIntoCanvas { c ->
                            val native = c.nativeCanvas
                            native.save()
                            native.concat(warp)
                            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                            colorMatrixVals?.let { vals ->
                                paint.colorFilter = android.graphics.ColorMatrixColorFilter(vals)
                            }
                            native.drawBitmap(currentBmp, null, RectF(0f, 0f, cw, ch), paint)
                            native.restore()
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = BrandBlue)
                    }
                }
            }
        }
    }
}

@Composable
private fun PageThumbnailTile(
    pageIndex: Int,
    isBlankExtra: Boolean,
    selected: Boolean,
    pdfEngine: LowRamPdfEngine,
    onClick: () -> Unit
) {
    var thumb by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pageIndex, isBlankExtra) {
        if (!isBlankExtra) {
            thumb = pdfEngine.renderPage(pageIndex, targetWidthPx = 180, isThumbnail = true)
        }
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (isBlankExtra) NavySurfaceElevated else Color.White,
        border = BorderStroke(if (selected) 2.5.dp else 1.dp, if (selected) TvFocusCyan else NavyBorder),
        modifier = Modifier.size(width = 86.dp, height = 66.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (thumb != null && !thumb!!.isRecycled) {
                Image(
                    bitmap = thumb!!.asImageBitmap(),
                    contentDescription = "مصغرة صفحة ${pageIndex + 1}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = if (isBlankExtra) "بيانية" else "${pageIndex + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isBlankExtra) TvFocusCyan else Color.DarkGray
                )
            }
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(topStart = 6.dp),
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Text(
                    text = "${pageIndex + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
    }
}

