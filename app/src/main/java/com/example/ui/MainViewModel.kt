package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.cast.H264ReceiverServer
import com.example.cast.H264ReceiverStatus
import com.example.core.AppSettingsStore
import com.example.core.CrashLogger
import com.example.core.DevicePdfScanner
import com.example.core.DeviceProfileDetector
import com.example.core.DocumentAnnotationsStore
import com.example.core.PersistedDocumentData
import com.example.core.SamplePdfGenerator
import com.example.data.*
import com.example.math.ShapeAutoRecognizer
import com.example.network.*
import com.example.pdf.LowRamPdfEngine
import com.example.pdf.PdfExportEngine
import com.example.pdf.PdfOutlineNode
import com.example.pdf.PdfSearchHit
import com.example.pdf.PdfUtilitiesEngine
import com.example.pdf.ThumbnailCache
import com.example.pdf.UnifiedPdfEngine
import com.example.projector.CameraKeystoneAnalyzer
import com.example.projector.DetectedWallQuad
import com.example.projector.GeminiKeystoneFallback
import com.example.projector.GravityKeystoneMonitor
import com.example.projector.KeystoneProjectionEngine
import com.example.projector.bridge.AdbBridge
import com.example.projector.bridge.AdbBridgeState
import com.example.projector.bridge.ProjectorCommands
import com.example.projector.bridge.ProjectorHardwareCapabilities
import com.example.transport.TransportChannelKind
import com.example.transport.TransportManager
import com.example.usb.UsbMonitorAndExplorer
import com.example.usb.UsbStorageEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class ViewerUiState(
    val document: RecentDocument? = null,
    val totalPages: Int = 1,
    val extraBlankPages: Int = 0,
    val currentPage: Int = 0,
    val currentPageBitmap: Bitmap? = null,
    val isLoadingPage: Boolean = false,
    val textContent: String? = null,
    val errorMessage: String? = null,
    val zoomScale: Float = 1f,
    val rotationDegrees: Int = 0,
    val isRtlReading: Boolean = true,
    val displayFilter: DisplayFilter = DisplayFilter.NORMAL,
    val viewerMode: ViewerMode = ViewerMode.SLIDE_HORIZONTAL,
    val fitMode: FitMode = FitMode.FIT_PAGE,
    val controlsVisible: Boolean = true,
    val slideshowPlaying: Boolean = false,
    val slideshowIntervalSec: Int = 5,
    val bookmarks: List<PageBookmark> = emptyList(),
    val outlineNodes: List<PdfOutlineNode> = emptyList(),
    val autoShapeEnabled: Boolean = true,
    val scratchpadVisible: Boolean = false,
    val scratchpadStyle: ScratchpadStyle = ScratchpadStyle.GRAPH,
    val showMiniCalculator: Boolean = false,
    val annotationsByPage: Map<Int, PageAnnotationState> = emptyMap(),
    val toolbar: AnnotationToolbarState = AnnotationToolbarState(),
    val instruments: MathInstrumentState = MathInstrumentState(),
    val helpers: PresentationHelpersState = PresentationHelpersState()
)

data class UsbUiState(
    val volumes: List<UsbVolumeInfo> = emptyList(),
    val hardwareDevices: List<UsbHardwareInfo> = emptyList(),
    val activeBrowseLabel: String? = null,
    val activeEngineBadge: String? = null,
    val activeDirectPath: String? = null,
    val activeTreeUri: String? = null,
    val activeRawDeviceName: String? = null,
    val rawClusterStack: List<Long> = emptyList(),
    val folderStack: List<String> = emptyList(),
    val entries: List<UsbFileEntry> = emptyList(),
    val isLoading: Boolean = false,
    val showAutoAttachBanner: Boolean = false
)

data class AppUiState(
    val currentScreen: AppScreen = AppScreen.HOME,
    val previousScreenBeforeKeystone: AppScreen = AppScreen.PROJECTOR,
    val deviceProfile: DeviceProfile,
    val preferences: AppPreferences,
    val calibration: PictureCalibrationState = PictureCalibrationState(),
    val keystone: KeystoneState = KeystoneState(),
    val hasTiltSensor: Boolean = false,
    val devicePdfs: List<RecentDocument> = emptyList(),
    val isScanningDevicePdfs: Boolean = false,
    val recentDocuments: List<RecentDocument> = emptyList(),
    val searchActive: Boolean = false,
    val searchQuery: String = "",
    val libraryFilter: LibraryFilter = LibraryFilter.ALL,
    val collections: List<String> = DEFAULT_COLLECTIONS,
    val selectedCollection: String? = null,
    val docTagsMap: Map<String, List<String>> = emptyMap(),
    val displayLabelsMap: Map<String, String> = emptyMap(),
    val hasAllFilesPermission: Boolean = false,
    val hasWriteSettingsPermission: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val hasCameraPermission: Boolean = false,
    val viewer: ViewerUiState = ViewerUiState(),
    val usb: UsbUiState = UsbUiState(),
    val network: NetworkSnapshot = NetworkSnapshot(null, "192.168.43.1", false, "", false),
    val isAutoDiscoveringProjector: Boolean = false,
    val isScreenCastingActive: Boolean = false,
    val liveSync: LiveSyncState = LiveSyncState(),
    val castReceiver: CastReceiverState = CastReceiverState(),
    val castReceiverFrame: Bitmap? = null,
    val remoteFiles: List<RemoteFileInfo> = emptyList(),
    val uploadProgress: Float? = null,
    val remoteStatusMessage: String? = null,
    val toastMessage: String? = null,
    val cacheSizeBytes: Long = 0L,
    val usbTempCacheBytes: Long = 0L,
    val freeStorageMb: Long = 0L,
    val totalStorageMb: Long = 0L,
    val showGraphPlotterStandalone: Boolean = false,
    val showImagesToPdfDialog: Boolean = false,
    val showMergePdfDialog: Boolean = false,
    val showSplitPdfDialog: Boolean = false,
    val showCompressPdfDialog: Boolean = false,
    val showPageManagerDialog: Boolean = false,
    val showCalibrationDialog: Boolean = false,
    val showCameraKeystoneDialog: Boolean = false,
    val cameraKeystoneAnalyzing: Boolean = false,
    val detectedWallQuad: DetectedWallQuad? = null,
    val isPdfUtilityBusy: Boolean = false,
    val pdfUtilityProgress: Float? = null,
    val pdfUtilityOutcome: PdfUtilityOutcome? = null,
    val adbBridgeState: AdbBridgeState = AdbBridgeState(),
    val projectorCapabilities: ProjectorHardwareCapabilities = ProjectorHardwareCapabilities(),
    val activeTransportChannel: TransportChannelKind = TransportChannelKind.SAME_WIFI_LAN,
    val h264ReceiverStatus: H264ReceiverStatus = H264ReceiverStatus(),
    val pendingReceivedApkPath: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application.applicationContext
    private val settingsStore = AppSettingsStore(ctx)
    private val annotationsStore = DocumentAnnotationsStore(ctx)
    private val initialProfile = DeviceProfileDetector.detect(ctx)
    private val initialPrefs = settingsStore.loadPreferences()
    private val initialCalibration = settingsStore.loadCalibration()
    private val initialKeystone = KeystoneProjectionEngine.sanitizeKeystoneState(settingsStore.loadKeystone())
    private val gravityMonitor = GravityKeystoneMonitor(ctx)

    val pdfEngine = LowRamPdfEngine(ctx, initialProfile)
    val unifiedPdfEngine = UnifiedPdfEngine(ctx, initialProfile, pdfEngine)
    val thumbnailCache = ThumbnailCache(ctx, initialProfile.isLowRam)
    val usbExplorer = UsbMonitorAndExplorer(ctx)
    val usbStorageEngine = UsbStorageEngine(ctx, usbExplorer)
    val adbBridge = AdbBridge(ctx)
    val projectorCommands = ProjectorCommands(adbBridge)
    val transportManager = TransportManager(ctx)
    val h264Receiver = H264ReceiverServer()

    private val _uiState = MutableStateFlow(
        AppUiState(
            deviceProfile = initialProfile,
            preferences = initialPrefs,
            calibration = initialCalibration,
            keystone = initialKeystone,
            hasTiltSensor = gravityMonitor.hasTiltSensor(),
            viewer = ViewerUiState(
                displayFilter = initialPrefs.defaultFilter,
                viewerMode = initialPrefs.defaultViewerMode
            )
        )
    )
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()
    val castSenderStatus: StateFlow<ScreenSenderStatus> = ScreenCastService.status

    private var portalServer: LocalPortalServer? = null
    private var transferOrchestrator: SmartTransferOrchestrator? = null
    private var uploadCancelFlag: AtomicBoolean? = null
    private var pdfUtilityCancelFlag: AtomicBoolean? = null
    private var persistAnnotationsJob: Job? = null
    private var renderJob: Job? = null
    private var timerJob: Job? = null
    private var slideshowJob: Job? = null
    private var frameCounter = 0
    private var fpsWindowStart = System.currentTimeMillis()
    private var lastSyncedLaserTs = 0L

    init {
        bootstrap()
        observeV5Subsystems()
    }

    private fun observeV5Subsystems() {
        viewModelScope.launch {
            adbBridge.state.collect { st ->
                _uiState.update { it.copy(adbBridgeState = st, projectorCapabilities = adbBridge.capabilityRegistry.load()) }
            }
        }
        viewModelScope.launch {
            h264Receiver.status.collect { hst ->
                _uiState.update {
                    it.copy(
                        h264ReceiverStatus = hst,
                        castReceiver = if (hst.isStreaming) {
                            it.castReceiver.copy(isReceiving = true, fps = hst.fps, frameWidth = hst.width, frameHeight = hst.height)
                        } else it.castReceiver
                    )
                }
            }
        }
        viewModelScope.launch {
            transportManager.lastReceivedApk.collect { apk ->
                _uiState.update { it.copy(pendingReceivedApkPath = apk?.absolutePath) }
            }
        }
    }

    private fun bootstrap() {
        viewModelScope.launch {
            val initBundle = withContext(Dispatchers.IO) {
                // Keep HY300A 8 GB storage clean automatically on startup (~40 MB cap)
                settingsStore.enforceTempCacheCap()
                val sampleFile = SamplePdfGenerator.ensureSamplePdf(ctx)
                val mathSampleFile = SamplePdfGenerator.ensureSecondSamplePdf(ctx)
                val cols = annotationsStore.loadAllCollections()
                val tagsMap = annotationsStore.loadDocumentTagsMap()
                val labelsMap = annotationsStore.loadDisplayLabelsMap()
                val loaded = settingsStore.loadRecentDocuments()
                    .filterNot { it.localPath?.endsWith("PDF_Pro_Cast_Demo.pdf") == true }
                    .toMutableList()
                var changed = false
                if (loaded.none { it.localPath == sampleFile.absolutePath }) {
                    loaded.add(
                        0,
                        RecentDocument(
                            id = "sample_demo_pdf",
                            name = "عرض تجريبي — Elgazzar PDF.pdf",
                            uriString = Uri.fromFile(sampleFile).toString(),
                            localPath = sampleFile.absolutePath,
                            type = DocumentType.PDF,
                            pageCount = 4,
                            lastPage = 0,
                            fileSizeBytes = sampleFile.length(),
                            lastOpenedMillis = System.currentTimeMillis(),
                            isBookmarked = true,
                            sourceLabel = "نموذج مدمج",
                            category = FileSourceCategory.DEMO
                        )
                    )
                    changed = true
                }
                if (loaded.none { it.localPath == mathSampleFile.absolutePath }) {
                    loaded.add(
                        minOf(1, loaded.size),
                        RecentDocument(
                            id = "sample_math_pdf",
                            name = "نماذج هندسة وجبر — تجريبي.pdf",
                            uriString = Uri.fromFile(mathSampleFile).toString(),
                            localPath = mathSampleFile.absolutePath,
                            type = DocumentType.PDF,
                            pageCount = 3,
                            lastPage = 0,
                            fileSizeBytes = mathSampleFile.length(),
                            lastOpenedMillis = System.currentTimeMillis() - 1000L,
                            isBookmarked = false,
                            sourceLabel = "نموذج مدمج",
                            category = FileSourceCategory.DEMO
                        )
                    )
                    changed = true
                }
                if (changed) {
                    settingsStore.saveRecentDocuments(loaded)
                }
                val enriched = loaded.map { enrichDocMeta(it, tagsMap, labelsMap) }
                Triple(enriched, cols, tagsMap to labelsMap)
            }
            _uiState.update {
                it.copy(
                    recentDocuments = initBundle.first,
                    collections = initBundle.second,
                    docTagsMap = initBundle.third.first,
                    displayLabelsMap = initBundle.third.second
                )
            }
            refreshPermissions()
            refreshDiagnostics()
            usbExplorer.requestUsbPermissionForAllMassStorage()
            refreshUsbDevices()
            refreshDevicePdfs()
            startLocalPortalServer()
            startUdpAutoDiscovery()
            if (_uiState.value.keystone.autoGravityEnabled) {
                toggleGravityKeystone(true)
            }
        }

        // Observe ScreenCastService state so Cast screen always reflects live broadcasting status
        viewModelScope.launch {
            ScreenCastService.status.collect { status ->
                _uiState.update { it.copy(isScreenCastingActive = status.isCasting) }
            }
        }

        usbExplorer.registerReceiver(
            onUsbChanged = { attached, label ->
                viewModelScope.launch {
                    if (attached) {
                        usbExplorer.requestUsbPermissionForAllMassStorage()
                    }
                    refreshUsbDevices()
                    refreshDevicePdfs()
                    _uiState.update {
                        it.copy(
                            usb = it.usb.copy(showAutoAttachBanner = attached),
                            toastMessage = if (attached) "تم توصيل $label — عرض الملفات" else "تم فصل فلاشة USB"
                        )
                    }
                }
            },
            onPermissionResult = { granted, label ->
                viewModelScope.launch {
                    refreshUsbDevices()
                    refreshDevicePdfs()
                    if (granted) showToast("تم فتح $label تلقائيًا")
                }
            }
        )
    }

    fun onAppResumed() {
        refreshPermissions()
        refreshUsbDevices()
        refreshDevicePdfs()
    }

    fun refreshPermissions() {
        val allFiles = DevicePdfScanner.hasAllFilesPermission(ctx)
        val writeSettings = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.System.canWrite(ctx)
        } else true
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val cam = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        _uiState.update {
            it.copy(
                hasAllFilesPermission = allFiles,
                hasWriteSettingsPermission = writeSettings,
                hasNotificationPermission = notif,
                hasCameraPermission = cam
            )
        }
    }

    fun refreshDevicePdfs() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningDevicePdfs = true) }
            val existingByUri = _uiState.value.recentDocuments.associateBy { it.uriString }
            val tagsMap = _uiState.value.docTagsMap
            val labelsMap = _uiState.value.displayLabelsMap
            val scanned = DevicePdfScanner.scanAllDevicePdfs(
                context = ctx,
                usbVolumes = _uiState.value.usb.volumes,
                existingByUri = existingByUri
            ).map { enrichDocMeta(it, tagsMap, labelsMap) }
            _uiState.update {
                it.copy(
                    devicePdfs = scanned,
                    isScanningDevicePdfs = false
                )
            }
        }
    }

    private fun enrichDocMeta(
        doc: RecentDocument,
        tagsMap: Map<String, List<String>>,
        labelsMap: Map<String, String>
    ): RecentDocument {
        val key = annotationsStore.docStableKey(doc.localPath, doc.uriString)
        return doc.copy(
            tags = tagsMap[key] ?: doc.tags,
            displayLabel = labelsMap[key] ?: doc.displayLabel
        )
    }

    private fun startUdpAutoDiscovery() {
        if (transferOrchestrator != null) return
        val orchestrator = SmartTransferOrchestrator(
            deviceNameProvider = {
                val p = _uiState.value.deviceProfile
                if (p.isProjectorOrTv) "Elgazzar PDF (${p.modelLabel})" else "هاتف (${p.modelLabel})"
            },
            isProjectorProvider = { _uiState.value.deviceProfile.isProjectorOrTv },
            localIpProvider = { _uiState.value.network.localIp },
            pinProvider = { _uiState.value.preferences.pairingPin }
        )
        orchestrator.start()
        transferOrchestrator = orchestrator
        viewModelScope.launch {
            orchestrator.peers.collect { peerList ->
                _uiState.update { state ->
                    val mergedPeers = (peerList + state.network.discoveredPeers)
                        .distinctBy { it.ip }
                    val rec = SmartTransferOrchestrator.recommendBestMode(
                        discoveredPeers = mergedPeers,
                        isHotspotLikely = state.network.isHotspotLikely,
                        localIp = state.network.localIp
                    )
                    state.copy(
                        network = state.network.copy(
                            discoveredPeers = mergedPeers,
                            recommendedMode = rec
                        )
                    )
                }
            }
        }
    }

    /**
     * 1-Tap automatic projector discovery combining UDP beacon + fast Hotspot/LAN subnet probe on port 8080.
     */
    fun autoDiscoverProjector() {
        viewModelScope.launch {
            _uiState.update { it.copy(isAutoDiscoveringProjector = true) }
            refreshNetworkInfo()
            val net = _uiState.value.network
            val probed = LanClient.fastProbeForProjectors(
                localIp = net.localIp,
                hotspotGatewayIp = net.hotspotGatewayIp,
                lastKnownIp = _uiState.value.preferences.lastRemoteTargetIp
            )
            _uiState.update { state ->
                val merged = (probed + state.network.discoveredPeers).distinctBy { it.ip }
                state.copy(
                    isAutoDiscoveringProjector = false,
                    network = state.network.copy(discoveredPeers = merged),
                    toastMessage = if (merged.isEmpty()) {
                        "لم يُعثر على بروجكتور تلقائيًا — تأكد من فتح Elgazzar PDF على البروجكتور"
                    } else null
                )
            }
        }
    }

    fun connectDiscoveredPeer(peer: DiscoveredPeer) {
        saveLastRemoteIp(peer.ip)
    }

    fun connectFromQr(ip: String, port: Int, pin: String) {
        val cleanIp = ip.trim()
        if (cleanIp.isBlank()) return
        saveLastRemoteIp(cleanIp)
        val scannedPeer = DiscoveredPeer(
            deviceName = "بروجكتور ($cleanIp)",
            ip = cleanIp,
            port = port,
            isProjector = true,
            pinHint = pin.trim(),
            lastSeenMillis = System.currentTimeMillis()
        )
        _uiState.update { state ->
            val merged = (listOf(scannedPeer) + state.network.discoveredPeers).distinctBy { it.ip }
            state.copy(
                network = state.network.copy(discoveredPeers = merged),
                toastMessage = "تم ربط البروجكتور ($cleanIp) عبر QR بنجاح — اضغط بدء الآن!"
            )
        }
        // Also ping /api/status in background to confirm projector name & PIN if QR had no PIN
        viewModelScope.launch {
            val res = LanClient.pingDevice(cleanIp, port)
            res.onSuccess { status ->
                _uiState.update { state ->
                    val updated = state.network.discoveredPeers.map { p ->
                        if (p.ip == cleanIp) p.copy(deviceName = status.deviceName) else p
                    }
                    state.copy(network = state.network.copy(discoveredPeers = updated))
                }
            }
        }
    }

    fun navigateTo(screen: AppScreen) {
        if (screen == AppScreen.USB_EXPLORER) refreshUsbDevices()
        if (screen == AppScreen.CAST_SHARE) refreshNetworkInfo()
        if (screen == AppScreen.PROJECTOR) {
            refreshPermissions()
            refreshDiagnostics()
        }
        if (screen == AppScreen.KEYSTONE_CALIBRATION) {
            val prev = _uiState.value.currentScreen
            _uiState.update { it.copy(previousScreenBeforeKeystone = prev, currentScreen = screen) }
            return
        }
        _uiState.update { it.copy(currentScreen = screen) }
    }

    fun navigateBack(): Boolean {
        val cur = _uiState.value.currentScreen
        if (cur == AppScreen.HOME) return false
        if (cur == AppScreen.KEYSTONE_CALIBRATION) {
            val backTarget = _uiState.value.previousScreenBeforeKeystone
            _uiState.update { it.copy(currentScreen = if (backTarget == AppScreen.KEYSTONE_CALIBRATION) AppScreen.PROJECTOR else backTarget) }
            return true
        }
        if (cur == AppScreen.CAST_RECEIVER_FULLSCREEN) {
            _uiState.update { it.copy(currentScreen = AppScreen.CAST_SHARE) }
            return true
        }
        if (cur == AppScreen.VIEWER) {
            flushPersistActiveDocumentData()
            slideshowJob?.cancel()
            renderJob?.cancel()
            _uiState.update {
                it.copy(
                    currentScreen = AppScreen.HOME,
                    viewer = it.viewer.copy(
                        slideshowPlaying = false,
                        scratchpadVisible = false,
                        showMiniCalculator = false,
                        currentPageBitmap = null,
                        isLoadingPage = false
                    )
                )
            }
            pdfEngine.closeAsync()
            return true
        }
        _uiState.update { it.copy(currentScreen = AppScreen.HOME) }
        return true
    }

    fun toggleSearchActive() = _uiState.update {
        val next = !it.searchActive
        it.copy(searchActive = next, searchQuery = if (!next) "" else it.searchQuery)
    }
    fun setSearchQuery(q: String) = _uiState.update { it.copy(searchQuery = q) }
    fun selectLibraryFilter(filter: LibraryFilter) = _uiState.update {
        it.copy(libraryFilter = filter, selectedCollection = null)
    }
    fun selectCollection(tag: String?) = _uiState.update {
        it.copy(selectedCollection = if (it.selectedCollection == tag) null else tag)
    }
    fun setLibrarySortMode(mode: LibrarySortMode) {
        updatePreferences { it.copy(librarySortMode = mode) }
    }
    fun createCollection(tagName: String) {
        val clean = tagName.trim().take(24)
        if (clean.isBlank()) return
        val updated = annotationsStore.addCollection(clean)
        _uiState.update { it.copy(collections = updated, toastMessage = "تمت إضافة التصنيف: $clean") }
    }
    fun toggleDocumentTag(doc: RecentDocument, tag: String) {
        val key = annotationsStore.docStableKey(doc.localPath, doc.uriString)
        val map = _uiState.value.docTagsMap.toMutableMap()
        val cur = (map[key] ?: emptyList()).toMutableList()
        if (cur.contains(tag)) cur.remove(tag) else cur.add(tag)
        if (cur.isEmpty()) map.remove(key) else map[key] = cur.distinct()
        annotationsStore.saveDocumentTagsMap(map)
        _uiState.update { state ->
            state.copy(
                docTagsMap = map,
                recentDocuments = state.recentDocuments.map { enrichDocMeta(it, map, state.displayLabelsMap) },
                devicePdfs = state.devicePdfs.map { enrichDocMeta(it, map, state.displayLabelsMap) }
            )
        }
    }
    fun renameDocumentDisplayLabel(doc: RecentDocument, newLabel: String) {
        val key = annotationsStore.docStableKey(doc.localPath, doc.uriString)
        val map = _uiState.value.displayLabelsMap.toMutableMap()
        val clean = newLabel.trim().take(80)
        if (clean.isBlank() || clean == doc.name) map.remove(key) else map[key] = clean
        annotationsStore.saveDisplayLabelsMap(map)
        _uiState.update { state ->
            state.copy(
                displayLabelsMap = map,
                recentDocuments = state.recentDocuments.map { enrichDocMeta(it, state.docTagsMap, map) },
                devicePdfs = state.devicePdfs.map { enrichDocMeta(it, state.docTagsMap, map) },
                toastMessage = "تم تحديث اسم العرض"
            )
        }
    }
    fun deleteLocalDocument(doc: RecentDocument) {
        viewModelScope.launch(Dispatchers.IO) {
            var deletedDisk = false
            doc.localPath?.let { path ->
                val f = File(path)
                if (f.exists() && f.canWrite()) {
                    deletedDisk = runCatching { f.delete() }.getOrDefault(false)
                }
            }
            val updatedRecent = _uiState.value.recentDocuments.filterNot {
                it.id == doc.id || (doc.localPath != null && it.localPath == doc.localPath)
            }
            val updatedDevice = _uiState.value.devicePdfs.filterNot {
                it.id == doc.id || (doc.localPath != null && it.localPath == doc.localPath)
            }
            settingsStore.saveRecentDocuments(updatedRecent)
            _uiState.update {
                it.copy(
                    recentDocuments = updatedRecent,
                    devicePdfs = updatedDevice,
                    toastMessage = if (deletedDisk) "تم حذف الملف بنجاح" else "تمت إزالة الملف من القائمة"
                )
            }
        }
    }
    fun sendDocumentQuickToProjector(doc: RecentDocument) {
        val peer = _uiState.value.network.discoveredPeers.firstOrNull { it.isProjector }
            ?: _uiState.value.network.discoveredPeers.firstOrNull()
        val ip = peer?.ip ?: _uiState.value.preferences.lastRemoteTargetIp.ifBlank {
            _uiState.value.network.hotspotGatewayIp ?: "192.168.43.1"
        }
        val pin = peer?.pinHint?.takeIf { it.isNotBlank() } ?: _uiState.value.preferences.pairingPin
        viewModelScope.launch {
            val fileToUpload = withContext(Dispatchers.IO) {
                val lp = doc.localPath?.let { File(it) }
                if (lp != null && lp.exists() && lp.canRead()) lp else copyUriToImports(Uri.parse(doc.uriString), doc.name)
            }
            if (fileToUpload == null) {
                showToast("تعذر تحضير الملف للإرسال")
                return@launch
            }
            saveLastRemoteIp(ip)
            _uiState.update { it.copy(uploadProgress = 0.04f) }
            val cancel = AtomicBoolean(false)
            uploadCancelFlag = cancel
            val res = LanClient.uploadFile(ip, pin, fileToUpload, doc.effectiveTitle, autoOpen = true, cancelFlag = cancel) { p ->
                _uiState.update { it.copy(uploadProgress = p) }
            }
            _uiState.update { it.copy(uploadProgress = null) }
            res.onSuccess { showToast("تم إرسال ${doc.effectiveTitle} إلى البروجكتور ($ip)!") }
                .onFailure {
                    showToast("تعذر الاتصال بالبروجكتور ($ip) — افتح تبويب بث ومشاركة")
                    navigateTo(AppScreen.CAST_SHARE)
                }
        }
    }

    fun setShowGraphPlotterStandalone(show: Boolean) = _uiState.update { it.copy(showGraphPlotterStandalone = show) }
    fun setShowImagesToPdfDialog(show: Boolean) = _uiState.update { it.copy(showImagesToPdfDialog = show) }
    fun setShowMergePdfDialog(show: Boolean) = _uiState.update { it.copy(showMergePdfDialog = show) }
    fun setShowSplitPdfDialog(show: Boolean) = _uiState.update { it.copy(showSplitPdfDialog = show) }
    fun setShowCompressPdfDialog(show: Boolean) = _uiState.update { it.copy(showCompressPdfDialog = show) }
    fun setShowPageManagerDialog(show: Boolean) = _uiState.update { it.copy(showPageManagerDialog = show) }
    fun setShowCalibrationDialog(show: Boolean) = _uiState.update { it.copy(showCalibrationDialog = show) }
    fun setShowCameraKeystoneDialog(show: Boolean) = _uiState.update {
        it.copy(showCameraKeystoneDialog = show, detectedWallQuad = if (!show) null else it.detectedWallQuad)
    }
    fun dismissUsbBanner() = _uiState.update { it.copy(usb = it.usb.copy(showAutoAttachBanner = false)) }
    fun dismissPdfUtilityOutcome() = _uiState.update { it.copy(pdfUtilityOutcome = null) }
    fun cancelPdfUtility() {
        pdfUtilityCancelFlag?.set(true)
        _uiState.update { it.copy(isPdfUtilityBusy = false, pdfUtilityProgress = null, toastMessage = "تم إلغاء العملية") }
    }
    fun consumeToast() = _uiState.update { it.copy(toastMessage = null) }
    fun showToast(msg: String) = _uiState.update { it.copy(toastMessage = msg) }

    // --- 4-Corner Keystone, Room Presets & Auto-Keystone (Gravity + Phone Camera) ---
    fun updateKeystone(newKeystone: KeystoneState) {
        val safe = KeystoneProjectionEngine.sanitizeKeystoneState(newKeystone)
        settingsStore.saveKeystone(safe)
        _uiState.update { it.copy(keystone = safe) }
    }

    fun resetKeystone() {
        val cur = _uiState.value.keystone
        val reset = KeystoneState(
            activePresetIndex = cur.activePresetIndex,
            roomPresets = cur.roomPresets
        )
        gravityMonitor.stop()
        settingsStore.saveKeystone(reset)
        _uiState.update { it.copy(keystone = reset, toastMessage = "تمت إعادة ضبط الزوايا الأربع") }
    }

    fun loadRoomPreset(index: Int) {
        val cur = _uiState.value.keystone
        val preset = cur.roomPresets.firstOrNull { it.index == index } ?: return
        val next = KeystoneProjectionEngine.sanitizeKeystoneState(
            cur.copy(
                topLeft = preset.topLeft,
                topRight = preset.topRight,
                bottomLeft = preset.bottomLeft,
                bottomRight = preset.bottomRight,
                verticalKeystone = preset.verticalKeystone,
                horizontalKeystone = preset.horizontalKeystone,
                frameZoom = preset.frameZoom,
                overscanPercent = preset.overscanPercent,
                rotationDeg = preset.rotationDeg,
                flipHorizontal = preset.flipHorizontal,
                flipVertical = preset.flipVertical,
                activePresetIndex = index
            )
        )
        settingsStore.saveKeystone(next)
        _uiState.update { it.copy(keystone = next, toastMessage = "تم تحميل قالب (${preset.name})") }
    }

    fun saveRoomPreset(index: Int) {
        val cur = _uiState.value.keystone
        val updatedList = cur.roomPresets.map { p ->
            if (p.index == index) {
                p.copy(
                    topLeft = cur.topLeft,
                    topRight = cur.topRight,
                    bottomLeft = cur.bottomLeft,
                    bottomRight = cur.bottomRight,
                    verticalKeystone = cur.verticalKeystone,
                    horizontalKeystone = cur.horizontalKeystone,
                    frameZoom = cur.frameZoom,
                    overscanPercent = cur.overscanPercent,
                    rotationDeg = cur.rotationDeg,
                    flipHorizontal = cur.flipHorizontal,
                    flipVertical = cur.flipVertical
                )
            } else p
        }
        val next = cur.copy(roomPresets = updatedList, activePresetIndex = index)
        settingsStore.saveKeystone(next)
        val name = updatedList.firstOrNull { it.index == index }?.name ?: "الغرفة"
        _uiState.update { it.copy(keystone = next, toastMessage = "تم حفظ ضبط الزوايا في ($name)") }
    }

    fun toggleGravityKeystone(enable: Boolean) {
        if (enable && !gravityMonitor.hasTiltSensor()) {
            showToast("لا يوجد حساس ميل في هذا الجهاز — استخدم الضبط اليدوي أو كاميرا الهاتف")
            return
        }
        if (enable) {
            gravityMonitor.start { vk, hk, _, _ ->
                _uiState.update { state ->
                    val next = KeystoneProjectionEngine.sanitizeKeystoneState(
                        state.keystone.copy(
                            verticalKeystone = vk,
                            horizontalKeystone = hk,
                            autoGravityEnabled = true
                        )
                    )
                    state.copy(keystone = next)
                }
            }
        } else {
            gravityMonitor.stop()
        }
        val updated = _uiState.value.keystone.copy(autoGravityEnabled = enable)
        settingsStore.saveKeystone(updated)
        _uiState.update { it.copy(keystone = updated) }
    }

    fun analyzeWallPhotoForKeystone(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(cameraKeystoneAnalyzing = true, showCameraKeystoneDialog = true) }
            val localRes = CameraKeystoneAnalyzer.analyzeWallPhoto(ctx, uri)
            val apiKey = _uiState.value.preferences.geminiApiKey.trim()
            val finalRes = if (localRes.isSuccess || apiKey.isEmpty()) {
                localRes
            } else {
                val preview = withContext(Dispatchers.IO) {
                    runCatching {
                        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    }.getOrNull()
                }
                if (preview != null) GeminiKeystoneFallback.detectCornersWithGemini(preview, apiKey) else localRes
            }
            finalRes.onSuccess { quad ->
                _uiState.update { it.copy(cameraKeystoneAnalyzing = false, detectedWallQuad = quad) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        cameraKeystoneAnalyzing = false,
                        toastMessage = "تعذر تحليل الصورة: ${err.message}"
                    )
                }
            }
        }
    }

    fun applyCameraKeystone(compensated: KeystoneState, sendWireless: Boolean) {
        updateKeystone(compensated)
        setShowCameraKeystoneDialog(false)
        if (sendWireless) {
            pushKeystoneToProjector()
        } else {
            showToast("تم تطبيق تصحيح الزوايا التلقائي بنجاح")
        }
    }

    fun pushKeystoneToProjector() {
        val peer = _uiState.value.network.discoveredPeers.firstOrNull()
        val ip = peer?.ip ?: _uiState.value.preferences.lastRemoteTargetIp
        val pin = peer?.pinHint?.takeIf { it.isNotBlank() } ?: _uiState.value.preferences.pairingPin
        val json = KeystoneProjectionEngine.toJson(_uiState.value.keystone)
        viewModelScope.launch {
            LanClient.pushKeystone(ip, pin, json)
                .onSuccess { showToast("تم إرسال تصحيح الزوايا إلى البروجكتور فورًا!") }
                .onFailure { showToast("تم التطبيق محليًا (لم يتصل بالبروجكتور على $ip)") }
        }
    }

    // --- Display Calibration ---
    fun updateCalibration(newCal: PictureCalibrationState) {
        settingsStore.saveCalibration(newCal)
        _uiState.update { it.copy(calibration = newCal) }
    }

    // --- Document Opening & Navigation ---
    fun openDocumentFromUri(uri: Uri, sourceLabel: String = "استيراد") {
        viewModelScope.launch {
            val meta = withContext(Dispatchers.IO) { resolveUriMetadata(uri) }
            val docType = UsbMonitorAndExplorer.inferDocType(meta.first, meta.second) ?: DocumentType.PDF
            if (docType == DocumentType.OFFICE) {
                openExternalOfficeDocument(uri, meta.second)
                return@launch
            }
            val localFile = withContext(Dispatchers.IO) { copyUriToImports(uri, meta.first) }
            val doc = RecentDocument(
                id = UUID.randomUUID().toString(),
                name = meta.first,
                uriString = localFile?.let { Uri.fromFile(it).toString() } ?: uri.toString(),
                localPath = localFile?.absolutePath,
                type = docType,
                pageCount = 1,
                lastPage = 0,
                fileSizeBytes = localFile?.length() ?: meta.third,
                lastOpenedMillis = System.currentTimeMillis(),
                sourceLabel = sourceLabel
            )
            openRecentDocument(doc)
        }
    }

    fun openLocalFile(file: File, sourceLabel: String = "محلي", openAnnotations: Boolean = false) {
        val type = UsbMonitorAndExplorer.inferDocType(file.name, null) ?: DocumentType.PDF
        if (type == DocumentType.OFFICE) {
            val contentUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            openExternalOfficeDocument(contentUri, null)
            return
        }
        val existing = _uiState.value.recentDocuments.firstOrNull { it.localPath == file.absolutePath }
        val doc = existing?.copy(lastOpenedMillis = System.currentTimeMillis()) ?: RecentDocument(
            id = UUID.randomUUID().toString(),
            name = file.name,
            uriString = Uri.fromFile(file).toString(),
            localPath = file.absolutePath,
            type = type,
            pageCount = 1,
            lastPage = 0,
            fileSizeBytes = file.length(),
            lastOpenedMillis = System.currentTimeMillis(),
            sourceLabel = sourceLabel
        )
        openRecentDocument(doc, expandAnnotations = openAnnotations)
    }

    fun openRecentDocument(doc: RecentDocument, expandAnnotations: Boolean = false) {
        viewModelScope.launch {
            val prefs = _uiState.value.preferences
            val persisted = withContext(Dispatchers.IO) {
                annotationsStore.loadDocumentData(doc.localPath, doc.uriString)
            }
            val enrichedDoc = enrichDocMeta(doc, _uiState.value.docTagsMap, _uiState.value.displayLabelsMap)
            _uiState.update {
                it.copy(
                    currentScreen = AppScreen.VIEWER,
                    viewer = ViewerUiState(
                        document = enrichedDoc,
                        currentPage = enrichedDoc.lastPage.coerceAtLeast(0),
                        isLoadingPage = true,
                        rotationDegrees = persisted.rotationDegrees,
                        isRtlReading = persisted.isRtlReading,
                        displayFilter = prefs.defaultFilter,
                        viewerMode = prefs.defaultViewerMode,
                        controlsVisible = true,
                        bookmarks = persisted.bookmarks,
                        annotationsByPage = persisted.annotationsByPage,
                        toolbar = AnnotationToolbarState(
                            isExpanded = expandAnnotations,
                            activeTool = if (expandAnnotations) AnnotationTool.PEN else AnnotationTool.NONE
                        )
                    )
                )
            }

            when (enrichedDoc.type) {
                DocumentType.PDF -> {
                    // USB-unplug safety: copy removable/SAF USB PDFs into local active cache before opening PdfRenderer
                    val safeLocalPath = withContext(Dispatchers.IO) {
                        ensureUsbUnplugSafePath(enrichedDoc)
                    }
                    val result = unifiedPdfEngine.openPdf(
                        enrichedDoc.id,
                        enrichedDoc.uriString,
                        safeLocalPath ?: enrichedDoc.localPath
                    )
                    result.onSuccess { count ->
                        val outline = unifiedPdfEngine.extractOutline()
                        val startPage = enrichedDoc.lastPage.coerceIn(0, (count - 1).coerceAtLeast(0))
                        val updatedDoc = enrichedDoc.copy(pageCount = count, lastPage = startPage, lastOpenedMillis = System.currentTimeMillis())
                        upsertRecent(updatedDoc)
                        _uiState.update {
                            it.copy(
                                viewer = it.viewer.copy(
                                    document = updatedDoc,
                                    totalPages = count,
                                    currentPage = startPage,
                                    outlineNodes = outline,
                                    errorMessage = null
                                )
                            )
                        }
                        renderCurrentPdfPage(startPage)
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(viewer = it.viewer.copy(isLoadingPage = false, errorMessage = err.message ?: "تعذر فتح ملف PDF"))
                        }
                    }
                }
                DocumentType.IMAGE -> {
                    val bmp = pdfEngine.decodeImageSafely(enrichedDoc.uriString, enrichedDoc.localPath)
                    upsertRecent(enrichedDoc.copy(pageCount = 1, lastOpenedMillis = System.currentTimeMillis()))
                    _uiState.update {
                        it.copy(
                            viewer = it.viewer.copy(
                                totalPages = 1,
                                currentPage = 0,
                                currentPageBitmap = bmp,
                                isLoadingPage = false,
                                errorMessage = if (bmp == null) "تعذر قراءة الصورة" else null
                            )
                        )
                    }
                }
                DocumentType.TEXT -> {
                    val content = withContext(Dispatchers.IO) { readTextDocument(enrichedDoc) }
                    upsertRecent(enrichedDoc.copy(pageCount = 1, lastOpenedMillis = System.currentTimeMillis()))
                    _uiState.update {
                        it.copy(
                            viewer = it.viewer.copy(
                                totalPages = 1,
                                currentPage = 0,
                                textContent = content,
                                isLoadingPage = false,
                                errorMessage = if (content == null) "تعذر قراءة الملف النصي" else null
                            )
                        )
                    }
                }
                DocumentType.OFFICE -> {
                    val uri = enrichedDoc.localPath?.let { FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File(it)) }
                        ?: Uri.parse(enrichedDoc.uriString)
                    openExternalOfficeDocument(uri, null)
                    _uiState.update { it.copy(currentScreen = AppScreen.HOME) }
                }
            }
        }
    }

    private fun ensureUsbUnplugSafePath(doc: RecentDocument): String? {
        val lp = doc.localPath
        val isRemovable = doc.category == FileSourceCategory.USB ||
            doc.sourceLabel.contains("USB", ignoreCase = true) ||
            doc.uriString.startsWith("content://com.android.externalstorage") ||
            (lp != null && (lp.startsWith("/mnt/") || (lp.startsWith("/storage/") && !lp.startsWith("/storage/emulated"))))
        if (!isRemovable) return lp
        return try {
            val cacheDir = File(ctx.cacheDir, "usb_active_cache").apply { mkdirs() }
            val key = annotationsStore.docStableKey(lp, doc.uriString)
            val target = File(cacheDir, "$key.pdf")
            if (target.exists() && target.length() > 128L) {
                target.setLastModified(System.currentTimeMillis())
                return target.absolutePath
            }
            val input = if (!lp.isNullOrBlank() && File(lp).exists() && File(lp).canRead()) {
                File(lp).inputStream()
            } else {
                ctx.contentResolver.openInputStream(Uri.parse(doc.uriString))
            }
            input?.use { ins ->
                FileOutputStream(target).use { fos -> ins.copyTo(fos, 32 * 1024) }
            }
            if (target.exists() && target.length() > 0L) target.absolutePath else lp
        } catch (_: Exception) {
            lp
        }
    }

    fun goToPage(index: Int, fromRemoteSync: Boolean = false) {
        val viewer = _uiState.value.viewer
        val total = (viewer.totalPages + viewer.extraBlankPages).coerceAtLeast(1)
        val clamped = index.coerceIn(0, total - 1)
        if (clamped == viewer.currentPage && viewer.currentPageBitmap != null) return

        val doc = viewer.document
        if (doc != null && clamped < viewer.totalPages) {
            upsertRecent(doc.copy(lastPage = clamped, lastOpenedMillis = System.currentTimeMillis()))
        }
        _uiState.update { it.copy(viewer = it.viewer.copy(currentPage = clamped)) }

        if (doc?.type == DocumentType.PDF) {
            if (clamped >= viewer.totalPages) {
                _uiState.update { it.copy(viewer = it.viewer.copy(currentPageBitmap = null, isLoadingPage = false)) }
            } else {
                renderCurrentPdfPage(clamped)
            }
        }
        if (!fromRemoteSync) {
            broadcastSyncIfActive(LiveSyncEvent(action = "page", pageIndex = clamped))
        }
    }

    fun nextPage() = goToPage(_uiState.value.viewer.currentPage + 1)
    fun prevPage() = goToPage(_uiState.value.viewer.currentPage - 1)

    fun insertBlankGraphSlide() {
        val viewer = _uiState.value.viewer
        val newIdx = viewer.totalPages + viewer.extraBlankPages
        val updatedAnns = viewer.annotationsByPage.toMutableMap()
        updatedAnns[newIdx] = PageAnnotationState(gridOverlay = GridOverlayType.CARTESIAN_XY)
        _uiState.update {
            it.copy(
                viewer = it.viewer.copy(
                    extraBlankPages = it.viewer.extraBlankPages + 1,
                    currentPage = newIdx,
                    currentPageBitmap = null,
                    isLoadingPage = false,
                    annotationsByPage = updatedAnns
                ),
                toastMessage = "تمت إضافة صفحة بيانية جديدة"
            )
        }
    }

    private fun renderCurrentPdfPage(pageIndex: Int) {
        renderJob?.cancel()
        val zoom = _uiState.value.viewer.zoomScale
        val fitMode = _uiState.value.viewer.fitMode
        val isRtl = _uiState.value.viewer.isRtlReading
        val baseW = _uiState.value.deviceProfile.maxRenderWidthPx
        val desiredW = (baseW * zoom.coerceIn(1f, 2f)).toInt()
        renderJob = viewModelScope.launch {
            _uiState.update { it.copy(viewer = it.viewer.copy(isLoadingPage = true)) }
            val bmp = unifiedPdfEngine.renderForMode(
                pageIndex = pageIndex,
                fitMode = fitMode,
                isRtlReading = isRtl,
                targetWidthPx = desiredW
            )
            _uiState.update {
                if (it.viewer.currentPage == pageIndex) {
                    it.copy(viewer = it.viewer.copy(currentPageBitmap = bmp, isLoadingPage = false))
                } else it
            }
        }
    }

    fun setZoom(scale: Float, fromRemoteSync: Boolean = false) {
        val clamped = scale.coerceIn(1f, 5f)
        _uiState.update { it.copy(viewer = it.viewer.copy(zoomScale = clamped)) }
        if (!fromRemoteSync) {
            broadcastSyncIfActive(LiveSyncEvent(action = "zoom", zoom = clamped))
        }
    }

    fun zoomIn() = setZoom(_uiState.value.viewer.zoomScale + 0.35f)
    fun zoomOut() = setZoom(_uiState.value.viewer.zoomScale - 0.35f)
    fun rotate90() {
        _uiState.update { it.copy(viewer = it.viewer.copy(rotationDegrees = (it.viewer.rotationDegrees + 90) % 360)) }
        schedulePersistActiveDocumentData()
    }
    fun toggleReadingDirection() {
        _uiState.update { state ->
            val nextRtl = !state.viewer.isRtlReading
            state.copy(
                viewer = state.viewer.copy(isRtlReading = nextRtl),
                toastMessage = if (nextRtl) "اتجاه القراءة: عربي (يمين ← يسار)" else "اتجاه القراءة: إنجليزي (يسار → يمين)"
            )
        }
        schedulePersistActiveDocumentData()
    }
    fun addOrUpdatePageBookmark(pageIndex: Int, note: String) {
        val clean = note.trim().take(80)
        _uiState.update { state ->
            val filtered = state.viewer.bookmarks.filterNot { it.pageIndex == pageIndex }
            val updated = (filtered + PageBookmark(pageIndex = pageIndex, note = clean)).sortedBy { it.pageIndex }
            state.copy(
                viewer = state.viewer.copy(bookmarks = updated),
                toastMessage = "تم حفظ علامة الصفحة ${pageIndex + 1}"
            )
        }
        schedulePersistActiveDocumentData()
    }
    fun removePageBookmark(pageIndex: Int) {
        _uiState.update { state ->
            val updated = state.viewer.bookmarks.filterNot { it.pageIndex == pageIndex }
            state.copy(
                viewer = state.viewer.copy(bookmarks = updated),
                toastMessage = "تم حذف علامة الصفحة ${pageIndex + 1}"
            )
        }
        schedulePersistActiveDocumentData()
    }
    fun toggleScratchpad(visible: Boolean? = null) {
        _uiState.update { state ->
            val next = visible ?: !state.viewer.scratchpadVisible
            state.copy(viewer = state.viewer.copy(scratchpadVisible = next))
        }
    }
    fun setScratchpadStyle(style: ScratchpadStyle) {
        _uiState.update { it.copy(viewer = it.viewer.copy(scratchpadStyle = style)) }
    }
    fun toggleMiniCalculator(visible: Boolean? = null) {
        _uiState.update { state ->
            val next = visible ?: !state.viewer.showMiniCalculator
            state.copy(viewer = state.viewer.copy(showMiniCalculator = next))
        }
    }
    fun setDisplayFilter(f: DisplayFilter) = _uiState.update { it.copy(viewer = it.viewer.copy(displayFilter = f)) }
    fun setViewerMode(m: ViewerMode) = _uiState.update { it.copy(viewer = it.viewer.copy(viewerMode = m)) }
    fun setFitMode(f: FitMode) {
        _uiState.update { it.copy(viewer = it.viewer.copy(fitMode = f)) }
        if (_uiState.value.viewer.document?.type == DocumentType.PDF) {
            renderCurrentPdfPage(_uiState.value.viewer.currentPage)
        }
    }

    suspend fun searchInCurrentPdf(query: String): List<PdfSearchHit> =
        unifiedPdfEngine.searchText(query)
    fun toggleControlsVisible() = _uiState.update { it.copy(viewer = it.viewer.copy(controlsVisible = !it.viewer.controlsVisible)) }
    fun setControlsVisible(v: Boolean) = _uiState.update { it.copy(viewer = it.viewer.copy(controlsVisible = v)) }

    fun setSlideshowInterval(seconds: Int) {
        val sec = seconds.coerceIn(3, 30)
        val wasPlaying = _uiState.value.viewer.slideshowPlaying
        _uiState.update { it.copy(viewer = it.viewer.copy(slideshowIntervalSec = sec)) }
        if (wasPlaying) startSlideshowLoop(sec)
    }

    fun toggleSlideshow() {
        val playing = !_uiState.value.viewer.slideshowPlaying
        slideshowJob?.cancel()
        _uiState.update { it.copy(viewer = it.viewer.copy(slideshowPlaying = playing)) }
        if (playing) {
            startSlideshowLoop(_uiState.value.viewer.slideshowIntervalSec)
        }
    }

    private fun startSlideshowLoop(intervalSec: Int) {
        slideshowJob?.cancel()
        slideshowJob = viewModelScope.launch {
            while (true) {
                delay(intervalSec * 1000L)
                val v = _uiState.value.viewer
                if (!v.slideshowPlaying) break
                val total = (v.totalPages + v.extraBlankPages).coerceAtLeast(1)
                if (total > 1) goToPage((v.currentPage + 1) % total) else break
            }
        }
    }

    private fun schedulePersistActiveDocumentData() {
        persistAnnotationsJob?.cancel()
        persistAnnotationsJob = viewModelScope.launch(Dispatchers.IO) {
            delay(250L)
            persistActiveDocumentDataNow()
        }
    }

    private fun flushPersistActiveDocumentData() {
        persistAnnotationsJob?.cancel()
        val snap = _uiState.value.viewer
        val doc = snap.document ?: return
        viewModelScope.launch(Dispatchers.IO) {
            annotationsStore.saveDocumentData(
                localPath = doc.localPath,
                uriString = doc.uriString,
                data = PersistedDocumentData(
                    annotationsByPage = snap.annotationsByPage,
                    bookmarks = snap.bookmarks,
                    isRtlReading = snap.isRtlReading,
                    rotationDegrees = snap.rotationDegrees
                )
            )
        }
    }

    private fun persistActiveDocumentDataNow() {
        val snap = _uiState.value.viewer
        val doc = snap.document ?: return
        annotationsStore.saveDocumentData(
            localPath = doc.localPath,
            uriString = doc.uriString,
            data = PersistedDocumentData(
                annotationsByPage = snap.annotationsByPage,
                bookmarks = snap.bookmarks,
                isRtlReading = snap.isRtlReading,
                rotationDegrees = snap.rotationDegrees
            )
        )
    }

    fun toggleBookmark(docId: String) {
        val updated = _uiState.value.recentDocuments.map {
            if (it.id == docId) it.copy(isBookmarked = !it.isBookmarked) else it
        }
        settingsStore.saveRecentDocuments(updated)
        val active = _uiState.value.viewer.document
        _uiState.update {
            it.copy(
                recentDocuments = updated,
                viewer = if (active?.id == docId) it.viewer.copy(document = active.copy(isBookmarked = !active.isBookmarked)) else it.viewer
            )
        }
    }

    // --- Annotations & Math Toolkit (with Live Sync Broadcast) ---
    fun toggleAnnotationDock() {
        _uiState.update {
            val expanded = !it.viewer.toolbar.isExpanded
            it.copy(
                viewer = it.viewer.copy(
                    toolbar = it.viewer.toolbar.copy(
                        isExpanded = expanded,
                        activeTool = if (!expanded) AnnotationTool.NONE else it.viewer.toolbar.activeTool
                    )
                )
            )
        }
    }

    fun selectAnnotationTool(tool: AnnotationTool) {
        _uiState.update {
            it.copy(
                viewer = it.viewer.copy(
                    toolbar = it.viewer.toolbar.copy(
                        activeTool = tool,
                        showShapesBar = tool == AnnotationTool.SHAPE,
                        showMathSymbolsBar = tool == AnnotationTool.TEXT
                    ),
                    helpers = it.viewer.helpers.copy(
                        spotlightActive = tool == AnnotationTool.SPOTLIGHT,
                        magnifierActive = tool == AnnotationTool.MAGNIFIER
                    )
                )
            )
        }
    }

    fun selectShape(shape: GeometryShapeType) {
        _uiState.update {
            it.copy(
                viewer = it.viewer.copy(
                    toolbar = it.viewer.toolbar.copy(activeTool = AnnotationTool.SHAPE, activeShape = shape)
                )
            )
        }
    }

    fun selectInkColor(color: Color) = _uiState.update {
        it.copy(viewer = it.viewer.copy(toolbar = it.viewer.toolbar.copy(selectedColor = color)))
    }

    fun selectStrokeWidth(index: Int) = _uiState.update {
        it.copy(viewer = it.viewer.copy(toolbar = it.viewer.toolbar.copy(strokeWidthIndex = index.coerceIn(0, 2))))
    }

    fun toggleInkVisibility() = _uiState.update {
        it.copy(viewer = it.viewer.copy(toolbar = it.viewer.toolbar.copy(showInk = !it.viewer.toolbar.showInk)))
    }

    fun toggleSubBar(which: String) {
        _uiState.update {
            val tb = it.viewer.toolbar
            it.copy(
                viewer = it.viewer.copy(
                    toolbar = tb.copy(
                        showMathSymbolsBar = if (which == "symbols") !tb.showMathSymbolsBar else false,
                        showInstrumentsBar = if (which == "instruments") !tb.showInstrumentsBar else false,
                        showShapesBar = if (which == "shapes") !tb.showShapesBar else false,
                        showGridBar = if (which == "grid") !tb.showGridBar else false,
                        showHelpersBar = if (which == "helpers") !tb.showHelpersBar else false
                    )
                )
            )
        }
    }

    fun addAnnotationItem(item: PageAnnotationItem, fromRemoteSync: Boolean = false) {
        val resolvedItem = if (!fromRemoteSync && item is StrokeAnnotation && !item.isHighlighter && _uiState.value.viewer.autoShapeEnabled) {
            ShapeAutoRecognizer.tryRecognizeShape(item.points, item.colorArgb, item.widthNorm) ?: item
        } else {
            item
        }
        val page = _uiState.value.viewer.currentPage
        _uiState.update { state ->
            val map = state.viewer.annotationsByPage.toMutableMap()
            val cur = map[page] ?: PageAnnotationState()
            map[page] = cur.copy(items = cur.items + resolvedItem, redoStack = emptyList())
            state.copy(viewer = state.viewer.copy(annotationsByPage = map))
        }
        schedulePersistActiveDocumentData()
        if (!fromRemoteSync && _uiState.value.liveSync.isTeacherBroadcasting) {
            val action = when (resolvedItem) {
                is StrokeAnnotation -> "stroke"
                is ShapeAnnotation -> "shape"
                is TextStampAnnotation -> "text"
                is GraphStampAnnotation -> "graph"
            }
            broadcastSyncIfActive(
                LiveSyncEvent(
                    action = action,
                    pageIndex = page,
                    annotationJson = LiveSyncCodec.encodeAnnotation(resolvedItem)
                )
            )
        }
    }

    fun eraseNear(nx: Float, ny: Float) {
        val page = _uiState.value.viewer.currentPage
        val cur = _uiState.value.viewer.annotationsByPage[page] ?: return
        val remaining = cur.items.filterNot { item ->
            when (item) {
                is StrokeAnnotation -> item.points.any { p -> kotlin.math.hypot(p.x - nx, p.y - ny) < 0.045f }
                is ShapeAnnotation -> {
                    val cx = (item.start.x + item.end.x) * 0.5f
                    val cy = (item.start.y + item.end.y) * 0.5f
                    kotlin.math.hypot(cx - nx, cy - ny) < 0.08f || kotlin.math.hypot(item.start.x - nx, item.start.y - ny) < 0.05f
                }
                is TextStampAnnotation -> kotlin.math.hypot(item.position.x - nx, item.position.y - ny) < 0.07f
                is GraphStampAnnotation -> kotlin.math.hypot(item.center.x - nx, item.center.y - ny) < 0.14f
            }
        }
        if (remaining.size != cur.items.size) {
            _uiState.update { state ->
                val map = state.viewer.annotationsByPage.toMutableMap()
                map[page] = cur.copy(items = remaining)
                state.copy(viewer = state.viewer.copy(annotationsByPage = map))
            }
            schedulePersistActiveDocumentData()
        }
    }

    fun undoAnnotation(fromRemoteSync: Boolean = false) {
        val page = _uiState.value.viewer.currentPage
        val cur = _uiState.value.viewer.annotationsByPage[page] ?: return
        if (cur.items.isEmpty()) return
        val popped = cur.items.last()
        _uiState.update { state ->
            val map = state.viewer.annotationsByPage.toMutableMap()
            map[page] = cur.copy(items = cur.items.dropLast(1), redoStack = cur.redoStack + popped)
            state.copy(viewer = state.viewer.copy(annotationsByPage = map))
        }
        schedulePersistActiveDocumentData()
        if (!fromRemoteSync) broadcastSyncIfActive(LiveSyncEvent(action = "undo", pageIndex = page))
    }

    fun redoAnnotation() {
        val page = _uiState.value.viewer.currentPage
        val cur = _uiState.value.viewer.annotationsByPage[page] ?: return
        if (cur.redoStack.isEmpty()) return
        val restored = cur.redoStack.last()
        _uiState.update { state ->
            val map = state.viewer.annotationsByPage.toMutableMap()
            map[page] = cur.copy(items = cur.items + restored, redoStack = cur.redoStack.dropLast(1))
            state.copy(viewer = state.viewer.copy(annotationsByPage = map))
        }
        schedulePersistActiveDocumentData()
    }

    fun clearCurrentPageAnnotations(fromRemoteSync: Boolean = false) {
        val page = _uiState.value.viewer.currentPage
        _uiState.update { state ->
            val map = state.viewer.annotationsByPage.toMutableMap()
            val cur = map[page] ?: PageAnnotationState()
            map[page] = cur.copy(items = emptyList(), redoStack = emptyList())
            state.copy(viewer = state.viewer.copy(annotationsByPage = map), toastMessage = "تم مسح رسوم الصفحة الحالية")
        }
        schedulePersistActiveDocumentData()
        if (!fromRemoteSync) broadcastSyncIfActive(LiveSyncEvent(action = "clear", pageIndex = page))
    }

    fun setPageGrid(grid: GridOverlayType) {
        val page = _uiState.value.viewer.currentPage
        _uiState.update { state ->
            val map = state.viewer.annotationsByPage.toMutableMap()
            val cur = map[page] ?: PageAnnotationState()
            map[page] = cur.copy(gridOverlay = grid)
            state.copy(viewer = state.viewer.copy(annotationsByPage = map))
        }
        schedulePersistActiveDocumentData()
    }

    fun updateInstruments(transform: (MathInstrumentState) -> MathInstrumentState) {
        _uiState.update { it.copy(viewer = it.viewer.copy(instruments = transform(it.viewer.instruments))) }
    }

    fun updateHelpers(transform: (PresentationHelpersState) -> PresentationHelpersState, fromRemoteSync: Boolean = false) {
        val prev = _uiState.value.viewer.helpers
        val next = transform(prev)
        _uiState.update { it.copy(viewer = it.viewer.copy(helpers = next)) }
        if (!fromRemoteSync && _uiState.value.liveSync.isTeacherBroadcasting) {
            if (next.blackScreen != prev.blackScreen) {
                broadcastSyncIfActive(LiveSyncEvent(action = "black"))
            }
            if (next.freezeScreen != prev.freezeScreen) {
                broadcastSyncIfActive(LiveSyncEvent(action = "freeze"))
            }
            if (next.laserPoint != prev.laserPoint) {
                val now = System.currentTimeMillis()
                if (next.laserPoint == null) {
                    broadcastSyncIfActive(LiveSyncEvent(action = "laser_off"))
                } else if (now - lastSyncedLaserTs >= 50L) {
                    lastSyncedLaserTs = now
                    broadcastSyncIfActive(LiveSyncEvent(action = "laser", x = next.laserPoint.x, y = next.laserPoint.y))
                }
            }
        }
    }

    fun toggleClassTimer() {
        val h = _uiState.value.viewer.helpers
        val nextRunning = !h.timerRunning
        timerJob?.cancel()
        _uiState.update {
            it.copy(viewer = it.viewer.copy(helpers = h.copy(timerVisible = true, timerRunning = nextRunning)))
        }
        if (nextRunning) {
            timerJob = viewModelScope.launch {
                while (true) {
                    delay(1000L)
                    val rem = _uiState.value.viewer.helpers.timerRemainingSeconds
                    if (rem <= 1) {
                        _uiState.update {
                            it.copy(
                                viewer = it.viewer.copy(helpers = it.viewer.helpers.copy(timerRemainingSeconds = 0, timerRunning = false)),
                                toastMessage = "انتهى مؤقت الحصة!"
                            )
                        }
                        break
                    }
                    _uiState.update {
                        it.copy(viewer = it.viewer.copy(helpers = it.viewer.helpers.copy(timerRemainingSeconds = rem - 1)))
                    }
                }
            }
        }
    }

    fun resetClassTimer(seconds: Int = 300) {
        timerJob?.cancel()
        _uiState.update {
            it.copy(viewer = it.viewer.copy(helpers = it.viewer.helpers.copy(timerVisible = true, timerRunning = false, timerRemainingSeconds = seconds)))
        }
    }

    // --- Export & Offline PDF Utilities Suite ---
    fun exportCurrentPagePng() {
        val v = _uiState.value.viewer
        val bmp = v.currentPageBitmap ?: Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.WHITE)
        }
        val ann = v.annotationsByPage[v.currentPage] ?: PageAnnotationState()
        val name = v.document?.name ?: "Slide"
        viewModelScope.launch {
            val res = PdfExportEngine.exportAnnotatedPageAsPng(ctx, bmp, ann, name, v.currentPage + 1)
            res.onSuccess { file ->
                registerExportedFile(file, DocumentType.IMAGE)
                showToast("تم حفظ الصفحة كصورة PNG: ${file.name}")
            }.onFailure { showToast("فشل تصدير الصورة: ${it.message}") }
        }
    }

    fun exportFlattenedPdf() {
        val v = _uiState.value.viewer
        val doc = v.document ?: return
        if (doc.type != DocumentType.PDF) {
            exportCurrentPagePng()
            return
        }
        viewModelScope.launch {
            showToast("جارٍ دمج الشرح داخل ملف PDF جديد...")
            val res = PdfExportEngine.exportFlattenedPdf(
                context = ctx,
                sourceUriString = doc.uriString,
                sourceLocalPath = doc.localPath,
                sourceName = doc.name,
                annotationsByPage = v.annotationsByPage,
                extraBlankPages = v.extraBlankPages
            )
            res.onSuccess { file ->
                registerExportedFile(file, DocumentType.PDF)
                showToast("تم تصدير PDF مشروح: ${file.name}")
            }.onFailure { showToast("فشل تصدير PDF: ${it.message}") }
        }
    }

    fun exportAnnotatedPdfToUsb() {
        val v = _uiState.value.viewer
        val doc = v.document ?: return
        viewModelScope.launch {
            showToast("جارٍ تجهيز الملف المشروح للحفظ على فلاشة USB...")
            val exportedFile = if (doc.type == DocumentType.PDF) {
                PdfExportEngine.exportFlattenedPdf(
                    context = ctx,
                    sourceUriString = doc.uriString,
                    sourceLocalPath = doc.localPath,
                    sourceName = doc.name,
                    annotationsByPage = v.annotationsByPage,
                    extraBlankPages = v.extraBlankPages
                ).getOrNull()
            } else {
                val bmp = v.currentPageBitmap ?: return@launch
                val ann = v.annotationsByPage[v.currentPage] ?: PageAnnotationState()
                PdfExportEngine.exportAnnotatedPageAsPng(ctx, bmp, ann, doc.name, v.currentPage + 1).getOrNull()
            }
            if (exportedFile == null) {
                showToast("تعذر تجهيز الملف للتصدير")
                return@launch
            }
            val directDir = _uiState.value.usb.volumes.firstOrNull { !it.path.isNullOrBlank() && File(it.path).canWrite() }?.path
            val safTree = _uiState.value.usb.volumes.firstOrNull { !it.persistedTreeUri.isNullOrBlank() }?.persistedTreeUri
                ?: settingsStore.loadPersistedUsbTreeUris().firstOrNull()
            val mime = if (exportedFile.extension.equals("png", true)) "image/png" else "application/pdf"
            PdfExportEngine.saveFileToUsbOrSaf(ctx, exportedFile, directDir, safTree, mime)
                .onSuccess { dest -> showToast("تم الحفظ بنجاح: $dest") }
                .onFailure { err -> showToast(err.message ?: "تعذر الحفظ على الفلاشة — تم حفظ نسخة محلية داخل الجهاز") }
        }
    }

    fun convertImagesToPdfAdvanced(uris: List<Uri>, title: String, landscape: Boolean, marginPx: Int, fillPage: Boolean) {
        viewModelScope.launch {
            val cancel = AtomicBoolean(false)
            pdfUtilityCancelFlag = cancel
            _uiState.update { it.copy(isPdfUtilityBusy = true, pdfUtilityProgress = 0.05f, pdfUtilityOutcome = null) }
            val res = PdfUtilitiesEngine.imagesToPdfAdvanced(
                ctx, uris, title, landscape, marginPx, fillPage, cancelFlag = cancel
            ) { p -> _uiState.update { it.copy(pdfUtilityProgress = p) } }
            _uiState.update { it.copy(isPdfUtilityBusy = false, pdfUtilityProgress = null) }
            res.onSuccess { file ->
                val reg = registerExportedFileAndReturn(file, DocumentType.PDF, "صور إلى PDF")
                _uiState.update {
                    it.copy(
                        showImagesToPdfDialog = false,
                        pdfUtilityOutcome = PdfUtilityOutcome(
                            document = reg,
                            summaryMessage = "تم إنشاء PDF من ${uris.size} صورة بنجاح (${file.name})"
                        )
                    )
                }
            }.onFailure { err ->
                if (cancel.get()) return@onFailure
                showToast("تعذر التحويل: ${err.message}")
            }
        }
    }

    fun mergePdfDocuments(docs: List<RecentDocument>, title: String) {
        viewModelScope.launch {
            val cancel = AtomicBoolean(false)
            pdfUtilityCancelFlag = cancel
            _uiState.update { it.copy(isPdfUtilityBusy = true, pdfUtilityProgress = 0.05f, pdfUtilityOutcome = null) }
            val res = PdfUtilitiesEngine.mergePdfs(
                ctx, docs, title, _uiState.value.deviceProfile.maxRenderWidthPx, cancelFlag = cancel
            ) { p -> _uiState.update { it.copy(pdfUtilityProgress = p) } }
            _uiState.update { it.copy(isPdfUtilityBusy = false, pdfUtilityProgress = null) }
            res.onSuccess { file ->
                val reg = registerExportedFileAndReturn(file, DocumentType.PDF, "دمج PDF")
                _uiState.update {
                    it.copy(
                        showMergePdfDialog = false,
                        pdfUtilityOutcome = PdfUtilityOutcome(
                            document = reg,
                            summaryMessage = "تم دمج ${docs.size} ملفات PDF بنجاح (${file.name})"
                        )
                    )
                }
            }.onFailure { err ->
                if (cancel.get()) return@onFailure
                showToast("فشل دمج PDF: ${err.message}")
            }
        }
    }

    fun splitPdfDocument(doc: RecentDocument, rangeExpr: String, title: String) {
        viewModelScope.launch {
            val cancel = AtomicBoolean(false)
            pdfUtilityCancelFlag = cancel
            _uiState.update { it.copy(isPdfUtilityBusy = true, pdfUtilityProgress = 0.05f, pdfUtilityOutcome = null) }
            val res = PdfUtilitiesEngine.splitPdf(
                ctx, doc, rangeExpr, title, _uiState.value.deviceProfile.maxRenderWidthPx, cancelFlag = cancel
            ) { p -> _uiState.update { it.copy(pdfUtilityProgress = p) } }
            _uiState.update { it.copy(isPdfUtilityBusy = false, pdfUtilityProgress = null) }
            res.onSuccess { file ->
                val reg = registerExportedFileAndReturn(file, DocumentType.PDF, "تقسيم PDF")
                _uiState.update {
                    it.copy(
                        showSplitPdfDialog = false,
                        pdfUtilityOutcome = PdfUtilityOutcome(
                            document = reg,
                            summaryMessage = "تم استخراج الصفحات بنجاح (${file.name})"
                        )
                    )
                }
            }.onFailure { err ->
                if (cancel.get()) return@onFailure
                showToast("تعذر التقسيم: ${err.message}")
            }
        }
    }

    fun compressPdfDocument(doc: RecentDocument, preset: PdfCompressionPreset, title: String) {
        viewModelScope.launch {
            val cancel = AtomicBoolean(false)
            pdfUtilityCancelFlag = cancel
            _uiState.update { it.copy(isPdfUtilityBusy = true, pdfUtilityProgress = 0.05f, pdfUtilityOutcome = null) }
            val res = PdfUtilitiesEngine.compressPdf(ctx, doc, preset, title, cancelFlag = cancel) { p ->
                _uiState.update { it.copy(pdfUtilityProgress = p) }
            }
            _uiState.update { it.copy(isPdfUtilityBusy = false, pdfUtilityProgress = null) }
            res.onSuccess { (file, newBytes) ->
                val reg = registerExportedFileAndReturn(file, DocumentType.PDF, "PDF مضغوط")
                val mb = String.format("%.2f MB", newBytes / (1024.0 * 1024.0))
                _uiState.update {
                    it.copy(
                        showCompressPdfDialog = false,
                        pdfUtilityOutcome = PdfUtilityOutcome(
                            document = reg,
                            summaryMessage = "تم ضغط الملف بنجاح — الحجم الجديد: $mb"
                        )
                    )
                }
            }.onFailure { err ->
                if (cancel.get()) return@onFailure
                showToast("تعذر الضغط: ${err.message}")
            }
        }
    }

    fun applyPdfPageManager(doc: RecentDocument, zeroBasedOrder: List<Int>, title: String) {
        viewModelScope.launch {
            val cancel = AtomicBoolean(false)
            pdfUtilityCancelFlag = cancel
            _uiState.update { it.copy(isPdfUtilityBusy = true, pdfUtilityProgress = 0.05f, pdfUtilityOutcome = null) }
            val res = PdfUtilitiesEngine.rebuildPdfWithPages(
                ctx, doc, zeroBasedOrder, title, _uiState.value.deviceProfile.maxRenderWidthPx, cancelFlag = cancel
            ) { p -> _uiState.update { it.copy(pdfUtilityProgress = p) } }
            _uiState.update { it.copy(isPdfUtilityBusy = false, pdfUtilityProgress = null) }
            res.onSuccess { file ->
                val reg = registerExportedFileAndReturn(file, DocumentType.PDF, "تعديل الصفحات")
                _uiState.update {
                    it.copy(
                        showPageManagerDialog = false,
                        pdfUtilityOutcome = PdfUtilityOutcome(
                            document = reg,
                            summaryMessage = "تم حفظ الملف بعدد ${zeroBasedOrder.size} صفحة (${file.name})"
                        )
                    )
                }
            }.onFailure { err ->
                if (cancel.get()) return@onFailure
                showToast("تعذر حفظ الصفحات: ${err.message}")
            }
        }
    }

    fun extractPdfPageAsPng(doc: RecentDocument, pageIndex: Int) {
        viewModelScope.launch {
            _uiState.update { it.copy(isPdfUtilityBusy = true, pdfUtilityProgress = 0.4f) }
            val res = PdfUtilitiesEngine.extractSinglePagePng(ctx, doc, pageIndex)
            _uiState.update { it.copy(isPdfUtilityBusy = false, pdfUtilityProgress = null) }
            res.onSuccess { file ->
                val reg = registerExportedFileAndReturn(file, DocumentType.IMAGE, "صفحة PNG")
                _uiState.update {
                    it.copy(
                        pdfUtilityOutcome = PdfUtilityOutcome(
                            document = reg,
                            summaryMessage = "تم استخراج الصفحة ${pageIndex + 1} كصورة PNG (${file.name})"
                        )
                    )
                }
            }.onFailure { err -> showToast("تعذر استخراج الصفحة كصورة: ${err.message}") }
        }
    }

    fun shareDocumentExternally(doc: RecentDocument) {
        viewModelScope.launch {
            val mime = when (doc.type) {
                DocumentType.PDF -> "application/pdf"
                DocumentType.IMAGE -> "image/*"
                DocumentType.TEXT -> "text/plain"
                DocumentType.OFFICE -> "*/*"
            }
            val shareUri: Uri? = withContext(Dispatchers.IO) {
                val local = doc.localPath?.let { File(it) }
                if (local != null && local.exists() && local.canRead()) {
                    try {
                        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", local)
                    } catch (_: Exception) {
                        // Fallback for non-standard mount paths on Android 15: copy into cacheDir/shared_temp
                        val tmpDir = File(ctx.cacheDir, "shared_temp").apply { mkdirs() }
                        val safe = doc.name.replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF -]"), "_")
                        val copy = File(tmpDir, safe)
                        runCatching {
                            local.inputStream().use { ins -> FileOutputStream(copy).use { fos -> ins.copyTo(fos, 32 * 1024) } }
                            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", copy)
                        }.getOrNull()
                    }
                } else {
                    val parsed = runCatching { Uri.parse(doc.uriString) }.getOrNull()
                    if (parsed?.scheme == "content") {
                        // Copy into cacheDir/shared_temp so FileProvider grants reliable read access across Android 15 apps
                        val tmpDir = File(ctx.cacheDir, "shared_temp").apply { mkdirs() }
                        val safe = doc.name.replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF -]"), "_")
                        val copy = File(tmpDir, safe)
                        val copied = runCatching {
                            ctx.contentResolver.openInputStream(parsed)?.use { ins ->
                                FileOutputStream(copy).use { fos -> ins.copyTo(fos, 32 * 1024) }
                            }
                            if (copy.exists() && copy.length() > 0L) {
                                FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", copy)
                            } else parsed
                        }.getOrNull()
                        copied ?: parsed
                    } else null
                }
            }
            if (shareUri == null) {
                showToast("تعذر تحضير الملف للمشاركة")
                return@launch
            }
            try {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    putExtra(Intent.EXTRA_SUBJECT, doc.effectiveTitle)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(Intent.createChooser(intent, "مشاركة ${doc.effectiveTitle}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                showToast("تعذرت المشاركة: ${e.message}")
            }
        }
    }

    // --- Live Collaborative PDF Sync + Local Portal Server ---
    fun startLivePdfSyncDeck(targetIp: String, pin: String, doc: RecentDocument) {
        val local = doc.localPath?.let { File(it) }
        if (local == null || !local.exists()) {
            showToast("الملف غير محفوظ محلياً للمزامنة")
            return
        }
        saveLastRemoteIp(targetIp)
        viewModelScope.launch {
            _uiState.update { it.copy(uploadProgress = 0.04f) }
            val cancel = AtomicBoolean(false)
            uploadCancelFlag = cancel
            val res = LanClient.uploadFile(targetIp, pin, local, doc.name, autoOpen = true, cancelFlag = cancel) { p ->
                _uiState.update { it.copy(uploadProgress = p) }
            }
            _uiState.update { it.copy(uploadProgress = null) }
            res.onSuccess {
                _uiState.update {
                    it.copy(
                        liveSync = LiveSyncState(
                            isTeacherBroadcasting = true,
                            targetIp = targetIp,
                            targetPin = pin,
                            lastSyncSummary = "يبث إلى $targetIp"
                        )
                    )
                }
                openRecentDocument(doc, expandAnnotations = true)
                showToast("بدأ الشرح الحي المتزامن مع البروجكتور ($targetIp)!")
            }.onFailure {
                showToast("تعذر بدء المزامنة الحية: ${it.message}")
            }
        }
    }

    fun toggleLivePdfSyncInViewer() {
        val cur = _uiState.value.liveSync
        if (cur.isTeacherBroadcasting) {
            stopLivePdfSync()
            return
        }
        val doc = _uiState.value.viewer.document ?: return
        val peer = _uiState.value.network.discoveredPeers.firstOrNull { it.isProjector }
            ?: _uiState.value.network.discoveredPeers.firstOrNull()
        val ip = peer?.ip ?: _uiState.value.preferences.lastRemoteTargetIp.ifBlank {
            _uiState.value.network.hotspotGatewayIp ?: "192.168.43.1"
        }
        val pin = peer?.pinHint?.takeIf { it.isNotBlank() } ?: _uiState.value.preferences.pairingPin
        startLivePdfSyncDeck(ip, pin, doc)
    }

    fun stopLivePdfSync() {
        _uiState.update { it.copy(liveSync = LiveSyncState()) }
        showToast("تم إيقاف المزامنة الحية")
    }

    private fun broadcastSyncIfActive(event: LiveSyncEvent) {
        val sync = _uiState.value.liveSync
        if (!sync.isTeacherBroadcasting || sync.targetIp.isBlank()) return
        viewModelScope.launch {
            LanClient.sendLiveSyncEvent(sync.targetIp, sync.targetPin, event)
        }
    }

    private fun handleIncomingLiveSyncEvent(ev: LiveSyncEvent) {
        viewModelScope.launch(Dispatchers.Main) {
            _uiState.update { it.copy(liveSync = it.liveSync.copy(isProjectorReceivingSync = true, lastSyncSummary = ev.action)) }
            when (ev.action) {
                "page" -> ev.pageIndex?.let { goToPage(it, fromRemoteSync = true) }
                "zoom" -> ev.zoom?.let { setZoom(it, fromRemoteSync = true) }
                "laser" -> {
                    val x = ev.x ?: return@launch
                    val y = ev.y ?: return@launch
                    val pt = NormPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
                    updateHelpers({ it.copy(laserPoint = pt, laserTrail = (it.laserTrail + pt).takeLast(14)) }, fromRemoteSync = true)
                }
                "laser_off" -> updateHelpers({ it.copy(laserPoint = null, laserTrail = emptyList()) }, fromRemoteSync = true)
                "black" -> updateHelpers({ it.copy(blackScreen = !it.blackScreen) }, fromRemoteSync = true)
                "freeze" -> updateHelpers({ it.copy(freezeScreen = !it.freezeScreen) }, fromRemoteSync = true)
                "undo" -> undoAnnotation(fromRemoteSync = true)
                "clear" -> clearCurrentPageAnnotations(fromRemoteSync = true)
                "stroke", "shape", "text", "graph" -> {
                    ev.pageIndex?.let { targetPage ->
                        if (targetPage != _uiState.value.viewer.currentPage) goToPage(targetPage, fromRemoteSync = true)
                    }
                    LiveSyncCodec.decodeAnnotation(ev.annotationJson)?.let { item ->
                        addAnnotationItem(item, fromRemoteSync = true)
                    }
                }
            }
        }
    }

    fun startLocalPortalServer() {
        if (portalServer?.isRunning == true) {
            refreshNetworkInfo()
            return
        }
        val server = LocalPortalServer(
            context = ctx,
            port = 8080,
            pinProvider = { _uiState.value.preferences.pairingPin },
            deviceTitleProvider = {
                val p = _uiState.value.deviceProfile
                if (p.isProjectorOrTv) "بروجكتور (${p.modelLabel})" else "هاتف (${p.modelLabel})"
            },
            statusProvider = {
                val v = _uiState.value.viewer
                val name = v.document?.name ?: "الشاشة الرئيسية"
                val page = "${v.currentPage + 1}/${(v.totalPages + v.extraBlankPages).coerceAtLeast(1)}"
                name to page
            },
            filesProvider = { _uiState.value.recentDocuments },
            onFileUploaded = { file, autoOpen ->
                viewModelScope.launch {
                    val docType = UsbMonitorAndExplorer.inferDocType(file.name, null) ?: DocumentType.PDF
                    registerExportedFile(file, docType, source = "مستلم عبر الشبكة")
                    if (autoOpen) openLocalFile(file, sourceLabel = "مستلم عبر الشبكة")
                    showToast("تم استلام ملف: ${file.name}")
                }
            },
            onRemoteCommand = { cmd -> handleIncomingRemoteCommand(cmd) },
            onScreenFrameReceived = { frame -> handleIncomingScreenFrame(frame) },
            onLiveSyncEvent = { ev -> handleIncomingLiveSyncEvent(ev) },
            onKeystoneReceived = { json ->
                viewModelScope.launch(Dispatchers.Main) {
                    val updated = KeystoneProjectionEngine.applyJsonToState(json, _uiState.value.keystone)
                    if (updated != null) {
                        updateKeystone(updated)
                        showToast("تم تطبيق تصحيح الزوايا القادم من الهاتف!")
                    }
                }
            }
        )
        portalServer = server
        transportManager.startResumableReceiver(
            pinProvider = { _uiState.value.preferences.pairingPin },
            onFileReceived = { savedFile ->
                viewModelScope.launch {
                    if (!savedFile.name.endsWith(".apk", ignoreCase = true)) {
                        val docType = UsbMonitorAndExplorer.inferDocType(savedFile.name, null) ?: DocumentType.PDF
                        registerExportedFile(savedFile, docType, source = "مستلم بسرعة عالية")
                        openLocalFile(savedFile, sourceLabel = "مستلم بسرعة عالية")
                    }
                    showToast("تم استلام: ${savedFile.name}")
                }
            }
        )
        h264Receiver.start {
            viewModelScope.launch(Dispatchers.Main) {
                if (_uiState.value.currentScreen != AppScreen.CAST_RECEIVER_FULLSCREEN) {
                    navigateTo(AppScreen.CAST_RECEIVER_FULLSCREEN)
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            server.start()
            refreshNetworkInfo()
        }
    }

    fun toggleLocalPortalServer() {
        if (portalServer?.isRunning == true) portalServer?.stop() else startLocalPortalServer()
        refreshNetworkInfo()
    }

    fun refreshNetworkInfo() {
        val prevPeers = _uiState.value.network.discoveredPeers
        val rawSnap = NetworkUtils.inspectNetwork(
            serverRunning = portalServer?.isRunning == true,
            serverPort = 8080,
            pairingPin = _uiState.value.preferences.pairingPin
        )
        val rec = SmartTransferOrchestrator.recommendBestMode(prevPeers, rawSnap.isHotspotLikely, rawSnap.localIp)
        val bestCh = transportManager.selectBestChannel(rawSnap.isHotspotLikely, prevPeers, rawSnap.localIp)
        _uiState.update {
            it.copy(
                network = rawSnap.copy(discoveredPeers = prevPeers, recommendedMode = rec),
                activeTransportChannel = bestCh
            )
        }
    }

    fun regeneratePin() {
        val pin = settingsStore.regeneratePin()
        val updatedPrefs = _uiState.value.preferences.copy(pairingPin = pin)
        _uiState.update { it.copy(preferences = updatedPrefs) }
        refreshNetworkInfo()
    }

    private fun handleIncomingRemoteCommand(cmd: RemoteCommandEvent) {
        viewModelScope.launch(Dispatchers.Main) {
            when (cmd.action) {
                "next" -> nextPage()
                "prev" -> prevPage()
                "zoom_in" -> zoomIn()
                "zoom_out" -> zoomOut()
                "black" -> updateHelpers({ it.copy(blackScreen = !it.blackScreen) }, fromRemoteSync = true)
                "freeze" -> updateHelpers({ it.copy(freezeScreen = !it.freezeScreen) }, fromRemoteSync = true)
                "home" -> navigateTo(AppScreen.HOME)
                "jump" -> cmd.page?.let { goToPage(it, fromRemoteSync = true) }
                "laser" -> {
                    val x = cmd.x ?: return@launch
                    val y = cmd.y ?: return@launch
                    val pt = NormPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
                    updateHelpers({ it.copy(laserPoint = pt, laserTrail = (it.laserTrail + pt).takeLast(14)) }, fromRemoteSync = true)
                }
                "laser_off" -> updateHelpers({ it.copy(laserPoint = null, laserTrail = emptyList()) }, fromRemoteSync = true)
            }
        }
    }

    private fun handleIncomingScreenFrame(frame: ReceivedFrame) {
        frameCounter++
        val now = System.currentTimeMillis()
        val elapsed = now - fpsWindowStart
        val currentFps = if (elapsed >= 1000L) {
            val calculated = ((frameCounter * 1000L) / elapsed).toInt()
            frameCounter = 0
            fpsWindowStart = now
            calculated
        } else {
            _uiState.value.castReceiver.fps
        }
        val latency = (frame.receivedAtMillis - frame.sentTimestampMillis).coerceIn(0L, 999L)
        _uiState.update { state ->
            val autoEnterFullscreen = !state.castReceiver.isReceiving &&
                state.currentScreen != AppScreen.CAST_RECEIVER_FULLSCREEN
            state.copy(
                currentScreen = if (autoEnterFullscreen) AppScreen.CAST_RECEIVER_FULLSCREEN else state.currentScreen,
                castReceiverFrame = frame.bitmap,
                castReceiver = CastReceiverState(
                    isReceiving = true,
                    lastFrameMillis = now,
                    fps = currentFps.coerceAtLeast(1),
                    frameWidth = frame.width,
                    frameHeight = frame.height,
                    latencyMs = latency
                )
            )
        }
    }

    fun disconnectCastReceiver() {
        _uiState.update {
            it.copy(
                castReceiverFrame = null,
                castReceiver = CastReceiverState(isReceiving = false),
                currentScreen = if (it.currentScreen == AppScreen.CAST_RECEIVER_FULLSCREEN) AppScreen.CAST_SHARE else it.currentScreen
            )
        }
    }

    fun pingTargetDevice(ip: String) {
        saveLastRemoteIp(ip)
        viewModelScope.launch {
            val res = LanClient.pingDevice(ip)
            res.onSuccess { status ->
                _uiState.update { it.copy(remoteStatusMessage = "متصل بـ ${status.deviceName} • ${status.documentName} (${status.pageText})") }
            }.onFailure {
                _uiState.update { it.copy(remoteStatusMessage = "تعذر الاتصال بـ $ip — تأكد من ربط الجهازين بنفس الشبكة/Hotspot") }
            }
        }
    }

    fun sendRemoteAction(ip: String, pin: String, action: String, x: Float? = null, y: Float? = null) {
        saveLastRemoteIp(ip)
        viewModelScope.launch { LanClient.sendRemoteCommand(ip, pin, action, x, y) }
    }

    fun sendDocumentToPeer(ip: String, pin: String, doc: RecentDocument, autoOpen: Boolean) {
        saveLastRemoteIp(ip)
        val local = doc.localPath?.let { File(it) }
        if (local == null || !local.exists()) {
            showToast("الملف غير محفوظ محلياً للإرسال")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(uploadProgress = 0.02f) }
            val cancel = AtomicBoolean(false)
            uploadCancelFlag = cancel
            val res = LanClient.uploadFile(ip, pin, local, doc.name, autoOpen, cancelFlag = cancel) { p ->
                _uiState.update { it.copy(uploadProgress = p) }
            }
            _uiState.update { it.copy(uploadProgress = null) }
            res.onSuccess { showToast("تم إرسال ${doc.name} بنجاح إلى $ip") }
                .onFailure { showToast("فشل الإرسال: ${it.message}") }
        }
    }

    fun cancelUpload() {
        uploadCancelFlag?.set(true)
        _uiState.update { it.copy(uploadProgress = null) }
    }

    fun fetchPeerFiles(ip: String) {
        saveLastRemoteIp(ip)
        viewModelScope.launch {
            LanClient.fetchRemoteFiles(ip)
                .onSuccess { list -> _uiState.update { it.copy(remoteFiles = list) } }
                .onFailure { showToast("تعذر جلب ملفات الجهاز الآخر") }
        }
    }

    fun downloadPeerFile(ip: String, item: RemoteFileInfo) {
        viewModelScope.launch {
            val dir = File(ctx.filesDir, "received").apply { mkdirs() }
            val dest = File(dir, item.name)
            LanClient.downloadRemoteFile(ip, item.id, dest)
                .onSuccess { file ->
                    openLocalFile(file, sourceLabel = "تنزيل عبر الشبكة")
                    showToast("تم تنزيل ${file.name}")
                }
                .onFailure { showToast("فشل التنزيل: ${it.message}") }
        }
    }

    private fun saveLastRemoteIp(ip: String) {
        if (ip.isBlank() || ip == _uiState.value.preferences.lastRemoteTargetIp) return
        val updated = _uiState.value.preferences.copy(lastRemoteTargetIp = ip)
        settingsStore.savePreferences(updated)
        _uiState.update { it.copy(preferences = updated) }
    }

    // --- Universal 4-Layer USB Explorer ---
    fun refreshUsbDevices() {
        viewModelScope.launch {
            val trees = settingsStore.loadPersistedUsbTreeUris()
            val (volumes, hw) = usbStorageEngine.discoverAllVolumes(trees)
            _uiState.update { prev ->
                val justFoundVolume = prev.usb.volumes.isEmpty() && volumes.isNotEmpty()
                prev.copy(
                    usb = prev.usb.copy(
                        volumes = volumes,
                        hardwareDevices = hw,
                        showAutoAttachBanner = prev.usb.showAutoAttachBanner || justFoundVolume
                    )
                )
            }
        }
    }

    fun requestRawUsbPermission(deviceName: String?) {
        val triggered = if (!deviceName.isNullOrBlank()) {
            usbExplorer.requestUsbPermissionByDeviceName(deviceName)
        } else {
            usbExplorer.requestUsbPermissionForAllMassStorage() > 0
        }
        if (!triggered) {
            refreshUsbDevices()
            showToast("تم فحص منفذ USB — إن لم تظهر الفلاشة جرّب زر (مجلد SAF)")
        } else {
            showToast("يرجى الموافقة على إذن فلاشة USB الظاهر على الشاشة")
        }
    }

    fun onUsbTreeGranted(uri: Uri) {
        try {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
        settingsStore.addPersistedUsbTreeUri(uri.toString())
        refreshUsbDevices()
        browseSafTree(uri.toString(), "فلاشة USB (SAF)")
    }

    fun browseDirectVolume(volume: UsbVolumeInfo) {
        // Unified Phase 4 USB Browsing: libaums (FAT32 / exFAT / NTFS Read-Only) + Raw SCSI fallback + OS/SAF!
        if (volume.id.startsWith("libaums_") ||
            (volume.rawDeviceName != null && volume.engineType in setOf(UsbEngineType.RAW_FAT32, UsbEngineType.RAW_EXFAT, UsbEngineType.LIBAUMS_NTFS_RO))
        ) {
            viewModelScope.launch {
                _uiState.update { it.copy(usb = it.usb.copy(isLoading = true)) }
                val items = usbStorageEngine.browseVolumeRoot(volume)
                _uiState.update {
                    it.copy(
                        usb = it.usb.copy(
                            activeBrowseLabel = volume.label,
                            activeEngineBadge = volume.engineType.arabicBadge,
                            activeRawDeviceName = volume.rawDeviceName,
                            activeDirectPath = if (volume.id.startsWith("libaums_")) "/" else null,
                            activeTreeUri = null,
                            rawClusterStack = listOf(0L),
                            folderStack = if (volume.id.startsWith("libaums_")) listOf("/") else emptyList(),
                            entries = items,
                            isLoading = false
                        )
                    )
                }
            }
            return
        }

        if (volume.persistedTreeUri != null) {
            browseSafTree(volume.persistedTreeUri, volume.label)
            return
        }
        val path = volume.path ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(usb = it.usb.copy(isLoading = true)) }
            val items = usbExplorer.listFilesInDirectPath(path)
            _uiState.update {
                it.copy(
                    usb = it.usb.copy(
                        activeBrowseLabel = volume.label,
                        activeEngineBadge = volume.engineType.arabicBadge,
                        activeDirectPath = path,
                        activeRawDeviceName = null,
                        activeTreeUri = null,
                        folderStack = listOf(path),
                        entries = items,
                        isLoading = false
                    )
                )
            }
        }
    }

    fun browseSafTree(treeUri: String, label: String, docId: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(usb = it.usb.copy(isLoading = true)) }
            val items = usbExplorer.listFilesInSafTree(treeUri, docId)
            val rootId = docId ?: DocumentsContract.getTreeDocumentId(Uri.parse(treeUri))
            val nextStack = if (docId == null) listOf(rootId) else _uiState.value.usb.folderStack + rootId
            _uiState.update {
                it.copy(
                    usb = it.usb.copy(
                        activeBrowseLabel = label,
                        activeEngineBadge = UsbEngineType.ANDROID_SAF.arabicBadge,
                        activeDirectPath = null,
                        activeRawDeviceName = null,
                        activeTreeUri = treeUri,
                        folderStack = nextStack,
                        entries = items,
                        isLoading = false
                    )
                )
            }
        }
    }

    fun openUsbEntry(entry: UsbFileEntry) {
        val usb = _uiState.value.usb
        if (entry.isDirectory) {
            if (entry.uriString.startsWith("libaums://") && entry.rawDeviceName != null) {
                viewModelScope.launch {
                    _uiState.update { it.copy(usb = it.usb.copy(isLoading = true)) }
                    val items = usbStorageEngine.browseChildFolder(entry)
                    val nextPath = entry.localPath ?: "/"
                    _uiState.update {
                        it.copy(
                            usb = it.usb.copy(
                                activeDirectPath = nextPath,
                                folderStack = it.usb.folderStack + nextPath,
                                entries = items,
                                isLoading = false
                            )
                        )
                    }
                }
                return
            }
            if (usb.activeRawDeviceName != null) {
                viewModelScope.launch {
                    _uiState.update { it.copy(usb = it.usb.copy(isLoading = true)) }
                    val items = usbExplorer.rawBridge.listDirectory(usb.activeRawDeviceName, entry.rawCluster)
                    _uiState.update {
                        it.copy(
                            usb = it.usb.copy(
                                rawClusterStack = it.usb.rawClusterStack + entry.rawCluster,
                                entries = items,
                                isLoading = false
                            )
                        )
                    }
                }
            } else if (usb.activeDirectPath != null && entry.localPath != null) {
                viewModelScope.launch {
                    val items = usbExplorer.listFilesInDirectPath(entry.localPath)
                    _uiState.update {
                        it.copy(
                            usb = it.usb.copy(
                                activeDirectPath = entry.localPath,
                                folderStack = it.usb.folderStack + entry.localPath,
                                entries = items
                            )
                        )
                    }
                }
            } else if (usb.activeTreeUri != null) {
                val docId = DocumentsContract.getDocumentId(Uri.parse(entry.uriString))
                browseSafTree(usb.activeTreeUri, usb.activeBrowseLabel ?: "USB", docId)
            }
            return
        }

        val docType = entry.docType
        if (docType == null) {
            showToast("نوع الملف غير مدعوم مباشرة: ${entry.name}")
            return
        }

        if (entry.rawDeviceName != null) {
            viewModelScope.launch {
                showToast("جارٍ فتح الملف مباشرة من الفلاشة (${entry.engineType.arabicBadge}): ${entry.name}")
                val res = usbStorageEngine.streamEntryToCache(entry)
                res.onSuccess { cachedFile ->
                    openLocalFile(cachedFile, sourceLabel = "فلاشة USB (${entry.engineType.arabicBadge})")
                }.onFailure { err ->
                    showToast("تعذرت قراءة الملف من الفلاشة: ${err.message}")
                }
            }
            return
        }

        val doc = RecentDocument(
            id = "usb_${entry.uriString.hashCode()}",
            name = entry.name,
            uriString = entry.uriString,
            localPath = entry.localPath,
            type = docType,
            fileSizeBytes = entry.sizeBytes,
            sourceLabel = "فلاشة USB"
        )
        openRecentDocument(doc)
    }

    fun navigateUsbUp() {
        val usb = _uiState.value.usb
        // libaums path stack navigation (FAT32 / exFAT / NTFS Read-Only)
        if (usb.activeRawDeviceName != null && usb.activeDirectPath != null) {
            if (usb.folderStack.size <= 1) {
                clearActiveUsbBrowse()
                return
            }
            val parentStack = usb.folderStack.dropLast(1)
            val parentPath = parentStack.last()
            viewModelScope.launch {
                _uiState.update { it.copy(usb = it.usb.copy(isLoading = true)) }
                val items = usbStorageEngine.libaumsBackend.listDirectory(usb.activeRawDeviceName, parentPath)
                _uiState.update {
                    it.copy(usb = it.usb.copy(activeDirectPath = parentPath, folderStack = parentStack, entries = items, isLoading = false))
                }
            }
            return
        }
        if (usb.activeRawDeviceName != null) {
            if (usb.rawClusterStack.size <= 1) {
                clearActiveUsbBrowse()
                return
            }
            val parentStack = usb.rawClusterStack.dropLast(1)
            val parentCluster = parentStack.last().takeIf { it > 0L }
            viewModelScope.launch {
                _uiState.update { it.copy(usb = it.usb.copy(isLoading = true)) }
                val items = usbExplorer.rawBridge.listDirectory(usb.activeRawDeviceName, parentCluster)
                _uiState.update {
                    it.copy(usb = it.usb.copy(rawClusterStack = parentStack, entries = items, isLoading = false))
                }
            }
            return
        }

        if (usb.folderStack.size <= 1) {
            clearActiveUsbBrowse()
            return
        }
        val parentStack = usb.folderStack.dropLast(1)
        val parentKey = parentStack.last()
        viewModelScope.launch {
            if (usb.activeTreeUri != null) {
                val items = usbExplorer.listFilesInSafTree(usb.activeTreeUri, parentKey)
                _uiState.update { it.copy(usb = it.usb.copy(folderStack = parentStack, entries = items)) }
            } else {
                val items = usbExplorer.listFilesInDirectPath(parentKey)
                _uiState.update { it.copy(usb = it.usb.copy(activeDirectPath = parentKey, folderStack = parentStack, entries = items)) }
            }
        }
    }

    private fun clearActiveUsbBrowse() {
        _uiState.update {
            it.copy(
                usb = it.usb.copy(
                    activeBrowseLabel = null,
                    activeEngineBadge = null,
                    activeDirectPath = null,
                    activeTreeUri = null,
                    activeRawDeviceName = null,
                    rawClusterStack = emptyList(),
                    folderStack = emptyList(),
                    entries = emptyList()
                )
            )
        }
    }

    fun safeEjectUsbDrives() {
        viewModelScope.launch {
            usbStorageEngine.safeEjectAll()
            clearActiveUsbBrowse()
            _uiState.update {
                it.copy(
                    usb = it.usb.copy(volumes = emptyList(), showAutoAttachBanner = false),
                    toastMessage = "تم فصل الفلاشة بأمان — يمكنك نزعها الآن"
                )
            }
        }
    }

    fun copyUsbEntryToInternal(entry: UsbFileEntry) {
        viewModelScope.launch {
            val res = usbStorageEngine.copyEntryToInternalStorage(entry)
            res.onSuccess { file ->
                val type = UsbMonitorAndExplorer.inferDocType(file.name, null) ?: DocumentType.PDF
                registerExportedFile(file, type, source = "نسخة من USB")
                showToast("تم النسخ للذاكرة الداخلية: ${file.name}")
            }.onFailure { showToast("فشل النسخ: ${it.message}") }
        }
    }

    // --- Settings & Diagnostics ---
    fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        val updated = transform(_uiState.value.preferences)
        settingsStore.savePreferences(updated)
        _uiState.update { it.copy(preferences = updated) }
    }

    fun refreshDiagnostics() {
        viewModelScope.launch(Dispatchers.IO) {
            val profile = DeviceProfileDetector.detect(ctx)
            val cacheBytes = settingsStore.getCacheSizeBytes()
            val usbCacheBytes = settingsStore.getUsbTempCacheBytes()
            val sf = StatFs(Environment.getDataDirectory().path)
            val freeMb = sf.availableBytes / (1024L * 1024L)
            val totalMb = sf.totalBytes / (1024L * 1024L)
            _uiState.update {
                it.copy(
                    deviceProfile = profile,
                    cacheSizeBytes = cacheBytes,
                    usbTempCacheBytes = usbCacheBytes,
                    freeStorageMb = freeMb,
                    totalStorageMb = totalMb
                )
            }
            refreshNetworkInfo()
        }
    }

    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            pdfEngine.clearMemoryCache()
            thumbnailCache.clear()
            val freed = settingsStore.clearRenderAndThumbCache()
            val freedMb = String.format("%.2f MB", freed / (1024.0 * 1024.0))
            refreshDiagnostics()
            showToast("تم تنظيف الذاكرة المؤقتة وتحرير $freedMb")
        }
    }

    fun clearUsbTempCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val freed = settingsStore.clearUsbTempCache()
            val freedMb = String.format("%.2f MB", freed / (1024.0 * 1024.0))
            refreshDiagnostics()
            showToast("تم تنظيف الملفات المؤقتة لـ USB ($freedMb)")
        }
    }

    // --- Helpers ---
    private fun upsertRecent(doc: RecentDocument) {
        val enriched = enrichDocMeta(doc, _uiState.value.docTagsMap, _uiState.value.displayLabelsMap)
        val current = _uiState.value.recentDocuments.toMutableList()
        val idx = current.indexOfFirst { it.id == enriched.id || (enriched.localPath != null && it.localPath == enriched.localPath) }
        if (idx >= 0) {
            val prev = current[idx]
            current[idx] = enriched.copy(isBookmarked = prev.isBookmarked || enriched.isBookmarked)
        } else {
            current.add(0, enriched)
        }
        val sorted = current.sortedByDescending { it.lastOpenedMillis }
        settingsStore.saveRecentDocuments(sorted)
        _uiState.update { it.copy(recentDocuments = sorted) }
    }

    private fun registerExportedFile(file: File, type: DocumentType, source: String = "تصدير") {
        registerExportedFileAndReturn(file, type, source)
    }

    private fun registerExportedFileAndReturn(file: File, type: DocumentType, source: String = "تصدير"): RecentDocument {
        val doc = RecentDocument(
            id = UUID.randomUUID().toString(),
            name = file.name,
            uriString = Uri.fromFile(file).toString(),
            localPath = file.absolutePath,
            type = type,
            pageCount = 1,
            lastPage = 0,
            fileSizeBytes = file.length(),
            lastOpenedMillis = System.currentTimeMillis(),
            sourceLabel = source
        )
        upsertRecent(doc)
        return doc
    }

    private fun resolveUriMetadata(uri: Uri): Triple<String, String?, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "document_${System.currentTimeMillis()}"
        var size = 0L
        val mime = ctx.contentResolver.getType(uri)
        try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) c.getString(nameIdx)?.let { name = it }
                    if (sizeIdx >= 0) size = c.getLong(sizeIdx)
                }
            }
        } catch (_: Exception) {
        }
        return Triple(name, mime, size)
    }

    private fun copyUriToImports(uri: Uri, displayName: String): File? {
        return try {
            val dir = File(ctx.filesDir, "imports").apply { mkdirs() }
            val safe = displayName.replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF -]"), "_")
            val outFile = File(dir, safe)
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(outFile).use { fos -> ins.copyTo(fos, 32 * 1024) }
            }
            if (outFile.exists() && outFile.length() > 0L) outFile else null
        } catch (_: Exception) {
            null
        }
    }

    private fun readTextDocument(doc: RecentDocument): String? {
        return try {
            val stream = if (!doc.localPath.isNullOrBlank() && File(doc.localPath).exists()) {
                File(doc.localPath).inputStream()
            } else {
                ctx.contentResolver.openInputStream(Uri.parse(doc.uriString))
            }
            stream?.bufferedReader()?.use { it.readText().take(250_000) }
        } catch (_: Exception) {
            null
        }
    }

    private fun openExternalOfficeDocument(uri: Uri, mimeType: String?) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(intent, "فتح مستند Office بتطبيق خارجي").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            showToast("لا يوجد تطبيق عارض Office مثبت لفتح هذا الملف")
        }
    }

    fun pairAdbWireless(host: String, pairPort: Int, code: String) {
        viewModelScope.launch {
            adbBridge.pairWirelessDebugging(host, pairPort, code)
                .onSuccess { ok -> showToast(if (ok) "تم الاقتران بنجاح! اضغط اتصال الآن" else "فشل الاقتران — تحقق من الكود") }
                .onFailure { e -> showToast("فشل الاقتران: ${e.message}") }
        }
    }

    fun connectAdbBridge(host: String, port: Int) {
        viewModelScope.launch {
            adbBridge.connect(host, port)
                .onSuccess { ok ->
                    if (ok) {
                        refreshPermissions()
                        adbBridge.runHardwareProbe()
                        showToast("تم الاتصال بالبروجكتور ومنح الصلاحيات تلقائياً!")
                    } else {
                        showToast("تعذر الاتصال بـ ADB — تأكد من تفعيل Wireless Debugging")
                    }
                }
                .onFailure { e -> showToast("خطأ ADB: ${e.message}") }
        }
    }

    fun runProjectorHardwareProbe() {
        viewModelScope.launch {
            adbBridge.runHardwareProbe()
                .onSuccess { caps ->
                    _uiState.update { it.copy(projectorCapabilities = caps) }
                    showToast("تم فحص عتاد البروجكتور (${caps.boardModel.ifBlank { caps.socPlatform }}) وحفظ الأوامر!")
                }
                .onFailure { e -> showToast("فشل الفحص: ${e.message}") }
        }
    }

    fun openVendorKeystoneViaBridge() {
        viewModelScope.launch {
            projectorCommands.openVendorKeystoneSettings()
                .onSuccess { showToast(it) }
                .onFailure { showToast(it.message ?: "تعذر فتح شاشة المصنع") }
        }
    }

    fun stepMotorizedFocusViaBridge(nearer: Boolean) {
        viewModelScope.launch {
            projectorCommands.stepMotorizedFocus(nearer)
                .onSuccess { showToast(it) }
                .onFailure { showToast(it.message ?: "الفوكس يدوي في هذا الموديل") }
        }
    }

    fun setProjectorHardwareBrightnessViaBridge(percent: Int) {
        viewModelScope.launch {
            projectorCommands.setSystemAndHardwareBrightness(percent)
                .onSuccess { showToast(it) }
                .onFailure { showToast(it.message ?: "تعذر تعديل إضاءة النظام") }
        }
    }

    fun installPendingReceivedApk() {
        val path = _uiState.value.pendingReceivedApkPath ?: return
        val file = File(path)
        if (!file.exists()) return
        transportManager.dismissReceivedApkPrompt()
        runCatching {
            ctx.startActivity(transportManager.buildInstallApkIntent(file))
        }.onFailure {
            showToast("اسمح بتثبيت التطبيقات من هذا المصدر لإكمال التثبيت")
        }
    }

    fun sendUriFileToProjector(uri: Uri, targetIp: String, pin: String) {
        viewModelScope.launch {
            val meta = withContext(Dispatchers.IO) { resolveUriMetadata(uri) }
            val localFile = withContext(Dispatchers.IO) { copyUriToImports(uri, meta.first) }
            if (localFile == null) {
                showToast("تعذر قراءة الملف للإرسال")
                return@launch
            }
            saveLastRemoteIp(targetIp)
            _uiState.update { it.copy(uploadProgress = 0.04f) }
            // Try high-speed resumable 256KB TCP channel (Port 8081) first, fallback to HTTP Portal (Port 8080)
            val fastRes = transportManager.sendFileResumable(localFile, meta.first, targetIp, pin)
            val finalRes = if (fastRes.isSuccess) {
                fastRes
            } else {
                val cancel = AtomicBoolean(false)
                uploadCancelFlag = cancel
                LanClient.uploadFile(targetIp, pin, localFile, meta.first, autoOpen = true, cancelFlag = cancel) { p ->
                    _uiState.update { it.copy(uploadProgress = p) }
                }
            }
            _uiState.update { it.copy(uploadProgress = null) }
            finalRes.onSuccess { showToast("تم إرسال ${meta.first} بنجاح!") }
                .onFailure { showToast("تعذر الإرسال: ${it.message}") }
        }
    }

    override fun onCleared() {
        gravityMonitor.stop()
        usbExplorer.unregisterReceiver()
        Thread {
            runCatching {
                kotlinx.coroutines.runBlocking {
                    kotlinx.coroutines.withTimeoutOrNull(1500L) {
                        usbStorageEngine.safeEjectAll()
                        unifiedPdfEngine.close()
                        adbBridge.disconnect()
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        transportManager.stop()
        h264Receiver.stop()
        transferOrchestrator?.stop()
        portalServer?.stop()
        timerJob?.cancel()
        slideshowJob?.cancel()
        renderJob?.cancel()
        thumbnailCache.clear()
        pdfEngine.closeAsync()
        super.onCleared()
    }
}
