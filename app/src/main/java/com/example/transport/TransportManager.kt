package com.example.transport

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.example.data.DiscoveredPeer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

enum class TransportChannelKind(val priority: Int, val arabicBadge: String) {
    USB_CABLE(1, "كابل USB مباشر"),
    PHONE_HOTSPOT(2, "هوتسبوت الهاتف"),
    PROJECTOR_HOTSPOT_QR(3, "شبكة البروجكتور + QR"),
    WIFI_DIRECT(4, "Wi-Fi Direct"),
    SAME_WIFI_LAN(5, "نفس شبكة الواي فاي"),
    BLUETOOTH_BACKUP(6, "بلوتوث احتياطي"),
    INTERNET_RELAY_CODE(7, "كود ربط سحابي")
}

/**
 * Phase 5: Unified `TransportManager` ranking and selecting the best available channel automatically,
 * running the resumable 256 KB TCP chunked receiver on port 8081, and supporting `.apk` 1-tap install!
 */
class TransportManager(private val context: Context) {

    val usbCable = UsbCableChannel(context)
    val wirelessDirect = WirelessDirectChannels(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverJob: Job? = null
    private var serverSocket: ServerSocket? = null

    private val _activeProgress = MutableStateFlow<TransferProgress?>(null)
    val activeProgress: StateFlow<TransferProgress?> = _activeProgress.asStateFlow()

    private val _lastReceivedApk = MutableStateFlow<File?>(null)
    val lastReceivedApk: StateFlow<File?> = _lastReceivedApk.asStateFlow()

    /**
     * Ranks all 7 channels by real live availability and returns the single best active channel.
     */
    fun selectBestChannel(
        isHotspotLikely: Boolean,
        discoveredPeers: List<DiscoveredPeer>,
        localIp: String?
    ): TransportChannelKind {
        val hasUsbPhone = usbCable.findConnectedPhones().isNotEmpty()
        val p2p = wirelessDirect.wifiDirect.value
        val localAp = wirelessDirect.localHotspot.value
        return when {
            hasUsbPhone -> TransportChannelKind.USB_CABLE
            isHotspotLikely && (discoveredPeers.isNotEmpty() || !localIp.isNullOrBlank()) -> TransportChannelKind.PHONE_HOTSPOT
            localAp != null -> TransportChannelKind.PROJECTOR_HOTSPOT_QR
            p2p.isGroupFormed -> TransportChannelKind.WIFI_DIRECT
            discoveredPeers.isNotEmpty() || !localIp.isNullOrBlank() -> TransportChannelKind.SAME_WIFI_LAN
            wirelessDirect.isBluetoothUsable() -> TransportChannelKind.BLUETOOTH_BACKUP
            else -> TransportChannelKind.PROJECTOR_HOTSPOT_QR
        }
    }

    fun startResumableReceiver(
        pinProvider: () -> String,
        destDir: File = File(context.filesDir, "received"),
        onFileReceived: (File) -> Unit
    ) {
        if (serverJob?.isActive == true) return
        serverJob = scope.launch {
            runCatching {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(FileTransferProtocol.DEFAULT_TRANSFER_PORT))
                }
                serverSocket = ss
                while (isActive) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: continue
                    launch {
                        client.use { sock ->
                            sock.soTimeout = 20_000
                            sock.receiveBufferSize = 256 * 1024
                            val res = FileTransferProtocol.receiveFileFromStream(
                                destDir = destDir,
                                expectedPin = pinProvider(),
                                ins = sock.getInputStream(),
                                out = sock.getOutputStream(),
                                onProgress = { _activeProgress.value = it }
                            )
                            _activeProgress.value = null
                            res.onSuccess { savedFile ->
                                if (savedFile.name.endsWith(".apk", ignoreCase = true)) {
                                    _lastReceivedApk.value = savedFile
                                }
                                onFileReceived(savedFile)
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun sendFileResumable(
        file: File,
        displayName: String = file.name,
        targetIp: String,
        pin: String,
        port: Int = FileTransferProtocol.DEFAULT_TRANSFER_PORT
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            Socket().use { sock ->
                sock.sendBufferSize = 256 * 1024
                sock.soTimeout = 20_000
                sock.connect(InetSocketAddress(targetIp, port), 6_000)
                FileTransferProtocol.sendFileOverStream(
                    file = file,
                    displayName = displayName,
                    pin = pin,
                    out = sock.getOutputStream(),
                    ins = sock.getInputStream(),
                    onProgress = { _activeProgress.value = it }
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            _activeProgress.value = null
        }
    }

    /**
     * Launches Android's package installer for a received `.apk` file (Phase 5 rule: APKs show "تثبيت").
     */
    fun buildInstallApkIntent(apkFile: File): Intent {
        val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        } else {
            Uri.fromFile(apkFile)
        }
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun dismissReceivedApkPrompt() {
        _lastReceivedApk.value = null
    }

    fun stop() {
        serverJob?.cancel()
        runCatching { serverSocket?.close() }
        wirelessDirect.stopProjectorLocalHotspot()
        serverSocket = null
    }
}
