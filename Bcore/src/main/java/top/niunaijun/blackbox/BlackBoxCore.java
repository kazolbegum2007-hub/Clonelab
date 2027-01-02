package top.niunaijun.blackbox;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import black.android.app.BRActivityThread;
import black.android.os.BRUserHandle;
import me.weishu.reflection.Reflection;
import top.canyie.pine.PineConfig;
import top.niunaijun.blackbox.app.LauncherActivity;
import top.niunaijun.blackbox.app.Patch127Snapshot;
import top.niunaijun.blackbox.app.LiveTrace;
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback;
import top.niunaijun.blackbox.app.configuration.ClientConfiguration;
import top.niunaijun.blackbox.core.GmsCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.DaemonService;
import top.niunaijun.blackbox.core.system.ServiceManager;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.core.system.user.BUserInfo;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.entity.pm.InstallResult;
import top.niunaijun.blackbox.entity.pm.InstalledModule;
import top.niunaijun.blackbox.fake.delegate.ContentProviderDelegate;
import top.niunaijun.blackbox.fake.frameworks.BAccountManager;
import top.niunaijun.blackbox.fake.frameworks.BActivityManager;
import top.niunaijun.blackbox.fake.frameworks.BJobManager;
import top.niunaijun.blackbox.fake.frameworks.BPackageManager;
import top.niunaijun.blackbox.fake.frameworks.BStorageManager;
import top.niunaijun.blackbox.fake.frameworks.BUserManager;
import top.niunaijun.blackbox.fake.frameworks.BXposedManager;
import top.niunaijun.blackbox.fake.hook.HookManager;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.ShellUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.BundleCompat;
import top.niunaijun.blackbox.utils.compat.XposedParserCompat;
import top.niunaijun.blackbox.utils.provider.ProviderCall;

/**
 * Created by Milk on 3/30/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
@SuppressLint({"StaticFieldLeak", "NewApi"})
public class BlackBoxCore extends ClientConfiguration {
    public static final String TAG = "BlackBoxCore";

    private static final BlackBoxCore sBlackBoxCore = new BlackBoxCore();
    private static Context sContext;
    private ProcessType mProcessType;
    private final Map<String, IBinder> mServices = new HashMap<>();
    private Thread.UncaughtExceptionHandler mExceptionHandler;
    private ClientConfiguration mClientConfiguration;
    private final List<AppLifecycleCallback> mAppLifecycleCallbacks = new ArrayList<>();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final int mHostUid = Process.myUid();
    private final int mHostUserId = BRUserHandle.get().myUserId();

    public static BlackBoxCore get() {
        return sBlackBoxCore;
    }

    public Handler getHandler() {
        return mHandler;
    }

    public static PackageManager getPackageManager() {
        return sContext.getPackageManager();
    }

    private static volatile String sHostPkgCache;

    public static String getHostPkg() {
        // Patch 156: host package never changes in a process;
        // caching avoids the Patch124 stack-walk hook on
        // every provider/Settings call (main-thread lag,
        // Diagnostics #21 stall stack).
        String cached = sHostPkgCache;
        if (cached != null) {
            return cached;
        }
        String pkg = get().getHostPackageName();
        if (pkg != null) {
            sHostPkgCache = pkg;
        }
        return pkg;
    }

    public static int getHostUid() {
        return get().mHostUid;
    }

    public static int getHostUserId() {
        return get().mHostUserId;
    }

    public static Context getContext() {
        return sContext;
    }

    public Thread.UncaughtExceptionHandler getExceptionHandler() {
        return mExceptionHandler;
    }

    public void setExceptionHandler(Thread.UncaughtExceptionHandler exceptionHandler) {
        mExceptionHandler = exceptionHandler;
    }

    public void doAttachBaseContext(Context context, ClientConfiguration clientConfiguration) {
        if (clientConfiguration == null) {
            throw new IllegalArgumentException("ClientConfiguration is null!");
        }
        Reflection.unseal(context);
        sContext = context;
        mClientConfiguration = clientConfiguration;
        initNotificationManager();

        String processName = getProcessName(getContext());
        if (processName.equals(BlackBoxCore.getHostPkg())) {
            mProcessType = ProcessType.Main;
            startLogcat();
        } else if (processName.endsWith(getContext().getString(R.string.black_box_service_name))) {
            mProcessType = ProcessType.Server;
        } else {
            mProcessType = ProcessType.BAppClient;
        }
        if (BlackBoxCore.get().isBlackProcess()) {
            BEnvironment.load();
            if (processName.endsWith("p0")) {
//                android.os.Debug.waitForDebugger();
            }
//            android.os.Debug.waitForDebugger();
        }
        if (isServerProcess()) {
            if (clientConfiguration.isEnableDaemonService()) {
                Intent intent = new Intent();
                intent.setClass(getContext(), DaemonService.class);
                if (BuildCompat.isOreo()) {
                    getContext().startForegroundService(intent);
                } else {
                    getContext().startService(intent);
                }
            }
        }
        // Patch 101: PineConfig.debug follows the LiveTrace /
        // diagnostics flag (filesDir/diagnostics/live-trace.enabled,
        // toggled from the Diagnostics screen), NOT "always on".
        // The old unconditional `= true` made Pine log one
        // "handleCall for method ..." line (Log.d string concat +
        // logd write) on EVERY hooked call in every process — 22,768
        // Pine lines in mylog #4 file A alone, ~4,300/s at burst —
        // pure transient garbage + CPU in :p0 during the startup
        // balloon. What the flag gate removes, and what replaces
        // it: the per-call Pine lines are gone when tracing is off,
        // but every evidence line Diagnostics actually reads is
        // written by explicit Slog / HookAudit.recordPine /
        // LiveTrace.record calls that do NOT depend on
        // PineConfig.debug (bind lines, loadUrl, ONREQ/NEXT,
        // MakoGate markers, HookHealth rows) — those keep working
        // with tracing off, because HookAudit/LiveTrace have their
        // own flag-file check. Why NOT BuildConfig.DEBUG: the user
        // builds the Debug variant (compileCloneLab64DebugKotlin),
        // so DEBUG would be true and this fix would do nothing.
        // Semantics: the flag is read once per process at attach —
        // enable LiveTrace BEFORE launching the clone to get Pine
        // lines for that run; a clone already running keeps the
        // value it started with (same as LiveTrace's own 1 s poll
        // for its ring — a fresh clone launch is how diagnostics
        // is collected anyway). PineConfig.debuggable is untouched
        // (it gates native-side checks, not per-call logging).
        PineConfig.debug = LiveTrace.isEnabled(getContext());
        PineConfig.debuggable = true;
        HookManager.get().init();
    }

    public void doCreate() {
        // fix contentProvider
        if (isBlackProcess()) {
            ContentProviderDelegate.init();
        }
        if (!isServerProcess()) {
            ServiceManager.initBlackManager();
        }
    }

    public static Object mainThread() {
        return BRActivityThread.get().currentActivityThread();
    }

    public void startActivity(Intent intent, int userId) {
        // Patch 127: host launch write of the early profile
        // snapshot. Every host launch (tile, shortcut through
        // launchApk) passes here before the guest process
        // starts, so a profile saved moments earlier is what
        // the guest preloads in initProcess. Main process
        // only; never throws into launch.
        try {
            if (isMainProcess()) {
                Patch127Snapshot.writeFromHostPrefs(sContext, userId);
            }
        } catch (Throwable ignored) {
        }
        if (mClientConfiguration.isEnableLauncherActivity()) {
            LauncherActivity.launch(intent, userId);
        } else {
            getBActivityManager().startActivity(intent, userId);
        }
    }

    public static BJobManager getBJobManager() {
        return BJobManager.get();
    }

    public static BPackageManager getBPackageManager() {
        return BPackageManager.get();
    }

    public static BActivityManager getBActivityManager() {
        return BActivityManager.get();
    }

    public static BStorageManager getBStorageManager() {
        return BStorageManager.get();
    }

    public boolean launchApk(String packageName, int userId) {
        Intent launchIntentForPackage = getBPackageManager().getLaunchIntentForPackage(packageName, userId);
        if (launchIntentForPackage == null) {
            return false;
        }
        startActivity(launchIntentForPackage, userId);
        return true;
    }

    public boolean isInstalled(String packageName, int userId) {
        return getBPackageManager().isInstalled(packageName, userId);
    }

    public void uninstallPackageAsUser(String packageName, int userId) {
        getBPackageManager().uninstallPackageAsUser(packageName, userId);
    }

    public void uninstallPackage(String packageName) {
        getBPackageManager().uninstallPackage(packageName);
    }

    public InstallResult installPackageAsUser(String packageName, int userId) {
        try {
            PackageInfo packageInfo = getPackageManager().getPackageInfo(packageName, 0);
            return getBPackageManager().installPackageAsUser(packageInfo.applicationInfo.sourceDir, InstallOption.installBySystem(), userId);
        } catch (PackageManager.NameNotFoundException e) {
            e.printStackTrace();
            return new InstallResult().installError(e.getMessage());
        }
    }

    public InstallResult installPackageAsUser(File apk, int userId) {
        return getBPackageManager().installPackageAsUser(apk.getAbsolutePath(), InstallOption.installByStorage(), userId);
    }

    public InstallResult installPackageAsUser(Uri apk, int userId) {
        return getBPackageManager().installPackageAsUser(apk.toString(), InstallOption.installByStorage().makeUriFile(), userId);
    }

    public InstallResult installXPModule(File apk) {
        return getBPackageManager().installPackageAsUser(apk.getAbsolutePath(), InstallOption.installByStorage().makeXposed(), BUserHandle.USER_XPOSED);
    }

    public InstallResult installXPModule(Uri apk) {
        return getBPackageManager().installPackageAsUser(apk.toString(), InstallOption.installByStorage()
                .makeXposed()
                .makeUriFile(), BUserHandle.USER_XPOSED);
    }

    public InstallResult installXPModule(String packageName) {
        try {
            PackageInfo packageInfo = getPackageManager().getPackageInfo(packageName, 0);
            String path = packageInfo.applicationInfo.sourceDir;
            return getBPackageManager().installPackageAsUser(path, InstallOption.installBySystem().makeXposed(), BUserHandle.USER_XPOSED);
        } catch (PackageManager.NameNotFoundException e) {
            e.printStackTrace();
            return new InstallResult().installError(e.getMessage());
        }
    }

    public void uninstallXPModule(String packageName) {
        uninstallPackage(packageName);
    }

    public boolean isXPEnable() {
        return BXposedManager.get().isXPEnable();
    }

    public void setXPEnable(boolean enable) {
        BXposedManager.get().setXPEnable(enable);
    }

    public boolean isXposedModule(File file) {
        return XposedParserCompat.isXPModule(file.getAbsolutePath());
    }

    public boolean isInstalledXposedModule(String packageName) {
        return isInstalled(packageName, BUserHandle.USER_XPOSED);
    }

    public boolean isModuleEnable(String packageName) {
        return BXposedManager.get().isModuleEnable(packageName);
    }

    public void setModuleEnable(String packageName, boolean enable) {
        BXposedManager.get().setModuleEnable(packageName, enable);
    }

    public List<InstalledModule> getInstalledXPModules() {
        return BXposedManager.get().getInstalledModules();
    }

    public List<ApplicationInfo> getInstalledApplications(int flags, int userId) {
        return getBPackageManager().getInstalledApplications(flags, userId);
    }

    public List<PackageInfo> getInstalledPackages(int flags, int userId) {
        return getBPackageManager().getInstalledPackages(flags, userId);
    }

    public void clearPackage(String packageName, int userId) {
        BPackageManager.get().clearPackage(packageName, userId);
    }

    public void stopPackage(String packageName, int userId) {
        BPackageManager.get().stopPackage(packageName, userId);
    }

    /**
     * Patch 131: stop every running clone of one user and
     * no other user (profile save). Returns the package
     * count a stop was issued for, 0 when nothing of that
     * user was running, -1 when the server call failed.
     */
    public int stopAllPackagesAsUser(int userId) {
        return BPackageManager.get().stopAllPackagesAsUser(userId);
    }

    /**
     * Patch 136 step 10: wipe every account of one virtual user
     * (profile identity change, after stopAllPackagesAsUser and
     * per-package clearPackage). False when the account service
     * is unreachable or refused the userId.
     */
    /**
     * Patch136 gap4: running package count of one user
     * (-1 = server call failed), for wipe verification.
     */
    public int countRunningPackagesAsUser(int userId) {
        return BPackageManager.get()
                .countRunningPackagesAsUser(userId);
    }

    public boolean wipeUserAccounts(int userId) {
        return BAccountManager.get().wipeUserAccountsAsUser(userId);
    }

    public List<BUserInfo> getUsers() {
        return BUserManager.get().getUsers();
    }

    public BUserInfo createUser(int userId) {
        return BUserManager.get().createUser(userId);
    }

    public void deleteUser(int userId) {
        BUserManager.get().deleteUser(userId);
    }

    public List<AppLifecycleCallback> getAppLifecycleCallbacks() {
        return mAppLifecycleCallbacks;
    }

    public void removeAppLifecycleCallback(AppLifecycleCallback appLifecycleCallback) {
        mAppLifecycleCallbacks.remove(appLifecycleCallback);
    }

    public void addAppLifecycleCallback(AppLifecycleCallback appLifecycleCallback) {
        mAppLifecycleCallbacks.add(appLifecycleCallback);
    }

    public boolean isSupportGms() {
        return GmsCore.isSupportGms();
    }

    public boolean isInstallGms(int userId) {
        return GmsCore.isInstalledGoogleService(userId);
    }

    public InstallResult installGms(int userId) {
        return GmsCore.installGApps(userId);
    }

    public boolean uninstallGms(int userId) {
        GmsCore.uninstallGApps(userId);
        return !GmsCore.isInstalledGoogleService(userId);
    }

    public IBinder getService(String name) {
        IBinder binder = mServices.get(name);
        if (binder != null && binder.isBinderAlive()) {
            return binder;
        }
        Bundle bundle = new Bundle();
        bundle.putString("_B_|_server_name_", name);
        Bundle vm = ProviderCall.callSafely(ProxyManifest.getBindProvider(), "VM", null, bundle);
        // Patch 95 (Phase 2 F2): :black মারা গেলে callSafely null ফেরত
        // দেয়; BundleCompat.getBinder(null) তখন NPE ছুড়ে :pN প্রসেসকে
        // FATAL করে। null Bundle-এ নিরাপদে null ফেরত দাও — কলার
        // (BlackManager) null দেখে আবার চেষ্টা করবে। null binder
        // mServices-এ ক্যাশ করবে না, নইলে মরা সার্ভার স্থায়ী হবে।
        if (vm == null) {
            Slog.e(TAG, "getService: " + name + " failed, :black server returned null Bundle (server dead?)");
            return null;
        }
        binder = BundleCompat.getBinder(vm, "_B_|_server_");
        if (binder == null) {
            Slog.e(TAG, "getService: " + name + " failed, no binder in reply Bundle (server dead?)");
            return null;
        }
        Slog.d(TAG, "getService: " + name + ", " + binder);
        mServices.put(name, binder);
        return binder;
    }

    /**
     * Process type
     */
    private enum ProcessType {
        /**
         * Server process
         */
        Server,
        /**
         * Black app process
         */
        BAppClient,
        /**
         * Main process
         */
        Main,
    }

    public boolean isBlackProcess() {
        return mProcessType == ProcessType.BAppClient;
    }

    public boolean isMainProcess() {
        return mProcessType == ProcessType.Main;
    }

    public boolean isServerProcess() {
        return mProcessType == ProcessType.Server;
    }

    @Override
    public boolean isHideRoot() {
        return mClientConfiguration.isHideRoot();
    }

    @Override
    public boolean isHideXposed() {
        return mClientConfiguration.isHideXposed();
    }

    @Override
    public String getHostPackageName() {
        return mClientConfiguration.getHostPackageName();
    }

    @Override
    public boolean requestInstallPackage(File file, int userId) {
        return mClientConfiguration.requestInstallPackage(file, userId);
    }

    private void startLogcat() {
        new Thread(() -> {
            try {
                // Write into the app's private files directory, not public
                // Downloads: on Android 10+ scoped storage blocks direct
                // writes to public Downloads, so the old file was never
                // created on modern phones. Rotate (1 MB, 2 files) so the
                // file cannot grow without bound. No "logcat -c": clearing
                // the buffer would erase the crash lines this log exists
                // to keep. Only this app's own UID is ever recorded.
                File dir = new File(getContext().getFilesDir(), "diagnostics");
                if (!dir.exists()) dir.mkdirs();
                File file = new File(dir, "logcat.txt");
                ShellUtils.execCommand("logcat -f " + file.getAbsolutePath() + " -r 1024 -n 2", false);
            } catch (Exception e) {
                // Patch 95: খালি catch-এ লগ — logcat ফাইল না বানাতে পারলে
                // Diagnostics নীরবে খালি থাকত, কারণটা আর জানা যেত না।
                Slog.e(TAG, "startLogcat failed", e);
            }
        }).start();
    }

    private static String getProcessName(Context context) {
        int pid = Process.myPid();
        String processName = null;
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        // AuditFix CRS-12: process list may be null or lack own pid
        // during attach; fall back to host package instead of crashing.
        java.util.List<ActivityManager.RunningAppProcessInfo> processes =
                am == null ? null : am.getRunningAppProcesses();
        if (processes != null) {
            for (ActivityManager.RunningAppProcessInfo info : processes) {
                if (info != null && info.pid == pid) {
                    processName = info.processName;
                    break;
                }
            }
        }
        if (processName == null) {
            // Phase10 repair: package-name fallback would classify
            // a server/stub process as Main. Ask the framework
            // (API 28+) by reflection, else read /proc/self/cmdline.
            try {
                Object name = Class.forName("android.app.Application")
                        .getMethod("getProcessName").invoke(null);
                if (name instanceof String && !((String) name).isEmpty()) {
                    processName = (String) name;
                }
            } catch (Throwable ignored) {
            }
        }
        if (processName == null) {
            java.io.FileInputStream in = null;
            try {
                in = new java.io.FileInputStream("/proc/self/cmdline");
                byte[] raw = new byte[256];
                int read = in.read(raw);
                int end = 0;
                while (end < read && raw[end] != 0) {
                    end++;
                }
                if (end > 0) {
                    processName = new String(raw, 0, end, "UTF-8");
                }
            } catch (Throwable ignored) {
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        if (processName == null || processName.isEmpty()) {
            processName = context.getPackageName();
        }
        return processName;
    }

    public static boolean is64Bit() {
        if (BuildCompat.isM()) {
            return Process.is64Bit();
        } else {
            return Build.CPU_ABI.equals("arm64-v8a");
        }
    }

    private void initNotificationManager() {
        NotificationManager nm = (NotificationManager) BlackBoxCore.getContext().getSystemService(Context.NOTIFICATION_SERVICE);
        String CHANNEL_ONE_ID = BlackBoxCore.getContext().getPackageName() + ".blackbox_core";
        String CHANNEL_ONE_NAME = "blackbox_core";
        if (BuildCompat.isOreo()) {
            NotificationChannel notificationChannel = new NotificationChannel(CHANNEL_ONE_ID,
                    CHANNEL_ONE_NAME, NotificationManager.IMPORTANCE_HIGH);
            notificationChannel.enableLights(true);
            notificationChannel.setLightColor(Color.RED);
            notificationChannel.setShowBadge(true);
            notificationChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(notificationChannel);
        }
    }
}
