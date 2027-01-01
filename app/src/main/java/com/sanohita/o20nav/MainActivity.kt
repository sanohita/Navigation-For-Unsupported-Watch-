package com.sanohita.o20nav

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {

    private lateinit var bleManager: MoyoungBleManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val statusText = TextView(this).apply {
            text = "Status: Belum terhubung"
            textSize = 15f
            setPadding(0, 24, 0, 24)
        }

        bleManager = MoyoungBleManager(this) { status ->
            runOnUiThread {
                statusText.text = "Status: $status"
            }
        }

        val prefs = getSharedPreferences("o20_prefs", Context.MODE_PRIVATE)
        val macInput = EditText(this).apply {
            hint = "MAC Address (contoh: 69:50:19:D7:CD:2A)"
            setText(prefs.getString("mac_address", "69:50:19:D7:CD:2A"))
        }

        val btnPerms = Button(this).apply {
            text = "1. Izinkan Bluetooth & Notifikasi"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ActivityCompat.requestPermissions(
                        this@MainActivity,
                        arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
                        101
                    )
                }
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }

        val btnSave = Button(this).apply {
            text = "2. Simpan MAC & Connect"
            setOnClickListener {
                val mac = macInput.text.toString().trim()
                prefs.edit().putString("mac_address", mac).apply()
                bleManager.connect(mac)
            }
        }

        val btnTestCall = Button(this).apply {
            text = "3. Tes Call-Alert (<<< 100m Jl.Mawar)"
            setOnClickListener {
                val ok = bleManager.sendAlertOnDemand(mac, 0x00, "<<< 100m Jl.Mawar")
                if (!ok) {
                    Toast.makeText(this@MainActivity, "Tunggu sampai status SIAP!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 80, 48, 48)
            addView(macInput)
            addView(statusText)
            addView(btnPerms)
            addView(btnSave)
            addView(btnTestCall)
        }
        setContentView(layout)
    }
}
