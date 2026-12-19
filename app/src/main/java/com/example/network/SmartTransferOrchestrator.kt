package com.example.network

import android.util.Log
import com.example.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.UUID

/**
 * Smart Multi-Mode Transfer Orchestrator:
 * - Broadcasts & listens on UDP port 45454 every 2s so Elgazzar PDF devices on the same
 *   Wi-Fi / Hotspot LAN discover each other automatically by name (zero IP typing!).
 * - Automatically ranks the fastest available transfer mode.
 */
class SmartTransferOrchestrator(
    private val deviceNameProvider: () -> String,
    private val isProjectorProvider: () -> Boolean,
    private val localIpProvider: () -> String?,
    private val pinProvider: () -> String,
    private val serverPort: Int = 8080
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var beaconJob: Job? = null
    private var listenJob: Job? = null
    private var listenSocket: DatagramSocket? = null

    private val peerMap = LinkedHashMap<String, DiscoveredPeer>()
    private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

    fun start() {
        if (beaconJob?.isActive == true) return

        // 1. UDP Listener on port 45454
        listenJob = scope.launch {
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(UDP_DISCOVERY_PORT))
                    soTimeout = 3000
                }
                listenSocket = sock
                val buf = ByteArray(1024)
                while (isActive) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        sock.receive(packet)
                        val senderIp = packet.address?.hostAddress ?: continue
                        val myIp = localIpProvider()
                        if (senderIp == myIp) continue

                        val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val obj = JSONObject(msg)
                        val appId = obj.optString("app")
                        if (appId != "elgazzar_pdf" && appId != "pdf_pro_cast") continue

                        val peer = DiscoveredPeer(
                            deviceName = obj.optString("name", senderIp),
                            ip = obj.optString("ip", senderIp).ifBlank { senderIp },
                            port = obj.optInt("port", 8080),
                            isProjector = obj.optBoolean("projector", false),
                            pinHint = obj.optString("pin", ""),
                            lastSeenMillis = System.currentTimeMillis()
                        )
                        synchronized(peerMap) {
                            peerMap[peer.ip] = peer
                            pruneStaleLocked()
                            _peers.value = peerMap.values.sortedByDescending { it.isProjector }
                        }
                    } catch (_: Exception) {
                        synchronized(peerMap) {
                            if (pruneStaleLocked()) {
                                _peers.value = peerMap.values.sortedByDescending { it.isProjector }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("SmartTransfer", "UDP listener unavailable: ${e.message}")
            }
        }

        // 2. UDP Beacon Broadcaster every 2.2 seconds
        beaconJob = scope.launch {
            while (isActive) {
                try {
                    val myIp = localIpProvider()
                    if (!myIp.isNullOrBlank()) {
                        val payload = JSONObject().apply {
                            put("app", "elgazzar_pdf")
                            put("name", deviceNameProvider())
                            put("ip", myIp)
                            put("port", serverPort)
                            put("projector", isProjectorProvider())
                            put("pin", pinProvider())
                        }.toString().toByteArray(Charsets.UTF_8)

                        DatagramSocket().use { sock ->
                            sock.broadcast = true
                            val targets = resolveBroadcastAddresses()
                            targets.forEach { addr ->
                                try {
                                    sock.send(DatagramPacket(payload, payload.size, addr, UDP_DISCOVERY_PORT))
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                delay(2200L)
            }
        }
    }

    fun stop() {
        beaconJob?.cancel()
        listenJob?.cancel()
        try {
            listenSocket?.close()
        } catch (_: Exception) {
        }
        listenSocket = null
    }

    private fun pruneStaleLocked(): Boolean {
        val cutoff = System.currentTimeMillis() - 9500L
        val before = peerMap.size
        val it = peerMap.entries.iterator()
        while (it.hasNext()) {
            if (it.next().value.lastSeenMillis < cutoff) it.remove()
        }
        return peerMap.size != before
    }

    private fun resolveBroadcastAddresses(): List<InetAddress> {
        val addrs = LinkedHashSet<InetAddress>()
        try {
            addrs.add(InetAddress.getByName("255.255.255.255"))
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                try {
                    val nif = ifaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    nif.interfaceAddresses?.forEach { ia ->
                        ia.broadcast?.let { addrs.add(it) }
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        return addrs.toList()
    }

    companion object {
        const val UDP_DISCOVERY_PORT = 45454

        fun recommendBestMode(
            discoveredPeers: List<DiscoveredPeer>,
            isHotspotLikely: Boolean,
            localIp: String?
        ): TransferMode = when {
            discoveredPeers.isNotEmpty() -> TransferMode.AUTO_LAN_UDP
            isHotspotLikely -> TransferMode.HOTSPOT_DIRECT
            !localIp.isNullOrBlank() -> TransferMode.WEB_PORTAL_QR
            else -> TransferMode.SYSTEM_SHARE
        }
    }
}

/**
 * Compact JSON codec for real-time Teacher-to-Projector Live PDF Sync annotations.
 */
object LiveSyncCodec {

    fun encodeAnnotation(item: PageAnnotationItem): String {
        val obj = JSONObject()
        obj.put("id", item.id)
        when (item) {
            is StrokeAnnotation -> {
                obj.put("kind", "stroke")
                obj.put("color", item.colorArgb)
                obj.put("width", item.widthNorm.toDouble())
                obj.put("hl", item.isHighlighter)
                val pts = JSONArray()
                // Compact flat [x0, y0, x1, y1, ...] rounded to 4 decimals to keep packets tiny
                item.points.forEach { p ->
                    pts.put(Math.round(p.x * 10000f) / 10000.0)
                    pts.put(Math.round(p.y * 10000f) / 10000.0)
                }
                obj.put("pts", pts)
            }
            is ShapeAnnotation -> {
                obj.put("kind", "shape")
                obj.put("shape", item.shapeType.name)
                obj.put("sx", item.start.x.toDouble())
                obj.put("sy", item.start.y.toDouble())
                obj.put("ex", item.end.x.toDouble())
                obj.put("ey", item.end.y.toDouble())
                obj.put("color", item.colorArgb)
                obj.put("width", item.widthNorm.toDouble())
            }
            is TextStampAnnotation -> {
                obj.put("kind", "text")
                obj.put("text", item.text)
                obj.put("x", item.position.x.toDouble())
                obj.put("y", item.position.y.toDouble())
                obj.put("color", item.colorArgb)
                obj.put("sp", item.fontSizeSp.toDouble())
            }
            is GraphStampAnnotation -> {
                obj.put("kind", "graph")
                obj.put("expr", item.expression)
                obj.put("cx", item.center.x.toDouble())
                obj.put("cy", item.center.y.toDouble())
                obj.put("w", item.widthNorm.toDouble())
                obj.put("h", item.heightNorm.toDouble())
                obj.put("xMin", item.xMin)
                obj.put("xMax", item.xMax)
                obj.put("yMin", item.yMin)
                obj.put("yMax", item.yMax)
                obj.put("color", item.colorArgb)
            }
        }
        return obj.toString()
    }

    fun decodeAnnotation(json: String?): PageAnnotationItem? {
        if (json.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(json)
            val id = obj.optString("id", UUID.randomUUID().toString())
            when (obj.optString("kind")) {
                "stroke" -> {
                    val arr = obj.optJSONArray("pts") ?: return null
                    val pts = ArrayList<NormPoint>(arr.length() / 2)
                    var i = 0
                    while (i + 1 < arr.length()) {
                        pts.add(NormPoint(arr.getDouble(i).toFloat(), arr.getDouble(i + 1).toFloat()))
                        i += 2
                    }
                    StrokeAnnotation(
                        id = id,
                        points = pts,
                        colorArgb = obj.optLong("color", 0xFFEF4444),
                        widthNorm = obj.optDouble("width", 0.004).toFloat(),
                        isHighlighter = obj.optBoolean("hl", false)
                    )
                }
                "shape" -> {
                    val shapeName = obj.optString("shape", GeometryShapeType.LINE.name)
                    val shape = GeometryShapeType.entries.firstOrNull { it.name == shapeName } ?: GeometryShapeType.LINE
                    ShapeAnnotation(
                        id = id,
                        shapeType = shape,
                        start = NormPoint(obj.optDouble("sx").toFloat(), obj.optDouble("sy").toFloat()),
                        end = NormPoint(obj.optDouble("ex").toFloat(), obj.optDouble("ey").toFloat()),
                        colorArgb = obj.optLong("color", 0xFF2563EB),
                        widthNorm = obj.optDouble("width", 0.004).toFloat()
                    )
                }
                "text" -> TextStampAnnotation(
                    id = id,
                    text = obj.optString("text", ""),
                    position = NormPoint(obj.optDouble("x", 0.5).toFloat(), obj.optDouble("y", 0.5).toFloat()),
                    colorArgb = obj.optLong("color", 0xFFEF4444),
                    fontSizeSp = obj.optDouble("sp", 22.0).toFloat()
                )
                "graph" -> GraphStampAnnotation(
                    id = id,
                    expression = obj.optString("expr", "sin(x)"),
                    center = NormPoint(obj.optDouble("cx", 0.5).toFloat(), obj.optDouble("cy", 0.5).toFloat()),
                    widthNorm = obj.optDouble("w", 0.48).toFloat(),
                    heightNorm = obj.optDouble("h", 0.34).toFloat(),
                    xMin = obj.optDouble("xMin", -6.0),
                    xMax = obj.optDouble("xMax", 6.0),
                    yMin = obj.optDouble("yMin", -4.0),
                    yMax = obj.optDouble("yMax", 4.0),
                    colorArgb = obj.optLong("color", 0xFF38BDF8)
                )
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }
}
