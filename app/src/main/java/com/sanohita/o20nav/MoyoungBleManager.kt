package com.sanohita.o20nav

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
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
    var isConnected: Boolean = false
        private set

    fun connect(macAddress: String) {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val device = adapter.getRemoteDevice(macAddress.uppercase())
        onStatusChange?.invoke("Menghubungkan ke $macAddress (BLE)...")

        bluetoothGatt?.close()
        bluetoothGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } else {
            device.connectGatt(context, false, gattCallback)
        }
    }

    fun disconnect() {
        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        txChar = null
        isConnected = false
        onStatusChange?.invoke("Terputus")
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                isConnected = true
                onStatusChange?.invoke("Terhubung! Mencari service 0xFEEA...")
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                isConnected = false
                txChar = null
                onStatusChange?.invoke("Terputus (status=$status)")
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val service = gatt.getService(SERVICE_FEEA)
            if (service == null) {
                onStatusChange?.invoke("Gagal: service 0xFEEA tidak ditemukan!")
                return
            }
            txChar = service.getCharacteristic(CHAR_TX_FEE2)
            val rxChar = service.getCharacteristic(CHAR_RX_FEE3)
            if (rxChar != null) {
                gatt.setCharacteristicNotification(rxChar, true)
            }
            if (txChar != null) {
                onStatusChange?.invoke("SIAP! 0xFEE2 ditemukan. Silakan tekan Tes.")
            } else {
                onStatusChange?.invoke("Gagal: 0xFEE2 tidak ada!")
            }
        }
    }

    fun sendTextAlert(appId: Byte, text: String): Boolean {
        val gatt = bluetoothGatt
        val char = txChar
        if (gatt == null || char == null) {
            onStatusChange?.invoke("Belum siap! Pastikan sudah terhubung ke 0xFEE2.")
            return false
        }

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

        char.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(char, packet, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            char.value = packet
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(char)
        }
        Log.d("O20Nav", "TX appId=$appId text='$cleanText' ok=$ok")
        onStatusChange?.invoke(if (ok) "Terkirim: $cleanText" else "Gagal kirim paket!")
        return ok
    }
}
