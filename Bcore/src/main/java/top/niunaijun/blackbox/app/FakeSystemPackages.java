package top.niunaijun.blackbox.app;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;

/**
 * Patch 53: faked PackageInfo records for the system packages a
 * profile implies — so getPackageInfo agrees with the rest of
 * the profile instead of leaking the host or answering EMPTY.
 *
 * Why: the second-phone Diagnostics export showed three
 * inconsistencies in one window:
 * - com.google.android.webview read REAL (the host's real
 *   WebView version, which does not match the profile's WebView
 *   user agent);
 * - com.android.vending / com.google.android.gms read EMPTY
 *   (null), yet the profile claims installer=com.android.vending
 *   — an app that checks "is Play Store installed?" gets a
 *   different answer from the installer name;
 * - com.facebook.katana read EMPTY (correct — see below).
 *
 * What is faked (only these three — never the calling app's own
 * package, which is never one of these names):
 * - com.google.android.webview — always. VersionName is the
 *   Chrome version parsed out of the profile's own WebView user
 *   agent (effectiveUserAgent), so the PackageInfo and the UA
 *   can never disagree; versionCode follows the verified
 *   Chromium formula (see webViewVersionCode).
 * - com.android.vending — always (the installer hook returns
 *   this unconditionally, so the profile always implies it).
 *   A real Play Store release, verified against APKMirror:
 *   43.9.17-23 [0] [PR] 700738295, versionCode 84391700.
 * - com.google.android.gms — only when the effective model is
 *   a DEVICE_TABLE row (all six rows are Google-certified
 *   phones that ship GMS). A hand-typed model outside the
 *   table gets NO GMS fake (null, as today) — the profile does
 *   not imply GMS for an unknown device. A real GMS release,
 *   verified against apk.now: 24.20.13 (040400-633713831),
 *   versionCode 242013013.
 *
 * What is NOT faked: com.facebook.katana (a user app, not a
 * system component — the profile implies nothing about it, so
 * it stays EMPTY as today) and every other package (BPackage
 * Manager / host fall-through decide those as before).
 *
 * The records are minimal but well-formed: packageName,
 * versionName, versionCode and an ApplicationInfo (FLAG_SYSTEM,
 * enabled, standard AOSP sourceDir). Deliberately NOT set:
 * signatures (null — a fake signature would be worse than
 * none; HookAudit compares signatures only when both sides
 * have them) and firstInstallTime/lastUpdateTime (0 — no real
 * install date exists for a package that was never installed
 * in the clone). Never throws: any failure returns null and
 * the caller falls through to the old behaviour.
 */
public final class FakeSystemPackages {
    public static final String WEBVIEW_PACKAGE = "com.google.android.webview";
    public static final String VENDING_PACKAGE = "com.android.vending";
    public static final String GMS_PACKAGE = "com.google.android.gms";

    /** Fallback WebView version when the UA cannot be parsed (a real WebView release). */
    private static final String FALLBACK_WEBVIEW_VERSION = "124.0.6562.72";

    /** Real Play Store release (APKMirror-verified): versionName + versionCode. */
    private static final String VENDING_VERSION_NAME = "43.9.17-23 [0] [PR] 700738295";
    private static final int VENDING_VERSION_CODE = 84391700;

    /** Real Play services release (apk.now-verified): versionName + versionCode. */
    private static final String GMS_VERSION_NAME = "24.20.13 (040400-633713831)";
    private static final int GMS_VERSION_CODE = 242013013;

    private FakeSystemPackages() {
    }

    /**
     * The faked PackageInfo for a package name, or null when the
     * profile implies nothing about it (unknown package, or GMS
     * for a model outside the device table). Callers fall through
     * to the old behaviour on null.
     */
    public static PackageInfo getFakePackageInfo(String packageName) {
        try {
            if (packageName == null) {
                return null;
            }
            if (WEBVIEW_PACKAGE.equals(packageName)) {
                String version = webViewVersion();
                int[] parts = parseChromeVersion(version);
                int versionCode = parts == null
                        ? webViewVersionCode(6562, 72)
                        : webViewVersionCode(parts[2], parts[3]);
                return build(packageName, version, versionCode,
                        "/system/app/WebViewGoogle/WebViewGoogle.apk");
            }
            if (VENDING_PACKAGE.equals(packageName)) {
                return build(packageName, VENDING_VERSION_NAME, VENDING_VERSION_CODE,
                        "/system/priv-app/Phonesky/Phonesky.apk");
            }
            if (GMS_PACKAGE.equals(packageName)) {
                // GMS only for a known table model — every table
                // row is a Google-certified phone that ships it.
                if (VirtualUserSettings.deviceRowForModel(
                        VirtualUserSettings.effectiveModel()) == null) {
                    return null;
                }
                return build(packageName, GMS_VERSION_NAME, GMS_VERSION_CODE,
                        "/system/priv-app/PrebuiltGmsCore/PrebuiltGmsCore.apk");
            }
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * True when a PackageInfo is exactly the fake this class
     * builds for its package (name + versionName + versionCode).
     * HookAudit uses it: the faked system packages have no
     * virtual-PM record, so the fake itself is the expected
     * value and a match reads PROFILE, not REAL.
     */
    public static boolean isFakePackageVersion(PackageInfo info) {
        try {
            if (info == null || info.packageName == null) {
                return false;
            }
            PackageInfo expected = getFakePackageInfo(info.packageName);
            if (expected == null) {
                return false;
            }
            return expected.versionName != null
                    && expected.versionName.equals(info.versionName)
                    && expected.versionCode == info.versionCode;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * The WebView version the profile's user agent names
     * ("Chrome/A.B.C.D" inside effectiveUserAgent), or the
     * fallback release when the UA has no parseable Chrome
     * token (e.g. a hand-typed UA). The UA builder always
     * emits "Chrome/<major>.0.<build>.<patch>", so the parse
     * succeeds for every generated profile.
     */
    public static String webViewVersion() {
        try {
            String ua = VirtualUserSettings.effectiveUserAgent();
            if (ua != null) {
                int start = ua.indexOf("Chrome/");
                if (start >= 0) {
                    int end = ua.indexOf(' ', start);
                    String version = end < 0
                            ? ua.substring(start + "Chrome/".length())
                            : ua.substring(start + "Chrome/".length(), end);
                    if (parseChromeVersion(version) != null) {
                        return version;
                    }
                }
            }
        } catch (Throwable ignored) {
            // Fall through to the fallback below.
        }
        return FALLBACK_WEBVIEW_VERSION;
    }

    /** Parses "A.B.C.D" into four ints, or null when the shape is wrong. */
    private static int[] parseChromeVersion(String version) {
        try {
            if (version == null) {
                return null;
            }
            String[] parts = version.split("\\.");
            if (parts.length != 4) {
                return null;
            }
            int[] out = new int[4];
            for (int i = 0; i < 4; i++) {
                out[i] = Integer.parseInt(parts[i]);
                if (out[i] < 0) {
                    return null;
                }
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Chromium's versionCode formula, verified against APKMirror
     * listings (e.g. 144.0.7559.21 -&gt; 755902113 / 755902110;
     * 142.0.7444.174 -&gt; 744417430; 105.0.5195.124 -&gt;
     * 519512400; 124.0.6367.37 -&gt; 636703733): versionCode =
     * build * 100000 + patch * 100 + variant, where variant is
     * a small ABI/API suffix (10-40 in the listings). The major
     * and minor numbers are NOT in the code. Variant 30 is the
     * documented plausible constant for an arm64 phone build —
     * the exact variant for the host's WebView build is not
     * knowable from the UA alone (NOT_DONE.md Patch 53).
     */
    public static int webViewVersionCode(int build, int patch) {
        return build * 100000 + patch * 100 + 30;
    }

    private static PackageInfo build(String packageName, String versionName,
            int versionCode, String sourceDir) {
        PackageInfo info = new PackageInfo();
        info.packageName = packageName;
        info.versionName = versionName;
        info.versionCode = versionCode;
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = packageName;
        appInfo.flags = ApplicationInfo.FLAG_SYSTEM;
        appInfo.enabled = true;
        appInfo.sourceDir = sourceDir;
        info.applicationInfo = appInfo;
        return info;
    }
}
