package com.sanohita.o20nav

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.util.Log
import java.util.UUID

@SuppressLint("MissingPermission")
class MoyoungBleManager(private val context: Context) {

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
        val device = adapter.getRemoteDevice(macAddress)
        bluetoothGatt = device.connectGatt(context, true, gattCallback)
    }

    fun disconnect() {
        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        txChar = null
        isConnected = false
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                isConnected = true
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                isConnected = false
                txChar = null
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val service = gatt.getService(SERVICE_FEEA) ?: return
            txChar = service.getCharacteristic(CHAR_TX_FEE2)
            val rxChar = service.getCharacteristic(CHAR_RX_FEE3)
            if (rxChar != null) {
                gatt.setCharacteristicNotification(rxChar, true)
            }
        }
    }

    /**
     * Mengirim perintah CMD 0x41 ke itel O20:
     * appId = 0x00 -> Incoming Call (layar nyala otomatis + teks besar)
     * appId = 0x08 -> WhatsApp / Messages (getar log peringatan awal)
     */
    fun sendTextAlert(appId: Byte, text: String) {
        val gatt = bluetoothGatt ?: return
        val char = txChar ?: return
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
        char.value = packet
        val ok = gatt.writeCharacteristic(char)
        Log.d("O20Nav", "TX appId=$appId text='$cleanText' ok=$ok")
    }
}
