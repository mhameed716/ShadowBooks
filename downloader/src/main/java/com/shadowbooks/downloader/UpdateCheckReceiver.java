package com.shadowbooks.downloader;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * The downloader quietly compares the phone's installed ShadowBooks with
 * the Downloader-channel release twice a day. Only when a DIFFERENT version
 * has actually been published there (ordinary builds never touch that
 * channel) does it say so — once per release, never nagging twice about
 * the same one: "يتوفر إصدار جديد من ShadowBooks".
 */
public final class UpdateCheckReceiver extends BroadcastReceiver {
    private static final String CHANNEL_ID = "sb_updates";
    private static final int NOTIFICATION_ID = 41;
    private static final int REQUEST_CODE = 4101;
    private static final long CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    private static final String KEY_LAST_NOTIFIED = "lastNotifiedDigest";

    /** Idempotent: safe to call on every app open and every boot. */
    static void schedule(Context context) {
        try {
            AlarmManager alarms =
                    (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (alarms == null) return;
            PendingIntent pending = pendingIntent(context);
            alarms.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + CHECK_INTERVAL_MS,
                    CHECK_INTERVAL_MS,
                    pending);
        } catch (Exception ignored) {
            // No alarm access: opening the downloader still checks by hand.
        }
    }

    private static PendingIntent pendingIntent(Context context) {
        Intent intent = new Intent(context, UpdateCheckReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                checkAndNotify(context);
            } finally {
                pending.finish();
            }
        }, "sb-update-check").start();
    }

    private void checkAndNotify(Context context) {
        checkSelfUpdate(context);
        try {
            PackageInfo installed = VersionCheck.installedMainApp(context);
            if (installed == null) return; // Nothing installed: nothing to update.
            String releaseDigest = VersionCheck.fetchReleaseDigest();
            if (releaseDigest == null) return;
            String installedDigest = VersionCheck.installedDigest(installed);
            if (installedDigest == null
                    || releaseDigest.equalsIgnoreCase(installedDigest)) {
                return; // Already on the published version.
            }
            SharedPreferences prefs = context.getSharedPreferences(
                    DownloadService.PREFS, Context.MODE_PRIVATE);
            if (releaseDigest.equalsIgnoreCase(
                    prefs.getString(KEY_LAST_NOTIFIED, ""))) {
                return; // Already told about exactly this release.
            }
            if (Build.VERSION.SDK_INT >= 33
                    && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            String title = VersionCheck.fetchReleaseTitle();
            notifyNewVersion(context, title);
            prefs.edit().putString(KEY_LAST_NOTIFIED, releaseDigest).apply();
        } catch (Exception ignored) {
            // A missed check is retried at the next scheduled tick.
        }
    }

    /**
     * The downloader watches ITSELF too: when a newer downloader build is
     * published on the same channel, the student hears about it once and
     * can update in one tap — so this manual install is the last one.
     */
    private void checkSelfUpdate(Context context) {
        try {
            int published = VersionCheck.fetchDownloaderVersion();
            int own = VersionCheck.ownVersionCode(context);
            if (published <= 0 || own < 0 || published <= own) return;
            SharedPreferences prefs = context.getSharedPreferences(
                    DownloadService.PREFS, Context.MODE_PRIVATE);
            if (prefs.getInt("lastNotifiedDownloaderVersion", -1) >= published) return;
            if (Build.VERSION.SDK_INT >= 33
                    && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            NotificationManager manager = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(new NotificationChannel(
                        CHANNEL_ID,
                        "تحديثات ShadowBooks",
                        NotificationManager.IMPORTANCE_DEFAULT));
            }
            Intent open = new Intent(context, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_SELF_UPDATE, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pending = PendingIntent.getActivity(context, 44, open, flags);
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(context, CHANNEL_ID)
                    : new Notification.Builder(context);
            builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("يتوفر تحديث جديد للمنزّل ⬇️")
                    .setContentText("نُشرت نسخة أحدث من منزّل ShadowBooks (بناء " + published + "). اضغط لتحديثه الآن.")
                    .setAutoCancel(true)
                    .setContentIntent(pending);
            manager.notify(43, builder.build());
            prefs.edit().putInt("lastNotifiedDownloaderVersion", published).apply();
        } catch (Exception ignored) {
            // Retried at the next scheduled tick.
        }
    }

    private void notifyNewVersion(Context context, String releaseTitle) {
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID,
                    "تحديثات ShadowBooks",
                    NotificationManager.IMPORTANCE_DEFAULT));
        }
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getActivity(context, 42, open, flags);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);
        builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("يتوفر إصدار جديد من ShadowBooks 📚")
                .setContentText(
                        releaseTitle != null && !releaseTitle.trim().isEmpty()
                                ? "نُشر " + releaseTitle.trim() + " في قناة المنزّل. اضغط لتنزيله وتثبيته."
                                : "نُشرت نسخة جديدة في قناة المنزّل. اضغط لتنزيلها وتثبيتها.")
                .setAutoCancel(true)
                .setContentIntent(pending);
        manager.notify(NOTIFICATION_ID, builder.build());
    }
}
