package com.r7studio.r7ai

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager

// keeps the model running while the app is in the background
class KeepAlive : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("ai", "R7AI", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "ai")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("R7AI जवाब लिख रहा है").build())
        if (lock == null) lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "r7ai:reply").also { it.acquire(15 * 60_000L) }
        if (intent?.action == "stop") stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        lock?.let { if (it.isHeld) it.release() }
    }

    companion object {
        fun start(c: Context) { c.startForegroundService(Intent(c, KeepAlive::class.java)) }
        fun stop(c: Context) { c.startService(Intent(c, KeepAlive::class.java).setAction("stop")) }
    }
}
