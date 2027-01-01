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
    private var pendingAlert: Pair<Byte, String>? = null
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
     * Mode hemat daya + Anti-Tabrakan:
     * Jika Call-Alert lama masih tampil di jam, kirim 41 FF dulu -> jeda 300ms -> baru kirim alert baru.
     */
    fun sendAlertOnDemand(macAddress: String, appId: Byte, text: String) {
        lastMac = macAddress.uppercase()
        autoDisconnect = true
        handler.removeCallbacksAndMessages(null) // Batalkan timer disconnect lama

        val char = txChar
        val gatt = bluetoothGatt

        if (gatt != null && char != null && isConnected) {
            dispatchWithDismissIfNeeded(appId, text)
        } else {
            pendingAlert = Pair(appId, text)
            doConnect()
        }
    }

    private fun dispatchWithDismissIfNeeded(appId: Byte, text: String) {
        if (isCallAlertActive && appId == 0x00.toByte()) {
            // Bersihkan Call-Alert sebelumnya agar belokan baru tidak ditolak jam
            dismissCallAlert()
            handler.postDelayed({
                sendTextAlert(appId, text)
                isCallAlertActive = true
                schedulePostSend(isCallAlert = true)
            }, 300)
        } else {
            sendTextAlert(appId, text)
            isCallAlertActive = (appId == 0x00.toByte())
            schedulePostSend(isCallAlert = isCallAlertActive)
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

    private fun schedulePostSend(isCallAlert: Boolean) {
        handler.removeCallbacksAndMessages(null)
        if (isCallAlert) {
            // Tahan layar selama 5 detik, lalu dismiss bersih (41 FF) dan disconnect
            handler.postDelayed({
                dismissCallAlert()
                isCallAlertActive = false
                if (autoDisconnect) {
                    handler.postDelayed({ disconnect() }, 800)
                }
            }, 5000)
        } else if (autoDisconnect) {
            handler.postDelayed({ disconnect() }, 1500)
        }
    }

    fun dismissCallAlert(): Boolean {
        val gatt = bluetoothGatt ?: return false
        val char = txChar ?: return false

        // Paket hasil reverse-engineering: FE EA 20 06 41 FF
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
                pendingAlert?.let { (appId, text) ->
                    pendingAlert = null
                    dispatchWithDismissIfNeeded(appId, text)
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
