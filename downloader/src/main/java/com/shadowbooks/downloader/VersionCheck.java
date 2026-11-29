package com.shadowbooks.downloader;

import android.content.Context;
import android.content.pm.PackageInfo;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared version sense for the downloader: what is installed on this phone,
 * and what fingerprint (size + SHA-256) GitHub publishes for the release
 * asset on the Downloader channel. Comparing the bytes is the ground truth
 * two Android builds cannot fake: identical hash = the very same version.
 */
final class VersionCheck {
    static final String MAIN_PACKAGE = "com.shadowbooks";
    private static final String RELEASE_API_URL =
            "https://api.github.com/repos/mhameed716/ShadowBooks/releases/tags/v1.0";
    private static final String APK_NAME = "ShadowBooks.apk";

    private VersionCheck() {
    }

    static PackageInfo installedMainApp(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(MAIN_PACKAGE, 0);
        } catch (Exception error) {
            return null;
        }
    }

    /** SHA-256 (lower-case hex) GitHub lists for the release APK, or null. */
    static String fetchReleaseDigest() {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(RELEASE_API_URL).openConnection();
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(20_000);
            connection.setRequestProperty("User-Agent", "ShadowBooks-Downloader/2.0");
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            if (connection.getResponseCode() / 100 != 2) return null;
            String json;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int read;
                while ((read = input.read(chunk)) != -1) buffer.write(chunk, 0, read);
                json = buffer.toString(StandardCharsets.UTF_8.name());
            }
            int asset = json.indexOf("\"" + APK_NAME + "\"");
            String scope = asset >= 0
                    ? json.substring(asset, Math.min(json.length(), asset + 4096)) : json;
            Matcher matcher = Pattern
                    .compile("\"digest\"\\s*:\\s*\"sha256:([0-9a-fA-F]{64})\"")
                    .matcher(scope);
            return matcher.find() ? matcher.group(1) : null;
        } catch (Exception error) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /**
     * The release title the publish step stamps with the app version
     * (e.g. "ShadowBooks — بناء 13"), so the downloader can show the student
     * exactly which version it is about to download. Null when unreachable.
     */
    static String fetchReleaseTitle() {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(RELEASE_API_URL).openConnection();
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(20_000);
            connection.setRequestProperty("User-Agent", "ShadowBooks-Downloader/2.0");
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            if (connection.getResponseCode() / 100 != 2) return null;
            String json;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int read;
                while ((read = input.read(chunk)) != -1) buffer.write(chunk, 0, read);
                json = buffer.toString(StandardCharsets.UTF_8.name());
            }
            Matcher matcher = Pattern
                    .compile("\"name\"\\s*:\\s*\"([^\"]+)\"")
                    .matcher(json);
            return matcher.find() ? matcher.group(1) : null;
        } catch (Exception error) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /**
     * The Downloader's OWN latest published build number, read from the
     * machine-readable first line the publish step stamps into the release
     * notes ("SBVERSIONS app=N downloader=M"). -1 when unreachable.
     */
    static int fetchDownloaderVersion() {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(RELEASE_API_URL).openConnection();
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(20_000);
            connection.setRequestProperty("User-Agent", "ShadowBooks-Downloader/2.0");
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            if (connection.getResponseCode() / 100 != 2) return -1;
            String json;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int read;
                while ((read = input.read(chunk)) != -1) buffer.write(chunk, 0, read);
                json = buffer.toString(StandardCharsets.UTF_8.name());
            }
            Matcher matcher = Pattern.compile("downloader=(\\d+)").matcher(json);
            return matcher.find() ? Integer.parseInt(matcher.group(1)) : -1;
        } catch (Exception error) {
            return -1;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** This downloader's own versionCode as installed on the phone. */
    static int ownVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionCode;
        } catch (Exception error) {
            return -1;
        }
    }

    /** SHA-256 of the installed ShadowBooks APK bytes on this phone, or null. */
    static String installedDigest(PackageInfo installed) {
        try {
            if (installed == null || installed.applicationInfo == null
                    || installed.applicationInfo.sourceDir == null) {
                return null;
            }
            return sha256Of(new File(installed.applicationInfo.sourceDir));
        } catch (Exception error) {
            return null;
        }
    }

    static String sha256Of(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] chunk = new byte[64 * 1024];
            int read;
            while ((read = input.read(chunk)) != -1) digest.update(chunk, 0, read);
        }
        StringBuilder out = new StringBuilder();
        for (byte b : digest.digest()) out.append(String.format("%02x", b));
        return out.toString();
    }
}
