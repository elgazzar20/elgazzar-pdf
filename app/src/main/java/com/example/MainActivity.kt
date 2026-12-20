package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.CrashLogger
import com.example.core.DeviceProfileDetector
import com.example.data.AppScreen
import com.example.network.ScreenCastService
import com.example.ui.MainViewModel
import com.example.ui.screens.*
import com.example.ui.theme.NavySurfaceElevated
import com.example.ui.theme.PdfProTheme
import com.example.ui.theme.TextPrimary
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLogger.install(this)

        // Automatic Phone vs Projector/TV orientation lock — ZERO manual mode picker!
        val profile = DeviceProfileDetector.detect(this)
        requestedOrientation = if (profile.isProjectorOrTv) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }

        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }
            val ctx = LocalContext.current
            val lifecycleOwner = LocalLifecycleOwner.current

            var selectedImagesForPdf by remember { mutableStateOf<List<Uri>>(emptyList()) }
            var pendingCastParams by remember { mutableStateOf<CastStartParams?>(null) }
            var pendingSendTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
            var cameraPhotoUri by remember { mutableStateOf<Uri?>(null) }
            var showQrScannerDialog by remember { mutableStateOf(false) }
            var pendingQrCameraOpen by remember { mutableStateOf(false) }

            // Auto-refresh device PDFs, USB drives & permissions whenever user returns to app
            DisposableEffect(lifecycleOwner) {
                val obs = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        viewModel.onAppResumed()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }

            // Live App Window Brightness synchronized with Projector Calibration
            LaunchedEffect(state.calibration.windowBrightness) {
                val lp = window.attributes
                lp.screenBrightness = if (state.calibration.windowBrightness < 0f) {
                    WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                } else {
                    state.calibration.windowBrightness.coerceIn(0.08f, 1.0f)
                }
                window.attributes = lp
            }

            // Zero-permission Document Picker (PDF / Images / TXT / Office)
            val openDocumentLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                uri?.let {
                    try {
                        contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: Exception) {
                    }
                    viewModel.openDocumentFromUri(it, sourceLabel = "استيراد")
                }
            }

            // File Picker for 1-Tap "إرسال ملف إلى البروجكتور"
            val sendFilePickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                val target = pendingSendTarget
                pendingSendTarget = null
                if (uri != null && target != null) {
                    viewModel.sendUriFileToProjector(uri, target.first, target.second)
                }
            }

            // Zero-permission Android Photo Picker (Single Image)
            val pickSingleImageLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickVisualMedia()
            ) { uri ->
                uri?.let { viewModel.openDocumentFromUri(it, sourceLabel = "معرض الصور") }
            }

            // Zero-permission Android Photo Picker (Wall Photo for Camera Auto-Keystone)
            val pickWallPhotoLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickVisualMedia()
            ) { uri ->
                uri?.let { viewModel.analyzeWallPhotoForKeystone(it) }
            }

            // Zero-permission Android Photo Picker (Multiple Images -> PDF)
            val pickMultiImageLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickMultipleVisualMedia(30)
            ) { uris ->
                if (uris.isNotEmpty()) {
                    selectedImagesForPdf = selectedImagesForPdf + uris
                }
            }

            // SAF Folder Tree Launcher (USB or Device Folders)
            val usbTreeLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { res ->
                val treeUri = res.data?.data
                if (res.resultCode == Activity.RESULT_OK && treeUri != null) {
                    viewModel.onUsbTreeGranted(treeUri)
                }
            }

            // Runtime Legacy Storage Permission (Android 7-10 / HY300A Android 9)
            val legacyStoragePermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                viewModel.refreshPermissions()
                if (granted) viewModel.refreshDevicePdfs()
            }

            // Runtime Notification Permission (Android 13+)
            val notifPermissionOnlyLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) {
                viewModel.refreshPermissions()
            }

            // Camera Capture for Phone Camera-Assisted Auto-Keystone
            val takeWallPhotoLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.TakePicture()
            ) { success ->
                val uri = cameraPhotoUri
                if (success && uri != null) {
                    viewModel.analyzeWallPhotoForKeystone(uri)
                }
            }

            val launchWallPhotoCapture = {
                try {
                    val photoFile = File(ctx.cacheDir, "keystone_wall_${System.currentTimeMillis()}.jpg")
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", photoFile)
                    cameraPhotoUri = uri
                    takeWallPhotoLauncher.launch(uri)
                } catch (_: Exception) {
                    viewModel.showToast("تعذر فتح الكاميرا — يمكنك اختيار صورة من المعرض")
                }
            }

            val cameraPermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                viewModel.refreshPermissions()
                if (granted && pendingQrCameraOpen) {
                    pendingQrCameraOpen = false
                    showQrScannerDialog = true
                } else if (granted && state.showCameraKeystoneDialog) {
                    launchWallPhotoCapture()
                } else {
                    pendingQrCameraOpen = false
                }
            }

            // MediaProjection Launcher for Live Screen Mirroring
            val mediaProjectionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { res ->
                val params = pendingCastParams
                pendingCastParams = null
                if (res.resultCode == Activity.RESULT_OK && res.data != null && params != null) {
                    ScreenCastService.start(
                        context = ctx,
                        resultCode = res.resultCode,
                        data = res.data!!,
                        targetIp = params.targetIp,
                        pin = params.pin,
                        heightPx = params.heightPx,
                        fps = params.fps
                    )
                    viewModel.showToast("بدأ بث شاشة الهاتف إلى البروجكتور")
                } else {
                    viewModel.showToast("تم إلغاء إذن بث الشاشة")
                }
            }

            val notifAndCastLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { _ ->
                viewModel.refreshPermissions()
                val mpm = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
            }

            val requestStoragePermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${ctx.packageName}")
                        )
                        ctx.startActivity(intent)
                    } catch (_: Exception) {
                        try {
                            ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        } catch (_: Exception) {
                            viewModel.showToast("يرجى منح صلاحية الوصول للملفات من إعدادات الجهاز")
                        }
                    }
                } else {
                    legacyStoragePermLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
            }

            val requestWriteSettingsPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    try {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:${ctx.packageName}")
                        )
                        ctx.startActivity(intent)
                    } catch (_: Exception) {
                        viewModel.showToast("تعذر فتح صفحة إذن تعديل الإعدادات")
                    }
                }
            }

            val launchImportPicker = {
                openDocumentLauncher.launch(
                    arrayOf(
                        "application/pdf",
                        "image/*",
                        "text/plain",
                        "text/markdown",
                        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                    )
                )
            }

            val launchSingleImagePicker = {
                pickSingleImageLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }

            LaunchedEffect(state.toastMessage) {
                val msg = state.toastMessage ?: return@LaunchedEffect
                snackbarHostState.showSnackbar(msg)
                viewModel.consumeToast()
            }

            PdfProTheme(
                deviceProfile = state.deviceProfile,
                forceLtr = state.preferences.forceLtr
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (state.currentScreen) {
                        AppScreen.HOME -> {
                            HomeScreen(
                                state = state,
                                thumbnailCache = viewModel.thumbnailCache,
                                onNavigate = { viewModel.navigateTo(it) },
                                onImportFile = launchImportPicker,
                                onOpenDocument = { viewModel.openRecentDocument(it) },
                                onToggleBookmark = { viewModel.toggleBookmark(it) },
                                onSearchChange = { viewModel.setSearchQuery(it) },
                                onToggleSearch = { viewModel.toggleSearchActive() },
                                onSelectFilter = { viewModel.selectLibraryFilter(it) },
                                onSelectCollection = { viewModel.selectCollection(it) },
                                onCreateCollection = { viewModel.createCollection(it) },
                                onSelectSortMode = { viewModel.setLibrarySortMode(it) },
                                onSendDocToProjector = { viewModel.sendDocumentQuickToProjector(it) },
                                onShareDoc = { viewModel.shareDocumentExternally(it) },
                                onToggleDocTag = { doc, tag -> viewModel.toggleDocumentTag(doc, tag) },
                                onRenameDocLabel = { doc, label -> viewModel.renameDocumentDisplayLabel(doc, label) },
                                onDeleteDoc = { viewModel.deleteLocalDocument(it) },
                                onRequestStoragePermission = requestStoragePermission,
                                onOpenUsbDirect = { viewModel.navigateTo(AppScreen.USB_EXPLORER) },
                                onDismissUsbBanner = { viewModel.dismissUsbBanner() }
                            )
                        }

                        AppScreen.CAST_SHARE -> {
                            CastAndShareScreen(
                                state = state,
                                onNavigate = { viewModel.navigateTo(it) },
                                onBack = { viewModel.navigateBack() },
                                onAutoDiscoverProjector = { viewModel.autoDiscoverProjector() },
                                onConnectDiscoveredPeer = { viewModel.connectDiscoveredPeer(it) },
                                onStartLivePdfSync = { ip, pin ->
                                    val doc = state.viewer.document
                                        ?: state.recentDocuments.firstOrNull { it.localPath != null }
                                        ?: state.devicePdfs.firstOrNull { it.localPath != null }
                                    if (doc != null) {
                                        viewModel.startLivePdfSyncDeck(ip, pin, doc)
                                    } else {
                                        viewModel.showToast("افتح ملف PDF أولاً للبدء في العرض والمزامنة")
                                        viewModel.navigateTo(AppScreen.HOME)
                                    }
                                },
                                onStopLivePdfSync = { viewModel.stopLivePdfSync() },
                                onStartScreenCast = { ip, pin ->
                                    if (ip.isBlank()) {
                                        viewModel.showToast("اضغط اتصال وبث تلقائي للعثور على البروجكتور أولاً")
                                    } else {
                                        pendingCastParams = CastStartParams(ip, pin, heightPx = 720, fps = 24)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                        ) {
                                            notifAndCastLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            val mpm = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                            mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
                                        }
                                    }
                                },
                                onStopScreenCast = { ScreenCastService.stop(ctx) },
                                onSendFileToProjector = { ip, pin ->
                                    pendingSendTarget = ip to pin
                                    sendFilePickerLauncher.launch(arrayOf("*/*"))
                                },
                                onSendRemoteAction = { ip, pin, action, x, y ->
                                    viewModel.sendRemoteAction(ip, pin, action, x, y)
                                },
                                onOpenWifiDirectSettings = {
                                    try {
                                        ctx.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    } catch (_: Exception) {
                                        try {
                                            ctx.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        } catch (_: Exception) {
                                            viewModel.showToast("تعذر فتح إعدادات البث بالنظام")
                                        }
                                    }
                                },
                                onStartWifiDirectP2p = {
                                    viewModel.transportManager.wirelessDirect.startWifiDirectGroupOrDiscover()
                                    viewModel.showToast("بدأ تشغيل Wi-Fi Direct المباشر")
                                },
                                onScanProjectorQr = {
                                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                        showQrScannerDialog = true
                                    } else {
                                        pendingQrCameraOpen = true
                                        cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                onInstallReceivedApk = { viewModel.installPendingReceivedApk() },
                                onOpenCastReceiverFullscreen = { viewModel.navigateTo(AppScreen.CAST_RECEIVER_FULLSCREEN) }
                            )
                        }

                        AppScreen.TOOLS -> {
                            ToolsHubScreen(
                                state = state,
                                onNavigate = { viewModel.navigateTo(it) },
                                onOpenMergePdf = { viewModel.setShowMergePdfDialog(true) },
                                onOpenSplitPdf = { viewModel.setShowSplitPdfDialog(true) },
                                onOpenCompressPdf = { viewModel.setShowCompressPdfDialog(true) },
                                onOpenPageManager = { viewModel.setShowPageManagerDialog(true) },
                                onOpenImagesToPdf = { viewModel.setShowImagesToPdfDialog(true) },
                                onOpenGraphPlotter = { viewModel.setShowGraphPlotterStandalone(true) },
                                onOpenFolderBrowser = {
                                    val intent = viewModel.usbExplorer.buildOpenDocumentTreeIntentForVolume(null)
                                    usbTreeLauncher.launch(intent)
                                    viewModel.navigateTo(AppScreen.USB_EXPLORER)
                                },
                                onImportImageGallery = launchSingleImagePicker,
                                onOpenKeystoneOverlay = { viewModel.navigateTo(AppScreen.KEYSTONE_CALIBRATION) },
                                onBack = { viewModel.navigateBack() }
                            )
                        }

                        AppScreen.PROJECTOR -> {
                            ProjectorControlScreen(
                                state = state,
                                onNavigate = { viewModel.navigateTo(it) },
                                onBack = { viewModel.navigateBack() },
                                onOpenFullKeystoneOverlay = { viewModel.navigateTo(AppScreen.KEYSTONE_CALIBRATION) },
                                onUpdateKeystone = { viewModel.updateKeystone(it) },
                                onResetKeystone = { viewModel.resetKeystone() },
                                onLoadRoomPreset = { viewModel.loadRoomPreset(it) },
                                onSaveRoomPreset = { viewModel.saveRoomPreset(it) },
                                onToggleGravityKeystone = { viewModel.toggleGravityKeystone(it) },
                                onOpenCameraAutoKeystone = { viewModel.setShowCameraKeystoneDialog(true) },
                                onPushKeystoneToProjector = { viewModel.pushKeystoneToProjector() },
                                onUpdateCalibration = { viewModel.updateCalibration(it) },
                                onRequestStoragePermission = requestStoragePermission,
                                onRequestWriteSettingsPermission = requestWriteSettingsPermission,
                                onRequestNotificationsPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermissionOnlyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onRequestCameraPermission = {
                                    cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                },
                                onOpenUsbScreen = { viewModel.navigateTo(AppScreen.USB_EXPLORER) },
                                onUpdatePrefs = { newPrefs -> viewModel.updatePreferences { newPrefs } },
                                onClearCache = { viewModel.clearCache() },
                                onClearUsbTempCache = { viewModel.clearUsbTempCache() },
                                onPairAdb = { h, p, code -> viewModel.pairAdbWireless(h, p, code) },
                                onConnectAdb = { h, p -> viewModel.connectAdbBridge(h, p) },
                                onRunHardwareProbe = { viewModel.runProjectorHardwareProbe() },
                                onOpenVendorKeystone = { viewModel.openVendorKeystoneViaBridge() },
                                onStepFocus = { nearer -> viewModel.stepMotorizedFocusViaBridge(nearer) },
                                onSetHardwareBrightness = { pct -> viewModel.setProjectorHardwareBrightnessViaBridge(pct) },
                                onToast = { viewModel.showToast(it) }
                            )
                        }

                        AppScreen.VIEWER -> {
                            DocumentViewerScreen(
                                viewer = state.viewer,
                                calibration = state.calibration,
                                keystone = state.keystone,
                                liveSync = state.liveSync,
                                autoHideSeconds = state.preferences.autoHideToolbarSeconds,
                                pdfEngine = viewModel.pdfEngine,
                                onOpenCalibration = { viewModel.setShowCalibrationDialog(true) },
                                onOpenKeystone = { viewModel.navigateTo(AppScreen.KEYSTONE_CALIBRATION) },
                                onToggleLiveSync = { viewModel.toggleLivePdfSyncInViewer() },
                                onBack = { viewModel.navigateBack() },
                                onPrevPage = { viewModel.prevPage() },
                                onNextPage = { viewModel.nextPage() },
                                onJumpToPage = { viewModel.goToPage(it) },
                                onSetZoom = { viewModel.setZoom(it) },
                                onZoomIn = { viewModel.zoomIn() },
                                onZoomOut = { viewModel.zoomOut() },
                                onRotate90 = { viewModel.rotate90() },
                                onSetFilter = { viewModel.setDisplayFilter(it) },
                                onSetViewerMode = { viewModel.setViewerMode(it) },
                                onSetFitMode = { viewModel.setFitMode(it) },
                                onToggleControls = { viewModel.toggleControlsVisible() },
                                onSetControlsVisible = { viewModel.setControlsVisible(it) },
                                onToggleSlideshow = { viewModel.toggleSlideshow() },
                                onSetSlideshowInterval = { viewModel.setSlideshowInterval(it) },
                                onToggleReadingDirection = { viewModel.toggleReadingDirection() },
                                onAddPageBookmark = { idx, note -> viewModel.addOrUpdatePageBookmark(idx, note) },
                                onRemovePageBookmark = { idx -> viewModel.removePageBookmark(idx) },
                                onToggleScratchpad = { viewModel.toggleScratchpad(it) },
                                onSetScratchpadStyle = { viewModel.setScratchpadStyle(it) },
                                onToggleMiniCalculator = { viewModel.toggleMiniCalculator(it) },
                                onToggleBookmark = { state.viewer.document?.id?.let(viewModel::toggleBookmark) },
                                onToggleAnnotationDock = { viewModel.toggleAnnotationDock() },
                                onSelectTool = { viewModel.selectAnnotationTool(it) },
                                onSelectShape = { viewModel.selectShape(it) },
                                onSelectColor = { viewModel.selectInkColor(it) },
                                onSelectStrokeWidth = { viewModel.selectStrokeWidth(it) },
                                onToggleSubBar = { viewModel.toggleSubBar(it) },
                                onAddAnnotationItem = { viewModel.addAnnotationItem(it) },
                                onEraseNear = { x, y -> viewModel.eraseNear(x, y) },
                                onUndo = { viewModel.undoAnnotation() },
                                onRedo = { viewModel.redoAnnotation() },
                                onToggleInkVisibility = { viewModel.toggleInkVisibility() },
                                onClearPage = { viewModel.clearCurrentPageAnnotations() },
                                onSetGrid = { viewModel.setPageGrid(it) },
                                onInsertBlankGraphSlide = { viewModel.insertBlankGraphSlide() },
                                onUpdateInstruments = { viewModel.updateInstruments(it) },
                                onUpdateHelpers = { viewModel.updateHelpers(it) },
                                onToggleTimer = { viewModel.toggleClassTimer() },
                                onResetTimer = { viewModel.resetClassTimer(300) },
                                onExportPng = { viewModel.exportCurrentPagePng() },
                                onExportPdf = { viewModel.exportFlattenedPdf() },
                                onExportToUsb = { viewModel.exportAnnotatedPdfToUsb() },
                                onShareDoc = { state.viewer.document?.let(viewModel::shareDocumentExternally) },
                                onRunTextSearch = { q -> viewModel.searchInCurrentPdf(q) }
                            )
                        }

                        AppScreen.USB_EXPLORER -> {
                            UsbExplorerScreen(
                                state = state,
                                onNavigate = { viewModel.navigateTo(it) },
                                onBack = { viewModel.navigateBack() },
                                onRefresh = { viewModel.refreshUsbDevices() },
                                onRequestRawUsbPermission = { viewModel.requestRawUsbPermission(it) },
                                onRequestSafTree = { uuid ->
                                    runCatching {
                                        val intent = viewModel.usbExplorer.buildOpenDocumentTreeIntentForVolume(uuid)
                                        usbTreeLauncher.launch(intent)
                                    }.onFailure {
                                        viewModel.showToast("البروجكتور لا يدعم متصفح ملفات النظام — اضغط على زر (فتح) أو (السماح) للقراءة المباشرة")
                                    }
                                },
                                onBrowseVolume = { viewModel.browseDirectVolume(it) },
                                onOpenEntry = { viewModel.openUsbEntry(it) },
                                onCopyEntryToInternal = { viewModel.copyUsbEntryToInternal(it) },
                                onNavigateUp = { viewModel.navigateUsbUp() },
                                onSafeEject = { viewModel.safeEjectUsbDrives() }
                            )
                        }

                        AppScreen.CAST_RECEIVER_FULLSCREEN -> {
                            CastReceiverFullscreenScreen(
                                state = state,
                                h264Receiver = viewModel.h264Receiver,
                                onExit = { viewModel.navigateBack() }
                            )
                        }

                        AppScreen.KEYSTONE_CALIBRATION -> {
                            KeystoneCalibrationOverlayScreen(
                                keystone = state.keystone,
                                onUpdateKeystone = { viewModel.updateKeystone(it) },
                                onResetKeystone = { viewModel.resetKeystone() },
                                onDone = { viewModel.navigateBack() }
                            )
                        }
                    }

                    // Global Modal Dialogs
                    if (state.showGraphPlotterStandalone) {
                        GraphPlotterDialog(
                            canStampOnPage = false,
                            onStampOnPage = {},
                            onDismiss = { viewModel.setShowGraphPlotterStandalone(false) }
                        )
                    }

                    if (state.showImagesToPdfDialog) {
                        ImagesToPdfDialog(
                            selectedUris = selectedImagesForPdf,
                            onPickImages = {
                                pickMultiImageLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onReorderImages = { selectedImagesForPdf = it },
                            onClearSelection = { selectedImagesForPdf = emptyList() },
                            onCreatePdf = { title, landscape, marginPx, fillPage ->
                                viewModel.convertImagesToPdfAdvanced(selectedImagesForPdf, title, landscape, marginPx, fillPage)
                                selectedImagesForPdf = emptyList()
                            },
                            onDismiss = { viewModel.setShowImagesToPdfDialog(false) }
                        )
                    }

                    val allAvailablePdfs = remember(state.recentDocuments, state.devicePdfs) {
                        (state.recentDocuments + state.devicePdfs).distinctBy { it.localPath ?: it.uriString }
                    }

                    if (state.showMergePdfDialog) {
                        MergePdfDialog(
                            pdfDocs = allAvailablePdfs,
                            isBusy = state.isPdfUtilityBusy,
                            progress = state.pdfUtilityProgress,
                            onCancel = { viewModel.cancelPdfUtility() },
                            onPickExtraPdf = launchImportPicker,
                            onMerge = { docs, title -> viewModel.mergePdfDocuments(docs, title) },
                            onDismiss = { viewModel.setShowMergePdfDialog(false) }
                        )
                    }

                    if (state.showSplitPdfDialog) {
                        SplitPdfDialog(
                            pdfDocs = allAvailablePdfs,
                            isBusy = state.isPdfUtilityBusy,
                            progress = state.pdfUtilityProgress,
                            onCancel = { viewModel.cancelPdfUtility() },
                            onSplit = { doc, range, title -> viewModel.splitPdfDocument(doc, range, title) },
                            onDismiss = { viewModel.setShowSplitPdfDialog(false) }
                        )
                    }

                    if (state.showCompressPdfDialog) {
                        CompressPdfDialog(
                            pdfDocs = allAvailablePdfs,
                            isBusy = state.isPdfUtilityBusy,
                            progress = state.pdfUtilityProgress,
                            onCancel = { viewModel.cancelPdfUtility() },
                            onCompress = { doc, preset, title -> viewModel.compressPdfDocument(doc, preset, title) },
                            onDismiss = { viewModel.setShowCompressPdfDialog(false) }
                        )
                    }

                    if (state.showPageManagerDialog) {
                        PdfPageManagerDialog(
                            pdfDocs = allAvailablePdfs,
                            isBusy = state.isPdfUtilityBusy,
                            progress = state.pdfUtilityProgress,
                            onCancel = { viewModel.cancelPdfUtility() },
                            onSaveReorderedPdf = { doc, order, title -> viewModel.applyPdfPageManager(doc, order, title) },
                            onExtractPagePng = { doc, idx -> viewModel.extractPdfPageAsPng(doc, idx) },
                            onDismiss = { viewModel.setShowPageManagerDialog(false) }
                        )
                    }

                    state.pdfUtilityOutcome?.let { outcome ->
                        PdfUtilityOutcomeDialog(
                            outcome = outcome,
                            onOpenNow = {
                                viewModel.dismissPdfUtilityOutcome()
                                viewModel.openRecentDocument(outcome.document)
                            },
                            onSendToProjector = {
                                viewModel.dismissPdfUtilityOutcome()
                                viewModel.sendDocumentQuickToProjector(outcome.document)
                            },
                            onDismiss = { viewModel.dismissPdfUtilityOutcome() }
                        )
                    }

                    if (state.showCalibrationDialog) {
                        CalibrationModalDialog(
                            calibration = state.calibration,
                            onUpdateCalibration = { viewModel.updateCalibration(it) },
                            onToast = { viewModel.showToast(it) },
                            onDismiss = { viewModel.setShowCalibrationDialog(false) }
                        )
                    }

                    if (showQrScannerDialog) {
                        QrScannerDialog(
                            onQrParsed = { parsed ->
                                showQrScannerDialog = false
                                viewModel.connectFromQr(parsed.ip, parsed.port, parsed.pin)
                            },
                            onDismiss = { showQrScannerDialog = false }
                        )
                    }

                    if (state.showCameraKeystoneDialog) {
                        CameraKeystoneDialog(
                            detectedQuad = state.detectedWallQuad,
                            isAnalyzing = state.cameraKeystoneAnalyzing,
                            hasConnectedProjector = state.network.discoveredPeers.isNotEmpty(),
                            currentKeystone = state.keystone,
                            onCapturePhoto = {
                                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                    launchWallPhotoCapture()
                                } else {
                                    cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            onPickPhoto = {
                                pickWallPhotoLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onApplyAndSend = { ks, send -> viewModel.applyCameraKeystone(ks, send) },
                            onDismiss = { viewModel.setShowCameraKeystoneDialog(false) }
                        )
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 72.dp)
                    ) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = NavySurfaceElevated,
                            contentColor = TextPrimary
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                viewModel.refreshUsbDevices()
                viewModel.requestRawUsbPermission(null)
                viewModel.navigateTo(AppScreen.USB_EXPLORER)
            }
            Intent.ACTION_VIEW -> {
                intent.data?.let { uri ->
                    viewModel.openDocumentFromUri(uri, sourceLabel = "فتح خارجي")
                }
            }
            Intent.ACTION_SEND -> {
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                uri?.let { viewModel.openDocumentFromUri(it, sourceLabel = "مشاركة") }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris: List<Uri>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                uris?.firstOrNull()?.let { viewModel.openDocumentFromUri(it, sourceLabel = "مشاركة") }
            }
        }
    }
}

private data class CastStartParams(
    val targetIp: String,
    val pin: String,
    val heightPx: Int,
    val fps: Int
)
