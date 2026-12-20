package com.example.core

import android.content.Context
import com.example.data.AppPreferences
import com.example.data.CalibrationPreset
import com.example.data.DisplayFilter
import com.example.data.DocumentType
import com.example.data.FileSourceCategory
import com.example.data.KeystoneCorner
import com.example.data.KeystoneRoomPreset
import com.example.data.KeystoneState
import com.example.data.LibrarySortMode
import com.example.data.PictureCalibrationState
import com.example.data.RecentDocument
import com.example.data.ViewerMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class AppSettingsStore(private val context: Context) {

    private val prefs = context.getSharedPreferences("elgazzar_pdf_prefs", Context.MODE_PRIVATE)
    private val legacyPrefs = context.getSharedPreferences("pdf_pro_cast_prefs", Context.MODE_PRIVATE)

    fun loadPreferences(): AppPreferences {
        val src = if (prefs.contains(KEY_PAIRING_PIN)) prefs else legacyPrefs
        val pin = src.getString(KEY_PAIRING_PIN, null) ?: generatePin().also {
            prefs.edit().putString(KEY_PAIRING_PIN, it).apply()
        }
        val filterName = src.getString(KEY_DEFAULT_FILTER, DisplayFilter.NORMAL.name)
        val modeName = src.getString(KEY_DEFAULT_VIEWER_MODE, ViewerMode.SLIDE_HORIZONTAL.name)
        val sortName = prefs.getString(KEY_LIBRARY_SORT, LibrarySortMode.RECENT.name)
        return AppPreferences(
            autoHideToolbarSeconds = src.getInt(KEY_AUTO_HIDE_SEC, 5),
            defaultFilter = DisplayFilter.entries.firstOrNull { it.name == filterName } ?: DisplayFilter.NORMAL,
            defaultViewerMode = ViewerMode.entries.firstOrNull { it.name == modeName } ?: ViewerMode.SLIDE_HORIZONTAL,
            forceLtr = src.getBoolean(KEY_FORCE_LTR, false),
            liteMode = prefs.getBoolean(KEY_LITE_MODE, false),
            geminiApiKey = prefs.getString(KEY_GEMINI_API_KEY, "") ?: "",
            pairingPin = pin,
            lastRemoteTargetIp = src.getString(KEY_LAST_REMOTE_IP, "192.168.43.1") ?: "192.168.43.1",
            librarySortMode = LibrarySortMode.entries.firstOrNull { it.name == sortName } ?: LibrarySortMode.RECENT
        )
    }

    fun savePreferences(appPrefs: AppPreferences) {
        prefs.edit()
            .putInt(KEY_AUTO_HIDE_SEC, appPrefs.autoHideToolbarSeconds)
            .putString(KEY_DEFAULT_FILTER, appPrefs.defaultFilter.name)
            .putString(KEY_DEFAULT_VIEWER_MODE, appPrefs.defaultViewerMode.name)
            .putBoolean(KEY_FORCE_LTR, appPrefs.forceLtr)
            .putBoolean(KEY_LITE_MODE, appPrefs.liteMode)
            .putString(KEY_GEMINI_API_KEY, appPrefs.geminiApiKey.trim())
            .putString(KEY_PAIRING_PIN, appPrefs.pairingPin)
            .putString(KEY_LAST_REMOTE_IP, appPrefs.lastRemoteTargetIp)
            .putString(KEY_LIBRARY_SORT, appPrefs.librarySortMode.name)
            .apply()
    }

    fun regeneratePin(): String {
        val newPin = generatePin()
        prefs.edit().putString(KEY_PAIRING_PIN, newPin).apply()
        return newPin
    }

    fun loadCalibration(): PictureCalibrationState {
        val src = if (prefs.contains(KEY_CAL_CONTRAST)) prefs else legacyPrefs
        val presetName = src.getString(KEY_CAL_PRESET, CalibrationPreset.DEFAULT.name)
        val preset = CalibrationPreset.entries.firstOrNull { it.name == presetName } ?: CalibrationPreset.DEFAULT
        return PictureCalibrationState(
            brightness = src.getFloat(KEY_CAL_BRIGHTNESS, 0f).coerceIn(-0.5f, 0.8f),
            contrast = src.getFloat(KEY_CAL_CONTRAST, 1.0f).coerceIn(0.6f, 1.8f),
            warmth = src.getFloat(KEY_CAL_WARMTH, 0f).coerceIn(-1f, 1f),
            saturation = src.getFloat(KEY_CAL_SATURATION, 1.0f).coerceIn(0f, 1.6f),
            overscanPercent = src.getFloat(KEY_CAL_OVERSCAN, 0f).coerceIn(0f, 12f),
            invertColors = src.getBoolean(KEY_CAL_INVERT, false),
            windowBrightness = src.getFloat(KEY_CAL_WIN_BRIGHTNESS, -1f),
            applySystemBrightness = src.getBoolean(KEY_CAL_SYS_BRIGHTNESS, false),
            activePreset = preset
        )
    }

    fun saveCalibration(cal: PictureCalibrationState) {
        prefs.edit()
            .putFloat(KEY_CAL_BRIGHTNESS, cal.brightness)
            .putFloat(KEY_CAL_CONTRAST, cal.contrast)
            .putFloat(KEY_CAL_WARMTH, cal.warmth)
            .putFloat(KEY_CAL_SATURATION, cal.saturation)
            .putFloat(KEY_CAL_OVERSCAN, cal.overscanPercent)
            .putBoolean(KEY_CAL_INVERT, cal.invertColors)
            .putFloat(KEY_CAL_WIN_BRIGHTNESS, cal.windowBrightness)
            .putBoolean(KEY_CAL_SYS_BRIGHTNESS, cal.applySystemBrightness)
            .putString(KEY_CAL_PRESET, cal.activePreset.name)
            .apply()
    }

    fun loadKeystone(): KeystoneState {
        val raw = prefs.getString(KEY_KEYSTONE_JSON, null) ?: return KeystoneState()
        return try {
            val obj = JSONObject(raw)
            val defaults = KeystoneState.defaultRoomPresets()
            val presetsArr = obj.optJSONArray("roomPresets")
            val presets = if (presetsArr != null && presetsArr.length() > 0) {
                defaults.mapIndexed { idx, fallback ->
                    if (idx < presetsArr.length()) {
                        val p = presetsArr.getJSONObject(idx)
                        KeystoneRoomPreset(
                            index = idx,
                            name = p.optString("name", fallback.name),
                            topLeft = KeystoneCorner(p.optDouble("tlx", 0.0).toFloat(), p.optDouble("tly", 0.0).toFloat()),
                            topRight = KeystoneCorner(p.optDouble("trx", 1.0).toFloat(), p.optDouble("try", 0.0).toFloat()),
                            bottomLeft = KeystoneCorner(p.optDouble("blx", 0.0).toFloat(), p.optDouble("bly", 1.0).toFloat()),
                            bottomRight = KeystoneCorner(p.optDouble("brx", 1.0).toFloat(), p.optDouble("bry", 1.0).toFloat()),
                            verticalKeystone = p.optDouble("vk", 0.0).toFloat().coerceIn(-0.35f, 0.35f),
                            horizontalKeystone = p.optDouble("hk", 0.0).toFloat().coerceIn(-0.35f, 0.35f),
                            frameZoom = p.optDouble("zoom", 1.0).toFloat().coerceIn(0.60f, 1.0f),
                            overscanPercent = p.optDouble("overscan", 0.0).toFloat().coerceIn(0f, 12f),
                            rotationDeg = p.optInt("rot", 0),
                            flipHorizontal = p.optBoolean("flipH", false),
                            flipVertical = p.optBoolean("flipV", false)
                        )
                    } else {
                        fallback
                    }
                }
            } else {
                defaults
            }
            KeystoneState(
                topLeft = KeystoneCorner(obj.optDouble("tlx", 0.0).toFloat(), obj.optDouble("tly", 0.0).toFloat()),
                topRight = KeystoneCorner(obj.optDouble("trx", 1.0).toFloat(), obj.optDouble("try", 0.0).toFloat()),
                bottomLeft = KeystoneCorner(obj.optDouble("blx", 0.0).toFloat(), obj.optDouble("bly", 1.0).toFloat()),
                bottomRight = KeystoneCorner(obj.optDouble("brx", 1.0).toFloat(), obj.optDouble("bry", 1.0).toFloat()),
                verticalKeystone = obj.optDouble("vk", 0.0).toFloat().coerceIn(-0.35f, 0.35f),
                horizontalKeystone = obj.optDouble("hk", 0.0).toFloat().coerceIn(-0.35f, 0.35f),
                frameZoom = obj.optDouble("zoom", 1.0).toFloat().coerceIn(0.60f, 1.0f),
                overscanPercent = obj.optDouble("overscan", 0.0).toFloat().coerceIn(0f, 12f),
                rotationDeg = obj.optInt("rot", 0),
                flipHorizontal = obj.optBoolean("flipH", false),
                flipVertical = obj.optBoolean("flipV", false),
                autoGravityEnabled = obj.optBoolean("autoGravity", false),
                activePresetIndex = obj.optInt("activePreset", 0).coerceIn(0, defaults.lastIndex),
                roomPresets = presets
            )
        } catch (_: Exception) {
            KeystoneState()
        }
    }

    fun saveKeystone(ks: KeystoneState) {
        val obj = JSONObject().apply {
            put("tlx", ks.topLeft.x.toDouble())
            put("tly", ks.topLeft.y.toDouble())
            put("trx", ks.topRight.x.toDouble())
            put("try", ks.topRight.y.toDouble())
            put("blx", ks.bottomLeft.x.toDouble())
            put("bly", ks.bottomLeft.y.toDouble())
            put("brx", ks.bottomRight.x.toDouble())
            put("bry", ks.bottomRight.y.toDouble())
            put("vk", ks.verticalKeystone.toDouble())
            put("hk", ks.horizontalKeystone.toDouble())
            put("zoom", ks.frameZoom.toDouble())
            put("overscan", ks.overscanPercent.toDouble())
            put("rot", ks.rotationDeg)
            put("flipH", ks.flipHorizontal)
            put("flipV", ks.flipVertical)
            put("autoGravity", ks.autoGravityEnabled)
            put("activePreset", ks.activePresetIndex)
            val arr = JSONArray()
            ks.roomPresets.forEach { p ->
                arr.put(
                    JSONObject().apply {
                        put("name", p.name)
                        put("tlx", p.topLeft.x.toDouble())
                        put("tly", p.topLeft.y.toDouble())
                        put("trx", p.topRight.x.toDouble())
                        put("try", p.topRight.y.toDouble())
                        put("blx", p.bottomLeft.x.toDouble())
                        put("bly", p.bottomLeft.y.toDouble())
                        put("brx", p.bottomRight.x.toDouble())
                        put("bry", p.bottomRight.y.toDouble())
                        put("vk", p.verticalKeystone.toDouble())
                        put("hk", p.horizontalKeystone.toDouble())
                        put("zoom", p.frameZoom.toDouble())
                        put("overscan", p.overscanPercent.toDouble())
                        put("rot", p.rotationDeg)
                        put("flipH", p.flipHorizontal)
                        put("flipV", p.flipVertical)
                    }
                )
            }
            put("roomPresets", arr)
        }
        prefs.edit().putString(KEY_KEYSTONE_JSON, obj.toString()).apply()
    }

    fun loadRecentDocuments(): List<RecentDocument> {
        val raw = prefs.getString(KEY_RECENT_DOCS, null)
            ?: legacyPrefs.getString(KEY_RECENT_DOCS, null)
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val typeName = obj.optString("type", DocumentType.PDF.name)
                    val catName = obj.optString("category", FileSourceCategory.DEVICE.name)
                    add(
                        RecentDocument(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            uriString = obj.getString("uriString"),
                            localPath = obj.optString("localPath").takeIf { it.isNotBlank() },
                            type = DocumentType.entries.firstOrNull { it.name == typeName } ?: DocumentType.PDF,
                            pageCount = obj.optInt("pageCount", 1).coerceAtLeast(1),
                            lastPage = obj.optInt("lastPage", 0).coerceAtLeast(0),
                            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
                            lastOpenedMillis = obj.optLong("lastOpenedMillis", System.currentTimeMillis()),
                            isBookmarked = obj.optBoolean("isBookmarked", false),
                            sourceLabel = obj.optString("sourceLabel", "الجهاز"),
                            category = FileSourceCategory.entries.firstOrNull { it.name == catName }
                                ?: FileSourceCategory.DEVICE
                        )
                    )
                }
            }.sortedByDescending { it.lastOpenedMillis }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveRecentDocuments(docs: List<RecentDocument>) {
        val arr = JSONArray()
        docs.take(60).forEach { doc ->
            arr.put(
                JSONObject().apply {
                    put("id", doc.id)
                    put("name", doc.name)
                    put("uriString", doc.uriString)
                    put("localPath", doc.localPath ?: "")
                    put("type", doc.type.name)
                    put("pageCount", doc.pageCount)
                    put("lastPage", doc.lastPage)
                    put("fileSizeBytes", doc.fileSizeBytes)
                    put("lastOpenedMillis", doc.lastOpenedMillis)
                    put("isBookmarked", doc.isBookmarked)
                    put("sourceLabel", doc.sourceLabel)
                    put("category", doc.category.name)
                }
            )
        }
        prefs.edit().putString(KEY_RECENT_DOCS, arr.toString()).apply()
    }

    fun loadPersistedUsbTreeUris(): List<String> {
        val raw = prefs.getString(KEY_USB_TREE_URIS, null)
            ?: legacyPrefs.getString(KEY_USB_TREE_URIS, null)
            ?: return emptyList()
        return raw.split("|").filter { it.isNotBlank() }
    }

    fun addPersistedUsbTreeUri(uriString: String) {
        val current = loadPersistedUsbTreeUris().toMutableSet()
        current.add(uriString)
        prefs.edit().putString(KEY_USB_TREE_URIS, current.joinToString("|")).apply()
    }

    fun clearRenderAndThumbCache(): Long {
        var freedBytes = 0L
        context.cacheDir?.let { freedBytes += deleteDirContents(it) }
        val thumbDir = File(context.filesDir, "thumbs")
        if (thumbDir.exists()) freedBytes += deleteDirContents(thumbDir)
        return freedBytes
    }

    /**
     * Safely clears only USB temp stream copies without touching user documents or annotations.
     */
    fun clearUsbTempCache(): Long {
        var freedBytes = 0L
        listOf(
            File(context.cacheDir, "usb_raw_stream"),
            File(context.cacheDir, "usb_active_cache"),
            File(context.cacheDir, "shared_temp")
        ).forEach { dir ->
            if (dir.exists()) freedBytes += deleteDirContents(dir)
        }
        return freedBytes
    }

    fun getUsbTempCacheBytes(): Long {
        var total = 0L
        listOf(
            File(context.cacheDir, "usb_raw_stream"),
            File(context.cacheDir, "usb_active_cache")
        ).forEach { dir ->
            if (dir.exists()) total += dirSize(dir)
        }
        return total
    }

    /**
     * Automatic ~40 MB temp-cache cap for 8 GB HY300A smart projectors:
     * silently purges oldest USB stream copies & stale thumbnails when temp cache exceeds cap.
     */
    fun enforceTempCacheCap(maxBytes: Long = 40L * 1024L * 1024L): Long {
        val candidates = mutableListOf<File>()
        fun collect(dir: File?) {
            if (dir == null || !dir.exists()) return
            dir.listFiles()?.forEach { f ->
                if (f.isDirectory) collect(f) else candidates.add(f)
            }
        }
        collect(context.cacheDir)
        collect(File(context.filesDir, "thumbs"))

        var total = candidates.sumOf { it.length() }
        if (total <= maxBytes) return 0L

        val sortedOldestFirst = candidates.sortedBy { it.lastModified() }
        var freed = 0L
        val targetBytes = (maxBytes * 0.75).toLong()
        for (file in sortedOldestFirst) {
            if (total <= targetBytes) break
            val len = file.length()
            if (file.delete()) {
                total -= len
                freed += len
            }
        }
        return freed
    }

    fun getCacheSizeBytes(): Long {
        var total = 0L
        context.cacheDir?.let { total += dirSize(it) }
        val thumbDir = File(context.filesDir, "thumbs")
        if (thumbDir.exists()) total += dirSize(thumbDir)
        return total
    }

    private fun deleteDirContents(dir: File): Long {
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                freed += deleteDirContents(child)
                child.delete()
            } else {
                val len = child.length()
                if (child.delete()) freed += len
            }
        }
        return freed
    }

    private fun dirSize(dir: File): Long {
        var size = 0L
        dir.listFiles()?.forEach { child ->
            size += if (child.isDirectory) dirSize(child) else child.length()
        }
        return size
    }

    private fun generatePin(): String = (1000..9999).random().toString()

    companion object {
        private const val KEY_AUTO_HIDE_SEC = "auto_hide_sec"
        private const val KEY_DEFAULT_FILTER = "default_filter"
        private const val KEY_DEFAULT_VIEWER_MODE = "default_viewer_mode"
        private const val KEY_FORCE_LTR = "force_ltr"
        private const val KEY_LITE_MODE = "lite_mode"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_PAIRING_PIN = "pairing_pin"
        private const val KEY_LAST_REMOTE_IP = "last_remote_ip"
        private const val KEY_RECENT_DOCS = "recent_docs_json"
        private const val KEY_USB_TREE_URIS = "usb_tree_uris"
        private const val KEY_CAL_BRIGHTNESS = "cal_brightness"
        private const val KEY_CAL_CONTRAST = "cal_contrast"
        private const val KEY_CAL_WARMTH = "cal_warmth"
        private const val KEY_CAL_SATURATION = "cal_saturation"
        private const val KEY_CAL_OVERSCAN = "cal_overscan"
        private const val KEY_CAL_INVERT = "cal_invert"
        private const val KEY_CAL_WIN_BRIGHTNESS = "cal_win_brightness"
        private const val KEY_CAL_SYS_BRIGHTNESS = "cal_sys_brightness"
        private const val KEY_CAL_PRESET = "cal_preset"
        private const val KEY_KEYSTONE_JSON = "keystone_state_json"
        private const val KEY_LIBRARY_SORT = "library_sort_mode"
    }
}
