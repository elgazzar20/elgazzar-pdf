package com.example.network

import com.example.data.DiscoveredPeer
import com.example.data.LiveSyncEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

data class RemoteDeviceStatus(
    val deviceName: String,
    val documentName: String,
    val pageText: String
)

data class RemoteFileInfo(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val type: String
)

/**
 * Pure HttpURLConnection client for Phone <-> Projector communication over Mobile Hotspot / Direct LAN.
 */
object LanClient {

    suspend fun pingDevice(targetIp: String, port: Int = 8080): Result<RemoteDeviceStatus> =
        withContext(Dispatchers.IO) {
            try {
                val conn = (URL("http://$targetIp:$port/api/status").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3500
                    readTimeout = 3500
                    requestMethod = "GET"
                }
                val code = conn.responseCode
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                if (code != 200) return@withContext Result.failure(IllegalStateException("HTTP $code"))
                val obj = JSONObject(body)
                Result.success(
                    RemoteDeviceStatus(
                        deviceName = obj.optString("device", targetIp),
                        documentName = obj.optString("document", ""),
                        pageText = obj.optString("page", "")
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun sendRemoteCommand(
        targetIp: String,
        pin: String,
        action: String,
        x: Float? = null,
        y: Float? = null,
        page: Int? = null,
        port: Int = 8080
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("action", action)
            if (x != null) put("x", x.toDouble())
            if (y != null) put("y", y.toDouble())
            if (page != null) put("page", page)
        }.toString().toByteArray(Charsets.UTF_8)

        val maxAttempts = if (action == "laser") 1 else 2
        var lastErr: Exception? = null
        repeat(maxAttempts) { attempt ->
            try {
                val conn = (URL("http://$targetIp:$port/api/remote").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2200
                    readTimeout = 2200
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("X-Pin", pin)
                    setFixedLengthStreamingMode(payload.size)
                }
                conn.outputStream.use { it.write(payload) }
                val code = conn.responseCode
                conn.disconnect()
                if (code == 200) return@withContext Result.success(Unit)
                if (code == 403) return@withContext Result.failure(IllegalStateException("رمز PIN غير صحيح"))
                lastErr = IllegalStateException("فشل الأمر (HTTP $code)")
            } catch (e: Exception) {
                lastErr = e
            }
            if (attempt + 1 < maxAttempts) delay(160L)
        }
        Result.failure(lastErr ?: IllegalStateException("تعذر الاتصال"))
    }

    suspend fun uploadFile(
        targetIp: String,
        pin: String,
        file: File,
        displayName: String,
        autoOpen: Boolean = true,
        port: Int = 8080,
        cancelFlag: AtomicBoolean? = null,
        onProgress: (Float) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val total = file.length().coerceAtLeast(1L)
            val conn = (URL("http://$targetIp:$port/api/upload").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 30_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/octet-stream")
                setRequestProperty("X-Pin", pin)
                setRequestProperty("X-File-Name", URLEncoder.encode(displayName, "UTF-8"))
                setRequestProperty("X-Auto-Open", if (autoOpen) "true" else "false")
                setFixedLengthStreamingMode(total)
            }
            FileInputStream(file).use { fis ->
                conn.outputStream.use { os ->
                    val buf = ByteArray(32 * 1024)
                    var sent = 0L
                    while (true) {
                        if (cancelFlag?.get() == true) {
                            conn.disconnect()
                            return@withContext Result.failure(IllegalStateException("تم إلغاء الإرسال"))
                        }
                        val n = fis.read(buf)
                        if (n <= 0) break
                        os.write(buf, 0, n)
                        sent += n
                        onProgress((sent.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                    os.flush()
                }
            }
            val code = conn.responseCode
            conn.disconnect()
            if (code == 200) Result.success(Unit) else Result.failure(IllegalStateException("فشل الإرسال (HTTP $code)"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendLiveSyncEvent(
        targetIp: String,
        pin: String,
        event: LiveSyncEvent,
        port: Int = 8080
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("action", event.action)
            if (event.pageIndex != null) put("pageIndex", event.pageIndex)
            if (event.zoom != null) put("zoom", event.zoom.toDouble())
            if (event.x != null) put("x", event.x.toDouble())
            if (event.y != null) put("y", event.y.toDouble())
            if (!event.annotationJson.isNullOrBlank()) put("annotation", event.annotationJson)
        }.toString().toByteArray(Charsets.UTF_8)

        val maxAttempts = if (event.action == "laser") 1 else 3
        var lastErr: Exception? = null
        repeat(maxAttempts) { attempt ->
            try {
                val conn = (URL("http://$targetIp:$port/api/sync").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 1800
                    readTimeout = 1800
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("X-Pin", pin)
                    setFixedLengthStreamingMode(payload.size)
                }
                conn.outputStream.use { it.write(payload) }
                val code = conn.responseCode
                conn.disconnect()
                if (code == 200) return@withContext Result.success(Unit)
                if (code == 403) return@withContext Result.failure(IllegalStateException("رمز PIN غير صحيح"))
                lastErr = IllegalStateException("HTTP $code")
            } catch (e: Exception) {
                lastErr = e
            }
            if (attempt + 1 < maxAttempts) delay(180L * (attempt + 1))
        }
        Result.failure(lastErr ?: IllegalStateException("انقطع الاتصال مؤقتًا"))
    }

    suspend fun fetchRemoteFiles(targetIp: String, port: Int = 8080): Result<List<RemoteFileInfo>> =
        withContext(Dispatchers.IO) {
            try {
                val conn = (URL("http://$targetIp:$port/api/files").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3500
                    readTimeout = 5000
                    requestMethod = "GET"
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val arr = JSONObject(body).optJSONArray("files") ?: return@withContext Result.success(emptyList())
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        add(
                            RemoteFileInfo(
                                id = o.getString("id"),
                                name = o.getString("name"),
                                sizeBytes = o.optLong("size", 0L),
                                type = o.optString("type", "PDF")
                            )
                        )
                    }
                }
                Result.success(list)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun downloadRemoteFile(
        targetIp: String,
        fileId: String,
        destFile: File,
        port: Int = 8080
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val encodedId = URLEncoder.encode(fileId, "UTF-8")
            val conn = (URL("http://$targetIp:$port/api/download?id=$encodedId").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 30_000
                requestMethod = "GET"
            }
            if (conn.responseCode != 200) {
                conn.disconnect()
                return@withContext Result.failure(IllegalStateException("HTTP ${conn.responseCode}"))
            }
            conn.inputStream.use { ins ->
                FileOutputStream(destFile).use { fos ->
                    ins.copyTo(fos, 32 * 1024)
                }
            }
            conn.disconnect()
            Result.success(destFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pushKeystone(
        targetIp: String,
        pin: String,
        keystoneJson: String,
        port: Int = 8080
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = keystoneJson.toByteArray(Charsets.UTF_8)
            val conn = (URL("http://$targetIp:$port/api/keystone").openConnection() as HttpURLConnection).apply {
                connectTimeout = 2500
                readTimeout = 2500
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Pin", pin)
                setFixedLengthStreamingMode(payload.size)
            }
            conn.outputStream.use { it.write(payload) }
            val code = conn.responseCode
            conn.disconnect()
            if (code == 200) Result.success(Unit) else Result.failure(IllegalStateException("HTTP $code"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Fast automatic projector discovery probing Hotspot gateways (192.168.43.1, 192.168.x.1)
     * and common local subnet addresses concurrently on port 8080 without requiring IP typing.
     */
    suspend fun fastProbeForProjectors(
        localIp: String?,
        hotspotGatewayIp: String?,
        lastKnownIp: String?,
        port: Int = 8080
    ): List<DiscoveredPeer> = withContext(Dispatchers.IO) {
        val myIps = NetworkUtils.getAllLocalIpv4Addresses().toMutableSet()
        if (!localIp.isNullOrBlank()) myIps.add(localIp)

        // Priority hosts first (last known IP, gateway, common hotspot gateways)
        val priorityCandidates = LinkedHashSet<String>()
        if (!lastKnownIp.isNullOrBlank() && lastKnownIp !in myIps) priorityCandidates.add(lastKnownIp)
        if (!hotspotGatewayIp.isNullOrBlank() && hotspotGatewayIp !in myIps) priorityCandidates.add(hotspotGatewayIp)
        listOf("192.168.43.1", "192.168.49.1", "192.168.137.1").forEach { if (it !in myIps) priorityCandidates.add(it) }

        val quickFound = coroutineScope {
            priorityCandidates.map { ip -> async { probeSingleHost(ip, port) } }.awaitAll().filterNotNull()
        }
        if (quickFound.isNotEmpty()) return@withContext quickFound

        // Full /24 subnet scan (all .1..254) across every active Wi-Fi / Hotspot / Wi-Fi Direct subnet!
        // Uses fast 280ms TCP port-8080 check in chunks of 48 -> completes in ~1.5s and finds any random DHCP IP.
        val subnets = LinkedHashSet<String>()
        myIps.forEach { ip ->
            if (ip.count { it == '.' } == 3) subnets.add(ip.substringBeforeLast("."))
        }
        if (!hotspotGatewayIp.isNullOrBlank() && hotspotGatewayIp.count { it == '.' } == 3) {
            subnets.add(hotspotGatewayIp.substringBeforeLast("."))
        }
        if (subnets.isEmpty()) subnets.add("192.168.43")

        val allIps = buildList {
            subnets.forEach { prefix ->
                for (host in 1..254) {
                    val ip = "$prefix.$host"
                    if (ip !in myIps && ip !in priorityCandidates) add(ip)
                }
            }
        }

        val found = mutableListOf<DiscoveredPeer>()
        for (chunk in allIps.chunked(48)) {
            val openIps = coroutineScope {
                chunk.map { ip ->
                    async {
                        val open = try {
                            Socket().use { s ->
                                s.connect(InetSocketAddress(ip, port), 280)
                                true
                            }
                        } catch (_: Exception) {
                            false
                        }
                        if (open) ip else null
                    }
                }.awaitAll().filterNotNull()
            }
            if (openIps.isNotEmpty()) {
                val peers = coroutineScope {
                    openIps.map { ip -> async { probeSingleHost(ip, port) } }.awaitAll().filterNotNull()
                }
                found.addAll(peers)
                if (found.isNotEmpty()) break
            }
        }
        found
    }

    private fun probeSingleHost(ip: String, port: Int): DiscoveredPeer? {
        return try {
            val conn = (URL("http://$ip:$port/api/status").openConnection() as HttpURLConnection).apply {
                connectTimeout = 700
                readTimeout = 800
                requestMethod = "GET"
            }
            val code = conn.responseCode
            val body = if (code == 200) conn.inputStream.bufferedReader().use { it.readText() } else ""
            conn.disconnect()
            if (code == 200) {
                val obj = JSONObject(body)
                if (!obj.optBoolean("ok", false)) return null
                DiscoveredPeer(
                    deviceName = obj.optString("device", "بروجكتور Elgazzar PDF"),
                    ip = ip,
                    port = port,
                    isProjector = true,
                    pinHint = obj.optString("pin", ""),
                    lastSeenMillis = System.currentTimeMillis()
                )
            } else null
        } catch (_: Exception) {
            null
        }
    }

    fun pushScreenFrameSync(
        targetIp: String,
        pin: String,
        jpegBytes: ByteArray,
        port: Int = 8080
    ): Boolean {
        return try {
            val conn = (URL("http://$targetIp:$port/api/push-frame").openConnection() as HttpURLConnection).apply {
                connectTimeout = 1500
                readTimeout = 1500
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "image/jpeg")
                setRequestProperty("X-Pin", pin)
                setRequestProperty("X-Frame-Ts", System.currentTimeMillis().toString())
                setFixedLengthStreamingMode(jpegBytes.size)
            }
            conn.outputStream.use { it.write(jpegBytes) }
            val ok = conn.responseCode == 200
            conn.disconnect()
            ok
        } catch (_: Exception) {
            false
        }
    }
}
