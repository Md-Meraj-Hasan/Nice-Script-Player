package com.meraj.nicescriptplayer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

class ScriptProcessingService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_UPDATE -> {
                    val message = intent.getStringExtra(EXTRA_MESSAGE) ?: "Audio generation is running…"
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    manager.notify(NOTIFICATION_ID, buildRunningNotification(message))
                }
                ACTION_FINISH -> {
                    val success = intent.getBooleanExtra(EXTRA_SUCCESS, false)
                    showCompletionNotification(success)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    releaseWakeLock()
                    stopSelf()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val filter = IntentFilter().apply {
            addAction(ACTION_UPDATE)
            addAction(ACTION_FINISH)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(commandReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(commandReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            else -> {
                acquireWakeLock()
                startForegroundCompat(buildRunningNotification("Generating audio in background…"))
                return START_NOT_STICKY
            }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 35) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NiceScriptPlayer:AudioProcessing").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) { }
        wakeLock = null
    }

    private fun buildRunningNotification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Nice Script Player")
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun showCompletionNotification(success: Boolean) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val message = if (success) "Audio processing completed. Check Assets/outputs." else "Audio processing stopped with an error. Open the app for details."
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        manager.notify(RESULT_NOTIFICATION_ID,
            builder.setSmallIcon(if (success) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                .setContentTitle("Nice Script Player")
                .setContentText(message)
                .setAutoCancel(true)
                .build())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Audio processing", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Shows ongoing script and MP3 generation"
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(commandReceiver) } catch (_: Exception) { }
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.meraj.nicescriptplayer.action.START_PROCESSING"
        const val ACTION_UPDATE = "com.meraj.nicescriptplayer.action.UPDATE_PROCESSING"
        const val ACTION_FINISH = "com.meraj.nicescriptplayer.action.FINISH_PROCESSING"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_SUCCESS = "success"
        private const val CHANNEL_ID = "nice_script_processing"
        private const val NOTIFICATION_ID = 8101
        private const val RESULT_NOTIFICATION_ID = 8102

        fun start(context: Context) {
            val intent = Intent(context, ScriptProcessingService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        fun update(context: Context, message: String) {
            val intent = Intent(ACTION_UPDATE).setPackage(context.packageName).putExtra(EXTRA_MESSAGE, message)
            context.sendBroadcast(intent)
        }

        fun finish(context: Context, success: Boolean) {
            val intent = Intent(ACTION_FINISH).setPackage(context.packageName).putExtra(EXTRA_SUCCESS, success)
            context.sendBroadcast(intent)
        }
    }
}