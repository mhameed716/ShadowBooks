package com.shadowbooks.downloader;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;

import java.io.File;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Validates the APK package, build number and signing identity before showing Android Installer. */
final class ApkVerifier {
    private ApkVerifier() {
    }

    static PackageInfo verify(Context context, File apk, String expectedPackage,
                              int expectedVersionCode, String trustedInstalledPackage)
            throws IOException {
        if (apk == null || !apk.isFile() || apk.length() <= 0) {
            throw new IOException("ملف APK غير موجود أو فارغ.");
        }
        PackageManager packageManager = context.getPackageManager();
        int flags = packageInfoFlags();
        final PackageInfo candidate;
        try {
            candidate = packageManager.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        } catch (RuntimeException parserError) {
            throw new IOException("تعذر تحليل APK للتحقق من هويته.", parserError);
        }
        if (candidate == null || candidate.applicationInfo == null) {
            throw new IOException("الملف المنزّل ليس حزمة Android APK صالحة.");
        }
        if (!expectedPackage.equals(candidate.packageName)) {
            throw new IOException("معرّف الحزمة داخل APK لا يطابق تطبيق ShadowBooks المطلوب.");
        }
        if ((candidate.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)
                != 0) {
            throw new IOException("الملف APK تجريبي قابل للتصحيح، لذلك لن يُثبّت.");
        }
        long actualVersion = VersionCheck.versionCode(candidate);
        if (actualVersion <= 0 || (expectedVersionCode > 0
                && actualVersion != expectedVersionCode)) {
            throw new IOException("رقم إصدار APK لا يطابق رقم الإصدار المنشور في GitHub.");
        }
        if (trustedInstalledPackage != null
                && !matchesInstalledSigner(packageManager, candidate, trustedInstalledPackage, flags)) {
            throw new IOException("توقيع APK لا يطابق توقيع المنزّل الرسمي؛ أُوقف التثبيت للحماية.");
        }
        return candidate;
    }

    private static int packageInfoFlags() {
        return Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
    }

    private static boolean matchesInstalledSigner(PackageManager packageManager,
                                                   PackageInfo candidate,
                                                   String trustedPackage,
                                                   int flags) throws IOException {
        final PackageInfo installed;
        try {
            installed = packageManager.getPackageInfo(trustedPackage, flags);
        } catch (PackageManager.NameNotFoundException | RuntimeException missing) {
            throw new IOException("تعذر قراءة توقيع المنزّل المثبّت للتحقق من APK.", missing);
        }

        Set<String> trustedCurrent = currentSignerDigests(installed);
        Set<String> candidateCurrent = currentSignerDigests(candidate);
        if (trustedCurrent.equals(candidateCurrent)) return true;

        // Allow a valid forward key rotation only when Android exposes a verified
        // single-signer lineage containing the currently installed certificate.
        if (Build.VERSION.SDK_INT >= 28 && installed.signingInfo != null
                && candidate.signingInfo != null
                && !installed.signingInfo.hasMultipleSigners()
                && !candidate.signingInfo.hasMultipleSigners()) {
            Set<String> candidateHistory = signatureDigests(
                    candidate.signingInfo.getSigningCertificateHistory());
            return candidateHistory.containsAll(trustedCurrent);
        }
        return false;
    }

    private static Set<String> currentSignerDigests(PackageInfo info) throws IOException {
        Signature[] signatures;
        if (Build.VERSION.SDK_INT >= 28) {
            SigningInfo signingInfo = info.signingInfo;
            if (signingInfo == null) throw new IOException("لا يحتوي APK على معلومات توقيع.");
            signatures = signingInfo.getApkContentsSigners();
        } else {
            signatures = info.signatures;
        }
        Set<String> digests = signatureDigests(signatures);
        if (digests.isEmpty()) throw new IOException("تعذر التحقق من شهادة توقيع APK.");
        return digests;
    }

    private static Set<String> signatureDigests(Signature[] signatures) throws IOException {
        Set<String> digests = new HashSet<>();
        if (signatures == null) return digests;
        for (Signature signature : signatures) {
            if (signature == null) continue;
            try {
                byte[] bytes = MessageDigest.getInstance("SHA-256")
                        .digest(signature.toByteArray());
                StringBuilder hex = new StringBuilder(bytes.length * 2);
                for (byte value : bytes) {
                    hex.append(String.format(Locale.US, "%02x", value & 0xff));
                }
                digests.add(hex.toString());
            } catch (NoSuchAlgorithmException error) {
                throw new IOException("SHA-256 غير متاح للتحقق من توقيع APK.", error);
            }
        }
        return digests;
    }
}
