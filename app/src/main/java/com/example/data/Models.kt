package com.example.data

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.InkColors

data class DeviceProfile(
    val isProjectorOrTv: Boolean,
    val isLowRam: Boolean,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val maxRenderWidthPx: Int,
    val detectionReason: String,
    val modelLabel: String
)

enum class DocumentType {
    PDF,
    IMAGE,
    TEXT,
    OFFICE
}

enum class FileSourceCategory(val arabicLabel: String) {
    DEVICE("الجهاز"),
    WHATSAPP("واتساب"),
    USB("USB"),
    IMPORT("مستورد"),
    DEMO("تجريبي")
}

data class RecentDocument(
    val id: String,
    val name: String,
    val uriString: String,
    val localPath: String? = null,
    val type: DocumentType,
    val pageCount: Int = 1,
    val lastPage: Int = 0,
    val fileSizeBytes: Long = 0L,
    val lastOpenedMillis: Long = System.currentTimeMillis(),
    val isBookmarked: Boolean = false,
    val sourceLabel: String = "الجهاز",
    val category: FileSourceCategory = FileSourceCategory.DEVICE,
    val tags: List<String> = emptyList(),
    val displayLabel: String? = null
) {
    val effectiveTitle: String
        get() = displayLabel?.takeIf { it.isNotBlank() } ?: name
}

data class PageBookmark(
    val pageIndex: Int,
    val note: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

enum class LibrarySortMode(val arabicLabel: String) {
    RECENT("الأحدث"),
    NAME("الاسم"),
    SIZE("الحجم"),
    PAGES("عدد الصفحات")
}

enum class ScratchpadStyle(val arabicLabel: String) {
    BLANK("بيضاء"),
    LINED("مسطرة"),
    GRAPH("بيانية X-Y")
}

enum class DisplayFilter(val arabicLabel: String) {
    NORMAL("عادي"),
    HIGH_CONTRAST("تباين عالي (بروجكتور)"),
    FAINT_SCAN_BOOST("توضيح المسح الباهت (HY300A)"),
    SEPIA("مريح للعين"),
    DARK_INVERT("ليلي معكوس")
}

enum class ViewerMode(val arabicLabel: String) {
    SLIDE_HORIZONTAL("شرائح أفقية"),
    CONTINUOUS_VERTICAL("تمرير عمودي")
}

enum class FitMode(val arabicLabel: String) {
    FIT_PAGE("ملاءمة الصفحة"),
    FIT_WIDTH("ملاءمة العرض"),
    AUTO_CROP_MARGINS("قص الهوامش البيضاء"),
    TWO_PAGE_SPREAD("صفحتان متقابلتان")
}

enum class AnnotationTool(val arabicLabel: String) {
    NONE("تصفح"),
    PEN("قلم"),
    HIGHLIGHTER("تمييز"),
    ERASER("ممحاة"),
    TEXT("نص / رمز"),
    SHAPE("أشكال 2D/3D"),
    LASER("ليزر"),
    SPOTLIGHT("تسليط ضوء"),
    MAGNIFIER("عدسة مكبرة")
}

enum class GeometryShapeType(val arabicLabel: String, val is3D: Boolean = false) {
    LINE("خط مستقيم"),
    ARROW("سهم"),
    DOUBLE_ARROW("محور بسهمين"),
    DASHED_LINE("خط متقطع"),
    RECTANGLE("مستطيل"),
    SQUARE("مربع"),
    CIRCLE("دائرة"),
    ELLIPSE("بيضوي"),
    RIGHT_TRIANGLE("مثلث قائم"),
    ISOSCELES_TRIANGLE("متساوي الساقين"),
    ANGLE_ARC("قوس زاوية"),
    PARALLELOGRAM("متوازي أضلاع"),
    CUBE_3D("مكعب 3D", true),
    CYLINDER_3D("أسطوانة 3D", true),
    CONE_3D("مخروط 3D", true),
    SPHERE_3D("كرة 3D", true),
    PYRAMID_3D("هرم 3D", true)
}

enum class GridOverlayType(val arabicLabel: String) {
    NONE("بدون شبكة"),
    SQUARE_GRAPH("ورقة مربعات"),
    CARTESIAN_XY("مستوى ديكارتي X-Y"),
    ISOMETRIC("شبكة أيزومترية"),
    POLAR("شبكة قطبية")
}

data class NormPoint(val x: Float, val y: Float)

sealed interface PageAnnotationItem {
    val id: String
}

data class StrokeAnnotation(
    override val id: String,
    val points: List<NormPoint>,
    val colorArgb: Long,
    val widthNorm: Float,
    val isHighlighter: Boolean
) : PageAnnotationItem

data class ShapeAnnotation(
    override val id: String,
    val shapeType: GeometryShapeType,
    val start: NormPoint,
    val end: NormPoint,
    val colorArgb: Long,
    val widthNorm: Float
) : PageAnnotationItem

data class TextStampAnnotation(
    override val id: String,
    val text: String,
    val position: NormPoint,
    val colorArgb: Long,
    val fontSizeSp: Float = 20f
) : PageAnnotationItem

data class GraphStampAnnotation(
    override val id: String,
    val expression: String,
    val center: NormPoint,
    val widthNorm: Float = 0.48f,
    val heightNorm: Float = 0.34f,
    val xMin: Double = -6.0,
    val xMax: Double = 6.0,
    val yMin: Double = -4.0,
    val yMax: Double = 4.0,
    val colorArgb: Long = 0xFF38BDF8
) : PageAnnotationItem

data class PageAnnotationState(
    val items: List<PageAnnotationItem> = emptyList(),
    val redoStack: List<PageAnnotationItem> = emptyList(),
    val gridOverlay: GridOverlayType = GridOverlayType.NONE
)

data class MathInstrumentState(
    val showRuler: Boolean = false,
    val rulerX: Float = 0.5f,
    val rulerY: Float = 0.55f,
    val rulerAngleDeg: Float = 0f,
    val showProtractor: Boolean = false,
    val protractorX: Float = 0.5f,
    val protractorY: Float = 0.45f,
    val protractorAngleDeg: Float = 0f,
    val protractorMeasureDeg: Float = 45f,
    val showSetSquare: Boolean = false,
    val setSquareX: Float = 0.42f,
    val setSquareY: Float = 0.58f,
    val setSquareAngleDeg: Float = 0f,
    val showCompass: Boolean = false,
    val compassX: Float = 0.5f,
    val compassY: Float = 0.5f,
    val compassRadiusNorm: Float = 0.16f
)

enum class SpotlightMode(val arabicLabel: String) {
    CIRCLE("دائرة ضوء"),
    HORIZONTAL_BAND("شريط أفقي")
}

data class PresentationHelpersState(
    val laserPoint: NormPoint? = null,
    val laserTrail: List<NormPoint> = emptyList(),
    val spotlightActive: Boolean = false,
    val spotlightMode: SpotlightMode = SpotlightMode.CIRCLE,
    val spotlightCenter: NormPoint = NormPoint(0.5f, 0.5f),
    val spotlightRadiusNorm: Float = 0.18f,
    val magnifierActive: Boolean = false,
    val magnifierCenter: NormPoint = NormPoint(0.5f, 0.5f),
    val timerRunning: Boolean = false,
    val timerVisible: Boolean = false,
    val timerRemainingSeconds: Int = 300,
    val blackScreen: Boolean = false,
    val freezeScreen: Boolean = false
)

data class AnnotationToolbarState(
    val isExpanded: Boolean = false,
    val activeTool: AnnotationTool = AnnotationTool.NONE,
    val activeShape: GeometryShapeType = GeometryShapeType.LINE,
    val selectedColor: Color = InkColors.first(),
    val strokeWidthIndex: Int = 1, // 0=thin, 1=medium, 2=thick
    val showInk: Boolean = true,
    val showMathSymbolsBar: Boolean = false,
    val showInstrumentsBar: Boolean = false,
    val showShapesBar: Boolean = false,
    val showGridBar: Boolean = false,
    val showHelpersBar: Boolean = false
)

enum class UsbEngineType(val arabicBadge: String) {
    RAW_FAT32("USB مباشر FAT32"),
    RAW_EXFAT("USB مباشر exFAT"),
    LIBAUMS_NTFS_RO("NTFS مباشر (قراءة فقط)"),
    ANDROID_SAF("نظام أندرويد / SAF"),
    RAW_NTFS_DIAG("NTFS — تشخيص")
}

data class UsbVolumeInfo(
    val id: String,
    val label: String,
    val uuid: String?,
    val state: String,
    val path: String?,
    val totalBytes: Long,
    val freeBytes: Long,
    val isRemovable: Boolean,
    val persistedTreeUri: String? = null,
    val engineType: UsbEngineType = UsbEngineType.ANDROID_SAF,
    val rawDeviceName: String? = null,
    val partitionStartLba: Long = 0L,
    val fsSummary: String? = null,
    val needsPermission: Boolean = false
)

data class UsbHardwareInfo(
    val deviceName: String,
    val productName: String,
    val manufacturerName: String,
    val vendorIdHex: String,
    val productIdHex: String,
    val isMassStorage: Boolean,
    val hasPermission: Boolean = false,
    val detectedFs: String? = null,
    val capacityBytes: Long = 0L
)

data class UsbFileEntry(
    val name: String,
    val uriString: String,
    val localPath: String?,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val mimeType: String?,
    val docType: DocumentType?,
    val rawDeviceName: String? = null,
    val rawCluster: Long = 0L,
    val rawNoFatChain: Boolean = false,
    val engineType: UsbEngineType = UsbEngineType.ANDROID_SAF
)

enum class TransferMode(val arabicLabel: String, val shortHint: String) {
    AUTO_LAN_UDP("اكتشاف تلقائي LAN / Wi-Fi", "أسرع نقل مباشر بدون كتابة IP"),
    HOTSPOT_DIRECT("نقطة اتصال الهاتف Hotspot", "يعمل بدون واي فاي ولا إنترنت"),
    WEB_PORTAL_QR("بوابة الويب ورمز QR", "افتح من أي متصفح بدون تثبيت تطبيق"),
    SYSTEM_SHARE("مشاركة النظام السريعة", "إرسال فوري من أي تطبيق آخر"),
    WIFI_DIRECT("Wi-Fi Direct / Miracast", "اختصار إعدادات البث المباشر")
}

data class DiscoveredPeer(
    val deviceName: String,
    val ip: String,
    val port: Int = 8080,
    val isProjector: Boolean = true,
    val pinHint: String = "",
    val lastSeenMillis: Long = System.currentTimeMillis()
)

data class NetworkSnapshot(
    val localIp: String?,
    val hotspotGatewayIp: String?,
    val isHotspotLikely: Boolean,
    val interfaceSummary: String,
    val serverRunning: Boolean,
    val serverPort: Int = 8080,
    val pairingPin: String = "4829",
    val recommendedMode: TransferMode = TransferMode.WEB_PORTAL_QR,
    val discoveredPeers: List<DiscoveredPeer> = emptyList()
)

data class CastReceiverState(
    val isReceiving: Boolean = false,
    val lastFrameMillis: Long = 0L,
    val fps: Int = 0,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val latencyMs: Long = 0L
)

data class LiveSyncState(
    val isTeacherBroadcasting: Boolean = false,
    val targetIp: String = "",
    val targetPin: String = "",
    val isProjectorReceivingSync: Boolean = false,
    val lastSyncSummary: String? = null
)

data class LiveSyncEvent(
    val action: String, // "page", "zoom", "laser", "laser_off", "stroke", "shape", "text", "graph", "undo", "clear", "black", "freeze"
    val pageIndex: Int? = null,
    val zoom: Float? = null,
    val x: Float? = null,
    val y: Float? = null,
    val annotationJson: String? = null
)

enum class CalibrationPreset(val arabicLabel: String) {
    BRIGHT_ROOM("غرفة مضيئة (نهار)"),
    DARK_HALL("قاعة مظلمة"),
    MATH_SHARP("قراءة رياضيات (حدة عالية)"),
    NIGHT_INVERT("الوضع الليلي العكسي"),
    DEFAULT("إعادة ضبط")
}

data class PictureCalibrationState(
    val brightness: Float = 0f,           // -0.50f .. +0.80f
    val contrast: Float = 1.0f,           // 0.60f .. 1.80f
    val warmth: Float = 0f,               // -1.0f (cool) .. +1.0f (warm)
    val saturation: Float = 1.0f,         // 0.0f .. 1.60f
    val overscanPercent: Float = 0f,      // 0f .. 10f
    val invertColors: Boolean = false,
    val windowBrightness: Float = -1f,    // -1f = system auto, 0.1f..1.0f = override
    val applySystemBrightness: Boolean = false,
    val activePreset: CalibrationPreset = CalibrationPreset.DEFAULT
)

data class KeystoneCorner(
    val x: Float,
    val y: Float
)

data class KeystoneRoomPreset(
    val index: Int,
    val name: String,
    val topLeft: KeystoneCorner = KeystoneCorner(0f, 0f),
    val topRight: KeystoneCorner = KeystoneCorner(1f, 0f),
    val bottomLeft: KeystoneCorner = KeystoneCorner(0f, 1f),
    val bottomRight: KeystoneCorner = KeystoneCorner(1f, 1f),
    val verticalKeystone: Float = 0f,
    val horizontalKeystone: Float = 0f,
    val frameZoom: Float = 1.0f,
    val overscanPercent: Float = 0f,
    val rotationDeg: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false
)

data class KeystoneState(
    val topLeft: KeystoneCorner = KeystoneCorner(0f, 0f),
    val topRight: KeystoneCorner = KeystoneCorner(1f, 0f),
    val bottomLeft: KeystoneCorner = KeystoneCorner(0f, 1f),
    val bottomRight: KeystoneCorner = KeystoneCorner(1f, 1f),
    val verticalKeystone: Float = 0f,      // -0.35f .. +0.35f
    val horizontalKeystone: Float = 0f,    // -0.35f .. +0.35f
    val frameZoom: Float = 1.0f,           // 0.60f .. 1.00f
    val overscanPercent: Float = 0f,       // 0f .. 12f
    val rotationDeg: Int = 0,              // 0, 90, 180, 270
    val flipHorizontal: Boolean = false,   // Ceiling / Rear projection
    val flipVertical: Boolean = false,     // Ceiling mount flip
    val autoGravityEnabled: Boolean = false,
    val activePresetIndex: Int = 0,
    val roomPresets: List<KeystoneRoomPreset> = defaultRoomPresets()
) {
    val isIdentity: Boolean
        get() = topLeft.x == 0f && topLeft.y == 0f &&
            topRight.x == 1f && topRight.y == 0f &&
            bottomLeft.x == 0f && bottomLeft.y == 1f &&
            bottomRight.x == 1f && bottomRight.y == 1f &&
            verticalKeystone == 0f &&
            horizontalKeystone == 0f &&
            frameZoom >= 0.999f &&
            overscanPercent <= 0.01f &&
            rotationDeg % 360 == 0 &&
            !flipHorizontal &&
            !flipVertical

    companion object {
        fun defaultRoomPresets(): List<KeystoneRoomPreset> = listOf(
            KeystoneRoomPreset(index = 0, name = "الفصل ١"),
            KeystoneRoomPreset(index = 1, name = "الفصل ٢"),
            KeystoneRoomPreset(index = 2, name = "السبورة"),
            KeystoneRoomPreset(index = 3, name = "المعمل"),
            KeystoneRoomPreset(index = 4, name = "البيت")
        )
    }
}

enum class LibraryFilter(val arabicLabel: String) {
    ALL("الكل"),
    RECENT("الأخيرة"),
    FAVORITES("المفضلة"),
    WHATSAPP("واتساب"),
    USB("USB")
}

enum class PdfCompressionPreset(
    val arabicLabel: String,
    val maxWidthPx: Int,
    val jpegQuality: Int,
    val hint: String
) {
    LIGHT_720("خفيف جداً 720p", 720, 62, "مثالي لذاكرة 8GB في HY300A"),
    BALANCED_960("متوازن 960p", 960, 76, "وضوح ممتاز بحجم أصغر"),
    HIGH_1280("عالي 1280p", 1280, 86, "دقة HD كاملة للعرض")
}

data class PdfUtilityOutcome(
    val document: RecentDocument,
    val summaryMessage: String
)

data class AppPreferences(
    val autoHideToolbarSeconds: Int = 5,
    val defaultFilter: DisplayFilter = DisplayFilter.NORMAL,
    val defaultViewerMode: ViewerMode = ViewerMode.SLIDE_HORIZONTAL,
    val forceLtr: Boolean = false,
    val liteMode: Boolean = false,
    val geminiApiKey: String = "",
    val pairingPin: String = "4829",
    val lastRemoteTargetIp: String = "192.168.43.1",
    val librarySortMode: LibrarySortMode = LibrarySortMode.RECENT
)

enum class AppScreen {
    HOME,                     // Tab 1: الملفات
    CAST_SHARE,               // Tab 2: بث ومشاركة
    TOOLS,                    // Tab 3: أدوات
    PROJECTOR,                // Tab 4: البروجكتور
    VIEWER,                   // Fullscreen PDF/Image Viewer
    USB_EXPLORER,             // Direct USB File List
    CAST_RECEIVER_FULLSCREEN, // Fullscreen Mirroring Receiver
    KEYSTONE_CALIBRATION      // Fullscreen 4-Corner Calibration Overlay
}

val MATH_QUICK_SYMBOLS = listOf(
    "√", "π", "θ", "α", "β", "γ", "Δ", "∑", "∫", "∞",
    "≤", "≥", "≠", "≈", "⊥", "∥", "∠", "°", "±", "×",
    "÷", "x²", "x³", "xⁿ", "a/b"
)

val DEFAULT_COLLECTIONS = listOf("رياضيات", "مراجعة", "امتحانات")

