package com.shadowbooks.video

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/** Foreground only while a user-requested video download is active. Never background playback. */
class VideoDownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            ?.createNotificationChannel(NotificationChannel("video_downloads", "تنزيل الفيديوهات", NotificationManager.IMPORTANCE_LOW))
        startForeground(5102, NotificationCompat.Builder(this, "video_downloads")
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("تنزيل الشرح عبر الفيديو")
            .setOngoing(true).setOnlyAlertOnce(true).setProgress(0, 0, true).build())
        if (VideoDownloads.active.isEmpty()) stopSelf()
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) {
        VideoDownloads.active.keys.forEach(VideoDownloads::pause)
        stopSelf()
    }
}
