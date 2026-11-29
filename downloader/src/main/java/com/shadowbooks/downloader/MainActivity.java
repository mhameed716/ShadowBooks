package com.shadowbooks.downloader;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Thin UI over DownloadService: the transfer itself lives in the foreground
 * service, so closing this screen never cancels the download. The screen polls
 * the service's published state, offers pause/resume, and installs the APK from
 * the phone's public Downloads folder once it is verified complete.
 */
public final class MainActivity extends Activity {
    private static final int REQUEST_NOTIFICATIONS = 7;
    private static final int REQUEST_STORAGE = 8;
    /** latest = installed bytes ARE the published release; update = a newer
     *  release exists; none = ShadowBooks is not installed; unknown = the
     *  check has not finished (or the network was down). */
    private volatile String versionVerdict = "unknown";
    public static final String EXTRA_SELF_UPDATE = "self_update";
    private volatile boolean selfUpdateBusy = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, 700);
        }
    };

    private SharedPreferences prefs;
    private TextView versionView;
    private volatile String releaseTitle = "";
    private TextView statusView;
    private ProgressBar progressBar;
    private Button actionButton;
    private Button pauseButton;
    private Button deleteButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(DownloadService.PREFS, MODE_PRIVATE);

        int padding = dp(24);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout.setPadding(padding, padding, padding, padding);

        TextView title = new TextView(this);
        title.setText("منزّل ShadowBooks");
        title.setTextSize(26);
        title.setGravity(Gravity.CENTER);
        layout.addView(title, matchWrap(0));

        versionView = new TextView(this);
        versionView.setTextSize(15);
        versionView.setGravity(Gravity.CENTER);
        versionView.setText("جارٍ التحقق من أحدث إصدار…");
        layout.addView(versionView, matchWrap(dp(22)));

        TextView intro = new TextView(this);
        intro.setText("هذا المنزّل الصغير يحمّل تطبيق ShadowBooks بسرعة عالية "
                + "بواسطة عدة اتصالات متوازية، ويعمل في الخلفية حتى لو أُغلقت الشاشة. "
                + "إذا انقطع الإنترنت أو أُعيد تشغيل الهاتف، يُستأنف التنزيل تلقائيًا "
                + "من حيث توقف دون البدء من الصفر. وعند الاكتمال يُحفظ التطبيق "
                + "في مجلد التنزيلات (Downloads) على هاتفك جاهزًا للتثبيت.");
        intro.setTextSize(17);
        intro.setGravity(Gravity.CENTER);
        layout.addView(intro, matchWrap(dp(22)));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgress(0);
        layout.addView(progressBar, matchWrap(dp(28)));

        statusView = new TextView(this);
        statusView.setTextSize(16);
        statusView.setGravity(Gravity.CENTER);
        layout.addView(statusView, matchWrap(dp(18)));

        actionButton = new Button(this);
        actionButton.setTextSize(18);
        actionButton.setOnClickListener(view -> onActionClicked());
        layout.addView(actionButton, matchWrap(dp(24)));

        pauseButton = new Button(this);
        pauseButton.setTextSize(16);
        pauseButton.setText("إيقاف مؤقت");
        pauseButton.setOnClickListener(view -> pauseDownload());
        layout.addView(pauseButton, matchWrap(dp(12)));

        deleteButton = new Button(this);
        deleteButton.setTextSize(14);
        deleteButton.setText("حذف الجزء المنزّل والبدء من جديد");
        deleteButton.setOnClickListener(view -> deletePartial());
        layout.addView(deleteButton, matchWrap(dp(8)));

        TextView note = new TextView(this);
        note.setText("حجم التطبيق نحو 120 ميغابايت، وبعد تثبيته يمكنك تنزيل الكتب "
                + "والملخصات والنماذج التي تحتاجها فقط من تبويب «المتجر» داخله. "
                + "اترك مساحة كافية على الهاتف، ويفضل استخدام شبكة Wi-Fi مستقرة.");
        note.setTextSize(14);
        note.setGravity(Gravity.CENTER);
        layout.addView(note, matchWrap(dp(22)));

        setContentView(layout);

        // Opening the downloader with an unfinished, un-paused download resumes it
        // automatically (for example after the phone restarted and the system did
        // not revive the service).
        File part = DownloadService.partFile(this);
        boolean heartbeatFresh =
                System.currentTimeMillis() - prefs.getLong("heartbeat", 0) < 4000;
        if (part.isFile() && part.length() > 0
                && !prefs.getBoolean("userPaused", false)
                && !"complete".equals(prefs.getString("status", ""))
                && !heartbeatFresh) {
            DownloadService.start(this);
        }
        // Arm the twice-a-day update watch (idempotent: opening the
        // downloader no longer postpones it) and check RIGHT NOW, so a
        // published update is announced the moment it is discovered —
        // and make sure the notification may reach the student (13+).
        UpdateCheckReceiver.schedule(this);
        UpdateCheckReceiver.checkNowAsync(this);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
        }
        checkVersionsAsync();
        maybeStartSelfUpdate(getIntent());
        render();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        maybeStartSelfUpdate(intent);
    }

    /**
     * One-tap downloader self-update, entered from the update notification:
     * fetch the channel's Downloader.apk, verify it really is newer than
     * this build, then hand it to the system installer.
     */
    private void maybeStartSelfUpdate(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_SELF_UPDATE, false)) return;
        if (selfUpdateBusy) return;
        selfUpdateBusy = true;
        statusView.setText("جارٍ التحقق من تحديث المنزّل وتنزيله…");
        new Thread(() -> {
            try {
                int published = VersionCheck.fetchDownloaderVersion();
                int own = VersionCheck.ownVersionCode(this);
                if (published > 0 && own >= 0 && published <= own) {
                    handler.post(() -> {
                        selfUpdateBusy = false;
                        statusView.setText("منزّلك محدّث بأحدث إصدار (بناء " + own + ").");
                    });
                    return;
                }
                File target = new File(getCacheDir(), "ShadowBooks-Downloader.apk");
                downloadToFile(new URL(
                        "https://github.com/mhameed716/ShadowBooks/releases/download/v1.0/ShadowBooks-Downloader.apk"),
                        target);
                handler.post(() -> installSelfUpdate(target));
            } catch (Exception error) {
                handler.post(() -> {
                    selfUpdateBusy = false;
                    statusView.setText("تعذّر تنزيل تحديث المنزّل الآن. تحقق من الاتصال وحاول لاحقًا.");
                });
            }
        }, "sb-self-update").start();
    }

    private static void downloadToFile(URL url, File target) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(30_000);
        connection.setReadTimeout(60_000);
        connection.setRequestProperty("User-Agent", "ShadowBooks-Downloader/2.0");
        try (InputStream input = connection.getInputStream();
             FileOutputStream output = new FileOutputStream(target)) {
            byte[] buffer = new byte[32 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
        } finally {
            connection.disconnect();
        }
    }

    private void installSelfUpdate(File apk) {
        selfUpdateBusy = false;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            startActivity(new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            statusView.setText("اسمح لهذا المنزّل بتثبيت التطبيقات، ثم اضغط إشعار التحديث من جديد.");
            return;
        }
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", apk);
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(uri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(install);
    }

    /**
     * Version sense, checked off the UI thread: if ShadowBooks is installed,
     * hash its APK on the phone and compare it with the fingerprint (SHA-256)
     * GitHub publishes for the release asset. Identical bytes = the very
     * latest version: no download, no reinstall. Different bytes = an old
     * copy: the downloader fetches the new release (the service already
     * refuses to mix bytes from two builds, so the new download cannot fail
     * by resuming an old partial).
     */
    private void checkVersionsAsync() {
        new Thread(() -> {
            String verdict = "unknown";
            try {
                android.content.pm.PackageInfo installed =
                        VersionCheck.installedMainApp(this);
                if (installed == null) {
                    verdict = "none";
                } else {
                    String foundTitle = VersionCheck.fetchReleaseTitle();
                    if (foundTitle != null && !foundTitle.trim().isEmpty()) {
                        releaseTitle = foundTitle.trim();
                    }
                    String digest = VersionCheck.fetchReleaseDigest();
                    if (digest != null) {
                        String installedDigest = VersionCheck.installedDigest(installed);
                        verdict = installedDigest != null
                                && digest.equalsIgnoreCase(installedDigest)
                                ? "latest" : "update";
                    }
                }
            } catch (Exception ignored) {
                // Network down or package vanished: keep the neutral UI.
            }
            versionVerdict = verdict;
            handler.post(this::render);
        }, "sb-version-check").start();
    }

    private void openMainApp() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(VersionCheck.MAIN_PACKAGE);
        if (launch != null) {
            startActivity(launch);
        } else {
            statusView.setText("ShadowBooks مثبّت لديك بأحدث إصدار. افتحه من شاشة هاتفك الرئيسية.");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(poll);
        handler.post(poll);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(poll);
        super.onPause();
    }

    private void onActionClicked() {
        if ("latest".equals(versionVerdict)) {
            openMainApp();
        } else if (completeApkExists()) {
            installDownloadedApk();
        } else if (!isServiceActive()) {
            startDownload();
        }
    }

    private void startDownload() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
        }
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQUEST_STORAGE);
        }
        prefs.edit().putBoolean("userPaused", false).apply();
        DownloadService.start(this);
        render();
    }

    private void pauseDownload() {
        prefs.edit().putBoolean("userPaused", true).apply();
        try {
            startService(new Intent(this, DownloadService.class)
                    .setAction(DownloadService.ACTION_PAUSE));
        } catch (Exception ignored) {
            // The service is not running; the persisted userPaused flag is enough.
        }
        render();
    }

    private void deletePartial() {
        if (isServiceActive()) return;
        //noinspection ResultOfMethodCallIgnored
        DownloadService.partFile(this).delete();
        //noinspection ResultOfMethodCallIgnored
        DownloadService.stateFile(this).delete();
        prefs.edit()
                .putString("status", "idle")
                .putLong("downloaded", 0)
                .putLong("total", 0)
                .putLong("speed", 0)
                .putString("completeUri", "")
                .putString("message", "جاهز لتنزيل ShadowBooks.")
                .apply();
        render();
    }

    private boolean isServiceActive() {
        String status = prefs.getString("status", "idle");
        boolean activeStatus = "running".equals(status) || "waiting".equals(status)
                || "verifying".equals(status) || "publishing".equals(status);
        boolean heartbeatFresh =
                System.currentTimeMillis() - prefs.getLong("heartbeat", 0) < 5000;
        return activeStatus && heartbeatFresh;
    }

    private void render() {
        // Always state exactly which app version the download fetches, so
        // nobody ever installs a stale build by surprise.
        if (versionView != null) {
            if (releaseTitle != null && !releaseTitle.isEmpty()) {
                versionView.setText("إصدار التطبيق الذي سيتم تنزيله: " + releaseTitle);
            } else if ("latest".equals(versionVerdict)) {
                versionView.setText("لديك أحدث إصدار من التطبيق.");
            } else if ("none".equals(versionVerdict)) {
                versionView.setText("التطبيق غير مثبّت بعد — التنزيل يجلب أحدث إصدار منشور.");
            }
        }
        String status = prefs.getString("status", "idle");
        String message = prefs.getString("message", "");
        long downloaded = prefs.getLong("downloaded", 0);
        long total = prefs.getLong("total", 0);
        long speed = prefs.getLong("speed", 0);
        boolean active = isServiceActive();
        boolean complete = completeApkExists();
        File part = DownloadService.partFile(this);
        boolean hasPartial = part.isFile() && part.length() > 0;

        if ("latest".equals(versionVerdict) && !active) {
            progressBar.setProgress(1000);
            statusView.setText("ShadowBooks مثبّت على هاتفك بأحدث إصدار متاح — "
                    + "لا حاجة لتنزيله من جديد.");
            actionButton.setText("فتح ShadowBooks");
            actionButton.setEnabled(true);
            pauseButton.setVisibility(View.GONE);
            deleteButton.setVisibility(View.GONE);
            return;
        }

        if ("update".equals(versionVerdict) && !active && !complete) {
            statusView.setText("لديك نسخة أقدم من ShadowBooks، ويتوفر إصدار جديد. "
                    + "اضغط الزر لتنزيل النسخة الجديدة المطلوبة بالضبط "
                    + "(لن تختلط ببقايا النسخة القديمة).");
            actionButton.setText("تنزيل الإصدار الجديد");
            actionButton.setEnabled(true);
            pauseButton.setVisibility(View.GONE);
            deleteButton.setVisibility(hasPartial ? View.VISIBLE : View.GONE);
            progressBar.setProgress(hasPartial && total > 0
                    ? (int) Math.min(1000L, downloaded * 1000L / total) : 0);
            return;
        }

        if (complete) {
            progressBar.setProgress(1000);
            long size = total > 0 ? total : publishedApkSize();
            statusView.setText("تم تنزيل ShadowBooks والتحقق منه، وهو محفوظ في مجلد "
                    + "التنزيلات (Downloads) باسم ShadowBooks.apk."
                    + (size > 0 ? "\nالحجم: " + DownloadService.formatSize(size) : ""));
            actionButton.setText("تثبيت التطبيق");
            actionButton.setEnabled(true);
            pauseButton.setVisibility(View.GONE);
            deleteButton.setVisibility(View.GONE);
            return;
        }
        if ("complete".equals(status)) {
            // Marked complete but the file was removed from Downloads afterwards.
            prefs.edit().putString("status", "idle").putString("completeUri", "").apply();
            status = "idle";
        }

        progressBar.setProgress(total > 0
                ? (int) Math.min(1000L, downloaded * 1000L / total) : 0);

        if (active) {
            statusView.setText(message != null && !message.isEmpty()
                    ? message : "جارٍ تنزيل ShadowBooks...");
            actionButton.setText("جارٍ التنزيل في الخلفية...");
            actionButton.setEnabled(false);
            pauseButton.setVisibility(View.VISIBLE);
            pauseButton.setEnabled(true);
            deleteButton.setVisibility(View.GONE);
        } else if ("error".equals(status) || "paused".equals(status)) {
            statusView.setText(message != null && !message.isEmpty()
                    ? message : "التنزيل متوقف. الجزء المنزّل محفوظ ويمكن استئنافه.");
            actionButton.setText(hasPartial ? "استئناف التنزيل" : "تنزيل التطبيق");
            actionButton.setEnabled(true);
            pauseButton.setVisibility(View.GONE);
            deleteButton.setVisibility(hasPartial ? View.VISIBLE : View.GONE);
        } else if (hasPartial) {
            statusView.setText("يوجد جزء محفوظ من التنزيل: "
                    + DownloadService.formatSize(part.length())
                    + "\nاضغط استئناف التنزيل للإكمال من حيث توقف.");
            actionButton.setText("استئناف التنزيل");
            actionButton.setEnabled(true);
            pauseButton.setVisibility(View.GONE);
            deleteButton.setVisibility(View.VISIBLE);
        } else {
            statusView.setText("جاهز لتنزيل ShadowBooks بسرعة عالية وبطريقة "
                    + "قابلة للاستئناف التلقائي.");
            actionButton.setText("تنزيل التطبيق");
            actionButton.setEnabled(true);
            pauseButton.setVisibility(View.GONE);
            deleteButton.setVisibility(View.GONE);
        }
        if (speed > 0 && active) {
            statusView.setText(statusView.getText() + "\n("
                    + DownloadService.formatSize(speed) + "/ث)");
        }
    }

    private boolean completeApkExists() {
        String uriText = prefs.getString("completeUri", "");
        if (uriText != null && !uriText.isEmpty()) {
            try (Cursor cursor = getContentResolver().query(
                    Uri.parse(uriText), new String[]{"_id"}, null, null, null)) {
                return cursor != null && cursor.moveToFirst();
            } catch (Exception error) {
                return false;
            }
        }
        if (Build.VERSION.SDK_INT < 29) {
            File published = DownloadService.publicApkFile();
            return published.isFile() && published.length() > 0;
        }
        return false;
    }

    private long publishedApkSize() {
        if (Build.VERSION.SDK_INT < 29) {
            File published = DownloadService.publicApkFile();
            if (published.isFile()) return published.length();
        }
        return 0;
    }

    private void installDownloadedApk() {
        if (!completeApkExists()) {
            prefs.edit().putString("status", "idle").putString("completeUri", "").apply();
            render();
            statusView.setText("لم يتم العثور على ملف ShadowBooks في مجلد التنزيلات. "
                    + "اضغط تنزيل التطبيق من جديد.");
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Intent settings = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivity(settings);
            statusView.setText("اسمح لهذا المنزّل بتثبيت التطبيقات من إعدادات أندرويد، "
                    + "ثم عُد إلى هنا واضغط «تثبيت التطبيق».");
            return;
        }
        Uri apkUri;
        String uriText = prefs.getString("completeUri", "");
        if (uriText != null && !uriText.isEmpty()) {
            apkUri = Uri.parse(uriText);
        } else {
            apkUri = FileProvider.getUriForFile(
                    this, getPackageName() + ".files", DownloadService.publicApkFile());
        }
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(apkUri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(install);
    }

    private LinearLayout.LayoutParams matchWrap(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = topMargin;
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
