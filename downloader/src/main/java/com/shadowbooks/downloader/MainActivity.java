package com.shadowbooks.downloader;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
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
import java.io.IOException;
import java.io.InputStream;

/**
 * Thin UI over DownloadService: the transfer itself lives in the foreground
 * service, so closing this screen never cancels the download. The screen polls
 * the service's published state, offers pause/resume, and installs the APK from
 * the phone's public Downloads folder once it is verified complete.
 */
public final class MainActivity extends Activity {
    private static final int REQUEST_NOTIFICATIONS = 7;
    private static final int REQUEST_STORAGE = 8;
    /** latest = installed build is equal to or newer than the channel; update =
     *  the channel has a higher versionCode; none = app not installed; unknown =
     *  metadata check did not finish or the network was unavailable. */
    private volatile String versionVerdict = "unknown";
    public static final String EXTRA_SELF_UPDATE = "self_update";
    private volatile boolean selfUpdateBusy = false;
    private volatile boolean installVerificationBusy = false;
    private boolean awaitingMainInstallerResult;
    private boolean awaitingSelfInstallerResult;
    private boolean awaitingSelfUpdatePermissionResult;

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
        clearPendingSelfUpdateIfInstalled();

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
        // downloader no longer postpones it). The release check below also
        // feeds its already-fetched snapshot to the notification checker.
        UpdateCheckReceiver.schedule(this);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
        }
        checkVersionsAsync();
        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_SELF_UPDATE, false)) {
            maybeStartSelfUpdate(getIntent());
        }
        render();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        maybeStartSelfUpdate(intent);
    }

    /**
     * One-tap self-update. The release metadata, downloaded bytes, APK identity,
     * monotonic versionCode and signing certificate are all checked before Installer opens.
     */
    private void maybeStartSelfUpdate(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_SELF_UPDATE, false)) return;
        if (getIntent() != null) getIntent().removeExtra(EXTRA_SELF_UPDATE);
        if (selfUpdateBusy) return;
        prefs.edit().putBoolean("pendingSelfUpdate", true).apply();
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            requestSelfUpdateInstallPermission("اسمح لهذا المنزّل بتثبيت التطبيقات من إعدادات أندرويد؛ "
                    + "سيُكمل التحقق والتنزيل عند عودتك.");
            return;
        }
        selfUpdateBusy = true;
        statusView.setText("جارٍ التحقق من تحديث المنزّل وتنزيله…");
        new Thread(() -> {
            File target = new File(getCacheDir(), VersionCheck.DOWNLOADER_APK_NAME);
            try {
                VersionCheck.ReleaseManifest release = VersionCheck.fetchReleaseManifest();
                VersionCheck.AssetInfo asset = release.downloader;
                int own = VersionCheck.ownVersionCode(this);
                if (own < 0) throw new IOException("تعذر قراءة رقم إصدار المنزّل المثبّت.");
                if (asset.versionCode <= own) {
                    prefs.edit().putBoolean("pendingSelfUpdate", false)
                            .putInt("pendingSelfUpdateTargetVersion", 0).apply();
                    handler.post(() -> {
                        selfUpdateBusy = false;
                        Intent currentIntent = getIntent();
                        if (currentIntent != null) currentIntent.removeExtra(EXTRA_SELF_UPDATE);
                        statusView.setText("منزّلك محدّث بأحدث إصدار (بناء " + own + ").");
                    });
                    return;
                }
                prefs.edit().putInt("pendingSelfUpdateTargetVersion", asset.versionCode).apply();

                VersionCheck.downloadAsset(asset, target);
                PackageInfo downloaded = ApkVerifier.verify(this, target,
                        VersionCheck.DOWNLOADER_PACKAGE, asset.versionCode, getPackageName());
                if (VersionCheck.versionCode(downloaded) <= own) {
                    throw new IOException("رقم APK لا يسمح بتحديث المنزّل المثبّت.");
                }

                // If the channel changed during the download, do not offer the older package.
                VersionCheck.ReleaseManifest current = VersionCheck.fetchReleaseManifest();
                if (!asset.sameBuild(current.downloader)) {
                    throw new IOException("نُشر تحديث أحدث أثناء التنزيل؛ افتح إشعار التحديث من جديد.");
                }
                handler.post(() -> installSelfUpdate(target));
            } catch (Exception error) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
                handler.post(() -> {
                    selfUpdateBusy = false;
                    statusView.setText("تعذّر التحقق من تحديث المنزّل أو تنزيله بأمان. "
                            + "تحقق من الاتصال وحاول مجددًا.");
                });
            }
        }, "sb-self-update").start();
    }

    private void requestSelfUpdateInstallPermission(String message) {
        awaitingSelfUpdatePermissionResult = true;
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            statusView.setText(message);
        } catch (Exception error) {
            awaitingSelfUpdatePermissionResult = false;
            statusView.setText("تعذر فتح إعدادات تثبيت التطبيقات. "
                    + "افتح إعدادات أندرويد واسمح بالتثبيت لهذا المنزّل.");
        }
    }

    private void installSelfUpdate(File apk) {
        selfUpdateBusy = false;
        if (!apk.isFile()) {
            statusView.setText("ملف تحديث المنزّل غير موجود. افتح إشعار التحديث وحاول مجددًا.");
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            requestSelfUpdateInstallPermission(
                    "اسمح لهذا المنزّل بتثبيت التطبيقات، ثم سيعيد التحقق من التحديث عند عودتك.");
            return;
        }
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", apk);
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(uri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            awaitingSelfInstallerResult = true;
            startActivity(install);
        } catch (Exception error) {
            awaitingSelfInstallerResult = false;
            statusView.setText("تعذّر فتح مُثبّت أندرويد لتحديث المنزّل. "
                    + "تحقق من إذن التثبيت ثم أعد المحاولة.");
        }
    }

    /**
     * Compare installed and published versionCodes off the UI thread. A build
     * equal to or newer than the channel is never replaced; otherwise the user
     * can fetch only the exact, SHA-256-pinned APK named by the release manifest.
     */
    private void checkVersionsAsync() {
        new Thread(() -> {
            String verdict = versionVerdict;
            try {
                VersionCheck.ReleaseManifest release = VersionCheck.fetchReleaseManifest();
                releaseTitle = release.title;
                UpdateCheckReceiver.checkRelease(getApplicationContext(), release);
                PackageInfo installed = VersionCheck.installedMainApp(this);
                if (installed == null) {
                    verdict = "none";
                } else if (VersionCheck.versionCode(installed) >= release.app.versionCode) {
                    // Never offer a channel APK that is the same build or a downgrade.
                    verdict = "latest";
                } else {
                    verdict = "update";
                }
            } catch (Exception ignored) {
                // A network/API outage leaves the version neutral; downloads still fail closed.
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
        if (awaitingMainInstallerResult) {
            awaitingMainInstallerResult = false;
            PackageInfo installed = VersionCheck.installedMainApp(this);
            int offeredVersion = prefs.getInt("completeVersionCode", 0);
            if (installed != null && offeredVersion > 0
                    && VersionCheck.versionCode(installed) >= offeredVersion) {
                versionVerdict = "latest";
            }
            checkVersionsAsync();
        }
        if (awaitingSelfInstallerResult) {
            awaitingSelfInstallerResult = false;
            clearPendingSelfUpdateIfInstalled();
        }
        if (awaitingSelfUpdatePermissionResult) {
            awaitingSelfUpdatePermissionResult = false;
            if (prefs != null && prefs.getBoolean("pendingSelfUpdate", false)
                    && (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())) {
                maybeStartSelfUpdate(new Intent().putExtra(EXTRA_SELF_UPDATE, true));
            }
        }
        handler.removeCallbacks(poll);
        handler.post(poll);
    }

    private void clearPendingSelfUpdateIfInstalled() {
        if (prefs == null || !prefs.getBoolean("pendingSelfUpdate", false)) return;
        int targetVersion = prefs.getInt("pendingSelfUpdateTargetVersion", 0);
        if (targetVersion > 0 && VersionCheck.ownVersionCode(this) >= targetVersion) {
            prefs.edit().putBoolean("pendingSelfUpdate", false)
                    .putInt("pendingSelfUpdateTargetVersion", 0).apply();
        }
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(poll);
        super.onPause();
    }

    private void onActionClicked() {
        if (selfUpdateBusy || installVerificationBusy) return;
        if (prefs.getBoolean("pendingSelfUpdate", false)
                || (getIntent() != null && getIntent().getBooleanExtra(EXTRA_SELF_UPDATE, false))) {
            maybeStartSelfUpdate(new Intent().putExtra(EXTRA_SELF_UPDATE, true));
            return;
        }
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
            return;
        }
        prefs.edit().putBoolean("userPaused", false).apply();
        DownloadService.start(this);
        render();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STORAGE) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startDownload();
            } else {
                statusView.setText("إذن التخزين مطلوب لحفظ APK في مجلد التنزيلات. "
                        + "اسمح به ثم حاول مجددًا.");
            }
        } else if (requestCode == REQUEST_NOTIFICATIONS && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            checkVersionsAsync();
        }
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
        clearCompletedMetadata();
        prefs.edit()
                .putString("status", "idle")
                .putLong("downloaded", 0)
                .putLong("total", 0)
                .putLong("speed", 0)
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

        if (selfUpdateBusy && !active) {
            statusView.setText("جارٍ التحقق من تحديث المنزّل وتنزيله بأمان…");
            actionButton.setText("جارٍ تحديث المنزّل…");
            actionButton.setEnabled(false);
            pauseButton.setVisibility(View.GONE);
            deleteButton.setVisibility(View.GONE);
            return;
        }
        if (prefs.getBoolean("pendingSelfUpdate", false) && !active) {
            statusView.setText("يوجد تحديث للمنزّل بانتظار التحقق أو التثبيت. "
                    + "اضغط متابعة لإعادة المحاولة، واسمح بالتثبيت إذا طلب أندرويد ذلك.");
            actionButton.setText("إكمال تحديث المنزّل");
            actionButton.setEnabled(true);
            pauseButton.setVisibility(View.GONE);
            deleteButton.setVisibility(View.GONE);
            return;
        }

        if ("latest".equals(versionVerdict) && !active) {
            progressBar.setProgress(1000);
            statusView.setText("إصدار ShadowBooks المثبّت مساوٍ لإصدار القناة أو أحدث منه؛ "
                    + "لن نعرض APK أقدم للتثبيت.");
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
            statusView.setText(installVerificationBusy
                    ? "جارٍ التحقق من بصمة GitHub وتوقيع APK ورقم الإصدار قبل فتح المُثبّت…"
                    : "تم تنزيل ملف ShadowBooks وحفظه في مجلد التنزيلات (Downloads). "
                            + "سيُعاد التحقق من البصمة والتوقيع والإصدار قبل فتح المُثبّت."
                            + (size > 0 ? "\nالحجم: " + DownloadService.formatSize(size) : ""));
            actionButton.setText(installVerificationBusy ? "جارٍ التحقق من الملف…" : "تثبيت التطبيق");
            actionButton.setEnabled(!installVerificationBusy);
            pauseButton.setVisibility(View.GONE);
            deleteButton.setVisibility(View.GONE);
            return;
        }
        if ("complete".equals(status)) {
            // Marked complete but the file was removed from Downloads afterwards.
            clearCompletedMetadata();
            prefs.edit().putString("status", "idle").apply();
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
        if (installVerificationBusy) return;
        if (!completeApkExists()) {
            clearCompletedMetadata();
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

        installVerificationBusy = true;
        actionButton.setEnabled(false);
        statusView.setText("جارٍ إعادة التحقق من الملف والإصدار والتوقيع قبل فتح المُثبّت…");
        String uriText = prefs.getString("completeUri", "");
        new Thread(() -> verifyDownloadedApkAndInstall(uriText),
                "sb-verify-main-apk").start();
    }

    private void verifyDownloadedApkAndInstall(String uriText) {
        try {
            String savedDigest = prefs.getString("completeSha256", "");
            long savedSize = prefs.getLong("completeSize", 0);
            int savedVersion = prefs.getInt("completeVersionCode", 0);
            boolean hasSavedMetadata = VersionCheck.isValidSha256(savedDigest)
                    && savedSize > 0 && savedVersion > 0;
            boolean savedApkVerified = hasSavedMetadata
                    && prefs.getBoolean("completeApkVerified", false);
            if (Build.VERSION.SDK_INT >= 29 && !savedApkVerified) {
                throw new StaleDownloadedApkException("هذا الملف حُفظ قبل التحقق من هوية APK وتوقيعه؛ "
                        + "أعد تنزيله من المنزّل قبل التثبيت.");
            }

            VersionCheck.ReleaseManifest release = null;
            try {
                release = VersionCheck.fetchReleaseManifest();
            } catch (IOException offline) {
                if (!savedApkVerified) {
                    throw new IOException("اتصل بالإنترنت أولًا للتحقق من هذا الملف القديم "
                            + "قبل تثبيته.", offline);
                }
            }

            final long expectedSize;
            final String expectedDigest;
            final int expectedVersion;
            if (release != null) {
                VersionCheck.AssetInfo current = release.app;
                if (hasSavedMetadata && (savedSize != current.size
                        || savedVersion != current.versionCode
                        || !savedDigest.equalsIgnoreCase(current.sha256))) {
                    throw new StaleDownloadedApkException("صدر إصدار أحدث منذ تنزيل هذا الملف.");
                }
                expectedSize = current.size;
                expectedDigest = current.sha256;
                expectedVersion = current.versionCode;
            } else {
                expectedSize = savedSize;
                expectedDigest = savedDigest;
                expectedVersion = savedVersion;
            }

            String actualDigest = hashCompletedApk(uriText, expectedSize);
            if (!expectedDigest.equalsIgnoreCase(actualDigest)) {
                throw new StaleDownloadedApkException(
                        "بصمة الملف المحفوظ لا تطابق بصمة GitHub؛ قد يكون الملف تغيّر أو تلف.");
            }

            // Older Android versions expose the Downloads file path, so verify its APK
            // package and signing certificate directly as well. On scoped-storage Android,
            // the service validated these before publishing; here the exact pinned bytes
            // are re-hashed without making another 120 MB copy.
            if (Build.VERSION.SDK_INT < 29) {
                try {
                    ApkVerifier.verify(this, DownloadService.publicApkFile(),
                            VersionCheck.MAIN_PACKAGE, expectedVersion, getPackageName());
                } catch (IOException invalidApk) {
                    throw new StaleDownloadedApkException(invalidApk.getMessage());
                }
            }

            PackageInfo installed = VersionCheck.installedMainApp(this);
            if (installed != null && VersionCheck.versionCode(installed) >= expectedVersion) {
                throw new StaleDownloadedApkException(
                        "هذا الملف ليس أحدث من ShadowBooks المثبّت؛ لن نسمح بتثبيت إصدار أقدم.");
            }

            // The release might change while the large file is being hashed.
            if (release != null) {
                try {
                    VersionCheck.ReleaseManifest latest = VersionCheck.fetchReleaseManifest();
                    if (!release.app.sameBuild(latest.app)) {
                        throw new StaleDownloadedApkException(
                                "صدر إصدار أحدث أثناء الفحص. أعد تنزيل التطبيق من المنزّل.");
                    }
                } catch (StaleDownloadedApkException stale) {
                    throw stale;
                } catch (IOException temporarilyOffline) {
                    // The file already matched the fresh GitHub digest fetched before hashing.
                }
            }

            prefs.edit()
                    .putString("completeSha256", expectedDigest)
                    .putLong("completeSize", expectedSize)
                    .putInt("completeVersionCode", expectedVersion)
                    .putBoolean("completeApkVerified", true)
                    .putLong("completeVerifiedAt", System.currentTimeMillis())
                    .apply();
            handler.post(() -> openVerifiedMainApk(uriText));
        } catch (StaleDownloadedApkException invalid) {
            handler.post(() -> invalidateCompletedDownload(invalid.getMessage()));
        } catch (Exception error) {
            handler.post(() -> {
                installVerificationBusy = false;
                actionButton.setEnabled(completeApkExists());
                statusView.setText(error.getMessage() == null
                        ? "تعذر التحقق من ملف ShadowBooks. أعد المحاولة بعد التحقق من الاتصال."
                        : error.getMessage());
            });
        }
    }

    private String hashCompletedApk(String uriText, long expectedSize) throws IOException {
        InputStream input;
        if (uriText != null && !uriText.isEmpty()) {
            input = getContentResolver().openInputStream(Uri.parse(uriText));
        } else {
            input = new FileInputStream(DownloadService.publicApkFile());
        }
        if (input == null) throw new IOException("تعذر فتح ملف ShadowBooks من مجلد التنزيلات.");

        java.security.MessageDigest digest = VersionCheck.newSha256();
        long copied = 0;
        try (InputStream source = input) {
            byte[] buffer = new byte[128 * 1024];
            int read;
            while ((read = source.read(buffer)) != -1) {
                copied += read;
                if (copied > expectedSize) {
                    throw new StaleDownloadedApkException("حجم الملف أكبر من الإصدار المنشور.");
                }
                digest.update(buffer, 0, read);
            }
        }
        if (copied != expectedSize) {
            throw new StaleDownloadedApkException("حجم الملف المحفوظ لا يطابق حجم GitHub.");
        }
        StringBuilder result = new StringBuilder(64);
        for (byte value : digest.digest()) {
            result.append(String.format(java.util.Locale.US, "%02x", value & 0xff));
        }
        return result.toString();
    }

    private void openVerifiedMainApk(String uriText) {
        installVerificationBusy = false;
        if (isFinishing()) return;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            statusView.setText("اسمح لهذا المنزّل بتثبيت التطبيقات، ثم اضغط «تثبيت التطبيق» مجددًا.");
            return;
        }
        Uri apkUri = uriText != null && !uriText.isEmpty()
                ? Uri.parse(uriText)
                : FileProvider.getUriForFile(this, getPackageName() + ".files",
                        DownloadService.publicApkFile());
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(apkUri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            awaitingMainInstallerResult = true;
            startActivity(install);
        } catch (Exception error) {
            awaitingMainInstallerResult = false;
            statusView.setText("تعذّر فتح مُثبّت أندرويد. أعد المحاولة بعد التحقق من إعدادات التثبيت.");
        }
    }

    private void invalidateCompletedDownload(String reason) {
        installVerificationBusy = false;
        if (reason == null || reason.trim().isEmpty()) {
            reason = "تعذر التحقق من ملف ShadowBooks؛ لن يُسمح بتثبيته.";
        }
        String uriText = prefs.getString("completeUri", "");
        if (uriText != null && !uriText.isEmpty()) {
            try {
                getContentResolver().delete(Uri.parse(uriText), null, null);
            } catch (Exception ignored) {
            }
        } else if (Build.VERSION.SDK_INT < 29) {
            //noinspection ResultOfMethodCallIgnored
            DownloadService.publicApkFile().delete();
        }
        clearCompletedMetadata();
        prefs.edit().putString("status", "error").putString("message", reason).apply();
        render();
        statusView.setText(reason + " اضغط تنزيل التطبيق لجلب النسخة الحالية والتحقق منها.");
    }

    private void clearCompletedMetadata() {
        prefs.edit()
                .putString("completeUri", "")
                .putString("completeSha256", "")
                .putLong("completeSize", 0)
                .putInt("completeVersionCode", 0)
                .putBoolean("completeApkVerified", false)
                .putLong("completeVerifiedAt", 0)
                .apply();
    }

    private static final class StaleDownloadedApkException extends IOException {
        StaleDownloadedApkException(String message) {
            super(message);
        }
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
