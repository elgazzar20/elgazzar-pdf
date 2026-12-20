package com.example.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class LocalHotspotInfo(
    val ssid: String,
    val passphrase: String,
    val wifiQrPayload: String
)

data class WifiDirectState(
    val isSupported: Boolean = true,
    val isGroupFormed: Boolean = false,
    val isGroupOwner: Boolean = false,
    val groupOwnerIp: String? = null,
    val peers: List<String> = emptyList(),
    val statusArabic: String = "جاهز للربط المباشر Wi-Fi Direct"
)

/**
 * Phase 5 Channels 3, 4 & 6:
 * - Channel 3: Projector `LocalOnlyHotspot` + Dynamic Wi-Fi QR + Phone `WifiNetworkSpecifier` auto-join (Android 10-15).
 * - Channel 4: Real programmatic `WifiP2pManager` (Wi-Fi Direct) peer discovery & group connection.
 * - Channel 6: Optional Bluetooth RFCOMM backup channel (automatically hidden if Bluetooth adapter is broken/off).
 */
class WirelessDirectChannels(private val context: Context) {

    private var hotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null

    private val _localHotspot = MutableStateFlow<LocalHotspotInfo?>(null)
    val localHotspot: StateFlow<LocalHotspotInfo?> = _localHotspot.asStateFlow()

    private val _wifiDirect = MutableStateFlow(WifiDirectState())
    val wifiDirect: StateFlow<WifiDirectState> = _wifiDirect.asStateFlow()

    private val p2pManager: WifiP2pManager? by lazy {
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    }
    private var p2pChannel: WifiP2pManager.Channel? = null

    // ---------------- CHANNEL 3: LOCAL-ONLY HOTSPOT + QR ----------------

    @SuppressLint("MissingPermission")
    fun startProjectorLocalHotspot(onError: (String) -> Unit = {}) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            onError("نقطة الاتصال المحلية تتطلب أندرويد 8+")
            return
        }
        if (hotspotReservation != null) return
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        try {
            wm.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                    hotspotReservation = reservation
                    val (ssid, pass) = extractHotspotCredentials(reservation)
                    if (ssid.isNotBlank()) {
                        _localHotspot.value = LocalHotspotInfo(
                            ssid = ssid,
                            passphrase = pass,
                            wifiQrPayload = "WIFI:S:$ssid;T:WPA;P:$pass;;"
                        )
                    }
                }

                override fun onStopped() {
                    hotspotReservation = null
                    _localHotspot.value = null
                }

                override fun onFailed(reason: Int) {
                    hotspotReservation = null
                    _localHotspot.value = null
                    onError("تعذر إنشاء شبكة البروجكتور المباشرة (كود $reason) — استخدم هوتسبوت الهاتف بدلاً منها")
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            onError(e.message ?: "امنح صلاحية الموقع/الأجهزة القريبة لإنشاء شبكة البروجكتور")
        }
    }

    fun stopProjectorLocalHotspot() {
        runCatching { hotspotReservation?.close() }
        hotspotReservation = null
        _localHotspot.value = null
    }

    @Suppress("DEPRECATION")
    private fun extractHotspotCredentials(res: WifiManager.LocalOnlyHotspotReservation): Pair<String, String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val softAp = res.softApConfiguration
            val s = softAp.ssid?.removeSurrounding("\"").orEmpty()
            val p = softAp.passphrase.orEmpty()
            s to p
        } else {
            val cfg = res.wifiConfiguration
            val s = cfg?.SSID?.removeSurrounding("\"").orEmpty()
            val p = cfg?.preSharedKey?.removeSurrounding("\"").orEmpty()
            s to p
        }
    }

    /**
     * Connects Android 10-15 phone directly to the Projector's LocalOnlyHotspot SSID/Password via `WifiNetworkSpecifier`.
     */
    fun connectPhoneToProjectorHotspot(ssid: String, passphrase: String, onConnected: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            onConnected(false)
            return
        }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: run {
            onConnected(false)
            return
        }
        val specifier = WifiNetworkSpecifier.Builder()
            .setSsid(ssid)
            .setWpa2Passphrase(passphrase)
            .build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()
        cm.requestNetwork(request, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cm.bindProcessToNetwork(network)
                onConnected(true)
            }

            override fun onUnavailable() {
                onConnected(false)
            }
        })
    }

    // ---------------- CHANNEL 4: REAL WI-FI DIRECT (WifiP2pManager) ----------------

    @SuppressLint("MissingPermission")
    fun startWifiDirectGroupOrDiscover() {
        val mgr = p2pManager ?: run {
            _wifiDirect.value = WifiDirectState(isSupported = false, statusArabic = "Wi-Fi Direct غير مدعوم على هذا الجهاز")
            return
        }
        runCatching {
            val ch = p2pChannel ?: mgr.initialize(context, Looper.getMainLooper(), null).also { p2pChannel = it }
            mgr.createGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    runCatching {
                        mgr.requestConnectionInfo(ch) { info: WifiP2pInfo? ->
                            if (info != null && info.groupFormed) {
                                _wifiDirect.value = _wifiDirect.value.copy(
                                    isGroupFormed = true,
                                    isGroupOwner = info.isGroupOwner,
                                    groupOwnerIp = info.groupOwnerAddress?.hostAddress,
                                    statusArabic = "تم إنشاء مجموعة Wi-Fi Direct (${info.groupOwnerAddress?.hostAddress ?: "192.168.49.1"})"
                                )
                            }
                        }
                    }
                }

                override fun onFailure(reason: Int) {
                    runCatching {
                        mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
                            override fun onSuccess() {
                                runCatching {
                                    mgr.requestPeers(ch) { list ->
                                        val names = list?.deviceList?.map { "${it.deviceName} (${it.deviceAddress})" }.orEmpty()
                                        _wifiDirect.value = _wifiDirect.value.copy(
                                            peers = names,
                                            statusArabic = "جاري البحث عبر Wi-Fi Direct (${names.size} جهاز)"
                                        )
                                    }
                                }
                            }

                            override fun onFailure(r: Int) {
                                _wifiDirect.value = _wifiDirect.value.copy(
                                    statusArabic = "تعذر تشغيل Wi-Fi Direct (تأكد من تفعيل الواي فاي وصلاحية الأجهزة القريبة)"
                                )
                            }
                        })
                    }
                }
            })
        }.onFailure {
            _wifiDirect.value = _wifiDirect.value.copy(
                statusArabic = "تعذر تشغيل Wi-Fi Direct — استخدم هوتسبوت الهاتف أو QR"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun connectWifiDirectPeer(deviceAddress: String) {
        val mgr = p2pManager ?: return
        val ch = p2pChannel ?: mgr.initialize(context, Looper.getMainLooper(), null).also { p2pChannel = it }
        val cfg = WifiP2pConfig().apply { this.deviceAddress = deviceAddress }
        mgr.connect(ch, cfg, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                mgr.requestConnectionInfo(ch) { info ->
                    _wifiDirect.value = _wifiDirect.value.copy(
                        isGroupFormed = info?.groupFormed == true,
                        isGroupOwner = info?.isGroupOwner == true,
                        groupOwnerIp = info?.groupOwnerAddress?.hostAddress,
                        statusArabic = "متصل عبر Wi-Fi Direct"
                    )
                }
            }

            override fun onFailure(reason: Int) {}
        })
    }

    // ---------------- CHANNEL 6: BLUETOOTH RFCOMM FALLBACK ----------------

    @SuppressLint("MissingPermission")
    fun isBluetoothUsable(): Boolean {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = bm?.adapter
        return adapter != null && runCatching { adapter.isEnabled }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun listPairedBluetoothDevices(): List<BluetoothDevice> {
        if (!isBluetoothUsable()) return emptyList()
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return runCatching { bm?.adapter?.bondedDevices?.toList().orEmpty() }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    suspend fun sendSmallFileOverBluetooth(
        target: BluetoothDevice,
        file: File,
        pin: String,
        onProgress: (TransferProgress) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val sock = target.createRfcommSocketToServiceRecord(ELGAZZAR_BT_UUID)
            sock.use { s ->
                s.connect()
                FileTransferProtocol.sendFileOverStream(
                    file = file,
                    pin = pin,
                    out = s.outputStream,
                    ins = s.inputStream,
                    onProgress = onProgress
                ).getOrThrow()
            }
        }
    }

    companion object {
        val ELGAZZAR_BT_UUID: UUID = UUID.fromString("8a90e2c0-74c2-49b1-99e0-e16a22a70500")
    }
}
