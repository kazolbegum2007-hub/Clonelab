package top.niunaijun.blackbox.core.system.pm;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ConfigurationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.InstrumentationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.pm.PermissionInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import black.android.content.pm.BRApplicationInfoL;
import black.android.content.pm.BRApplicationInfoN;
import black.android.content.pm.BRPackageParserSigningDetails;
import black.android.content.pm.BRSigningInfo;
import black.android.content.res.BRAssetManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.utils.ArrayUtils;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.NativeUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;

/**
 * Created by Milk on 4/15/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
@SuppressLint({"SdCardPath", "NewApi"})
public class PackageManagerCompat {

    public static PackageInfo generatePackageInfo(BPackageSettings ps, int flags, BPackageUserState state, int userId) {
        if (ps == null) {
            return null;
        }
        BPackage p = ps.pkg;
        if (p != null) {
            PackageInfo packageInfo = null;
            try {
                // Patch 28 (Group 9-3): the stored per-(pkg,userId) install
                // times — never 0,0 at query time (see getInstallTimes).
                long[] installTimes = getInstallTimes(ps, state, userId);
                packageInfo = generatePackageInfo(p, flags, installTimes[0], installTimes[1], state, userId);
            } catch (Throwable ignored) {
                Slog.e("PackageManagerCompat", "generatePackageInfo failed", ignored);
            }
            return packageInfo;
        }
        return null;
    }

    // Patch 28 (Group 9-3): per-(pkg,userId) install times. The stored
    // values in BPackageUserState win; a legacy state (0 = unset, from
    // before Patch 28) is migrated ONCE — derived, then persisted — never
    // "now" at query time. BUserInfo.createTime cannot be the migration
    // base: it is a dead field, never assigned anywhere in the tree
    // (always 0). The base is therefore the host (CloneLab) app's real
    // firstInstallTime from the host PMS, plus one hour per userId so
    // every virtual user gets a different time; System.currentTimeMillis()
    // is used only as a clamp so the result never exceeds now. The
    // derivation is deterministic, so even a state that cannot be
    // persisted (e.g. an Xposed module visible to all users, which has no
    // stored state) reads the same stable value on every query.
    private static final long INSTALL_TIME_MIGRATION_HOUR_MS = 3600000L;
    private static volatile long sMigrationBaseTime = -1;

    private static long[] getInstallTimes(BPackageSettings ps, BPackageUserState state, int userId) {
        long first = state.firstInstallTime;
        long last = state.lastUpdateTime;
        if (first > 0 && last > 0) {
            // Stored pair wins; only repair an inconsistent pair
            // (cannot arise from the install/migration writers).
            if (first > last) {
                last = first;
            }
            return new long[]{first, last};
        }
        if (!state.installed) {
            // Not installed for this user — no PackageInfo is produced
            // anyway, so there is nothing to migrate.
            return new long[]{first, last};
        }
        long derived = deriveLegacyInstallTime(ps.pkg, userId);
        if (derived <= 0) {
            return new long[]{first, last};
        }
        long now = System.currentTimeMillis();
        if (first <= 0) {
            first = derived;
        }
        if (last <= 0) {
            last = derived;
        }
        if (first > now) {
            first = now;
        }
        if (last < first) {
            last = first;
        }
        if (last > now) {
            last = now;
        }
        if (first > last) {
            first = last;
        }
        // Persist once into the STORED state — the `state` argument is a
        // copy made by BPackageSettings.readUserState(), so writing to it
        // would change nothing. A null stored state (e.g. Xposed module
        // visible to all users) simply keeps the derived value
        // transiently; it is deterministic, so it stays stable.
        synchronized (ps) {
            BPackageUserState stored = ps.userState.get(userId);
            if (stored != null) {
                boolean changed = false;
                if (stored.firstInstallTime <= 0) {
                    stored.firstInstallTime = first;
                    changed = true;
                }
                if (stored.lastUpdateTime <= 0) {
                    stored.lastUpdateTime = last;
                    changed = true;
                }
                if (changed) {
                    ps.save();
                }
            }
        }
        return new long[]{first, last};
    }

    private static long deriveLegacyInstallTime(BPackage p, int userId) {
        long base = getMigrationBaseTime(p);
        if (base <= 0) {
            return 0;
        }
        // Patch 111 item 7: per-package deterministic spread for
        // NEW legacy migrations only (stored times are never
        // rewritten — getInstallTimes only calls this when a
        // stored value is 0). Before this every legacy package of
        // a user migrated to the identical second, itself a
        // fingerprint. The offset is a stable hash of
        // package+userId spread over the 30 days BEFORE the base
        // (apps on a real phone were installed over past weeks;
        // spreading backwards keeps the value <= base <= now and
        // stable across queries even when it cannot be persisted).
        long spreadMs = 0;
        if (p != null && p.packageName != null) {
            int hash = ("install-time:" + p.packageName + ":" + userId)
                    .hashCode();
            long windowMs = 30L * 24L * INSTALL_TIME_MIGRATION_HOUR_MS;
            spreadMs = (hash & 0x7fffffffL) % windowMs;
        }
        long derived = base - spreadMs
                + (long) userId * INSTALL_TIME_MIGRATION_HOUR_MS;
        long now = System.currentTimeMillis();
        if (derived > now) {
            derived = now;
        }
        return derived > 0 ? derived : 0;
    }

    private static long getMigrationBaseTime(BPackage p) {
        if (sMigrationBaseTime < 0) {
            long base = 0;
            try {
                PackageInfo hostInfo = BlackBoxCore.getContext().getPackageManager()
                        .getPackageInfo(BlackBoxCore.getHostPkg(), 0);
                if (hostInfo != null && hostInfo.firstInstallTime > 0) {
                    base = hostInfo.firstInstallTime;
                }
            } catch (Throwable ignored) {
            }
            sMigrationBaseTime = base;
        }
        if (sMigrationBaseTime > 0) {
            return sMigrationBaseTime;
        }
        // Fallback: the virtual APK file's last-modified time
        // (per-package, made per-user by the userId offset above).
        try {
            if (p != null && p.baseCodePath != null) {
                long t = new File(p.baseCodePath).lastModified();
                if (t > 0) {
                    return t;
                }
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    // Patch 28: the host PMS copy of a package, only used as a fallback
    // when the parsed APK has no signatures — null when the host does not
    // have the package installed.
    private static PackageInfo getHostPackageInfo(String packageName, int flags) {
        try {
            return BlackBoxCore.getContext().getPackageManager().getPackageInfo(packageName, flags);
        } catch (PackageManager.NameNotFoundException ignored) {
            return null;
        }
    }

    public static PackageInfo generatePackageInfo(BPackage p, int flags, long firstInstallTime, long lastUpdateTime, BPackageUserState state, int userId) {
        if (!checkUseInstalledOrHidden(flags, state, p.applicationInfo)) {
            return null;
        }

        PackageInfo pi = new PackageInfo();
        pi.packageName = p.packageName;
        pi.versionCode = p.mVersionCode;
        pi.versionName = p.mVersionName;
        pi.sharedUserId = p.mSharedUserId;
        pi.sharedUserLabel = p.mSharedUserLabel;
        // 整包只生成一份 ApplicationInfo，所有组件共用同一实例：Parcel 序列化按对象
        // 身份去重，回包大小与系统 PMS 一致；若每个组件各 new 一份，上千组件的回包会
        // 膨胀到几 MB 并超过 binder 事务上限，导致客户端拿不到 PackageInfo。
        final ApplicationInfo sharedAppInfo = generateApplicationInfo(p, flags, state, userId);
        pi.applicationInfo = sharedAppInfo;

        pi.firstInstallTime = firstInstallTime;
        pi.lastUpdateTime = lastUpdateTime;
        if (!p.requestedPermissions.isEmpty()) {
            String[] requestedPermissions = new String[p.requestedPermissions.size()];
            p.requestedPermissions.toArray(requestedPermissions);
            pi.requestedPermissions = requestedPermissions;
        }

        if ((flags & PackageManager.GET_GIDS) != 0) {
            pi.gids = new int[]{};
        }
        if ((flags & PackageManager.GET_CONFIGURATIONS) != 0) {
            int N = p.configPreferences != null ? p.configPreferences.size() : 0;
            if (N > 0) {
                pi.configPreferences = new ConfigurationInfo[N];
                p.configPreferences.toArray(pi.configPreferences);
            }
            N = p.reqFeatures != null ? p.reqFeatures.size() : 0;
            if (N > 0) {
                pi.reqFeatures = new FeatureInfo[N];
                p.reqFeatures.toArray(pi.reqFeatures);
            }
        }
        if ((flags & PackageManager.GET_ACTIVITIES) != 0) {
            pi.activities = null;
            final int N = p.activities.size();
            if (N > 0) {
                int num = 0;
                final ActivityInfo[] res = new ActivityInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Activity a = p.activities.get(i);
                    res[num++] = generateActivityInfo(a, flags, state, userId, sharedAppInfo);
                }
                pi.activities = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_RECEIVERS) != 0) {
            pi.receivers = null;
            final int N = p.receivers.size();
            if (N > 0) {
                int num = 0;
                final ActivityInfo[] res = new ActivityInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Activity a = p.receivers.get(i);
                    res[num++] = generateActivityInfo(a, flags, state, userId, sharedAppInfo);
                }
                pi.receivers = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_SERVICES) != 0) {
            pi.services = null;
            final int N = p.services.size();
            if (N > 0) {
                int num = 0;
                final ServiceInfo[] res = new ServiceInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Service s = p.services.get(i);
                    res[num++] = generateServiceInfo(s, flags, state, userId, sharedAppInfo);
                }
                pi.services = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_PROVIDERS) != 0) {
            pi.providers = null;
            final int N = p.providers.size();
            if (N > 0) {
                int num = 0;
                final ProviderInfo[] res = new ProviderInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Provider pr = p.providers.get(i);
                    ProviderInfo providerInfo = generateProviderInfo(pr, flags, state, userId, sharedAppInfo);
                    if (providerInfo != null) {
                        res[num++] = providerInfo;
                    }
                }
                pi.providers = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_INSTRUMENTATION) != 0) {
            pi.instrumentation = null;
            int N = p.instrumentation.size();
            if (N > 0) {
                pi.instrumentation = new InstrumentationInfo[N];
                for (int i = 0; i < N; i++) {
                    pi.instrumentation[i] = generateInstrumentationInfo(
                            p.instrumentation.get(i), flags);
                }
            }
        }
        if ((flags & PackageManager.GET_PERMISSIONS) != 0) {
            pi.permissions = null;
            int N = p.permissions.size();
            if (N > 0) {
                pi.permissions = new PermissionInfo[N];
                for (int i = 0; i < N; i++) {
                    pi.permissions[i] = generatePermissionInfo(p.permissions.get(i), flags);
                }
            }
            pi.requestedPermissions = null;
            N = p.requestedPermissions.size();
            if (N > 0) {
                pi.requestedPermissions = new String[N];
                pi.requestedPermissionsFlags = new int[N];
                for (int i = 0; i < N; i++) {
                    final String perm = p.requestedPermissions.get(i);
                    pi.requestedPermissions[i] = perm;
                    // The notion of required permissions is deprecated but for compatibility.
//                    pi.requestedPermissionsFlags[i] |= PackageInfo.REQUESTED_PERMISSION_REQUIRED;
//                    if (grantedPermissions != null && grantedPermissions.contains(perm)) {
//                        pi.requestedPermissionsFlags[i] |= PackageInfo.REQUESTED_PERMISSION_GRANTED;
//                    }
                }
            }
        }
        // Patch 28 (Group 9-1): a clone asking for its own package must
        // get the REAL version/signature of the APK it actually runs —
        // the parsed BPackage values (versionCode/versionName above are
        // already taken straight from the parsed APK). No fake/empty
        // fallback (DualSpaceLivre lesson: a fake fallback killed
        // Instagram sessions). The host PMS copy is only a fallback when
        // the parsed values are missing: the host may have a different
        // build of the same package installed, and its signature would
        // then be the WRONG one for the code the clone runs. The old code
        // also NPE'd the whole PackageInfo to null when
        // p.mSigningDetails was null (old persisted data) — guarded now,
        // so a missing signing detail can never turn the clone's own
        // package into a null PackageInfo.
        if ((flags & PackageManager.GET_SIGNATURES) != 0) {
            if (p.mSignatures != null && p.mSignatures.length > 0) {
                pi.signatures = p.mSignatures;
            } else {
                PackageInfo base = getHostPackageInfo(p.packageName, flags);
                pi.signatures = base != null && base.signatures != null ? base.signatures : p.mSignatures;
            }
        }
        if (BuildCompat.isPie()) {
            if ((flags & PackageManager.GET_SIGNING_CERTIFICATES) != 0) {
                Signature[] signingCerts = p.mSigningDetails != null ? p.mSigningDetails.signatures : null;
                if (signingCerts != null && signingCerts.length > 0) {
                    PackageParser.SigningDetails signingDetails = PackageParser.SigningDetails.UNKNOWN;
                    BRPackageParserSigningDetails.get(signingDetails)._set_signatures(signingCerts);
                    pi.signingInfo = BRSigningInfo.get()._new(signingDetails);
                } else {
                    PackageInfo base = getHostPackageInfo(p.packageName, flags);
                    pi.signingInfo = base != null ? base.signingInfo : null;
                }
            }
        }
        applyRotatedSigner259(p, flags, pi);
        return pi;
    }

    private static final java.util.Set<String> sLogged259 =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    // Patch259: for a key-rotated APK, BPackage.SigningDetails keeps the
    // whole certificate history as if all were current signers. Android
    // reports one signer, and Google's verifier rejects anything else.
    // Only Google packages, and only when the host record has exactly the
    // same history (same public certificates); otherwise nothing changes.
    private static void applyRotatedSigner259(BPackage p, int flags, PackageInfo pi) {
        int wanted = PackageManager.GET_SIGNATURES
                | PackageManager.GET_SIGNING_CERTIFICATES;
        if (!BuildCompat.isPie() || (flags & wanted) == 0
                || p.mSignatures == null || p.mSignatures.length < 2
                || !top.niunaijun.blackbox.core.GmsCore
                        .isGoogleAppOrService(p.packageName)) {
            return;
        }
        PackageInfo host = getHostPackageInfo(p.packageName, wanted);
        boolean same = host != null && host.signingInfo != null
                && !host.signingInfo.hasMultipleSigners()
                && java.util.Arrays.equals(
                        host.signingInfo.getSigningCertificateHistory(),
                        p.mSignatures);
        if (same) {
            if ((flags & PackageManager.GET_SIGNATURES) != 0) {
                pi.signatures = host.signatures;
            }
            if ((flags & PackageManager.GET_SIGNING_CERTIFICATES) != 0) {
                pi.signingInfo = host.signingInfo;
            }
        }
        if (sLogged259.add(p.packageName)) {
            android.util.Log.e("Patch259", "Patch259.Signers pkg=" + p.packageName
                    + " certs=" + p.mSignatures.length + " historyMatch=" + same);
        }
    }

    public static ActivityInfo generateActivityInfo(BPackage.Activity a, int flags, BPackageUserState state, int userId) {
        return generateActivityInfo(a, flags, state, userId, null);
    }

    /**
     * @param sharedApplicationInfo 由调用方预先算好的 ApplicationInfo。
     *        带组件标志查询时，系统 PMS 给所有组件挂的是<b>同一个实例</b>，
     *        Parcel 序列化会按对象身份去重，回包因此很小；容器如果给每个组件都新
     *        new 一份，去重失效，上千个组件的回包会膨胀到几 MB，直接超过 binder
     *        事务上限（1MB）导致调用失败。所以这里必须复用同一个实例。
     */
    public static ActivityInfo generateActivityInfo(BPackage.Activity a, int flags, BPackageUserState state,
                                                    int userId, ApplicationInfo sharedApplicationInfo) {
        if (!checkUseInstalledOrHidden(flags, state, a.info.applicationInfo)) {
            return null;
        }
        // Make shallow copies so we can store the metadata safely
        ActivityInfo ai = new ActivityInfo(a.info);
        ai.metaData = a.metaData;
        ai.processName = BPackageManagerService.fixProcessName(ai.packageName, ai.processName);
        ai.applicationInfo = sharedApplicationInfo != null
                ? sharedApplicationInfo : generateApplicationInfo(a.owner, flags, state, userId);
        return ai;
    }

    public static ServiceInfo generateServiceInfo(BPackage.Service s, int flags, BPackageUserState state, int userId) {
        return generateServiceInfo(s, flags, state, userId, null);
    }

    public static ServiceInfo generateServiceInfo(BPackage.Service s, int flags, BPackageUserState state,
                                                  int userId, ApplicationInfo sharedApplicationInfo) {
        if (!checkUseInstalledOrHidden(flags, state, s.info.applicationInfo)) {
            return null;
        }
        // Make shallow copies so we can store the metadata safely
        ServiceInfo si = new ServiceInfo(s.info);
        si.metaData = s.metaData;
        si.processName = BPackageManagerService.fixProcessName(si.packageName, si.processName);
        si.applicationInfo = sharedApplicationInfo != null
                ? sharedApplicationInfo : generateApplicationInfo(s.owner, flags, state, userId);
        return si;
    }

    public static ProviderInfo generateProviderInfo(BPackage.Provider p, int flags, BPackageUserState state, int userId) {
        return generateProviderInfo(p, flags, state, userId, null);
    }

    public static ProviderInfo generateProviderInfo(BPackage.Provider p, int flags, BPackageUserState state,
                                                    int userId, ApplicationInfo sharedApplicationInfo) {
        if (!checkUseInstalledOrHidden(flags, state, p.info.applicationInfo)) {
            return null;
        }
        // Make shallow copies so we can store the metadata safely
        ProviderInfo pi = new ProviderInfo(p.info);
        if (pi.authority == null)
            return null;
        pi.metaData = p.metaData;
        pi.processName = BPackageManagerService.fixProcessName(pi.packageName, pi.processName);
        if ((flags & PackageManager.GET_URI_PERMISSION_PATTERNS) == 0) {
            pi.uriPermissionPatterns = null;
        }
        pi.applicationInfo = sharedApplicationInfo != null
                ? sharedApplicationInfo : generateApplicationInfo(p.owner, flags, state, userId);
        return pi;
    }

    public static PermissionInfo generatePermissionInfo(
            BPackage.Permission p, int flags) {
        if (p == null) return null;
        if ((flags & PackageManager.GET_META_DATA) == 0) {
            return p.info;
        }
        PermissionInfo pi = new PermissionInfo(p.info);
        pi.metaData = p.metaData;
        return pi;
    }

    public static InstrumentationInfo generateInstrumentationInfo(
            BPackage.Instrumentation i, int flags) {
        if (i == null) return null;
        if ((flags & PackageManager.GET_META_DATA) == 0) {
            return i.info;
        }
        InstrumentationInfo ii = new InstrumentationInfo(i.info);
        ii.metaData = i.metaData;
        return ii;
    }

    /**
     * 把设备的 base/split APK 里属于当前 ABI 的 so 解压进容器 lib 目录。
     * copyNativeLib 对没有 lib/ 条目的 apk 直接快速跳过，逐个扫不会互相干扰。
     *
     * Patch 42 (MMKV torn-.so fix): the old code marked
     * ".libs_extracted" unconditionally after extractNativeLibs()
     * returned — but extractNativeLibs() swallowed every per-APK
     * Throwable, so a failed copy still got a marker and the
     * sExtractScheduled key was never removed, so the libs were
     * NEVER re-extracted. Now: extractNativeLibs() THROWS on
     * failure, the marker is written only after a full
     * size+CRC verification passes, and a failure logs a HookAudit
     * ERROR line and removes the key so the next query re-schedules.
     */
    private static final Object sExtractLock = new Object();
    private static final String EXTRACTED_MARKER = ".libs_extracted";
    /** Bounded launch-gate wait for a pending extraction (Patch 42). */
    private static final long EXTRACT_WAIT_TIMEOUT_MS = 10000;
    private static final long EXTRACT_WAIT_POLL_MS = 100;

    private static boolean isNativeLibsExtracted(File libDir, String sourceDir) {
        File marker = new File(libDir, EXTRACTED_MARKER);
        if (!marker.isFile()) return false;
        try (BufferedReader reader = new BufferedReader(new FileReader(marker))) {
            return sourceDir.equals(reader.readLine());
        } catch (Exception e) {
            return false;
        }
    }

    /** The sourceDir recorded in the marker, or null when there is no usable marker. */
    public static String readExtractedSourceDir(File libDir) {
        File marker = new File(libDir, EXTRACTED_MARKER);
        if (!marker.isFile()) return null;
        try (BufferedReader reader = new BufferedReader(new FileReader(marker))) {
            return reader.readLine();
        } catch (Exception e) {
            return null;
        }
    }

    /** Marker write is atomic (temp + rename) so a crash mid-write can never leave a torn marker. */
    public static void markNativeLibsExtracted(File libDir, String sourceDir) throws Exception {
        if (!libDir.exists()) {
            libDir.mkdirs();
        }
        File tmp = new File(libDir, EXTRACTED_MARKER + ".tmp");
        FileWriter writer = new FileWriter(tmp);
        try {
            writer.write(sourceDir);
        } finally {
            writer.close();
        }
        File marker = new File(libDir, EXTRACTED_MARKER);
        if (!tmp.renameTo(marker)) {
            tmp.delete();
            throw new java.io.IOException("rename marker failed for " + libDir.getAbsolutePath());
        }
    }

    private static final java.util.concurrent.ExecutorService sExtractExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    // AuditFix VER-07: newKeySet() is API 24; minSdk 21 safe set.
    private static final java.util.Set<String> sExtractScheduled =
            java.util.Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

    /** Drop every pending-extraction key of one package (Patch 42: called when its lib dir is wiped). */
    public static void dropScheduledExtract(String packageName) {
        try {
            String prefix = packageName + "@";
            for (String key : sExtractScheduled) {
                if (key.startsWith(prefix)) {
                    sExtractScheduled.remove(key);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void scheduleNativeLibsExtract(String packageName, String sourceDir, File libDir) {
        String key = packageName + "@" + sourceDir;
        if (!sExtractScheduled.add(key)) return;
        sExtractExecutor.execute(() -> {
            try {
                synchronized (sExtractLock) {
                    if (!isNativeLibsExtracted(libDir, sourceDir)) {
                        extractNativeLibs(packageName, sourceDir, libDir);
                        // Patch 42: verify-then-mark. extractNativeLibs()
                        // throws on any failure, so this line only runs
                        // when every .so verified (size + CRC).
                        String bad = NativeUtils.verifyNativeLibs(new File(sourceDir), libDir);
                        if (bad != null) {
                            throw new java.io.IOException("post-copy verify failed: " + bad);
                        }
                        markNativeLibsExtracted(libDir, sourceDir);
                        Slog.e("PackageManagerCompat", "native libs extracted for " + packageName);
                    }
                }
            } catch (Throwable t) {
                // Patch 42: no marker, key removed so the next query
                // re-schedules. The old code swallowed this inside
                // extractNativeLibs and marked anyway.
                Slog.e("PackageManagerCompat", "extract native libs failed for " + packageName, t);
                try {
                    HookAudit.recordPine("NativeLib.extract", "ERROR",
                            packageName + ": " + t.getMessage());
                } catch (Throwable ignored) {
                }
                sExtractScheduled.remove(key);
            }
        });
    }

    /**
     * Patch 42: THROWS on the first failed APK (after trying the
     * remaining APKs, so a split-APK failure cannot hide a base-APK
     * failure). The old per-APK {@code catch (Throwable ignored)}
     * is gone — a swallowed copy error was exactly how a torn
     * libmmkv.so got a ".libs_extracted" marker in Diagnostics #20.
     */
    private static void extractNativeLibs(String packageName, String sourceDir, File libDir) throws Exception {
        List<String> apks = new ArrayList<>();
        apks.add(sourceDir);
        try {
            ApplicationInfo real = BlackBoxCore.getPackageManager().getApplicationInfo(packageName, PackageManager.GET_META_DATA);
            if (real.sourceDir != null) {
                apks.add(real.sourceDir);
            }
            if (real.splitSourceDirs != null) {
                Collections.addAll(apks, real.splitSourceDirs);
            }
        } catch (Throwable ignored) {
        }
        Exception firstFailure = null;
        for (String apk : apks) {
            try {
                NativeUtils.copyNativeLib(new File(apk), libDir);
            } catch (Exception e) {
                if (firstFailure == null) {
                    firstFailure = e;
                }
                Slog.e("PackageManagerCompat", "extract native libs failed for apk " + apk, e);
            }
        }
        if (firstFailure != null) {
            throw firstFailure;
        }
    }

    /**
     * Patch 42 launch gate. Call from BActivityThread before
     * makeApplication runs the clone's Application.onCreate (which
     * is where System.loadLibrary happens). When the app is about
     * to load from the CONTAINER lib dir, wait (bounded, ~10s) for
     * a pending extraction to finish and verify the files; on
     * timeout or verification failure, fall back to the HOST
     * nativeLibraryDir (the pre-existing behaviour while the marker
     * is absent — the host .so is intact, a torn container copy is
     * never loaded). Never throws, never blocks forever.
     */
    public static void waitForNativeLibs(String packageName, ApplicationInfo ai) {
        try {
            if (ai == null || ai.nativeLibraryDir == null || ai.sourceDir == null) {
                return;
            }
            File libDir = BEnvironment.getAppLibDir(packageName);
            if (!ai.nativeLibraryDir.equals(libDir.getAbsolutePath())) {
                // Loading from the host dir: nothing to gate.
                return;
            }
            long deadline = System.currentTimeMillis() + EXTRACT_WAIT_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                if (isNativeLibsExtracted(libDir, ai.sourceDir)) {
                    String bad = NativeUtils.verifyNativeLibs(new File(ai.sourceDir), libDir);
                    if (bad == null) {
                        return;
                    }
                    // Marker present but files bad (pre-P42 torn copy):
                    // fall through to the host-dir fallback below.
                    logGateFallback(packageName, ai, "marker present but verify failed: " + bad);
                    return;
                }
                try {
                    Thread.sleep(EXTRACT_WAIT_POLL_MS);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
            // Timed out with no marker: the extraction is still in
            // flight. The app's nativeLibraryDir already points at
            // the container dir only when a marker exists, so this
            // path means an inconsistent state — fall back to host.
            logGateFallback(packageName, ai, "extraction not finished in "
                    + EXTRACT_WAIT_TIMEOUT_MS + "ms");
        } catch (Throwable ignored) {
        }
    }

    private static void logGateFallback(String packageName, ApplicationInfo ai, String reason) {
        try {
            String detail = "NativeLib.gate fallback to host nativeLibraryDir: " + reason;
            Slog.e("PackageManagerCompat", detail + " pkg=" + packageName);
            HookAudit.recordPine("NativeLib.gate", "ERROR", packageName + ": " + reason);
            ApplicationInfo host = BlackBoxCore.getPackageManager()
                    .getApplicationInfo(packageName, 0);
            if (host != null && host.nativeLibraryDir != null) {
                ai.nativeLibraryDir = host.nativeLibraryDir;
            }
        } catch (Throwable ignored) {
        }
    }

    public static ApplicationInfo generateApplicationInfo(BPackage p, int flags, BPackageUserState state, int userId) {
        if (!checkUseInstalledOrHidden(flags, state, p.applicationInfo)) {
            return null;
        }
        ApplicationInfo baseApplication;
        try {
            baseApplication = BlackBoxCore.getPackageManager().getApplicationInfo(BlackBoxCore.getHostPkg(), flags);
        } catch (Exception e) {
            return null;
        }
        String sourceDir = p.baseCodePath;
        if (p.applicationInfo == null) {
            p.applicationInfo = BlackBoxCore.getPackageManager()
                    .getPackageArchiveInfo(sourceDir, 0).applicationInfo;
        }
        ApplicationInfo ai = new ApplicationInfo(p.applicationInfo);
        if ((flags & PackageManager.GET_META_DATA) != 0) {
            ai.metaData = p.mAppMetaData;
        }
        ai.dataDir = BEnvironment.getDataDir(ai.packageName, userId).getAbsolutePath();
        // Xposed 模块即使按系统方式导入也需要指向容器内解压的 lib 目录，
        // 否则模块加载后 System.loadLibrary 找不到自带的 .so
        if (!p.installOption.isFlag(InstallOption.FLAG_SYSTEM) || p.installOption.isFlag(InstallOption.FLAG_XPOSED)) {
            ai.nativeLibraryDir = BEnvironment.getAppLibDir(ai.packageName).getAbsolutePath();
        } else {
            // 按系统方式导入的应用统一把 so 解压进容器 lib 目录并改指过去：
            // 1) extractNativeLibs=false 的应用系统不解压，原始 nativeLibraryDir 是空目录；
            // 2) 部分引擎（Unity 改包等）按 nativeLibraryDir 拼路径 dlopen，
            //    在容器的 linker namespace 里解析 /data/app 下的库可能失败；
            //    从容器自身路径加载则始终可用。
            // getPackageInfo 调用非常频繁，解压必须只做一次：完成后写标记
            // （内容为 sourceDir，应用更新路径变化时自动重新解压），
            // 并用全局锁防止并发 binder 线程重复拷贝同一个大文件。
            File libDir = BEnvironment.getAppLibDir(ai.packageName);
            // 解压绝不能在查询路径上做（会持有 mPackages 锁拷贝上百 MB，把整个
            // PM 服务堵死）：只看标记决定用哪个目录，未解压的丢给后台线程补，
            // 完成前的查询保持原始 nativeLibraryDir（与旧版行为一致）
            if (isNativeLibsExtracted(libDir, sourceDir)) {
                ai.nativeLibraryDir = libDir.getAbsolutePath();
            } else {
                scheduleNativeLibsExtract(ai.packageName, sourceDir, libDir);
            }
        }
        ai.processName = BPackageManagerService.fixProcessName(p.packageName, ai.packageName);
        ai.publicSourceDir = sourceDir;
        ai.sourceDir = sourceDir;
        ai.uid = p.mExtras.appId;
//        ai.uid = baseApplication.uid;

        if (BuildCompat.isL()) {
            BRApplicationInfoL.get(ai)._set_primaryCpuAbi(Build.CPU_ABI);
            BRApplicationInfoL.get(ai)._set_scanPublicSourceDir(BRApplicationInfoL.get(baseApplication).scanPublicSourceDir());
            BRApplicationInfoL.get(ai)._set_scanSourceDir(BRApplicationInfoL.get(baseApplication).scanSourceDir());
        }
        if (BuildCompat.isN()) {
            ai.deviceProtectedDataDir = BEnvironment.getDeDataDir(p.packageName, userId).getAbsolutePath();

            if (BRApplicationInfoN.get(ai)._check_deviceEncryptedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_deviceEncryptedDataDir(ai.deviceProtectedDataDir);
            }
            if (BRApplicationInfoN.get(ai)._check_credentialEncryptedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_credentialEncryptedDataDir(ai.dataDir);
            }
            if (BRApplicationInfoN.get(ai)._check_deviceProtectedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_deviceProtectedDataDir(ai.deviceProtectedDataDir);
            }
            if (BRApplicationInfoN.get(ai)._check_credentialProtectedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_credentialProtectedDataDir(ai.dataDir);
            }
        }
        fixJar(ai);
        return ai;
    }

    private static boolean checkUseInstalledOrHidden(int flags, BPackageUserState state,
                                                     ApplicationInfo appInfo) {
        if (AppSystemEnv.isBlackPackage(appInfo.packageName))
            return false;
        // Returns false if the package is hidden system app until installed.
        if (!state.installed || state.hidden) {
            return false;
        }
        return true;
    }

    private static void fixJar(ApplicationInfo info) {
        String APACHE_LEGACY_JAR = "/system/framework/org.apache.http.legacy.boot.jar";
        String APACHE_LEGACY_JAR_Q = "/system/framework/org.apache.http.legacy.jar";
        Set<String> sharedLibraryFileList = new HashSet<>();
        if (BuildCompat.isQ()) {
            if (!FileUtils.isExist(APACHE_LEGACY_JAR_Q)) {
                sharedLibraryFileList.add(APACHE_LEGACY_JAR);
            } else {
                sharedLibraryFileList.add(APACHE_LEGACY_JAR_Q);
            }
        } else {
            sharedLibraryFileList.add(APACHE_LEGACY_JAR);
        }
//        if (BXposedManagerService.get().isXPEnable()) {
//            ApplicationInfo base = BlackBoxCore.getContext().getApplicationInfo();
//            sharedLibraryFileList.add(base.sourceDir);
//        }
//        sharedLibraryFileList.add(BEnvironment.JUNIT_JAR.getAbsolutePath());
        info.sharedLibraryFiles = sharedLibraryFileList.toArray(new String[]{});
    }

    public static Resources getResources(Context context, ApplicationInfo appInfo) {
        BPackageSettings ps = BPackageManagerService.get().getBPackageSetting(appInfo.packageName);
        if (ps != null) {
            AssetManager assets = BRAssetManager.get()._new();
            BRAssetManager.get(assets).addAssetPath(ps.pkg.baseCodePath);
            Resources hostRes = context.getResources();
            return new Resources(assets, hostRes.getDisplayMetrics(), hostRes.getConfiguration());
        }
        return null;
    }
}
