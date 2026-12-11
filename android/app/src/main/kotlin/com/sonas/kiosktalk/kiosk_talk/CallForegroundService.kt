package com.sonas.kiosktalk.kiosk_talk

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

class CallForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = callNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val playback = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                val microphone = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                val micGranted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
                startForeground(NOTIFICATION_ID, notification, if (micGranted) playback or microphone else playback)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            stopSelf()
        }
        hideCallkitOngoing(this)
        return START_NOT_STICKY
    }

    private fun callNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "通話", NotificationManager.IMPORTANCE_LOW)
            channel.setSound(null, null)
            manager.createNotificationChannel(channel)
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val hangup = android.app.PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).setAction(MainActivity.HANGUP).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        return builder
            .setContentTitle("通話中")
            .setContentText("櫃台通話進行中")
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "掛斷", hangup).build())
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "kiosk_talk_call"
        private const val NOTIFICATION_ID = 42

        fun hideCallkitOngoing(context: android.content.Context) {
            try {
                context.stopService(Intent().setClassName(context, "com.hiennv.flutter_callkit_incoming.CallkitNotificationService"))
            } catch (_: Exception) {
            }
            val clear = Runnable {
                val manager = context.getSystemService(NotificationManager::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    for (status in manager.activeNotifications) {
                        if (status.notification.channelId == "callkit_ongoing_channel_id") {
                            manager.cancel(status.tag, status.id)
                        }
                    }
                }
            }
            clear.run()
            val handler = Handler(Looper.getMainLooper())
            handler.postDelayed(clear, 700)
            handler.postDelayed(clear, 2000)
        }
    }
}
