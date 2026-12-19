package com.example.core

import android.content.Context
import com.example.data.DEFAULT_COLLECTIONS
import com.example.data.GridOverlayType
import com.example.data.PageAnnotationState
import com.example.data.PageBookmark
import com.example.network.LiveSyncCodec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class PersistedDocumentData(
    val annotationsByPage: Map<Int, PageAnnotationState> = emptyMap(),
    val bookmarks: List<PageBookmark> = emptyList(),
    val isRtlReading: Boolean = true,
    val rotationDegrees: Int = 0
)

/**
 * Lightweight, zero-overhead JSON persistence store in internal filesDir for:
 * - Auto-saved vector annotations & grids per PDF document (survives closing & reopening!)
 * - Named page bookmarks per document
 * - Per-document Arabic RTL vs English LTR reading direction & rotation
 * - Custom Library collections/tags & display labels without ever moving user files on disk
 */
class DocumentAnnotationsStore(private val context: Context) {

    private val prefs = context.getSharedPreferences("elgazzar_doc_meta", Context.MODE_PRIVATE)
    private val annotationsDir: File
        get() = File(context.filesDir, "annotations").apply { mkdirs() }

    fun docStableKey(localPath: String?, uriString: String): String {
        val raw = (localPath?.takeIf { it.isNotBlank() } ?: uriString).lowercase()
        val digest = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun loadDocumentData(localPath: String?, uriString: String): PersistedDocumentData {
        val file = File(annotationsDir, "${docStableKey(localPath, uriString)}.json")
        if (!file.exists()) return PersistedDocumentData()
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val isRtl = root.optBoolean("isRtlReading", true)
            val rot = (root.optInt("rotationDegrees", 0) % 360 + 360) % 360

            val pagesMap = LinkedHashMap<Int, PageAnnotationState>()
            val pagesObj = root.optJSONObject("pages")
            if (pagesObj != null) {
                val keys = pagesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val pageIdx = key.toIntOrNull() ?: continue
                    val pObj = pagesObj.optJSONObject(key) ?: continue
                    val gridName = pObj.optString("grid", GridOverlayType.NONE.name)
                    val grid = GridOverlayType.entries.firstOrNull { it.name == gridName } ?: GridOverlayType.NONE
                    val itemsArr = pObj.optJSONArray("items")
                    val items = buildList {
                        if (itemsArr != null) {
                            for (i in 0 until itemsArr.length()) {
                                val itemJson = itemsArr.optString(i)
                                LiveSyncCodec.decodeAnnotation(itemJson)?.let { add(it) }
                            }
                        }
                    }
                    if (items.isNotEmpty() || grid != GridOverlayType.NONE) {
                        pagesMap[pageIdx] = PageAnnotationState(items = items, gridOverlay = grid)
                    }
                }
            }

            val bookmarks = buildList {
                val bmArr = root.optJSONArray("bookmarks")
                if (bmArr != null) {
                    for (i in 0 until bmArr.length()) {
                        val b = bmArr.optJSONObject(i) ?: continue
                        add(
                            PageBookmark(
                                pageIndex = b.optInt("page", 0).coerceAtLeast(0),
                                note = b.optString("note", ""),
                                createdAtMillis = b.optLong("ts", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }.sortedBy { it.pageIndex }

            PersistedDocumentData(
                annotationsByPage = pagesMap,
                bookmarks = bookmarks,
                isRtlReading = isRtl,
                rotationDegrees = rot
            )
        } catch (_: Exception) {
            PersistedDocumentData()
        }
    }

    fun saveDocumentData(
        localPath: String?,
        uriString: String,
        data: PersistedDocumentData
    ) {
        try {
            val file = File(annotationsDir, "${docStableKey(localPath, uriString)}.json")
            val hasContent = data.annotationsByPage.values.any { it.items.isNotEmpty() || it.gridOverlay != GridOverlayType.NONE } ||
                data.bookmarks.isNotEmpty() ||
                !data.isRtlReading ||
                data.rotationDegrees != 0
            if (!hasContent) {
                if (file.exists()) file.delete()
                return
            }

            val root = JSONObject().apply {
                put("isRtlReading", data.isRtlReading)
                put("rotationDegrees", data.rotationDegrees)
                val pagesObj = JSONObject()
                data.annotationsByPage.forEach { (pageIdx, pageState) ->
                    if (pageState.items.isNotEmpty() || pageState.gridOverlay != GridOverlayType.NONE) {
                        val pObj = JSONObject()
                        pObj.put("grid", pageState.gridOverlay.name)
                        val arr = JSONArray()
                        pageState.items.forEach { item ->
                            arr.put(LiveSyncCodec.encodeAnnotation(item))
                        }
                        pObj.put("items", arr)
                        pagesObj.put(pageIdx.toString(), pObj)
                    }
                }
                put("pages", pagesObj)

                val bmArr = JSONArray()
                data.bookmarks.sortedBy { it.pageIndex }.forEach { bm ->
                    bmArr.put(
                        JSONObject().apply {
                            put("page", bm.pageIndex)
                            put("note", bm.note)
                            put("ts", bm.createdAtMillis)
                        }
                    )
                }
                put("bookmarks", bmArr)
            }
            val tmp = File(annotationsDir, "${file.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    // --- Custom Collections / Tags & Display Labels (non-destructive, never moves disk files) ---

    fun loadAllCollections(): List<String> {
        val raw = prefs.getString(KEY_COLLECTIONS, null) ?: return DEFAULT_COLLECTIONS
        return try {
            val arr = JSONArray(raw)
            val list = LinkedHashSet<String>()
            list.addAll(DEFAULT_COLLECTIONS)
            for (i in 0 until arr.length()) {
                val t = arr.optString(i).trim()
                if (t.isNotBlank()) list.add(t)
            }
            list.toList()
        } catch (_: Exception) {
            DEFAULT_COLLECTIONS
        }
    }

    fun addCollection(tagName: String): List<String> {
        val clean = tagName.trim().take(24)
        if (clean.isBlank()) return loadAllCollections()
        val updated = (loadAllCollections() + clean).distinct()
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        prefs.edit().putString(KEY_COLLECTIONS, arr.toString()).apply()
        return updated
    }

    fun loadDocumentTagsMap(): Map<String, List<String>> {
        val raw = prefs.getString(KEY_DOC_TAGS_MAP, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = obj.optJSONArray(k) ?: continue
                    val tags = buildList {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { add(it) }
                        }
                    }
                    if (tags.isNotEmpty()) put(k, tags)
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveDocumentTagsMap(map: Map<String, List<String>>) {
        val obj = JSONObject()
        map.forEach { (k, tags) ->
            if (tags.isNotEmpty()) {
                val arr = JSONArray()
                tags.distinct().forEach { arr.put(it) }
                obj.put(k, arr)
            }
        }
        prefs.edit().putString(KEY_DOC_TAGS_MAP, obj.toString()).apply()
    }

    fun loadDisplayLabelsMap(): Map<String, String> {
        val raw = prefs.getString(KEY_DISPLAY_LABELS_MAP, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k).trim()
                    if (v.isNotBlank()) put(k, v)
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveDisplayLabelsMap(map: Map<String, String>) {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            if (v.isNotBlank()) obj.put(k, v.trim())
        }
        prefs.edit().putString(KEY_DISPLAY_LABELS_MAP, obj.toString()).apply()
    }

    companion object {
        private const val KEY_COLLECTIONS = "custom_collections_json"
        private const val KEY_DOC_TAGS_MAP = "doc_tags_map_json"
        private const val KEY_DISPLAY_LABELS_MAP = "doc_display_labels_json"
    }
}
