package com.shadowbooks.downloader;

import android.content.Context;
import android.content.pm.PackageInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The single, strict reader for the stable GitHub release channel. It never
 * guesses an asset by searching JSON text: tag, version line, exact asset name,
 * HTTPS URL, size and SHA-256 must all be present before a release is trusted.
 */
final class VersionCheck {
    static final String MAIN_PACKAGE = "com.shadowbooks";
    static final String DOWNLOADER_PACKAGE = "com.shadowbooks.downloader";
    static final String APP_APK_NAME = "ShadowBooks.apk";
    static final String DOWNLOADER_APK_NAME = "ShadowBooks-Downloader.apk";
    static final String RELEASE_TAG = "v1.0";

    private static final String REPOSITORY = "mhameed716/ShadowBooks";
    private static final String RELEASE_API_URL =
            "https://api.github.com/repos/" + REPOSITORY + "/releases/tags/" + RELEASE_TAG;
    private static final String RELEASE_DOWNLOAD_BASE =
            "https://github.com/" + REPOSITORY + "/releases/download/" + RELEASE_TAG + "/";
    private static final int MAX_RELEASE_JSON_BYTES = 1024 * 1024;
    private static final Pattern VERSION_LINE = Pattern.compile(
            "(?m)^SBVERSIONS[ \\t]+app=(\\d+)[ \\t]+downloader=(\\d+)(?:[ \\t]|$)");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");

    private VersionCheck() {
    }

    static ReleaseManifest fetchReleaseManifest() throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(RELEASE_API_URL).openConnection();
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(25_000);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "ShadowBooks-Downloader/3.0");
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("تعذر جلب معلومات إصدار ShadowBooks من GitHub (HTTP "
                        + code + ").");
            }
            byte[] response;
            try (InputStream input = connection.getInputStream()) {
                response = readLimited(input, MAX_RELEASE_JSON_BYTES);
            }
            return parseReleaseManifest(new String(response, StandardCharsets.UTF_8));
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** Package-private so the release contract can be tested without the network. */
    static ReleaseManifest parseReleaseManifest(String json) throws IOException {
        try {
            JSONObject release = new JSONObject(json);
            if (!RELEASE_TAG.equals(release.optString("tag_name", ""))) {
                throw new IOException("وسم إصدار ShadowBooks غير متوافق مع قناة التحديث.");
            }
            if (release.optBoolean("draft", true) || release.optBoolean("prerelease", true)) {
                throw new IOException("إصدار ShadowBooks غير منشور كإصدار ثابت.");
            }

            String body = release.optString("body", "");
            Matcher versions = VERSION_LINE.matcher(body);
            if (!versions.find()) {
                throw new IOException("بيانات إصدار ShadowBooks لا تحتوي أرقام الإصدارات الموثوقة.");
            }
            int appVersion = parsePositiveVersion(versions.group(1));
            int downloaderVersion = parsePositiveVersion(versions.group(2));

            JSONArray assets = release.optJSONArray("assets");
            if (assets == null) {
                throw new IOException("إصدار ShadowBooks لا يحتوي ملفات APK.");
            }
            AssetInfo app = findAsset(assets, APP_APK_NAME, appVersion);
            AssetInfo downloader = findAsset(assets, DOWNLOADER_APK_NAME, downloaderVersion);
            String title = release.optString("name", "").trim();
            if (title.isEmpty() || "null".equalsIgnoreCase(title)) {
                title = "ShadowBooks — بناء " + appVersion;
            }
            return new ReleaseManifest(title, app, downloader);
        } catch (JSONException | NumberFormatException invalid) {
            throw new IOException("تعذر قراءة بيانات إصدار ShadowBooks الموثوقة.", invalid);
        }
    }

    private static AssetInfo findAsset(JSONArray assets, String expectedName, int versionCode)
            throws IOException, JSONException {
        JSONObject found = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject candidate = assets.optJSONObject(i);
            if (candidate != null && expectedName.equals(candidate.optString("name", ""))) {
                if (found != null) {
                    throw new IOException("توجد نسخ مكررة من " + expectedName + " في الإصدار.");
                }
                found = candidate;
            }
        }
        if (found == null) {
            throw new IOException("ملف " + expectedName + " غير موجود في الإصدار الثابت.");
        }

        long size = found.optLong("size", -1L);
        if (size <= 0) {
            throw new IOException("حجم ملف " + expectedName + " غير صالح.");
        }
        String digest = found.optString("digest", "");
        if (!digest.startsWith("sha256:")) {
            throw new IOException("بصمة SHA-256 لملف " + expectedName + " غير منشورة.");
        }
        digest = digest.substring("sha256:".length());
        if (!isValidSha256(digest)) {
            throw new IOException("بصمة SHA-256 لملف " + expectedName + " غير صالحة.");
        }

        String expectedUrl = RELEASE_DOWNLOAD_BASE + expectedName;
        String browserUrl = found.optString("browser_download_url", "");
        if (!expectedUrl.equals(browserUrl)) {
            throw new IOException("رابط تنزيل " + expectedName + " لا يطابق قناة ShadowBooks.");
        }
        return new AssetInfo(expectedName, expectedUrl, size, digest.toLowerCase(Locale.US),
                versionCode);
    }

    private static int parsePositiveVersion(String value) throws IOException {
        try {
            int version = Integer.parseInt(value);
            if (version <= 0) throw new NumberFormatException("versionCode must be positive");
            return version;
        } catch (NumberFormatException invalid) {
            throw new IOException("رقم إصدار ShadowBooks غير صالح.", invalid);
        }
    }

    static boolean isValidSha256(String value) {
        return value != null && SHA256.matcher(value).matches();
    }

    static void downloadAsset(AssetInfo asset, File target) throws IOException {
        if (asset == null || target == null || asset.size <= 0
                || !isValidSha256(asset.sha256)
                || !asset.downloadUrl.equals(RELEASE_DOWNLOAD_BASE + asset.name)) {
            throw new IOException("بيانات ملف التحديث غير موثوقة.");
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
            throw new IOException("تعذر إنشاء مجلد مؤقت لتنزيل التحديث.");
        }
        File partial = new File(target.getParentFile(), target.getName() + ".download");
        //noinspection ResultOfMethodCallIgnored
        partial.delete();

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(asset.downloadUrl).openConnection();
            connection.setConnectTimeout(30_000);
            connection.setReadTimeout(60_000);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "ShadowBooks-Downloader/3.0");
            connection.setRequestProperty("Accept", "application/vnd.android.package-archive");
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("تعذر تنزيل ملف التحديث من GitHub (HTTP " + code + ").");
            }
            if (!isTrustedDownloadRedirect(connection.getURL())) {
                throw new IOException("حوّل GitHub تنزيل التحديث إلى مضيف غير موثوق.");
            }
            long responseSize = connection.getContentLengthLong();
            if (responseSize >= 0 && responseSize != asset.size) {
                throw new IOException("حجم ملف التحديث لا يطابق بيانات GitHub.");
            }

            MessageDigest digest = newSha256();
            long copied = 0;
            try (InputStream input = connection.getInputStream();
                 OutputStream output = new FileOutputStream(partial)) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    copied += count;
                    if (copied > asset.size) {
                        throw new IOException("حجم ملف التحديث أكبر من الحجم المنشور.");
                    }
                    output.write(buffer, 0, count);
                    digest.update(buffer, 0, count);
                }
                output.flush();
            }
            String actualDigest = toHex(digest.digest());
            if (copied != asset.size || !asset.sha256.equalsIgnoreCase(actualDigest)) {
                throw new IOException("لم يطابق ملف التحديث الحجم أو بصمة GitHub.");
            }
            if (target.exists() && !target.delete()) {
                throw new IOException("تعذر استبدال ملف التحديث المؤقت السابق.");
            }
            if (!partial.renameTo(target)) {
                throw new IOException("تعذر حفظ ملف التحديث بعد التحقق منه.");
            }
        } catch (IOException error) {
            //noinspection ResultOfMethodCallIgnored
            partial.delete();
            throw error;
        } catch (RuntimeException error) {
            //noinspection ResultOfMethodCallIgnored
            partial.delete();
            throw new IOException("تعذر حفظ ملف التحديث المؤقت بأمان.", error);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static boolean isTrustedDownloadRedirect(URL url) {
        if (url == null || !"https".equalsIgnoreCase(url.getProtocol())
                || url.getUserInfo() != null
                || (url.getPort() != -1 && url.getPort() != 443)) return false;
        String host = url.getHost().toLowerCase(Locale.US);
        return "github.com".equals(host) || host.endsWith(".githubusercontent.com");
    }

    static PackageInfo installedMainApp(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(MAIN_PACKAGE, 0);
        } catch (Exception error) {
            return null;
        }
    }

    static long versionCode(PackageInfo info) {
        if (info == null) return -1L;
        if (android.os.Build.VERSION.SDK_INT >= 28) return info.getLongVersionCode();
        return info.versionCode;
    }

    /** This downloader's own versionCode as installed on the phone. */
    static int ownVersionCode(Context context) {
        try {
            long version = versionCode(context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0));
            return version > Integer.MAX_VALUE || version < 0 ? -1 : (int) version;
        } catch (Exception error) {
            return -1;
        }
    }

    static String sha256Of(File file) throws IOException {
        MessageDigest digest = newSha256();
        try (InputStream input = new FileInputStream(file)) {
            byte[] chunk = new byte[64 * 1024];
            int read;
            while ((read = input.read(chunk)) != -1) digest.update(chunk, 0, read);
        }
        return toHex(digest.digest());
    }

    static MessageDigest newSha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("SHA-256 غير متاح على هذا الهاتف.", error);
        }
    }

    private static String toHex(byte[] hash) {
        StringBuilder out = new StringBuilder(hash.length * 2);
        for (byte value : hash) out.append(String.format(Locale.US, "%02x", value & 0xff));
        return out.toString();
    }

    private static byte[] readLimited(InputStream input, int limit) throws IOException {
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = stream.read(chunk)) != -1) {
                if (output.size() + read > limit) {
                    throw new IOException("استجابة GitHub أكبر من المتوقع.");
                }
                output.write(chunk, 0, read);
            }
            return output.toByteArray();
        }
    }

    static final class ReleaseManifest {
        final String title;
        final AssetInfo app;
        final AssetInfo downloader;

        ReleaseManifest(String title, AssetInfo app, AssetInfo downloader) {
            this.title = title;
            this.app = app;
            this.downloader = downloader;
        }
    }

    static final class AssetInfo {
        final String name;
        final String downloadUrl;
        final long size;
        final String sha256;
        final int versionCode;

        AssetInfo(String name, String downloadUrl, long size, String sha256, int versionCode) {
            this.name = name;
            this.downloadUrl = downloadUrl;
            this.size = size;
            this.sha256 = sha256;
            this.versionCode = versionCode;
        }

        boolean sameBuild(AssetInfo other) {
            return other != null && versionCode == other.versionCode && size == other.size
                    && sha256.equalsIgnoreCase(other.sha256);
        }
    }
}
