package com.example.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.data.LiveSyncEvent
import com.example.data.RecentDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicReference

data class RemoteCommandEvent(
    val action: String,
    val x: Float? = null,
    val y: Float? = null,
    val page: Int? = null
)

data class ReceivedFrame(
    val bitmap: Bitmap,
    val width: Int,
    val height: Int,
    val receivedAtMillis: Long,
    val sentTimestampMillis: Long
)

/**
 * Pure Java ServerSocket lightweight HTTP/1.1 Web Portal + Screen Receiver + Remote Control server.
 * Zero heavy dependencies (no Ktor/Netty), runs effortlessly on 1 GB RAM HY300A over Mobile Hotspot.
 */
class LocalPortalServer(
    private val context: Context,
    private val port: Int = 8080,
    private val pinProvider: () -> String,
    private val deviceTitleProvider: () -> String,
    private val statusProvider: () -> Pair<String, String>, // (docName, pageText)
    private val filesProvider: () -> List<RecentDocument>,
    private val onFileUploaded: (File, Boolean) -> Unit,
    private val onRemoteCommand: (RemoteCommandEvent) -> Unit,
    private val onScreenFrameReceived: (ReceivedFrame) -> Unit,
    private val onLiveSyncEvent: (LiveSyncEvent) -> Unit = {},
    private val onKeystoneReceived: (String) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val latestJpegBytes = AtomicReference<ByteArray?>(null)

    @Volatile
    var isRunning: Boolean = false
        private set

    fun start(): Boolean {
        if (isRunning) return true
        return try {
            val socket = ServerSocket(port)
            socket.reuseAddress = true
            serverSocket = socket
            isRunning = true
            acceptJob = scope.launch {
                while (isActive && isRunning) {
                    try {
                        val client = socket.accept()
                        launch { handleClient(client) }
                    } catch (e: Exception) {
                        if (isRunning) Log.w("LocalPortalServer", "Accept error: ${e.message}")
                    }
                }
            }
            true
        } catch (e: Exception) {
            Log.e("LocalPortalServer", "Failed to start server on $port: ${e.message}")
            isRunning = false
            false
        }
    }

    fun stop() {
        isRunning = false
        acceptJob?.cancel()
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = 15_000
                val input = BufferedInputStream(client.getInputStream(), 32 * 1024)
                val output = client.getOutputStream()

                val requestLine = readLineAscii(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawTarget = parts[1]
                val path = rawTarget.substringBefore("?")
                val query = parseQuery(rawTarget.substringAfter("?", ""))

                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readLineAscii(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                    }
                }
                val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L

                when {
                    method == "OPTIONS" -> sendSimpleResponse(output, 204, "text/plain", ByteArray(0))
                    method == "GET" && (path == "/" || path == "/index.html") -> {
                        val html = buildArabicWebPortalHtml(deviceTitleProvider(), pinProvider())
                        sendSimpleResponse(output, 200, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8))
                    }
                    method == "GET" && path == "/api/status" -> {
                        val (docName, pageText) = statusProvider()
                        val json = JSONObject().apply {
                            put("ok", true)
                            put("device", deviceTitleProvider())
                            put("document", docName)
                            put("page", pageText)
                            put("pin", pinProvider())
                            put("pinRequired", true)
                        }
                        sendJson(output, 200, json.toString())
                    }
                    method == "GET" && path == "/api/files" -> {
                        val arr = JSONArray()
                        filesProvider().forEach { doc ->
                            val f = doc.localPath?.let { File(it) }
                            if (f != null && f.exists() && f.canRead()) {
                                arr.put(
                                    JSONObject().apply {
                                        put("id", doc.id)
                                        put("name", doc.name)
                                        put("size", f.length())
                                        put("type", doc.type.name)
                                        put("source", doc.sourceLabel)
                                    }
                                )
                            }
                        }
                        sendJson(output, 200, JSONObject().put("files", arr).toString())
                    }
                    method == "GET" && path == "/api/download" -> {
                        val id = query["id"]
                        val doc = filesProvider().firstOrNull { it.id == id }
                        val file = doc?.localPath?.let { File(it) }
                        if (file == null || !file.exists() || !file.canRead()) {
                            sendJson(output, 404, """{"ok":false,"error":"File not found"}""")
                        } else {
                            sendFileResponse(output, file, doc.name)
                        }
                    }
                    method == "POST" && path == "/api/upload" -> {
                        val providedPin = headers["x-pin"] ?: query["pin"] ?: ""
                        if (providedPin != pinProvider()) {
                            sendJson(output, 403, """{"ok":false,"error":"PIN غير صحيح"}""")
                            return
                        }
                        val maxUpload = 150L * 1024L * 1024L
                        if (contentLength <= 0L || contentLength > maxUpload) {
                            sendJson(output, 400, """{"ok":false,"error":"حجم الملف غير صالح"}""")
                            return
                        }
                        val autoOpen = (headers["x-auto-open"] ?: query["autoOpen"] ?: "true") == "true"
                        val inboxDir = File(context.filesDir, "received").apply { mkdirs() }
                        val contentType = headers["content-type"].orEmpty()
                        val boundary = extractMultipartBoundary(contentType)

                        val outFile: File = if (boundary != null) {
                            val fallbackName = headers["x-file-name"]?.let { safeUrlDecode(it) }
                                ?: query["name"]
                                ?: "uploaded_${System.currentTimeMillis()}.pdf"
                            streamMultipartFileToDisk(
                                input = input,
                                totalLength = contentLength,
                                boundary = boundary,
                                destDir = inboxDir,
                                fallbackFileName = fallbackName
                            ) ?: run {
                                sendJson(output, 400, """{"ok":false,"error":"تعذر قراءة الملف المرفق"}""")
                                return
                            }
                        } else {
                            val rawFileName = headers["x-file-name"]?.let { safeUrlDecode(it) }
                                ?: query["name"]
                                ?: "uploaded_${System.currentTimeMillis()}.pdf"
                            val target = File(inboxDir, sanitizeFileName(rawFileName))
                            copyFixedLength(input, target, contentLength)
                            target
                        }
                        onFileUploaded(outFile, autoOpen)
                        sendJson(output, 200, JSONObject().put("ok", true).put("name", outFile.name).toString())
                    }
                    method == "POST" && path == "/api/remote" -> {
                        val providedPin = headers["x-pin"] ?: query["pin"] ?: ""
                        if (providedPin != pinProvider()) {
                            sendJson(output, 403, """{"ok":false,"error":"PIN غير صحيح"}""")
                            return
                        }
                        val bodyBytes = readFixedLengthBytes(input, contentLength.coerceIn(0L, 16_384L).toInt())
                        val obj = JSONObject(String(bodyBytes, Charsets.UTF_8))
                        val action = obj.optString("action", "")
                        val x = if (obj.has("x")) obj.optDouble("x").toFloat() else null
                        val y = if (obj.has("y")) obj.optDouble("y").toFloat() else null
                        val page = if (obj.has("page")) obj.optInt("page") else null
                        if (action.isNotBlank()) {
                            onRemoteCommand(RemoteCommandEvent(action = action, x = x, y = y, page = page))
                        }
                        sendJson(output, 200, """{"ok":true}""")
                    }
                    method == "POST" && path == "/api/sync" -> {
                        val providedPin = headers["x-pin"] ?: query["pin"] ?: ""
                        if (providedPin != pinProvider()) {
                            sendJson(output, 403, """{"ok":false,"error":"PIN غير صحيح"}""")
                            return
                        }
                        val bodyBytes = readFixedLengthBytes(input, contentLength.coerceIn(0L, 256_000L).toInt())
                        val obj = JSONObject(String(bodyBytes, Charsets.UTF_8))
                        val action = obj.optString("action", "")
                        if (action.isNotBlank()) {
                            onLiveSyncEvent(
                                LiveSyncEvent(
                                    action = action,
                                    pageIndex = if (obj.has("pageIndex")) obj.optInt("pageIndex") else null,
                                    zoom = if (obj.has("zoom")) obj.optDouble("zoom").toFloat() else null,
                                    x = if (obj.has("x")) obj.optDouble("x").toFloat() else null,
                                    y = if (obj.has("y")) obj.optDouble("y").toFloat() else null,
                                    annotationJson = obj.optString("annotation").takeIf { it.isNotBlank() }
                                )
                            )
                        }
                        sendJson(output, 200, """{"ok":true}""")
                    }
                    method == "POST" && path == "/api/keystone" -> {
                        val providedPin = headers["x-pin"] ?: query["pin"] ?: ""
                        if (providedPin != pinProvider()) {
                            sendJson(output, 403, """{"ok":false,"error":"PIN"}""")
                            return
                        }
                        val bodyBytes = readFixedLengthBytes(input, contentLength.coerceIn(0L, 16_384L).toInt())
                        val body = String(bodyBytes, Charsets.UTF_8)
                        if (body.isBlank() || !com.example.projector.KeystoneProjectionEngine.validateKeystoneJson(body)) {
                            sendJson(output, 400, """{"ok":false,"error":"Invalid keystone payload"}""")
                            return
                        }
                        onKeystoneReceived(body)
                        sendJson(output, 200, """{"ok":true}""")
                    }
                    method == "POST" && path == "/api/push-frame" -> {
                        val providedPin = headers["x-pin"] ?: query["pin"] ?: ""
                        if (providedPin != pinProvider()) {
                            sendJson(output, 403, """{"ok":false,"error":"PIN"}""")
                            return
                        }
                        val len = contentLength.coerceIn(0L, 2 * 1024 * 1024L).toInt()
                        if (len > 64) {
                            val jpeg = readFixedLengthBytes(input, len)
                            latestJpegBytes.set(jpeg)
                            val opts = BitmapFactory.Options().apply {
                                inPreferredConfig = Bitmap.Config.RGB_565
                            }
                            val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts)
                            if (bmp != null) {
                                val sentTs = headers["x-frame-ts"]?.toLongOrNull() ?: System.currentTimeMillis()
                                onScreenFrameReceived(
                                    ReceivedFrame(
                                        bitmap = bmp,
                                        width = bmp.width,
                                        height = bmp.height,
                                        receivedAtMillis = System.currentTimeMillis(),
                                        sentTimestampMillis = sentTs
                                    )
                                )
                            }
                        }
                        sendJson(output, 200, """{"ok":true}""")
                    }
                    method == "GET" && path == "/stream.mjpeg" -> {
                        streamMjpeg(output)
                    }
                    else -> sendJson(output, 404, """{"ok":false,"error":"Not found"}""")
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun streamMjpeg(output: OutputStream) {
        val boundary = "elgazzarframe"
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Connection: close\r\n")
            append("Content-Type: multipart/x-mixed-replace; boundary=$boundary\r\n\r\n")
        }
        try {
            output.write(header.toByteArray(Charsets.US_ASCII))
            output.flush()
            var lastRef: ByteArray? = null
            while (isRunning) {
                val frame = latestJpegBytes.get()
                if (frame != null && frame !== lastRef) {
                    lastRef = frame
                    val part = "--$boundary\r\nContent-Type: image/jpeg\r\nContent-Length: ${frame.size}\r\n\r\n"
                    output.write(part.toByteArray(Charsets.US_ASCII))
                    output.write(frame)
                    output.write("\r\n".toByteArray(Charsets.US_ASCII))
                    output.flush()
                } else {
                    Thread.sleep(45)
                }
            }
        } catch (_: Exception) {
            // Client closed stream cleanly
        }
    }

    private fun sendFileResponse(output: OutputStream, file: File, displayName: String) {
        val safeHeaderName = sanitizeFileName(displayName)
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/octet-stream\r\n")
            append("Content-Disposition: attachment; filename=\"$safeHeaderName\"\r\n")
            append("Content-Length: ${file.length()}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        FileInputStream(file).use { fis ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
            }
        }
        output.flush()
    }

    private fun sendJson(output: OutputStream, code: Int, json: String) {
        sendSimpleResponse(output, code, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
    }

    private fun sendSimpleResponse(output: OutputStream, code: Int, contentType: String, body: ByteArray) {
        val statusText = when (code) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            else -> "Error"
        }
        val header = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Content-Type, X-Pin, X-File-Name, X-Auto-Open, X-Frame-Ts\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun readLineAscii(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("US-ASCII")
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.US_ASCII)
            }
            baos.write(b)
            prev = b
        }
    }

    private fun readFixedLengthBytes(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(out, offset, length - offset)
            if (read <= 0) break
            offset += read
        }
        return if (offset == length) out else out.copyOf(offset)
    }

    private fun copyFixedLength(input: InputStream, dest: File, length: Long) {
        FileOutputStream(dest).use { fos ->
            val buf = ByteArray(32 * 1024)
            var remaining = length
            while (remaining > 0L) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val n = input.read(buf, 0, toRead)
                if (n <= 0) break
                fos.write(buf, 0, n)
                remaining -= n
            }
        }
    }

    private fun extractMultipartBoundary(contentType: String): String? {
        if (!contentType.contains("multipart/form-data", ignoreCase = true)) return null
        val match = Regex("boundary=([^;\\s]+)", RegexOption.IGNORE_CASE).find(contentType) ?: return null
        return match.groupValues[1].trim().trim('"')
    }

    /**
     * Streams a multipart/form-data file part directly to disk using a bounded 32 KB sliding window.
     * Never buffers large PDFs in RAM — safe for 1 GB RAM HY300A smart projectors.
     */
    private fun streamMultipartFileToDisk(
        input: InputStream,
        totalLength: Long,
        boundary: String,
        destDir: File,
        fallbackFileName: String
    ): File? {
        var remaining = totalLength
        fun readBoundedLine(): String? {
            if (remaining <= 0L) return null
            val baos = ByteArrayOutputStream()
            var prev = -1
            while (remaining > 0L) {
                val b = input.read()
                if (b == -1) break
                remaining--
                if (b == '\n'.code) {
                    val bytes = baos.toByteArray()
                    val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                    return String(bytes, 0, len, Charsets.UTF_8)
                }
                baos.write(b)
                prev = b
            }
            return if (baos.size() == 0) null else baos.toString("UTF-8")
        }

        val dashBoundary = "--$boundary"
        // Advance to opening boundary
        var line = readBoundedLine()
        while (line != null && !line.startsWith(dashBoundary)) {
            line = readBoundedLine()
        }
        if (line == null) return null

        // Parse part headers to extract filename if present
        var detectedName = fallbackFileName
        while (true) {
            val h = readBoundedLine() ?: return null
            if (h.isEmpty()) break
            if (h.lowercase().startsWith("content-disposition:")) {
                val fnMatch = Regex("filename=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(h)
                if (fnMatch != null) {
                    detectedName = fnMatch.groupValues[1]
                }
            }
        }

        val destFile = File(destDir, sanitizeFileName(detectedName))
        val endMarker = "\r\n$dashBoundary".toByteArray(Charsets.US_ASCII)
        val chunkBuf = ByteArray(32 * 1024)
        var carry = ByteArray(0)
        var foundBoundary = false

        FileOutputStream(destFile).use { fos ->
            while (remaining > 0L && !foundBoundary) {
                val toRead = minOf(chunkBuf.size.toLong(), remaining).toInt()
                val n = input.read(chunkBuf, 0, toRead)
                if (n <= 0) break
                remaining -= n

                val combined = ByteArray(carry.size + n)
                if (carry.isNotEmpty()) System.arraycopy(carry, 0, combined, 0, carry.size)
                System.arraycopy(chunkBuf, 0, combined, carry.size, n)

                val idx = indexOfBytes(combined, endMarker)
                if (idx >= 0) {
                    if (idx > 0) fos.write(combined, 0, idx)
                    foundBoundary = true
                } else {
                    val safeWriteLen = (combined.size - endMarker.size).coerceAtLeast(0)
                    if (safeWriteLen > 0) {
                        fos.write(combined, 0, safeWriteLen)
                        carry = combined.copyOfRange(safeWriteLen, combined.size)
                    } else {
                        carry = combined
                    }
                }
            }
            if (!foundBoundary && carry.isNotEmpty()) {
                fos.write(carry)
            }
        }
        // Drain any trailing multipart closing bytes cleanly
        while (remaining > 0L) {
            val toSkip = minOf(chunkBuf.size.toLong(), remaining).toInt()
            val n = input.read(chunkBuf, 0, toSkip)
            if (n <= 0) break
            remaining -= n
        }
        return destFile
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun parseQuery(queryStr: String): Map<String, String> {
        if (queryStr.isBlank()) return emptyMap()
        return queryStr.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null else safeUrlDecode(pair.substring(0, idx)) to safeUrlDecode(pair.substring(idx + 1))
        }.toMap()
    }

    private fun safeUrlDecode(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (_: Exception) {
        s
    }

    private fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = base.replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF -]"), "_").trim()
        return cleaned.ifBlank { "file_${System.currentTimeMillis()}.pdf" }
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun buildArabicWebPortalHtml(deviceName: String, pin: String): String {
        val safeTitle = escapeHtml(deviceName)
        return """
<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>Elgazzar PDF — بوابة الإرسال السريع</title>
<style>
  body{margin:0;font-family:system-ui,-apple-system,sans-serif;background:#0A0D12;color:#F8FAFC;padding:16px}
  .card{background:#131822;border:1px solid #212B3B;border-radius:20px;padding:16px;margin-bottom:14px}
  h1{font-size:20px;margin:0 0 6px} .sub{color:#94A3B8;font-size:13px;margin:0 0 12px}
  .row{display:flex;gap:10px;flex-wrap:wrap}
  input[type=text],input[type=file]{width:100%;box-sizing:border-box;background:#0A0D12;color:#F8FAFC;border:1px solid #334155;border-radius:12px;padding:12px;margin-bottom:10px;font-size:15px}
  button{background:#3B82F6;color:#fff;border:none;border-radius:14px;padding:12px 16px;font-size:15px;font-weight:700;cursor:pointer;flex:1;min-height:48px}
  button.green{background:#10B981} button.dark{background:#1E293B;border:1px solid #334155} button.red{background:#DC2626}
  #pad{width:100%;height:170px;background:radial-gradient(circle at center,#1E293B,#0A0D12);border:2px dashed #38BDF8;border-radius:16px;touch-action:none;display:flex;align-items:center;justify-content:center;color:#94A3B8;font-size:14px;margin-top:8px}
  .file-item{display:flex;justify-content:space-between;align-items:center;padding:10px;border-bottom:1px solid #212B3B}
  a.dl{color:#38BDF8;text-decoration:none;font-weight:700}
  #prog{height:8px;background:#1E293B;border-radius:8px;overflow:hidden;margin-top:8px;display:none}
  #progBar{height:100%;width:0;background:#10B981;transition:width .15s}
</style>
</head>
<body>
<div class="card">
  <h1>Elgazzar PDF</h1>
  <p class="sub">متصل بـ: $safeTitle • اتصال محلي فوري بدون إنترنت</p>
  <label style="font-size:13px;color:#94A3B8">رمز الاقتران (PIN):</label>
  <input id="pin" type="text" value="$pin" inputmode="numeric" maxlength="4"/>
</div>

<div class="card">
  <h1>إرسال ملف إلى البروجكتور</h1>
  <input id="fileInput" type="file" accept=".pdf,image/*,.txt,.md,.pptx,.docx"/>
  <label style="display:flex;align-items:center;gap:8px;margin-bottom:10px;font-size:14px">
    <input id="autoOpen" type="checkbox" checked/> فتح الملف تلقائياً على شاشة البروجكتور
  </label>
  <button class="green" onclick="uploadFile()">إرسال الملف الآن</button>
  <div id="prog"><div id="progBar"></div></div>
  <p id="upStatus" class="sub" style="margin-top:8px"></p>
</div>

<div class="card">
  <h1>ريموت التحكم والليزر المباشر</h1>
  <div class="row" style="margin-bottom:10px">
    <button onclick="cmd('prev')">الشريحة السابقة</button>
    <button onclick="cmd('next')">الشريحة التالية</button>
  </div>
  <div class="row" style="margin-bottom:10px">
    <button class="dark" onclick="cmd('zoom_in')">تكبير +</button>
    <button class="dark" onclick="cmd('zoom_out')">تصغير -</button>
    <button class="dark" onclick="cmd('black')">شاشة سوداء</button>
    <button class="dark" onclick="cmd('freeze')">تجميد</button>
    <button class="dark" onclick="cmd('home')">الرئيسية</button>
  </div>
  <div id="pad">حرّك إصبعك هنا لتحريك مؤشر الليزر على البروجكتور</div>
</div>

<div class="card">
  <div style="display:flex;justify-content:space-between;align-items:center">
    <h1>ملفات البروجكتور المتاحة للتحميل</h1>
    <button class="dark" style="flex:0;padding:8px 14px" onclick="loadFiles()">تحديث</button>
  </div>
  <div id="filesList" style="margin-top:8px"></div>
</div>

<script>
const pinEl = document.getElementById('pin');
function uploadFile(){
  const f = document.getElementById('fileInput').files[0];
  if(!f){alert('اختر ملفاً أولاً');return;}
  const xhr = new XMLHttpRequest();
  xhr.open('POST', '/api/upload');
  xhr.setRequestHeader('X-Pin', pinEl.value.trim());
  xhr.setRequestHeader('X-File-Name', encodeURIComponent(f.name));
  xhr.setRequestHeader('X-Auto-Open', document.getElementById('autoOpen').checked ? 'true':'false');
  document.getElementById('prog').style.display='block';
  xhr.upload.onprogress = e => { if(e.lengthComputable) document.getElementById('progBar').style.width = Math.round(e.loaded*100/e.total)+'%'; };
  xhr.onload = () => {
    document.getElementById('upStatus').textContent = xhr.status===200 ? 'تم الإرسال بنجاح: '+f.name : 'خطأ: '+xhr.responseText;
    loadFiles();
  };
  xhr.send(f);
}
function cmd(action, extra={}){
  fetch('/api/remote', {
    method:'POST',
    headers:{'Content-Type':'application/json','X-Pin':pinEl.value.trim()},
    body:JSON.stringify(Object.assign({action}, extra))
  }).catch(()=>{});
}
const pad = document.getElementById('pad');
let lastSent = 0;
function sendLaser(e, end){
  const now = Date.now();
  if(!end && now - lastSent < 45) return;
  lastSent = now;
  if(end){ cmd('laser_off'); return; }
  const t = e.touches ? e.touches[0] : e;
  const r = pad.getBoundingClientRect();
  const x = Math.max(0, Math.min(1, (t.clientX - r.left)/r.width));
  const y = Math.max(0, Math.min(1, (t.clientY - r.top)/r.height));
  cmd('laser', {x, y});
}
pad.addEventListener('touchstart', e=>{e.preventDefault();sendLaser(e,false);});
pad.addEventListener('touchmove', e=>{e.preventDefault();sendLaser(e,false);});
pad.addEventListener('touchend', e=>sendLaser(e,true));
pad.addEventListener('mousemove', e=>{if(e.buttons===1)sendLaser(e,false);});
pad.addEventListener('mouseup', e=>sendLaser(e,true));

function loadFiles(){
  fetch('/api/files').then(r=>r.json()).then(d=>{
    const el = document.getElementById('filesList');
    el.innerHTML = '';
    if(!d.files || !d.files.length){
      const p = document.createElement('p');
      p.className = 'sub';
      p.textContent = 'لا توجد ملفات محلية بعد';
      el.appendChild(p);
      return;
    }
    d.files.forEach(f => {
      const row = document.createElement('div');
      row.className = 'file-item';
      const span = document.createElement('span');
      span.textContent = f.name;
      const a = document.createElement('a');
      a.className = 'dl';
      a.href = '/api/download?id=' + encodeURIComponent(f.id);
      a.textContent = 'تنزيل';
      row.appendChild(span);
      row.appendChild(a);
      el.appendChild(row);
    });
  }).catch(()=>{});
}
loadFiles();
</script>
</body>
</html>
        """.trimIndent()
    }
}
