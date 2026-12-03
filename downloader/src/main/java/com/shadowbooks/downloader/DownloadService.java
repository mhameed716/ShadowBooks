package com.shadowbooks.downloader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.MediaStore;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Foreground-service downloader for the ShadowBooks APK.
 *
 * Why a service: the download must survive the activity being closed, the screen
 * sleeping, the network dropping, and even the phone restarting. The file is fetched
 * with several parallel HTTP Range connections (each starting from the permanent
 * GitHub Release URL, so every chunk gets a fresh signed URL). Every connection owns
 * one segment of ShadowBooks.apk.part and its progress is persisted, so any stop —
 * pause, crash, reboot — resumes exactly where it left off instead of starting over.
 * When all segments finish, the file is verified against GitHub's size/SHA-256,
 * APK package/version, and the installed downloader's signing certificate before
 * it is published into public Downloads as ShadowBooks.apk.
 */
public final class DownloadService extends Service {
    public static final String ACTION_START = "com.shadowbooks.downloader.action.START";
    public static final String ACTION_PAUSE = "com.shadowbooks.downloader.action.PAUSE";

    static final String PREFS = "download_state";
    static final String APK_NAME = "ShadowBooks.apk";

    private static final String APP_DOWNLOAD_URL =
            "https://github.com/mhameed716/ShadowBooks/releases/download/v1.0/ShadowBooks.apk";
    private static final String PARTIAL_NAME = "ShadowBooks.apk.part";
    private static final String STATE_NAME = "ShadowBooks.apk.parts";

    private static final String CHANNEL_ID = "shadowbooks_download";
    private static final int NOTIFICATION_ID = 41;
    private static final int SEGMENT_COUNT = 8;
    private static final int CHUNK_SIZE = 1024 * 1024;
    private static final int MAX_CHUNK_ATTEMPTS = 6;

    private final ExecutorService controller = Executors.newSingleThreadExecutor();
    private final Set<HttpURLConnection> activeConnections = ConcurrentHashMap.newKeySet();

    private volatile boolean started;
    private volatile boolean stopRequested;
    private volatile boolean userPaused;
    private ExecutorService workers;
    private SegmentState currentState;
    private PowerManager.WakeLock wakeLock;
    private NotificationManager notifications;
    private SharedPreferences prefs;

    // Speed sampling.
    private long lastSampleAt;
    private long lastSampleBytes;
    private double speedBytesPerSecond;

    static void start(Context context) {
        Intent intent = new Intent(context, DownloadService.class).setAction(ACTION_START);
        ContextCompat.startForegroundService(context, intent);
    }

    static File downloadDir(Context context) {
        File directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        return directory != null ? directory : context.getFilesDir();
    }

    static File partFile(Context context) {
        return new File(downloadDir(context), PARTIAL_NAME);
    }

    static File stateFile(Context context) {
        return new File(downloadDir(context), STATE_NAME);
    }

    static File publicApkFile() {
        return new File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                APK_NAME);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        notifications = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "تنزيل ShadowBooks", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("تقدّم تنزيل تطبيق ShadowBooks");
            notifications.createNotificationChannel(channel);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_PAUSE.equals(action)) {
            pauseDownload();
            return START_NOT_STICKY;
        }
        // A null intent means the system restarted the sticky service after killing it:
        // fall through and resume whatever partial download is on disk.
        if (started) return START_STICKY;
        if (prefs.getBoolean("userPaused", false) && intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        started = true;
        stopRequested = false;
        userPaused = false;
        prefs.edit().putBoolean("userPaused", false).apply();
        startForeground(NOTIFICATION_ID, buildProgressNotification(
                "جارٍ الاتصال بـ GitHub...", 0, 0, true));
        controller.execute(this::runLoop);
        return START_STICKY;
    }

    private void pauseDownload() {
        userPaused = true;
        stopRequested = true;
        prefs.edit().putBoolean("userPaused", true).apply();
        disconnectActive();
        if (workers != null) workers.shutdownNow();
        if (!started) {
            writeStatus("paused", 0, 0, 0,
                    "التنزيل متوقف مؤقتًا. الجزء الذي تم تحميله محفوظ ويمكن استئنافه في أي وقت.");
            stopSelf();
        }
        // If started, runLoop notices stopRequested, persists state, and stops the service.
    }

    private void runLoop() {
        acquireWakeLock();
        int integrityRestarts = 0;
        try {
            while (!stopRequested) {
                try {
                    downloadAndPublish();
                    return; // Completed (status + final notification already posted).
                } catch (StopException stopped) {
                    break;
                } catch (ResetDownloadException reset) {
                    wipePartial();
                    if (++integrityRestarts > 1) {
                        finishWithError("لم يطابق الملف المنزّل بصمة GitHub مرتين متتاليتين. "
                                + "تحقق من اتصالك ثم أعد التنزيل.");
                        return;
                    }
                    // Loop restarts the download from scratch automatically.
                } catch (FatalDownloadException fatal) {
                    finishWithError(fatal.getMessage());
                    return;
                } catch (IOException network) {
                    if (stopRequested) break;
                    writeStatus("waiting", lastKnownDone(), lastKnownTotal(), 0,
                            "انقطع الاتصال أو توقفت الشبكة. الجزء المنزّل محفوظ، "
                                    + "وستُستأنف المحاولة تلقائيًا عند عودة الإنترنت...");
                    notifyProgress("بانتظار عودة الإنترنت لاستئناف التنزيل تلقائيًا...",
                            lastKnownDone(), lastKnownTotal());
                    if (!sleepBeforeRetry()) break;
                }
            }
            // Stopped (paused or destroyed): keep every downloaded byte for later.
            if (currentState != null) persistState(currentState);
            if (userPaused) {
                writeStatus("paused", lastKnownDone(), lastKnownTotal(), 0,
                        "التنزيل متوقف مؤقتًا. الجزء الذي تم تحميله محفوظ ويمكن استئنافه في أي وقت.");
                postFinalNotification("التنزيل متوقف مؤقتًا",
                        "اضغط لفتح المنزّل واستئناف التنزيل من حيث توقف.");
            }
        } finally {
            releaseWakeLock();
            stopForeground(STOP_FOREGROUND_DETACH);
            stopSelf();
        }
    }

    private void downloadAndPublish() throws IOException {
        ReleaseInfo info = resolveReleaseInfo();
        SegmentState state = prepareState(info);
        currentState = state;
        runWorkers(state);
        if (stopRequested) throw new StopException();

        writeStatus("verifying", info.size, info.size, 0,
                "اكتمل التنزيل؛ جارٍ التحقق من سلامة الملف...");
        notifyProgress("اكتمل التنزيل؛ جارٍ التحقق من سلامة الملف...", info.size, info.size);
        File part = partFile(this);
        if (part.length() != info.size) {
            throw new ResetDownloadException("حجم الملف لا يطابق حجم GitHub.");
        }
        String actual = sha256(part);
        if (!info.sha256.equalsIgnoreCase(actual)) {
            throw new ResetDownloadException("بصمة الملف لا تطابق بصمة GitHub.");
        }
        try {
            PackageInfo downloaded = ApkVerifier.verify(this, part, VersionCheck.MAIN_PACKAGE,
                    info.versionCode, getPackageName());
            PackageInfo installed = VersionCheck.installedMainApp(this);
            if (installed != null && VersionCheck.versionCode(downloaded)
                    <= VersionCheck.versionCode(installed)) {
                wipePartial();
                currentState = null;
                throw new FatalDownloadException("الملف المنشور ليس أحدث من ShadowBooks المثبّت؛ "
                        + "أُوقف التثبيت لمنع الرجوع إلى إصدار أقدم.");
            }
        } catch (FatalDownloadException fatal) {
            throw fatal;
        } catch (IOException invalidApk) {
            wipePartial();
            currentState = null;
            throw new FatalDownloadException("تعذر التحقق من هوية APK أو توقيعه. "
                    + "لم يُحفظ الملف: " + invalidApk.getMessage());
        }

        writeStatus("publishing", info.size, info.size, 0,
                "جارٍ حفظ ShadowBooks في مجلد التنزيلات على الهاتف...");
        notifyProgress("جارٍ حفظ التطبيق في مجلد التنزيلات...", info.size, info.size);
        String completeUri = publishToDownloads(part, info);
        boolean completionSaved = prefs.edit()
                .putString("status", "complete")
                .putLong("downloaded", info.size)
                .putLong("total", info.size)
                .putLong("speed", 0)
                .putString("completeUri", completeUri)
                .putString("completeSha256", info.sha256)
                .putLong("completeSize", info.size)
                .putInt("completeVersionCode", info.versionCode)
                .putBoolean("completeApkVerified", true)
                .putLong("completeVerifiedAt", System.currentTimeMillis())
                .putString("message", "تم تنزيل ShadowBooks والتحقق منه، وهو محفوظ الآن "
                        + "في مجلد التنزيلات (Downloads) باسم ShadowBooks.apk. اضغط «تثبيت التطبيق».")
                .putLong("heartbeat", System.currentTimeMillis())
                .commit();
        if (!completionSaved) {
            throw new FatalDownloadException("تعذر حفظ حالة اكتمال التنزيل. "
                    + "أعد فتح المنزّل للتحقق من الملف مجددًا.");
        }
        wipePartial();
        currentState = null;
        postFinalNotification("اكتمل تنزيل ShadowBooks",
                "التطبيق محفوظ في مجلد التنزيلات. اضغط هنا لتثبيته.");
    }

    /**
     * The current release API is mandatory for a new download. During a network outage,
     * only a partial that already saved a complete size and SHA-256 can be resumed offline.
     */
    private ReleaseInfo resolveReleaseInfo() throws IOException {
        try {
            return fetchReleaseInfo();
        } catch (IOException error) {
            SegmentState cached = readStateFile();
            if (cached != null && cached.size > 0
                    && VersionCheck.isValidSha256(cached.sha256)) {
                return new ReleaseInfo(cached.size, cached.sha256, cached.versionCode);
            }
            throw error;
        }
    }

    private SegmentState prepareState(ReleaseInfo info) throws IOException {
        if (info.size <= 0 || !VersionCheck.isValidSha256(info.sha256)) {
            throw new IOException("تعذر التحقق من الحجم وبصمة ملف ShadowBooks المنشور في GitHub.");
        }
        File directory = downloadDir(this);
        if (!directory.exists() && !directory.mkdirs() && !directory.exists()) {
            throw new FatalDownloadException("تعذر إنشاء مجلد التنزيل على الهاتف.");
        }
        File part = partFile(this);
        SegmentState existing = readStateFile();
        boolean sameFingerprint = existing != null
                && existing.size == info.size
                && existing.sha256 != null
                && existing.sha256.equalsIgnoreCase(info.sha256)
                && (existing.versionCode <= 0 || info.versionCode <= 0
                        || existing.versionCode == info.versionCode);
        boolean reusable = sameFingerprint && part.isFile();
        SegmentState state;
        if (reusable) {
            state = existing;
            if (info.versionCode > 0) state.versionCode = info.versionCode;
            state.clamp(part);
            if (part.length() != info.size) {
                try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                    raf.setLength(info.size);
                }
            }
            persistState(state);
        } else {
            // Fresh download, or the release fingerprint changed: never mix bytes
            // from two builds of the APK, and never resume a partial without SHA-256.
            wipePartial();
            state = SegmentState.create(info);
            try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                raf.setLength(info.size);
            }
            persistState(state);
        }
        long freeSpace = directory.getUsableSpace();
        long remaining = info.size - state.totalDone();
        long requiredSpace = remaining + info.size + 20L * 1024L * 1024L;
        if (freeSpace > 0 && freeSpace < requiredSpace) {
            throw new FatalDownloadException("لا توجد مساحة كافية لإكمال التنزيل وحفظ نسخة APK "
                    + "في مجلد Downloads. فرّغ مساحة إضافية على الهاتف ثم أعد المحاولة.");
        }
        return state;
    }

    private void runWorkers(SegmentState state) throws IOException {
        File part = partFile(this);
        writeStatus("running", state.totalDone(), state.size, 0,
                state.totalDone() > 0
                        ? "جارٍ استئناف التنزيل من الجزء المحفوظ..."
                        : "جارٍ تنزيل ShadowBooks بعدة اتصالات متوازية...");
        workers = Executors.newFixedThreadPool(Math.max(1, state.count()));
        try {
            Future<?>[] futures = new Future<?>[state.count()];
            for (int i = 0; i < state.count(); i++) {
                final int segment = i;
                futures[i] = workers.submit(() -> {
                    downloadSegment(state, segment, part);
                    return null;
                });
            }
            lastSampleAt = System.currentTimeMillis();
            lastSampleBytes = state.totalDone();
            speedBytesPerSecond = 0;
            long lastPersistAt = 0;
            boolean allDone = false;
            while (!allDone) {
                if (stopRequested) throw new StopException();
                allDone = true;
                for (Future<?> future : futures) {
                    if (!future.isDone()) { allDone = false; break; }
                }
                long now = System.currentTimeMillis();
                if (wakeLock == null || !wakeLock.isHeld()) acquireWakeLock();
                updateSpeed(state.totalDone(), now);
                writeStatus("running", state.totalDone(), state.size,
                        Math.round(speedBytesPerSecond), runningMessage(state));
                notifyProgress(runningMessage(state), state.totalDone(), state.size);
                if (now - lastPersistAt >= 2000) {
                    persistState(state);
                    lastPersistAt = now;
                }
                if (!allDone) {
                    try {
                        Thread.sleep(700);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new StopException();
                    }
                }
            }
            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new StopException();
                } catch (ExecutionException error) {
                    Throwable cause = error.getCause();
                    if (cause instanceof IOException) throw (IOException) cause;
                    throw new IOException(cause);
                }
            }
            persistState(state);
        } finally {
            workers.shutdownNow();
            workers = null;
        }
    }

    /**
     * Adaptive streaming engine. Every connection bites sub-ranges that grow
     * or shrink with the speed it actually measures (32 KB on a trickling
     * link, up to 2 MB on a fast one), and every byte is written to disk —
     * and counted — the moment it arrives. A dead connection therefore loses
     * nothing, and a slow one never looks frozen: the position of each
     * segment advances with every few kilobytes, at under 30 KB/s exactly
     * as smoothly (only more slowly) as at 1 MB/s or more. Only a total
     * stall — several attempts without a single new byte — is an error.
     */
    private void downloadSegment(SegmentState state, int segment, File part) throws IOException {
        long end = state.ends[segment];
        long position = state.done.get(segment);
        if (position > end + 1) position = state.starts[segment];
        long subrange = 128L * 1024L;
        int stalledAttempts = 0;
        IOException lastError = null;
        try (RandomAccessFile output = new RandomAccessFile(part, "rw")) {
            while (position <= end) {
                if (stopRequested || Thread.currentThread().isInterrupted()) {
                    throw new StopException();
                }
                long target = Math.min(end, position + subrange - 1L);
                long startedAt = System.currentTimeMillis();
                try {
                    streamRange(APP_DOWNLOAD_URL, position, target, output, state, segment);
                    position = state.done.get(segment);
                    stalledAttempts = 0;
                    long tookMs = System.currentTimeMillis() - startedAt;
                    if (tookMs < 4000L) {
                        subrange = Math.min(MAX_SUBRANGE, subrange * 2L);
                    } else if (tookMs > 20_000L) {
                        subrange = Math.max(MIN_SUBRANGE, subrange / 2L);
                    }
                } catch (ResetDownloadException | StopException error) {
                    throw error;
                } catch (IOException error) {
                    lastError = error;
                    long now = state.done.get(segment);
                    if (now > position) {
                        // Real bytes landed before the drop: keep going from
                        // the new position, only smaller bites for a while.
                        position = now;
                        stalledAttempts = 0;
                        subrange = Math.max(MIN_SUBRANGE, subrange / 2L);
                    } else {
                        stalledAttempts++;
                        if (stalledAttempts >= MAX_STALLED_ATTEMPTS) {
                            throw lastError;
                        }
                        sleepInterruptibly(Math.min(15_000L, stalledAttempts * 2_000L));
                        subrange = Math.max(MIN_SUBRANGE, subrange / 2L);
                    }
                }
            }
        }
    }

    private static final long MIN_SUBRANGE = 32L * 1024L;
    private static final long MAX_SUBRANGE = 2L * 1024L * 1024L;
    private static final int MAX_STALLED_ATTEMPTS = 12;

    /** Streams one byte range straight to disk, counting as it goes. */
    private void streamRange(String initialUrl, long start, long end,
                             RandomAccessFile output, SegmentState state, int segment)
            throws IOException {
        String currentUrl = initialUrl;
        long expected = end - start + 1L;
        if (expected <= 0) return;

        for (int redirect = 0; redirect < 7; redirect++) {
            HttpURLConnection connection = null;
            try {
                URL requestUrl = new URL(currentUrl);
                if (!VersionCheck.isTrustedDownloadRedirect(requestUrl)) {
                    throw new IOException("حوّل GitHub جزء التنزيل إلى مضيف غير موثوق.");
                }
                connection = (HttpURLConnection) requestUrl.openConnection();
                activeConnections.add(connection);
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(30_000);
                connection.setReadTimeout(60_000);
                connection.setRequestProperty("User-Agent", "ShadowBooks-Downloader/3.0");
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("Range", "bytes=" + start + "-" + end);

                int code = connection.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty()) {
                        throw new IOException("لم يرجع GitHub رابط تنزيل صالحًا.");
                    }
                    URL nextUrl = new URL(new URL(currentUrl), location);
                    if (!VersionCheck.isTrustedDownloadRedirect(nextUrl)) {
                        throw new IOException("رابط إعادة التوجيه ليس من مضيف GitHub موثوق.");
                    }
                    currentUrl = nextUrl.toString();
                    continue;
                }
                if (code == 416) {
                    // The recorded segment state no longer matches the server file:
                    // safest is a clean restart, handled by runLoop.
                    throw new ResetDownloadException("رفض الخادم استئناف هذا الجزء (416).");
                }
                if (code != 206) {
                    throw new IOException("لم يقبل خادم التنزيل طلب الجزء (HTTP " + code + ").");
                }
                String contentRange = connection.getHeaderField("Content-Range");
                String expectedPrefix = "bytes " + start + "-" + end + "/" + state.size;
                if (contentRange == null || !contentRange.equalsIgnoreCase(expectedPrefix)) {
                    throw new IOException("رجع جزء غير متوقع من خادم التنزيل.");
                }
                output.seek(start);
                try (InputStream input = new BufferedInputStream(connection.getInputStream())) {
                    byte[] buffer = new byte[32 * 1024];
                    long total = 0;
                    while (total < expected) {
                        if (stopRequested) throw new StopException();
                        int count = input.read(buffer, 0,
                                (int) Math.min(buffer.length, expected - total));
                        if (count < 0) break;
                        output.write(buffer, 0, count);
                        total += count;
                        state.done.set(segment, start + total);
                    }
                    if (total != expected) {
                        throw new IOException("انقطع تنزيل أحد الأجزاء قبل اكتماله.");
                    }
                    return;
                }
            } finally {
                if (connection != null) {
                    activeConnections.remove(connection);
                    connection.disconnect();
                }
            }
        }
        throw new IOException("حدثت عمليات إعادة توجيه كثيرة أثناء تنزيل أحد الأجزاء.");
    }

    /** Copy the verified file into the phone's public Downloads folder. */
    private String publishToDownloads(File part, ReleaseInfo info) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver resolver = getContentResolver();
            Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            // Replace only copies owned by this downloader. A same-named file
            // the student downloaded or copied manually must never be deleted.
            try (Cursor cursor = resolver.query(collection,
                    new String[]{MediaStore.Downloads._ID},
                    MediaStore.Downloads.DISPLAY_NAME + "=? AND "
                            + MediaStore.MediaColumns.OWNER_PACKAGE_NAME + "=?",
                    new String[]{APK_NAME, getPackageName()}, null)) {
                if (cursor != null) {
                    while (cursor.moveToNext()) {
                        long id = cursor.getLong(0);
                        try {
                            resolver.delete(ContentUrisCompat.withId(collection, id), null, null);
                        } catch (Exception ignored) {
                            // Not ours or already gone; insert below still succeeds.
                        }
                    }
                }
            } catch (Exception ignored) {
                // Query support varies; publishing below is what matters.
            }
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, APK_NAME);
            values.put(MediaStore.Downloads.MIME_TYPE,
                    "application/vnd.android.package-archive");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri uri = resolver.insert(collection, values);
            if (uri == null) {
                throw new FatalDownloadException("تعذر إنشاء ملف ShadowBooks في مجلد التنزيلات.");
            }
            try {
                String copiedHash;
                try (OutputStream output = resolver.openOutputStream(uri, "w")) {
                    if (output == null) {
                        throw new FatalDownloadException(
                                "تعذر الكتابة في مجلد التنزيلات على الهاتف.");
                    }
                    copiedHash = copyAndDigest(part, output);
                }
                if (!info.sha256.equalsIgnoreCase(copiedHash)) {
                    resolver.delete(uri, null, null);
                    throw new FatalDownloadException(
                            "حدث خطأ أثناء نسخ الملف إلى مجلد التنزيلات. أعد فتح المنزّل للمحاولة.");
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                if (resolver.update(uri, done, null, null) <= 0) {
                    throw new FatalDownloadException(
                            "تعذر إظهار APK في مجلد التنزيلات بعد حفظه.");
                }
                return uri.toString();
            } catch (FatalDownloadException fatal) {
                try {
                    resolver.delete(uri, null, null);
                } catch (Exception ignored) {
                }
                throw fatal;
            } catch (IOException | RuntimeException error) {
                try {
                    resolver.delete(uri, null, null);
                } catch (Exception ignored) {
                }
                throw new FatalDownloadException(
                        "تعذر حفظ الملف في مجلد التنزيلات: " + error.getMessage());
            }
        }
        File target = publicApkFile();
        File directory = target.getParentFile();
        if (directory != null && !directory.exists()
                && !directory.mkdirs() && !directory.exists()) {
            throw new FatalDownloadException("تعذر الوصول إلى مجلد التنزيلات على الهاتف.");
        }
        File temporary = new File(directory, "." + APK_NAME + ".tmp");
        File backup = new File(directory, "." + APK_NAME + ".previous");
        if (temporary.exists() && !temporary.delete()) {
            throw new FatalDownloadException("تعذر تنظيف ملف حفظ مؤقت سابق في Downloads.");
        }
        String copiedHash;
        try (OutputStream output = new FileOutputStream(temporary)) {
            copiedHash = copyAndDigest(part, output);
        } catch (IOException error) {
            //noinspection ResultOfMethodCallIgnored
            temporary.delete();
            throw new FatalDownloadException("تعذر حفظ الملف في مجلد التنزيلات. "
                    + "تأكد من منح إذن التخزين ثم أعد المحاولة.");
        }
        if (!info.sha256.equalsIgnoreCase(copiedHash)) {
            //noinspection ResultOfMethodCallIgnored
            temporary.delete();
            throw new FatalDownloadException(
                    "حدث خطأ أثناء نسخ الملف إلى مجلد التنزيلات. أعد فتح المنزّل للمحاولة.");
        }

        if (backup.exists() && !backup.delete()) {
            //noinspection ResultOfMethodCallIgnored
            temporary.delete();
            throw new FatalDownloadException("تعذر تجهيز نسخة APK السابقة للاستبدال.");
        }
        boolean backedUp = false;
        if (target.exists()) {
            if (!target.renameTo(backup)) {
                //noinspection ResultOfMethodCallIgnored
                temporary.delete();
                throw new FatalDownloadException("تعذر استبدال ملف ShadowBooks السابق في Downloads.");
            }
            backedUp = true;
        }
        if (!temporary.renameTo(target)) {
            if (backedUp) backup.renameTo(target);
            //noinspection ResultOfMethodCallIgnored
            temporary.delete();
            throw new FatalDownloadException("تعذر إكمال حفظ APK في مجلد التنزيلات.");
        }
        if (backedUp) {
            //noinspection ResultOfMethodCallIgnored
            backup.delete();
        }
        return "";
    }

    private ReleaseInfo fetchReleaseInfo() throws IOException {
        VersionCheck.AssetInfo asset = VersionCheck.fetchReleaseManifest().app;
        return new ReleaseInfo(asset.size, asset.sha256, asset.versionCode);
    }

    // ------------------------------------------------------------------ state file

    private SegmentState readStateFile() {
        File file = stateFile(this);
        if (!file.isFile()) return null;
        try (InputStream input = new FileInputStream(file)) {
            Properties properties = new Properties();
            properties.load(input);
            long size = Long.parseLong(properties.getProperty("size", "0"));
            int versionCode = Integer.parseInt(properties.getProperty("versionCode", "0"));
            int count = Integer.parseInt(properties.getProperty("count", "0"));
            if (size <= 0 || versionCode < 0 || count <= 0 || count > 64) return null;
            SegmentState state = new SegmentState(size,
                    emptyToNull(properties.getProperty("sha")), versionCode, count);
            for (int i = 0; i < count; i++) {
                state.starts[i] = Long.parseLong(properties.getProperty("start" + i, "0"));
                state.ends[i] = Long.parseLong(properties.getProperty("end" + i, "-1"));
                state.done.set(i, Long.parseLong(
                        properties.getProperty("done" + i, String.valueOf(state.starts[i]))));
            }
            return state;
        } catch (Exception invalid) {
            return null;
        }
    }

    private synchronized void persistState(SegmentState state) {
        try {
            Properties properties = new Properties();
            properties.setProperty("size", String.valueOf(state.size));
            properties.setProperty("sha", state.sha256 == null ? "" : state.sha256);
            properties.setProperty("versionCode", String.valueOf(state.versionCode));
            properties.setProperty("count", String.valueOf(state.count()));
            for (int i = 0; i < state.count(); i++) {
                properties.setProperty("start" + i, String.valueOf(state.starts[i]));
                properties.setProperty("end" + i, String.valueOf(state.ends[i]));
                properties.setProperty("done" + i, String.valueOf(state.done.get(i)));
            }
            File temp = new File(downloadDir(this), STATE_NAME + ".tmp");
            try (OutputStream output = new FileOutputStream(temp)) {
                properties.store(output, "ShadowBooks download segments");
            }
            if (!temp.renameTo(stateFile(this))) {
                try (OutputStream output = new FileOutputStream(stateFile(this))) {
                    properties.store(output, "ShadowBooks download segments");
                }
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        } catch (Exception ignored) {
            // A failed bookkeeping write must not kill the transfer; the next
            // periodic persist retries, and worst case a few megabytes re-download.
        }
    }

    private void wipePartial() {
        //noinspection ResultOfMethodCallIgnored
        partFile(this).delete();
        //noinspection ResultOfMethodCallIgnored
        stateFile(this).delete();
    }

    // ------------------------------------------------------------------ UI / status

    private void writeStatus(String status, long downloaded, long total,
                             long speed, String message) {
        prefs.edit()
                .putString("status", status)
                .putLong("downloaded", downloaded)
                .putLong("total", total)
                .putLong("speed", speed)
                .putString("message", message)
                .putLong("heartbeat", System.currentTimeMillis())
                .apply();
    }

    private String runningMessage(SegmentState state) {
        long done = state.totalDone();
        double percent = state.size > 0 ? done * 100.0 / state.size : 0.0;
        StringBuilder text = new StringBuilder("جارٍ تنزيل ShadowBooks بعدة اتصالات متوازية\n");
        text.append(formatSize(done)).append(" من ").append(formatSize(state.size));
        text.append(String.format(Locale.US, " (%.1f%%)", percent));
        if (speedBytesPerSecond > 1024) {
            text.append("\nالسرعة: ").append(formatSize(Math.round(speedBytesPerSecond)))
                    .append("/ث");
            long remaining = state.size - done;
            long etaSeconds = Math.round(remaining / speedBytesPerSecond);
            if (etaSeconds > 0) {
                text.append(" — تبقّى نحو ").append(formatDuration(etaSeconds));
            }
        }
        return text.toString();
    }

    private void updateSpeed(long doneBytes, long now) {
        long elapsed = now - lastSampleAt;
        if (elapsed >= 500) {
            double instant = (doneBytes - lastSampleBytes) * 1000.0 / elapsed;
            speedBytesPerSecond = speedBytesPerSecond <= 0
                    ? instant
                    : speedBytesPerSecond * 0.65 + instant * 0.35;
            lastSampleAt = now;
            lastSampleBytes = doneBytes;
        }
    }

    private Notification buildProgressNotification(String text, long done, long total,
                                                   boolean indeterminate) {
        int progress = total > 0 ? (int) Math.min(1000L, done * 1000L / total) : 0;
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("منزّل ShadowBooks")
                .setContentText(flatten(text))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setProgress(1000, progress, indeterminate)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppIntent());
        Intent pause = new Intent(this, DownloadService.class).setAction(ACTION_PAUSE);
        builder.addAction(android.R.drawable.ic_media_pause, "إيقاف مؤقت",
                PendingIntent.getService(this, 3, pause,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return builder.build();
    }

    private void notifyProgress(String text, long done, long total) {
        try {
            notifications.notify(NOTIFICATION_ID,
                    buildProgressNotification(text, done, total, total <= 0));
        } catch (Exception ignored) {
            // Notification permission can be denied; the transfer itself continues.
        }
    }

    private void postFinalNotification(String title, String text) {
        try {
            Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                    .setAutoCancel(true)
                    .setContentIntent(openAppIntent())
                    .build();
            notifications.notify(NOTIFICATION_ID, notification);
        } catch (Exception ignored) {
        }
    }

    private PendingIntent openAppIntent() {
        Intent intent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 4, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void finishWithError(String message) {
        writeStatus("error", lastKnownDone(), lastKnownTotal(), 0,
                "حدثت مشكلة في التنزيل: " + message
                        + "\nأي جزء تم تحميله محفوظ؛ أعد فتح المنزّل للاستئناف.");
        postFinalNotification("توقف تنزيل ShadowBooks",
                "اضغط لفتح المنزّل واستئناف التنزيل من حيث توقف.");
    }

    private long lastKnownDone() {
        return currentState != null ? currentState.totalDone()
                : prefs.getLong("downloaded", 0);
    }

    private long lastKnownTotal() {
        return currentState != null ? currentState.size : prefs.getLong("total", 0);
    }

    // ------------------------------------------------------------------ helpers

    private boolean sleepBeforeRetry() {
        long startedAt = System.currentTimeMillis();
        long deadline = startedAt + 30_000L;
        while (!stopRequested && System.currentTimeMillis() < deadline) {
            prefs.edit().putLong("heartbeat", System.currentTimeMillis()).apply();
            if (isNetworkAvailable()
                    && System.currentTimeMillis() - startedAt > 3000) return true;
            try {
                Thread.sleep(1000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !stopRequested;
    }

    private boolean isNetworkAvailable() {
        try {
            ConnectivityManager manager =
                    (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (manager == null) return false;
            Network network = manager.getActiveNetwork();
            if (network == null) return false;
            NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
            return capabilities != null
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception error) {
            return false;
        }
    }

    private void sleepInterruptibly(long millis) throws IOException {
        long remaining = millis;
        while (remaining > 0) {
            if (stopRequested) throw new StopException();
            long slice = Math.min(remaining, 250);
            try {
                Thread.sleep(slice);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new StopException();
            }
            remaining -= slice;
        }
    }

    private void disconnectActive() {
        for (HttpURLConnection connection : activeConnections) {
            try {
                connection.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    private void acquireWakeLock() {
        try {
            PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
            if (power == null) return;
            wakeLock = power.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "ShadowBooksDownloader:download");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(15 * 60 * 1000L);
        } catch (Exception ignored) {
            // The download still runs without the lock; it is only a keep-alive aid.
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {
        }
        wakeLock = null;
    }

    @Override
    public void onDestroy() {
        stopRequested = true;
        disconnectActive();
        if (workers != null) workers.shutdownNow();
        if (currentState != null) persistState(currentState);
        releaseWakeLock();
        controller.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static String copyAndDigest(File source, OutputStream output) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IOException(error);
        }
        try (InputStream input = new BufferedInputStream(new FileInputStream(source))) {
            byte[] buffer = new byte[256 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                output.write(buffer, 0, count);
                digest.update(buffer, 0, count);
            }
        }
        output.flush();
        return toHex(digest.digest());
    }

    private static String sha256(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IOException(error);
        }
        try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[256 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                digest.update(buffer, 0, count);
            }
        }
        return toHex(digest.digest());
    }

    private static String toHex(byte[] hash) {
        StringBuilder result = new StringBuilder(hash.length * 2);
        for (byte value : hash) result.append(String.format(Locale.US, "%02x", value & 0xff));
        return result.toString();
    }

    private static String emptyToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    private static String flatten(String text) {
        return text.replace('\n', ' ');
    }

    static String formatSize(long bytes) {
        if (bytes < 1024L) return bytes + " بايت";
        double megabytes = bytes / 1_048_576.0;
        if (megabytes < 1024.0) return String.format(Locale.US, "%.1f ميغابايت", megabytes);
        return String.format(Locale.US, "%.2f غيغابايت", megabytes / 1024.0);
    }

    private static String formatDuration(long seconds) {
        if (seconds < 90) return "أقل من دقيقتين";
        long minutes = (seconds + 59) / 60;
        if (minutes < 90) return minutes + " دقيقة";
        long hours = minutes / 60;
        long rest = minutes % 60;
        return rest == 0 ? hours + " ساعة" : hours + " ساعة و" + rest + " دقيقة";
    }

    /** Helper kept tiny so the service can build MediaStore item URIs on API 29+. */
    private static final class ContentUrisCompat {
        static Uri withId(Uri contentUri, long id) {
            return android.content.ContentUris.withAppendedId(contentUri, id);
        }
    }

    private static final class SegmentState {
        final long size;
        final String sha256;
        int versionCode;
        final long[] starts;
        final long[] ends;
        final AtomicLongArray done;

        SegmentState(long size, String sha256, int versionCode, int count) {
            this.size = size;
            this.sha256 = sha256;
            this.versionCode = versionCode;
            this.starts = new long[count];
            this.ends = new long[count];
            this.done = new AtomicLongArray(count);
        }

        static SegmentState create(ReleaseInfo info) {
            int count = (int) Math.max(1,
                    Math.min(SEGMENT_COUNT, (info.size + CHUNK_SIZE - 1) / CHUNK_SIZE));
            SegmentState state = new SegmentState(info.size, info.sha256, info.versionCode, count);
            long segmentLength = (info.size + count - 1) / count;
            for (int i = 0; i < count; i++) {
                state.starts[i] = i * segmentLength;
                state.ends[i] = Math.min(info.size - 1, state.starts[i] + segmentLength - 1);
                state.done.set(i, state.starts[i]);
            }
            return state;
        }

        int count() {
            return starts.length;
        }

        long totalDone() {
            long total = 0;
            for (int i = 0; i < count(); i++) {
                total += Math.max(0, done.get(i) - starts[i]);
            }
            return total;
        }

        void clamp(File part) {
            for (int i = 0; i < count(); i++) {
                long value = done.get(i);
                if (value < starts[i]) value = starts[i];
                if (value > ends[i] + 1) value = ends[i] + 1;
                done.set(i, value);
            }
        }
    }

    private static final class ReleaseInfo {
        final long size;
        final String sha256;
        final int versionCode;

        ReleaseInfo(long size, String sha256, int versionCode) {
            this.size = size;
            this.sha256 = sha256;
            this.versionCode = versionCode;
        }
    }

    /** The user (or shutdown) asked to stop: keep partial bytes, no error. */
    private static final class StopException extends IOException {
    }

    /** Partial bytes cannot be trusted (integrity/416): restart clean, automatically. */
    private static final class ResetDownloadException extends IOException {
        ResetDownloadException(String message) {
            super(message);
        }
    }

    /** Retrying will not help (space, Downloads access): tell the user and stop. */
    private static final class FatalDownloadException extends IOException {
        FatalDownloadException(String message) {
            super(message);
        }
    }
}
