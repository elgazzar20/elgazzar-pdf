package com.example.transport

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.mtp.MtpConstants
import android.mtp.MtpDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class MtpPhoneFileItem(
    val deviceName: String,
    val storageId: Int,
    val objectHandle: Int,
    val name: String,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val formatCode: Int
)

/**
 * Phase 5 (Priority 1 — Direct USB Cable without Wi-Fi or Bluetooth!):
 * 1) **MTP Host Reader (`android.mtp.MtpDevice`)**: When an Android phone is plugged into HY300A's
 *    USB port in "File Transfer / نقل الملفات" mode, HY300A reads PDFs, images, videos, and APKs directly!
 * 2) **AOA Host Handshake (`0x18D1` / `0x2D00..0x2D01`)**: Switches a connected Android phone into
 *    Android Open Accessory bulk mode when both devices run Elgazzar PDF!
 */
class UsbCableChannel(private val context: Context) {

    private val usbManager: UsbManager?
        get() = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    /**
     * Detects connected Android phones (non-mass-storage MTP/PTP/AOA USB devices).
     */
    fun findConnectedPhones(): List<UsbDevice> {
        val um = usbManager ?: return emptyList()
        return um.deviceList.values.filter { dev ->
            val isFlashDrive = dev.deviceClass == UsbConstants.USB_CLASS_MASS_STORAGE ||
                (0 until dev.interfaceCount).any { dev.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE }
            val isHubOrHid = dev.deviceClass == UsbConstants.USB_CLASS_HUB ||
                (0 until dev.interfaceCount).all { dev.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_HID }
            !isFlashDrive && !isHubOrHid
        }
    }

    fun isAoaAccessoryMode(device: UsbDevice): Boolean =
        device.vendorId == 0x18D1 && (device.productId in 0x2D00..0x2D05)

    /**
     * Lists files from a USB-connected Android phone via MTP (`MtpDevice`).
     */
    suspend fun listPhoneMtpFiles(
        device: UsbDevice,
        parentHandle: Int = -1 // -1 = root of storage
    ): Result<List<MtpPhoneFileItem>> = withContext(Dispatchers.IO) {
        val um = usbManager ?: return@withContext Result.failure(IllegalStateException("خدمة USB غير متاحة"))
        if (!um.hasPermission(device)) {
            return@withContext Result.failure(SecurityException("امنح إذن USB لقراءة ملفات الهاتف المتصل بالكابل"))
        }
        val conn = um.openDevice(device)
            ?: return@withContext Result.failure(IllegalStateException("تعذر فتح اتصال USB مع الهاتف"))
        val mtp = MtpDevice(device)
        try {
            if (!mtp.open(conn)) {
                conn.close()
                return@withContext Result.failure(IllegalStateException("اختر وضع (نقل الملفات / File Transfer) من إشعار USB على هاتفك"))
            }
            val storageIds = mtp.storageIds
                ?: return@withContext Result.failure(IllegalStateException("الذاكرة مقفلة — افتح قفل شاشة الهاتف واختر نقل الملفات"))

            val items = mutableListOf<MtpPhoneFileItem>()
            for (sid in storageIds) {
                val handles = mtp.getObjectHandles(sid, 0, parentHandle) ?: continue
                for (h in handles) {
                    val info = mtp.getObjectInfo(h) ?: continue
                    val name = info.name?.trim().orEmpty()
                    if (name.isEmpty() || name.startsWith(".")) continue
                    val isDir = info.format == MtpConstants.FORMAT_ASSOCIATION
                    items.add(
                        MtpPhoneFileItem(
                            deviceName = device.deviceName,
                            storageId = sid,
                            objectHandle = h,
                            name = name,
                            sizeBytes = info.compressedSizeLong,
                            isDirectory = isDir,
                            formatCode = info.format
                        )
                    )
                }
            }
            val sorted = items.sortedWith(compareByDescending<MtpPhoneFileItem> { it.isDirectory }.thenBy { it.name.lowercase() })
            Result.success(sorted)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { mtp.close() }
        }
    }

    /**
     * Imports a file directly from the USB-connected phone onto the projector via `MtpDevice.importFile`.
     */
    suspend fun importMtpFileToLocal(
        device: UsbDevice,
        objectHandle: Int,
        fileName: String,
        destDir: File = File(context.filesDir, "usb_cable_imports")
    ): Result<File> = withContext(Dispatchers.IO) {
        val um = usbManager ?: return@withContext Result.failure(IllegalStateException("USB غير متاح"))
        if (!um.hasPermission(device)) return@withContext Result.failure(SecurityException("لا يوجد إذن USB"))
        val conn = um.openDevice(device) ?: return@withContext Result.failure(IllegalStateException("فشل اتصال الكابل"))
        val mtp = MtpDevice(device)
        try {
            if (!mtp.open(conn)) {
                conn.close()
                return@withContext Result.failure(IllegalStateException("تعذر فتح جلسة MTP مع الهاتف"))
            }
            destDir.mkdirs()
            val safeName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val destFile = File(destDir, safeName)
            val ok = mtp.importFile(objectHandle, destFile.absolutePath)
            if (!ok || !destFile.exists()) {
                return@withContext Result.failure(IllegalStateException("فشل استيراد الملف عبر الكابل"))
            }
            Result.success(destFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { mtp.close() }
        }
    }

    /**
     * Sends AOAv1 control requests (51, 52, 53) to negotiate direct USB Accessory bulk mode with an Android phone.
     */
    suspend fun initiateAoaHandshake(device: UsbDevice): Result<Boolean> = withContext(Dispatchers.IO) {
        if (isAoaAccessoryMode(device)) return@withContext Result.success(true)
        val um = usbManager ?: return@withContext Result.failure(IllegalStateException("USB غير متاح"))
        if (!um.hasPermission(device)) return@withContext Result.failure(SecurityException("بحاجة لإذن USB"))
        val conn = um.openDevice(device) ?: return@withContext Result.failure(IllegalStateException("فشل فتح جهاز USB"))
        try {
            val protoBuf = ByteArray(2)
            val len = conn.controlTransfer(UsbConstants.USB_DIR_IN or UsbConstants.USB_TYPE_VENDOR, 51, 0, 0, protoBuf, 2, 2000)
            val version = if (len == 2) ((protoBuf[1].toInt() and 0xFF) shl 8) or (protoBuf[0].toInt() and 0xFF) else 0
            if (version < 1) {
                return@withContext Result.failure(UnsupportedOperationException("الهاتف لا يدعم بروتوكول AOA؛ سيتم استخدام وضع MTP لقراءة الملفات"))
            }
            sendAoaString(conn, 0, "Elgazzar")
            sendAoaString(conn, 1, "ElgazzarPDFProjector")
            sendAoaString(conn, 2, "Elgazzar PDF Direct USB Link")
            sendAoaString(conn, 3, "5.0")
            sendAoaString(conn, 4, "https://github.com/elgazzar20/elgazzar-pdf")
            sendAoaString(conn, 5, "ELGAZZAR-HY300A")
            conn.controlTransfer(UsbConstants.USB_DIR_OUT or UsbConstants.USB_TYPE_VENDOR, 53, 0, 0, null, 0, 2000)
            Result.success(true)
        } finally {
            runCatching { conn.close() }
        }
    }

    private fun sendAoaString(conn: android.hardware.usb.UsbDeviceConnection, index: Int, value: String) {
        val bytes = (value + "\u0000").toByteArray(Charsets.UTF_8)
        conn.controlTransfer(UsbConstants.USB_DIR_OUT or UsbConstants.USB_TYPE_VENDOR, 52, 0, index, bytes, bytes.size, 2000)
    }
}
