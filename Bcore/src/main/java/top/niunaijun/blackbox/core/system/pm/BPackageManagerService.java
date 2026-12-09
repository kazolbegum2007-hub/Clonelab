package top.niunaijun.blackbox.core.system.pm;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Binder;
import android.os.RemoteException;
import android.text.TextUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.GmsCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.core.system.ISystemService;
import top.niunaijun.blackbox.core.system.ProcessRecord;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.core.system.user.BUserInfo;
import top.niunaijun.blackbox.core.system.user.BUserManagerService;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.entity.pm.InstallResult;
import top.niunaijun.blackbox.entity.pm.InstalledPackage;
import top.niunaijun.blackbox.utils.AbiUtils;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.PackageParserCompat;
import top.niunaijun.blackbox.utils.compat.XposedParserCompat;

import static android.content.pm.PackageManager.MATCH_DIRECT_BOOT_UNAWARE;


/**
 * Created by Milk on 4/1/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BPackageManagerService extends IBPackageManagerService.Stub implements ISystemService {
    public static final String TAG = "BPackageManagerService";
    public static BPackageManagerService sService = new BPackageManagerService();
    private final Settings mSettings = new Settings();
    private final ComponentResolver mComponentResolver;
    private static final BUserManagerService sUserManager = BUserManagerService.get();
    private final List<PackageMonitor> mPackageMonitors = new ArrayList<>();

    final Map<String, BPackageSettings> mPackages = mSettings.mPackages;
    final Object mInstallLock = new Object();

    public static BPackageManagerService get() {
        return sService;
    }

    public BPackageManagerService() {
        mComponentResolver = new ComponentResolver();
        IntentFilter filter = new IntentFilter();
        filter.addAction("android.intent.action.PACKAGE_ADDED");
        filter.addAction("android.intent.action.PACKAGE_REMOVED");
        filter.addDataScheme("package");
        BlackBoxCore.getContext()
                .registerReceiver(mPackageChangedHandler, filter);
    }

    private final BroadcastReceiver mPackageChangedHandler = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (!TextUtils.isEmpty(action)) {
                if ("android.intent.action.PACKAGE_ADDED".equals(action) || "android.intent.action.PACKAGE_REMOVED".equals(action)) {
                    mSettings.scanPackage();
                }
            }
        }
    };

    @Override
    public ApplicationInfo getApplicationInfo(String packageName, int flags, int userId) {
        if (!sUserManager.exists(userId)) return null;
        if (Objects.equals(packageName, BlackBoxCore.getHostPkg())) {
            try {
                return BlackBoxCore.getPackageManager().getApplicationInfo(packageName, flags);
            } catch (PackageManager.NameNotFoundException e) {
                e.printStackTrace();
            }
            return null;
        }
        flags = updateFlags(flags, userId);
        // reader
        synchronized (mPackages) {
            // Normalize package name to handle renamed packages and static libs
            BPackageSettings ps = mPackages.get(packageName);
            if (ps != null) {
                BPackage p = ps.pkg;
                ApplicationInfo info = PackageManagerCompat.generateApplicationInfo(p, flags, ps.readUserState(userId), userId);
                if (userId == BUserHandle.USER_XPOSED) {
                    return fixModuleMissingSourceDir(info);
                }
                return info;
            }
        }
        return null;
    }

    /**
     * 模块"从系统导入"时容器只记录安装时刻的 /data/app 随机路径快照；模块在
     * 设备侧重装后该目录会整体更换，旧 sourceDir 失效导致模块静默加载失败。
     * Xposed 域的包同时是设备上的真实应用，快照路径不存在时改用系统
     * PackageManager 的最新路径补齐。
     */
    private ApplicationInfo fixModuleMissingSourceDir(ApplicationInfo info) {
        if (info == null || info.sourceDir == null || new File(info.sourceDir).exists()) {
            return info;
        }
        try {
            ApplicationInfo sys = BlackBoxCore.getPackageManager().getApplicationInfo(info.packageName, 0);
            if (sys != null && sys.sourceDir != null && new File(sys.sourceDir).exists()) {
                info.sourceDir = sys.sourceDir;
                info.publicSourceDir = sys.publicSourceDir;
                info.nativeLibraryDir = sys.nativeLibraryDir;
                info.splitSourceDirs = sys.splitSourceDirs;
                info.splitPublicSourceDirs = sys.splitPublicSourceDirs;
            }
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        return info;
    }

    @Override
    public ResolveInfo resolveService(Intent intent, int flags, String resolvedType, int userId) {
        if (!sUserManager.exists(userId)) return null;
        List<ResolveInfo> query = queryIntentServicesInternal(
                intent, resolvedType, flags, userId);
        if (query != null) {
            if (query.size() >= 1) {
                // If there is more than one service with the same priority,
                // just arbitrarily pick the first one.
                return query.get(0);
            }
        }
        return null;
    }

    private List<ResolveInfo> queryIntentServicesInternal(Intent intent, String resolvedType, int flags, int userId) {
        // Patch 98: a null intent is "no services", not a crash.
        if (intent == null) return null;
        ComponentName comp = intent.getComponent();
        if (comp == null) {
            if (intent.getSelector() != null) {
                intent = intent.getSelector();
                comp = intent.getComponent();
            }
        }
        if (comp != null) {
            final List<ResolveInfo> list = new ArrayList<>(1);
            final ServiceInfo si = getServiceInfo(comp, flags, userId);
            if (si != null) {
                // When specifying an explicit component, we prevent the service from being
                // used when either 1) the service is in an instant application and the
                // caller is not the same instant application or 2) the calling package is
                // ephemeral and the activity is not visible to ephemeral applications.
                final ResolveInfo ri = new ResolveInfo();
                ri.serviceInfo = si;
                list.add(ri);
            }
            return list;
        }

        // reader
        synchronized (mPackages) {
            String pkgName = intent.getPackage();
            if (pkgName != null) {
                BPackageSettings bPackageSettings = mPackages.get(pkgName);
                if (bPackageSettings != null) {
                    final BPackage pkg = bPackageSettings.pkg;
                    return mComponentResolver.queryServices(intent, resolvedType, flags, pkg.services,
                            userId);
                }
            } else {
               return mComponentResolver.queryServices(intent, resolvedType, flags, userId);
            }
            return Collections.emptyList();
        }
    }

    @Override
    public ResolveInfo resolveActivity(Intent intent, int flags, String resolvedType, int userId) {
        if (!sUserManager.exists(userId)) return null;
        List<ResolveInfo> resolves = queryIntentActivities(intent, resolvedType, flags, userId);
        return chooseBestActivity(intent, resolvedType, flags, resolves);
    }

    @Override
    public ProviderInfo resolveContentProvider(String authority, int flags, int userId) {
        if (!sUserManager.exists(userId)) return null;
        return mComponentResolver.queryProvider(authority, flags, userId);
    }

    @Override
    public ResolveInfo resolveIntent(Intent intent, String resolvedType, int flags, int userId) {
        if (!sUserManager.exists(userId)) return null;
        List<ResolveInfo> resolves = queryIntentActivities(intent, resolvedType, flags, userId);
        return chooseBestActivity(intent, resolvedType, flags, resolves);
    }

    private ResolveInfo chooseBestActivity(Intent intent, String resolvedType,
                                           int flags, List<ResolveInfo> query) {
        if (query != null) {
            final int N = query.size();
            if (N == 1) {
                return query.get(0);
            } else if (N > 1) {
                // If there is more than one activity with the same priority,
                // then let the user decide between them.
                ResolveInfo r0 = query.get(0);
                ResolveInfo r1 = query.get(1);
                // If the first activity has a higher priority, or a different
                // default, then it is always desirable to pick it.
                if (r0.priority != r1.priority
                        || r0.preferredOrder != r1.preferredOrder
                        || r0.isDefault != r1.isDefault) {
                    return query.get(0);
                }
            }
        }
        return null;
    }

    private List<ResolveInfo> queryIntentActivities(Intent intent,
                                                    String resolvedType, int flags, int userId) {
        ComponentName comp = intent.getComponent();
        if (comp == null) {
            if (intent.getSelector() != null) {
                intent = intent.getSelector();
                comp = intent.getComponent();
            }
        }

        if (comp != null) {
            final List<ResolveInfo> list = new ArrayList<>(1);
            final ActivityInfo ai = getActivity(comp, flags, userId);
            if (ai != null) {
                // When specifying an explicit component, we prevent the activity from being
                // used when either 1) the calling package is normal and the activity is within
                // an ephemeral application or 2) the calling package is ephemeral and the
                // activity is not visible to ephemeral applications.
                final ResolveInfo ri = new ResolveInfo();
                ri.activityInfo = ai;
                list.add(ri);
                return list;
            }
        }

        // reader
        synchronized (mPackages) {
            return mComponentResolver.queryActivities(intent, resolvedType, flags, userId);
        }
    }

    @Override
    public List<ResolveInfo> queryIntentServices(
            Intent intent, int flags, int userId) {
        final String resolvedType = intent.resolveTypeIfNeeded(BlackBoxCore.getContext().getContentResolver());
        return this.queryIntentServicesInternal(intent, resolvedType, flags, userId);
    }

    private ActivityInfo getActivity(ComponentName component, int flags,
                                     int userId) {
        flags = updateFlags(flags, userId);
        synchronized (mPackages) {
            BPackage.Activity a = mComponentResolver.getActivity(component);

            if (a != null) {
                BPackageSettings ps = mSettings.mPackages.get(component.getPackageName());
                if (ps == null) return null;
                return PackageManagerCompat.generateActivityInfo(a, flags, ps.readUserState(userId), userId);
            }
        }
        return null;
    }

    @Override
    public PackageInfo getPackageInfo(String packageName, int flags, int userId) {
        if (!sUserManager.exists(userId)) return null;
        if (Objects.equals(packageName, BlackBoxCore.getHostPkg())) {
            try {
                return BlackBoxCore.getPackageManager().getPackageInfo(packageName, flags);
            } catch (PackageManager.NameNotFoundException e) {
                e.printStackTrace();
            }
            return null;
        }

        flags = updateFlags(flags, userId);
        BPackageSettings ps = null;
        // reader
        synchronized (mPackages) {
            // Normalize package name to handle renamed packages and static libs
            ps = mPackages.get(packageName);
        }
        if (ps != null) {
            return PackageManagerCompat.generatePackageInfo(ps, flags, ps.readUserState(userId), userId);
        }
        return null;
    }

    @Override
    public ServiceInfo getServiceInfo(ComponentName component, int flags, int userId) {
        if (!sUserManager.exists(userId)) return null;
        synchronized (mPackages) {
            BPackage.Service s = mComponentResolver.getService(component);
            if (s != null) {
                BPackageSettings ps = mPackages.get(component.getPackageName());
                if (ps == null) return null;
                return PackageManagerCompat.generateServiceInfo(
                        s, flags, ps.readUserState(userId), userId);
            }
        }
        return null;
    }

    @Override
    public ActivityInfo getReceiverInfo(ComponentName component, int flags, int userId) {
        if (!sUserManager.exists(userId)) return null;
        synchronized (mPackages) {
            BPackage.Activity a = mComponentResolver.getReceiver(component);
            if (a != null) {
                BPackageSettings ps = mPackages.get(component.getPackageName());
                if (ps == null) return null;
                return PackageManagerCompat.generateActivityInfo(
                        a, flags, ps.readUserState(userId), userId);
            }
        }
        return null;
    }

    @Override
    public ActivityInfo getActivityInfo(ComponentName component, int flags, int userId) {
        if (!sUserManager.exists(userId)) return null;
        synchronized (mPackages) {
            BPackage.Activity a = mComponentResolver.getActivity(component);

            if (a != null) {
                BPackageSettings ps = mPackages.get(component.getPackageName());
                if (ps == null) return null;
                return PackageManagerCompat.generateActivityInfo(
                        a, flags, ps.readUserState(userId), userId);
            }
        }
        return null;
    }

    @Override
    public ProviderInfo getProviderInfo(ComponentName component, int flags, int userId) {
        if (!sUserManager.exists(userId)) return null;
        synchronized (mPackages) {
            BPackage.Provider p = mComponentResolver.getProvider(component);
            if (p != null) {
                BPackageSettings ps = mPackages.get(component.getPackageName());
                if (ps == null) return null;
                return PackageManagerCompat.generateProviderInfo(
                        p, flags, ps.readUserState(userId), userId);
            }
        }
        return null;
    }

    @Override
    public List<ApplicationInfo> getInstalledApplications(int flags, int userId) {
        return getInstalledApplicationsListInternal(flags, userId, Binder.getCallingUid());
    }

    @Override
    public List<PackageInfo> getInstalledPackages(int flags, int userId) {
        final int callingUid = Binder.getCallingUid();
//        if (getInstantAppPackageName(callingUid) != null) {
//            return ParceledListSlice.emptyList();
//        }
        if (!sUserManager.exists(userId)) return Collections.emptyList();

        // writer
        synchronized (mPackages) {
            ArrayList<PackageInfo> list;
            list = new ArrayList<>(mPackages.size());
            for (BPackageSettings ps : mPackages.values()) {
                // Per-user filter: the commented-out AOSP helpers
                // filterSharedLibPackageLPr/filterAppAccessLPr were never
                // ported to this codebase, so they cannot be called here.
                // Skip packages not installed for this user instead of
                // relying only on getPackageInfo() returning null for them;
                // same check getInstalledPackagesAsUser() already uses.
                if (!ps.getInstalled(userId)) {
                    continue;
                }
                // Patch 28: hide the cloned GMS shim packages here too,
                // like getInstalledApplicationsListInternal and
                // getInstalledPackagesAsUser already do — otherwise an app
                // comparing the two lists sees the GMS packages in one
                // list but not the other.
                // Patch 89: hide the WebView (+ Trichrome) infrastructure
                // packages the same way, so they never show up as
                // launchable apps in CloneLab's UI.
                if (GmsCore.isGoogleAppOrService(ps.pkg.packageName)
                        || AppSystemEnv.isWebViewPackage(ps.pkg.packageName)) {
                    continue;
                }
                PackageInfo pi = getPackageInfo(ps.pkg.packageName, flags, userId);
                if (pi != null) {
                    list.add(pi);
                }
            }
            return new ArrayList<>(list);
        }
    }

    private List<ApplicationInfo> getInstalledApplicationsListInternal(int flags, int userId,
                                                                       int callingUid) {
        if (!sUserManager.exists(userId)) return Collections.emptyList();

        // writer
        synchronized (mPackages) {
            ArrayList<ApplicationInfo> list;
            list = new ArrayList<>(mPackages.size());
            Collection<BPackageSettings> packageSettings = mPackages.values();
            for (BPackageSettings ps : packageSettings) {
                // Per-user filter (see getInstalledPackages above: the
                // commented-out AOSP helpers were never ported here).
                if (!ps.getInstalled(userId)) {
                    continue;
                }
                if (GmsCore.isGoogleAppOrService(ps.pkg.packageName)
                        || AppSystemEnv.isWebViewPackage(ps.pkg.packageName))
                    continue;
                ApplicationInfo ai = PackageManagerCompat.generateApplicationInfo(ps.pkg, flags,
                        ps.readUserState(userId), userId);
                if (ai != null && userId == BUserHandle.USER_XPOSED) {
                    ai = fixModuleMissingSourceDir(ai);
                }
                if (ai != null) {
                    list.add(ai);
                }
            }
            return list;
        }
    }

    @Override
    public List<ResolveInfo> queryIntentActivities(Intent intent, int flags, String resolvedType, int userId) throws RemoteException {
        if (!sUserManager.exists(userId)) return Collections.emptyList();
        final String pkgName = intent.getPackage();
        ComponentName comp = intent.getComponent();
        if (comp == null) {
            if (intent.getSelector() != null) {
                intent = intent.getSelector();
                comp = intent.getComponent();
            }
        }

        if (comp != null) {
            final List<ResolveInfo> list = new ArrayList<>(1);
            final ActivityInfo ai = getActivityInfo(comp, flags, userId);
            if (ai != null) {
                // When specifying an explicit component, we prevent the activity from being
                // used when either 1) the calling package is normal and the activity is within
                // an ephemeral application or 2) the calling package is ephemeral and the
                // activity is not visible to ephemeral applications.
                final ResolveInfo ri = new ResolveInfo();
                ri.activityInfo = ai;
                list.add(ri);
            }
            return list;
        }

        // reader
        List<ResolveInfo> result;
        synchronized (mPackages) {
            if (pkgName != null) {
                BPackageSettings bPackageSettings = mPackages.get(pkgName);
                result = null;
                if (bPackageSettings != null) {
                    final BPackage pkg = bPackageSettings.pkg;

                    result = mComponentResolver.queryActivities(
                            intent, resolvedType, flags, pkg.activities, userId);
                }
                if (result == null || result.size() == 0) {
                    // the caller wants to resolve for a particular package; however, there
                    // were no installed results, so, try to find an ephemeral result
                    if (result == null) {
                        result = new ArrayList<>();
                    }
                }
                return result;
            }
        }
        return Collections.emptyList();
    }

    @Override
    public List<ResolveInfo> queryBroadcastReceivers(Intent intent, int flags, String resolvedType, int userId) throws RemoteException {
        if (!sUserManager.exists(userId)) return Collections.emptyList();

        ComponentName comp = intent.getComponent();
        if (comp == null) {
            if (intent.getSelector() != null) {
                intent = intent.getSelector();
                comp = intent.getComponent();
            }
        }
        if (comp != null) {
            final List<ResolveInfo> list = new ArrayList<>(1);
            final ActivityInfo ai = getReceiverInfo(comp, flags, userId);
            if (ai != null) {
                // When specifying an explicit component, we prevent the activity from being
                // used when either 1) the calling package is normal and the activity is within
                // an instant application or 2) the calling package is ephemeral and the
                // activity is not visible to instant applications.
                ResolveInfo ri = new ResolveInfo();
                ri.activityInfo = ai;
                list.add(ri);
            }
            return list;
        }

        // reader
        synchronized (mPackages) {
            String pkgName = intent.getPackage();
            BPackageSettings bPackageSettings = mPackages.get(pkgName);
            if (bPackageSettings != null) {
                final BPackage pkg = bPackageSettings.pkg;
                return mComponentResolver.queryReceivers(
                        intent, resolvedType, flags, pkg.receivers, userId);
            } else {
                return mComponentResolver.queryReceivers(intent, resolvedType, flags, userId);
            }
        }
    }

    @Override
    public List<ProviderInfo> queryContentProviders(String processName, int uid, int flags, int userId) throws RemoteException {
        if (!sUserManager.exists(userId)) return Collections.emptyList();

        List<ProviderInfo> providers = new ArrayList<>();
        if (TextUtils.isEmpty(processName))
            return providers;
        providers.addAll(mComponentResolver.queryProviders(processName, null, flags, userId));
        return providers;
    }

    @Override
    public InstallResult installPackageAsUser(String file, InstallOption option, int userId) {
        synchronized (mInstallLock) {
            // Patch 90: USER_ALL (-1) is not a real user — expand it to
            // every real virtual user (getUsers() filters id >= 0).
            // Installing for -1 stored installed=true only under the
            // phantom user -1, which no clone ever runs as (Patch 89's
            // WebView failure, Diagnostics #25). Returns the last
            // success, or the first error when every user failed.
            if (userId == BUserHandle.USER_ALL) {
                Slog.d(TAG, "P90 installPackageAsUser: expanding USER_ALL to real users");
                InstallResult lastOk = null;
                InstallResult firstErr = null;
                for (BUserInfo user : BUserManagerService.get().getUsers()) {
                    InstallResult r = installPackageAsUserLocked(file, option, user.id);
                    if (r != null && r.success) {
                        lastOk = r;
                    } else if (firstErr == null) {
                        firstErr = r;
                    }
                }
                if (lastOk != null) {
                    return lastOk;
                }
                if (firstErr != null) {
                    return firstErr;
                }
                return new InstallResult().installError("no real virtual user exists");
            }
            return installPackageAsUserLocked(file, option, userId);
        }
    }

    @Override
    public void uninstallPackageAsUser(String packageName, int userId) throws RemoteException {
        synchronized (mInstallLock) {
            synchronized (mPackages) {
                BPackageSettings ps = mPackages.get(packageName);
                if (ps == null)
                    return;
                if (ps.installOption.isFlag(InstallOption.FLAG_XPOSED) && userId != BUserHandle.USER_XPOSED) {
                    return;
                }
                if (!isInstalled(packageName, userId)) {
                    return;
                }
                boolean removeApp = ps.getUserState().size() <= 1;
                BProcessManagerService.get().killPackageAsUser(packageName, userId);
                int i = BPackageInstallerService.get().uninstallPackageAsUser(ps, removeApp, userId);
                if (i < 0) {
                    // todo
                }

                if (removeApp) {
                    mSettings.removePackage(packageName);
                    mComponentResolver.removeAllComponents(ps.pkg);
                } else {
                    ps.removeUser(userId);
                    ps.save();
                }
                onPackageUninstalled(packageName, removeApp, userId);
            }
        }
    }

    @Override
    public void uninstallPackage(String packageName) {
        synchronized (mInstallLock) {
            synchronized (mPackages) {
                BPackageSettings ps = mPackages.get(packageName);
                if (ps == null)
                    return;
                BProcessManagerService.get().killAllByPackageName(packageName);
                if (ps.installOption.isFlag(InstallOption.FLAG_XPOSED)) {
                    for (BUserInfo user : BUserManagerService.get().getAllUsers()) {
                        int i = BPackageInstallerService.get().uninstallPackageAsUser(ps, true, user.id);
                        if (i < 0) {
                            continue;
                        }
                        onPackageUninstalled(packageName, true, user.id);
                    }
                } else {
                    for (Integer userId : ps.getUserIds()) {
                        int i = BPackageInstallerService.get().uninstallPackageAsUser(ps, true, userId);
                        if (i < 0) {
                            continue;
                        }
                        onPackageUninstalled(packageName, true, userId);
                    }
                }
                mSettings.removePackage(packageName);
                mComponentResolver.removeAllComponents(ps.pkg);
            }
        }
    }

    @Override
    public void clearPackage(String packageName, int userId) {
        if (!isInstalled(packageName, userId)) {
            return;
        }
        BProcessManagerService.get().killPackageAsUser(packageName, userId);
        BPackageSettings ps = mPackages.get(packageName);
        if (ps == null)
            return;
        int i = BPackageInstallerService.get().clearPackage(ps, userId);
        if (i != 0) {
            // The AIDL method is void, so the executor result can only reach
            // the caller as an exception: a failed delete must not be
            // reported as "Data cleared" (see AppsRepository.clearApkData).
            Slog.e(TAG, "clearPackage failed for " + packageName + " (user " + userId
                    + "): installer result " + i);
            throw new IllegalStateException("clearPackage failed for " + packageName
                    + ": installer result " + i);
        }
    }

    @Override
    public void stopPackage(String packageName, int userId) {
        BProcessManagerService.get().killPackageAsUser(packageName, userId);
    }

    @Override
    public void deleteUser(int userId) throws RemoteException {
        synchronized (mPackages) {
            for (BPackageSettings ps : mPackages.values()) {
                uninstallPackageAsUser(ps.pkg.packageName, userId);
            }
        }
    }

    @Override
    public boolean isInstalled(String packageName, int userId) {
        if (!sUserManager.exists(userId)) return false;
        synchronized (mPackages) {
            BPackageSettings ps = mPackages.get(packageName);
            if (ps == null)
                return false;
            return ps.getInstalled(userId);
        }
    }

    @Override
    public List<InstalledPackage> getInstalledPackagesAsUser(int userId) {
        if (!sUserManager.exists(userId)) return Collections.emptyList();
        synchronized (mPackages) {
            List<InstalledPackage> installedPackages = new ArrayList<>();
            for (BPackageSettings ps : mPackages.values()) {
                if (ps.getInstalled(userId) && !GmsCore.isGoogleAppOrService(ps.pkg.packageName)
                        && !AppSystemEnv.isWebViewPackage(ps.pkg.packageName)) {
                    InstalledPackage installedPackage = new InstalledPackage();
                    installedPackage.userId = userId;
                    installedPackage.packageName = ps.pkg.packageName;
                    installedPackages.add(installedPackage);
                }
            }
            return installedPackages;
        }
    }

    @Override
    public String[] getPackagesForUid(int uid, int userId) throws RemoteException {
        if (!sUserManager.exists(userId)) return new String[]{};
        synchronized (mPackages) {
            List<String> packages = new ArrayList<>();
            for (BPackageSettings ps : mPackages.values()) {
                String packageName = ps.pkg.packageName;
                if (ps.getInstalled(userId) && getAppId(packageName) == uid) {
                    packages.add(packageName);
                }
            }
            if (packages.isEmpty()) {
                ProcessRecord processByPid = BProcessManagerService.get().findProcessByPid(getCallingPid());
                if (processByPid != null) {
                    packages.add(processByPid.getPackageName());
                }
            }
            return packages.toArray(new String[]{});
        }
    }

    private InstallResult installPackageAsUserLocked(String file, InstallOption option, int userId) {
        // Patch 90: USER_ALL (-1) is not a real user — refuse outright.
        // The old code fell through to createUser(-1) below and stored
        // installed=true only under the phantom user -1 (Patch 89's
        // WebView failure). USER_ALL must be expanded by
        // installPackageAsUser() above, never reach this method.
        if (userId == BUserHandle.USER_ALL) {
            return new InstallResult().installError("USER_ALL (-1) is not a real user; refusing install");
        }
        long l = System.currentTimeMillis();
        InstallResult result = new InstallResult();
        File apkFile = null;
        try {
            if (!sUserManager.exists(userId)) {
                sUserManager.createUser(userId);
            }
            if (option.isFlag(InstallOption.FLAG_URI_FILE)) {
                apkFile = new File(BEnvironment.getCacheDir(), UUID.randomUUID().toString() + ".apk");
                InputStream inputStream = BlackBoxCore.getContext().getContentResolver().openInputStream(Uri.parse(file));
                FileUtils.copyFile(inputStream, apkFile);
            } else {
                apkFile = new File(file);
            }

            if (option.isFlag(InstallOption.FLAG_XPOSED) && userId != BUserHandle.USER_XPOSED) {
                return new InstallResult().installError("Please install the XP module in XP module management");
            }
            if (option.isFlag(InstallOption.FLAG_XPOSED) && !XposedParserCompat.isXPModule(apkFile.getAbsolutePath())) {
                return new InstallResult().installError("not a XP module");
            }

            PackageInfo packageArchiveInfo = BlackBoxCore.getPackageManager().getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
            if (packageArchiveInfo == null) {
                return result.installError("getPackageArchiveInfo error.Please check whether APK is normal.");
            }

            boolean support = AbiUtils.isSupport(apkFile);
            if (!support) {
                String msg = packageArchiveInfo.applicationInfo.loadLabel(BlackBoxCore.getPackageManager()) + "[" + packageArchiveInfo.packageName + "]";
                return result.installError(packageArchiveInfo.packageName,
                        msg + "\n" + (BlackBoxCore.is64Bit() ? "The box does not support 32-bit Application" : "The box does not support 64-bit Application"));
            }
            PackageParser.Package aPackage = parserApk(apkFile.getAbsolutePath());
            if (aPackage == null) {
                return result.installError("parser apk error.");
            }
            result.packageName = aPackage.packageName;

            if (option.isFlag(InstallOption.FLAG_SYSTEM)) {
                aPackage.applicationInfo = BlackBoxCore.getPackageManager().getPackageInfo(aPackage.packageName, 0).applicationInfo;
            }
            BPackageSettings bPackageSettings = mSettings.getPackageLPw(aPackage.packageName, aPackage, option);

            // stop pkg
            BProcessManagerService.get().killPackageAsUser(aPackage.packageName, userId);

            int i = BPackageInstallerService.get().installPackageAsUser(bPackageSettings, userId);
            if (i < 0) {
                return result.installError("install apk error.");
            }
            synchronized (mPackages) {
                bPackageSettings.setInstalled(true, userId);
                // Patch 28 (Group 9-3): per-(pkg,userId) install times,
                // set once here at install time — never at query time.
                // A re-install keeps the original firstInstallTime and
                // only moves lastUpdateTime to now; a fresh install (or a
                // legacy state migrated from 0) gets now for both.
                BPackageUserState userState = bPackageSettings.userState.get(userId);
                if (userState != null) {
                    long now = System.currentTimeMillis();
                    if (userState.firstInstallTime <= 0) {
                        userState.firstInstallTime = now;
                    }
                    userState.lastUpdateTime = now;
                }
                bPackageSettings.save();
            }
            mComponentResolver.removeAllComponents(bPackageSettings.pkg);
            mComponentResolver.addAllComponents(bPackageSettings.pkg);
            mSettings.scanPackage(aPackage.packageName);
            onPackageInstalled(bPackageSettings.pkg.packageName, userId);
            return result;
        } catch (Throwable t) {
            t.printStackTrace();
        } finally {
            if (apkFile != null && option.isFlag(InstallOption.FLAG_URI_FILE)) {
                FileUtils.deleteDir(apkFile);
            }
            Slog.d(TAG, "install finish: " + (System.currentTimeMillis() - l) + "ms");
        }
        return result;
    }

    private PackageParser.Package parserApk(String file) {
        try {
            PackageParser parser = PackageParserCompat.createParser(new File(file));
            PackageParser.Package aPackage = PackageParserCompat.parsePackage(parser, new File(file), 0);
            PackageParserCompat.collectCertificates(parser, aPackage, 0);
            return aPackage;
        } catch (Throwable t) {
            t.printStackTrace();
        }
        return null;
    }

    static String fixProcessName(String defProcessName, String processName) {
        if (processName == null) {
            return defProcessName;
        }
        return processName;
    }

    /**
     * Update given flags based on encryption status of current user.
     */
    private int updateFlags(int flags, int userId) {
        if ((flags & (PackageManager.MATCH_DIRECT_BOOT_UNAWARE
                | PackageManager.MATCH_DIRECT_BOOT_AWARE)) != 0) {
            // Caller expressed an explicit opinion about what encryption
            // aware/unaware components they want to see, so fall through and
            // give them what they want
        } else {
            // Caller expressed no opinion, so match based on user state
            flags |= PackageManager.MATCH_DIRECT_BOOT_AWARE | MATCH_DIRECT_BOOT_UNAWARE;
        }
        return flags;
    }

    public int getAppId(String packageName) {
        BPackageSettings bPackageSettings = mPackages.get(packageName);
        if (bPackageSettings != null)
            return bPackageSettings.appId;
        return -1;
    }

    Settings getSettings() {
        return mSettings;
    }

    public void addPackageMonitor(PackageMonitor monitor) {
        mPackageMonitors.add(monitor);
    }

    public void removePackageMonitor(PackageMonitor monitor) {
        mPackageMonitors.remove(monitor);
    }

    void onPackageUninstalled(String packageName, boolean isRemove, int userId) {
        for (PackageMonitor packageMonitor : mPackageMonitors) {
            packageMonitor.onPackageUninstalled(packageName, isRemove, userId);
        }
        Slog.d(TAG, "onPackageUninstalled: " + packageName + ", userId: " + userId);
    }

    void onPackageInstalled(String packageName, int userId) {
        for (PackageMonitor packageMonitor : mPackageMonitors) {
            packageMonitor.onPackageInstalled(packageName, userId);
        }
        Slog.d(TAG, "onPackageInstalled: " + packageName + ", userId: " + userId);
    }

    public BPackageSettings getBPackageSetting(String packageName) {
        return mPackages.get(packageName);
    }

    public List<BPackageSettings> getBPackageSettings() {
        return new ArrayList<>(mPackages.values());
    }

    @Override
    public void systemReady() {
        mSettings.scanPackage();
        for (BPackageSettings value : mPackages.values()) {
            mComponentResolver.removeAllComponents(value.pkg);
            mComponentResolver.addAllComponents(value.pkg);
        }
        // Patch 101 (Fix 2): WebView renderer-service map gap — the
        // virtual resolver knows SandboxedProcessService0 but not
        // 4/5, so those binds return the input intent and the hook
        // hands the original intent to the real AMS (see Fix 1).
        checkWebViewRendererServices();
    }

    // Patch 101 (Fix 2): WebView renderer-service map gap.
    //
    // Proven shape (mylog #4): the stored WebView record resolves
    // SandboxedProcessService0 but NOT Service4/5 — same package,
    // same user, same server — so the virtual bind for 4/5 fails
    // and ActiveServices.bindService returns the input intent.
    // Leading candidate (unproven WHY): the persisted BPackage
    // parcel was written with an incomplete service list by an
    // older build and never re-parsed, because reInstallBySystem
    // only triggers on a sourceDir change (Settings.updatePackageLP).
    // This method logs the exact state once per :black start (the
    // "Patch101 webview services" Slog line — visible in a full
    // mylog, same channel as the "loaded Package" lines) and
    // repairs it:
    //  - parcel itself incomplete (Service0/4/5 not all in
    //    pkg.services) -> delete the stored record + conf file, so
    //    BlackBoxSystem.installPreInstallPackagesForUser (called
    //    right after systemReady in the same startup) re-parses the
    //    APK fresh. One-shot per APK fingerprint (marker file), so
    //    a still-broken re-install cannot delete+reinstall on every
    //    :black start — it logs "STILL incomplete" instead.
    //  - parcel complete but resolver incomplete -> re-populate the
    //    resolver from the parcel (no delete, no reinstall).
    private static final String WEBVIEW_PACKAGE = "com.google.android.webview";
    private static final String RENDERER_SERVICE_PREFIX =
            "org.chromium.content.app.SandboxedProcessService";
    private static final String WEBVIEW_REPARSE_MARKER = "webview-renderer-reparse.marker";

    private void checkWebViewRendererServices() {
        BPackageSettings ps;
        synchronized (mPackages) {
            ps = mPackages.get(WEBVIEW_PACKAGE);
        }
        if (ps == null || ps.pkg == null) {
            Slog.d(TAG, "Patch101 webview services: no stored record for " + WEBVIEW_PACKAGE
                    + " — installPreInstallPackagesForUser will install it fresh");
            return;
        }
        int serviceCount = ps.pkg.services == null ? 0 : ps.pkg.services.size();
        boolean parcelHas0 = parcelHasRendererService(ps.pkg, 0);
        boolean parcelHas4 = parcelHasRendererService(ps.pkg, 4);
        boolean parcelHas5 = parcelHasRendererService(ps.pkg, 5);
        boolean resolverHas0 = resolverHasRendererService(0);
        boolean resolverHas4 = resolverHasRendererService(4);
        boolean resolverHas5 = resolverHasRendererService(5);
        Slog.d(TAG, "Patch101 webview services: pkg.services=" + serviceCount
                + " parcel: Service0=" + parcelHas0 + " Service4=" + parcelHas4 + " Service5=" + parcelHas5
                + " resolver: Service0=" + resolverHas0 + " Service4=" + resolverHas4 + " Service5=" + resolverHas5);
        if (!parcelHas0 || !parcelHas4 || !parcelHas5) {
            forceWebViewReparse(ps);
            return;
        }
        if (!resolverHas0 || !resolverHas4 || !resolverHas5) {
            Slog.w(TAG, "Patch101 webview services: parcel is complete but the resolver is missing services"
                    + " — re-populating the resolver from the parcel (no delete, no reinstall)");
            mComponentResolver.removeAllComponents(ps.pkg);
            mComponentResolver.addAllComponents(ps.pkg);
            Slog.d(TAG, "Patch101 webview services: after re-populate resolver: Service0="
                    + resolverHasRendererService(0) + " Service4=" + resolverHasRendererService(4)
                    + " Service5=" + resolverHasRendererService(5));
        }
    }

    private static boolean parcelHasRendererService(BPackage pkg, int index) {
        if (pkg == null || pkg.services == null) {
            return false;
        }
        String wanted = RENDERER_SERVICE_PREFIX + index;
        for (BPackage.Service service : pkg.services) {
            if (service != null && service.info != null && wanted.equals(service.info.name)) {
                return true;
            }
        }
        return false;
    }

    private boolean resolverHasRendererService(int index) {
        try {
            return mComponentResolver.getService(
                    new ComponentName(WEBVIEW_PACKAGE, RENDERER_SERVICE_PREFIX + index)) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // Patch 101 (Fix 2): delete the stale stored WebView record so
    // the pre-install step re-parses the APK in this same startup.
    // One-shot per APK fingerprint (see the marker): if a previous
    // forced re-parse for this exact APK still left the map
    // incomplete, the gap is parser-level, not a stale parcel, and
    // deleting again every start would only churn.
    private void forceWebViewReparse(BPackageSettings ps) {
        // Patch 101 repair: getContext() is the static sContext, set
        // only in doAttachBaseContext — if it is null here, the marker
        // path below would NPE out of systemReady() (and abort the
        // pre-install step that runs after it). Skip the repair for
        // this start instead; the next :black start re-checks.
        Context context = BlackBoxCore.getContext();
        if (context == null) {
            Slog.w(TAG, "Patch101 webview services: BlackBoxCore context is null — skipping forced re-parse this start");
            return;
        }
        // Patch 101 repair: a null fingerprint (host query failed AND
        // no stored baseCodePath) is normalised to the stable key
        // "unknown" — the same value the marker writer below already
        // used for null — so the one-shot still applies instead of
        // deleting+reinstalling on every :black start.
        String fingerprint = webViewApkFingerprint(ps);
        if (fingerprint == null) {
            fingerprint = "unknown";
        }
        File marker = new File(new File(context.getFilesDir(), "diagnostics"),
                WEBVIEW_REPARSE_MARKER);
        try {
            if (marker.exists()) {
                byte[] bytes = FileUtils.toByteArray(marker);
                String previous = bytes == null ? null : new String(bytes, "UTF-8");
                if (fingerprint.equals(previous)) {
                    Slog.w(TAG, "Patch101 webview services: map STILL incomplete after a forced re-parse for this APK ("
                            + fingerprint + ") — leaving the record alone; re-parsing again cannot fix a parser-level gap");
                    return;
                }
            }
        } catch (Throwable ignored) {
            // A marker read failure must never block the repair.
        }
        Slog.w(TAG, "Patch101 webview services: stored record is STALE (Service0/4/5 not all in the parcel) — "
                + "deleting it so installPreInstallPackagesForUser re-parses the APK in this same startup");
        try {
            synchronized (mPackages) {
                mComponentResolver.removeAllComponents(ps.pkg);
                mSettings.removePackage(WEBVIEW_PACKAGE);
            }
            File conf = BEnvironment.getPackageConf(WEBVIEW_PACKAGE);
            if (conf != null && conf.exists() && !conf.delete()) {
                Slog.w(TAG, "Patch101 webview services: could not delete stale conf " + conf);
            }
        } catch (Throwable e) {
            Slog.e(TAG, "Patch101 webview services: forced re-parse cleanup failed", e);
            return;
        }
        try {
            File dir = marker.getParentFile();
            if (dir != null && !dir.exists()) {
                dir.mkdirs();
            }
            try (FileOutputStream out = new FileOutputStream(marker)) {
                out.write(fingerprint.getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {
            // The marker only bounds churn; losing it is not fatal.
        }
    }

    // Patch 101 (Fix 2): host sourceDir + lastModified of the WebView
    // APK — changes when WebView updates, so a new version gets a
    // fresh one-shot re-parse. Falls back to the stored baseCodePath
    // when the host query fails; null when neither is known (the
    // caller normalises null to the stable key "unknown", so the
    // one-shot still applies).
    private static String webViewApkFingerprint(BPackageSettings ps) {
        try {
            String sourceDir = null;
            try {
                PackageInfo hostInfo = BlackBoxCore.getPackageManager().getPackageInfo(WEBVIEW_PACKAGE, 0);
                if (hostInfo != null && hostInfo.applicationInfo != null) {
                    sourceDir = hostInfo.applicationInfo.sourceDir;
                }
            } catch (Throwable ignored) {
                // Fall through to the stored path.
            }
            if (sourceDir == null && ps.pkg != null) {
                sourceDir = ps.pkg.baseCodePath;
            }
            if (sourceDir == null) {
                return null;
            }
            return sourceDir + "|" + new File(sourceDir).lastModified();
        } catch (Throwable ignored) {
            return null;
        }
    }
}