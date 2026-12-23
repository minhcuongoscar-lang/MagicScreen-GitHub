package com.magicscreen.trackpad

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Runs only while the user pairs a device. Android takes the trackpad away from an app that is
 * not on screen, and a device that pairs just then learns that this phone is no trackpad. With
 * this the user can pair from the Bluetooth settings as well.
 */
class PairingService : Service() {
    companion object {
        private const val CHANNEL = "pairing"
        /** As long as the phone is visible to others. */
        const val PAIRING_S = 600
        /** Much longer: whoever pairs a minute too late would get a phone that is no trackpad. */
        private const val LIMIT_MS = 3_600_000L

        fun start(c: Context) { c.startForegroundService(Intent(c, PairingService::class.java)) }
        fun stop(c: Context) { c.stopService(Intent(c, PairingService::class.java)) }
    }

    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.pair), NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(
            1,
            Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_fg)
                .setContentTitle(getString(R.string.pair)).build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        main.removeCallbacksAndMessages(null)
        main.postDelayed(::stopSelf, LIMIT_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
