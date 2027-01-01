package com.sanohita.o20nav

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var bleManager: MoyoungBleManager
    private lateinit var tvStatus: TextView
    private lateinit var etMac: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("o20_prefs", Context.MODE_PRIVATE)
        val savedMac = prefs.getString("mac_address", "69:50:19:D7:CD:2A") ?: "69:50:19:D7:CD:2A"

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 80, 48, 48)
        }

        etMac = EditText(this).apply {
            hint = "MAC Address itel O20"
            setText(savedMac)
            textSize = 16f
        }

        tvStatus = TextView(this).apply {
            text = "Status: Standby (Hemat Daya)"
            textSize = 14f
            setPadding(0, 24, 0, 32)
        }

        val btnPermissions = Button(this).apply {
            text = "1. IZINKAN BLUETOOTH & NOTIFIKASI"
            setOnClickListener {
                requestNeededPermissions()
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }

        val btnConnect = Button(this).apply {
            text = "2. SIMPAN MAC & CONNECT"
            setOnClickListener {
                val mac = etMac.text.toString().trim().uppercase()
                prefs.edit().putString("mac_address", mac).apply()
                bleManager.connect(mac)
            }
        }

        val btnTest = Button(this).apply {
            text = "3. TES CALL-ALERT (<<< 100M JL.MAWAR)"
            setOnClickListener {
                val mac = etMac.text.toString().trim().uppercase()
                prefs.edit().putString("mac_address", mac).apply()
                // Pakai sendAlertOnDemand supaya otomatis dismiss (41 FF) setelah 5 detik
                bleManager.sendAlertOnDemand(mac, 0x00, "<<< 100m Jl.Mawar", autoDismissMs = 5000L)
            }
        }

        layout.addView(etMac)
        layout.addView(tvStatus)
        layout.addView(btnPermissions)
        layout.addView(btnConnect)
        layout.addView(btnTest)

        setContentView(layout)

        bleManager = MoyoungBleManager(this) { status ->
            runOnUiThread {
                tvStatus.text = "Status: $status"
            }
        }
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.BLUETOOTH_SCAN)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        if (perms.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
        }
    }

    override fun onDestroy() {
        bleManager.disconnect()
        super.onDestroy()
    }
}
