package com.r7studio.r7ai

import android.app.*
import android.content.Intent
import android.os.IBinder

// keeps the loaded model alive until the app is swiped away
class KeepAlive : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("ai", "R7AI", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "ai")
            .setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("R7AI चालू है").build())
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Chat.shutdown()
        stopSelf()
    }
}
