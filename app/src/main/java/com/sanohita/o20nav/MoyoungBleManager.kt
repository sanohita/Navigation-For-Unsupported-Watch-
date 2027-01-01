package com.sanohita.o20nav

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.UUID

@SuppressLint("MissingPermission")
class MoyoungBleManager(
    private val context: Context,
    private val onStatusChange: ((String) -> Unit)? = null
) {

    companion object {
        val SERVICE_FEEA: UUID = UUID.fromString("0000feea-0000-1000-8000-00805f9b34fb")
        val CHAR_TX_FEE2: UUID = UUID.fromString("0000fee2-0000-1000-8000-00805f9b34fb")
        val CHAR_RX_FEE3: UUID = UUID.fromString("0000fee3-0000-1000-8000-00805f9b34fb")
    }

    private var bluetoothGatt: BluetoothGatt? = null
    private var txChar: BluetoothGattCharacteristic? = null
    private var lastMac: String? = null
    private var pendingAlert: Triple<Byte, String, Long>? = null
    private var autoDisconnect = false
    private var isCallAlertActive = false
    private val handler = Handler(Looper.getMainLooper())

    var isConnected: Boolean = false
        private set

    fun connect(macAddress: String) {
        lastMac = macAddress.uppercase()
        autoDisconnect = false
        doConnect()
    }

    /**
     * Mode hemat daya + Auto-Dismiss dinamis:
     * - autoDismissMs > 0 : kirim 41 FF otomatis setelah durasi tersebut (misal 5000ms untuk lurus)
     * - autoDismissMs == 0L : tahan layar tetap nyala sampai diganti belokan baru / dismiss manual
     */
    fun sendAlertOnDemand(
        macAddress: String,
        appId: Byte,
        text: String,
        autoDismissMs: Long = 5000L
    ) {
        lastMac = macAddress.uppercase()
        autoDisconnect = true
        handler.removeCallbacksAndMessages(null)

        val char = txChar
        val gatt = bluetoothGatt

        if (gatt != null && char != null && isConnected) {
            dispatchWithDismissIfNeeded(appId, text, autoDismissMs)
        } else {
            pendingAlert = Triple(appId, text, autoDismissMs)
            doConnect()
        }
    }

    fun dismissAndDisconnect() {
        handler.removeCallbacksAndMessages(null)
        if (isConnected && txChar != null && isCallAlertActive) {
            dismissCallAlert()
            handler.postDelayed({ disconnect() }, 600)
        } else {
            disconnect()
        }
    }

    private fun dispatchWithDismissIfNeeded(appId: Byte, text: String, autoDismissMs: Long) {
        if (isCallAlertActive && appId == 0x00.toByte()) {
            dismissCallAlert()
            handler.postDelayed({
                sendTextAlert(appId, text)
                isCallAlertActive = true
                schedulePostSend(isCallAlert = true, autoDismissMs = autoDismissMs)
            }, 300)
        } else {
            sendTextAlert(appId, text)
            isCallAlertActive = (appId == 0x00.toByte())
            schedulePostSend(isCallAlert = isCallAlertActive, autoDismissMs = autoDismissMs)
        }
    }

    private fun doConnect() {
        val mac = lastMac ?: return
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val device = adapter.getRemoteDevice(mac)
        onStatusChange?.invoke("Menghubungkan ke $mac...")

        bluetoothGatt?.close()
        bluetoothGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } else {
            device.connectGatt(context, false, gattCallback)
        }
    }

    private fun schedulePostSend(isCallAlert: Boolean, autoDismissMs: Long) {
        handler.removeCallbacksAndMessages(null)
        if (isCallAlert) {
            if (autoDismissMs > 0L) {
                handler.postDelayed({
                    dismissCallAlert()
                    isCallAlertActive = false
                    if (autoDisconnect) {
                        handler.postDelayed({ disconnect() }, 800)
                    }
                }, autoDismissMs)
            }
            // Jika autoDismissMs == 0L, biarkan layar tetap nyala sampai belokan selesai
        } else if (autoDisconnect) {
            handler.postDelayed({ disconnect() }, 1500)
        }
    }

    fun dismissCallAlert(): Boolean {
        val gatt = bluetoothGatt ?: return false
        val char = txChar ?: return false

        val packet = byteArrayOf(
            0xFE.toByte(),
            0xEA.toByte(),
            0x20.toByte(),
            0x06.toByte(),
            0x41.toByte(),
            0xFF.toByte()
        )
        isCallAlertActive = false
        return writePacket(gatt, char, packet, "DISMISS")
    }

    fun disconnect() {
        handler.removeCallbacksAndMessages(null)
        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        txChar = null
        isConnected = false
        isCallAlertActive = false
        onStatusChange?.invoke("Standby (Hemat Daya)")
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                isConnected = true
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                isConnected = false
                txChar = null
                isCallAlertActive = false
                onStatusChange?.invoke("Standby (status=$status)")
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val service = gatt.getService(SERVICE_FEEA) ?: return
            txChar = service.getCharacteristic(CHAR_TX_FEE2)
            val rxChar = service.getCharacteristic(CHAR_RX_FEE3)
            if (rxChar != null) {
                gatt.setCharacteristicNotification(rxChar, true)
            }

            if (txChar != null) {
                onStatusChange?.invoke("SIAP! 0xFEE2 ditemukan.")
                pendingAlert?.let { (appId, text, dismissMs) ->
                    pendingAlert = null
                    dispatchWithDismissIfNeeded(appId, text, dismissMs)
                }
            }
        }
    }

    fun sendTextAlert(appId: Byte, text: String): Boolean {
        val gatt = bluetoothGatt ?: return false
        val char = txChar ?: return false

        val cleanText = text.replace("\n", " ").trim()
        val textBytes = cleanText.toByteArray(Charsets.UTF_8)

        val packet = ByteArray(6 + textBytes.size)
        packet[0] = 0xFE.toByte()
        packet[1] = 0xEA.toByte()
        packet[2] = 0x20.toByte()
        packet[3] = packet.size.toByte()
        packet[4] = 0x41.toByte()
        packet[5] = appId
        System.arraycopy(textBytes, 0, packet, 6, textBytes.size)

        val ok = writePacket(gatt, char, packet, "appId=$appId text='$cleanText'")
        onStatusChange?.invoke(if (ok) "Terkirim: $cleanText" else "Gagal kirim paket!")
        return ok
    }

    private fun writePacket(
        gatt: BluetoothGatt,
        char: BluetoothGattCharacteristic,
        packet: ByteArray,
        label: String
    ): Boolean {
        char.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(char, packet, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            char.value = packet
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(char)
        }
        Log.d("O20Nav", "TX $label ok=$ok")
        return ok
    }
}
