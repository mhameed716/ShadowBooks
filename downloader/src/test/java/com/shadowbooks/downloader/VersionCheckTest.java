package com.shadowbooks.downloader;

import org.junit.Test;

import java.io.IOException;
import java.net.URL;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class VersionCheckTest {
    private static final String APP_DIGEST = repeat('a', 64);
    private static final String DOWNLOADER_DIGEST = repeat('B', 64);

    @Test
    public void parsesExactStableChannelAssetsAndVersions() throws Exception {
        VersionCheck.ReleaseManifest release = VersionCheck.parseReleaseManifest(validRelease());

        assertEquals("ShadowBooks — بناء 23", release.title);
        assertEquals(23, release.app.versionCode);
        assertEquals(9, release.downloader.versionCode);
        assertEquals(121_000_000L, release.app.size);
        assertEquals(APP_DIGEST, release.app.sha256);
        assertEquals(DOWNLOADER_DIGEST.toLowerCase(), release.downloader.sha256);
    }

    @Test
    public void rejectsMissingFingerprintInsteadOfTrustingSizeAlone() {
        String json = validRelease().replace("\"digest\":\"sha256:" + APP_DIGEST + "\",", "");
        assertThrows(IOException.class, () -> VersionCheck.parseReleaseManifest(json));
    }

    @Test
    public void rejectsWrongTagMalformedVersionsAndUnpublishedReleases() {
        assertThrows(IOException.class, () -> VersionCheck.parseReleaseManifest(
                validRelease().replace("\"tag_name\":\"v1.0\"", "\"tag_name\":\"v2.0\"")));
        assertThrows(IOException.class, () -> VersionCheck.parseReleaseManifest(
                validRelease().replace("SBVERSIONS app=23 downloader=9", "app=23 downloader=9")));
        assertThrows(IOException.class, () -> VersionCheck.parseReleaseManifest(
                validRelease().replace("\"draft\":false", "\"draft\":true")));
        assertThrows(IOException.class, () -> VersionCheck.parseReleaseManifest(
                validRelease().replace("app=23 downloader=9", "app=0 downloader=9")));
    }

    @Test
    public void rejectsUntrustedAssetUrlAndDuplicateAssetName() {
        assertThrows(IOException.class, () -> VersionCheck.parseReleaseManifest(
                validRelease().replace("https://github.com/mhameed716/ShadowBooks/releases/download/v1.0/ShadowBooks.apk",
                        "https://example.invalid/ShadowBooks.apk")));
        String duplicate = validRelease().replace(
                "\"name\":\"ShadowBooks-Downloader.apk\"",
                "\"name\":\"ShadowBooks.apk\"");
        assertThrows(IOException.class, () -> VersionCheck.parseReleaseManifest(duplicate));
    }

    @Test
    public void sameBuildRequiresVersionSizeAndDigest() throws Exception {
        VersionCheck.ReleaseManifest first = VersionCheck.parseReleaseManifest(validRelease());
        VersionCheck.ReleaseManifest same = VersionCheck.parseReleaseManifest(validRelease());
        assertTrue(first.app.sameBuild(same.app));

        VersionCheck.ReleaseManifest changedSize = VersionCheck.parseReleaseManifest(
                validRelease().replace("121000000", "121000001"));
        assertFalse(first.app.sameBuild(changedSize.app));

        VersionCheck.ReleaseManifest changedDigest = VersionCheck.parseReleaseManifest(
                validRelease().replace(APP_DIGEST, repeat('c', 64)));
        assertFalse(first.app.sameBuild(changedDigest.app));

        VersionCheck.ReleaseManifest changedVersion = VersionCheck.parseReleaseManifest(
                validRelease().replace("app=23 downloader=9", "app=24 downloader=9"));
        assertFalse(first.app.sameBuild(changedVersion.app));
    }

    @Test
    public void onlyGithubOverHttpsIsAcceptedForDownloadRedirects() throws Exception {
        assertTrue(VersionCheck.isTrustedDownloadRedirect(
                new URL("https://github.com/mhameed716/ShadowBooks/releases/download/v1.0/a.apk")));
        assertTrue(VersionCheck.isTrustedDownloadRedirect(
                new URL("https://release-assets.githubusercontent.com/download/a.apk")));
        assertFalse(VersionCheck.isTrustedDownloadRedirect(
                new URL("http://github.com/mhameed716/ShadowBooks/a.apk")));
        assertFalse(VersionCheck.isTrustedDownloadRedirect(
                new URL("https://github.com.example.invalid/a.apk")));
        assertFalse(VersionCheck.isTrustedDownloadRedirect(
                new URL("https://githubusercontent.com.example.invalid/a.apk")));
        assertFalse(VersionCheck.isTrustedDownloadRedirect(
                new URL("https://github.com:444/a.apk")));
    }

    private static String validRelease() {
        return "{"
                + "\"tag_name\":\"v1.0\","
                + "\"name\":\"ShadowBooks — بناء 23\","
                + "\"draft\":false,\"prerelease\":false,"
                + "\"body\":\"SBVERSIONS app=23 downloader=9 Recommended install\","
                + "\"assets\":["
                + "{\"name\":\"ShadowBooks.apk\",\"size\":121000000,"
                + "\"digest\":\"sha256:" + APP_DIGEST + "\","
                + "\"browser_download_url\":\"https://github.com/mhameed716/ShadowBooks/releases/download/v1.0/ShadowBooks.apk\"},"
                + "{\"name\":\"ShadowBooks-Downloader.apk\",\"size\":1700000,"
                + "\"digest\":\"sha256:" + DOWNLOADER_DIGEST + "\","
                + "\"browser_download_url\":\"https://github.com/mhameed716/ShadowBooks/releases/download/v1.0/ShadowBooks-Downloader.apk\"}"
                + "]}";
    }

    private static String repeat(char value, int count) {
        StringBuilder result = new StringBuilder(count);
        for (int i = 0; i < count; i++) result.append(value);
        return result.toString();
    }
}
