package com.sanohita.o20nav

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.regex.Pattern

class MapsNotificationListener : NotificationListenerService() {

    private lateinit var bleManager: MoyoungBleManager
    private var lastTurnKey = ""
    private var sentStage1 = false
    private var sentStage2 = false
    private var sentArrival = false

    override fun onCreate() {
        super.onCreate()
        bleManager = MoyoungBleManager(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != "com.google.android.apps.maps") return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val fullText = "$title $text".trim()
        if (fullText.isEmpty()) return

        val mac = getSharedPreferences("o20_prefs", Context.MODE_PRIVATE)
            .getString("mac_address", "69:50:19:D7:CD:2A") ?: "69:50:19:D7:CD:2A"

        // Deteksi "Sampai di Destinasi"
        if (isArrivalNotification(fullText)) {
            if (!sentArrival) {
                bleManager.sendAlertOnDemand(mac, 0x00, "SAMPAI! Tujuan")
                sentArrival = true
                lastTurnKey = ""
                sentStage1 = false
                sentStage2 = false
            }
            return
        }

        val distanceMeters = parseDistanceMeters(title) ?: parseDistanceMeters(text) ?: return
        val direction = parseDirection(fullText)
        val street = cleanStreetName(text)
        val turnKey = "$direction|$street"

        // Reset flag jika pindah ke belokan baru
        if (turnKey != lastTurnKey) {
            lastTurnKey = turnKey
            sentStage1 = false
            sentStage2 = false
            sentArrival = false
        }

        val alertPayload = formatPayload(direction, distanceMeters, street)

        // Stage 2: Call-Alert (layar nyala otomatis) <= 100m
        if (distanceMeters <= 100 && !sentStage2) {
            bleManager.sendAlertOnDemand(mac, 0x00, alertPayload)
            sentStage2 = true
            sentStage1 = true
        }
        // Stage 1: Messages Alert (peringatan awal) <= 300m
        else if (distanceMeters <= 300 && !sentStage1) {
            bleManager.sendAlertOnDemand(mac, 0x08, alertPayload)
            sentStage1 = true
        }
    }

    private fun parseDirection(input: String): String {
        val low = input.lowercase()
        return when {
            low.contains("putar") || low.contains("u-turn") -> "UTURN"
            low.contains("kiri") || low.contains("left") -> "LEFT"
            low.contains("kanan") || low.contains("right") -> "RIGHT"
            else -> "STRAIGHT"
        }
    }

    private fun formatPayload(direction: String, distanceMeters: Int, street: String): String {
        val core = "${distanceMeters}m $street".trim()
        val formatted = when (direction) {
            "LEFT" -> "<<< $core"
            "RIGHT" -> "$core >>>"
            "UTURN" -> "U $core U"
            else -> "^ $core ^"
        }
        return formatted.take(22)
    }

    private fun isArrivalNotification(input: String): Boolean {
        val low = input.lowercase()
        return low.contains("anda telah tiba") ||
            low.contains("sudah sampai") ||
            low.contains("telah sampai") ||
            low.contains("di tujuan") ||
            low.contains("tujuan anda") ||
            low.contains("arrived") ||
            low.contains("reached your destination")
    }

    private fun parseDistanceMeters(input: String): Int? {
        val mMatcher = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(km|m)", Pattern.CASE_INSENSITIVE).matcher(input)
        if (!mMatcher.find()) return null
        val value = mMatcher.group(1)?.replace(",", ".")?.toFloatOrNull() ?: return null
        val unit = mMatcher.group(2)?.lowercase()
        return if (unit == "km") (value * 1000).toInt() else value.toInt()
    }

    private fun cleanStreetName(raw: String): String {
        return raw.replace("Jalan", "Jl.", ignoreCase = true)
            .replace("Belok kiri ke", "", ignoreCase = true)
            .replace("Belok kanan ke", "", ignoreCase = true)
            .replace("Menuju ke", "", ignoreCase = true)
            .replace(" ", "")
            .trim()
            .take(11)
    }

    override fun onDestroy() {
        bleManager.disconnect()
        super.onDestroy()
    }
}
