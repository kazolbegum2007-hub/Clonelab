package top.niunaijun.blackbox.app;

import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;

import java.util.List;

import black.android.content.pm.BRApplicationInfoL;
import black.android.content.pm.BRApplicationInfoN;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;

/**
 * Patch 122 (Item 1): hide the host package name
 * ("com.clonelab.app") and the "blackbox" segment in storage
 * paths a clone app can READ from ApplicationInfo records.
 *
 * Patch 72 already rewrites the ten singular Context path
 * getters to /data/user/&lt;hostUid&gt;/&lt;pkg&gt;/... and backs
 * that fake prefix with the IOCore redirect (Java trie + native
 * rule), the java.io.File native-method swap and the SQLite
 * openDatabase rewrite. The remaining presentation channel was
 * the ApplicationInfo FIELD set: PackageManagerCompat sets
 * dataDir / deviceProtectedDataDir to the real blackbox tree
 * (.../com.clonelab.app/blackbox/data/user/...), and a clone
 * reading getApplicationInfo().dataDir, or the record returned
 * by PackageManager.getApplicationInfo / getPackageInfo /
 * getInstalledApplications / getInstalledPackages, or
 * activityInfo.applicationInfo, saw the host name verbatim.
 *
 * Safety gate — every rewritten value is backed by an existing
 * or Patch 122 redirect, so opening the presented path still
 * reaches the real file:
 * - dataDir -&gt; /data/user/&lt;hostUid&gt;/&lt;pkg&gt;
 *   (Patch 72 IOCore rule + File swap + SQLite rewrite).
 * - deviceProtectedDataDir -&gt;
 *   /data/user_de/&lt;hostUid&gt;/&lt;pkg&gt; (Patch 122 IOCore
 *   rule in enableRedirect + the Patch 72 File swap, extended
 *   to the user_de prefix in BActivityThread).
 * - sourceDir / publicSourceDir / splitSourceDirs: rewritten
 *   ONLY when they point into the blackbox app dir
 *   (storage-installed clones), to /data/app/&lt;pkg&gt;/...
 *   (Patch 122 IOCore rule "/data/app/&lt;pkg&gt;/" -&gt; real
 *   app dir + File swap extended to /data/app/). A
 *   system-installed clone's sourceDir is already the clean
 *   host /data/app/~~... path and is left untouched.
 * - Hidden credential/device-encrypted data dirs follow the
 *   two data dirs above; scanSourceDir/scanPublicSourceDir
 *   (copied from the HOST record by PackageManagerCompat, so
 *   they name the host package) follow the rewritten
 *   sourceDir. Best-effort reflection, each field guarded.
 *
 * Deliberately NOT rewritten (would break real IO, documented
 * in PATCH122_DELIVERY_NOTE.md): nativeLibraryDir /
 * secondaryNativeLibraryDir when they point into the blackbox
 * lib dir — there is no consistent redirect backing for a
 * fake lib path (the Java trie resolves the shortest prefix,
 * so /data/user/&lt;uid&gt;/&lt;pkg&gt;/lib would land in
 * dataDir/lib while the native rule lands in the real lib
 * dir; File.exists would disagree with dlopen). When the host
 * lib dir is used the value is already clean.
 *
 * Scope: only the clone's OWN package record is rewritten.
 * Other virtual packages in an installed list keep their real
 * paths (no redirect backs a fake path for them in this
 * process, and presenting one could send IO at the host's
 * real data dir for that package). The framework's own
 * LoadedApk ApplicationInfo instance is NEVER mutated:
 * Context.getApplicationInfo() is answered with a cached
 * copy (hideCopy), and PackageManager query results are
 * fresh binder copies owned by the caller (hideInPlace).
 * Every entry point is fail-open and never throws.
 */
public final class Patch122PathHide {

    private static volatile boolean sPmRecorded = false;

    // Redirect-backing gate, set by
    // BActivityThread.installPatch72DataPathHooks only after its
    // probes prove the IOCore rules exist in this process.
    // Until then (framework bind, or a failed probe) records
    // pass through unrewritten: presenting a fake path without
    // its redirect would break real file IO, which is worse
    // than the leak. One flag per path family so a missing
    // DE/app rule disables only that family.
    private static volatile boolean sDataBacked = false;
    private static volatile boolean sDeBacked = false;
    private static volatile boolean sAppBacked = false;

    public static void setRedirectBacked(boolean data, boolean de, boolean app) {
        sDataBacked = data;
        sDeBacked = de;
        sAppBacked = app;
    }

    // Cached Context.getApplicationInfo() copy, keyed by the
    // identity of the framework instance it was copied from.
    // getApplicationInfo() can be called in a loop; copying +
    // hidden-field reflection per call would be pure waste.
    // Returning the same copy each time also matches the real
    // contract (the framework returns its one instance).
    private static ApplicationInfo sCachedOriginal;
    private static ApplicationInfo sCachedCopy;

    private Patch122PathHide() {
    }

    /**
     * Copy for Context.getApplicationInfo(): the framework
     * instance is never mutated. Returns the original unchanged
     * when it is not the clone's own package (e.g. a foreign
     * GMS/vending context) or on any failure.
     */
    public static synchronized ApplicationInfo hideCopy(ApplicationInfo original) {
        try {
            if (original == null || !isOwnPackage(original.packageName)) {
                return original;
            }
            if (sCachedOriginal == original && sCachedCopy != null) {
                return sCachedCopy;
            }
            ApplicationInfo copy = new ApplicationInfo(original);
            hideInPlace(copy, false);
            sCachedOriginal = original;
            sCachedCopy = copy;
            return copy;
        } catch (Throwable ignored) {
            return original;
        }
    }

    /** In-place rewrite of a caller-owned PM query result. */
    public static void hideInPlace(ApplicationInfo ai) {
        hideInPlace(ai, true);
    }

    public static void hidePackageInfo(PackageInfo info) {
        try {
            if (info != null) {
                hideInPlace(info.applicationInfo, true);
            }
        } catch (Throwable ignored) {
            // Fail open: the unrewritten record stands.
        }
    }

    public static void hideComponentInfo(ComponentInfo info) {
        try {
            if (info != null) {
                hideInPlace(info.applicationInfo, true);
            }
        } catch (Throwable ignored) {
            // Fail open.
        }
    }

    public static void hideResolveInfo(ResolveInfo info) {
        try {
            if (info == null) {
                return;
            }
            hideComponentInfo(info.activityInfo);
            hideComponentInfo(info.serviceInfo);
            hideComponentInfo(info.providerInfo);
        } catch (Throwable ignored) {
            // Fail open.
        }
    }

    public static void hideApplicationList(List<ApplicationInfo> list) {
        try {
            if (list == null) {
                return;
            }
            for (ApplicationInfo ai : list) {
                // Own package only; hideInPlace enforces it.
                hideInPlace(ai, true);
            }
        } catch (Throwable ignored) {
            // Fail open.
        }
    }

    public static void hidePackageList(List<PackageInfo> list) {
        try {
            if (list == null) {
                return;
            }
            for (PackageInfo info : list) {
                hidePackageInfo(info);
            }
        } catch (Throwable ignored) {
            // Fail open.
        }
    }

    private static boolean isOwnPackage(String packageName) {
        try {
            String own = BActivityThread.getAppPackageName();
            return own != null && own.equals(packageName);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void hideInPlace(ApplicationInfo ai, boolean fromPmQuery) {
        try {
            if (ai == null || !isOwnPackage(ai.packageName)) {
                return;
            }
            String pkg = ai.packageName;
            int hostUserId = BlackBoxCore.getHostUserId();
            String fakeDataDir = "/data/user/" + hostUserId + "/" + pkg;
            String fakeDeDataDir = "/data/user_de/" + hostUserId + "/" + pkg;
            String fakeAppDir = "/data/app/" + pkg;
            String realAppDir = null;
            try {
                if (!sAppBacked) {
                    throw new IllegalStateException("app redirect not backed");
                }
                realAppDir = BEnvironment.getAppDir(pkg).getAbsolutePath();
            } catch (Throwable ignored) {
                // Without the real app dir the sourceDir family
                // simply passes through unchanged.
            }

            boolean changed = false;
            if (sDataBacked && containsBlackbox(ai.dataDir)) {
                ai.dataDir = fakeDataDir;
                changed = true;
            }
            if (sDeBacked && containsBlackbox(ai.deviceProtectedDataDir)) {
                ai.deviceProtectedDataDir = fakeDeDataDir;
                changed = true;
            }
            String source = rewriteAppPath(ai.sourceDir, realAppDir, fakeAppDir);
            if (source != null && !source.equals(ai.sourceDir)) {
                ai.sourceDir = source;
                changed = true;
            }
            String publicSource = rewriteAppPath(ai.publicSourceDir, realAppDir, fakeAppDir);
            if (publicSource != null && !publicSource.equals(ai.publicSourceDir)) {
                ai.publicSourceDir = publicSource;
                changed = true;
            }
            String[] splits = rewriteAppPaths(ai.splitSourceDirs, realAppDir, fakeAppDir);
            if (splits != null) {
                ai.splitSourceDirs = splits;
                changed = true;
            }
            changed |= hideHiddenFields(ai, sDataBacked ? fakeDataDir : null,
                    sDeBacked ? fakeDeDataDir : null,
                    realAppDir, fakeAppDir);

            if (changed && fromPmQuery && !sPmRecorded) {
                // Once per process: HookHealth.record rewrites
                // its file under a lock and PM queries can be
                // frequent, so this must never run per query.
                sPmRecorded = true;
                HookHealth.recordOk("fake.DataPath.PMApplicationInfo",
                        "own-package ApplicationInfo paths rewritten in PM query results");
            }
        } catch (Throwable ignored) {
            // Fail open: whatever was already rewritten is
            // redirect-backed; the rest stays as it was.
        }
    }

    private static boolean containsBlackbox(String path) {
        return path != null && path.contains("/blackbox/");
    }

    /** Real app-dir prefix -> fake /data/app/&lt;pkg&gt;, else input. */
    private static String rewriteAppPath(String path, String realAppDir, String fakeAppDir) {
        if (path == null || realAppDir == null) {
            return path;
        }
        if (path.equals(realAppDir)) {
            return fakeAppDir;
        }
        if (path.startsWith(realAppDir + "/")) {
            return fakeAppDir + path.substring(realAppDir.length());
        }
        return path;
    }

    /** Cloned array with app-dir entries rewritten, or null if none. */
    private static String[] rewriteAppPaths(String[] paths, String realAppDir, String fakeAppDir) {
        if (paths == null || realAppDir == null) {
            return null;
        }
        String[] out = null;
        for (int i = 0; i < paths.length; i++) {
            String rewritten = rewriteAppPath(paths[i], realAppDir, fakeAppDir);
            if (rewritten != null && !rewritten.equals(paths[i])) {
                if (out == null) {
                    out = paths.clone();
                }
                out[i] = rewritten;
            }
        }
        return out;
    }

    /**
     * Hidden ApplicationInfo path fields, each guarded on its
     * own so a missing field on one Android version never
     * blocks the others. Returns true if anything changed.
     */
    private static boolean hideHiddenFields(ApplicationInfo ai, String fakeDataDir,
                                            String fakeDeDataDir, String realAppDir,
                                            String fakeAppDir) {
        boolean changed = false;
        try {
            if (fakeDataDir != null
                    && BRApplicationInfoN.get(ai)._check_credentialProtectedDataDir() != null
                    && containsBlackbox(BRApplicationInfoN.get(ai).credentialProtectedDataDir())) {
                BRApplicationInfoN.get(ai)._set_credentialProtectedDataDir(fakeDataDir);
                changed = true;
            }
        } catch (Throwable ignored) {
        }
        try {
            if (fakeDataDir != null
                    && BRApplicationInfoN.get(ai)._check_credentialEncryptedDataDir() != null
                    && containsBlackbox(BRApplicationInfoN.get(ai).credentialEncryptedDataDir())) {
                BRApplicationInfoN.get(ai)._set_credentialEncryptedDataDir(fakeDataDir);
                changed = true;
            }
        } catch (Throwable ignored) {
        }
        try {
            if (fakeDeDataDir != null
                    && BRApplicationInfoN.get(ai)._check_deviceEncryptedDataDir() != null
                    && containsBlackbox(BRApplicationInfoN.get(ai).deviceEncryptedDataDir())) {
                BRApplicationInfoN.get(ai)._set_deviceEncryptedDataDir(fakeDeDataDir);
                changed = true;
            }
        } catch (Throwable ignored) {
        }
        // scan* dirs are copied from the HOST record by
        // PackageManagerCompat, so they name the host package
        // even for a system-installed clone. Point them at the
        // (already rewritten) sourceDir, which is what a real
        // install's scan dir agrees with.
        try {
            String scan = BRApplicationInfoL.get(ai).scanSourceDir();
            if (scan != null && (containsBlackbox(scan) || containsHostPkg(scan))
                    && ai.sourceDir != null && !containsBlackbox(ai.sourceDir)) {
                BRApplicationInfoL.get(ai)._set_scanSourceDir(ai.sourceDir);
                changed = true;
            }
        } catch (Throwable ignored) {
        }
        try {
            String scanPublic = BRApplicationInfoL.get(ai).scanPublicSourceDir();
            if (scanPublic != null && (containsBlackbox(scanPublic) || containsHostPkg(scanPublic))
                    && ai.publicSourceDir != null && !containsBlackbox(ai.publicSourceDir)) {
                BRApplicationInfoL.get(ai)._set_scanPublicSourceDir(ai.publicSourceDir);
                changed = true;
            }
        } catch (Throwable ignored) {
        }
        try {
            String[] splitPublic = BRApplicationInfoL.get(ai).splitPublicSourceDirs();
            String[] rewritten = rewriteAppPaths(splitPublic, realAppDir, fakeAppDir);
            if (rewritten != null) {
                BRApplicationInfoL.get(ai)._set_splitPublicSourceDirs(rewritten);
                changed = true;
            }
        } catch (Throwable ignored) {
        }
        return changed;
    }

    private static boolean containsHostPkg(String path) {
        try {
            String hostPkg = BlackBoxCore.getHostPkg();
            return hostPkg != null && path.contains(hostPkg);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
