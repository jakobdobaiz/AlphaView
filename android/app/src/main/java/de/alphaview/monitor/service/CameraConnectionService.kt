package de.alphaview.monitor.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import de.alphaview.monitor.MainActivity
import de.alphaview.monitor.R

/**
 * Schlanker Foreground-Service (connectedDevice), der die WLAN/USB-Kamera-Verbindung
 * auf dem Google Pixel 7a zuverlässig aktiv hält, wenn der Nutzer kurz zu einer anderen
 * App (z. B. WhatsApp, Fotos oder Dateimanager) wechselt.
 */
class CameraConnectionService : Service() {

    companion object {
        private const val CHANNEL_ID = "alphaview_camera_link"
        private const val NOTIFICATION_ID = 6600
        private const val EXTRA_STATUS = "extra_status"

        fun start(context: Context, statusText: String) {
            runCatching {
                val intent = Intent(context, CameraConnectionService::class.java).apply {
                    putExtra(EXTRA_STATUS, statusText)
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, CameraConnectionService::class.java))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val status = intent?.getStringExtra(EXTRA_STATUS).orEmpty().ifBlank {
            "Aktiv verbunden mit Sony ILCE-6600"
        }
        createChannel()
        val notification = buildNotification(status)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
        return START_NOT_STICKY
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Kamera-Verbindung (ILCE-6600)",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Hält die WLAN- oder USB-Verbindung zur Sony ILCE-6600 bei kurzem App-Wechsel stabil."
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("AlphaView · ILCE-6600")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
