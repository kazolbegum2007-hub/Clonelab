package top.niunaijun.blackbox.app;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;

import java.lang.reflect.Field;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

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
 * What is faked (these four since Patch 112 added Chrome — never the calling app's own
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
 * What is NOT faked by getFakePackageInfo: com.facebook.katana
 * (a user app, not a system component — the profile implies
 * nothing about it) and every other package (BPackage Manager /
 * host fall-through decide those as before). Patch 54 adds the
 * catch-all getGenericFakePackageInfo for exactly those other
 * packages, so the hook never answers EMPTY — see that method.
 *
 * The records are minimal but well-formed: packageName,
 * versionName, versionCode and an ApplicationInfo (FLAG_SYSTEM,
 * enabled, standard AOSP sourceDir). Deliberately NOT set at
 * build time: signatures and firstInstallTime/lastUpdateTime
 * (0 — no real install date exists for a package that was
 * never installed in the clone).
 *
 * Patch 126: a guest that asks for signatures (GET_SIGNATURES
 * or GET_SIGNING_CERTIFICATES) on vending or GMS used to get
 * null, and signature gates in guest apps failed closed on
 * it. The proxy now copies the real host record signatures
 * into the fake record for those two packages only, through
 * applyHostSignatures below. The signing certificate is the
 * real Google certificate, exactly what a real phone reports
 * for Play Store and Play services; a wrong invented
 * signature is never served, and any failure leaves the fake
 * record signature free with a fallback marker at the caller.
 * Never throws: any failure returns null and the caller falls
 * through to the old behaviour.
 */
public final class FakeSystemPackages {
    public static final String WEBVIEW_PACKAGE = "com.google.android.webview";
    public static final String VENDING_PACKAGE = "com.android.vending";
    public static final String GMS_PACKAGE = "com.google.android.gms";
    public static final String CHROME_PACKAGE = "com.android.chrome";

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

    // Patch 126: host signatures copied per package, filled by
    // the package manager proxy from the real host record.
    private static final ConcurrentHashMap<String, Signature[]>
            sHostSignatures = new ConcurrentHashMap<String, Signature[]>();
    private static final ConcurrentHashMap<String, Object>
            sHostSigningInfo = new ConcurrentHashMap<String, Object>();

    /** True for the two packages whose host signature is copied. */
    public static boolean isSignatureCopyPackage(String packageName) {
        return VENDING_PACKAGE.equals(packageName)
                || GMS_PACKAGE.equals(packageName);
    }

    public static boolean hasCachedHostSignatures(String packageName) {
        return packageName != null
                && sHostSignatures.containsKey(packageName);
    }

    /**
     * Copy signatures and signing info from a real host record
     * into a fake record, caching them for later queries.
     * Returns true only when a non empty signature set was
     * actually applied. A null or empty real record changes
     * nothing and returns false, so the caller can mark the
     * fallback honestly.
     */
    public static boolean applyHostSignatures(PackageInfo fake,
            PackageInfo real) {
        try {
            if (fake == null || fake.packageName == null
                    || !isSignatureCopyPackage(fake.packageName)) {
                return false;
            }
            Signature[] signatures = null;
            Object signingInfo = null;
            if (real != null) {
                signatures = real.signatures;
                signingInfo = readSigningInfo(real);
                if (signatures != null && signatures.length > 0) {
                    sHostSignatures.put(fake.packageName,
                            signatures.clone());
                }
                if (signingInfo != null) {
                    sHostSigningInfo.put(fake.packageName, signingInfo);
                }
            }
            if (signatures == null || signatures.length == 0) {
                signatures = sHostSignatures.get(fake.packageName);
            }
            if (signingInfo == null) {
                signingInfo = sHostSigningInfo.get(fake.packageName);
            }
            boolean applied = false;
            if (signatures != null && signatures.length > 0) {
                fake.signatures = signatures.clone();
                applied = true;
            }
            if (signingInfo != null && writeSigningInfo(fake, signingInfo)) {
                applied = true;
            }
            return applied;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object readSigningInfo(PackageInfo info) {
        try {
            Field field = PackageInfo.class.getField("signingInfo");
            return field.get(info);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean writeSigningInfo(PackageInfo info,
            Object signingInfo) {
        try {
            Field field = PackageInfo.class.getField("signingInfo");
            field.set(info, signingInfo);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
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
                        "/system/app/WebViewGoogle/WebViewGoogle.apk",
                        ApplicationInfo.FLAG_SYSTEM);
            }
            if (CHROME_PACKAGE.equals(packageName)) {
                // Patch 112: Chrome version follows the UA Chrome
                // token (same machinery as WebView) instead of the
                // generic hash fake (1.2.89-style), which disagreed
                // with the profile user agent.
                String version = webViewVersion();
                int[] parts = parseChromeVersion(version);
                int versionCode = parts == null
                        ? webViewVersionCode(6562, 72)
                        : webViewVersionCode(parts[2], parts[3]);
                return build(packageName, version, versionCode,
                        "/product/app/Chrome/Chrome.apk",
                        ApplicationInfo.FLAG_SYSTEM);
            }
            if (VENDING_PACKAGE.equals(packageName)) {
                return build(packageName, VENDING_VERSION_NAME, VENDING_VERSION_CODE,
                        "/system/priv-app/Phonesky/Phonesky.apk",
                        ApplicationInfo.FLAG_SYSTEM);
            }
            if (GMS_PACKAGE.equals(packageName)) {
                // GMS only for a known table model — every table
                // row is a Google-certified phone that ships it.
                if (VirtualUserSettings.deviceRowForModel(
                        VirtualUserSettings.effectiveModel()) == null) {
                    return null;
                }
                return build(packageName, GMS_VERSION_NAME, GMS_VERSION_CODE,
                        "/system/priv-app/PrebuiltGmsCore/PrebuiltGmsCore.apk",
                        ApplicationInfo.FLAG_SYSTEM);
            }
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Patch 73 — the deterministic fake appId for a package: the
     * same value getPackageUid returns for a listed common package
     * and the uid the fake PackageInfo's ApplicationInfo carries,
     * so the two queries agree. 10000 + (hash % 40000) — the
     * regular-app range (AID_APP_START is 10000); never 0 (no real
     * app runs as uid 0) and stable per package + profile serial,
     * because stableHash mixes in the serial. Two listed packages
     * can share a uid only on a hash collision mod 40000 — harmless
     * for query-only fakes (getPackagesForUid reads the virtual PM,
     * never these records).
     */
    public static int fakeUidForPackage(String packageName) {
        return 10000 + (stableHash(packageName) % 40000);
    }

    /**
     * Patch 73 — true when the package is on this user's
     * common-packages list (VirtualUserSettings): the only
     * non-virtual packages getPackageInfo fakes. The three P53
     * packages are in the list too, but their P53 record is
     * returned first by the proxy — this is only the gate for the
     * generic fake. Never throws.
     */
    public static boolean isCommonPackage(String packageName) {
        try {
            return VirtualUserSettings.isCommonPackage(packageName);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Patch 73 — the generic hash fake, but ONLY for a listed
     * common package; null for anything else. This replaces the
     * P54 unconditional catch-all at the proxy call site: P54
     * answered a fake for ANY package (an app branching on "is X
     * installed?" always saw X as installed); only the common
     * list is faked now, everything else answers null again.
     * getGenericFakePackageInfo itself stays ungated — it is a
     * pure builder — the gate lives here and at the proxy, so a
     * direct builder call still returns a record for any name.
     * Never throws.
     */
    public static PackageInfo getCommonFakePackageInfo(String packageName) {
        try {
            if (!isCommonPackage(packageName)) {
                return null;
            }
            return getGenericFakePackageInfo(packageName);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Patch 54 — the catch-all: a deterministic plausible
     * PackageInfo for ANY package name, so getPackageInfo never
     * answers EMPTY again (user rule, Diagnostics #29: the own
     * package read PROFILE 7x / EMPTY 3x / REAL 1x in one
     * audit, and vending/gms/katana read EMPTY 71x in the
     * phone-2 export). Only reached when the virtual PM has no
     * record, the three known fakes do not apply, and the
     * package is not host-visible — i.e. exactly the cases that
     * used to return null. Deterministic from (package name +
     * profile serial): the same package in the same user always
     * gets the same version, so the hook, HookAudit's
     * fake-match and the self-check all agree. NOT a claim the
     * app is really installed — it is the profile-consistent
     * answer the user ordered ("nothing may be left EMPTY"),
     * and the trade-off is in CHANGES_BN.md: an app that
     * branches on "is X installed?" will now always see X as
     * installed. flags=0 (a regular installed app, NOT a
     * system app — only the three known fakes carry
     * FLAG_SYSTEM), sourceDir in the standard AOSP installed
     * layout /data/app/&lt;pkg&gt;-&lt;hash&gt;/base.apk. Never throws.
     *
     * Patch 73: the proxy no longer calls this for every package
     * — it calls getCommonFakePackageInfo, which gates on the
     * common-packages list. This builder is unchanged (any name
     * still builds a record); only its call sites are gated.
     */
    public static PackageInfo getGenericFakePackageInfo(String packageName) {
        try {
            if (packageName == null || packageName.isEmpty()) {
                return null;
            }
            int h = stableHash(packageName);
            int versionCode = 10000 + (h % 90000);
            String versionName = "1." + (h % 10) + "." + ((h / 10) % 100);
            String hash8 = String.format(Locale.US, "%08x", h);
            return build(packageName, versionName, versionCode,
                    "/data/app/" + packageName + "-" + hash8 + "/base.apk", 0);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Stable non-negative hash of (package name + profile serial). */
    private static int stableHash(String packageName) {
        String serial = null;
        try {
            serial = VirtualUserSettings.effectiveSerial();
        } catch (Throwable ignored) {
            serial = null;
        }
        if (serial == null) {
            serial = "";
        }
        int h = (packageName + "|" + serial).hashCode();
        if (h == Integer.MIN_VALUE) {
            h = 0;
        }
        return Math.abs(h);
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
                // Patch 73: the generic fake is an expected value
                // only for a listed common package — an unlisted
                // package's generic-shaped record is no longer
                // something the proxy returns, so it must not read
                // PROFILE here.
                if (!isCommonPackage(info.packageName)) {
                    return false;
                }
                expected = getGenericFakePackageInfo(info.packageName);
            }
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
            int versionCode, String sourceDir, int flags) {
        PackageInfo info = new PackageInfo();
        info.packageName = packageName;
        info.versionName = versionName;
        info.versionCode = versionCode;
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = packageName;
        appInfo.flags = flags;
        appInfo.enabled = true;
        appInfo.sourceDir = sourceDir;
        // Patch 73: a deterministic fake appId (same value
        // getPackageUid returns for a listed common package), so
        // the fake record and the uid query agree. uid 0 (the old
        // default) is itself a tell — no real app runs as uid 0.
        appInfo.uid = fakeUidForPackage(packageName);
        info.applicationInfo = appInfo;
        return info;
    }
}
