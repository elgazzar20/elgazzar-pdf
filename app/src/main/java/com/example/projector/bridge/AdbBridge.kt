package com.example.projector.bridge

import android.content.Context
import android.os.Build
import android.util.Base64
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.io.ByteArrayInputStream

data class AdbBridgeState(
    val isConnected: Boolean = false,
    val host: String = "127.0.0.1",
    val port: Int = 5555,
    val isPairedOnce: Boolean = false,
    val statusArabic: String = "غير مقترن (فعّل تصحيح الأخطاء اللاسلكي مرة واحدة للتحكم الكامل)",
    val lastCommandOutput: String? = null
)

/**
 * Phase 2.1 - 2.3: Shizuku-Style Self/Remote ADB Shell Bridge using `libadb-android`.
 * - Pairs once via Android 11+ Wireless Debugging 6-digit pairing code (`pair(host, pairPort, code)`).
 * - Connects over TLS or TCP port 5555 to execute vendor hardware commands & auto-grant permissions.
 */
class AdbBridge(private val context: Context) {

    private val mutex = Mutex()
    private val prefs = context.getSharedPreferences("elgazzar_adb_bridge", Context.MODE_PRIVATE)
    val capabilityRegistry = CapabilityRegistry(context)

    private val _state = MutableStateFlow(
        AdbBridgeState(
            isConnected = false,
            host = prefs.getString("last_host", "127.0.0.1") ?: "127.0.0.1",
            port = prefs.getInt("last_port", 5555),
            isPairedOnce = prefs.getBoolean("paired_once", false)
        )
    )
    val state: StateFlow<AdbBridgeState> = _state.asStateFlow()

    private val manager: AbsAdbConnectionManager by lazy {
        ElgazzarAdbKeyManager(context)
    }

    /**
     * Pairs with Android 11+ Wireless Debugging using the 6-digit code & pairing port shown on screen.
     */
    suspend fun pairWirelessDebugging(
        host: String = "127.0.0.1",
        pairingPort: Int,
        sixDigitCode: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return@withContext Result.failure(UnsupportedOperationException("الاقتران بكود متاح على أندرويد 11+؛ استخدم المنفذ 5555 مباشرة"))
        }
        mutex.withLock {
            runCatching {
                val cleanHost = host.trim().ifBlank { "127.0.0.1" }
                val cleanCode = sixDigitCode.trim()
                val ok = withTimeout(15_000L) {
                    manager.pair(cleanHost, pairingPort, cleanCode)
                }
                if (ok) {
                    prefs.edit().putBoolean("paired_once", true).putString("last_host", cleanHost).apply()
                    _state.value = _state.value.copy(
                        host = cleanHost,
                        isPairedOnce = true,
                        statusArabic = "تم الاقتران بنجاح — الآن أدخل منفذ الاتصال أو اضغط اتصال تلقائي"
                    )
                }
                ok
            }
        }
    }

    /**
     * Connects to the operational Wireless Debugging TLS port (or legacy TCP port 5555),
     * auto-grants app permissions (Task 2.3), and runs the read-only HY300A hardware probe (Phase 1).
     */
    suspend fun connect(host: String = _state.value.host, port: Int = _state.value.port): Result<Boolean> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    val cleanHost = host.trim().ifBlank { "127.0.0.1" }
                    val connected = withTimeout(12_000L) {
                        runCatching { manager.connect(cleanHost, port) }.getOrDefault(false) ||
                            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && runCatching { manager.autoConnect(context, 6_000L) }.getOrDefault(false))
                    }
                    if (!connected) {
                        _state.value = _state.value.copy(
                            isConnected = false,
                            statusArabic = "تعذر الاتصال بـ ADB على $cleanHost:$port — تأكد أن Wireless Debugging مفعّل"
                        )
                        return@runCatching false
                    }
                    prefs.edit().putString("last_host", cleanHost).putInt("last_port", port).apply()
                    _state.value = _state.value.copy(
                        isConnected = true,
                        host = cleanHost,
                        port = port,
                        statusArabic = "متصل بصلاحيات البروجكتور الكاملة (ADB Shell نشط)"
                    )
                    // Task 2.3: Auto-grant all permissions silently on local projector
                    if (cleanHost == "127.0.0.1" || cleanHost == "localhost") {
                        grantAllSelfPermissionsLocked()
                    }
                    true
                }
            }
        }

    /**
     * Executes an ADB shell command with strict timeout and clean output capture (Task 2.2).
     */
    suspend fun exec(command: String, timeoutMs: Long = 8_000L): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            execLocked(command, timeoutMs)
        }
    }

    private suspend fun execLocked(command: String, timeoutMs: Long = 8_000L): Result<String> {
        if (!manager.isConnected) {
            return Result.failure(IllegalStateException("جسر ADB غير متصل حالياً"))
        }
        return runCatching {
            withTimeout(timeoutMs) {
                manager.openStream("shell:$command").use { stream ->
                    val reader = BufferedReader(InputStreamReader(stream.openInputStream(), Charsets.UTF_8))
                    val sb = StringBuilder()
                    val buf = CharArray(4096)
                    while (true) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        sb.append(buf, 0, n)
                        if (sb.length > 256 * 1024) break
                    }
                    val out = sb.toString().trim()
                    _state.value = _state.value.copy(lastCommandOutput = out.take(400))
                    out
                }
            }
        }.onFailure {
            if (!manager.isConnected) {
                _state.value = _state.value.copy(
                    isConnected = false,
                    statusArabic = "انقطع اتصال ADB (أعد التفعيل بضغطة واحدة)"
                )
            }
        }
    }

    /**
     * Task 2.3: Grants storage, system-settings, notifications, camera, and MediaProjection ops automatically.
     */
    private suspend fun grantAllSelfPermissionsLocked() {
        val pkg = context.packageName
        val cmds = listOf(
            "pm grant $pkg android.permission.READ_EXTERNAL_STORAGE 2>/dev/null",
            "pm grant $pkg android.permission.CAMERA 2>/dev/null",
            "pm grant $pkg android.permission.POST_NOTIFICATIONS 2>/dev/null",
            "appops set $pkg MANAGE_EXTERNAL_STORAGE allow 2>/dev/null",
            "appops set $pkg WRITE_SETTINGS allow 2>/dev/null",
            "appops set $pkg PROJECT_MEDIA allow 2>/dev/null"
        )
        execLocked(cmds.joinToString(" ; "), timeoutMs = 6_000L)
    }

    /**
     * Phase 1 Automated Read-Only Hardware Probe:
     * Inspects HY300A properties, vendor packages, global settings, and sysfs backlight nodes.
     */
    suspend fun runHardwareProbe(): Result<ProjectorHardwareCapabilities> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val props = execLocked("getprop", 8_000L).getOrElse { return@withLock Result.failure(it) }
            val pkgs = execLocked("pm list packages -f", 8_000L).getOrDefault("")
            val globalSettings = execLocked("settings list global ; settings list system", 8_000L).getOrDefault("")
            val sysfs = execLocked("ls /sys/class/backlight/*/brightness /sys/class/leds/*/brightness 2>/dev/null", 5_000L).getOrDefault("")
            Result.success(capabilityRegistry.parseFromProbeOutput(props, pkgs, globalSettings, sysfs))
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { manager.disconnect() }
            _state.value = _state.value.copy(isConnected = false, statusArabic = "غير متصل")
        }
    }
}

/**
 * Persistent RSA-2048 + Self-Signed X.509 ASN.1 DER Certificate Manager for `libadb-android`
 * (zero BouncyCastle / hidden-API dependency required!).
 */
private class ElgazzarAdbKeyManager(private val context: Context) : AbsAdbConnectionManager() {

    private val keyFile = File(context.filesDir, "adb_rsa_key.pk8")
    private val certFile = File(context.filesDir, "adb_rsa_cert.der")

    private var cachedPrivateKey: PrivateKey? = null
    private var cachedCert: Certificate? = null

    init {
        api = Build.VERSION.SDK_INT
        ensureKeysLoaded()
    }

    override fun getPrivateKey(): PrivateKey {
        ensureKeysLoaded()
        return cachedPrivateKey!!
    }

    override fun getCertificate(): Certificate {
        ensureKeysLoaded()
        return cachedCert!!
    }

    override fun getDeviceName(): String = "ElgazzarPDF"

    @Synchronized
    private fun ensureKeysLoaded() {
        if (cachedPrivateKey != null && cachedCert != null) return
        if (keyFile.exists() && certFile.exists()) {
            runCatching {
                val kf = KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                val cf = CertificateFactory.getInstance("X.509")
                val cert = cf.generateCertificate(ByteArrayInputStream(certFile.readBytes()))
                cachedPrivateKey = priv
                cachedCert = cert
                return
            }
        }
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val kp = kpg.generateKeyPair()
        val certDer = SelfSignedX509Builder.buildRsaSha256Cert(kp.private, kp.public.encoded)
        keyFile.writeBytes(kp.private.encoded)
        certFile.writeBytes(certDer)
        cachedPrivateKey = kp.private
        cachedCert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certDer))
    }
}

/**
 * Minimal pure-Kotlin DER X.509v3 self-signed certificate encoder for ADB TLS handshake.
 */
private object SelfSignedX509Builder {
    fun buildRsaSha256Cert(privateKey: PrivateKey, subjectPublicKeyInfoDer: ByteArray): ByteArray {
        // SHA256withRSA OID: 1.2.840.113549.1.1.11
        val sha256RsaAlgId = seq(
            oid(byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)),
            derNull()
        )
        // CN=ElgazzarPDF (OID 2.5.4.3)
        val cnAttr = seq(oid(byteArrayOf(0x55, 0x04, 0x03)), utf8String("ElgazzarPDF"))
        val name = seq(set(cnAttr))
        val validity = seq(utcTime("250101000000Z"), utcTime("491231235959Z"))
        val serial = integer(BigInteger.valueOf(System.currentTimeMillis() and 0x7FFFFFFFL))
        val version = explicit0(integer(BigInteger.valueOf(2)))

        val tbsCert = seq(
            version,
            serial,
            sha256RsaAlgId,
            name,
            validity,
            name,
            subjectPublicKeyInfoDer
        )
        val sig = java.security.Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(tbsCert)
        }.sign()

        return seq(tbsCert, sha256RsaAlgId, bitString(sig))
    }

    private fun tag(t: Int, body: ByteArray): ByteArray {
        val lenBytes = encodeLength(body.size)
        return ByteArray(1 + lenBytes.size + body.size).also { out ->
            out[0] = t.toByte()
            System.arraycopy(lenBytes, 0, out, 1, lenBytes.size)
            System.arraycopy(body, 0, out, 1 + lenBytes.size, body.size)
        }
    }

    private fun encodeLength(len: Int): ByteArray = when {
        len < 128 -> byteArrayOf(len.toByte())
        len < 256 -> byteArrayOf(0x81.toByte(), len.toByte())
        else -> byteArrayOf(0x82.toByte(), ((len shr 8) and 0xFF).toByte(), (len and 0xFF).toByte())
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val total = parts.sumOf { it.size }
        val out = ByteArray(total)
        var pos = 0
        for (p in parts) {
            System.arraycopy(p, 0, out, pos, p.size)
            pos += p.size
        }
        return out
    }

    private fun seq(vararg items: ByteArray) = tag(0x30, concat(*items))
    private fun set(vararg items: ByteArray) = tag(0x31, concat(*items))
    private fun explicit0(inner: ByteArray) = tag(0xA0, inner)
    private fun oid(rawOid: ByteArray) = tag(0x06, rawOid)
    private fun derNull() = byteArrayOf(0x05, 0x00)
    private fun utf8String(s: String) = tag(0x0C, s.toByteArray(Charsets.UTF_8))
    private fun utcTime(s: String) = tag(0x17, s.toByteArray(Charsets.US_ASCII))
    private fun integer(bi: BigInteger) = tag(0x02, bi.toByteArray())
    private fun bitString(bytes: ByteArray) = tag(0x03, concat(byteArrayOf(0x00), bytes))
}
