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
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

/**
 * The downloader quietly compares installed versionCodes with the stable
 * release twice a day. Only when a strictly newer app or downloader build has
 * been published there (ordinary builds never touch that channel) does it
 * notify, without offering a downgrade; a self-update still pending after a tap
 * is re-announced so a dismissed permission prompt cannot strand the user.
 *
 * The first check happens 30 minutes after the watch is armed (not half a
 * day later), and re-opening the downloader NEVER pushes the alarm back:
 * arming is idempotent, and opening the downloader also runs a check on
 * the spot, so a waiting update is announced immediately.
 */
public final class UpdateCheckReceiver extends BroadcastReceiver {
    private static final String CHANNEL_ID = "sb_updates";
    private static final int NOTIFICATION_ID = 42;
    private static final int REQUEST_CODE = 4101;
    private static final long FIRST_CHECK_DELAY_MS = 30L * 60L * 1000L;
    private static final long CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    private static final String KEY_LAST_NOTIFIED = "lastNotifiedDigest";
    private static final String KEY_ALARM_ARMED = "updateAlarmArmed";

    /**
     * Idempotent: safe to call on every app open. Once armed, later opens
     * leave the alarm exactly where it is instead of postponing the next
     * check by another half day every single time.
     */
    static void schedule(Context context) {
        scheduleInternal(context, false);
    }

    /** After a reboot the system's alarms are gone, so arm unconditionally. */
    static void scheduleAfterBoot(Context context) {
        scheduleInternal(context, true);
    }

    private static void scheduleInternal(Context context, boolean force) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(
                    DownloadService.PREFS, Context.MODE_PRIVATE);
            if (!force && prefs.getBoolean(KEY_ALARM_ARMED, false)) return;
            AlarmManager alarms =
                    (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (alarms == null) return;
            PendingIntent pending = pendingIntent(context);
            alarms.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + FIRST_CHECK_DELAY_MS,
                    CHECK_INTERVAL_MS,
                    pending);
            prefs.edit().putBoolean(KEY_ALARM_ARMED, true).apply();
        } catch (Exception ignored) {
            // No alarm access: opening the downloader still checks by hand.
        }
    }

    /** Synchronous full check (app update + downloader self-update), using one release snapshot. */
    static void runCheck(Context context) {
        try {
            checkRelease(context, VersionCheck.fetchReleaseManifest());
        } catch (Exception ignored) {
            // Invalid or unreachable channel metadata is never treated as an update.
        }
    }

    /** Share the activity's already-fetched release snapshot instead of hitting GitHub twice. */
    static void checkRelease(Context context, VersionCheck.ReleaseManifest release) {
        checkSelfUpdate(context, release);
        checkAndNotify(context, release);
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
                runCheck(context);
            } finally {
                pending.finish();
            }
        }, "sb-update-check").start();
    }

    private static void checkAndNotify(Context context, VersionCheck.ReleaseManifest release) {
        try {
            PackageInfo installed = VersionCheck.installedMainApp(context);
            if (installed == null
                    || VersionCheck.versionCode(installed) >= release.app.versionCode) {
                return; // Nothing installed, or no safe forward update exists.
            }
            String releaseDigest = release.app.sha256;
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
            notifyNewVersion(context, release.title);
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
    private static void checkSelfUpdate(Context context, VersionCheck.ReleaseManifest release) {
        try {
            int published = release.downloader.versionCode;
            int own = VersionCheck.ownVersionCode(context);
            if (published <= 0 || own < 0) return;
            SharedPreferences prefs = context.getSharedPreferences(
                    DownloadService.PREFS, Context.MODE_PRIVATE);
            if (published <= own) {
                prefs.edit().putBoolean("pendingSelfUpdate", false)
                        .putInt("pendingSelfUpdateTargetVersion", 0).apply();
                return;
            }
            String publishedIdentity = published + ":" + release.downloader.size + ":"
                    + release.downloader.sha256;
            boolean selfUpdatePending = prefs.getBoolean("pendingSelfUpdate", false);
            boolean sameNotifiedBuild = publishedIdentity.equals(prefs.getString(
                    "lastNotifiedDownloaderIdentity", ""));
            long lastNotifiedAt = prefs.getLong("lastNotifiedDownloaderAt", 0);
            if (sameNotifiedBuild && (!selfUpdatePending
                    || System.currentTimeMillis() - lastNotifiedAt < CHECK_INTERVAL_MS)) return;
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
            Bitmap icon = appIconBitmap(context, context.getPackageName());
            if (icon != null) builder.setLargeIcon(icon);
            manager.notify(43, builder.build());
            prefs.edit().putString("lastNotifiedDownloaderIdentity", publishedIdentity)
                    .putLong("lastNotifiedDownloaderAt", System.currentTimeMillis()).apply();
        } catch (Exception ignored) {
            // Retried at the next scheduled tick.
        }
    }

    private static void notifyNewVersion(Context context, String releaseTitle) {
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID,
                    "تحديثات ShadowBooks",
                    NotificationManager.IMPORTANCE_HIGH));
        }
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getActivity(context, 42, open, flags);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);
        String message = "لقد توفر إصدار جديد من ShadowBooks، قم بالتحديث";
        String bigMessage = releaseTitle != null && !releaseTitle.trim().isEmpty()
                ? message + "\n" + releaseTitle.trim()
                : message;
        builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("ShadowBooks")
                .setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(bigMessage))
                .setAutoCancel(true)
                .setContentIntent(pending);
        // The ShadowBooks app icon itself, large on the side of the notice.
        Bitmap icon = appIconBitmap(context, VersionCheck.MAIN_PACKAGE);
        if (icon != null) builder.setLargeIcon(icon);
        manager.notify(NOTIFICATION_ID, builder.build());
    }

    /** The full-colour launcher icon of the given app, as a bitmap. */
    private static Bitmap appIconBitmap(Context context, String packageName) {
        try {
            Drawable icon = context.getPackageManager().getApplicationIcon(packageName);
            if (icon instanceof BitmapDrawable) {
                Bitmap bitmap = ((BitmapDrawable) icon).getBitmap();
                if (bitmap != null) return bitmap;
            }
            int size = 192;
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            icon.setBounds(0, 0, size, size);
            icon.draw(canvas);
            return bitmap;
        } catch (Exception ignored) {
            return null;
        }
    }
}
