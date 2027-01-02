package top.niunaijun.blackbox.app;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.app.Service;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.location.Location;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.os.Binder;
import android.os.Build;
import android.os.ConditionVariable;
import android.os.Environment;
import android.os.Process;
import android.os.Handler;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Looper;
import android.os.RemoteException;
import android.os.StrictMode;
import android.text.TextUtils;
import android.webkit.WebView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.security.Security;
import java.util.UUID;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

import black.android.app.ActivityThreadAppBindDataContext;
import black.android.app.BRActivity;
import black.android.app.BRActivityManagerNative;
import black.android.app.BRActivityThread;
import black.android.app.BRActivityThreadActivityClientRecord;
import black.android.app.BRActivityThreadAppBindData;
import black.android.app.BRActivityThreadNMR1;
import black.android.app.BRActivityThreadQ;
import black.android.app.BRContextImpl;
import black.android.app.BRLoadedApk;
import black.android.app.BRService;
import black.android.content.BRBroadcastReceiver;
import black.android.content.BRContentProviderClient;
import black.android.graphics.BRCompatibility;
import black.android.security.net.config.BRNetworkSecurityConfigProvider;
import black.com.android.internal.content.BRReferrerIntent;
import black.dalvik.system.BRVMRuntime;
import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.canyie.pine.xposed.ModuleClassLoader;
import top.canyie.pine.xposed.PineXposed;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback;
import top.niunaijun.blackbox.app.dispatcher.AppServiceDispatcher;
import top.niunaijun.blackbox.core.CrashHandler;
import top.niunaijun.blackbox.core.IBActivityThread;
import top.niunaijun.blackbox.core.IOCore;
import top.niunaijun.blackbox.core.LibcHookConfig;
import top.niunaijun.blackbox.core.NativeCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.env.VirtualRuntime;
import top.niunaijun.blackbox.core.system.pm.PackageManagerCompat;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.entity.am.ReceiverData;
import top.niunaijun.blackbox.entity.pm.InstalledModule;
import top.niunaijun.blackbox.fake.delegate.AppInstrumentation;
import top.niunaijun.blackbox.fake.delegate.ContentProviderDelegate;
import top.niunaijun.blackbox.fake.frameworks.BXposedManager;
import top.niunaijun.blackbox.fake.hook.HookManager;
import top.niunaijun.blackbox.fake.hook.CameraCharacteristicsHook;
import top.niunaijun.blackbox.fake.hook.MicrophoneCharacteristicsHook;
import top.niunaijun.blackbox.fake.hook.SensorHook;
import top.niunaijun.blackbox.fake.hook.WebViewUserAgentHook;
import top.niunaijun.blackbox.fake.hook.Patch110IdentityHook;
import top.niunaijun.blackbox.fake.hook.Patch124ChromiumPackageHook;
import top.niunaijun.blackbox.fake.hook.Patch111NetworkCallbackHook;
import top.niunaijun.blackbox.fake.hook.Patch125BatteryRamHook;
import top.niunaijun.blackbox.fake.hook.Patch125TelephonyGetterHook;
import top.niunaijun.blackbox.fake.hook.Patch126IdentityHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.Patch136KeyStoreAliasHook;
import top.niunaijun.blackbox.fake.hook.Patch136GetpropExecHook;
import top.niunaijun.blackbox.fake.hook.Patch136GpuRendererHook;
import top.niunaijun.blackbox.fake.hook.Patch136PickerUriHook;
import top.niunaijun.blackbox.fake.hook.Patch127Marker;
import top.niunaijun.blackbox.fake.hook.Patch129Marker;
import top.niunaijun.blackbox.fake.service.HCallbackProxy;
import top.niunaijun.blackbox.hotfix.HotfixManager;
import top.niunaijun.blackbox.xposed.LibXposedLoader;
import top.niunaijun.blackbox.utils.NativeUtils;
import top.niunaijun.blackbox.utils.Reflector;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.WebViewTrichromeDex;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.ContextCompat;
import top.niunaijun.blackbox.utils.compat.StrictModeCompat;

/**
 * Created by Milk on 3/31/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BActivityThread extends IBActivityThread.Stub {
    public static final String TAG = "BActivityThread";

    /**
     * Patch 116: Patch 110 property key set, built once at class
     * load (buildPatch110PropertyKeys). Declared first so it is
     * initialized before any other static state in this class;
     * isPatch110PropertyKey is then a plain set lookup on the
     * SystemProperties hot path, with no per-call allocation.
     */
    private static final HashSet<String> PATCH110_PROPERTY_KEYS =
            buildPatch110PropertyKeys();

    private static BActivityThread sBActivityThread;
    /**
     * Patch 72 (R28): the fake virtual UID, cached eagerly at
     * initProcess() time — the first moment the clone's identity
     * (userId + appId) is known in this process. OsStub.getFakeUid()
     * reads this instead of waiting for bindApplication (isInit()),
     * so getuid()/stat return the fake UID from clone start, not
     * the real host UID. -1 while no AppConfig has arrived (only
     * framework/host code runs in that window). Never cleared:
     * initProcess() runs once per clone identity, and the
     * DeathRecipient that nulls mAppConfig must not revive the
     * host UID for a still-running clone.
     */
    private static volatile int sFakeUid = -1;
    private AppBindData mBoundApplication;
    private Application mInitialApplication;
    private AppConfig mAppConfig;
    private String mBoundPackageName;
    private final List<ProviderInfo> mProviders = new ArrayList<>();
    private final Handler mH = BlackBoxCore.get().getHandler();
    private static final Object mConfigLock = new Object();
    // Patch 139 step 2: serializes initProcess calls against
    // each other ONLY. The init tail (watchdog start, stage
    // mark append, snapshot preload file read, HookAudit
    // marker, linkToDeath) used to run under mConfigLock, so
    // one stalled file operation there parked every
    // getAppConfig() caller -- main thread, watchdog, every
    // OsStub scope decision -- for the whole stall (Patch
    // 137/138 phone ANR: watchdog-start, then silence).
    // mConfigLock is now held only to check/publish identity.
    // Lock order: mInitLock -> mConfigLock (briefly, in
    // getAppConfig/publish); nothing holding mConfigLock ever
    // takes mInitLock, so no cycle.
    private final Object mInitLock = new Object();

    /**
     * Patch 136 step 4: inner install failures of the fake.*
     * install sites below. Those methods catch each inner Pine
     * hook / redirect failure themselves (one failure must not
     * take the others down), so the outer site used to record
     * OK merely because the method returned — a false OK the
     * launch gate then trusted. Now every inner catch notes
     * its failure here, and the outer site records FAILED
     * (naming the inner hooks) when this list is non-empty.
     * Install sites run sequentially on the bind thread; the
     * list is cleared by recordInnerHookResult and by every
     * outer catch, so one site can never contaminate the next.
     */
    private final List<String> mInnerHookFailures = new ArrayList<>();

    private void noteInnerHookFailure(String name, Throwable e) {
        try {
            mInnerHookFailures.add(name + " ("
                    + (e == null ? "unknown"
                            : e.getClass().getSimpleName()) + ")");
        } catch (Throwable ignored) {
        }
    }

    /** Patch 136 step 5: a helper that silently skips its
     * redirect (no table row / no profile value, REAL file
     * stays) is a failure, not a success — note it so the
     * outer site records FAILED instead of a false OK.
     * BY_DESIGN skips (path absent on this phone, early
     * install already served) do not call this. */
    private void noteInnerSkip(String name, String reason) {
        try {
            mInnerHookFailures.add(name + " skipped: " + reason);
        } catch (Throwable ignored) {
        }
    }

    /** Record the honest result of one fake.* install site. */
    private void recordInnerHookResult(String key, String okReason) {
        if (mInnerHookFailures.isEmpty()) {
            HookHealth.recordOk(key, okReason);
        } else {
            StringBuilder names = new StringBuilder();
            for (String failure : mInnerHookFailures) {
                if (names.length() > 0) {
                    names.append(", ");
                }
                names.append(failure);
            }
            HookHealth.recordFailed(key, new IllegalStateException(
                    "inner install failed: " + names));
        }
        mInnerHookFailures.clear();
    }

    /**
     * Final-audit inner honesty for wrapper install() sites:
     * snapshot HookAudit's inner install-failure count before
     * install(), then record FAILED (gate-blocking) when it
     * grew, OK only when no inner hook failed.
     */
    private int innerFailureSnapshot() {
        return HookAudit.installFailureCount();
    }

    private void recordWrapperInstallResult(String key, int before) {
        int failed = HookAudit.installFailureCount() - before;
        if (failed > 0) {
            HookHealth.recordFailed(key, new IllegalStateException(
                    failed + " inner install failure(s); see Hook audit"));
        } else {
            HookHealth.recordOk(key,
                    "install() returned, no inner install failures");
        }
    }

    public static boolean isThreadInit() {
        return sBActivityThread != null;
    }

    public static BActivityThread currentActivityThread() {
        if (sBActivityThread == null) {
            synchronized (BActivityThread.class) {
                if (sBActivityThread == null) {
                    sBActivityThread = new BActivityThread();
                }
            }
        }
        return sBActivityThread;
    }

    public static AppConfig getAppConfig() {
        synchronized (mConfigLock) {
            return currentActivityThread().mAppConfig;
        }
    }

    public static List<ProviderInfo> getProviders() {
        return currentActivityThread().mProviders;
    }

    public static String getAppProcessName() {
        if (getAppConfig() != null) {
            return getAppConfig().processName;
        } else if (currentActivityThread().mBoundApplication != null) {
            return currentActivityThread().mBoundApplication.processName;
        } else {
            return null;
        }
    }

    public static String getAppPackageName() {
        if (getAppConfig() != null) {
            return getAppConfig().packageName;
        } else if (currentActivityThread().mInitialApplication != null) {
            return currentActivityThread().mInitialApplication.getPackageName();
        } else {
            return null;
        }
    }

    public static Application getApplication() {
        return currentActivityThread().mInitialApplication;
    }

    /**
     * 虚拟应用 Application 在极早期调用（如 Application attach 完成前收到广播/绑定请求）
     * 时可能尚未赋值，直接 getApplication().getClassLoader() 会 NPE。
     * 此时退回宿主 ClassLoader，保证 BlackBox 自身 record 类能正常反序列化。
     */
    public static ClassLoader getAppClassLoader() {
        Application application = getApplication();
        if (application != null) {
            return application.getClassLoader();
        }
        return BlackBoxCore.getContext().getClassLoader();
    }

    public static int getAppPid() {
        return getAppConfig() == null ? -1 : getAppConfig().bpid;
    }

    public static int getBUid() {
        return getAppConfig() == null ? BUserHandle.AID_APP_START : getAppConfig().buid;
    }

    public static int getBAppId() {
        return BUserHandle.getAppId(getBUid());
    }

    /**
     * Patch 72 (R28): the fake UID OsStub.getFakeUid() returns, or
     * -1 when this process has no clone identity yet (before
     * initProcess delivers the AppConfig). The appId — the same
     * value getBAppId() and ApplicationInfo.uid carry — deliberately,
     * so Process.myUid(), getPackageUid() and ApplicationInfo.uid
     * agree for every user. (The full per-user UID
     * userId * 100000 + appId would be the Android-correct value,
     * but it would disagree with ApplicationInfo.uid for user > 0;
     * switching is the one-line change sFakeUid =
     * BUserHandle.getUid(appConfig.userId, appConfig.buid) in
     * initProcess below.)
     */
    public static int getFakeUid() {
        return sFakeUid;
    }

    public static int getCallingBUid() {
        return getAppConfig() == null ? BlackBoxCore.getHostUid() : getAppConfig().callingBUid;
    }

    public static int getUid() {
        return getAppConfig() == null ? -1 : getAppConfig().uid;
    }

    public static int getUserId() {
        return getAppConfig() == null ? 0 : getAppConfig().userId;
    }

    public void initProcess(AppConfig appConfig) {
        // Patch 139 step 2: whole init serialized on mInitLock
        // (concurrent init calls keep their old order), but
        // mConfigLock is held only for the reject check and
        // the identity publish. The tail's file IO runs with
        // mConfigLock free, so a stall there no longer parks
        // main/watchdog/OsStub callers behind it -- and the
        // Patch 139 watchdog can dump the stuck binder stack.
        synchronized (mInitLock) {
            synchronized (mConfigLock) {
                if (this.mAppConfig != null
                        && (!this.mAppConfig.packageName.equals(appConfig.packageName)
                                || this.mAppConfig.userId != appConfig.userId)) {
                    // Patch164 step2: recycled slot for another
                    // package/user must never run with prior
                    // profile holder. Kill; server respawns.
                    android.os.Process.killProcess(
                            android.os.Process.myPid());
                    throw new RuntimeException("reject init process: " + appConfig.processName + ", this process is : " + this.mAppConfig.processName);
                }
            }
            // Watchdog + stage mark + snapshot preload BEFORE
            // publishing identity: their file IO (flag read,
            // COLD append, snapshot read) then runs while the
            // OsStub scope is still dormant (own package not
            // yet known), instead of through the scope/alias
            // decision under mConfigLock, and the profile
            // snapshot is seeded before any other thread can
            // observe the identity and ask for profile values.
            // Patch 117: arm the ANR watchdog at the earliest
            // identity point, before bindApplication, so a stall
            // during bind/hook-install is captured too. Idempotent,
            // fail-open, Diagnostics-gated (see Patch117Watchdog).
            Patch117Watchdog.start(appConfig.packageName, appConfig.processName);
            Patch117Watchdog.mark("initProcess");
            // Patch 127: early profile snapshot preload. The
            // identity (userId) is known here, before bind and
            // before any hook installs, so seed the holder and
            // the timezone and locale snapshot from the plain
            // per-user snapshot file the host wrote on launch.
            // Plain file read only inside the load; side
            // effects stay in the loader at their current
            // place. Missing or corrupt snapshot seeds nothing
            // and the current path runs unchanged. Never
            // throws out of init.
            try {
                Patch127Snapshot.preloadGuest(appConfig.userId, isInit());
            } catch (Throwable e) {
                Patch127Marker.mark("Snapshot.preload.fallback", "REAL",
                        "initProcess " + e.getClass().getSimpleName());
            }
            synchronized (mConfigLock) {
                if (this.mAppConfig != null && !this.mAppConfig.packageName.equals(appConfig.packageName)) {
                    // Another init published a different
                    // package while this tail ran (only
                    // possible if mInitLock was bypassed);
                    // never overwrite a live identity.
                    throw new RuntimeException("reject init process: " + appConfig.processName + ", this process is : " + this.mAppConfig.processName);
                }
                this.mAppConfig = appConfig;
                // Patch 72 (R28): cache the fake UID eagerly, the
                // moment the identity is known -- before bindApplication
                // and before any clone code runs. AppConfig.buid is the
                // appId, cached as-is deliberately: it is the value
                // getBAppId() and ApplicationInfo.uid carry, so
                // Process.myUid(), getPackageUid() and ApplicationInfo.uid
                // agree for every user. (The full per-user UID
                // userId * 100000 + appId would be the Android-correct value,
                // but it would disagree with ApplicationInfo.uid for user > 0.)
                // One recordPine line, once per process, so the phone
                // export proves the cache was set.
                sFakeUid = appConfig.buid;
            }
            try {
                HookAudit.recordPine("BActivityThread.initProcess", "FAKE",
                        "fakeUid=" + sFakeUid);
            } catch (Throwable ignored) {
                // Never throw out of init (recordPine itself never
                // throws; this is belt-and-braces).
            }
            final AppConfig initConfig = appConfig;
            IBinder iBinder = asBinder();
            try {
                iBinder.linkToDeath(new DeathRecipient() {
                    @Override
                    public void binderDied() {
                        synchronized (mConfigLock) {
                            try {
                                iBinder.linkToDeath(this, 0);
                            } catch (RemoteException ignored) {
                                // Patch 95: খালি catch-এ লগ — binderDied-এর
                                // ভেতরে re-link ব্যর্থ হলে মৃত্যু-নোটিশ আর
                                // আসবে না, সেটা নীরবে হারানো যাবে না।
                                Slog.e(TAG, "initProcess: re-linkToDeath failed in binderDied", ignored);
                            }
                            // Patch 139 step 2: linkToDeath now
                            // runs outside mConfigLock, so a death
                            // notice can arrive while a later init
                            // is publishing; only clear the
                            // identity this recipient was for.
                            if (mAppConfig == initConfig) {
                                mAppConfig = null;
                            }
                        }
                    }
                }, 0);
            } catch (RemoteException e) {
                e.printStackTrace();
            }
        }
    }

    public boolean isInit() {
        return mBoundApplication != null;
    }

    public Service createService(ServiceInfo serviceInfo, IBinder token) {
        // Patch 117: WebView renderer bind stage mark (service
        // creation is rare; the name check is two contains()).
        try {
            if (serviceInfo != null && serviceInfo.name != null
                    && (serviceInfo.name.contains("SandboxedProcessService")
                    || serviceInfo.name.contains("WebView"))) {
                Patch117Watchdog.mark("renderer-service:" + serviceInfo.name);
            }
        } catch (Throwable ignored) {
            // Instrumentation only.
        }
        if (!BActivityThread.currentActivityThread().isInit()) {
            BActivityThread.currentActivityThread().bindApplication(serviceInfo.packageName, serviceInfo.processName);
        }
        // Patch 59: handleBindApplication may have bailed early
        // (packageInfo null — its HookAudit ERROR line names the
        // package). mBoundApplication is then still null, and the
        // next line would NPE on mBoundApplication.info — the same
        // crash, one line later. Return null instead: returning null
        // is the established failure path here (instantiation
        // failure below does the same), and AppServiceDispatcher
        // .getOrCreateService/onBind treat a null service as a
        // failed bind (null binder) instead of killing the process.
        if (!BActivityThread.currentActivityThread().isInit()) {
            Slog.e(TAG, "Unable to create service " + serviceInfo.name
                    + ": bind failed, package not installed in this virtual user: "
                    + serviceInfo.packageName);
            HookAudit.recordPine("BActivityThread.createService", "ERROR",
                    "bind failed, service not created: " + serviceInfo.packageName
                            + "/" + serviceInfo.name);
            return null;
        }
        ClassLoader classLoader = BRLoadedApk.get(mBoundApplication.info).getClassLoader();
        Service service;
        try {
            service = (Service) classLoader.loadClass(serviceInfo.name).newInstance();
        } catch (Exception e) {
            e.printStackTrace();
            Slog.e(TAG, "Unable to instantiate service " + serviceInfo.name
                    + ": " + e.toString());
            // Patch 105 (P105-2): the same failure, one line, to the
            // AppLogger diary (filesDir/diagnostics
            // /clonelab-diagnostics.log). The printStackTrace above
            // goes only to logcat (System.err) and the Slog line only
            // to logcat — neither reaches the diary, so the #28 audit
            // read "CNFE = 0" from the diary while the CNFE was
            // happening all along (System.err lines are invisible to
            // the diary, and the #28 System Logcat window was blind).
            // One single-line entry (e.toString(), no stack trace):
            // the full stack stays in logcat / the System Logcat
            // section. Same direct-file pattern as
            // AppServiceDispatcher.appendDiaryLine (P104-2) — Bcore
            // cannot import com.clonelab.app.util.AppLogger — and it
            // never throws, so a diary failure cannot break the bind.
            // Failure path only, so the diary grows by one line per
            // failed instantiation, never per bind.
            appendDiaryLine("Patch105 Unable to instantiate service " + serviceInfo.name
                    + ": " + e.toString());
            return null;
        }

        try {
            Context context = BlackBoxCore.getContext().createPackageContext(
                    serviceInfo.packageName,
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY
            );
            BRContextImpl.get(context).setOuterContext(service);
            BRService.get(service).attach(
                    context,
                    BlackBoxCore.mainThread(),
                    serviceInfo.name,
                    token,
                    mInitialApplication,
                    BRActivityManagerNative.get().getDefault()
            );
            ContextCompat.fix(context);
            service.onCreate();
            return service;
        } catch (Exception e) {
            throw new RuntimeException(
                    "Unable to create service " + serviceInfo.name
                            + ": " + e.toString(), e);
        }
    }

    /**
     * Patch 105 (P105-2): append one line to the AppLogger diary
     * (filesDir/diagnostics/clonelab-diagnostics.log) — the file the
     * Diagnostics export reads. Same direct-file pattern as
     * AppServiceDispatcher.appendDiaryLine (P104-2): Bcore cannot
     * import com.clonelab.app.util.AppLogger (the app module depends
     * on Bcore, not vice versa), so this writes the file directly —
     * FileOutputStream in append mode, open/write/close per line, so
     * the line is on disk the moment the call returns. Best effort —
     * never throws. Used only on the createService failure path.
     */
    private static void appendDiaryLine(String line) {
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx == null || ctx.getFilesDir() == null) {
                return;
            }
            File dir = new File(ctx.getFilesDir(), "diagnostics");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File diary = new File(dir, "clonelab-diagnostics.log");
            try (FileOutputStream stream = new FileOutputStream(diary, true)) {
                stream.write((line + "\n").getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {
            // Diagnostics only — never break service creation.
        }
    }

    public JobService createJobService(ServiceInfo serviceInfo) {
        if (!BActivityThread.currentActivityThread().isInit()) {
            BActivityThread.currentActivityThread().bindApplication(serviceInfo.packageName, serviceInfo.processName);
        }
        // Patch 59: same guard as createService above — a bailed
        // handleBindApplication leaves mBoundApplication null, and
        // the next line would NPE on mBoundApplication.info.
        // Returning null is the established failure path.
        if (!BActivityThread.currentActivityThread().isInit()) {
            Slog.e(TAG, "Unable to create JobService " + serviceInfo.name
                    + ": bind failed, package not installed in this virtual user: "
                    + serviceInfo.packageName);
            HookAudit.recordPine("BActivityThread.createJobService", "ERROR",
                    "bind failed, JobService not created: " + serviceInfo.packageName
                            + "/" + serviceInfo.name);
            return null;
        }
        ClassLoader classLoader = BRLoadedApk.get(mBoundApplication.info).getClassLoader();
        JobService service;
        try {
            service = (JobService) classLoader.loadClass(serviceInfo.name).newInstance();
        } catch (Exception e) {
            e.printStackTrace();
            Slog.e(TAG, "Unable to create JobService " + serviceInfo.name
                    + ": " + e.toString());
            return null;
        }

        try {
            Context context = BlackBoxCore.getContext().createPackageContext(
                    serviceInfo.packageName,
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY
            );
            BRContextImpl.get(context).setOuterContext(service);
            BRService.get(service).attach(
                    context,
                    BlackBoxCore.mainThread(),
                    serviceInfo.name,
                    BActivityThread.currentActivityThread().getActivityThread(),
                    mInitialApplication,
                    BRActivityManagerNative.get().getDefault()
            );
            ContextCompat.fix(context);
            service.onCreate();
            service.onBind(null);
            return service;
        } catch (Exception e) {
            throw new RuntimeException(
                    "Unable to create JobService " + serviceInfo.name
                            + ": " + e.toString(), e);
        }
    }

    public void bindApplication(final String packageName, final String processName) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            final ConditionVariable conditionVariable = new ConditionVariable();
            BlackBoxCore.get().getHandler().post(() -> {
                handleBindApplication(packageName, processName);
                conditionVariable.open();
            });
            conditionVariable.block();
        } else {
            handleBindApplication(packageName, processName);
        }
    }

    // Patch 141: LoadedApk.makeApplication via direct reflection
    // so the guest Application instantiation failure keeps its
    // root cause. Never returns null: a null result or a thrown
    // cause is logged (logcat + HookAudit) and rethrown wrapped,
    // instead of the old silent-null NPE cascade.
    private static Application makeApplicationOrThrow(Object loadedApk,
                                                      String packageName,
                                                      String appClassName) {
        try {
            Method m = loadedApk.getClass().getDeclaredMethod(
                    "makeApplication", boolean.class, Instrumentation.class);
            m.setAccessible(true);
            Object app = m.invoke(loadedApk, false, null);
            if (app == null) {
                IllegalStateException e = new IllegalStateException(
                        "LoadedApk.makeApplication returned null for "
                                + packageName + " appClass=" + appClassName);
                Slog.e(TAG, "makeApplication returned null: pkg=" + packageName
                        + " appClass=" + appClassName, e);
                HookAudit.recordPine("BActivityThread.makeApplication", "ERROR",
                        "returned null pkg=" + packageName
                                + " appClass=" + appClassName);
                throw e;
            }
            return (Application) app;
        } catch (InvocationTargetException ite) {
            Throwable cause = ite.getTargetException() != null
                    ? ite.getTargetException() : ite;
            Slog.e(TAG, "makeApplication failed: pkg=" + packageName
                    + " appClass=" + appClassName
                    + " root=" + cause, cause);
            HookAudit.recordPine("BActivityThread.makeApplication", "ERROR",
                    "failed pkg=" + packageName + " appClass=" + appClassName
                            + " root=" + cause);
            throw new RuntimeException("Unable to instantiate application "
                    + appClassName + " (" + packageName + "): " + cause, cause);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            Slog.e(TAG, "makeApplication reflection failed: pkg=" + packageName
                    + " appClass=" + appClassName, e);
            HookAudit.recordPine("BActivityThread.makeApplication", "ERROR",
                    "reflection failed pkg=" + packageName
                            + " appClass=" + appClassName + " root=" + e);
            throw new RuntimeException("Unable to instantiate application "
                    + appClassName + " (" + packageName + "): " + e, e);
        }
    }

    public synchronized void handleBindApplication(String packageName, String processName) {
        if (isInit()) {
            // Patch164 step2: bound process reused for a
            // different package: kill instead of running
            // guest code under prior profile.
            if (mBoundPackageName != null
                    && !mBoundPackageName.equals(packageName)) {
                android.os.Process.killProcess(
                        android.os.Process.myPid());
            }
            return;
        }
        mBoundPackageName = packageName;
        // Patch 132: WebView renderer/infra bind. This process
        // binds as the WebView package in a sandboxed process;
        // its HookHealth begin() used to overwrite the guest
        // process's health file (per-user file) and its DataPath
        // probe recorded 35 FAILED rows every start. Suppress
        // health recording here and skip DataPath presentation
        // hooks below — Chromium in the renderer has no guest
        // Context path consumer. A guest :background process is
        // NOT matched (real guest code, needs DataPath), and a
        // user-cloned WebView main process is not matched either
        // (processName == packageName).
        final boolean patch132Renderer = AppSystemEnv.isWebViewPackage(packageName)
                && processName != null
                && !processName.equals(packageName);
        if (patch132Renderer) {
            HookHealth.suppressForThisProcess();
        }
        // Patch 39 (HookHealth phase-2 wiring): start of a clone start —
        // overwrite the per-user health file and re-seed every expected
        // key as SKIPPED, so a stale file from an older clone start
        // (including a process reuse) can never survive. begin() never
        // throws. Argument order is (userId, packageName).
        HookHealth.begin(getUserId(), packageName);
        // Patch 117 cold-start stage marks (Diagnostics-gated,
        // fail-open): bind-start -> hooks-installed -> providers
        // -> app-onCreate-done brackets where cold time goes.
        Patch117Watchdog.start(packageName, processName);
        Patch117Watchdog.mark("bind-start");
        try {
            CrashHandler.create();
        } catch (Throwable ignored) {
            // Patch 95: খালি catch-এ লগ — CrashHandler না বসলে পরের
            // ক্র্যাশের কোনো রেকর্ড থাকবে না।
            Slog.w(TAG, "handleBindApplication: CrashHandler.create failed for " + packageName, ignored);
        }

        PackageInfo packageInfo = BlackBoxCore.getBPackageManager().getPackageInfo(packageName, PackageManager.GET_PROVIDERS, BActivityThread.getUserId());
        // Patch 59: getPackageInfo CAN return null — Diagnostics #34
        // (Chamet, 12:02:39) crashed here with an NPE because :356
        // dereferenced it unguarded ("PackageInfo.applicationInfo on
        // a null object reference", bind to ProxyService$P3). Log the
        // missing package (name + process + user) so the next export
        // names it, and return early: without an ApplicationInfo
        // there is no package context to build, no providers to
        // register, nothing further this method can do. The bind
        // itself then fails gracefully in createService /
        // createJobService (they return null when !isInit() — the
        // dispatcher treats a null service as a failed bind, null
        // binder, instead of killing the process). Do NOT invent a
        // fake PackageInfo here — a missing package must stay
        // missing, loudly.
        if (packageInfo == null) {
            HookAudit.recordPine("BActivityThread.handleBindApplication", "ERROR",
                    "getPackageInfo returned null — bind skipped: package=" + packageName
                            + " process=" + processName + " user=" + BActivityThread.getUserId());
            return;
        }
        ApplicationInfo applicationInfo = packageInfo.applicationInfo;
        // Patch 60 (review R1): PackageInfo.applicationInfo can be
        // null even when PackageInfo is non-null (generatePackageInfo
        // returns a non-null PackageInfo with null applicationInfo
        // when the host getApplicationInfo throws). Dereferencing it
        // at the targetSdkVersion reads below would NPE exactly like
        // the :356 Chamet crash. Log and return early — without an
        // ApplicationInfo there is no package context to build;
        // createService / createJobService bail (return null) when
        // !isInit().
        if (applicationInfo == null) {
            HookAudit.recordPine("BActivityThread.handleBindApplication", "ERROR",
                    "applicationInfo null — bind skipped: package=" + packageName
                            + " process=" + processName + " user=" + BActivityThread.getUserId());
            return;
        }
        if (packageInfo.providers == null) {
            packageInfo.providers = new ProviderInfo[]{};
        }
        mProviders.addAll(Arrays.asList(packageInfo.providers));

        Object boundApplication = BRActivityThread.get(BlackBoxCore.mainThread()).mBoundApplication();

        Context packageContext = createPackageContext(applicationInfo);
        // Patch 60 (review R1): createPackageContext returns null
        // when the host createPackageContext throws (caught inside
        // it) — the assert below is a no-op in production, and the
        // next line (BRContextImpl.get(packageContext)) would NPE.
        // Log and return early; createService / createJobService
        // bail (return null) when !isInit().
        if (packageContext == null) {
            HookAudit.recordPine("BActivityThread.handleBindApplication", "ERROR",
                    "createPackageContext returned null — bind skipped: package=" + packageName
                            + " process=" + processName + " user=" + BActivityThread.getUserId());
            return;
        }
        Object loadedApk = BRContextImpl.get(packageContext).mPackageInfo();
        BRLoadedApk.get(loadedApk)._set_mSecurityViolation(false);
        // fix applicationInfo
        BRLoadedApk.get(loadedApk)._set_mApplicationInfo(applicationInfo);

        int targetSdkVersion = applicationInfo.targetSdkVersion;
        if (targetSdkVersion < Build.VERSION_CODES.GINGERBREAD) {
            StrictMode.ThreadPolicy newPolicy = new StrictMode.ThreadPolicy.Builder(StrictMode.getThreadPolicy()).permitNetwork().build();
            StrictMode.setThreadPolicy(newPolicy);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (targetSdkVersion < Build.VERSION_CODES.N) {
                StrictModeCompat.disableDeathOnFileUriExposure();
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WebView.setDataDirectorySuffix(getUserId() + ":" + packageName + ":" + processName);
        }
        // Patch 162: WebView data/cache/prefs paths under the
        // host data dir rewrite into this clone's virtual data
        // dir (IOCore/IO.cpp resolveAliasRoot). Pre-create the
        // virtual folders here, in the guest process before
        // any WebView use, so Chromium's parent-by-parent
        // mkdir cannot fail on the sunk host parent
        // (webview_data.lock ENOTDIR, Diagnostics #26).
        try {
            String webViewSuffix = getUserId() + ":" + packageName
                    + ":" + processName;
            File virtualDataDir = BEnvironment.getDataDir(
                    packageName, getUserId());
            File webViewDir = new File(virtualDataDir,
                    "app_webview_" + webViewSuffix);
            File webViewCacheDir = new File(virtualDataDir,
                    "cache/webview_" + webViewSuffix);
            File sharedPrefsDir = new File(virtualDataDir,
                    "shared_prefs");
            webViewDir.mkdirs();
            webViewCacheDir.mkdirs();
            sharedPrefsDir.mkdirs();
            // Patch220Fix1: Chromium quota/cookie/indexeddb
            // live under Default/; pre-create so quota DB
            // open does not fail/reset (login cookie loss).
            new File(webViewDir, "Default").mkdirs();
            // Patch222: IndexedDB/LevelDB subdirs; absent
            // parent made Chromium report indexeddb
            // prevented and page storage fail.
            new File(webViewDir,
                    "Default/IndexedDB").mkdirs();
            // Patch246: research (Chromium source) puts the
            // modern quota DB at Default/WebStorage/
            // QuotaManager (M103+); Patch245 looked at
            // Default/QuotaManager, so it never found it.
            // Pre-create WebStorage like the other profile
            // subdirs so Chromium's quota parent-create
            // cannot fail on the redirected path.
            File wsDir246 = new File(webViewDir,
                    "Default/WebStorage");
            boolean wsLink246 = false;
            try {
                File def246 = new File(webViewDir,
                        "Default");
                java.io.File[] check246 = {def246,
                        wsDir246};
                for (File c246 : check246) {
                    if (!c246.exists()) continue;
                    File canon246 = new File(c246
                            .getParentFile()
                            .getCanonicalFile(),
                            c246.getName());
                    if (!canon246.getCanonicalFile()
                            .equals(canon246
                            .getAbsoluteFile())) {
                        wsLink246 = true;
                    }
                }
            } catch (Throwable ignored246) {
                wsLink246 = true;
            }
            boolean ws246 = !wsLink246
                    && (wsDir246.mkdirs()
                    || wsDir246.isDirectory());
            HookAudit.recordPine("Patch246.DataDir",
                    "BY_DESIGN",
                    "suffix=" + webViewSuffix
                    + " webStorageDir=" + (ws246 ? 1 : 0)
                    + " defaultDir=" + (new File(webViewDir,
                    "Default").isDirectory() ? 1 : 0)
                    + " wsLink=" + (wsLink246 ? 1 : 0)
                    + " writable=" + (wsDir246
                    .canWrite() ? 1 : 0));
            new File(webViewDir,
                    "Default/Local Storage/leveldb")
                    .mkdirs();
            new File(webViewDir,
                    "Default/Session Storage").mkdirs();
            // Patch236.DohOff: Chromium built-in Secure DNS
            // (DoH) tries IPv6 UDP 443 with no IPv6 route
            // (log __21 errno=101) and the API call times
            // out at 30000ms. Before any WebView use, merge
            // dns_over_https.mode=off into Default/
            // Preferences so resolution uses the system
            // resolver (IPv4-first hooks apply). Only this
            // key is touched; unparseable file is left
            // alone; write is temp+rename.
            try {
                File prefs236 = new File(webViewDir,
                        "Default/Preferences");
                org.json.JSONObject root236;
                if (prefs236.isFile()
                        && prefs236.length() > 0
                        && prefs236.length() < 1048576) {
                    java.io.ByteArrayOutputStream bos236 =
                            new java.io
                                    .ByteArrayOutputStream();
                    java.io.FileInputStream fis236 =
                            new java.io.FileInputStream(
                                    prefs236);
                    try {
                        byte[] buf236 = new byte[8192];
                        int n236;
                        while ((n236 = fis236.read(buf236))
                                > 0) {
                            bos236.write(buf236, 0, n236);
                        }
                    } finally {
                        fis236.close();
                    }
                    root236 = new org.json.JSONObject(
                            new String(bos236.toByteArray(),
                                    "UTF-8"));
                } else if (!prefs236.exists()) {
                    root236 = new org.json.JSONObject();
                } else {
                    root236 = null;
                }
                if (root236 != null) {
                    org.json.JSONObject doh236 =
                            root236.optJSONObject(
                                    "dns_over_https");
                    if (doh236 == null) {
                        doh236 = new org.json.JSONObject();
                        root236.put("dns_over_https", doh236);
                    }
                    doh236.put("mode", "off");
                    // Patch243: same merge also writes
                    // net.quic_allowed=false and
                    // async_dns.enabled=false. Names are
                    // Chromium's (kQuicAllowed /
                    // kBuiltInDnsClientEnabled) but Android
                    // WebView may not register these prefs
                    // (Secure DNS/QUIC there are feature-
                    // gated), so effect is UNVERIFIED --
                    // unknown keys are harmless and the
                    // merge re-applies every bind. If QUIC
                    // does turn off, HTTP/3 falls back to
                    // TCP+TLS HTTP/2, the standard path.
                    // No UDP/443 fail-fast: logs show no
                    // QUIC traffic, and blocking UDP/443
                    // could break other clone traffic.
                    org.json.JSONObject net243 =
                            root236.optJSONObject("net");
                    if (net243 == null) {
                        net243 = new org.json.JSONObject();
                        root236.put("net", net243);
                    }
                    net243.put("quic_allowed", false);
                    org.json.JSONObject asyncDns243 =
                            root236.optJSONObject(
                                    "async_dns");
                    if (asyncDns243 == null) {
                        asyncDns243 =
                                new org.json.JSONObject();
                        root236.put("async_dns",
                                asyncDns243);
                    }
                    asyncDns243.put("enabled", false);
                    File tmp236 = new File(webViewDir,
                            "Default/Preferences.tmp236");
                    java.io.FileOutputStream fos236 =
                            new java.io.FileOutputStream(
                                    tmp236);
                    try {
                        fos236.write(root236.toString()
                                .getBytes("UTF-8"));
                    } finally {
                        fos236.close();
                    }
                    if (!tmp236.renameTo(prefs236)) {
                        tmp236.delete();
                        throw new java.io.IOException(
                                "rename failed");
                    }
                    Patch126Marker.mark("Patch236.DohOff",
                            "BY_DESIGN",
                            "dns_over_https mode=off");
                    Patch126Marker.mark("Patch243.Prefs",
                            "BY_DESIGN",
                            "quic_allowed=false "
                                    + "async_dns=false "
                                    + "written, WebView "
                                    + "effect UNVERIFIED");
                } else {
                    // Patch243: was a silent skip (prefs
                    // file >1MB or unparseable shape).
                    Patch126Marker.mark("Patch243.Prefs",
                            "ERROR",
                            "prefs merge skipped "
                                    + "unparseable-or-large");
                }
            } catch (Throwable t236) {
                Patch126Marker.mark("Patch236.DohOff",
                        "ERROR", "failed: "
                                + t236.getClass()
                                        .getSimpleName());
            }
            Slog.i(TAG, "Patch220Fix1.WebViewStorage dirs ready");
            if (!webViewDir.isDirectory()
                    || !webViewCacheDir.isDirectory()
                    || !sharedPrefsDir.isDirectory()) {
                Slog.e(TAG, "Patch162 WebView folder pre-create"
                        + " incomplete pkg=" + packageName);
            }
            // Patch 162: legacy host-dir WebView sweep runs
            // server-side in BProcessManagerService before
            // bind, NOT here: in the guest the IO redirect is
            // already active, so a host-path delete would be
            // rewritten into the virtual folder and wipe the
            // live WebView data instead of the legacy folder.
        } catch (Throwable t) {
            Slog.e(TAG, "Patch162 WebView folder pre-create failed", t);
        }

        VirtualRuntime.setupRuntime(processName, applicationInfo);

        BRVMRuntime.get(BRVMRuntime.get().getRuntime()).setTargetSdkVersion(applicationInfo.targetSdkVersion);
        if (BuildCompat.isS()) {
            BRCompatibility.get().setTargetSdkVersion(applicationInfo.targetSdkVersion);
        }

        NativeCore.init(Build.VERSION.SDK_INT);
        // 用户可对指定应用禁用 libc GOT hook（反作弊兼容开关），需在 enableIO 前设置
        final boolean patch234LibcHook =
                !LibcHookConfig.isDisabled(getUserId(), packageName);
        NativeCore.enableLibcHook(patch234LibcHook);
        // Unity 安装位置校验补丁：纯文件改写，与上面的 hook 开关无关，
        // 保证“清空所有 hook 痕迹”的应用也能正常启动 Unity 游戏
        try {
            NativeCore.patchUnityCompat(BEnvironment.getAppLibDir(packageName).getAbsolutePath());
        } catch (Throwable ignored) {
        }
        assert packageContext != null;
        IOCore.get().enableRedirect(packageContext, applicationInfo);
        // Patch234: build/install proof that fires at bind,
        // before any DNS call, in EVERY clone process incl.
        // the WebView renderer (whose HookHealth file is
        // suppressed, Patch132). HookAudit file = export-
        // visible regardless of the LiveTrace flag; the
        // native side adds Patch234.DnsInstall slot counts
        // (dns/fornet/res/conn) on install + rescans. Role
        // distinguishes renderer from guest/browser process;
        // libcHook=off means the GOT hook was opted out for
        // this package, so no native DNS reorder can fire.
        try {
            HookAudit.recordPine("Patch234.DnsInstall", "BY_DESIGN",
                    "channel=java-bind role="
                            + (patch132Renderer ? "renderer" : "guest")
                            + " process=" + processName
                            + " libcHook="
                            + (patch234LibcHook ? "on" : "off"));
        } catch (Throwable ignored234) {
        }
        // Patch 129: early cpuinfo and cpufreq redirects, right
        // after enableRedirect and before every other hook
        // install, so a native read in the bind window already
        // sees the profile files instead of the real ones. Only
        // that subset moves; every other fake file keeps its
        // late install in fakeProcIdentityFiles. Gated inside
        // on the Patch 127 snapshot seed for this user; without
        // it nothing installs here and the late path runs
        // unchanged. Plain file writes and addRedirect only:
        // no WebView, PackageManager or binder touch.
        installEarlyCpuIdentityFiles();
        // Patch 39 (HookHealth phase-2 wiring): one recorder call per
        // install site. The fake.* methods are void and swallow their
        // inner failures (an inner Pine install failure is a HookAudit
        // ERROR line), so OK here means "returned without throwing",
        // not a per-hook success proof — the reason says so.
        if (!BuildCompat.isR()) {
            HookHealth.recordSkipped("fake.fakeStorageManagerStatus",
                    "requires Android 11");
        } else {
            try {
                fakeStorageManagerStatus();
                recordInnerHookResult("fake.fakeStorageManagerStatus", "inner Pine hook installed");
            } catch (Throwable e) {
                mInnerHookFailures.clear(); HookHealth.recordFailed("fake.fakeStorageManagerStatus", e);
            }
        }
        try {
            fakeWidevineDeviceId();
            recordInnerHookResult("fake.fakeWidevineDeviceId", "both MediaDrm Pine hooks installed");
        } catch (Throwable e) {
            mInnerHookFailures.clear(); HookHealth.recordFailed("fake.fakeWidevineDeviceId", e);
        }
        try {
            fakeWlanMac();
            recordInnerHookResult("fake.fakeWlanMac", "both NetworkInterface Pine hooks installed");
        } catch (Throwable e) {
            mInnerHookFailures.clear(); HookHealth.recordFailed("fake.fakeWlanMac", e);
        }
        // Patch 55 (measurement only — log-only diagnostics for the
        // Machat "Network not stable" toast; no hook, fake or feature
        // is changed, disabled or removed here). The method records
        // its own per-hook HookHealth lines (OK / SKIPPED / FAILED),
        // so OK here means only "installPatch55NetworkDiagnostics()
        // returned", not that every inner Pine hook landed — the
        // reason says so.
        try {
            installPatch55NetworkDiagnostics();
            HookHealth.recordOk("net.Patch55Diagnostics",
                    "returned (inner Pine failure, if any, is a HookAudit ERROR line; per-hook status is on the net.* keys)");
        } catch (Throwable e) {
            HookHealth.recordFailed("net.Patch55Diagnostics", e);
        }
        // Patch 61 (measurement only — log-only diagnostics for the
        // Machat "Network not stable" toast; hooks Mako's Dart
        // login-gate functions from inside the clone process and
        // logs which failure mode fires — no behavior change, no
        // faking, no fix). Unlike Patch 55, the method records its
        // own mako.Gate.install line (OK / SKIPPED-not-Mako /
        // FAILED), so this wrapper records nothing on success —
        // a recordOk here would overwrite the method's SKIPPED
        // for every non-Mako package. Only a throw out of the
        // method itself (it catches Throwable internally, so this
        // should never fire) is recorded FAILED here.
        try {
            installPatch61MakoGateDiagnostics(packageName);
        } catch (Throwable e) {
            HookHealth.recordFailed("mako.Gate.install", e);
        }
        // Patch 71 FIX: answer the GAID (Advertising ID) inside the
        // clone without ever calling Google Play Services. Root
        // cause (audit-proven): Mako's platformUid -> the
        // advertising_id plugin -> AdvertisingIdClient.
        // getAdvertisingIdInfo -> the GMS availability gate reads
        // gms/vending PackageInfo WITH signature flags, CloneLab's
        // fakes carry NULL signatures, GoogleSignatureVerifier
        // fails, availability = 9 (SERVICE_INVALID) ->
        // IOException("Google Play services not available") in
        // milliseconds -> the plugin posts the error -> platformUid
        // throws -> onRequest catches it (0xeb86a0) -> next()
        // WITHOUT baseUrl -> "No host specified in URI" -> toast.
        // This Pine hook (installed for every app, not Mako-only)
        // returns a stable per-user GAID and never calls the real
        // client, so the signature gate and the broken virtual-GMS
        // bind are both bypassed. The guest ClassLoader is the
        // app's own loader (packageContext.getClassLoader()) — the
        // GMS classes live in the app dex, NOT the host loader.
        // The method records its own HookHealth line (OK / SKIPPED
        // / FAILED), so this wrapper records nothing on success.
        try {
            installPatch71GaidHook(packageContext.getClassLoader());
        } catch (Throwable e) {
            HookHealth.recordFailed("fake.GaidHook", e);
        }
        // Patch214: FusedLocationProviderClient profile answer.
        // GMS bind unavailable in clone (fake gms signatures) ->
        // ApiException 17 crash in apps that getResult() without
        // handling. Answer profile location, never real GMS.
        try {
            installPatch214LocationHook(packageContext.getClassLoader());
        } catch (Throwable e) {
            HookHealth.recordFailed("fake.LocationHook", e);
        }
        // Patch 72 FIX: answer the Firebase Installation ID (FID)
        // inside the clone without ever calling Firebase. Root
        // cause (see NOT_DONE.md, Audit 8): the FID is currently
        // NOT faked — the app gets a fresh random one per clone
        // install, not tied to the profile, so every Firebase
        // backend (Analytics, Crashlytics, Remote Config, FCM)
        // sees a per-install value instead of a stable per-user
        // one. This Pine hook (installed for every app, not
        // Mako-only) returns a completed Task carrying a stable
        // per-user FID and never calls the real SDK, so no
        // registration network call is made for the fake ID. The
        // guest ClassLoader is the app's own loader
        // (packageContext.getClassLoader()) — the Firebase classes
        // live in the app dex, NOT the host loader (same as P71).
        // The method records its own HookHealth lines (OK / SKIPPED
        // / FAILED, one key per API), so this wrapper records
        // nothing on success.
        try {
            installPatch72FirebaseHook(packageContext.getClassLoader());
        } catch (Throwable e) {
            HookHealth.recordFailed("fake.FirebaseHook", e);
        }
        // Patch 73 (STORAGE — Java StatFs + randomized free space):
        // P72's native statvfs hook covers only the app's own /data
        // libs; Java android.os.StatFs routes through /apex libcore
        // (Os.statvfs), which the GOT patcher never sees, so Java
        // callers still read the real host totals. This Pine hook on
        // android.system.Os.statvfs (the single choke point every
        // StatFs getter reads through — see installPatch73StatFsHook)
        // returns the same per-profile fake totals as the native
        // hook, and pushes the profile (total + base free) to the
        // native hook so the two can never disagree on the total.
        // Installed for every app (not Mako-only). The method records
        // its own HookHealth line (OK / SKIPPED / FAILED), so this
        // wrapper records nothing on success.
        try {
            installPatch73StatFsHook();
        } catch (Throwable e) {
            HookHealth.recordFailed("fake.StatFsHook", e);
        }
        // Patch 72 (Item 1: DATA PATH HIDING) — make the clone see
        // /data/user/<hostUid>/<pkg>/... instead of the CloneLab
        // blackbox data path. Must run AFTER IOCore.enableRedirect
        // above (the install probes for the reverse redirect rule
        // and installs nothing if it is missing) and BEFORE
        // makeApplication below (no app code may ever see a real
        // path). The method records its own HookHealth lines
        // (OK / SKIPPED / FAILED per hook), so this wrapper records
        // nothing on success. installPatch72DataPathHooks catches
        // Throwable internally and never throws, so this catch is
        // belt-and-braces only — it must not overwrite the per-hook
        // lines the method already recorded.
        // Patch 80: the File.get*Space profile fake rides inside
        // this install (same MethodHook as the P72 path swap — see
        // hookPatch72FileMethod), not a second Pine.hook.
        try {
            if (!patch132Renderer) {
                installPatch72DataPathHooks(packageName, applicationInfo.dataDir);
            }
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 72: installPatch72DataPathHooks threw", e);
            HookAudit.recordPine("Patch72.DataPath.install", "ERROR", "threw: " + e);
        }
        try {
            fakeSystemProperties();
            recordInnerHookResult("fake.fakeSystemProperties", "all SystemProperties Pine hooks installed");
        } catch (Throwable e) {
            mInnerHookFailures.clear(); HookHealth.recordFailed("fake.fakeSystemProperties", e);
        }
        // Patch 24 (Audit 8 §1): fake WebView User-Agent per user.
        // Must run after WebView.setDataDirectorySuffix above
        // (reading the real default UA initialises the provider)
        // and before any app code creates a WebView.
        // Patch 39 (HookHealth phase-2 wiring): install() is void and
        // its inner Pine hooks each try/catch internally, so OK here
        // means only "install() returned", not that every inner Pine
        // hook succeeded — the reason says so.
        // Patch 124 (item B): Chromium ApkInfo embedding name.
        // Install before any WebView creation so the first
        // Context.getPackageName() Chromium reads is the guest.
        try {
            int innerBefore = innerFailureSnapshot();
            Patch124ChromiumPackageHook.install();
            recordWrapperInstallResult("pine.Patch124ChromiumPackageHook.install", innerBefore);
        } catch (Throwable e) {
            HookHealth.recordFailed(
                    "pine.Patch124ChromiumPackageHook.install", e);
        }
        try {
            int innerBefore = innerFailureSnapshot();
            // Patch252: pass the guest loader so
            // webview_flutter pigeon marker hooks resolve
            // before Dart can add a JavaScript channel.
            // Nested try: a loader failure must fall back
            // to install(null), never skip install.
            ClassLoader guestLoader252 = null;
            try {
                guestLoader252 = packageContext == null
                        ? null : packageContext
                                .getClassLoader();
            } catch (Throwable ignored252) {
                guestLoader252 = null;
            }
            WebViewUserAgentHook.install(guestLoader252);
            recordWrapperInstallResult("pine.WebViewUserAgentHook.install", innerBefore);
        } catch (Throwable e) {
            HookHealth.recordFailed("pine.WebViewUserAgentHook.install", e);
        }
        // Patch 32 (research Group 10): camera/mic CHARACTERISTICS
        // per user — what the camera/mic IS, not the content (that
        // was C Lab, Patch 30, removed in Patch 44). Hooks only; no
        // value is read at install time (the profile loads later, in
        // onBeforeCreateApplication) — values resolve at call time.
        // Patch 39 (HookHealth phase-2 wiring): install() is void and
        // its inner Pine hooks each try/catch internally, so OK here
        // means only "install() returned", not that every inner Pine
        // hook succeeded — the reason says so.
        try {
            int innerBefore = innerFailureSnapshot();
            CameraCharacteristicsHook.install();
            recordWrapperInstallResult("pine.CameraCharacteristicsHook.install", innerBefore);
        } catch (Throwable e) {
            HookHealth.recordFailed("pine.CameraCharacteristicsHook.install", e);
        }
        try {
            int innerBefore = innerFailureSnapshot();
            MicrophoneCharacteristicsHook.install();
            recordWrapperInstallResult("pine.MicrophoneCharacteristicsHook.install", innerBefore);
        } catch (Throwable e) {
            HookHealth.recordFailed("pine.MicrophoneCharacteristicsHook.install", e);
        }
        // Patch 35: sensor inventory + values per user — hooks only;
        // no value is read at install time (the profile loads later,
        // in onBeforeCreateApplication) — values resolve at call time.
        // Patch 39 (HookHealth phase-2 wiring): same "install()
        // returned" limit as the camera/mic hooks above.
        try {
            int innerBefore = innerFailureSnapshot();
            SensorHook.install();
            recordWrapperInstallResult("pine.SensorHook.install", innerBefore);
        } catch (Throwable e) {
            HookHealth.recordFailed("pine.SensorHook.install", e);
        }
        // Patch 110 (safe fingerprint hooks): screen-metrics
        // consistency, system-feature list, App Set ID / FCM token /
        // Analytics app_instance_id. Hooks only; values resolve at
        // call time from the loaded profile. The guest loader is
        // needed for the GMS/Firebase classes in the app dex (same
        // as P71/P72). install() records its own HookHealth lines.
        try {
            Patch110IdentityHook.install(packageContext.getClassLoader());
        } catch (Throwable e) {
            HookHealth.recordFailed("fake.Patch110IdentityHook.install", e);
        }
        // Patch 111 item 2: NetworkCallback delivery scrub via
        // WifiInfo/LinkProperties getter hooks (registration and
        // unregistration untouched). Hooks only; values resolve
        // at call time.
        try {
            int innerBefore = innerFailureSnapshot();
            Patch111NetworkCallbackHook.install();
            recordWrapperInstallResult("fake.Patch111NetworkCallbackHook.install", innerBefore);
        } catch (Throwable e) {
            HookHealth.recordFailed(
                    "fake.Patch111NetworkCallbackHook.install", e);
        }
        // Patch 125: telephony getter scrub plus battery and RAM
        // consistency. Hooks only; values resolve at call time
        // and every inner hook installs or skips on its own, so
        // a failure here cannot break bind, login or calls.
        try {
            int innerBefore = innerFailureSnapshot();
            Patch125TelephonyGetterHook.install();
            recordWrapperInstallResult("fake.Patch125TelephonyGetterHook.install", innerBefore);
        } catch (Throwable e) {
            HookHealth.recordFailed(
                    "fake.Patch125TelephonyGetterHook.install", e);
        }
        try {
            int innerBefore = innerFailureSnapshot();
            Patch125BatteryRamHook.install();
            recordWrapperInstallResult("fake.Patch125BatteryRamHook.install", innerBefore);
        } catch (Throwable e) {
            HookHealth.recordFailed(
                    "fake.Patch125BatteryRamHook.install", e);
        }

        // Patch 126: public API identity consistency hooks
        // (timezone and locale, Bluetooth, display mode, input
        // device, NFC, accessibility and usage lists, storage
        // stats, NetworkInfo extra info, eSIM, carrier config
        // and telephony object strings). Each inner hook
        // installs or skips on its own and values resolve at
        // call time, so a failure cannot break bind or calls.
        try {
            int innerBefore = innerFailureSnapshot();
            Patch126IdentityHook.install();
            recordWrapperInstallResult("fake.Patch126IdentityHook.install", innerBefore);
        } catch (Throwable e) {
            HookHealth.recordFailed(
                    "fake.Patch126IdentityHook.install", e);
        }

        // Patch 136 step 11 (partial): AndroidKeyStore alias
        // listing isolation only — aliases()/size()/
        // getCertificateAlias() afterCall filtering of the
        // reserved cl136:u<user>:<pkg>: namespace. The full
        // per-user+package prefix on get/generate is unsafe in
        // a small step (generation bypasses KeyStore via
        // KeyGenParameterSpec; existing unprefixed keys must
        // keep working), so those paths are untouched and a
        // failure here cannot break bind, login or calls.
        // install() records its own per-hook HookHealth lines.
        try {
            Patch136KeyStoreAliasHook.install();
        } catch (Throwable e) {
            HookHealth.recordFailed(
                    "fake.Patch136KeyStoreAliasHook.install", e);
        }

        // Patch 136 step 13: Java getprop exec channel.
        // ProcessBuilder.start + all Runtime.exec overloads:
        // a getprop command (direct or sh -c) is answered from
        // the same profile resolver as SystemProperties.get,
        // or blocked empty; every other exec passes through
        // untouched. install() records its own per-hook
        // HookHealth lines; a failure cannot break bind,
        // login or calls.
        try {
            Patch136GetpropExecHook.install();
        } catch (Throwable e) {
            HookHealth.recordFailed(
                    "fake.Patch136GetpropExecHook.install", e);
        }

        // Patch 136 step 14: Java GLES glGetString GPU
        // strings. The profile has no GPU field, so
        // GL_RENDERER/GL_VENDOR answer a neutral generic
        // pair and GL_VERSION keeps the real context's ES
        // level with the driver suffix dropped; afterCall
        // only, GL_EXTENSIONS untouched, so rendering is
        // not altered. install() records its own per-hook
        // HookHealth lines; a failure cannot break bind,
        // login or calls.
        try {
            Patch136GpuRendererHook.install();
        } catch (Throwable e) {
            HookHealth.recordFailed(
                    "fake.Patch136GpuRendererHook.install", e);
        }

        // Patch136 gap2: picker/share Uri recording for the
        // shared-storage guard. BeforeCall only, records
        // nothing without a verified system grant; a
        // failure leaves picker files blocked fail-safe
        // and cannot break bind, launch or calls.
        try {
            Patch136PickerUriHook.install();
        } catch (Throwable e) {
            HookHealth.recordFailed(
                    "fake.Patch136PickerUriHook.install", e);
        }

        Patch117Watchdog.mark("hooks-installed");
        AppBindData bindData = new AppBindData();
        bindData.appInfo = applicationInfo;
        bindData.processName = processName;
        bindData.info = loadedApk;
        bindData.providers = mProviders;

        ActivityThreadAppBindDataContext activityThreadAppBindData = BRActivityThreadAppBindData.get(boundApplication);
        activityThreadAppBindData._set_instrumentationName(new ComponentName(bindData.appInfo.packageName, Instrumentation.class.getName()));
        activityThreadAppBindData._set_appInfo(bindData.appInfo);
        activityThreadAppBindData._set_info(bindData.info);
        activityThreadAppBindData._set_processName(bindData.processName);
        activityThreadAppBindData._set_providers(bindData.providers);

        mBoundApplication = bindData;

        //ssl适配
        if (BRNetworkSecurityConfigProvider.getRealClass() != null) {
            Security.removeProvider("AndroidNSSP");
            BRNetworkSecurityConfigProvider.get().install(packageContext);
        }
        Application application;
        try {
            onBeforeCreateApplication(packageName, processName, packageContext);
            // Patch 126 items 1.1 and 1.10: capture the profile
            // timezone and locale the loader just applied, so
            // ZoneId, ICU and the timezone and locale properties
            // answer the same values, and set http.agent to the
            // Dalvik shape naming the profile model and build.
            // Fail open: a failure leaves the real defaults and
            // the bind proceeds.
            try {
                String captured = Patch126Profile.captureDefaults();
                if (captured != null
                        && Patch126Profile.captureIsProfile()) {
                    Patch126Marker.mark("Timezone.captured",
                            "PROFILE", captured);
                } else {
                    // No profile timezone or locale setting:
                    // the host default stands and is marked
                    // REAL, never captured as PROFILE.
                    Patch126Marker.mark("Timezone.fallback", "REAL",
                            "no profile timezone or locale"
                                    + " setting, host default"
                                    + " stands");
                }
                String agent = Patch126Profile.httpAgent();
                if (agent != null) {
                    System.setProperty("http.agent", agent);
                    Patch126Marker.mark("HttpAgent.served",
                            "PROFILE", agent);
                } else {
                    Patch126Marker.mark("HttpAgent.fallback", "REAL",
                            "no profile model or build");
                }
            } catch (Throwable e) {
                Patch126Marker.mark("HttpAgent.fallback", "REAL",
                        e.getClass().getSimpleName());
            }
            // Patch 127: refresh the early snapshot from the
            // authoritative holder now that the loader and
            // captureDefaults finished, so the next start
            // preloads current values even when its launch
            // bypasses the host write. Fail-open inside.
            try {
                Patch127Snapshot.refreshFromHolder(getUserId());
            } catch (Throwable e) {
                Patch127Marker.mark("Snapshot.write.fallback", "REAL",
                        "guest-refresh " + e.getClass().getSimpleName());
            }
            // Patch 34: overwrite android.os.Build static fields with
            // the per-user persona values — must run here, after
            // applyUserProfile has populated VirtualUserSettings
            // (it runs inside onBeforeCreateApplication, via the
            // BlackBoxLoader beforeCreateApplication callback) and
            // before makeApplication loads the clone's code (an app
            // static initialiser that copies Build.MODEL would
            // otherwise keep the real value). Fail-open by contract:
            // BuildFields.apply() never throws, and a field it
            // cannot write keeps the real value (Hook audit records
            // REAL for it). Same call site as the Patch 24 /proc
            // files below, for the same reason.
            try {
                BuildFields.apply();
            } catch (Throwable e) {
                Slog.e(TAG, "BuildFields.apply failed", e);
                HookHealth.recordFailed("build.BuildFields.apply", e);
            }
            // Patch 39 (HookHealth phase-2 wiring): apply() never
            // throws, so a bare try/catch proves nothing — read the
            // per-field results instead (BuildFields.isApplied() +
            // getFieldResults() exist). OK only when every field is
            // PROFILE; otherwise FAILED with the REAL field names.
            if (BuildFields.isApplied()) {
                Map<String, String> buildResults = BuildFields.getFieldResults();
                StringBuilder realFields = new StringBuilder();
                int realCount = 0;
                int naCount = 0;
                for (Map.Entry<String, String> entry : buildResults.entrySet()) {
                    if ("NA_SDK".equals(entry.getValue())) {
                        // Patch 134: field absent on this Android
                        // (e.g. SOC_MODEL < API 31) serves nothing;
                        // N/A is not REAL and must not block.
                        naCount++;
                    }
                    if ("REAL".equals(entry.getValue())) {
                        if (realFields.length() > 0) {
                            realFields.append(", ");
                        }
                        realFields.append(entry.getKey());
                        realCount++;
                    }
                }
                if (buildResults.isEmpty()) {
                    // Patch 134: specs() threw before any field
                    // was recorded — empty is failure, not OK.
                    HookHealth.record("build.BuildFields.apply",
                            HookHealth.STATUS_FAILED,
                            "no field results (specs failed)");
                } else if (realCount == 0) {
                    HookHealth.recordOk("build.BuildFields.apply",
                            buildResults.size() + " fields, PROFILE readback-verified"
                                    + (naCount > 0 ? ", " + naCount + " NA_SDK" : ""));
                } else {
                    HookHealth.record("build.BuildFields.apply",
                            HookHealth.STATUS_FAILED,
                            realCount + " REAL field(s): " + realFields.toString());
                }
            } else {
                HookHealth.recordSkipped("build.BuildFields.apply",
                        "apply() did not complete");
            }
            // Patch 24: fake /proc + /sys identity files — must run
            // here, after applyUserProfile has populated
            // VirtualUserSettings (it runs inside
            // onBeforeCreateApplication) and before makeApplication
            // loads the clone's code (including native libs whose
            // JNI_OnLoad could read /proc/cpuinfo first).
            // Patch 39 (HookHealth phase-2 wiring): the method is void
            // and each redirect try/catches internally (a per-file
            // failure is a HookAudit ERROR line), so OK here means
            // "returned without throwing" — the reason says so.
            try {
                fakeProcIdentityFiles();
                recordInnerHookResult("fake.fakeProcIdentityFiles", "all proc/sys redirects installed");
            } catch (Throwable e) {
                mInnerHookFailures.clear(); HookHealth.recordFailed("fake.fakeProcIdentityFiles", e);
            }
            // Patch 54: prove the fakes work in THIS clone process —
            // read the redirected files back and query the faked
            // packages, and write the generated values to the
            // per-user profile-fake-check file Diagnostics exports.
            // Same fail-open shape: a failed self-check logs
            // SKIPPED lines in its file, never breaks the clone
            // start.
            try {
                ProfileFakeCheck.runAndWrite(getUserId(), packageName);
            } catch (Throwable e) {
                Slog.e(TAG, "profile fake check failed", e);
            }
            // Patch 103 (P103-1): Trichrome dex injection — Diagnostics #26
            // proved Service0's class loads in the renderer stub while
            // Service8/9 CNFE with a DexPathList of WebView base.apk
            // only: the chromium service classes live in the Trichrome
            // library APK, a separate package, not in base.apk. Put
            // its dex in front of the app loader before any app code
            // runs (same window as the hotfix inject below). Fail-open
            // by contract: any failure logs and the bind proceeds
            // exactly as before.
            try {
                WebViewTrichromeDex.inject(packageContext.getClassLoader(), packageName);
            } catch (Throwable e) {
                Slog.w(TAG, "handleBindApplication: WebViewTrichromeDex.inject failed for " + packageName, e);
            }
            // 业务类尚未加载，把补丁 dex 前插到应用类加载器的 dexElements 头部
            if (packageContext != null) {
                HotfixManager.inject(packageContext.getClassLoader(), packageName, BActivityThread.getUserId());
            }
            // Patch 42 (MMKV torn-.so fix — launch gate): wait, bounded
            // (~10s), for a pending native-lib extraction when this app
            // is about to load from the container lib dir, and verify
            // the .so files before Application.onCreate runs
            // System.loadLibrary. On timeout or verification failure
            // the gate falls back to the host nativeLibraryDir (never
            // blocks forever, never throws — waitForNativeLibs is
            // fail-open by contract).
            try {
                PackageManagerCompat.waitForNativeLibs(packageName, applicationInfo);
            } catch (Throwable ignored) {
                // Patch 95: খালি catch-এ লগ — নেটিভ-লিব গেট ব্যর্থ হলে
                // System.loadLibrary পরে ক্র্যাশ করতে পারে, কারণটা
                // এখানেই ধরা পড়া দরকার।
                Slog.w(TAG, "handleBindApplication: waitForNativeLibs failed for " + packageName, ignored);
            }
            // Patch 132 launch gate, narrowed by Patch 133: the
            // gate itself decides eligibility and may BLOCK only
            // the guest MAIN process (processName == packageName
            // in a BAppClient slot) when a CORE identity hook
            // FAILED. Host main, :black, WebView renderer/
            // sandboxed and secondary guest processes are never
            // killed here — warning marker only (Patch 132 killed
            // those binds too, which hung the splash). SKIPPED
            // and non-critical FAILED never block.
            Patch132Gate.checkOrBlock(packageName, processName, getUserId());
            Patch117Watchdog.mark("makeApplication-start");
            // Patch 141: direct reflective call instead of the
            // BlackReflection wrapper. The wrapper swallowed the
            // real instantiation exception and returned null
            // (Diagnostics #16: Mako splash exit, FATAL Unable to
            // makeApplication, root cause absent from every log),
            // and the null then cascaded into ContextCompat /
            // providers / onCreate NPEs. Unwrap and log the root
            // cause, fail honestly with it attached.
            application = makeApplicationOrThrow(loadedApk, packageName,
                    applicationInfo != null ? applicationInfo.className : null);
            Patch117Watchdog.mark("makeApplication-done");
            mInitialApplication = application;
            BRActivityThread.get(BlackBoxCore.mainThread())._set_mInitialApplication(mInitialApplication);
            ContextCompat.fix((Context) BRActivityThread.get(BlackBoxCore.mainThread()).getSystemContext());
            ContextCompat.fix(mInitialApplication);
            // Patch 131: timezone/locale re-apply guard. The
            // profile values were captured above
            // (captureDefaults); a later host config or
            // timezone change rewrites the Java defaults and
            // Resources locale from the host, so install the
            // config callback and system broadcast receiver
            // that put the profile values back. After the
            // Application exists, before providers and
            // Application.onCreate. Fail-open inside.
            try {
                Patch131ConfigGuard.install(mInitialApplication);
            } catch (Throwable ignored) {
            }
            installProviders(mInitialApplication, bindData.processName, bindData.providers);
            Patch117Watchdog.mark("providers-installed");

            onBeforeApplicationOnCreate(packageName, processName, application);
            AppInstrumentation.get().callApplicationOnCreate(application);
            onAfterApplicationOnCreate(packageName, processName, application);

            HookManager.get().checkEnv(HCallbackProxy.class);
            Patch117Watchdog.mark("app-onCreate-done");
        } catch (Exception e) {
            e.printStackTrace();
            throw new RuntimeException("Unable to makeApplication", e);
        }
    }

    public static Context createPackageContext(ApplicationInfo info) {
        try {
            return BlackBoxCore.getContext().createPackageContext(info.packageName,
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    private void installProviders(Context context, String processName, List<ProviderInfo> provider) {
        long origId = Binder.clearCallingIdentity();
        try {
            for (ProviderInfo providerInfo : provider) {
                try {
                    if (processName.equals(providerInfo.processName) ||
                            providerInfo.processName.equals(context.getPackageName()) || providerInfo.multiprocess) {
                        Patch126Marker.mark("Patch210.Provider",
                                "BY_DESIGN", "start "
                                        + providerInfo.authority);
                        installProvider(BlackBoxCore.mainThread(), context, providerInfo, null);
                        Patch126Marker.mark("Patch210.Provider",
                                "BY_DESIGN", "done "
                                        + providerInfo.authority);
                    }
                } catch (Throwable ignored) {
                    // Patch 95: খালি catch-এ লগ — কোন প্রোভাইডার বসল না
                    // সেটা না জানলে অ্যাপের provider-সংক্রান্ত ব্যর্থতা
                    // অন্ধকারে থাকে। (providerInfo এখানে dereference
                    // করা হয়নি — সেটা null হলেও লগ নিজে NPE করবে না।)
                    Slog.w(TAG, "installProviders: installProvider failed in " + processName, ignored);
                }
            }
        } finally {
            Binder.restoreCallingIdentity(origId);
            ContentProviderDelegate.init();
        }
    }

    public Object getPackageInfo() {
        return mBoundApplication.info;
    }

    public static void installProvider(Object mainThread, Context context, ProviderInfo providerInfo, Object holder) throws Throwable {
        Method installProvider = Reflector.findMethodByFirstName(mainThread.getClass(), "installProvider");
        if (installProvider != null) {
            installProvider.setAccessible(true);
            installProvider.invoke(mainThread, context, holder, providerInfo, false, true, true);
        }
    }

    /**
     * 容器把整个外部存储重定向进宿主私有目录，实际读写不受系统沙盒限制；
     * 但 Android 11+ 应用常用 Environment.isExternalStorageManager() 判断
     * MANAGE_EXTERNAL_STORAGE，该状态走系统 appops，虚拟授权满足不了，
     * 这里直接让该方法返回 true，应用即认为已拥有全部文件访问权限。
     */
    private void fakeStorageManagerStatus() {
        if (!BuildCompat.isR()) {
            return;
        }
        try {
            Method method = Environment.class.getMethod("isExternalStorageManager");
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    callFrame.setResult(true);
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "fake isExternalStorageManager failed", e);
            HookAudit.recordPine("Pine.Environment.isExternalStorageManager", "ERROR", "install failed: " + e); noteInnerHookFailure("Environment.isExternalStorageManager", e);
        }
    }

    /**
     * Widevine (MediaDrm) device ID: MediaDrm.getPropertyByteArray(
     * PROPERTY_DEVICE_UNIQUE_ID) returns a hardware-backed per-device
     * unique ID. It is the same in every clone and on the host phone,
     * it survives clearing the clone's data (it is derived from
     * hardware, not stored in the app's data), and any app can read it
     * with no permission — which is why an old account kept coming
     * back even with a cleared clone and a fully faked profile (the
     * first Quick Start tap reports "device info is not reported",
     * the second logs the old account in through this channel).
     * Give each virtual user its own stable fake ID (the value set in
     * the profile when one is set, otherwise MD5 of the user and the
     * host package, 16 bytes like the real one), so clones no longer
     * share the host's hardware ID — and so the user can regenerate
     * the profile value for a fresh identity after clearing data.
     * Every other property passes through untouched. If DRM video
     * ever stops playing, this hook is the first suspect.
     *
     * Patch 27: the same byte-array hook also covers
     * "provisioningUniqueId" and "serviceCertificate" (both byte[]
     * properties, both hidden from the SDK 28 stubs, so both are
     * matched by literal string like "systemId" below — never a
     * direct hidden constant). Each returns its own per-user derived
     * 16 bytes from its own salt, so the three byte[] values never
     * coincide. The deviceUniqueId case below is unchanged from
     * Patch 21 (same hook point, same 16-byte behaviour, same
     * recording).
     */
    private void fakeWidevineDeviceId() {
        try {
            Method byteArrayMethod = android.media.MediaDrm.class.getMethod(
                    "getPropertyByteArray", String.class);
            Pine.hook(byteArrayMethod, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        if (args == null || args.length == 0) {
                            return;
                        }
                        if (android.media.MediaDrm.PROPERTY_DEVICE_UNIQUE_ID.equals(args[0])) {
                            byte[] fakeId = fakeWidevineId();
                            callFrame.setResult(fakeId);
                            HookAudit.recordPine("MediaDrm.getPropertyByteArray(PROPERTY_DEVICE_UNIQUE_ID)",
                                    "PROFILE", "bytes(" + (fakeId == null ? 0 : fakeId.length) + ")");
                        } else if ("provisioningUniqueId".equals(args[0])) {
                            // Patch 27: the provisioning unique id is
                            // a second hardware-bound identifier — it
                            // must never be the real one either.
                            byte[] fakeId = VirtualUserSettings.effectiveProvisioningId(
                                    getUserId(), VirtualUserSettings.getProvisioningId());
                            callFrame.setResult(fakeId);
                            HookAudit.recordPine("MediaDrm.getPropertyByteArray(provisioningUniqueId)",
                                    "PROFILE", "bytes(" + (fakeId == null ? 0 : fakeId.length) + ")");
                        } else if ("serviceCertificate".equals(args[0])) {
                            // Patch 126 item 1.30: a real service
                            // certificate is a DER certificate of
                            // about a kilobyte, not 16 bytes. The
                            // shape is served, seeded from the
                            // profile certificate value. It is not
                            // a valid certificate and the license
                            // path is untouched.
                            byte[] fakeCert = Patch126Profile
                                    .widevineServiceCertificateBytes();
                            callFrame.setResult(fakeCert);
                            Patch126Marker.mark("WidevineCert.shape",
                                    "FAKE", "bytes=" + fakeCert.length);
                        } else if (isMediaDrmIdentityProperty207(args[0])) {
                            // Patch207Fix16: any other
                            // identity-shaped byte property
                            // answers empty, never real bytes.
                            callFrame.setResult(new byte[0]);
                            Patch126Marker.mark(
                                    "Patch207Fix16.MediaDrm",
                                    "EMPTY", String.valueOf(args[0]));
                        }
                    } catch (Throwable e) {
                        // S4-D5: never fall through to the real hardware
                        // values — log, and return the derived fake
                        // bytes (16 zero bytes if even that fails).
                        Slog.e(TAG, "fakeWidevineDeviceId failed", e);
                        try {
                            Object[] args = callFrame.args;
                            if (args == null || args.length == 0) {
                                return;
                            }
                            try {
                                if (android.media.MediaDrm.PROPERTY_DEVICE_UNIQUE_ID.equals(args[0])) {
                                    callFrame.setResult(fakeWidevineId());
                                } else if ("provisioningUniqueId".equals(args[0])) {
                                    callFrame.setResult(VirtualUserSettings.effectiveProvisioningId(
                                            getUserId(), VirtualUserSettings.getProvisioningId()));
                                } else if ("serviceCertificate".equals(args[0])) {
                                    callFrame.setResult(Patch126Profile
                                            .widevineServiceCertificateBytes());
                                } else if (isMediaDrmIdentityProperty207(args[0])) {
                                    callFrame.setResult(new byte[0]);
                                } else {
                                    return;
                                }
                            } catch (Throwable ignored) {
                                callFrame.setResult(new byte[16]);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "fake Widevine device ID failed", e);
            HookAudit.recordPine("Pine.MediaDrm.getPropertyByteArray", "ERROR", "install failed: " + e); noteInnerHookFailure("MediaDrm.getPropertyByteArray", e);
        }
        try {
            Method stringMethod = android.media.MediaDrm.class.getMethod(
                    "getPropertyString", String.class);
            Pine.hook(stringMethod, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        // PROPERTY_SYSTEM_ID is hidden from the SDK 28
                        // stubs Bcore compiles against; its value is
                        // the literal "systemId".
                        if (args != null && args.length > 0
                                && "systemId".equals(args[0])) {
                            // Patch 27: systemId is a SMALL DECIMAL
                            // provisioning id, per-model from the
                            // device table — NOT the 32-hex widevine
                            // derivation the old hook returned (a
                            // value no real device ever reports).
                            String fakeId = VirtualUserSettings.effectiveSystemId();
                            callFrame.setResult(fakeId);
                            HookAudit.recordPine("MediaDrm.getPropertyString(systemId)",
                                    "PROFILE", fakeId);
                        } else if (args != null && args.length > 0
                                && "securityLevel".equals(args[0])) {
                            // Patch 27: "L1"/"L3", per-model from the
                            // device table ("L1" for every row).
                            // Same method already hooked for systemId,
                            // so no second hook is needed.
                            String level = VirtualUserSettings.effectiveSecurityLevel();
                            callFrame.setResult(level);
                            HookAudit.recordPine("MediaDrm.getPropertyString(securityLevel)",
                                    "PROFILE", level);
                        } else if (args != null && args.length > 0
                                && isMediaDrmIdentityProperty207(args[0])) {
                            // Patch207Fix16: identity-shaped
                            // string property (unique id /
                            // provisioning / certificate /
                            // serial spellings) answers empty.
                            callFrame.setResult("");
                            Patch126Marker.mark(
                                    "Patch207Fix16.MediaDrm",
                                    "EMPTY", String.valueOf(args[0]));
                        }
                        // vendor / version / description /
                        // algorithms / hdcp levels are capability
                        // strings, not identifiers, and pass
                        // through unchanged (hdcp skipped: a
                        // downgrade would change playback).
                    } catch (Throwable e) {
                        // S4-D5: same rule as the byte-array hook — log,
                        // and return the derived fake, never the real
                        // provisioning ID or security level.
                        Slog.e(TAG, "fakeWidevineDeviceId(getPropertyString) failed", e);
                        try {
                            Object[] args = callFrame.args;
                            if (args != null && args.length > 0
                                    && "systemId".equals(args[0])) {
                                try {
                                    callFrame.setResult(VirtualUserSettings.effectiveSystemId());
                                } catch (Throwable ignored) {
                                    // effectiveSystemId() never throws
                                    // by design; this is a decimal
                                    // last resort, never a 32-hex
                                    // string.
                                    callFrame.setResult(VirtualUserSettings.fallbackSystemId());
                                }
                            } else if (args != null && args.length > 0
                                    && "securityLevel".equals(args[0])) {
                                try {
                                    callFrame.setResult(VirtualUserSettings.effectiveSecurityLevel());
                                } catch (Throwable ignored) {
                                    callFrame.setResult("L1");
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "fake Widevine systemId failed", e);
            HookAudit.recordPine("Pine.MediaDrm.getPropertyString", "ERROR", "install failed: " + e); noteInnerHookFailure("MediaDrm.getPropertyString", e);
        }
    }

    // Patch207Fix16: MediaDrm property names that carry a
    // per-device identifier, by shape. Known handled names
    // (deviceUniqueId/provisioningUniqueId/serviceCertificate/
    // systemId/securityLevel) are matched before this.
    private static boolean isMediaDrmIdentityProperty207(Object arg) {
        if (!(arg instanceof String)) {
            return false;
        }
        String name = ((String) arg).toLowerCase(java.util.Locale.US);
        return name.contains("uniqueid")
                || name.contains("provisioning")
                || name.contains("certificate")
                || name.contains("serial")
                || name.contains("deviceid")
                || name.equals("appid");
    }

    private byte[] fakeWidevineId() {
        return VirtualUserSettings.effectiveWidevineId(
                getUserId(), VirtualUserSettings.getWidevineId());
    }

    /**
     * Fake the Wi-Fi MAC the way an app reads it from the network
     * stack: NetworkInterface.getHardwareAddress() now returns the
     * per-interface fake for wlan0, wlan1, p2p0 and eth0 (S4-D14) —
     * the wlan family gets the profile MAC, the others a
     * deterministic per-interface fake from the same shared
     * derivation, so two interfaces never report the same value and
     * no interface ever reports a real MAC. An interface the helper
     * returns null for (no hardware address, or an unknown name)
     * passes through unchanged. getInetAddresses() for a faked
     * interface answers with only the profile local IP (S6-G-3),
     * so it agrees with WifiInfo / DhcpInfo / LinkProperties;
     * other interfaces pass through. If an app misbehaves after
     * this, this hook is the first suspect.
     */
    private void fakeWlanMac() {
        try {
            Method method = java.net.NetworkInterface.class.getMethod(
                    "getHardwareAddress");
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    String name = null;
                    boolean decidedFake = false;
                    try {
                        Object target = callFrame.thisObject;
                        if (target instanceof java.net.NetworkInterface) {
                            name = ((java.net.NetworkInterface) target).getName();
                            byte[] macBytes = VirtualUserSettings
                                    .effectiveMacAddressBytesForInterface(name);
                            if (macBytes != null) {
                                decidedFake = true;
                                callFrame.setResult(macBytes);
                                HookAudit.recordPine("NetworkInterface.getHardwareAddress(" + name + ")",
                                        "PROFILE", macPreview(macBytes));
                            } else {
                                // Patch207Fix16: an interface the
                                // helper does not fake (unknown
                                // name) used to pass through to
                                // its real MAC. Null is the
                                // no-hardware-address shape.
                                decidedFake = true;
                                callFrame.setResult(null);
                                Patch126Marker.mark(
                                        "Patch207Fix16.MacUnknownIface",
                                        "EMPTY", String.valueOf(name));
                            }
                        }
                    } catch (Throwable e) {
                        // S4-D5: log the swallowed exception and, for an
                        // interface this hook fakes, return the profile
                        // MAC bytes instead of falling through to the
                        // real MAC.
                        Slog.e(TAG, "fakeWlanMac failed for " + name, e);
                        if (name != null && (decidedFake || isMacFakedInterface(name))) {
                            try {
                                callFrame.setResult(VirtualUserSettings.effectiveMacAddressBytes(
                                        VirtualUserSettings.getMacAddress()));
                            } catch (Throwable ignored) {
                                // Patch207Fix16: never real MAC.
                                callFrame.setResult(null);
                            }
                        } else if (name != null) {
                            callFrame.setResult(null);
                            Patch126Marker.mark(
                                    "Patch207Fix16.MacUnknownIface",
                                    "EMPTY", name + " exception");
                        }
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "fake wlan MAC failed", e);
            HookAudit.recordPine("Pine.NetworkInterface.getHardwareAddress", "ERROR", "install failed: " + e); noteInnerHookFailure("NetworkInterface.getHardwareAddress", e);
        }
        // S6-G-3 (Patch 21): NetworkInterface.getInetAddresses()
        // would otherwise hand out the phone's real local IP even
        // though WifiInfo / DhcpInfo / LinkProperties all report
        // the profile IP. For an interface this hook fakes, answer
        // with an enumeration holding only the profile local IP;
        // every other interface passes through unchanged.
        try {
            Method inetMethod = java.net.NetworkInterface.class.getMethod(
                    "getInetAddresses");
            Pine.hook(inetMethod, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    String name = null;
                    try {
                        Object target = callFrame.thisObject;
                        if (target instanceof java.net.NetworkInterface) {
                            name = ((java.net.NetworkInterface) target).getName();
                            // Patch 24 (Audit 8 §4): rmnet (mobile
                            // data) answers with the profile local IP
                            // too — previously only the four MAC
                            // interfaces below were faked, so a clone
                            // on mobile data leaked its real local IP
                            // through rmnet0 / rmnet_data*.
                            if (VirtualUserSettings.effectiveMacAddressBytesForInterface(name) != null
                                    || isRmnetInterface(name)) {
                                callFrame.setResult(fakeInetAddresses());
                                HookAudit.recordPine("NetworkInterface.getInetAddresses(" + name + ")",
                                        "PROFILE", VirtualUserSettings.effectiveLocalIp(
                                                VirtualUserSettings.getLocalIp()));
                            }
                        }
                    } catch (Throwable e) {
                        // S4-D5: log, and for a faked interface return
                        // the safe constant instead of the real IP.
                        Slog.e(TAG, "fakeWlanInetAddresses failed for " + name, e);
                        if (name != null && (isMacFakedInterface(name) || isRmnetInterface(name))) {
                            try {
                                callFrame.setResult(fakeInetAddresses());
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "fake wlan inet addresses failed", e);
            HookAudit.recordPine("Pine.NetworkInterface.getInetAddresses", "ERROR", "install failed: " + e); noteInnerHookFailure("NetworkInterface.getInetAddresses", e);
        }
    }

    /**
     * Patch 55 (measurement only): log-only diagnostics for the
     * Machat "Network not stable" toast. Installs Pine hooks that
     * ONLY log — never setResult, never throw, never block the app
     * call, never change any hook, fake or feature.
     *
     * Groups (each with its own HookHealth key; a method absent on
     * this API level is SKIPPED, a Pine.hook throw is FAILED plus a
     * HookAudit ERROR line — never a crash of the install):
     * (1) Toast.show + Toast.makeText + Toast.setText (Patch 58) —
     *     the toast moment, with the text (makeText reads it from
     *     the argument; show() reads the Toast's mText field by
     *     reflection, "text-unavailable" where the field does not
     *     exist; setText reads it from its argument — Machat builds
     *     its toast with new Toast() + setText(), never makeText,
     *     so #33's makeText lines never appeared and show() read
     *     "text-unavailable").
     * (2) Socket.connect (both overloads) + the concrete NIO impl's
     *     connect — host:port + success/fail. Pine runs afterCall
     *     even when the original method throws (Pine.java
     *     handleCall: the target exception is set on the frame
     *     BEFORE the after callbacks run), so one afterCall reads
     *     callFrame.getThrowable() — no beforeCall line is needed.
     *     SocketChannel.connect itself is abstract, and Pine
     *     refuses abstract methods (IllegalArgumentException), so
     *     the concrete sun.nio.ch.SocketChannelImpl is hooked
     *     instead; if that class is absent on this Android version
     *     the key is SKIPPED honestly.
     * (3) ConnectivityManager.getActiveNetwork /
     *     getNetworkCapabilities / getActiveNetworkInfo /
     *     getNetworkInfo — validated + internet capabilities,
     *     transports, isConnected / isAvailable. Plus a log-only
     *     record of register*NetworkCallback calls (method name +
     *     timestamp only — the callback objects are NEVER wrapped,
     *     wrapping would break unregister matching, a behavior
     *     change).
     * (4) InetAddress.getByName / getAllByName — hostname +
     *     resolved IP(s) + success/fail. Both are static, so
     *     callFrame.thisObject is null — only args[0] (the
     *     hostname) and the result / throwable are read. afterCall
     *     only (same Pine guarantee as (2)): a failed lookup throws
     *     UnknownHostException, the exception is set on the frame
     *     BEFORE the after callbacks run, so one afterCall reads
     *     getThrowable() and logs FAIL. getByName and getAllByName
     *     are separate ArtMethods (libcore resolves both through
     *     the same impl, but getByName does not call the public
     *     getAllByName), so one lookup logs one line, under the
     *     api actually called. Hostname + IP only — never anything
     *     else.
     * NEVER logged by any hook here: query values, headers, bodies,
     * tokens, cookies, passwords, or any payload — host:port,
     * capability flags and toast text only.
     * Runs in the clone process only, from handleBindApplication,
     * before the clone's Application is created.
     */
    private void installPatch55NetworkDiagnostics() {
        installPatch55ToastHooks();
        installPatch55SocketHooks();
        installPatch55SocketChannelHook();
        installPatch55ConnectivityManagerHooks();
        installPatch55NetworkCallbackHooks();
        installPatch93WebViewLoadUrlHook();
        installPatch55DnsHooks();
    }

    /**
     * Patch 61 (measurement only — Mako-only): hooks Mako's Dart
     * login-gate functions from inside the clone process and logs
     * which failure mode fires — never setResult, never faking,
     * never a fix for the "Network not stable" toast. The native
     * side (MakoGateHook.cpp, Worker A) starts a watcher thread
     * that polls for libapp.so, verifies it is Mako v2.4.3
     * (BuildID b204e8b0a140e419200a7a0858e91244, snapshot hash
     * 0451907c2eaa8467e848c0067bfe8ed4) and only then installs the
     * 6 intercepts — proceed 0x65a060, handleResponse 0x663938,
     * throw sites 0x65a324 / 0x664398 / 0x664274 / 0x6642cc.
     * A build mismatch skips hooking with a log line (fail-safe,
     * by design, not a bug). All lines are LiveTrace [MAKO-GATE]
     * lines (api Mako.Gate.*); the native outcome is recorded on
     * the HookHealth keys mako.Gate.libapp / mako.Gate.hooks.
     * Mako-only: any other package records SKIPPED and returns
     * without calling native. No final locals (Patch 57 lesson:
     * a final local may be assigned exactly once on every path).
     */
    private void installPatch61MakoGateDiagnostics(String packageName) {
        if (!"com.matchu.machat".equals(packageName)) {
            HookHealth.recordSkipped("mako.Gate.install",
                    "not Mako — Mako-gate hooks are Mako-only");
            return;
        }
        try {
            NativeCore.installMakoGateHook();
            HookHealth.recordOk("mako.Gate.install",
                    "watcher started (native outcome on mako.Gate.libapp / mako.Gate.hooks and LiveTrace [MAKO-GATE] lines)");
        } catch (Throwable e) {
            HookHealth.recordFailed("mako.Gate.install", e);
        }
    }

    /**
     * Patch 71 FIX: answer the Advertising ID (GAID) inside the
     * clone without ever calling Google Play Services.
     *
     * Root cause (audit-proven, see CHANGES_BN.md): Mako's login
     * interceptor calls DeviceHelper.platformUid, which calls the
     * advertising_id plugin, which calls
     * AdvertisingIdClient.getAdvertisingIdInfo(Context). Inside a
     * CloneLab clone that call fails FAST: the GMS availability
     * gate (GooglePlayServicesUtilLight.isGooglePlayServicesAvailable)
     * reads the gms/vending PackageInfo WITH signature flags, and
     * CloneLab's fakes carry NULL signatures (FakeSystemPackages,
     * by design), so GoogleSignatureVerifier fails and the gate
     * returns 9 (SERVICE_INVALID) -> IOException("Google Play
     * services not available") in milliseconds, before any bind is
     * attempted. The plugin posts the error back, platformUid
     * throws at its await, onRequest catches it (0xeb86a0) and
     * calls handler.next() WITHOUT setting baseUrl, and Dio throws
     * "No host specified in URI" -> the toast. In MochiCloner the
     * clone is a real installed app, so getPackageInfo returns the
     * REAL GMS/vending records WITH real Google signatures, the
     * gate passes, and the GAID returns.
     *
     * The fix is a Pine MethodHook (beforeCall) on the exact method the
     * plugin calls (verified in Mako's classes3.dex:
     * getAdvertisingIdInfo(Context)->Info, and
     * Info.<init>(String, boolean)) that returns
     * `new AdvertisingIdClient.Info(<stable per-user GAID>, false)`
     * without calling the original. This bypasses BOTH the
     * signature gate AND the broken virtual-GMS bind, so platformUid
     * returns, onRequest continues through the getters ->
     * baseUrl() -> baseUrl=, and login proceeds.
     *
     * Installed for EVERY app, not Mako-only: any app that asks
     * for the GAID now gets a stable per-user value instead of the
     * host's real GAID (the persona check already flags GAID as a
     * cross-user correlator — "every user reports the same host
     * value") or an error. Apps that never call it are unaffected
     * (the hook only fires when the method is called).
     *
     * The GMS classes live in the APP dex, so they must be resolved
     * through the guest ClassLoader (passed in from
     * handleBindApplication, packageContext.getClassLoader()) — NOT
     * getAppClassLoader() (which falls back to the HOST loader while
     * mInitialApplication is null) and NOT the system loader.
     * ClassNotFoundException means the app does not bundle GMS, so
     * there is nothing to hook: SKIPPED, not a failure. All other
     * failures are recorded FAILED with the reason.
     *
     * The GAID is a deterministic UUID (UUID.nameUUIDFromBytes, a
     * type-3 MD5-based UUID) derived from the profile Android ID,
     * so it is stable per virtual user across restarts, a valid UUID
     * string, and never "0000-0000" (Mako's platformUid treats a
     * "0000-0000" value as empty and would fetch again).
     *
     * Patch 85: the GAID is now CHANGEABLE. A stored per-user GAID
     * (VirtualUserSettings, loaded from the profile store by
     * BlackBoxLoader.applyUserProfile) wins when it is a valid
     * UUID; otherwise the P71 derivation above still applies, so
     * existing users with no stored value keep exactly the GAID
     * they already had. The user regenerates it from the profile
     * screen (Advertising ID -> Generate), which stores a fresh
     * random UUID — only the advertising identity changes,
     * nothing else. HookHealth fake.GaidId records which source
     * the served GAID came from (stored vs derived).
     *
     * Patch 86: the value is resolved at CALL time (MethodHook.
     * beforeCall), not install time. The install-time computation
     * froze the GAID from the still-empty holder — the hook
     * installs in handleBindApplication, BEFORE
     * onBeforeCreateApplication loads the profile — so every user
     * on every phone got the identical derived GAID and a stored
     * value could never take effect (Diagnostics #12 vs export
     * "2" vs #3 vs #4). The same shape as the Widevine hooks.
     */
    private void installPatch71GaidHook(ClassLoader guestLoader) {
        try {
            ClassLoader loader = guestLoader;
            if (loader == null) {
                loader = BActivityThread.class.getClassLoader();
            }
            Class<?> clientClass = Class.forName(
                    "com.google.android.gms.ads.identifier.AdvertisingIdClient",
                    false, loader);
            Method getId = clientClass.getMethod("getAdvertisingIdInfo",
                    Context.class);
            Class<?> infoClass = Class.forName(
                    "com.google.android.gms.ads.identifier.AdvertisingIdClient$Info",
                    true, loader);
            Constructor<?> infoCtor = infoClass.getConstructor(
                    String.class, boolean.class);
            // Patch 86: resolve the GAID at CALL time, not install
            // time. This hook installs in handleBindApplication,
            // BEFORE onBeforeCreateApplication loads the profile
            // into the holder (BlackBoxLoader.applyUserProfile).
            // P71/P85 computed the GAID once here and froze it with
            // returnConstant — from the still-empty holder (sUserId
            // 0, no Android ID), so every user on every phone got
            // the identical derived GAID and a stored value could
            // never take effect (Diagnostics #12 vs export "2" vs
            // #3 vs #4). A MethodHook.beforeCall runs after the
            // profile is loaded, so it reads the live holder value
            // (stored first, else the P71 derivation) on every
            // call — the same shape as the Widevine hooks below.
            final Constructor<?> gaidInfoCtor = infoCtor;
            Pine.hook(getId, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        String servedGaid = currentPatch71Gaid();
                        Object info = gaidInfoCtor.newInstance(servedGaid, Boolean.FALSE);
                        callFrame.setResult(info);
                        recordPatch71GaidServed(servedGaid);
                    } catch (Throwable e) {
                        // Never fall through to the real GMS call
                        // (it throws SERVICE_INVALID in a clone —
                        // the P71 bug itself). Fall back to the
                        // derived GAID; if even that cannot be
                        // built, leave the call unanswered and the
                        // original runs (throwing as before P71).
                        try {
                            Object info = gaidInfoCtor.newInstance(derivePatch71Gaid(), Boolean.FALSE);
                            callFrame.setResult(info);
                        } catch (Throwable ignored) {
                        }
                        Slog.e(TAG, "Patch 71: lazy GAID failed", e);
                    }
                }
            });
            HookHealth.recordOk("fake.GaidHook",
                    "Pine hook installed on AdvertisingIdClient.getAdvertisingIdInfo "
                            + "(GAID resolves at call time from the loaded profile, GMS never called)");
            // Patch 86: the served value is recorded on the first
            // call that serves it (see recordPatch71GaidServed) —
            // this row only says the hook resolves at call time.
            HookHealth.recordOk("fake.GaidId",
                    "GAID resolves at call time (stored profile value when present, else P71 derivation)");
            LiveTrace.record("Patch71.Gaid", "UNVERIFIED",
                    "installed (call-time resolution, install UNVERIFIED until first serve)", true, "ok");
        } catch (ClassNotFoundException e) {
            HookHealth.recordSkipped("fake.GaidHook",
                    "AdvertisingIdClient not found in this app (no GMS AdvertisingIdClient bundled): "
                            + e.getMessage());
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 71: cannot hook AdvertisingIdClient.getAdvertisingIdInfo", e);
            HookAudit.recordPine("Pine.GaidHook", "ERROR",
                    "install failed: " + e);
            HookHealth.recordFailed("fake.GaidHook", e);
        }
    }


    // Patch215: FusedLocationProviderClient is abstract (Pine
    // cannot hook abstract methods, Patch214 FAILED). Hook
    // LocationServices.getFusedLocationProviderClient instead;
    // when a concrete client is created, hook its concrete
    // methods before the app can call them.
    private static final java.util.Set<String> sPatch215HookedClasses =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    private void installPatch214LocationHook(final ClassLoader guestLoader) {
        try {
            final ClassLoader loader = guestLoader != null ? guestLoader
                    : BActivityThread.class.getClassLoader();
            Class<?> services215;
            try {
                services215 = Class.forName(
                        "com.google.android.gms.location.LocationServices",
                        false, loader);
            } catch (ClassNotFoundException absent215) {
                HookHealth.recordSkipped("fake.LocationHook",
                        "LocationServices not bundled: " + absent215.getMessage());
                LiveTrace.record("Patch215.LocationInstall", "EMPTY",
                        "skipped LocationServices absent", true, "ok");
                return;
            }
            // Patch216: resolve concrete client class EARLY at
            // install, before any factory call. Patch215 hooked
            // only in factory afterCall; a client created/called
            // before that (log 21:17:50) still hit real GMS and
            // crashed ApiException 17. Try known concrete names.
            String[] concreteNames216 = {
                "com.google.android.gms.internal.location.zzbi",
                "com.google.android.gms.internal.location.zzbj",
                "com.google.android.gms.internal.location.zzbh",
                "com.google.android.gms.location.internal.zzbi",
                "com.google.android.gms.location.FusedLocationProviderClient"
            };
            int early216 = 0;
            for (String cn216 : concreteNames216) {
                try {
                    Class<?> cc216 = Class.forName(cn216, false, loader);
                    if (java.lang.reflect.Modifier.isAbstract(cc216.getModifiers())) {
                        LiveTrace.record("Patch216.LocationEarly", "EMPTY",
                                "abstract skip " + cn216, true, "ok");
                        continue;
                    }
                    // Patch217: variant names may be unrelated
                    // internal classes; only hook if fused
                    // methods exist, else skip without FAILED
                    // (216 would gate-block via hooked=0).
                    if (!hasPatch217FusedMethods(cc216)) {
                        LiveTrace.record("Patch217.LocationEarly", "EMPTY",
                                "no fused methods skip " + cn216, true, "ok");
                        continue;
                    }
                    hookPatch215ConcreteClient(loader, cc216);
                    early216++;
                    LiveTrace.record("Patch216.LocationEarly", "BY_DESIGN",
                            "early hooked " + cn216 + " at install", true, "ok");
                } catch (Throwable absent216) {
                    LiveTrace.record("Patch216.LocationEarly", "EMPTY",
                            "absent " + cn216, true, "ok");
                }
            }
            LiveTrace.record("Patch216.LocationEarly",
                    early216 > 0 ? "BY_DESIGN" : "EMPTY",
                    "earlyClasses=" + early216 + " factory fallback retained",
                    true, "ok");
            int hooked215 = 0;
            for (Method m215 : services215.getMethods()) {
                if (!m215.getName().equals("getFusedLocationProviderClient")) continue;
                if (java.lang.reflect.Modifier.isAbstract(m215.getModifiers())) continue;
                Pine.hook(m215, new MethodHook() {
                    @Override public void afterCall(Pine.CallFrame cf) {
                        try {
                            Object client215 = cf.getResult();
                            if (client215 == null) return;
                            hookPatch215ConcreteClient(loader, client215.getClass());
                        } catch (Throwable e215) {
                            LiveTrace.record("Patch215.LocationInstall", "ERROR",
                                    "concrete hook failed: " + e215, true, "fail");
                            HookHealth.recordFailed("fake.LocationHook", e215);
                        }
                    }
                });
                hooked215++;
            }
            // Patch218: log 21:36 proved zzbi early-hooked
            // (internal.location.zzbi hooked=15) yet crash
            // persisted: failing Task is SettingsClient
            // checkLocationSettings, not fused. Hook its
            // factory + concrete methods, answer completed
            // Task with all-present LocationSettingsResponse.
            for (Method m218 : services215.getMethods()) {
                if (!m218.getName().equals("getSettingsClient")) continue;
                if (java.lang.reflect.Modifier.isAbstract(m218.getModifiers())) continue;
                Pine.hook(m218, new MethodHook() {
                    @Override public void afterCall(Pine.CallFrame cf) {
                        try {
                            Object client218 = cf.getResult();
                            if (client218 != null) {
                                hookPatch218SettingsClient(loader, client218.getClass());
                            }
                        } catch (Throwable e218) {
                            LiveTrace.record("Patch218.LocationSettings", "ERROR",
                                    "settings hook failed: " + e218, true, "fail");
                        }
                    }
                });
                LiveTrace.record("Patch218.LocationSettings", "BY_DESIGN",
                        "getSettingsClient factory hooked", true, "ok");
            }
            // Patch219: remaining LocationServices.API Task paths.
            // Crash stack a5.q does not identify which client; cover
            // geofencing + activity recognition too, completed
            // Task<Void> answers, GMS never called.
            for (Method m219 : services215.getMethods()) {
                if (!m219.getName().equals("getGeofencingClient")) continue;
                if (java.lang.reflect.Modifier.isAbstract(m219.getModifiers())) continue;
                Pine.hook(m219, new MethodHook() {
                    @Override public void afterCall(Pine.CallFrame cf) {
                        try {
                            Object c219 = cf.getResult();
                            if (c219 != null) hookPatch219GenericClient(loader,
                                    c219.getClass(), "geofence",
                                    new String[]{"addGeofences", "removeGeofences"});
                        } catch (Throwable e219) {
                            LiveTrace.record("Patch219.LocationPaths", "ERROR",
                                    "geofence hook failed: " + e219, true, "fail");
                        }
                    }
                });
                LiveTrace.record("Patch219.LocationPaths", "BY_DESIGN",
                        "getGeofencingClient factory hooked", true, "ok");
            }
            try {
                Class<?> ar219 = Class.forName(
                        "com.google.android.gms.location.ActivityRecognition",
                        false, loader);
                for (Method m219 : ar219.getMethods()) {
                    if (!m219.getName().equals("getClient")) continue;
                    if (java.lang.reflect.Modifier.isAbstract(m219.getModifiers())) continue;
                    Pine.hook(m219, new MethodHook() {
                        @Override public void afterCall(Pine.CallFrame cf) {
                            try {
                                Object c219 = cf.getResult();
                                if (c219 != null) hookPatch219GenericClient(loader,
                                        c219.getClass(), "activity",
                                        new String[]{"requestActivityUpdates",
                                            "removeActivityUpdates",
                                            "requestActivityTransitionUpdates",
                                            "removeActivityTransitionUpdates"});
                            } catch (Throwable e219) {
                                LiveTrace.record("Patch219.LocationPaths", "ERROR",
                                        "activity hook failed: " + e219, true, "fail");
                            }
                        }
                    });
                    LiveTrace.record("Patch219.LocationPaths", "BY_DESIGN",
                            "ActivityRecognition.getClient factory hooked", true, "ok");
                }
            } catch (Throwable absent219) {
                LiveTrace.record("Patch219.LocationPaths", "EMPTY",
                        "ActivityRecognition absent: " + absent219, true, "ok");
            }
            if (hooked215 == 0) {
                HookHealth.recordFailed("fake.LocationHook",
                        new NoSuchMethodException("no getFusedLocationProviderClient"));
                LiveTrace.record("Patch215.LocationInstall", "ERROR",
                        "failed no factory method", true, "fail");
            } else {
                HookHealth.recordOk("fake.LocationHook",
                        "Patch215 factory hooked=" + hooked215
                                + " concrete hooked on creation");
                LiveTrace.record("Patch215.LocationInstall", "BY_DESIGN",
                        "installed factoryHooks=" + hooked215, true, "ok");
            }
        } catch (Throwable e) {
            HookHealth.recordFailed("fake.LocationHook", e);
            LiveTrace.record("Patch215.LocationInstall", "ERROR",
                    "install failed: " + e, true, "fail");
        }
    }

    private void hookPatch219GenericClient(final ClassLoader loader,
            Class<?> concrete219, final String label219, String[] names219) {
        if (!sPatch215HookedClasses.add(label219 + ":" + concrete219.getName())) return;
        java.util.Set<String> nameSet219 = new java.util.HashSet<>(
                java.util.Arrays.asList(names219));
        int hooked219 = 0;
        Class<?> walk219 = concrete219;
        while (walk219 != null && !walk219.getName().equals("java.lang.Object")) {
            for (Method m219 : walk219.getDeclaredMethods()) {
                if (!nameSet219.contains(m219.getName())) continue;
                if (java.lang.reflect.Modifier.isAbstract(m219.getModifiers())) continue;
                final String name219 = m219.getName();
                Pine.hook(m219, new MethodHook() {
                    @Override public void beforeCall(Pine.CallFrame cf) {
                        try {
                            cf.setResult(buildPatch72CompletedTask(loader, null));
                            LiveTrace.record("Patch219.LocationPaths", "EMPTY",
                                    label219 + "." + name219
                                            + " answered empty, GMS not called",
                                    true, "ok");
                        } catch (Throwable e219) {
                            LiveTrace.record("Patch219.LocationPaths", "ERROR",
                                    label219 + "." + name219 + " failed: " + e219,
                                    true, "fail");
                        }
                    }
                });
                hooked219++;
            }
            walk219 = walk219.getSuperclass();
        }
        LiveTrace.record("Patch219.LocationPaths",
                hooked219 > 0 ? "BY_DESIGN" : "EMPTY",
                label219 + " concrete=" + concrete219.getName()
                        + " hooked=" + hooked219, true, "ok");
    }

    private void hookPatch218SettingsClient(final ClassLoader loader,
            Class<?> concrete218) {
        if (!sPatch215HookedClasses.add("settings:" + concrete218.getName())) return;
        int hooked218 = 0;
        Class<?> walk218 = concrete218;
        while (walk218 != null && !walk218.getName().equals("java.lang.Object")) {
            for (Method m218 : walk218.getDeclaredMethods()) {
                if (!m218.getName().equals("checkLocationSettings")
                        && !m218.getName().equals("isGoogleLocationAccuracyEnabled")) continue;
                final String name218 = m218.getName();
                if (java.lang.reflect.Modifier.isAbstract(m218.getModifiers())) continue;
                Pine.hook(m218, new MethodHook() {
                    @Override public void beforeCall(Pine.CallFrame cf) {
                        try {
                            Object resp218 = name218.equals("checkLocationSettings")
                                    ? buildPatch218SettingsResponse(loader)
                                    : Boolean.TRUE;
                            if (resp218 == null) throw new IllegalStateException(
                                    "settings response construction returned null");
                            cf.setResult(buildPatch72CompletedTask(loader, resp218));
                            LiveTrace.record("Patch218.LocationSettings", "PROFILE",
                                    name218 + " answered present, GMS not called",
                                    true, "ok");
                        } catch (Throwable e218) {
                            try { cf.setResult(buildPatch72CompletedTask(loader, null)); }
                            catch (Throwable ignored218) {}
                            LiveTrace.record("Patch218.LocationSettings", "EMPTY",
                                    name218 + " failed closed: " + e218,
                                    true, "ok");
                        }
                    }
                });
                hooked218++;
            }
            walk218 = walk218.getSuperclass();
        }
        LiveTrace.record("Patch218.LocationSettings",
                hooked218 > 0 ? "BY_DESIGN" : "EMPTY",
                "concrete=" + concrete218.getName() + " hooked=" + hooked218,
                true, "ok");
    }

    private Object buildPatch218SettingsResponse(ClassLoader loader) throws Exception {
        Class<?> states218 = Class.forName(
                "com.google.android.gms.location.LocationSettingsStates",
                false, loader);
        Object statesObj218 = null;
        for (java.lang.reflect.Constructor<?> ctor218
                : states218.getDeclaredConstructors()) {
            Class<?>[] pt218 = ctor218.getParameterTypes();
            boolean allBool218 = pt218.length > 0;
            for (Class<?> t218 : pt218) {
                if (t218 != boolean.class) allBool218 = false;
            }
            if (!allBool218) continue;
            ctor218.setAccessible(true);
            Object[] args218 = new Object[pt218.length];
            java.util.Arrays.fill(args218, Boolean.TRUE);
            statesObj218 = ctor218.newInstance(args218);
            break;
        }
        if (statesObj218 == null) return null;
        // Patch219: LocationSettingsResponse ctor takes
        // LocationSettingsResult, NOT States (218 returned null).
        Class<?> result219 = Class.forName(
                "com.google.android.gms.location.LocationSettingsResult",
                false, loader);
        Class<?> status219 = Class.forName(
                "com.google.android.gms.common.api.Status", false, loader);
        Object statusObj219 = null;
        try {
            java.lang.reflect.Field succ219 = status219.getField("SUCCESS");
            statusObj219 = succ219.get(null);
        } catch (Throwable ignored219) {
            for (java.lang.reflect.Constructor<?> c219
                    : status219.getDeclaredConstructors()) {
                if (c219.getParameterTypes().length == 1
                        && c219.getParameterTypes()[0] == int.class) {
                    c219.setAccessible(true);
                    statusObj219 = c219.newInstance(0);
                    break;
                }
            }
        }
        Object resultObj219 = null;
        for (java.lang.reflect.Constructor<?> ctor219
                : result219.getDeclaredConstructors()) {
            Class<?>[] pt219 = ctor219.getParameterTypes();
            if (pt219.length != 2) continue;
            Object[] args219 = new Object[2];
            boolean ok219 = true;
            for (int i219 = 0; i219 < 2; i219++) {
                if (pt219[i219].isAssignableFrom(states218)) args219[i219] = statesObj218;
                else if (statusObj219 != null
                        && pt219[i219].isAssignableFrom(status219)) args219[i219] = statusObj219;
                else ok219 = false;
            }
            if (!ok219) continue;
            ctor219.setAccessible(true);
            resultObj219 = ctor219.newInstance(args219);
            break;
        }
        if (resultObj219 == null) return null;
        Class<?> resp218 = Class.forName(
                "com.google.android.gms.location.LocationSettingsResponse",
                false, loader);
        for (java.lang.reflect.Constructor<?> ctor218
                : resp218.getDeclaredConstructors()) {
            Class<?>[] pt218 = ctor218.getParameterTypes();
            if (pt218.length == 1 && pt218[0].isAssignableFrom(result219)) {
                ctor218.setAccessible(true);
                Object respObj219 = ctor218.newInstance(resultObj219);
                // Verify states readable before answering.
                try {
                    Object got219 = resp218.getMethod(
                            "getLocationSettingsStates").invoke(respObj219);
                    if (got219 == null) return null;
                } catch (Throwable ignored219) {
                    return null;
                }
                return respObj219;
            }
        }
        return null;
    }

    private boolean hasPatch217FusedMethods(Class<?> c217) {
        Class<?> w217 = c217;
        while (w217 != null && !w217.getName().equals("java.lang.Object")) {
            for (Method m217 : w217.getDeclaredMethods()) {
                String n217 = m217.getName();
                if (n217.equals("getLastLocation")
                        || n217.equals("getCurrentLocation")
                        || n217.equals("requestLocationUpdates")) {
                    return true;
                }
            }
            w217 = w217.getSuperclass();
        }
        return false;
    }

    private void hookPatch215ConcreteClient(final ClassLoader loader,
            Class<?> concrete215) {
        if (!sPatch215HookedClasses.add(concrete215.getName())) return;
        java.util.Set<String> names215 = new java.util.HashSet<>(
                java.util.Arrays.asList("getLastLocation",
                        "getCurrentLocation", "requestLocationUpdates",
                        "removeLocationUpdates", "flushLocations", "getLocationAvailability",
                        "setMockMode", "setMockLocation"));
        int hooked215 = 0;
        Class<?> walk215 = concrete215;
        while (walk215 != null && !walk215.getName().equals("java.lang.Object")) {
            for (Method m215 : walk215.getDeclaredMethods()) {
                if (!names215.contains(m215.getName())) continue;
                if (java.lang.reflect.Modifier.isAbstract(m215.getModifiers())) continue;
                final String name215 = m215.getName();
                Pine.hook(m215, new MethodHook() {
                    @Override public void beforeCall(Pine.CallFrame cf) {
                        try {
                            boolean wantsLoc215 = name215.equals("getLastLocation")
                                    || name215.equals("getCurrentLocation");
                            Object result215 = null;
                            if (name215.equals("getLocationAvailability")) {
                                try {
                                    Class<?> la219 = Class.forName(
                                      "com.google.android.gms.location.LocationAvailability",
                                      false, loader);
                                    for (java.lang.reflect.Constructor<?> c219
                                            : la219.getDeclaredConstructors()) {
                                        if (c219.getParameterTypes().length == 1
                                                && c219.getParameterTypes()[0] == boolean.class) {
                                            c219.setAccessible(true);
                                            result215 = c219.newInstance(Boolean.TRUE);
                                            break;
                                        }
                                    }
                                } catch (Throwable ignored219) {}
                            }
                            if (wantsLoc215) {
                                Double lat215 = VirtualUserSettings.effectiveLocationLatitude();
                                Double lon215 = VirtualUserSettings.effectiveLocationLongitude();
                                if (lat215 != null && lon215 != null) {
                                    Location loc215 = new Location("fused");
                                    loc215.setLatitude(lat215);
                                    loc215.setLongitude(lon215);
                                    loc215.setAccuracy(10f);
                                    loc215.setTime(System.currentTimeMillis());
                                    try { loc215.setElapsedRealtimeNanos(android.os.SystemClock.elapsedRealtimeNanos()); } catch (Throwable ignored215) {}
                                    result215 = loc215;
                                }
                            }
                            cf.setResult(buildPatch72CompletedTask(loader, result215));
                            LiveTrace.record("Patch215.Location",
                                    result215 != null ? "PROFILE" : "EMPTY",
                                    name215 + " answered profile/empty, GMS not called",
                                    true, "ok");
                        } catch (Throwable e215) {
                            try { cf.setResult(buildPatch72CompletedTask(loader, null)); }
                            catch (Throwable ignored215) {}
                            LiveTrace.record("Patch215.Location", "EMPTY",
                                    name215 + " failed closed: " + e215, true, "ok");
                        }
                    }
                });
                hooked215++;
            }
            walk215 = walk215.getSuperclass();
        }
        LiveTrace.record("Patch215.LocationInstall",
                hooked215 > 0 ? "BY_DESIGN" : "ERROR",
                "concrete=" + concrete215.getName() + " hooked=" + hooked215,
                true, hooked215 > 0 ? "ok" : "fail");
        if (hooked215 == 0) {
            HookHealth.recordFailed("fake.LocationHook",
                    new NoSuchMethodException("no concrete FusedLocation methods on "
                            + concrete215.getName()));
        }
    }

    /**
     * Patch 71: derive a stable per-virtual-user GAID from the
     * profile Android ID. UUID.nameUUIDFromBytes is a deterministic
     * type-3 (MD5-based) UUID: the same Android ID always yields
     * the same GAID, so it is stable across restarts; it is a valid
     * UUID string (version 3, variant bits set), and it can never
     * be "0000-0000" — the MD5 output plus the forced version /
     * variant bits guarantee a non-zero value.
     */
    private static String derivePatch71Gaid() {
        String androidId = VirtualUserSettings.effectiveAndroidId();
        if (androidId == null || androidId.isEmpty()) {
            androidId = "0000000000000000";
        }
        UUID uuid = UUID.nameUUIDFromBytes(
                ("gaid:" + androidId).getBytes(
                        java.nio.charset.StandardCharsets.UTF_8));
        return uuid.toString();
    }

    /**
     * Patch 86: the GAID to serve RIGHT NOW — stored per-user
     * value first (valid UUID only), else the P71 derivation.
     * Called from the hook's beforeCall, i.e. after
     * applyUserProfile loaded the profile — never at install
     * time, when the holder is still empty.
     */
    private static String currentPatch71Gaid() {
        String storedGaid = VirtualUserSettings.getGaid();
        if (VirtualUserSettings.isValidGaid(storedGaid)) {
            return storedGaid;
        }
        return derivePatch71Gaid();
    }

    // Patch 86: last GAID the hook served (per process). The
    // fake.GaidId row is updated only when the served value
    // changes, so the HookHealth file is not rewritten on every
    // call (record() rewrites the whole file under a lock).
    private static volatile String sPatch71GaidServed = null;

    /**
     * Patch 86: record which value the hook actually served, on
     * the first call serving it (or when it changes, e.g. a
     * recycled process for another user). This is the proof the
     * P85 checklist wants: "stored profile value" appears here
     * only when a stored GAID was really served.
     */
    private static void recordPatch71GaidServed(String gaid) {
        try {
            if (gaid == null || gaid.equals(sPatch71GaidServed)) {
                return;
            }
            sPatch71GaidServed = gaid;
            String storedGaid = VirtualUserSettings.getGaid();
            boolean stored = VirtualUserSettings.isValidGaid(storedGaid)
                    && gaid.equals(storedGaid);
            HookHealth.recordOk("fake.GaidId",
                    "GAID served by the hook is the "
                            + (stored ? "stored profile value (regenerable from the profile screen)"
                                    : "P71 derivation (no stored value)")
                            + " gaid=" + gaid);
            LiveTrace.record("Patch71.Gaid", "PROFILE",
                    "served gaid=" + gaid, true, "ok");
        } catch (Throwable ignored) {
        }
    }

    /**
     * Patch 72 FIX: answer the Firebase Installation ID (FID)
     * inside the clone without ever calling Firebase.
     *
     * The FID is currently NOT faked: the app gets a fresh random
     * one per clone install, not tied to the profile (NOT_DONE.md,
     * Audit 8). This installs two Pine MethodHooks (beforeCall) that
     * return a stable per-user FID and never call the original:
     *
     * (1) FirebaseInstallations.getId() — returns Task<String>, so
     * the hook returns a COMPLETED Task carrying the fake FID,
     * built by buildPatch72CompletedTask() from the guest's own
     * play-services-tasks classes (Tasks.forResult, with a
     * TaskCompletionSource fallback). Callers that await the Task
     * (including the Firebase Dart/Flutter plugin path and
     * Analytics/Crashlytics/Remote Config) get the fake FID
     * immediately, with no registration network call.
     *
     * (2) Legacy FirebaseInstanceId.getId() — returns String
     * directly, so the hook returns the fake FID as a constant.
     * Mako does not bundle this class (verified in Mako.apk —
     * only FirebaseInstanceIdReceiver and the
     * FirebaseInstanceIdInternal interface are present), so this
     * sub-hook is SKIPPED on Mako. It is installed anyway for
     * older apps that still bundle firebase-iid: that class
     * exposes the same FID namespace, and leaving it unhooked
     * would leak the real ID through the legacy path.
     *
     * Installed for EVERY app, not Mako-only. The Firebase
     * classes live in the APP dex, so they are resolved through
     * the guest ClassLoader (passed in from handleBindApplication,
     * packageContext.getClassLoader()) — NOT getAppClassLoader()
     * and NOT the system loader (same as P71).
     * ClassNotFoundException means the app does not bundle that
     * Firebase API, so there is nothing to hook: SKIPPED, not a
     * failure. Each API has its own HookHealth key so Diagnostics
     * shows them independently. The FID value is NEVER logged in
     * full — only its first 8 characters (plus "...") appear in
     * the HookHealth reason and the LiveTrace line.
     *
     * The FID is a deterministic function of the profile Android
     * ID (see derivePatch72Fid): stable per virtual user across
     * restarts, different per user, and in valid FID format
     * (^[cdef][\w-]{21}$, 22 chars — see the format note in
     * derivePatch72Fid; the brief's plain base64url of the UUID
     * bytes would fail the first-character rule ~94% of the
     * time, so the official 0111 header bits are forced).
     *
     * Patch 73: the FID is now CHANGEABLE. A stored per-user FID
     * (VirtualUserSettings, loaded from the profile store by
     * BlackBoxLoader.applyUserProfile) wins when it is a valid
     * FID; otherwise the P72 derivation above still applies, so
     * existing users with no stored value keep exactly the FID
     * they already had. The user regenerates it from the profile
     * screen (Firebase ID -> Generate), which stores a fresh
     * random valid FID — only the Firebase identity changes,
     * nothing else. HookHealth fake.FirebaseId records which
     * source the served FID came from (stored vs derived).
     *
     * Patch 86: the value is resolved at CALL time (MethodHook.
     * beforeCall), not install time — same install-time freeze
     * as P71 (see installPatch71GaidHook). The completed Task
     * is built fresh per call from the live holder value.
     */
    private void installPatch72FirebaseHook(ClassLoader guestLoader) {
        ClassLoader loader = guestLoader;
        if (loader == null) {
            loader = BActivityThread.class.getClassLoader();
        }
        // Patch 86: resolve the FID at CALL time, not install time
        // (same install-time freeze as P71 — see
        // installPatch71GaidHook). The completed Task is built
        // fresh per call from the live holder value.
        final ClassLoader fidLoader = loader;
        // ---- (1) Modern API: FirebaseInstallations.getId() ----
        try {
            Class<?> installationsClass = Class.forName(
                    "com.google.firebase.installations.FirebaseInstallations",
                    false, loader);
            Method getId = installationsClass.getMethod("getId");
            Pine.hook(getId, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        String servedFid = currentPatch72Fid();
                        Object completedTask = buildPatch72CompletedTask(fidLoader, servedFid);
                        callFrame.setResult(completedTask);
                        recordPatch72FidServed(servedFid);
                    } catch (Throwable e) {
                        try {
                            Object completedTask = buildPatch72CompletedTask(fidLoader, derivePatch72Fid());
                            callFrame.setResult(completedTask);
                        } catch (Throwable ignored) {
                            // AuditFix ISO-06: never let original
                            // getId() run and serve the real FID.
                            try {
                                callFrame.setResult(
                                        buildPatch72CompletedTask(fidLoader, ""));
                            } catch (Throwable ignoredAgain) {
                                callFrame.setResult(null);
                            }
                        }
                        Slog.e(TAG, "Patch 72: lazy FID failed", e);
                    }
                }
            });
            HookHealth.recordOk("fake.FirebaseHook",
                    "Pine hook installed on FirebaseInstallations.getId "
                            + "(FID resolves at call time from the loaded profile, Firebase never called)");
            // Patch 86: the served value is recorded on the first
            // call that serves it (see recordPatch72FidServed) —
            // this row only says the hook resolves at call time.
            HookHealth.recordOk("fake.FirebaseId",
                    "FID resolves at call time (stored profile value when present, else P72 derivation)");
            LiveTrace.record("Patch72.Firebase", "UNVERIFIED",
                    "installed (call-time resolution, install UNVERIFIED until first serve)", true, "ok");
        } catch (ClassNotFoundException e) {
            HookHealth.recordSkipped("fake.FirebaseHook",
                    "FirebaseInstallations not found in this app (no Firebase Installations bundled): "
                            + e.getMessage());
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 72: cannot hook FirebaseInstallations.getId", e);
            HookAudit.recordPine("Pine.FirebaseHook", "ERROR",
                    "install failed: " + e);
            HookHealth.recordFailed("fake.FirebaseHook", e);
        }
        // ---- (2) Legacy API: FirebaseInstanceId.getId() ----
        try {
            Class<?> iidClass = Class.forName(
                    "com.google.firebase.iid.FirebaseInstanceId",
                    false, loader);
            Method getId = iidClass.getMethod("getId");
            // Patch 86: same call-time resolution as the modern
            // hook above — no frozen value.
            Pine.hook(getId, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        String servedFid = currentPatch72Fid();
                        callFrame.setResult(servedFid);
                        recordPatch72FidServed(servedFid);
                    } catch (Throwable e) {
                        try {
                            callFrame.setResult(derivePatch72Fid());
                        } catch (Throwable ignored) {
                            // AuditFix ISO-06: empty, never original.
                            callFrame.setResult("");
                        }
                        Slog.e(TAG, "Patch 72: lazy legacy FID failed", e);
                    }
                }
            });
            HookHealth.recordOk("fake.FirebaseIidHook",
                    "Pine hook installed on FirebaseInstanceId.getId "
                            + "(FID resolves at call time from the loaded profile, Firebase never called)");
            LiveTrace.record("Patch72.FirebaseIid", "UNVERIFIED",
                    "installed (call-time resolution, install UNVERIFIED until first serve)", true, "ok");
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            // Absent getId cannot be called; other FID paths
            // (Patch110 token hooks) still guard. Not a gate
            // failure (log __6 vending blocked).
            HookHealth.recordSkipped("fake.FirebaseIidHook",
                    "FirebaseInstanceId not found in this app (no legacy firebase-iid bundled): "
                            + e.getMessage());
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 72: cannot hook FirebaseInstanceId.getId", e);
            HookAudit.recordPine("Pine.FirebaseIidHook", "ERROR",
                    "install failed: " + e);
            HookHealth.recordFailed("fake.FirebaseIidHook", e);
        }
    }

    /**
     * Patch 72: build an already-completed Task carrying the fake
     * FID, using only the guest's own play-services-tasks classes
     * (resolved through the guest loader — Bcore does not depend
     * on play-services, so everything here is reflection; no
     * compile-time reference to any GMS class exists).
     *
     * Primary: Tasks.forResult(fid) — verified present in Mako's
     * dex (classes3/4/5.dex, proto (Object)Task). Fallback: a
     * fresh TaskCompletionSource with setResult(fid), then
     * getTask() — verified present in Mako's dex. The fallback
     * matters because R8 can strip the static Tasks.forResult
     * helper from an app that never calls it directly, while
     * TaskCompletionSource survives (FirebaseInstallations itself
     * builds its Tasks that way). Throws IllegalStateException
     * if both fail; the caller records FAILED. The returned Task
     * is completed before any app code sees it, so listeners
     * attached later fire immediately on the attaching thread.
     */
    private static Object buildPatch72CompletedTask(ClassLoader loader, Object fid) throws Exception {
        Throwable tasksFailure = null;
        try {
            Class<?> tasksClass = Class.forName(
                    "com.google.android.gms.tasks.Tasks", false, loader);
            Method forResult = tasksClass.getMethod("forResult", Object.class);
            Object task = forResult.invoke(null, fid);
            if (task != null) {
                return task;
            }
        } catch (Throwable e) {
            tasksFailure = e;
        }
        try {
            Class<?> tcsClass = Class.forName(
                    "com.google.android.gms.tasks.TaskCompletionSource",
                    false, loader);
            Constructor<?> tcsCtor = tcsClass.getConstructor();
            Object tcs = tcsCtor.newInstance();
            Method setResult = tcsClass.getMethod("setResult", Object.class);
            setResult.invoke(tcs, fid);
            Method getTask = tcsClass.getMethod("getTask");
            Object task = getTask.invoke(tcs);
            if (task == null) {
                throw new IllegalStateException(
                        "TaskCompletionSource.getTask() returned null");
            }
            return task;
        } catch (Throwable e) {
            throw new IllegalStateException(
                    "Patch 72: cannot build completed Task: Tasks.forResult failed with "
                            + tasksFailure
                            + "; TaskCompletionSource failed with " + e);
        }
    }

    /**
     * Patch 72: derive a stable per-virtual-user Firebase
     * Installation ID (FID) from the profile Android ID.
     * UUID.nameUUIDFromBytes is a deterministic type-3 (MD5-based)
     * UUID: the same Android ID always yields the same FID, so it
     * is stable across restarts. The seed "fid:" keeps this
     * namespace separate from P71's "gaid:" seed.
     *
     * FORMAT (verified, not assumed): a valid FID is exactly 22
     * base64url characters matching ^[cdef][\w-]{21}$ — the
     * official Firebase JS SDK validates exactly that pattern
     * (VALID_FID_PATTERN) and its generateFid() forces the first
     * 4 bits of the first byte to 0111; the iOS SDK does the same.
     * So after taking the 16 UUID bytes we force those header
     * bits (keeping the low 4 bits of the derived byte, so the
     * value stays a pure function of the profile Android ID) and
     * then base64url-encode with no padding: 16 bytes -> 22 chars
     * (5 full 3-byte groups = 20 chars + 1 leftover byte = 2
     * chars). A plain encoding of the UUID bytes would start with
     * an arbitrary alphabet character and fail the ^[cdef] rule
     * ~94% of the time.
     */
    private static String derivePatch72Fid() {
        String androidId = VirtualUserSettings.effectiveAndroidId();
        if (androidId == null || androidId.isEmpty()) {
            androidId = "0000000000000000";
        }
        UUID uuid = UUID.nameUUIDFromBytes(
                ("fid:" + androidId).getBytes(
                        java.nio.charset.StandardCharsets.UTF_8));
        byte[] bytes = new byte[16];
        long msb = uuid.getMostSignificantBits();
        long lsb = uuid.getLeastSignificantBits();
        for (int i = 0; i < 8; i++) {
            bytes[i] = (byte) (msb >> (56 - 8 * i));
            bytes[8 + i] = (byte) (lsb >> (56 - 8 * i));
        }
        // FID header: the first 4 bits MUST be 0111 (official
        // generateFid in the Firebase JS/iOS SDKs; the backend and
        // the JS SDK validate ^[cdef][\w-]{21}$). Keep the low 4
        // bits of the derived byte so the value stays a pure
        // function of the profile Android ID.
        bytes[0] = (byte) (0x70 | (bytes[0] & 0x0F));
        return encodePatch72Base64Url(bytes);
    }

    /**
     * Patch 86: the FID to serve RIGHT NOW — stored per-user
     * value first (valid FID only), else the P72 derivation.
     * Called from the hook's beforeCall, i.e. after
     * applyUserProfile loaded the profile — never at install
     * time, when the holder is still empty.
     */
    private static String currentPatch72Fid() {
        String storedFid = VirtualUserSettings.getFirebaseId();
        if (VirtualUserSettings.isValidFirebaseId(storedFid)) {
            return storedFid;
        }
        return derivePatch72Fid();
    }

    // Patch 86: last FID the hook served (per process). The
    // fake.FirebaseId row is updated only when the served value
    // changes, so the HookHealth file is not rewritten on every
    // call (record() rewrites the whole file under a lock).
    private static volatile String sPatch72FidServed = null;

    /**
     * Patch 86: record which value the hook actually served, on
     * the first call serving it (or when it changes, e.g. a
     * recycled process for another user). Only the first 8
     * characters are logged, as before.
     */
    private static void recordPatch72FidServed(String fid) {
        try {
            if (fid == null || fid.equals(sPatch72FidServed)) {
                return;
            }
            sPatch72FidServed = fid;
            String storedFid = VirtualUserSettings.getFirebaseId();
            boolean stored = VirtualUserSettings.isValidFirebaseId(storedFid)
                    && fid.equals(storedFid);
            String fidPreview = fid.substring(0, 8) + "...";
            HookHealth.recordOk("fake.FirebaseId",
                    "FID served by the hook is the "
                            + (stored ? "stored profile value (regenerable from the profile screen)"
                                    : "P72 derivation (no stored value)")
                            + " fid=" + fidPreview);
            LiveTrace.record("Patch72.Firebase", "PROFILE",
                    "served fid=" + fidPreview, true, "ok");
        } catch (Throwable ignored) {
        }
    }

    /**
     * Patch 72: base64url-encode 16 bytes with no padding ->
     * exactly 22 characters in [A-Za-z0-9_-]. Hand-rolled on
     * purpose: java.util.Base64 is API 26+ and Bcore has minSdk
     * 21 with no coreLibraryDesugaring, so it would throw
     * NoClassDefFoundError on API 21-25 devices. 16 bytes = 5
     * full 3-byte groups (20 chars) + 1 leftover byte (2 chars);
     * the last char carries only 2 real bits, so it is always
     * one of A/Q/g/w. Only Java stdlib is used (StringBuilder).
     */
    private static String encodePatch72Base64Url(byte[] bytes) {
        final String alphabet =
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        StringBuilder out = new StringBuilder(22);
        int i = 0;
        while (i + 3 <= bytes.length) {
            int b0 = bytes[i] & 0xFF;
            int b1 = bytes[i + 1] & 0xFF;
            int b2 = bytes[i + 2] & 0xFF;
            out.append(alphabet.charAt(b0 >> 2));
            out.append(alphabet.charAt(((b0 & 0x03) << 4) | (b1 >> 4)));
            out.append(alphabet.charAt(((b1 & 0x0F) << 2) | (b2 >> 6)));
            out.append(alphabet.charAt(b2 & 0x3F));
            i += 3;
        }
        if (i < bytes.length) {
            int b0 = bytes[i] & 0xFF;
            out.append(alphabet.charAt(b0 >> 2));
            out.append(alphabet.charAt((b0 & 0x03) << 4));
        }
        return out.toString();
    }

    // ------------------------------------------------------------------
    // Patch 73 (Item 2: STORAGE — Java StatFs + randomized free space)
    // ------------------------------------------------------------------

    /**
     * Patch 73: HookHealth key for the Java StatFs hook (one row —
     * the Os.statvfs hook covers every StatFs getter at once).
     */
    private static final String PATCH73_STATFS_KEY = "fake.StatFsHook";

    /**
     * Patch 73: one shared source of fake storage totals for the
     * Java Os.statvfs hook below AND the native statvfs/statvfs64
     * hooks (NativeIOHook.cpp — the profile is pushed there with
     * NativeCore.setStatvfsProfile, so the two sides can never
     * disagree on the total or the base free fraction; only the
     * per-read jitter differs, and it is bounded the same way on
     * both sides).
     *
     * Derivation (same style as P71's "gaid:" / P72's "fid:" seeds):
     * UUID.nameUUIDFromBytes("statfs:" + effectiveAndroidId) is a
     * deterministic type-3 UUID — the same profile Android ID always
     * yields the same profile, so totals are stable per virtual user
     * across restarts and different per user.
     *   total: 128 GiB when the seed's first bit is 0, else 256 GiB
     *     (both are real storage options for the six DEVICE_TABLE
     *     models — P72's note — so either value is plausible).
     *   base free: 35% + (seed byte 1 / 255) * 25% -> 35.0–60.0%
     *     of total (seeded random, never fixed).
     *   avail: free minus a 1% reserved slice (P72 rule — applied
     *     per read in jitteredPatch73FreeBlocks, so avail always
     *     tracks the jittered free).
     * f_files/f_ffree/f_favail keep the P72 documented constants
     * (8,388,608 inodes, 75% free) — inodes are not fingerprinted
     * the way block totals are, and P72 already documented them.
     */
    private static final class Patch73StatvfsProfile {
        final long totalBlocks;     // 4096-byte blocks
        final long baseFreeBlocks;  // before per-read jitter
        final int totalGiB;
        final int freePermille;     // base free fraction, 350..600

        Patch73StatvfsProfile(long totalBlocks, long baseFreeBlocks,
                              int totalGiB, int freePermille) {
            this.totalBlocks = totalBlocks;
            this.baseFreeBlocks = baseFreeBlocks;
            this.totalGiB = totalGiB;
            this.freePermille = freePermille;
        }
    }

    /**
     * Patch 73: derive the per-profile storage totals from the
     * profile Android ID (see Patch73StatvfsProfile). Never null;
     * falls back to the P72 fixed profile (128 GiB, 38% free) if
     * the Android ID is unreadable, so a derivation failure can
     * never leave the hook with no values.
     */
    private static Patch73StatvfsProfile derivePatch73StatvfsProfile() {
        int totalGiB = 128;
        int freePermille = 380;
        try {
            String androidId = VirtualUserSettings.effectiveAndroidId();
            if (androidId == null || androidId.isEmpty()) {
                androidId = "0000000000000000";
            }
            UUID uuid = UUID.nameUUIDFromBytes(
                    ("statfs:" + androidId).getBytes(
                            java.nio.charset.StandardCharsets.UTF_8));
            byte[] bytes = new byte[16];
            long msb = uuid.getMostSignificantBits();
            long lsb = uuid.getLeastSignificantBits();
            for (int i = 0; i < 8; i++) {
                bytes[i] = (byte) (msb >> (56 - 8 * i));
                bytes[8 + i] = (byte) (lsb >> (56 - 8 * i));
            }
            totalGiB = (bytes[0] & 0x01) == 0 ? 128 : 256;
            freePermille = 350 + ((bytes[1] & 0xFF) * 250 / 255);
        } catch (Throwable ignored) {
            // Fall back to the P72 fixed profile (see above).
            totalGiB = 128;
            freePermille = 380;
        }
        long totalBlocks = (long) totalGiB * 1024L * 1024L * 1024L / 4096L;
        long baseFreeBlocks = totalBlocks * freePermille / 1000L;
        return new Patch73StatvfsProfile(totalBlocks, baseFreeBlocks,
                totalGiB, freePermille);
    }

    // Patch 86: last Android ID the native statvfs profile was
    // pushed for. The native hook is re-pushed only when the
    // profile identity changes (first call after load, or a
    // recycled process for another user) — the push is an
    // idempotent atomic store, safe to repeat, but there is no
    // reason to pay for it on every read.
    private static volatile String sPatch73NativePushedAndroidId = null;

    /**
     * Patch 86: push the CURRENT (lazily derived) StatFs profile
     * to the native hook, once per profile identity. The install
     * -time push used the pre-profile fallback; without this,
     * native statvfs reads would keep the frozen user-0 totals
     * while Java reads serve the correct per-user ones.
     */
    private static void pushPatch73StatvfsProfileToNative(Patch73StatvfsProfile profile) {
        try {
            String androidId = VirtualUserSettings.effectiveAndroidId();
            if (androidId == null || androidId.isEmpty()) {
                androidId = "0000000000000000";
            }
            if (androidId.equals(sPatch73NativePushedAndroidId)) {
                return;
            }
            NativeCore.setStatvfsProfile(profile.totalBlocks, profile.baseFreeBlocks);
            sPatch73NativePushedAndroidId = androidId;
        } catch (Throwable ignored) {
        }
    }

    /** Patch 73: per-read jitter source (java.util.Random is thread-safe). */
    private static final Random PATCH73_JITTER_RANDOM = new Random();

    /**
     * Patch 73: one read's free/avail blocks — the profile base free
     * plus a fresh uniform jitter of at most ±1% of the total, so
     * EVERY read gives a new value while a before/after-write
     * comparison never sees a wild jump (a real disk's free space
     * also moves between reads). Returns {freeBlocks, availBlocks};
     * clamped so free stays in [1, total - 1] and avail stays in
     * [0, free]. The native hook applies the same ±1% band around
     * the same base values, so the two sides agree on the total and
     * the base free fraction and differ only inside the jitter band.
     */
    private static long[] jitteredPatch73FreeBlocks(Patch73StatvfsProfile profile) {
        long jitterRange = profile.totalBlocks / 100L;
        long jitter = 0L;
        if (jitterRange > 0L) {
            double u = PATCH73_JITTER_RANDOM.nextDouble() * 2.0 - 1.0;
            jitter = (long) (u * jitterRange);
        }
        long freeBlocks = profile.baseFreeBlocks + jitter;
        if (freeBlocks < 1L) {
            freeBlocks = 1L;
        } else if (freeBlocks > profile.totalBlocks - 1L) {
            freeBlocks = profile.totalBlocks - 1L;
        }
        long availBlocks = freeBlocks - profile.totalBlocks / 100L;
        if (availBlocks < 0L) {
            availBlocks = 0L;
        } else if (availBlocks > freeBlocks) {
            availBlocks = freeBlocks;
        }
        return new long[]{freeBlocks, availBlocks};
    }

    /** Patch 73: format a 4096-byte block count as GiB with one decimal (e.g. "48.6"). */
    private static String formatPatch73GiB(long blocks) {
        long tenths = blocks * 4096L * 10L / (1024L * 1024L * 1024L);
        return (tenths / 10L) + "." + (tenths % 10L);
    }

    /**
     * Patch 73: true iff the path is an app-storage path whose
     * totals get faked — the same scope as the native statvfs hook
     * (NativeIOHook.cpp isAppStoragePath): the clone's own data dir
     * (/data/data/<pkg>, /data/user[/_de]/0/<pkg>), the data
     * partition itself (exact "/data"), or the emulated storage
     * (/storage/..., /sdcard...). /system, /vendor, /product,
     * /apex, /cache, /data/misc and everything else keep real
     * totals. Relative paths are resolved against the process cwd
     * (new File(path).getAbsolutePath()) — the same resolution the
     * native hook does with getcwd.
     *
     * NOTE: after P72's data-path hooks, the path an app passes is
     * usually the FAKE data path (/data/user/<hostUid>/<pkg>/...) —
     * it still matches the "/data/user/" prefix, so it is faked.
     */
    private static boolean isPatch73AppStoragePath(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        String abs = path;
        if (!abs.startsWith("/")) {
            try {
                abs = new File(path).getAbsolutePath();
            } catch (Throwable ignored) {
                return false;
            }
        }
        if ("/data".equals(abs)) {
            return true;
        }
        return abs.startsWith("/data/data/")
                || abs.startsWith("/data/user/")
                || abs.startsWith("/data/user_de/")
                || abs.startsWith("/storage/")
                || abs.startsWith("/sdcard");
    }

    /**
     * Patch 73 (Item 2: STORAGE) — close the Java StatFs hole and
     * randomize free space, on BOTH sides of the Java/native line.
     *
     * HOOK POINT (chosen by code reading, not guessing):
     * AOSP android.os.StatFs (verified against the API 30 source
     * and the current AOSP master — the file is unchanged in shape):
     * the constructor and restat() both go through ONE private
     * static method, doStat(path), which calls
     * android.system.Os.statvfs(path); and ALL eleven public
     * getters (getBlockSize/Long, getBlockCount/Long,
     * getFreeBlocks/Long, getFreeBytes, getAvailableBlocks/Long,
     * getAvailableBytes, getTotalBytes) read the StructStatVfs
     * that doStat returned — they read its fields directly, they
     * do NOT delegate to each other. So hooking
     * android.system.Os.statvfs(String) — one public static method
     * — covers every StatFs instance, every getter, restat, AND
     * direct Os.statvfs callers, with the path in hand (args[0])
     * so out-of-scope paths can pass through to the original.
     *
     * WHY NOT the alternatives:
     *  - Pine on the eleven StatFs getters: the getters cannot see
     *    the path (mStat is private, StatFs has no getPath), so a
     *    /system StatFs would get the same fake totals as a /data
     *    one; eleven hooks instead of one.
     *  - Pine on private StatFs.doStat: it is a private framework
     *    method — reflective access from app code is blocked by the
     *    hidden-API enforcement for targetSdk 30+ apps, so the
     *    install would fail on exactly the apps that matter.
     *  - A native GOT hook on /apex libcore (libjavacore.so, where
     *    Linux.statvfs lives): the GOT patcher only scans /data/
     *    libs (+ libart/libnativeloader) — NativeIOHook.cpp line
     *    ~2352 — so it provably never sees libcore, and widening
     *    it to patch a system lib's GOT could corrupt framework
     *    calls. Rejected.
     *
     * HOW IT WORKS: a Pine MethodHook (afterCall) on
     * Os.statvfs(String). The original runs first, so a bad path
     * still throws ErrnoException (StatFs still throws
     * IllegalArgumentException) and the real f_fsid/f_flag/
     * f_namemax are available to copy into the fake struct. Only
     * when the original succeeded AND the path is in scope is the
     * result replaced with a new StructStatVfs carrying the fake
     * size fields (public constructor, public final fields — all
     * public API since API 21, no hidden-API access anywhere).
     * The fake values come from derivePatch73StatvfsProfile (same
     * seed as the native hook — see below) plus a fresh per-read
     * jitter, so Java and native agree on the total and the base
     * free fraction and differ only inside the ±1% jitter band.
     *
     * NATIVE PUSH: the profile (totalBlocks + baseFreeBlocks) is
     * pushed to the native hook with
     * NativeCore.setStatvfsProfile BEFORE the Pine hook installs,
     * so the native my_statvfs/my_statvfs64 fill uses the same
     * randomized profile instead of the P72 fixed constants. The
     * push is best-effort (a JNI failure is recorded in the reason
     * but does not fail the Java hook — the native side then keeps
     * the P72 fixed fallback). The native hook is already installed
     * by this point (IOCore.enableRedirect -> NativeCore.enableIO
     * runs earlier in handleBindApplication), so the push lands on
     * live hooks.
     *
     * Installed for every app (not Mako-only). Never throws.
     */
    private void installPatch73StatFsHook() {
        final Patch73StatvfsProfile profile = derivePatch73StatvfsProfile();
        // (1) Push the profile to the native hook first.
        String nativePush = "native push skipped";
        try {
            NativeCore.setStatvfsProfile(profile.totalBlocks, profile.baseFreeBlocks);
            nativePush = "native profile pushed (total=" + profile.totalGiB + "GiB)";
        } catch (Throwable e) {
            nativePush = "native push failed (" + e + ") — native keeps P72 fixed totals";
            Slog.e(TAG, "Patch 73: NativeCore.setStatvfsProfile failed", e);
        }
        // (2) Pine afterCall hook on android.system.Os.statvfs(String).
        try {
            Method statvfs = android.system.Os.class.getMethod("statvfs", String.class);
            Pine.hook(statvfs, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        if (callFrame.hasThrowable()) {
                            return;
                        }
                        Object[] args = callFrame.args;
                        if (args == null || args.length < 1 || !(args[0] instanceof String)) {
                            return;
                        }
                        String path = (String) args[0];
                        if (!isPatch73AppStoragePath(path)) {
                            return;
                        }
                        Object result = callFrame.getResult();
                        if (!(result instanceof android.system.StructStatVfs)) {
                            return;
                        }
                        android.system.StructStatVfs real =
                                (android.system.StructStatVfs) result;
                        // Patch 86: derive the profile fresh per
                        // call — the install-time `profile` was
                        // frozen from the empty holder (same bug as
                        // P71/P72). The derivation is deterministic
                        // from the loaded holder, so every read for
                        // this user agrees; a recycled process for
                        // another user re-derives from its own
                        // holder automatically.
                        Patch73StatvfsProfile liveProfile = derivePatch73StatvfsProfile();
                        pushPatch73StatvfsProfileToNative(liveProfile);
                        long[] freeAvail = jitteredPatch73FreeBlocks(liveProfile);
                        android.system.StructStatVfs fake =
                                new android.system.StructStatVfs(
                                        4096L, 4096L,
                                        liveProfile.totalBlocks,
                                        freeAvail[0], freeAvail[1],
                                        8388608L, 6291456L, 6291456L,
                                        real.f_fsid, real.f_flag, real.f_namemax);
                        callFrame.setResult(fake);
                        LiveTrace.recordSampled("Patch73.StatFs", "PROFILE",
                                path + " total=" + formatPatch73GiB(liveProfile.totalBlocks)
                                        + "GiB free=" + formatPatch73GiB(freeAvail[0])
                                        + "GiB avail=" + formatPatch73GiB(freeAvail[1]) + "GiB",
                                true, "ok", "Patch73.StatFs|" + path);
                    } catch (Throwable ignored) {
                        // Fail open: the original (real-totals) result stands.
                    }
                }
            });
            // Patch 86: the install-time totals above are only the
            // pre-profile fallback — the afterCall below derives
            // the profile fresh per call from the loaded holder
            // (the install-time derivation was frozen from the
            // empty holder, user 0 on every phone — same bug as
            // P71/P72), and re-pushes the native profile on first
            // call. This row therefore states the resolution, not
            // a value.
            HookHealth.recordOk(PATCH73_STATFS_KEY,
                    "Pine hook installed on android.system.Os.statvfs "
                            + "(afterCall returns per-profile fake totals for in-scope paths; totals resolve at call time from the loaded profile + per-read jitter; install-time native push is the pre-profile fallback, re-pushed on first call; " + nativePush + ")");
            LiveTrace.record("Patch73.StatFs", "BY_DESIGN",
                    "installed (call-time resolution; pre-profile total=" + profile.totalGiB + "GiB) (" + nativePush + ")",
                    true, "ok");
        } catch (NoSuchMethodException e) {
            HookHealth.recordSkipped(PATCH73_STATFS_KEY,
                    "android.system.Os.statvfs not present on this Android version");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 73: cannot hook android.system.Os.statvfs", e);
            HookAudit.recordPine("Pine.StatFsHook", "ERROR", "install failed: " + e);
            HookHealth.recordFailed(PATCH73_STATFS_KEY, e);
        }
    }

    // ------------------------------------------------------------------
    // Patch 80 (STORAGE — File.get*Space profile totals)
    // ------------------------------------------------------------------

    /**
     * Patch 80: which value the combined P72/P80 File hook returns
     * from the P73 profile (see applyPatch80FileSpaceOverride).
     */
    private static final int PATCH80_SPACE_TOTAL = 0;
    private static final int PATCH80_SPACE_FREE = 1;
    private static final int PATCH80_SPACE_USABLE = 2;

    /**
     * Patch 80 (STORAGE — java.io.File.getFreeSpace() /
     * getTotalSpace() / getUsableSpace() must return the PROFILE
     * storage values, not the real host totals).
     *
     * ROUTING (corrected — the P80 brief's "Libcore.os" line was
     * wrong; verified from the code, not assumed):
     * AOSP ojluni java/io/File.java delegates the three methods to
     * FileSystem.getSpace(this, SPACE_*), i.e. UnixFileSystem.getSpace
     * -&gt; native getSpace0 (libjavacore) -&gt; bionic statvfs(3)
     * directly. They NEVER pass through android.system.Os.statvfs —
     * so the P73 Pine hook on Os.statvfs cannot see them, and the
     * native GOT hook cannot either (it only patches /data/ libs,
     * never /apex libcore — NativeIOHook.cpp). The only hook point
     * left is the three Java methods themselves. (P72's own comment
     * at hookPatch72FileMethod already says the same: getSpace0 is
     * the native behind these methods.)
     *
     * DESIGN (audit-driven — NO second Pine.hook on these methods):
     * P72 already Pine-hooks all three (beforeCall thisObject swap
     * so the native getSpace0 runs on the real path). A second
     * Pine.hook on the same method has no precedent in this codebase
     * and Pine's chaining behaviour is unverifiable from the tree
     * (pine-core is not vendored here), so this patch EXTENDS the
     * existing P72 hook instead: the same MethodHook carries both
     * the P72 beforeCall swap and this afterCall override. The
     * install order (P73 before P72) can therefore never unhook
     * either half. Called only from hookPatch72FileMethod's
     * afterCall, only when the P73 profile was supplied.
     *
     * PRE-SWAP PATH: by the time afterCall runs, P72's beforeCall
     * may already have replaced callFrame.thisObject with a
     * real-path File (the CloneLab blackbox path — it must NEVER
     * be logged). The scope test therefore runs on the
     * caller-visible path, recovered with P72's own reverse map
     * (fakeFileFor): a swapped File maps back to exactly the fake
     * path the app passed; a never-swapped File maps to itself
     * (unless the app literally holds a leaked real path, in which
     * case it maps to the fake path — the scope outcome is the
     * same, both are in-scope, and the path is never logged).
     *
     * ZERO-GUARD: unlike Os.statvfs (throws on a bad path, so
     * P73's hasThrowable guard suffices), File's space methods
     * return 0 and NEVER throw (JDK contract: 0L when the size
     * cannot be obtained). An original result of 0 therefore means
     * "nonexistent path" and passes through unforged — otherwise a
     * nonexistent in-scope dir would report ~48 GiB instead of 0,
     * breaking the API contract and itself a detectable anomaly.
     *
     * VALUES (same source as P73 — no second source of truth):
     * total = profile.totalBlocks * 4096 (never jittered, identical
     * on every read); free/avail = ONE fresh jittered pair per call
     * (jitteredPatch73FreeBlocks), so the pair is self-consistent
     * (avail &lt;= free) within the call. Cross-read agreement is the
     * already-accepted P73 band: free/avail lie within
     * [baseFree - 1%, baseFree + 1%] of total, so two reads can
     * differ by up to 2% of total and a later getUsableSpace() can
     * exceed an earlier getFreeSpace() by up to 1% — documented in
     * CHANGES_BN.md / NOT_DONE.md, not assumed away.
     *
     * Never throws. No per-call LiveTrace line (these methods can
     * be called in a loop); the single install line is emitted by
     * installPatch72DataPathHooks.
     */
    private static void applyPatch80FileSpaceOverride(Pine.CallFrame callFrame,
                                                      final Patch72Paths paths,
                                                      final Patch73StatvfsProfile profile,
                                                      int spaceKind) {
        try {
            if (callFrame.hasThrowable()) {
                return;
            }
            Object result = callFrame.getResult();
            if (!(result instanceof Long)) {
                return;
            }
            long original = ((Long) result).longValue();
            if (original == 0L) {
                // Nonexistent path (see the ZERO-GUARD above) — the
                // original 0 stands, unforged.
                return;
            }
            Object target = callFrame.thisObject;
            if (!(target instanceof File)) {
                return;
            }
            // Caller-visible path: reverse the P72 swap (never log it).
            String callerPath = fakeFileFor(paths, (File) target).getPath();
            if (!isPatch73AppStoragePath(callerPath)) {
                return;
            }
            // Patch 86: derive the profile fresh per call — the
            // `profile` parameter was frozen at install time from
            // the empty holder (same bug as P73). The parameter
            // stays (it marks the P80 methods), but the live
            // derivation wins.
            Patch73StatvfsProfile liveProfile = derivePatch73StatvfsProfile();
            long[] freeAvail = jitteredPatch73FreeBlocks(liveProfile);
            long value;
            if (spaceKind == PATCH80_SPACE_TOTAL) {
                value = liveProfile.totalBlocks * 4096L;
            } else if (spaceKind == PATCH80_SPACE_FREE) {
                value = freeAvail[0] * 4096L;
            } else if (spaceKind == PATCH80_SPACE_USABLE) {
                value = freeAvail[1] * 4096L;
            } else {
                return;
            }
            callFrame.setResult(Long.valueOf(value));
        } catch (Throwable ignored) {
            // Fail open: the original (real-totals) result stands.
        }
    }

    // ------------------------------------------------------------------
    // Patch 72 (Item 1: DATA PATH HIDING)
    // ------------------------------------------------------------------

    /**
     * Patch 72: HookHealth keys for the data-path hooks. One key per
     * hook (per method name — a File method's overloads share its
     * key). The probe-failure and bad-input paths record FAILED on
     * every key here, so a clone that installs nothing still shows
     * all 26 lines.
     */
    private static final String[] PATCH72_GETTER_KEYS = {
            "fake.DataPath.getDataDir",
            "fake.DataPath.getFilesDir",
            "fake.DataPath.getCacheDir",
            "fake.DataPath.getDatabasePath",
            "fake.DataPath.getCodeCacheDir",
            "fake.DataPath.getNoBackupFilesDir",
            "fake.DataPath.getDir",
            "fake.DataPath.getExternalFilesDir",
            "fake.DataPath.getExternalCacheDir",
            "fake.DataPath.getObbDir",
    };

    private static final String[] PATCH72_FILE_KEYS = {
            "fake.DataPath.File.exists",
            "fake.DataPath.File.isDirectory",
            "fake.DataPath.File.isFile",
            "fake.DataPath.File.mkdir",
            "fake.DataPath.File.list",
            "fake.DataPath.File.createNewFile",
            "fake.DataPath.File.lastModified",
            "fake.DataPath.File.setReadable",
            "fake.DataPath.File.setWritable",
            "fake.DataPath.File.setExecutable",
            "fake.DataPath.File.setLastModified",
            "fake.DataPath.File.setReadOnly",
            "fake.DataPath.File.getFreeSpace",
            "fake.DataPath.File.getTotalSpace",
            "fake.DataPath.File.getUsableSpace",
    };

    private static final String PATCH72_SQLITE_KEY = "fake.DataPath.SQLite.openDatabase";

    /**
     * Patch 122 (Item 1): HookHealth keys for the additional
     * presentation channels closed on top of Patch 72 — the
     * plural external getters (File[]), Context.getApplicationInfo
     * (answered with a rewritten copy), getPackageCodePath /
     * getPackageResourcePath, getSharedPreferencesPath, and the
     * PackageManager-query ApplicationInfo rewrite
     * (Patch122PathHide, recorded once per process from the PM
     * proxy; FAILED here when the redirect probe fails and the
     * rewrite stays gated off).
     */
    private static final String[] PATCH122_CONTEXT_KEYS = {
            "fake.DataPath.Context.getExternalFilesDirs",
            "fake.DataPath.Context.getExternalCacheDirs",
            "fake.DataPath.Context.getExternalMediaDirs",
            "fake.DataPath.Context.getObbDirs",
            "fake.DataPath.Context.getApplicationInfo",
            "fake.DataPath.Context.getPackageCodePath",
            "fake.DataPath.Context.getPackageResourcePath",
            "fake.DataPath.Context.getSharedPreferencesPath",
    };

    private static final String PATCH122_PM_KEY = "fake.DataPath.PMApplicationInfo";

    /**
     * Patch 72: the path prefixes the hooks rewrite between
     * (Patch 122 adds the device-protected data dir and the app
     * dir families). Immutable; one instance is captured by
     * every hook installed for this clone process. A null real
     * base means "no rewrite for that family" (the external
     * getters already return clean paths on stock Android, so
     * they pass through; a DE/app family whose IOCore redirect
     * probe failed is nulled at install — fail closed per
     * family, never present an unbacked fake path).
     */
    private static final class Patch72Paths {
        final String realDataDir;
        final String fakeDataDir;
        final String realExternalBase;
        final String fakeExternalBase;
        final String realObbBase;
        final String fakeObbBase;
        final String realDeDataDir;
        final String fakeDeDataDir;
        final String realAppDir;
        final String fakeAppDir;

        Patch72Paths(String realDataDir, String fakeDataDir,
                     String realExternalBase, String fakeExternalBase,
                     String realObbBase, String fakeObbBase,
                     String realDeDataDir, String fakeDeDataDir,
                     String realAppDir, String fakeAppDir) {
            this.realDataDir = realDataDir;
            this.fakeDataDir = fakeDataDir;
            this.realExternalBase = realExternalBase;
            this.fakeExternalBase = fakeExternalBase;
            this.realObbBase = realObbBase;
            this.fakeObbBase = fakeObbBase;
            this.realDeDataDir = realDeDataDir;
            this.fakeDeDataDir = fakeDeDataDir;
            this.realAppDir = realAppDir;
            this.fakeAppDir = fakeAppDir;
        }
    }

    /** Patch 72: strip one trailing slash (never the root "/"). */
    private static String stripTrailingSlash(String path) {
        if (path != null && path.length() > 1 && path.endsWith("/")) {
            return path.substring(0, path.length() - 1);
        }
        return path;
    }

    /**
     * Patch 72: true iff path is exactly prefix, or prefix + "/...".
     * The boundary check matters: without it, a real data dir of
     * ".../user/0/com.foo" would also match ".../user/0/com.foobar".
     */
    private static boolean startsWithDir(String path, String prefix) {
        if (path == null || prefix == null) {
            return false;
        }
        if (!path.startsWith(prefix)) {
            return false;
        }
        return path.length() == prefix.length()
                || path.charAt(prefix.length()) == '/';
    }

    /** Patch 72: real path -> fake path, or the input unchanged. */
    private static String fakePathFor(Patch72Paths paths, String realPath) {
        if (realPath == null || paths == null) {
            return realPath;
        }
        if (startsWithDir(realPath, paths.realDataDir)) {
            return paths.fakeDataDir + realPath.substring(paths.realDataDir.length());
        }
        if (startsWithDir(realPath, paths.realExternalBase)) {
            return paths.fakeExternalBase + realPath.substring(paths.realExternalBase.length());
        }
        if (startsWithDir(realPath, paths.realObbBase)) {
            return paths.fakeObbBase + realPath.substring(paths.realObbBase.length());
        }
        // Patch 122 families. Order after the data dir is safe:
        // the real DE/app prefixes share no prefix with the real
        // data dir (data/user_de/... and data/app/... vs
        // data/user/<vuid>/<pkg>), and startsWithDir is
        // boundary-checked.
        if (startsWithDir(realPath, paths.realDeDataDir)) {
            return paths.fakeDeDataDir + realPath.substring(paths.realDeDataDir.length());
        }
        if (startsWithDir(realPath, paths.realAppDir)) {
            return paths.fakeAppDir + realPath.substring(paths.realAppDir.length());
        }
        return realPath;
    }

    /** Patch 72: fake path -> real path, or the input unchanged. */
    private static String realPathFor(Patch72Paths paths, String fakePath) {
        if (fakePath == null || paths == null) {
            return fakePath;
        }
        if (startsWithDir(fakePath, paths.fakeDataDir)) {
            return paths.realDataDir + fakePath.substring(paths.fakeDataDir.length());
        }
        if (startsWithDir(fakePath, paths.fakeExternalBase)) {
            if (paths.realExternalBase == null) {
                return fakePath;
            }
            return paths.realExternalBase + fakePath.substring(paths.fakeExternalBase.length());
        }
        if (startsWithDir(fakePath, paths.fakeObbBase)) {
            if (paths.realObbBase == null) {
                return fakePath;
            }
            return paths.realObbBase + fakePath.substring(paths.fakeObbBase.length());
        }
        if (startsWithDir(fakePath, paths.fakeDeDataDir)) {
            if (paths.realDeDataDir == null) {
                return fakePath;
            }
            return paths.realDeDataDir + fakePath.substring(paths.fakeDeDataDir.length());
        }
        if (startsWithDir(fakePath, paths.fakeAppDir)) {
            if (paths.realAppDir == null) {
                return fakePath;
            }
            return paths.realAppDir + fakePath.substring(paths.fakeAppDir.length());
        }
        return fakePath;
    }

    /** Patch 72: real File -> fake File, or the input unchanged. */
    private static File fakeFileFor(Patch72Paths paths, File real) {
        if (real == null) {
            return null;
        }
        String abs = real.getAbsolutePath();
        String fake = fakePathFor(paths, abs);
        if (fake.equals(abs)) {
            return real;
        }
        return new File(fake);
    }

    /**
     * Patch 126 item 1.13: File.getCanonicalPath and
     * getCanonicalFile resolve symlinks and dot segments, so
     * they could hand back the real clone path beside the
     * fake data dir every getter reports. Presentation only:
     * the canonical result is normalised lexically and the
     * known real prefixes are rewritten to the fake ones.
     * The file itself and every IO path are untouched, and a
     * failure leaves the original result standing. Unknown
     * symlink targets outside the known prefixes still show
     * as they are.
     */
    private static final java.util.concurrent.atomic.AtomicBoolean
            sPatch126CanonicalInstalled =
                    new java.util.concurrent.atomic.AtomicBoolean(
                            false);

    private static void installPatch126CanonicalHooks(
            final Patch72Paths paths) {
        // Double hook guard: this install runs on every bind
        // path that rebuilds the data path prefixes, and a
        // second Pine hook on the same File methods would
        // rewrite twice and double count markers. The first
        // paths snapshot wins for the process, the same rule
        // the other one shot identity installs use.
        if (!sPatch126CanonicalInstalled.compareAndSet(
                false, true)) {
            Patch126Marker.mark("CanonicalPath.installed",
                    "BY_DESIGN", "already installed, skipped");
            return;
        }
        try {
            java.lang.reflect.Method pathMethod = File.class
                    .getMethod("getCanonicalPath");
            Pine.hook(pathMethod, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame frame) {
                    try {
                        if (frame.hasThrowable()
                                || !(frame.getResult()
                                        instanceof String)) {
                            return;
                        }
                        String result = (String) frame.getResult();
                        String rewritten = rewriteCanonical(
                                paths, result);
                        if (!rewritten.equals(result)) {
                            frame.setResult(rewritten);
                            Patch126Marker.mark(
                                    "CanonicalPath.rewritten",
                                    "PROFILE", "getCanonicalPath");
                        }
                    } catch (Throwable ignored) {
                        // Original result stands.
                    }
                }
            });
            java.lang.reflect.Method fileMethod = File.class
                    .getMethod("getCanonicalFile");
            Pine.hook(fileMethod, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame frame) {
                    try {
                        if (frame.hasThrowable()
                                || !(frame.getResult()
                                        instanceof File)) {
                            return;
                        }
                        File result = (File) frame.getResult();
                        String rewritten = rewriteCanonical(paths,
                                result.getAbsolutePath());
                        if (!rewritten.equals(
                                result.getAbsolutePath())) {
                            frame.setResult(new File(rewritten));
                            Patch126Marker.mark(
                                    "CanonicalPath.rewritten",
                                    "PROFILE", "getCanonicalFile");
                        }
                    } catch (Throwable ignored) {
                        // Original result stands.
                    }
                }
            });
            Patch126Marker.mark("CanonicalPath.installed", "FAKE",
                    "getCanonicalPath and getCanonicalFile");
        } catch (Throwable e) {
            sPatch126CanonicalInstalled.set(false);
            Patch126Marker.mark("CanonicalPath.fallback", "REAL",
                    e.getClass().getSimpleName());
        }
    }

    private static String rewriteCanonical(Patch72Paths paths,
            String canonical) {
        if (canonical == null) {
            return null;
        }
        String normalised = canonical;
        try {
            java.util.Deque<String> parts =
                    new java.util.ArrayDeque<>();
            for (String part : canonical.split("/")) {
                if (part.isEmpty() || ".".equals(part)) {
                    continue;
                }
                if ("..".equals(part)) {
                    if (!parts.isEmpty()) {
                        parts.removeLast();
                    }
                    continue;
                }
                parts.addLast(part);
            }
            StringBuilder out = new StringBuilder();
            for (String part : parts) {
                out.append('/').append(part);
            }
            normalised = out.length() == 0 ? "/" : out.toString();
        } catch (Throwable ignored) {
            normalised = canonical;
        }
        String fake = fakePathFor(paths, normalised);
        return fake == null ? canonical : fake;
    }

    /**
     * Patch 72: build the rewrite prefixes for this clone. The fake
     * user id is the HOST Android user id, so the fake data prefix
     * is exactly the key IOCore.enableRedirect already registers
     * (/data/user/<hostUid>/<pkg> -> real data dir). Returns null
     * (after recording FAILED on every key) when the inputs are
     * unusable. The external / obb real bases are best-effort: if
     * they cannot be computed, those families pass through
     * unchanged instead of failing the whole install.
     */
    private static Patch72Paths buildPatch72Paths(String packageName, String realDataDir) {
        if (packageName == null || packageName.isEmpty()) {
            recordPatch72FailedAll("missing packageName");
            return null;
        }
        String real = realDataDir;
        if (real == null || real.isEmpty()) {
            // Fall back to the same computation
            // PackageManagerCompat uses for ApplicationInfo.dataDir.
            try {
                real = BEnvironment.getDataDir(packageName, BActivityThread.getUserId()).getAbsolutePath();
            } catch (Throwable ignored) {
                real = null;
            }
        }
        if (real == null || real.isEmpty()) {
            recordPatch72FailedAll("missing realDataDir");
            return null;
        }
        real = stripTrailingSlash(real);
        int hostUserId = BlackBoxCore.getHostUserId();
        String fakeDataDir = "/data/user/" + hostUserId + "/" + packageName;
        String fakeExternalBase = "/storage/emulated/" + hostUserId + "/Android/data/" + packageName;
        String fakeObbBase = "/storage/emulated/" + hostUserId + "/Android/obb/" + packageName;
        String realExternalBase = null;
        String realObbBase = null;
        try {
            realExternalBase = stripTrailingSlash(
                    BEnvironment.getExternalDataDir(packageName, BActivityThread.getUserId()).getAbsolutePath());
            realObbBase = stripTrailingSlash(
                    new File(BEnvironment.getExternalUserDir(BActivityThread.getUserId()),
                            "Android/obb/" + packageName).getAbsolutePath());
        } catch (Throwable ignored) {
            // Best-effort only (see the method javadoc): without
            // the external bases those getters pass through
            // unchanged. Never fail the whole install for this.
            realExternalBase = null;
            realObbBase = null;
        }
        // Patch 122 families, same best-effort rule. Their
        // IOCore redirects are probed at install; a failed
        // probe nulls the family there.
        String fakeDeDataDir = "/data/user_de/" + hostUserId + "/" + packageName;
        String fakeAppDir = "/data/app/" + packageName;
        String realDeDataDir = null;
        String realAppDir = null;
        try {
            realDeDataDir = stripTrailingSlash(
                    BEnvironment.getDeDataDir(packageName, BActivityThread.getUserId()).getAbsolutePath());
        } catch (Throwable ignored) {
            realDeDataDir = null;
        }
        try {
            realAppDir = stripTrailingSlash(
                    BEnvironment.getAppDir(packageName).getAbsolutePath());
        } catch (Throwable ignored) {
            realAppDir = null;
        }
        return new Patch72Paths(real, fakeDataDir, realExternalBase, fakeExternalBase,
                realObbBase, fakeObbBase, realDeDataDir, fakeDeDataDir,
                realAppDir, fakeAppDir);
    }

    /** Patch 72: record FAILED on every data-path key. */
    private static void recordPatch72FailedAll(String reason) {
        for (int i = 0; i < PATCH72_GETTER_KEYS.length; i++) {
            HookHealth.record(PATCH72_GETTER_KEYS[i], HookHealth.STATUS_FAILED, reason);
        }
        for (int i = 0; i < PATCH72_FILE_KEYS.length; i++) {
            HookHealth.record(PATCH72_FILE_KEYS[i], HookHealth.STATUS_FAILED, reason);
        }
        HookHealth.record(PATCH72_SQLITE_KEY, HookHealth.STATUS_FAILED, reason);
        // Patch 122: nothing installs and the PM rewrite stays
        // gated off, so its keys fail with the same reason.
        for (int i = 0; i < PATCH122_CONTEXT_KEYS.length; i++) {
            HookHealth.record(PATCH122_CONTEXT_KEYS[i], HookHealth.STATUS_FAILED, reason);
        }
        HookHealth.record(PATCH122_PM_KEY, HookHealth.STATUS_FAILED, reason);
    }

    /** Patch 72: record SKIPPED on the ten Context-getter keys. */
    private static void recordPatch72SkippedGetters(String reason) {
        for (int i = 0; i < PATCH72_GETTER_KEYS.length; i++) {
            HookHealth.recordSkipped(PATCH72_GETTER_KEYS[i], reason);
        }
        // Patch 122 Context keys skip with them; the PM key does
        // not — the PM rewrite is gated on the redirect probe,
        // not on ContextImpl being hookable.
        for (int i = 0; i < PATCH122_CONTEXT_KEYS.length; i++) {
            HookHealth.recordSkipped(PATCH122_CONTEXT_KEYS[i], reason);
        }
    }

    /**
     * Patch 72 (Item 1: DATA PATH HIDING) — make the clone see the
     * real-looking data path /data/user/<hostUid>/<pkg>/... instead
     * of the CloneLab path <host-data>/blackbox/data/user/<vuid>/<pkg>/...
     * (which contains "com.clonelab.app" and "blackbox").
     *
     * Root cause: PackageManagerCompat.generateApplicationInfo sets
     * ApplicationInfo.dataDir to BEnvironment.getDataDir() (the
     * blackbox path), and the framework builds every Context path
     * getter from it, so the app reads the CloneLab path from
     * getDataDir() / getFilesDir() / getCacheDir() / getDatabasePath()
     * / getCodeCacheDir() / getNoBackupFilesDir() / getDir().
     *
     * Design (three parts):
     *  (A) Pine afterCall hooks on the ten android.app.ContextImpl
     *      path getters: the original runs first (so the framework
     *      creates / validates the REAL directory), then the returned
     *      File is replaced with the fake-path File. A throw from the
     *      original passes through untouched.
     *  (B) Pine beforeCall hooks on the java.io.File methods whose
     *      work is a NATIVE call from libjavacore (exists /
     *      isDirectory / isFile / mkdir / list / createNewFile /
     *      lastModified / setReadable / setWritable / setExecutable /
     *      setLastModified / setReadOnly / getFreeSpace /
     *      getTotalSpace / getUsableSpace). Those natives never reach
     *      the IO redirect — NativeIOHook only patches /data/ libs,
     *      and libjavacore is a system lib — so they would operate
     *      on the fake path literally and fail (exists() false,
     *      mkdir() false, list() null). The hook swaps thisObject to
     *      a real-path File for the call; the app never sees the
     *      swapped object (its own File still holds the fake path,
     *      and listFiles() builds its children from it). FileInput /
     *      FileOutputStream / RandomAccessFile / delete / rename /
     *      length / canRead need NO hook: they go through libcore Os
     *      (OsStub rewrites the path) or are pure string ops.
     *      File.getCanonicalPath needs NO hook either: it is a native
     *      realpath(3) on the given string, which fails on the
     *      non-existent fake dir and falls back to the lexical
     *      absolute path — the fake path, never the real one.
     *  (C) Pine beforeCall hooks on the three
     *      SQLiteDatabase.openDatabase overloads: SQLite opens the
     *      database in native code (libsqlite via libandroid_runtime
     *      — a system lib NativeIOHook never patches), so a fake
     *      database path would fail with SQLITE_CANTOPEN. The hook
     *      rewrites a fake path back to the real one before the
     *      native open. openOrCreateDatabase delegates to
     *      openDatabase, so it is covered.
     *
     * The reverse redirect (fake prefix -> real CloneLab path) is
     * NOT new: IOCore.enableRedirect already registers
     * /data/user/<hostUid>/<pkg> -> dataDir on both the Java side
     * (TrieTree) and the native side (IO::redirectPath), and it runs
     * earlier in handleBindApplication. This install PROBES for it
     * (redirectPath(fake + "/probe") must equal real + "/probe") and
     * installs nothing if the rule is missing — fail closed, leak
     * the real path rather than break file I/O.
     *
     * The fake user id is the HOST Android user id
     * (BlackBoxCore.getHostUserId()), so the fake prefix is exactly
     * the existing redirect rule's key — and it is also what a real
     * app on that Android user would see. The real data dir is the
     * ApplicationInfo.dataDir passed in (== BEnvironment.getDataDir).
     *
     * ApplicationInfo.dataDir itself is NOT changed (deliberate):
     * IOCore.enableRedirect uses it as the redirect TARGET, the
     * framework builds mDataDir and every private dir from it, and
     * SQLite / ART / File's natives would break on a fake mDataDir.
     * Patch 122 closes the presentation side of that gap without
     * touching the framework instance: Context.getApplicationInfo()
     * is answered with a rewritten copy and PackageManager query
     * results are rewritten in place (Patch122PathHide), the
     * plural external getters / getPackageCodePath /
     * getPackageResourcePath / getSharedPreferencesPath are hooked
     * like the ten getters, and the DE + app-dir families join the
     * rewrite map with their own IOCore redirects. Still leaking
     * by design: nativeLibraryDir into the blackbox lib dir (no
     * consistent redirect backing), other virtual packages'
     * records, LoadedApk fields read by reflection, and native
     * channels (/proc/self/maps, unhooked cmdline reads).
     *
     * Installed for every app (not Mako-only), after
     * IOCore.enableRedirect and before makeApplication, so no app
     * code ever sees a real path. Every hook is fail-open
     * individually (a Pine.hook throw is FAILED on that key only);
     * only a missing reverse redirect fails the whole install.
     * The method records its own HookHealth lines, so the call site
     * records nothing on success. It never throws.
     */
    private void installPatch72DataPathHooks(String packageName, String realDataDir) {
        Patch72Paths paths = buildPatch72Paths(packageName, realDataDir);
        if (paths == null) {
            return;
        }
        // Fail-closed probe: the reverse redirect must already exist
        // (IOCore.enableRedirect runs earlier in handleBindApplication).
        // Without it, returning fake paths would break every file
        // operation that goes through the redirect — leak the real
        // path instead of breaking the app.
        // Probe the exact registered rule, not redirectPath():
        // redirectPath() also runs the scope/alias decision
        // and the host-caller exemption, which return the
        // original spelling for host code -- that conflated
        // "rule missing" with "scope returned the input" and
        // failed this probe on every start. Guest IO still
        // goes through the full redirectPath() decision; this
        // only verifies registration (key + target).
        String probeFake = paths.fakeDataDir + "/probe";
        String probeTarget = IOCore.get()
                .redirectTargetFor(paths.fakeDataDir);
        if (!paths.realDataDir.equals(probeTarget)) {
            // Self-heal (runtime evidence 2026-12-31): the
            // exact rule was absent at probe time even though
            // enableRedirect reported its rules installed for
            // this package earlier in the same bind. Register
            // the same reverse redirects enableRedirect owns
            // (fake data dir + /data/data alias, DE and app
            // families below) and re-probe. This installs the
            // real backing rule before any fake path is
            // presented -- it does not mask the failure: if
            // the rule still is not there afterwards, the
            // install fails closed exactly as before, now
            // with the registered keys in the reason.
            try {
                IOCore.get().addRedirect(paths.fakeDataDir,
                        paths.realDataDir);
                IOCore.get().addRedirect(
                        "/data/data/" + packageName,
                        paths.realDataDir);
                if (paths.realDeDataDir != null) {
                    IOCore.get().addRedirect(paths.fakeDeDataDir,
                            paths.realDeDataDir);
                }
                if (paths.realAppDir != null) {
                    IOCore.get().addRedirect(
                            paths.fakeAppDir + "/",
                            paths.realAppDir + "/");
                }
            } catch (Throwable healError) {
                HookAudit.recordPine("Patch72.DataPath.probe",
                        "ERROR", "self-heal addRedirect threw: "
                                + healError);
            }
            probeTarget = IOCore.get()
                    .redirectTargetFor(paths.fakeDataDir);
            if (paths.realDataDir.equals(probeTarget)) {
                HookAudit.recordPine("Patch72.DataPath.probe",
                        "PROFILE",
                        "reverse redirect self-healed at DataPath"
                                + " install for " + packageName);
            }
        }
        if (!paths.realDataDir.equals(probeTarget)) {
            String reason = "reverse redirect missing: " + probeFake
                    + " rule target " + probeTarget
                    + " instead of " + paths.realDataDir
                    + " registeredKeys="
                    + IOCore.get().redirectKeysSnapshot();
            recordPatch72FailedAll(reason);
            HookAudit.recordPine("Patch72.DataPath.probe", "ERROR", reason);
            return;
        }
        // Patch 122: probe the DE and app-dir redirects the same
        // way, per family. A missing rule nulls only that family
        // (its getters/records keep the real path) instead of
        // failing the whole install or presenting an unbacked
        // fake path. The PM/Context ApplicationInfo rewrite is
        // gated on exactly these probe results.
        boolean deBacked = paths.realDeDataDir != null
                && paths.realDeDataDir.equals(IOCore.get()
                        .redirectTargetFor(paths.fakeDeDataDir));
        boolean appBacked = paths.realAppDir != null
                && (paths.realAppDir + "/").equals(IOCore.get()
                        .redirectTargetFor(paths.fakeAppDir + "/"));
        if (!deBacked || !appBacked) {
            paths = new Patch72Paths(paths.realDataDir, paths.fakeDataDir,
                    paths.realExternalBase, paths.fakeExternalBase,
                    paths.realObbBase, paths.fakeObbBase,
                    deBacked ? paths.realDeDataDir : null, paths.fakeDeDataDir,
                    appBacked ? paths.realAppDir : null, paths.fakeAppDir);
            LiveTrace.record("Patch122.DataPath", "BY_DESIGN",
                    "family probe de=" + deBacked + " app=" + appBacked, true, "ok");
        }
        Patch122PathHide.setRedirectBacked(true, deBacked, appBacked);
        // Armed now; Patch122PathHide re-records the same OK
        // once when a PM query actually rewrites a record.
        HookHealth.recordOk(PATCH122_PM_KEY,
                "armed (de=" + deBacked + " app=" + appBacked
                        + "); own-package PM records rewritten on query");
        final Patch72Paths effPaths = paths;
        // Patch 76 (belt-and-braces, Diagnostics #27 sub-case (i)):
        // install-time CreateUserExecutor creates the real data dir
        // on a FRESH install, but updatePackage never runs it — so
        // if the 15:14:26 "install" was really an update over a
        // previous install whose data dir had been removed, the real
        // parent (.../blackbox/data/user/0) is missing and the
        // redirected Dart mkdirat fails ENOENT before any UI builds.
        // Ensure the real dir exists here, at every clone start,
        // before any app code runs. This is the clone's own blackbox
        // tree (effPaths.realDataDir) — never host /data/user/0. The
        // fake getters below are unchanged: the app still sees only
        // /data/user/0/<pkg>/... . Fail-silent: if creation fails,
        // the native mkdirat parent-creation (Patch 76, my_mkdirat)
        // is the second line of defence, and the hooks below still
        // install.
        try {
            File realDir = new File(effPaths.realDataDir);
            if (!realDir.exists()) {
                boolean created = realDir.mkdirs();
                LiveTrace.record("Patch72.DataPath", "BY_DESIGN",
                        "realDir pre-create " + (created ? "ok" : "failed"), true, "ok");
            }
        } catch (Throwable ignored) {
            // Never fail clone start for a best-effort pre-create.
        }
        int installedCount = 0;
        int totalCount = PATCH72_GETTER_KEYS.length + PATCH72_FILE_KEYS.length + 1
                + PATCH122_CONTEXT_KEYS.length;
        // (A) ContextImpl path getters.
        Class<?> contextImpl = null;
        try {
            contextImpl = Class.forName("android.app.ContextImpl");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 72: android.app.ContextImpl not found", e);
            HookAudit.recordPine("Pine.ContextImpl", "ERROR", "Class.forName failed: " + e);
        }
        if (contextImpl != null) {
            if (hookPatch72ContextGetter(contextImpl, "getDataDir", effPaths, "fake.DataPath.getDataDir")) {
                installedCount++;
            }
            if (hookPatch72ContextGetter(contextImpl, "getFilesDir", effPaths, "fake.DataPath.getFilesDir")) {
                installedCount++;
            }
            if (hookPatch72ContextGetter(contextImpl, "getCacheDir", effPaths, "fake.DataPath.getCacheDir")) {
                installedCount++;
            }
            if (hookPatch72ContextGetter(contextImpl, "getDatabasePath", effPaths, "fake.DataPath.getDatabasePath", String.class)) {
                installedCount++;
            }
            if (hookPatch72ContextGetter(contextImpl, "getCodeCacheDir", effPaths, "fake.DataPath.getCodeCacheDir")) {
                installedCount++;
            }
            if (hookPatch72ContextGetter(contextImpl, "getNoBackupFilesDir", effPaths, "fake.DataPath.getNoBackupFilesDir")) {
                installedCount++;
            }
            if (hookPatch72ContextGetter(contextImpl, "getDir", effPaths, "fake.DataPath.getDir", String.class, int.class)) {
                installedCount++;
            }
            if (hookPatch72ContextGetter(contextImpl, "getExternalFilesDir", effPaths, "fake.DataPath.getExternalFilesDir", String.class)) {
                installedCount++;
            }
            if (hookPatch72ContextGetter(contextImpl, "getExternalCacheDir", effPaths, "fake.DataPath.getExternalCacheDir")) {
                installedCount++;
            }
            if (hookPatch72ContextGetter(contextImpl, "getObbDir", effPaths, "fake.DataPath.getObbDir")) {
                installedCount++;
            }
            // Patch 122 (Item 1): remaining Context presentation
            // channels. The plural getters return File[] (the
            // singular external getters delegate to them, so an
            // element may already be fake/clean — the rewrite is
            // then a no-op; a real blackbox element, which some
            // OEM/framework paths produce, is mapped). Stock
            // Android already returns clean clone-package paths
            // here, so this is defence in depth, not a behaviour
            // change on the common path.
            if (hookPatch122ContextArrayGetter(contextImpl, "getExternalFilesDirs", effPaths,
                    "fake.DataPath.Context.getExternalFilesDirs", String.class)) {
                installedCount++;
            }
            if (hookPatch122ContextArrayGetter(contextImpl, "getExternalCacheDirs", effPaths,
                    "fake.DataPath.Context.getExternalCacheDirs")) {
                installedCount++;
            }
            if (hookPatch122ContextArrayGetter(contextImpl, "getExternalMediaDirs", effPaths,
                    "fake.DataPath.Context.getExternalMediaDirs")) {
                installedCount++;
            }
            if (hookPatch122ContextArrayGetter(contextImpl, "getObbDirs", effPaths,
                    "fake.DataPath.Context.getObbDirs")) {
                installedCount++;
            }
            if (hookPatch122ContextApplicationInfo(contextImpl)) {
                installedCount++;
            }
            if (hookPatch122ContextStringGetter(contextImpl, "getPackageCodePath", effPaths,
                    "fake.DataPath.Context.getPackageCodePath")) {
                installedCount++;
            }
            if (hookPatch122ContextStringGetter(contextImpl, "getPackageResourcePath", effPaths,
                    "fake.DataPath.Context.getPackageResourcePath")) {
                installedCount++;
            }
            if (hookPatch72ContextGetter(contextImpl, "getSharedPreferencesPath", effPaths,
                    "fake.DataPath.Context.getSharedPreferencesPath", String.class)) {
                installedCount++;
            }
        } else {
            recordPatch72SkippedGetters("android.app.ContextImpl not found on this Android version");
        }
        // Patch 80 (STORAGE — File.get*Space profile totals):
        // Patch 86: the profile object below is derived here only
        // as the non-null MARKER for the three space methods (its
        // VALUE is never used — applyPatch80FileSpaceOverride
        // re-derives fresh per call, because this install-time
        // derivation was frozen from the empty holder, user 0 on
        // every phone — same bug as P71/P72/P73). The live
        // derivation is deterministic from the loaded holder, so
        // P73 and P80 can never disagree. No native push here:
        // P73's install already pushed its profile, and this
        // patch touches no native code. The profile rides into
        // the three space-method hooks below (same MethodHook as
        // the P72 path swap — no second Pine.hook); the other
        // twelve File methods get null and keep their P72-only
        // behaviour.
        final Patch73StatvfsProfile spaceProfile = derivePatch73StatvfsProfile();
        // (B) java.io.File companions (native-method File ops — see
        // the method javadoc above for why each one is needed).
        if (hookPatch72FileMethod("exists", effPaths, "fake.DataPath.File.exists", new Class<?>[0])) {
            installedCount++;
        }
        if (hookPatch72FileMethod("isDirectory", effPaths, "fake.DataPath.File.isDirectory", new Class<?>[0])) {
            installedCount++;
        }
        if (hookPatch72FileMethod("isFile", effPaths, "fake.DataPath.File.isFile", new Class<?>[0])) {
            installedCount++;
        }
        if (hookPatch72FileMethod("mkdir", effPaths, "fake.DataPath.File.mkdir", new Class<?>[0])) {
            installedCount++;
        }
        if (hookPatch72FileMethod("list", effPaths, "fake.DataPath.File.list", new Class<?>[0])) {
            installedCount++;
        }
        if (hookPatch72FileMethod("createNewFile", effPaths, "fake.DataPath.File.createNewFile", new Class<?>[0])) {
            installedCount++;
        }
        if (hookPatch72FileMethod("lastModified", effPaths, "fake.DataPath.File.lastModified", new Class<?>[0])) {
            installedCount++;
        }
        if (hookPatch72FileMethod("setReadable", effPaths, "fake.DataPath.File.setReadable", new Class<?>[]{boolean.class}, new Class<?>[]{boolean.class, boolean.class})) {
            installedCount++;
        }
        if (hookPatch72FileMethod("setWritable", effPaths, "fake.DataPath.File.setWritable", new Class<?>[]{boolean.class}, new Class<?>[]{boolean.class, boolean.class})) {
            installedCount++;
        }
        if (hookPatch72FileMethod("setExecutable", effPaths, "fake.DataPath.File.setExecutable", new Class<?>[]{boolean.class}, new Class<?>[]{boolean.class, boolean.class})) {
            installedCount++;
        }
        if (hookPatch72FileMethod("setLastModified", effPaths, "fake.DataPath.File.setLastModified", new Class<?>[]{long.class})) {
            installedCount++;
        }
        if (hookPatch72FileMethod("setReadOnly", effPaths, "fake.DataPath.File.setReadOnly", new Class<?>[0])) {
            installedCount++;
        }
        // Patch 80: the three space methods carry the profile fake
        // as well (same MethodHook as the P72 swap — see
        // hookPatch72FileMethod); spaceInstalledCount counts only
        // the P80 half, for the single Patch80.FileSpace install
        // line below.
        int spaceInstalledCount = 0;
        if (hookPatch72FileMethod("getFreeSpace", effPaths, "fake.DataPath.File.getFreeSpace",
                spaceProfile, PATCH80_SPACE_FREE, new Class<?>[0])) {
            installedCount++;
            spaceInstalledCount++;
        }
        if (hookPatch72FileMethod("getTotalSpace", effPaths, "fake.DataPath.File.getTotalSpace",
                spaceProfile, PATCH80_SPACE_TOTAL, new Class<?>[0])) {
            installedCount++;
            spaceInstalledCount++;
        }
        if (hookPatch72FileMethod("getUsableSpace", effPaths, "fake.DataPath.File.getUsableSpace",
                spaceProfile, PATCH80_SPACE_USABLE, new Class<?>[0])) {
            installedCount++;
            spaceInstalledCount++;
        }
        // Patch 80: one install line (never per call — these
        // methods can be called in a loop). Only when at least one
        // of the three landed; a fully-failed install stays silent
        // here and the HookHealth fake.FileSpace.* rows carry it.
        if (spaceInstalledCount > 0) {
            // Patch 86: no total is stated here — totals resolve
            // at call time from the loaded profile (the
            // install-time derivation is the frozen pre-profile
            // fallback, not the served value).
            LiveTrace.record("Patch80.FileSpace", "BY_DESIGN",
                    "installed (totals resolve at call time from the loaded profile) (" + spaceInstalledCount + "/3)",
                    true, "ok");
        }
        // Patch 126 item 1.13: canonical path presentation.
        installPatch126CanonicalHooks(effPaths);
        // (C) SQLiteDatabase.openDatabase (3 overloads, one key).
        if (hookPatch72SqliteOpenDatabase(effPaths, PATCH72_SQLITE_KEY)) {
            installedCount++;
        }
        // Install line — only if at least one hook landed (a bare
        // "installed" line on a fully-failed install would lie).
        // The value is capped at 48 chars by LiveTrace, so the fake
        // prefix comes first and the count may be cut on long
        // package names.
        if (installedCount > 0) {
            LiveTrace.record("Patch72.DataPath", "BY_DESIGN",
                    "fake=" + effPaths.fakeDataDir + " " + installedCount + "/" + totalCount + " installed",
                    true, "ok");
        }
    }

    /**
     * Patch 72 (A): hook one ContextImpl path getter (afterCall
     * result rewrite). The original runs first (so the framework
     * creates / validates the REAL directory), then the returned
     * File is replaced with the fake-path File. A throw from the
     * original passes through untouched — never turn a failure into
     * a fake success. A missing method (old API level — getDataDir
     * needs API 24) is SKIPPED, a Pine.hook throw is FAILED.
     * Returns true iff the hook installed.
     * Patch 87: getDataDir also carries a beforeCall rescue (see
     * patch87ForeignDataDir). A FOREIGN fake-package context
     * (P53 GMS/vending) has no data dir, so the original throws
     * "No data directory found for package ..." — the Chamet
     * crash (Diagnostics #17). The rescue pre-answers with the
     * virtual data dir; every other context keeps exactly the
     * P72 behaviour above.
     */
    private boolean hookPatch72ContextGetter(Class<?> contextImpl, String name,
                                             final Patch72Paths paths, String key,
                                             Class<?>... params) {
        try {
            final String getterName = name;
            Method method = contextImpl.getMethod(name, params);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    // Patch 87: only getDataDir needs the rescue —
                    // every other getter builds on getDataDir (or,
                    // for the external/obb getters, never touches
                    // it), and the running app's own package must
                    // keep exactly the P72 behaviour.
                    if (!"getDataDir".equals(getterName)) {
                        return;
                    }
                    try {
                        File dir = patch87ForeignDataDir(callFrame.thisObject);
                        if (dir != null) {
                            // Pre-answer: the original would throw
                            // for this context (no data dir for a
                            // package that is not really installed),
                            // so it must never run. A beforeCall
                            // setResult skips the original entirely.
                            callFrame.setResult(dir);
                        }
                    } catch (Throwable ignored) {
                        // Fail open: the original runs and behaves
                        // exactly as before this patch.
                    }
                }

                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        if (callFrame.hasThrowable()) {
                            return;
                        }
                        Object result = callFrame.getResult();
                        if (result instanceof File) {
                            File fake = fakeFileFor(paths, (File) result);
                            if (fake != result) {
                                callFrame.setResult(fake);
                            }
                        }
                    } catch (Throwable ignored) {
                        // Fail open: the original (real-path) result stands.
                    }
                }
            });
            HookHealth.recordOk(key, "Pine hook installed on ContextImpl." + name
                    + " (afterCall returns the fake-path File)");
            return true;
        } catch (NoSuchMethodException e) {
            HookHealth.recordSkipped(key, "ContextImpl." + name + " not present on this Android version");
            return false;
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 72: cannot hook ContextImpl." + name, e);
            HookAudit.recordPine("Pine.ContextImpl." + name, "ERROR", "install failed: " + e);
            HookHealth.recordFailed(key, e);
            return false;
        }
    }

    /**
     * Patch 122: hook one ContextImpl plural external getter
     * (afterCall File[] element rewrite). Null elements
     * (unmounted volume) pass through; the array is cloned only
     * when an element actually changes, so the common clean
     * result is returned as the framework built it. A throw
     * from the original passes through untouched.
     */
    private boolean hookPatch122ContextArrayGetter(Class<?> contextImpl, String name,
                                                   final Patch72Paths paths, String key,
                                                   Class<?>... params) {
        try {
            Method method = contextImpl.getMethod(name, params);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        if (callFrame.hasThrowable()) {
                            return;
                        }
                        Object result = callFrame.getResult();
                        if (!(result instanceof File[])) {
                            return;
                        }
                        File[] dirs = (File[]) result;
                        File[] out = null;
                        for (int i = 0; i < dirs.length; i++) {
                            if (dirs[i] == null) {
                                continue;
                            }
                            File fake = fakeFileFor(paths, dirs[i]);
                            if (fake != dirs[i]) {
                                if (out == null) {
                                    out = dirs.clone();
                                }
                                out[i] = fake;
                            }
                        }
                        if (out != null) {
                            callFrame.setResult(out);
                        }
                    } catch (Throwable ignored) {
                        // Fail open: the original result stands.
                    }
                }
            });
            HookHealth.recordOk(key, "Pine hook installed on ContextImpl." + name
                    + " (afterCall rewrites File[] elements to fake paths)");
            return true;
        } catch (NoSuchMethodException e) {
            HookHealth.recordSkipped(key, "ContextImpl." + name + " not present on this Android version");
            return false;
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 122: cannot hook ContextImpl." + name, e);
            HookAudit.recordPine("Pine.ContextImpl." + name, "ERROR", "install failed: " + e);
            HookHealth.recordFailed(key, e);
            return false;
        }
    }

    /**
     * Patch 122: hook ContextImpl.getApplicationInfo (afterCall
     * copy swap). The framework instance is never mutated —
     * Patch122PathHide.hideCopy returns a cached rewritten copy
     * for the clone's own package and the original unchanged
     * for any other context. A throw passes through.
     */
    private boolean hookPatch122ContextApplicationInfo(Class<?> contextImpl) {
        String key = "fake.DataPath.Context.getApplicationInfo";
        try {
            Method method = contextImpl.getMethod("getApplicationInfo");
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        if (callFrame.hasThrowable()) {
                            return;
                        }
                        Object result = callFrame.getResult();
                        if (result instanceof ApplicationInfo) {
                            ApplicationInfo copy =
                                    Patch122PathHide.hideCopy((ApplicationInfo) result);
                            if (copy != result) {
                                callFrame.setResult(copy);
                            }
                        }
                    } catch (Throwable ignored) {
                        // Fail open: the original result stands.
                    }
                }
            });
            HookHealth.recordOk(key, "Pine hook installed on ContextImpl.getApplicationInfo"
                    + " (afterCall returns a rewritten copy; framework instance untouched)");
            return true;
        } catch (NoSuchMethodException e) {
            HookHealth.recordSkipped(key, "ContextImpl.getApplicationInfo not present on this Android version");
            return false;
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 122: cannot hook ContextImpl.getApplicationInfo", e);
            HookAudit.recordPine("Pine.ContextImpl.getApplicationInfo", "ERROR", "install failed: " + e);
            HookHealth.recordFailed(key, e);
            return false;
        }
    }

    /**
     * Patch 122: hook one ContextImpl String path getter
     * (getPackageCodePath / getPackageResourcePath, afterCall
     * prefix rewrite). Only a real blackbox app-dir prefix is
     * mapped to /data/app/&lt;pkg&gt; (redirect-backed); a clean
     * host /data/app/~~... path passes through unchanged.
     */
    private boolean hookPatch122ContextStringGetter(Class<?> contextImpl, String name,
                                                    final Patch72Paths paths, String key) {
        try {
            Method method = contextImpl.getMethod(name);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        if (callFrame.hasThrowable()) {
                            return;
                        }
                        Object result = callFrame.getResult();
                        if (result instanceof String) {
                            String fake = fakePathFor(paths, (String) result);
                            if (fake != null && !fake.equals(result)) {
                                callFrame.setResult(fake);
                            }
                        }
                    } catch (Throwable ignored) {
                        // Fail open: the original result stands.
                    }
                }
            });
            HookHealth.recordOk(key, "Pine hook installed on ContextImpl." + name
                    + " (afterCall rewrites the blackbox app-dir prefix)");
            return true;
        } catch (NoSuchMethodException e) {
            HookHealth.recordSkipped(key, "ContextImpl." + name + " not present on this Android version");
            return false;
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 122: cannot hook ContextImpl." + name, e);
            HookAudit.recordPine("Pine.ContextImpl." + name, "ERROR", "install failed: " + e);
            HookHealth.recordFailed(key, e);
            return false;
        }
    }

    // Patch 87: set once, the first time a foreign fake-package
    // context is rescued (see patch87ForeignDataDir). The rescue
    // LiveTrace line fires once per process — getDataDir can be
    // called in a loop, and HookHealth.record() rewrites the whole
    // file under a lock, so neither may run per call.
    private static volatile boolean sPatch87ForeignDataDirRescued = false;

    /**
     * Patch 87: the data dir for a FOREIGN fake-package context
     * (P53: com.google.android.gms / com.android.vending). Such a
     * package is not really installed, so the original getDataDir
     * throws "No data directory found for package ..." — the
     * Chamet crash (Diagnostics #17: GMS ads SDK, Thread-12).
     * Returns the virtual data dir (created if needed), or null
     * when this context is not a fake package. The returned path
     * is the REAL virtual path, not the fake /data/user/0/<pkg>
     * path: no IOCore redirect exists for a foreign package, so a
     * fake path would hit the host /data tree and fail. Never
     * throws.
     */
    private static File patch87ForeignDataDir(Object contextObject) {
        try {
            if (!(contextObject instanceof Context)) {
                return null;
            }
            String pkg = ((Context) contextObject).getPackageName();
            if (!FakeSystemPackages.GMS_PACKAGE.equals(pkg)
                    && !FakeSystemPackages.VENDING_PACKAGE.equals(pkg)) {
                return null;
            }
            File dir = BEnvironment.getDataDir(pkg, BActivityThread.getUserId());
            try {
                dir.mkdirs();
            } catch (Throwable ignored) {
                // A dir that could not be created is still better
                // than the throw: reads see empty prefs, writes
                // fail with a logged error, the process survives.
            }
            if (!sPatch87ForeignDataDirRescued) {
                sPatch87ForeignDataDirRescued = true;
                LiveTrace.record("Patch87.GmsDataDir", "BY_DESIGN",
                        "rescued getDataDir for " + pkg, true, "ok");
            }
            return dir;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Patch 72 (B): hook one java.io.File method by name (beforeCall
     * thisObject swap), all its overloads. The File methods listed
     * here do their work in a NATIVE call from libjavacore
     * (UnixFileSystem.getBooleanAttributes0 / createDirectory0 /
     * list0 / createFileExclusively0 / getLastModifiedTime0 /
     * setPermission0 / setLastModifiedTime0 / setReadOnly0 /
     * getSpace0 — AOSP ojluni java/io/UnixFileSystem.java), which
     * never reaches the IO redirect, so they would operate on the
     * fake path literally and fail. The swap runs the original
     * against a real-path File instead; only paths under this
     * clone's fake prefix are swapped, every other File passes
     * through untouched. OK only when every overload lands; a
     * partial install is FAILED naming the missing overload(s);
     * all-overloads-missing-because-absent is SKIPPED. Returns true
     * iff at least one overload installed.
     *
     * Patch 80: the three space methods (getFreeSpace /
     * getTotalSpace / getUsableSpace) ALSO carry the P73 profile
     * fake in the SAME MethodHook (afterCall result override — see
     * applyPatch80FileSpaceOverride), via the spaceProfile/spaceKind
     * overload below. No second Pine.hook is ever made on these
     * methods (a second hook has no precedent in this codebase and
     * Pine's chaining is unverifiable from the tree). The other
     * twelve File methods pass a null profile and keep their
     * P72-only behaviour. The P80 half records its own HookHealth
     * rows (fake.FileSpace.&lt;name&gt;) — never the P72 keys, which
     * P72 records itself and would overwrite a shared key.
     */
    private boolean hookPatch72FileMethod(String name, final Patch72Paths paths, String key,
                                          Class<?>[]... paramSets) {
        return hookPatch72FileMethod(name, paths, key, null, -1, paramSets);
    }

    private boolean hookPatch72FileMethod(String name, final Patch72Paths paths, String key,
                                          final Patch73StatvfsProfile spaceProfile, final int spaceKind,
                                          Class<?>[]... paramSets) {
        if (paramSets == null || paramSets.length == 0) {
            HookHealth.record(key, HookHealth.STATUS_FAILED, "no overloads requested");
            return false;
        }
        final String spaceKey = spaceProfile != null ? "fake.FileSpace." + name : null;
        StringBuilder missing = new StringBuilder();
        boolean allMissing = true;
        int installed = 0;
        for (int i = 0; i < paramSets.length; i++) {
            Class<?>[] params = paramSets[i];
            try {
                Method method = File.class.getMethod(name, params);
                Pine.hook(method, new MethodHook() {
                    @Override
                    public void beforeCall(Pine.CallFrame callFrame) {
                        try {
                            Object target = callFrame.thisObject;
                            if (target instanceof File) {
                                File file = (File) target;
                                // Patch 101: getAbsolutePath() allocates
                                // a new String on every call; getPath()
                                // returns the stored path (no allocation)
                                // and is identical when already absolute.
                                // Relative paths still go through
                                // getAbsolutePath() — realPathFor only
                                // matches absolute fake-dir prefixes, so
                                // resolving a relative path against the
                                // cwd is part of the old behaviour.
                                String abs = file.isAbsolute() ? file.getPath() : file.getAbsolutePath();
                                // Patch 115 (item 4): fast-path,
                                // identical result, only cheaper.
                                // Every fake prefix realPathFor
                                // can rewrite starts with
                                // /data/user/ (fake data dir),
                                // /storage/emulated/ (fake
                                // external/obb), or — Patch 122 —
                                // /data/user_de/ (fake DE dir) /
                                // /data/app/ (fake app dir), so any
                                // other absolute path is returned
                                // unchanged by realPathFor and
                                // needs no rewrite check at all.
                                // No result caching: exists() /
                                // isDirectory() answers are never
                                // memoised, a file created
                                // between calls is still seen.
                                if (abs.startsWith("/data/user/")
                                        || abs.startsWith("/storage/emulated/")
                                        || abs.startsWith("/data/user_de/")
                                        || abs.startsWith("/data/app/")) {
                                    String real = realPathFor(paths, abs);
                                    // realPathFor returns the input
                                    // reference when unchanged, so
                                    // the reference check settles
                                    // the common case; equals keeps
                                    // the semantics identical.
                                    if (real != abs && !real.equals(abs)) {
                                        callFrame.thisObject = new File(real);
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                            // Fail open: the original call runs on the
                            // fake path (and fails as it would unhooked).
                        }
                    }

                    // Patch 80: the same hook also carries the
                    // File.get*Space profile fake (afterCall result
                    // override) — only for the three space methods,
                    // which pass a non-null spaceProfile. All other
                    // File methods pass null and this is a no-op.
                    @Override
                    public void afterCall(Pine.CallFrame callFrame) {
                        try {
                            if (spaceProfile != null) {
                                applyPatch80FileSpaceOverride(callFrame, paths, spaceProfile, spaceKind);
                            }
                        } catch (Throwable ignored) {
                            // Fail open: the original result stands.
                        }
                    }
                });
                installed++;
            } catch (Throwable e) {
                if (!(e instanceof NoSuchMethodException)) {
                    allMissing = false;
                }
                if (missing.length() > 0) {
                    missing.append("; ");
                }
                missing.append("overload ").append(i).append(": ").append(e.toString());
                Slog.e(TAG, "Patch 72: cannot hook File." + name, e);
                HookAudit.recordPine("Pine.File." + name, "ERROR", "install failed: " + e);
            }
        }
        if (installed == paramSets.length) {
            HookHealth.recordOk(key, "Pine hook installed on File." + name
                    + " (" + paramSets.length + " overload(s); beforeCall swaps thisObject to the real File)");
            if (spaceKey != null) {
                HookHealth.recordOk(spaceKey, "Pine hook installed on File." + name
                        + " (afterCall returns P73 profile totals in scope; 0 passes through)");
            }
            return true;
        }
        if (installed == 0 && allMissing) {
            HookHealth.recordSkipped(key, "File." + name + " not present on this Android version");
            if (spaceKey != null) {
                HookHealth.recordSkipped(spaceKey, "File." + name + " not present on this Android version");
            }
            return false;
        }
        HookHealth.record(key, HookHealth.STATUS_FAILED,
                installed + "/" + paramSets.length + " overload(s) installed; missing: " + missing.toString());
        if (spaceKey != null) {
            HookHealth.record(spaceKey, HookHealth.STATUS_FAILED,
                    installed + "/" + paramSets.length + " overload(s) installed; missing: " + missing.toString());
        }
        return installed > 0;
    }

    /**
     * Patch 72 (C): hook the three SQLiteDatabase.openDatabase
     * overloads (beforeCall arg rewrite). SQLite opens the database
     * in native code (libsqlite via libandroid_runtime — a system
     * lib NativeIOHook never patches), so a fake database path
     * would fail with SQLITE_CANTOPEN. The rewrite converts a fake
     * path back to the real one before the native open; every other
     * path passes through untouched. openOrCreateDatabase delegates
     * to openDatabase, so it is covered. Returns true iff at least
     * one overload installed.
     */
    private boolean hookPatch72SqliteOpenDatabase(final Patch72Paths paths, String key) {
        int installed = 0;
        int total = 3;
        StringBuilder missing = new StringBuilder();
        try {
            Method openString3 = SQLiteDatabase.class.getMethod("openDatabase",
                    String.class, SQLiteDatabase.CursorFactory.class, int.class);
            Pine.hook(openString3, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    rewritePatch72SqliteStringArg(callFrame, paths);
                }
            });
            installed++;
        } catch (Throwable e) {
            missing.append("String/3-arg: ").append(e.toString());
            Slog.e(TAG, "Patch 72: cannot hook SQLiteDatabase.openDatabase(String,3)", e);
            HookAudit.recordPine("Pine.SQLiteDatabase.openDatabase", "ERROR", "install failed: " + e);
        }
        try {
            Method openString4 = SQLiteDatabase.class.getMethod("openDatabase",
                    String.class, SQLiteDatabase.CursorFactory.class, int.class, DatabaseErrorHandler.class);
            Pine.hook(openString4, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    rewritePatch72SqliteStringArg(callFrame, paths);
                }
            });
            installed++;
        } catch (Throwable e) {
            if (missing.length() > 0) {
                missing.append("; ");
            }
            missing.append("String/4-arg: ").append(e.toString());
            Slog.e(TAG, "Patch 72: cannot hook SQLiteDatabase.openDatabase(String,4)", e);
            HookAudit.recordPine("Pine.SQLiteDatabase.openDatabase", "ERROR", "install failed: " + e);
        }
        try {
            Method openFile = SQLiteDatabase.class.getMethod("openDatabase",
                    File.class, SQLiteDatabase.OpenParams.class);
            Pine.hook(openFile, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        if (args != null && args.length > 0 && args[0] instanceof File) {
                            File file = (File) args[0];
                            // Patch 101: same getPath() optimisation as
                            // the File-method hook above — no allocation
                            // when the path is already absolute.
                            String abs = file.isAbsolute() ? file.getPath() : file.getAbsolutePath();
                            String real = realPathFor(paths, abs);
                            if (!real.equals(abs)) {
                                args[0] = new File(real);
                            }
                        }
                    } catch (Throwable ignored) {
                        // Fail open: the call proceeds with the fake path.
                    }
                }
            });
            installed++;
        } catch (Throwable e) {
            if (missing.length() > 0) {
                missing.append("; ");
            }
            missing.append("File/OpenParams: ").append(e.toString());
            Slog.e(TAG, "Patch 72: cannot hook SQLiteDatabase.openDatabase(File,OpenParams)", e);
            HookAudit.recordPine("Pine.SQLiteDatabase.openDatabase", "ERROR", "install failed: " + e);
        }
        if (installed == total) {
            HookHealth.recordOk(key, "Pine hook installed on SQLiteDatabase.openDatabase (3 overloads; beforeCall rewrites fake path to real)");
            return true;
        }
        HookHealth.record(key, HookHealth.STATUS_FAILED,
                installed + "/" + total + " overload(s) installed; missing: " + missing.toString());
        return installed > 0;
    }

    /** Patch 72: shared String-arg rewrite for the openDatabase(String, ...) overloads. */
    private static void rewritePatch72SqliteStringArg(Pine.CallFrame callFrame, Patch72Paths paths) {
        try {
            Object[] args = callFrame.args;
            if (args != null && args.length > 0 && args[0] instanceof String) {
                String path = (String) args[0];
                String real = realPathFor(paths, path);
                if (real != null && !real.equals(path)) {
                    args[0] = real;
                }
            }
        } catch (Throwable ignored) {
            // Fail open: the call proceeds with the fake path.
        }
    }

    /**
     * Patch 55 (4): InetAddress.getByName / getAllByName — the DNS
     * lookup itself, so the login server's hostname is visible
     * even when the request never reaches Socket.connect (or goes
     * through a native / OkHttp path the Socket hook cannot see).
     * afterCall only: Pine runs afterCall even when the lookup
     * throws (Pine.java handleCall sets the target exception on
     * the frame before the after callbacks run), so success and
     * failure both log from one place — no beforeCall line is
     * needed, and no hostname is ever logged twice for one call.
     * Static methods: callFrame.thisObject is null, so only
     * args[0] (hostname) and the result / throwable are read.
     * Value is "<hostname> -> <ip>" (getAllByName: up to 3 IPs,
     * comma-separated) or "<hostname> FAIL <exception simple
     * class name>". Sampled 1/sec per hostname so a retry loop
     * cannot flood the trace. getHostAddress() returns the
     * already-resolved address string — it performs no lookup,
     * so logging cannot recurse into the hook.
     */
    private void installPatch55DnsHooks() {
        try {
            Method getByName = InetAddress.class.getMethod("getByName", String.class);
            Pine.hook(getByName, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    sDnsStart244.set(System.nanoTime());
                }
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    logPatch55DnsLookup(callFrame, "Net.Dns.getByName", false);
                }
            });
            HookHealth.recordOk("net.Dns.getByName",
                    "Pine hook installed on InetAddress.getByName (log-only, hostname + resolved IP)");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 55: cannot hook InetAddress.getByName", e);
            HookAudit.recordPine("Pine.InetAddress.getByName", "ERROR", "install failed: " + e);
            HookHealth.recordFailed("net.Dns.getByName", e);
        }
        try {
            Method getAllByName = InetAddress.class.getMethod("getAllByName", String.class);
            Pine.hook(getAllByName, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    sDnsStart244.set(System.nanoTime());
                }
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    // Patch234: IPv4-first stable reorder (the
                    // Java twin of Patch232's native relink;
                    // OkHttp's Dns.SYSTEM uses this method).
                    reorderPatch234Ipv4First(callFrame, "InetAddress");
                    logPatch55DnsLookup(callFrame, "Net.Dns.getAllByName", true);
                }
            });
            HookHealth.recordOk("net.Dns.getAllByName",
                    "Pine hook installed on InetAddress.getAllByName (Patch234 IPv4-first reorder + hostname/IP log)");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 55: cannot hook InetAddress.getAllByName", e);
            HookAudit.recordPine("Pine.InetAddress.getAllByName", "ERROR", "install failed: " + e);
            HookHealth.recordFailed("net.Dns.getAllByName", e);
        }
        installPatch234NetworkDnsHooks();
    }

    /**
     * Patch234: the two Java DNS paths that bypass the static
     * InetAddress hooks above.
     * (1) android.net.Network.getAllByName(String) — resolves
     * on a specific network via the netd DnsResolver; same
     * IPv4-first stable reorder as InetAddress.getAllByName.
     * (2) android.net.DnsResolver.query/rawQuery (API 29+) —
     * async raw-record API; LOG-ONLY (hostname + record type,
     * sampled): the result arrives on a callback, and
     * wrapping that callback to reorder would change async
     * semantics for a path Chromium does not use (Chromium
     * resolves natively). Its marker only proves whether
     * anything in the clone uses this bypass at all.
     * Reflection by name so one build covers API levels where
     * DnsResolver or an overload is absent; every failure is
     * fail-open and counted in the install marker.
     */
    private void installPatch234NetworkDnsHooks() {
        int hooked234 = 0;
        try {
            Method m = Network.class.getMethod("getAllByName", String.class);
            Pine.hook(m, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    sDnsStart244.set(System.nanoTime());
                }
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    reorderPatch234Ipv4First(callFrame, "Network");
                    logPatch55DnsLookup(callFrame,
                            "Net.Dns.Network.getAllByName", true);
                }
            });
            hooked234++;
        } catch (Throwable e) {
            Slog.e(TAG, "Patch234: cannot hook Network.getAllByName", e);
        }
        try {
            Class<?> dnsResolver = Class.forName("android.net.DnsResolver");
            for (Method m : dnsResolver.getDeclaredMethods()) {
                String name = m.getName();
                if (!"query".equals(name) && !"rawQuery".equals(name)) {
                    continue;
                }
                // Patch235: public API only; private/native
                // overloads are not a guest bypass path and
                // Pine-hooking them only pollutes the count.
                if (!java.lang.reflect.Modifier.isPublic(
                        m.getModifiers())) {
                    continue;
                }
                try {
                    Pine.hook(m, new MethodHook() {
                        @Override
                        public void afterCall(Pine.CallFrame callFrame) {
                            logPatch234DnsResolverQuery(callFrame);
                        }
                    });
                    hooked234++;
                } catch (Throwable ignored234) {
                    // One unhookable overload must not lose
                    // the rest; the count marker shows it.
                }
            }
        } catch (Throwable e) {
            Slog.e(TAG, "Patch234: DnsResolver absent/unhookable", e);
        }
        HookAudit.recordPine("Patch234.DnsResolverHook", "BY_DESIGN",
                "hooked=" + hooked234
                        + " (Network.getAllByName reorder +"
                        + " DnsResolver query/rawQuery log-only)");
    }

    /** Patch234 DnsResolver log line: first String arg is the
     * hostname, first Integer arg after it the record type
     * (query) — rawQuery carries a byte[] packet instead, so
     * only its length is logged, never its contents. */
    private static void logPatch234DnsResolverQuery(Pine.CallFrame callFrame) {
        try {
            String host = "?";
            String detail = "";
            Object[] args = callFrame.args;
            if (args != null) {
                for (Object a : args) {
                    if (a instanceof String && "?".equals(host)) {
                        host = (String) a;
                    } else if (a instanceof Integer && detail.isEmpty()) {
                        detail = " type=" + a;
                    } else if (a instanceof byte[]) {
                        detail = " packetLen=" + ((byte[]) a).length;
                    }
                }
            }
            if (host.length() > 64) {
                host = host.substring(0, 64);
            }
            LiveTrace.recordSampled("Patch234.DnsResolver", "BY_DESIGN",
                    host + detail, callFrame.getThrowable() == null,
                    "dnsresolver", "Patch234.DnsResolver|" + host);
        } catch (Throwable ignored234) {
            // Log-only: never disturb the lookup.
        }
    }

    /**
     * Patch234: stable IPv4-first partition of an
     * InetAddress[] result (getAllByName paths only;
     * getByName returns one address and is left alone —
     * re-resolving inside its hook to find an IPv4 sibling
     * would add a lookup and change failure semantics).
     * Reorder, never filter: IPv6 stays as fallback, an
     * already-IPv4-first or single-family result is returned
     * as the SAME array object, failures (throwable set)
     * untouched. Marker only on an actual reorder.
     */
    private static void reorderPatch234Ipv4First(
            Pine.CallFrame callFrame, String via) {
        try {
            if (callFrame.getThrowable() != null) {
                return;
            }
            Object result = callFrame.getResult();
            if (!(result instanceof InetAddress[])) {
                return;
            }
            InetAddress[] addrs = (InetAddress[]) result;
            int v4 = 0;
            int v6 = 0;
            boolean seenNonV4 = false;
            boolean needs = false;
            for (InetAddress a : addrs) {
                if (a instanceof Inet4Address) {
                    v4++;
                    if (seenNonV4) {
                        needs = true;
                    }
                } else {
                    if (a instanceof Inet6Address) {
                        v6++;
                    }
                    seenNonV4 = true;
                }
            }
            if (!needs || v4 == 0 || v6 == 0) {
                return;
            }
            InetAddress[] out = new InetAddress[addrs.length];
            int i = 0;
            for (InetAddress a : addrs) {
                if (a instanceof Inet4Address) {
                    out[i++] = a;
                }
            }
            for (InetAddress a : addrs) {
                if (!(a instanceof Inet4Address)) {
                    out[i++] = a;
                }
            }
            callFrame.setResult(out);
            String host = "?";
            Object[] args = callFrame.args;
            if (args != null && args.length > 0
                    && args[0] instanceof String) {
                host = (String) args[0];
                if (host.length() > 48) {
                    host = host.substring(0, 48);
                }
            }
            LiveTrace.recordSampled("Patch234.JavaIpv4First",
                    "BY_DESIGN",
                    host + " via=" + via + " v4=" + v4 + " v6=" + v6,
                    true, "ipv4-first",
                    "Patch234.JavaIpv4First|" + via + "|" + host);
        } catch (Throwable ignored234) {
            // Fail open: original result stands.
        }
    }

    // Patch244 amend#2: Java DNS elapsed (beforeCall stamp;
    // nested lookups on one thread approximate, log-only).
    private static final ThreadLocal<Long> sDnsStart244 =
            new ThreadLocal<Long>();

    /** Shared DNS afterCall logging for getByName / getAllByName. */
    private static void logPatch55DnsLookup(Pine.CallFrame callFrame, String api, boolean all) {
        try {
            Object[] args = callFrame.args;
            String host = "?";
            if (args != null && args.length > 0 && args[0] instanceof String) {
                String arg = (String) args[0];
                host = arg == null ? "?" : arg;
            }
            Throwable thrown = callFrame.getThrowable();
            String value;
            if (thrown != null) {
                value = host + " FAIL " + thrown.getClass().getSimpleName();
            } else {
                value = host + " -> " + dnsResultIps(callFrame.getResult(), all);
            }
            LiveTrace.recordSampled(api, "BY_DESIGN", value, thrown == null,
                    thrown == null ? "ok" : thrown.getClass().getSimpleName(),
                    api + "|" + host);
            // Patch244.DnsAnswer (Java twin of the native one):
            // full unique answer set, family counts, elapsed,
            // path, 0.0.0.0 flag. matchu hosts and failures go
            // through recordPine (every call reaches LiveTrace,
            // dedup map capped) so a changed CDN edge or a
            // failure cannot hide in the 1/sec fold; other
            // hosts sampled per host+answer. Comparing
            // path=java* vs path=native/fornet answers for the
            // same host separates Java-resolver vs Chromium/
            // native-resolver divergence.
            try {
                Long t0_244 = sDnsStart244.get();
                sDnsStart244.remove();
                long ms244 = t0_244 == null ? -1L
                        : (System.nanoTime() - t0_244) / 1000000L;
                String path244 = api.contains("Network")
                        ? "javaNet" : (all ? "javaAll" : "java");
                String host244 = host.length() > 40
                        ? host.substring(0, 40) : host;
                StringBuilder v244 = new StringBuilder();
                v244.append(host244).append(" path=").append(path244)
                        .append(" ms=").append(ms244);
                if (thrown != null) {
                    v244.append(" err=")
                            .append(thrown.getClass()
                                    .getSimpleName());
                } else {
                    java.util.LinkedHashSet<String> ips244 =
                            new java.util.LinkedHashSet<String>();
                    int v4_244 = 0, v6_244 = 0;
                    boolean zero244 = false;
                    Object res244 = callFrame.getResult();
                    InetAddress[] arr244 = res244 instanceof InetAddress[]
                            ? (InetAddress[]) res244
                            : (res244 instanceof InetAddress
                                    ? new InetAddress[]{
                                            (InetAddress) res244}
                                    : new InetAddress[0]);
                    for (InetAddress a244 : arr244) {
                        if (a244 == null) continue;
                        String ip244 = a244.getHostAddress();
                        if (ip244 == null || !ips244.add(ip244)) {
                            continue;
                        }
                        if (a244 instanceof Inet4Address) {
                            v4_244++;
                        } else if (a244 instanceof Inet6Address) {
                            v6_244++;
                        }
                        if ("0.0.0.0".equals(ip244)
                                || "::".equals(ip244)
                                || "0:0:0:0:0:0:0:0".equals(ip244)) {
                            zero244 = true;
                        }
                    }
                    v244.append(" v4=").append(v4_244)
                            .append(" v6=").append(v6_244)
                            .append(" ips=");
                    int shown244 = 0;
                    for (String ip244 : ips244) {
                        String add244 = (shown244 > 0 ? "," : "")
                                + ip244;
                        if (v244.length() + add244.length() > 150) {
                            break;
                        }
                        v244.append(add244);
                        shown244++;
                    }
                    if (shown244 < ips244.size()) {
                        v244.append("+")
                                .append(ips244.size() - shown244);
                    }
                    if (zero244) v244.append(" zero=1");
                }
                if (thrown != null || host.contains("matchu")) {
                    HookAudit.recordPine("Patch244.DnsAnswer",
                            "BY_DESIGN", v244.toString());
                } else {
                    LiveTrace.recordSampled("Patch244.DnsAnswer",
                            "BY_DESIGN", v244.toString(), true,
                            "dns", "Patch244.DnsAnswer|" + host244
                                    + "|" + v244);
                }
            } catch (Throwable ignored244) {
                // Log-only: never disturb the lookup.
            }
        } catch (Throwable e) {
            LiveTrace.record(api, "ERROR", null, false,
                    e.getClass().getSimpleName());
        }
    }

    /** Resolved IP(s) for a DNS result: one address for getByName,
     * up to 3 comma-separated for getAllByName. "?" when the result
     * is null or an unexpected type — never a throw. */
    private static String dnsResultIps(Object result, boolean all) {
        try {
            if (all) {
                if (result instanceof InetAddress[]) {
                    InetAddress[] addrs = (InetAddress[]) result;
                    StringBuilder sb = new StringBuilder();
                    int n = Math.min(addrs.length, 3);
                    for (int i = 0; i < n; i++) {
                        if (i > 0) {
                            sb.append(",");
                        }
                        String ip = addrs[i] == null ? null : addrs[i].getHostAddress();
                        sb.append(ip == null ? "?" : ip);
                    }
                    return sb.length() == 0 ? "?" : sb.toString();
                }
                return "?";
            }
            if (result instanceof InetAddress) {
                String ip = ((InetAddress) result).getHostAddress();
                return ip == null ? "?" : ip;
            }
            return "?";
        } catch (Throwable ignored) {
            return "?";
        }
    }

    /**
     * Patch 55 (1): Toast.show() + both Toast.makeText overloads.
     * makeText is the reliable text source (the text is a direct
     * argument); show() reads the mText field by reflection and
     * logs "text-unavailable" where the field does not exist (older
     * Android). Both log in afterCall: if show() itself threw, the
     * line carries ok=false and the exception's simple class name
     * instead of ok=true — the toast never displayed, and that is
     * worth knowing at the toast moment.
     * Patch 58: both Toast.setText overloads, same afterCall
     * pattern. Machat builds its toast with new Toast() +
     * setText(), never makeText — Diagnostics #33 proved it: zero
     * makeText lines and show() read "text-unavailable" twice, so
     * setText is the only text source for that toast. The int
     * overload logs resId=N, never resolved (same as makeText).
     */
    private void installPatch55ToastHooks() {
        try {
            Method show = Toast.class.getMethod("show");
            Pine.hook(show, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Throwable thrown = callFrame.getThrowable();
                        LiveTrace.record("Toast.show", "BY_DESIGN",
                                readToastText(callFrame.thisObject),
                                thrown == null,
                                thrown == null ? "ok" : thrown.getClass().getSimpleName());
                    } catch (Throwable e) {
                        // Per-call logging failure: an ERROR line, never silent.
                        LiveTrace.record("Toast.show", "ERROR", null, false,
                                e.getClass().getSimpleName());
                    }
                }
            });
            HookHealth.recordOk("net.Toast.show",
                    "Pine hook installed on Toast.show (log-only, toast text + timestamp)");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 55: cannot hook Toast.show", e);
            HookAudit.recordPine("Pine.Toast.show", "ERROR", "install failed: " + e);
            HookHealth.recordFailed("net.Toast.show", e);
        }
        try {
            Method makeText = Toast.class.getMethod("makeText",
                    Context.class, CharSequence.class, int.class);
            Pine.hook(makeText, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    logPatch55MakeText(callFrame);
                }
            });
            Method makeTextRes = Toast.class.getMethod("makeText",
                    Context.class, int.class, int.class);
            Pine.hook(makeTextRes, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    logPatch55MakeText(callFrame);
                }
            });
            HookHealth.recordOk("net.Toast.makeText",
                    "Pine hooks installed on both Toast.makeText overloads (log-only, toast text + timestamp)");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 55: cannot hook Toast.makeText", e);
            HookAudit.recordPine("Pine.Toast.makeText", "ERROR", "install failed: " + e);
            HookHealth.recordFailed("net.Toast.makeText", e);
        }
        try {
            Method setText = Toast.class.getMethod("setText", CharSequence.class);
            Pine.hook(setText, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    logPatch58SetText(callFrame);
                }
            });
            Method setTextRes = Toast.class.getMethod("setText", int.class);
            Pine.hook(setTextRes, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    logPatch58SetText(callFrame);
                }
            });
            HookHealth.recordOk("net.Toast.setText",
                    "Pine hooks installed on both Toast.setText overloads (log-only, toast text + timestamp)");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 58: cannot hook Toast.setText", e);
            HookAudit.recordPine("Pine.Toast.setText", "ERROR", "install failed: " + e);
            HookHealth.recordFailed("net.Toast.setText", e);
        }
    }

    /** Shared makeText logging: text from args[1] (CharSequence, or
     * the raw resId number for the (Context, int, int) overload —
     * the string is never resolved, resolving needs the app's
     * Resources and the number alone identifies the string). */
    private static void logPatch55MakeText(Pine.CallFrame callFrame) {
        try {
            Object[] args = callFrame.args;
            String text = "text-unavailable";
            if (args != null && args.length > 1) {
                Object arg = args[1];
                if (arg instanceof CharSequence) {
                    text = arg.toString();
                } else if (arg instanceof Integer) {
                    text = "resId=" + arg;
                }
            }
            Throwable thrown = callFrame.getThrowable();
            LiveTrace.record("Toast.makeText", "BY_DESIGN", text,
                    thrown == null,
                    thrown == null ? "ok" : thrown.getClass().getSimpleName());
        } catch (Throwable e) {
            LiveTrace.record("Toast.makeText", "ERROR", null, false,
                    e.getClass().getSimpleName());
        }
    }

    /** Patch 58 — shared setText logging: text from args[0]
     * (CharSequence, or the raw resId number for the (int)
     * overload — the string is never resolved, same as makeText).
     * Machat builds its toast with new Toast() + setText(), never
     * makeText — #33 proved makeText lines never appear and
     * show()'s mText reflection reads "text-unavailable" on this
     * phone, so setText is the only text source for that toast. */
    private static void logPatch58SetText(Pine.CallFrame callFrame) {
        try {
            Object[] args = callFrame.args;
            String text = "text-unavailable";
            if (args != null && args.length > 0) {
                Object arg = args[0];
                if (arg instanceof CharSequence) {
                    text = arg.toString();
                } else if (arg instanceof Integer) {
                    text = "resId=" + arg;
                }
            }
            Throwable thrown = callFrame.getThrowable();
            LiveTrace.record("Toast.setText", "BY_DESIGN", text,
                    thrown == null,
                    thrown == null ? "ok" : thrown.getClass().getSimpleName());
        } catch (Throwable e) {
            LiveTrace.record("Toast.setText", "ERROR", null, false,
                    e.getClass().getSimpleName());
        }
    }

    /** Toast text for show(): the mText field (present since the
     * Android 11 Toast rework; setText() writes it). Absent field,
     * null toast or any reflection failure -> "text-unavailable"
     * (makeText already logged the text for the same toast). */
    private static String readToastText(Object toast) {
        if (toast == null) {
            return "text-unavailable";
        }
        try {
            Field field = toast.getClass().getDeclaredField("mText");
            field.setAccessible(true);
            Object value = field.get(toast);
            if (value == null) {
                return "text-unavailable";
            }
            return value.toString();
        } catch (Throwable ignored) {
            return "text-unavailable";
        }
    }

    /**
     * Patch 55 (2): java.net.Socket.connect (both overloads).
     * afterCall only — Pine runs it even on throw (see the class
     * comment on installPatch55NetworkDiagnostics), so
     * getThrowable() gives success/fail in one line. Value is
     * host:port only, never any payload. Sampled 1/sec per
     * (host, port) so a connect retry loop cannot flood the trace.
     * Note: libcore's 1-arg connect() delegates to the 2-arg
     * overload, so one 1-arg call logs twice (outer + inner) and
     * folds into "x2 calls" — the same host:port, no new
     * information lost.
     */
    private void installPatch55SocketHooks() {
        try {
            Method connect1 = Socket.class.getMethod("connect", SocketAddress.class);
            Pine.hook(connect1, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    logPatch55SocketConnect(callFrame);
                }
            });
            Method connect2 = Socket.class.getMethod("connect", SocketAddress.class, int.class);
            Pine.hook(connect2, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    logPatch55SocketConnect(callFrame);
                }
            });
            HookHealth.recordOk("net.Socket.connect",
                    "Pine hooks installed on both Socket.connect overloads (log-only, host:port + success/fail)");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 55: cannot hook Socket.connect", e);
            HookAudit.recordPine("Pine.Socket.connect", "ERROR", "install failed: " + e);
            HookHealth.recordFailed("net.Socket.connect", e);
        }
    }

    /** Shared Socket.connect logging. getHostString() never triggers
     * a DNS lookup (it returns the hostname as given for an
     * unresolved address), so logging cannot slow the connect. */
    private static void logPatch55SocketConnect(Pine.CallFrame callFrame) {
        try {
            Object[] args = callFrame.args;
            String endpoint = "null";
            if (args != null && args.length > 0) {
                endpoint = socketAddressString(args[0]);
            }
            Throwable thrown = callFrame.getThrowable();
            LiveTrace.recordSampled("Net.SocketConnect", "BY_DESIGN",
                    endpoint, thrown == null,
                    thrown == null ? "ok" : thrown.getClass().getSimpleName(),
                    "Net.SocketConnect|" + endpoint);
        } catch (Throwable e) {
            LiveTrace.record("Net.SocketConnect", "ERROR", null, false,
                    e.getClass().getSimpleName());
        }
    }

    /** "host:port" for an InetSocketAddress, toString() for anything
     * else (SocketAddress has no other public subclass in practice). */
    private static String socketAddressString(Object address) {
        if (address instanceof InetSocketAddress) {
            InetSocketAddress inet = (InetSocketAddress) address;
            String host = inet.getHostString();
            return (host == null ? "?" : host) + ":" + inet.getPort();
        }
        return address == null ? "null" : address.toString();
    }

    /**
     * Patch 55 (2b): java.nio.channels.SocketChannel.connect.
     * The method is abstract on SocketChannel and Pine refuses
     * abstract methods outright (Pine.hook throws
     * IllegalArgumentException), so the concrete implementation
     * sun.nio.ch.SocketChannelImpl is hooked instead — virtual
     * dispatch lands on it, so the hook fires for every NIO
     * connect. If the impl class is absent (renamed on some
     * Android version) the key is SKIPPED honestly, not faked.
     * Same afterCall + host:port-only logging as Socket.connect.
     */
    private void installPatch55SocketChannelHook() {
        Class<?> implClass;
        try {
            implClass = Class.forName("sun.nio.ch.SocketChannelImpl");
        } catch (Throwable e) {
            HookHealth.recordSkipped("net.SocketChannel.connect",
                    "sun.nio.ch.SocketChannelImpl not found on this Android version (NIO connects not logged)");
            return;
        }
        try {
            Method connect = implClass.getMethod("connect", SocketAddress.class);
            Pine.hook(connect, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    logPatch55SocketConnect(callFrame);
                }
            });
            HookHealth.recordOk("net.SocketChannel.connect",
                    "Pine hook installed on sun.nio.ch.SocketChannelImpl.connect (log-only, host:port + success/fail)");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 55: cannot hook SocketChannelImpl.connect", e);
            HookAudit.recordPine("Pine.SocketChannel.connect", "ERROR", "install failed: " + e);
            HookHealth.recordFailed("net.SocketChannel.connect", e);
        }
    }

    /**
     * Patch 55 (3): ConnectivityManager query methods — the app's
     * own network check, read straight off the framework object.
     * All four are looked up by reflection with a per-method
     * fallback: a method absent on this API level is SKIPPED for
     * that method only, the other three still install. Only public
     * API is used (getNetworkCapabilities / hasCapability /
     * hasTransport / isConnected / isAvailable / getTypeName) —
     * no hidden API, no reflection into framework fields.
     * Sampled 1/sec per method: these are polled, and a
     * validated=false -> true flip inside one second folds into
     * the next line (last value wins, folded count shown).
     */
    private void installPatch55ConnectivityManagerHooks() {
        installPatch55ConnectivityMethod("getActiveNetwork", new Class<?>[0],
                "net.ConnectivityManager.getActiveNetwork");
        installPatch55ConnectivityMethod("getNetworkCapabilities",
                new Class<?>[]{Network.class},
                "net.ConnectivityManager.getNetworkCapabilities");
        installPatch55ConnectivityMethod("getActiveNetworkInfo", new Class<?>[0],
                "net.ConnectivityManager.getActiveNetworkInfo");
        installPatch55ConnectivityMethod("getNetworkInfo",
                new Class<?>[]{int.class},
                "net.ConnectivityManager.getNetworkInfo");
    }

    /** One ConnectivityManager method: lookup (SKIPPED if absent),
     * Pine hook (FAILED + HookAudit ERROR if Pine throws), afterCall
     * logging of the public result only. */
    private void installPatch55ConnectivityMethod(final String methodName,
            final Class<?>[] params, final String healthKey) {
        final Method method;
        try {
            method = ConnectivityManager.class.getMethod(methodName, params);
        } catch (Throwable e) {
            HookHealth.recordSkipped(healthKey,
                    "ConnectivityManager." + methodName + " not present on this Android version");
            return;
        }
        try {
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    logPatch55ConnectivityCall(callFrame, methodName);
                }
            });
            HookHealth.recordOk(healthKey,
                    "Pine hook installed on ConnectivityManager." + methodName + " (log-only)");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 55: cannot hook ConnectivityManager." + methodName, e);
            HookAudit.recordPine("Pine.ConnectivityManager." + methodName,
                    "ERROR", "install failed: " + e);
            HookHealth.recordFailed(healthKey, e);
        }
    }

    /** Shared ConnectivityManager afterCall logging. Value is the
     * public result only: active network id, capability flags +
     * transports, or connected/available + type name. A null result
     * logs as "null" (itself the interesting case for the toast:
     * no active network / no capabilities). */
    private static void logPatch55ConnectivityCall(Pine.CallFrame callFrame, String methodName) {
        String api = "Net.ConnectivityManager." + methodName;
        try {
            Object result = callFrame.getResult();
            String value;
            if (result == null) {
                value = "null";
            } else if (result instanceof NetworkCapabilities) {
                value = networkCapabilitiesSummary((NetworkCapabilities) result);
            } else if (result instanceof NetworkInfo) {
                value = networkInfoSummary((NetworkInfo) result, callFrame.args);
            } else if (result instanceof Network) {
                value = result.toString();
            } else {
                value = result.toString();
            }
            Throwable thrown = callFrame.getThrowable();
            LiveTrace.recordSampled(api, "BY_DESIGN", value, thrown == null,
                    thrown == null ? "ok" : thrown.getClass().getSimpleName(),
                    api);
        } catch (Throwable e) {
            LiveTrace.record(api, "ERROR", null, false,
                    e.getClass().getSimpleName());
        }
    }

    /** "validated=true internet=true wifi=true cellular=false
     * vpn=false" — the flags the app's network check actually
     * reads. Constants are public API (SDK 28 stubs). */
    private static String networkCapabilitiesSummary(NetworkCapabilities caps) {
        return "validated=" + caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                + " internet=" + caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                + " wifi=" + caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                + " cellular=" + caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                + " vpn=" + caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
    }

    /** "connected=true available=true type=WIFI". The getNetworkInfo
     * (int) arg is included when present ("arg=1 ...") so the
     * queried type is visible. */
    private static String networkInfoSummary(NetworkInfo info, Object[] args) {
        String prefix = "";
        if (args != null && args.length > 0 && args[0] instanceof Integer) {
            prefix = "arg=" + args[0] + " ";
        }
        return prefix + "connected=" + info.isConnected()
                + " available=" + info.isAvailable()
                + " type=" + info.getTypeName();
    }

    /**
     * Patch 55 (3b): register*NetworkCallback calls — the fact of
     * registration only (method name + timestamp), never the
     * callback objects themselves. Wrapping a NetworkCallback
     * would break unregister matching (the app unregisters the
     * object it registered, not our wrapper) — a behavior change,
     * so it is NOT done. beforeCall only; each overload is looked
     * up separately and an absent overload is skipped silently.
     * The aggregate key is OK if at least one overload hooked,
     * SKIPPED if none exist on this Android version.
     * Patch 56: the class is resolved via Class.forName — the SDK 28
     * stub jar (compileSdkVersion 28) does not expose
     * android.net.NetworkCallback to javac, so a direct import fails
     * the build (P55, 5 errors). It exists at runtime on Android
     * 15/16; if absent, the hooks are skipped via the same SKIPPED
     * branch below.
     * Patch 58: each failure step logs its own HookAudit ERROR line
     * (forName vs getMethod, with the exception's simple name) —
     * Diagnostics #33 recorded SKIPPED with no way to tell which
     * step failed. The SKIPPED behavior is unchanged.
     * Patch 59: when forName throws, a log-only probe records the
     * classloader chain (class names only) and a control forName
     * of android.net.ConnectivityManager, so the next export shows
     * whether the loader cannot see framework classes at all or
     * only NetworkCallback is missing. The probe never throws and
     * changes no behavior.
     * Patch 87: the caller-loader forName still fails (#17: 15x,
     * plus #34/#35), BUT the same process resolves other
     * framework classes through the same loader (ContextImpl,
     * SocketChannelImpl — #17), and VMClassLoaderHook only
     * filters Xposed names, so the failure is specific to this
     * class through this loader. Resolution is now tried three
     * ways, in order: caller loader, boot loader (the loader of
     * ConnectivityManager — null for boot classes), then the
     * class derived from ConnectivityManager's own method
     * signatures (no forName at all). The P59 probe moved to
     * run only when every path fails, and is shortened to fit
     * the 48-char HookAudit preview cap — the old probe's chain
     * + control never fit (#17's answer was cut off).
     * Patch 93 (root cause, proven): the P56/P87 comment above
     * was wrong — "android.net.NetworkCallback" does not exist
     * as a top-level class at all. The real class is the NESTED
     * android.net.ConnectivityManager$NetworkCallback. Verified
     * against the Android SDK: API 35 android.jar contains
     * android/net/ConnectivityManager$NetworkCallback.class and
     * has no android/net/NetworkCallback.class. That is why all
     * three resolution paths failed forever (caller forName,
     * boot forName, and the methods-derivation, which compared
     * getName() against the wrong string) and the hook stayed
     * SKIPPED. The name is now fixed via
     * NETWORK_CALLBACK_CLASS_NAME below; the three-path
     * structure, the P59 probe, and the OK/SKIPPED branches are
     * unchanged. This restores hook visibility only — it does
     * NOT change Chromium's behavior.
     */
    // Patch 93: see the javadoc above — the class is the nested
    // ConnectivityManager$NetworkCallback, not a top-level class.
    private static final String NETWORK_CALLBACK_CLASS_NAME = "android.net.ConnectivityManager$NetworkCallback";

    private void installPatch55NetworkCallbackHooks() {
        Class<?> networkCallbackClass = null;
        String resolvedVia = null;
        try {
            networkCallbackClass = Class.forName(NETWORK_CALLBACK_CLASS_NAME);
            resolvedVia = "caller";
        } catch (Throwable e) {
            // Patch 58: name the failing step — Diagnostics #33's
            // SKIPPED hid whether forName or getMethod failed.
            HookAudit.recordPine("Pine.ConnectivityManager.callbacks",
                    "ERROR", "Class.forName(" + NETWORK_CALLBACK_CLASS_NAME + ") failed: "
                    + e.getClass().getSimpleName());
            // stays null -> the Patch 87 fallbacks below run
        }
        // Patch 87: try the boot loader explicitly. The caller
        // loader resolves other framework classes in this same
        // process but not NetworkCallback, so the failure is
        // specific to this class through this loader; the boot
        // loader is the loader of a known framework class
        // (null for boot classes). Patch 93: the real reason the
        // caller loader failed was the wrong class name (see the
        // javadoc above); the boot path is kept as a fallback.
        if (networkCallbackClass == null) {
            try {
                networkCallbackClass = Class.forName(NETWORK_CALLBACK_CLASS_NAME, true,
                        ConnectivityManager.class.getClassLoader());
                resolvedVia = "boot";
            } catch (Throwable e) {
                HookAudit.recordPine("Pine.ConnectivityManager.callbacks",
                        "ERROR", "boot-loader forName failed: "
                        + e.getClass().getSimpleName());
            }
        }
        // Patch 87: last resort — derive the class from
        // ConnectivityManager's own method signatures, no forName
        // at all. The parameter types of a getDeclaredMethods()
        // Method are resolved by the defining classloader (boot).
        if (networkCallbackClass == null) {
            networkCallbackClass = patch87NetworkCallbackFromMethods();
            if (networkCallbackClass != null) {
                resolvedVia = "methods";
            }
        }
        int hooked = 0;
        if (networkCallbackClass != null) {
            hooked += hookPatch55CallbackRegistration("registerDefaultNetworkCallback",
                    new Class<?>[]{networkCallbackClass});
            hooked += hookPatch55CallbackRegistration("registerDefaultNetworkCallback",
                    new Class<?>[]{networkCallbackClass, Handler.class});
            hooked += hookPatch55CallbackRegistration("registerNetworkCallback",
                    new Class<?>[]{NetworkRequest.class, networkCallbackClass});
            hooked += hookPatch55CallbackRegistration("registerNetworkCallback",
                    new Class<?>[]{NetworkRequest.class, networkCallbackClass, Handler.class});
        }
        if (hooked > 0) {
            HookHealth.recordOk("net.ConnectivityManager.callbacks",
                    "Pine hook installed on " + hooked + " register*NetworkCallback overload(s) (log-only, registration fact only, callbacks never wrapped)");
        } else {
            // Patch 87: the P59 probe, shortened to fit the 48-char
            // HookAudit preview cap (the old probe's chain + control
            // never fit — #17's answer was cut off). Runs only when
            // every resolution path failed, so the next export shows
            // the loader chain, the control, and which path (if any)
            // resolved the class. Never throws.
            try {
                // Patch 87 (fix): one letter per loader, so the value
                // always fits the 48-char HookAudit preview cap even
                // for a 3-loader chain (full simple names did not fit
                // — a 2-loader chain alone is 58 chars). P = Path,
                // B = Boot, D = DelegateLast, else first letter.
                StringBuilder chain = new StringBuilder();
                ClassLoader cl = BActivityThread.class.getClassLoader();
                while (cl != null) {
                    if (chain.length() > 0) {
                        chain.append("<");
                    }
                    String loaderName = cl.getClass().getSimpleName();
                    if ("PathClassLoader".equals(loaderName)) {
                        chain.append('P');
                    } else if ("BootClassLoader".equals(loaderName)) {
                        chain.append('B');
                    } else if ("DelegateLastClassLoader".equals(loaderName)) {
                        chain.append('D');
                    } else if (loaderName.length() > 0) {
                        chain.append(loaderName.charAt(0));
                    } else {
                        chain.append('?');
                    }
                    cl = cl.getParent();
                }
                String control;
                try {
                    Class.forName("android.net.ConnectivityManager");
                    control = "Y";
                } catch (Throwable e2) {
                    control = "N";
                }
                HookAudit.recordPine("Pine.ConnectivityManager.callbacks",
                        "ERROR", "P87:" + chain + " c=" + control
                        + " v=" + (resolvedVia == null ? "none" : resolvedVia));
            } catch (Throwable ignored) {
                // Probe failure must never break the installer.
            }
            HookHealth.recordSkipped("net.ConnectivityManager.callbacks",
                    networkCallbackClass == null
                    ? "NetworkCallback unresolvable (caller/boot/methods all failed)"
                    : "no register*NetworkCallback overload found on this Android version");
        }
    }

    /**
     * Patch 87: resolve android.net.ConnectivityManager$NetworkCallback
     * WITHOUT forName, from ConnectivityManager's own method
     * signatures. The parameter types of a getDeclaredMethods()
     * Method are resolved by the defining classloader (boot), so
     * this works even when forName cannot see the class through
     * the caller's loader. Patch 93: the getName() comparison
     * used to compare against the wrong top-level name
     * "android.net.NetworkCallback" (which does not exist), so
     * this path could never match either — now it compares
     * against NETWORK_CALLBACK_CLASS_NAME. Returns null when no
     * register* overload carries such a parameter, or when
     * resolution itself fails. Never throws.
     */
    private static Class<?> patch87NetworkCallbackFromMethods() {
        try {
            Method[] methods = ConnectivityManager.class.getDeclaredMethods();
            for (int i = 0; i < methods.length; i++) {
                String name = methods[i].getName();
                if (!"registerNetworkCallback".equals(name)
                        && !"registerDefaultNetworkCallback".equals(name)) {
                    continue;
                }
                Class<?>[] params;
                try {
                    params = methods[i].getParameterTypes();
                } catch (Throwable ignored) {
                    // One unresolvable method must not abort the scan.
                    continue;
                }
                for (int j = 0; j < params.length; j++) {
                    if (NETWORK_CALLBACK_CLASS_NAME.equals(params[j].getName())) {
                        return params[j];
                    }
                }
            }
        } catch (Throwable ignored) {
            // Resolution failure -> the SKIPPED branch runs.
        }
        return null;
    }

    /** One register*NetworkCallback overload: 1 if hooked, 0 if the
     * overload is absent (getMethod failure logs a HookAudit ERROR
     * line naming the step — Patch 58) or Pine threw (HookAudit
     * ERROR line — install failure must be visible, never silent). */
    private int hookPatch55CallbackRegistration(final String methodName, Class<?>[] params) {
        final Method method;
        try {
            method = ConnectivityManager.class.getMethod(methodName, params);
        } catch (Throwable e) {
            // Patch 58: name the failing step — Diagnostics #33's
            // SKIPPED hid whether forName or getMethod failed.
            HookAudit.recordPine("Pine.ConnectivityManager." + methodName,
                    "ERROR", "getMethod failed: " + e.getClass().getSimpleName());
            return 0;
        }
        try {
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        LiveTrace.record("Net.ConnectivityManager.callback",
                                "BY_DESIGN", methodName, true, "ok");
                    } catch (Throwable e) {
                        LiveTrace.record("Net.ConnectivityManager.callback",
                                "ERROR", null, false, e.getClass().getSimpleName());
                    }
                }
            });
            return 1;
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 55: cannot hook ConnectivityManager." + methodName, e);
            HookAudit.recordPine("Pine.ConnectivityManager." + methodName,
                    "ERROR", "install failed: " + e);
            return 0;
        }
    }

    /**
     * Patch 93: log-only WebView.loadUrl hook (diagnostic). Settles
     * whether Mako ever navigates to the task / credit-score page:
     * each loadUrl call logs the page HOST + PATH — never the full
     * URL, query, or fragment (same privacy rule as the socket hook:
     * host:port only; Patch 104 added the path so the Task/Credit
     * page (/new/index.html) can be told apart from other pages on
     * the same host). beforeCall only; args are never modified,
     * nothing is wrapped, nothing is blocked. One try/catch per
     * overload; an absent overload is skipped silently, same
     * pattern as hookPatch55CallbackRegistration. The aggregate
     * key is OK if at least one overload hooked, SKIPPED if none
     * exist on this Android version. The beforeCall body never
     * throws: logging is wrapped in try/catch exactly like the
     * callback hook, and an exception records an ERROR LiveTrace
     * line instead of rethrowing. WebView is already imported in
     * this file, so WebView.class is used directly (no forName);
     * if its resolution itself fails, both overload lookups throw,
     * hooked stays 0, and the SKIPPED record runs.
     */
    private void installPatch93WebViewLoadUrlHook() {
        int hooked = 0;
        try {
            final Method loadUrlOneArg = WebView.class.getMethod("loadUrl", String.class);
            hooked += hookPatch93WebViewLoadUrl(loadUrlOneArg);
        } catch (Throwable ignored) {
            // Absent overload on this Android version — skipped silently.
        }
        try {
            final Method loadUrlTwoArgs = WebView.class.getMethod("loadUrl", String.class, Map.class);
            hooked += hookPatch93WebViewLoadUrl(loadUrlTwoArgs);
        } catch (Throwable ignored) {
            // Absent overload on this Android version — skipped silently.
        }
        if (hooked > 0) {
            HookHealth.recordOk("net.WebView.loadUrl",
                    "Pine hook installed on " + hooked + " loadUrl overload(s) (log-only, host+path only)");
        } else {
            HookHealth.recordSkipped("net.WebView.loadUrl",
                    "no loadUrl overload found on this Android version");
        }
    }

    /** One WebView.loadUrl overload: 1 if hooked, 0 if Pine threw
     * (HookAudit ERROR line — install failure must be visible,
     * never silent). beforeCall only, log-only, host+path only. */
    private int hookPatch93WebViewLoadUrl(final Method method) {
        try {
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        String hostPath = "unparseable";
                        Object[] args = callFrame.args;
                        if (args != null && args.length > 0 && args[0] instanceof String) {
                            try {
                                android.net.Uri uri = android.net.Uri.parse((String) args[0]);
                                String parsedHost = uri.getHost();
                                String parsedPath = uri.getPath();
                                if (parsedHost != null) {
                                    // Path only: Uri.getPath() never
                                    // includes the query or fragment,
                                    // so no query value can leak here.
                                    hostPath = parsedHost + (parsedPath != null ? parsedPath : "");
                                }
                            } catch (Throwable ignored) {
                                // hostPath stays "unparseable"
                            }
                        }
                        LiveTrace.record("Net.WebView.loadUrl", "BY_DESIGN", hostPath, true, "ok");
                    } catch (Throwable e) {
                        LiveTrace.record("Net.WebView.loadUrl",
                                "ERROR", null, false, e.getClass().getSimpleName());
                    }
                }
            });
            return 1;
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 93: cannot hook WebView.loadUrl", e);
            HookAudit.recordPine("Pine.WebView.loadUrl",
                    "ERROR", "install failed: " + e);
            return 0;
        }
    }

    /**
     * An enumeration holding only the profile local IP, for a faked
     * interface's getInetAddresses(). The address bytes are parsed
     * from the effective profile IP (a validated private IPv4).
     */
    private static java.util.Enumeration<java.net.InetAddress> fakeInetAddresses() throws Throwable {
        String ip = VirtualUserSettings.effectiveLocalIp(VirtualUserSettings.getLocalIp());
        String[] parts = ip.split("\\.");
        byte[] addr = new byte[4];
        for (int i = 0; i < 4; i++) {
            addr[i] = (byte) Integer.parseInt(parts[i]);
        }
        return java.util.Collections.enumeration(
                java.util.Collections.singletonList(
                        java.net.InetAddress.getByAddress(addr)));
    }

    /**
     * Interfaces fakeWlanMac fakes (S4-D14). Used only on the
     * failure path, to decide whether a safe constant may be
     * returned at all — the live mapping lives in
     * VirtualUserSettings.effectiveMacAddressBytesForInterface.
     */
    private static boolean isMacFakedInterface(String name) {
        return "wlan0".equals(name) || "wlan1".equals(name)
                || "p2p0".equals(name) || "eth0".equals(name);
    }

    /**
     * Mobile-data interfaces (Patch 24, Audit 8 §4): rmnet0 and
     * the rmnet_data* family (rmnet_data0..7 on Qualcomm phones).
     * They carry no hardware address — getHardwareAddress()
     * returns null for them on a real phone — so they are
     * deliberately NOT added to
     * VirtualUserSettings.effectiveMacAddressBytesForInterface()
     * or to isMacFakedInterface(): the MAC hook gates on that
     * helper, and extending it would wrongly give rmnet a fake
     * MAC where a real phone reports none. Only
     * getInetAddresses() fakes them, with the same profile local
     * IP as the Wi-Fi interfaces (one profile IP for the whole
     * clone, so wlan0 and rmnet0 report the same address).
     */
    private static boolean isRmnetInterface(String name) {
        if (name == null) {
            return false;
        }
        if (name.startsWith("rmnet_data")) {
            return true;
        }
        if (name.length() == 6 && name.startsWith("rmnet")) {
            char c = name.charAt(5);
            return c >= '0' && c <= '9';
        }
        return false;
    }

    // Preview of the MAC bytes actually returned (profile MAC, or the
    // fixed fake when the profile has none / the profile value is bad).
    private static String macPreview(byte[] bytes) {
        if (bytes == null) {
            return "-";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) {
                sb.append(':');
            }
            sb.append(String.format(Locale.US, "%02x", bytes[i] & 0xff));
        }
        return sb.toString();
    }

    /**
     * Operator / country as an app actually reads them: TelephonyManager
     * reads gsm.operator.* / gsm.sim.operator.* through
     * android.os.SystemProperties, not through the telephony binder —
     * so the operator hooks in ITelephonyManagerProxy never fire
     * (Audit 7 S2-D-03). Hook SystemProperties.get() itself (both
     * overloads) and answer the six operator keys from the profile.
     * Operator rule (Patch 22): a key NEVER passes through to the
     * real value — with a profile, numeric keys get the effective
     * operator code (or "" when none derives), alpha keys get the
     * profile carrier name (or "" when none derives), and
     * iso-country keys get the profile country lower-cased (or ""
     * when none is set); with NO profile, the numeric key gets the
     * per-user derived code and alpha / iso-country keys get "".
     * Every other key passes through untouched. Fully guarded: SystemProperties.get()
     * is called constantly, so any failure here must never break a
     * system-property read — but with a profile it answers "" for a
     * matching key rather than handing back the real value. If
     * operator/country ever look wrong in a clone, this hook is the
     * first suspect.
     *
     * Patch 24 (Audit 8 §1): the same hook now also answers the
     * fifteen ro.* identity keys (model, brand, device,
     * manufacturer, fingerprint, serial, build id, product name,
     * plus Patch 60: build version release/sdk/incremental, build
     * tags, build type, hardware, boot serialno) from
     * VirtualUserSettings' effective* getters — profile value when
     * set, else the per-user derived table value, never the real
     * phone value and never null. The getters are read lazily at
     * call time, so the hook is installed before the profile is
     * applied and still reports the right values. persist.* keys
     * other than the Patch 126 timezone and locale keys are
     * deliberately NOT hooked: persist.sys.timezone / locale /
     * language / country answer the profile snapshot since
     * Patch 126 (the Java get path joined in Patch 127), while
     * persist.sys.usb.config
     * and persist.service.adb.enable are debug state, not identity,
     * and no standard persist.* key carries a per-device identifier.
     * Patch 113: SystemProperties.getInt/getLong/getBoolean are
     * hooked too (typedSystemPropertyHook below), answering the
     * SAME covered keys by parsing the same profile string value
     * get() returns — before this, a typed read of a covered key
     * (e.g. getInt("ro.build.version.sdk", ...)) returned the
     * real phone value while get() returned the profile value.
     * No new keys are covered.
     */
    private void fakeSystemProperties() {
        try {
            Class<?> systemProperties = Class.forName("android.os.SystemProperties");
            Method get = systemProperties.getMethod("get", String.class);
            Method getWithDefault = systemProperties.getMethod(
                    "get", String.class, String.class);
            MethodHook hook = new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        if (args == null || args.length == 0
                                || !(args[0] instanceof String)) {
                            return;
                        }
                        String key = (String) args[0];
                        // Patch202Fix1: route Java get through
                        // fakeSystemProperty so deny-listed
                        // unknown keys answer empty, not real.
                        String fake = fakeSystemProperty(key);
                        String api = "SystemProperties.get(gsm.*)";
                        if (fake != null && fake.isEmpty()
                                && isDenyListedProperty(key)) {
                            Patch126Marker.mark(
                                    "Patch202Fix1.PropDeny",
                                    "EMPTY", key);
                        }
                        if (false) {
                            // Patch 127: the Java get path never
                            // consulted the Patch 126 persist
                            // resolver (only the native and typed
                            // paths did through fakeSystemProperty),
                            // so persist.sys.timezone and the
                            // locale keys always returned the real
                            // host values here. Serve the profile
                            // snapshot values on this path too.
                            fake = fakePatch126Property(key);
                            api = "SystemProperties.get(persist.*)";
                        }
                        if (fake == null) {
                            fake = fakeIdentityProperty(key);
                            api = "SystemProperties.get(ro.*)";
                        }
                        if (fake != null) {
                            // Patch207Fix1: get(key, def) must
                            // honour the caller's default when
                            // the profile/deny answer is empty,
                            // exactly as AOSP returns def for
                            // an unset/empty property. Returning
                            // "" ignored def and broke callers
                            // (and disagreed with a real phone
                            // lacking the property). The default
                            // is caller-supplied, never host data.
                            String result207 = fake;
                            if (fake.isEmpty()
                                    && args.length > 1) {
                                result207 = args[1]
                                        instanceof String
                                        ? (String) args[1] : null;
                                if (result207 != null
                                        && !result207.isEmpty()) {
                                    Patch126Marker.mark(
                                            "Patch207Fix1"
                                                    + ".PropDefault",
                                            "BY_DESIGN", key);
                                }
                            }
                            callFrame.setResult(result207);
                            HookAudit.recordPine(api, "PROFILE",
                                    fake.length() > 48 ? fake.substring(0, 48) : fake);
                        } else if (isOperatorPropertyKey(key)) {
                            // Matching gsm.* key, but there is no profile:
                            // the real value is returned.
                            HookAudit.recordPine("SystemProperties.get(gsm.*)",
                                    "PASSTHROUGH", "-");
                        }
                        // Non-faked keys: no recording (hot path).
                    } catch (Throwable e) {
                        // Hot path — never break a system-property read.
                        // But never hand back a real identity value
                        // either (Patch 22: also with no profile):
                        // answer "" for a faked key instead.
                        try {
                            Object[] args = callFrame.args;
                            // Patch207Fix1: deny-listed keys
                            // too -- the old faked-only check
                            // let a resolver exception fall
                            // through to the original method
                            // and leak the real host value for
                            // e.g. ro.miui.*/vendor.* keys.
                            // Answer the caller's default (or
                            // "" for get(key)), never real.
                            // A result already set before the
                            // exception (audit failure) stands.
                            if (args != null && args.length > 0
                                    && args[0] instanceof String
                                    && callFrame.getResult() == null
                                    && (isFakedPropertyKey(
                                            (String) args[0])
                                            || isDenyListedProperty(
                                                    (String) args[0]))) {
                                callFrame.setResult(
                                        args.length > 1
                                                ? (args[1]
                                                        instanceof String
                                                        ? (String) args[1]
                                                        : null)
                                                : "");
                                Patch126Marker.mark(
                                        "Patch207Fix1"
                                                + ".PropException",
                                        "EMPTY",
                                        (String) args[0]);
                                if (isPatch126PropertyKey(
                                        (String) args[0])) {
                                    Patch127Marker.mark(
                                            "SystemProp.fallback",
                                            "EMPTY",
                                            args[0] + " exception");
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            };
            try {
                Pine.hook(get, hook);
            } catch (Throwable e) {
                Slog.e(TAG, "fake system properties failed (get)", e);
                HookAudit.recordPine("Pine.SystemProperties.get", "ERROR", "install failed: " + e); noteInnerHookFailure("SystemProperties.get", e);
            }
            try {
                Pine.hook(getWithDefault, hook);
            } catch (Throwable e) {
                Slog.e(TAG, "fake system properties failed (get with default)", e);
                HookAudit.recordPine("Pine.SystemProperties.get-with-default", "ERROR", "install failed: " + e); noteInnerHookFailure("SystemProperties.get-with-default", e);
            }
            // Patch 113: typed overloads, each installed in its
            // own try so one missing/failing method cannot take
            // the others (or the get() hooks above) down with it.
            // Hidden API reached the same way as get() above:
            // Class.forName + getMethod on the public static
            // methods of android.os.SystemProperties.
            try {
                Pine.hook(systemProperties.getMethod(
                        "getInt", String.class, int.class),
                        typedSystemPropertyHook(0));
            } catch (Throwable e) {
                Slog.e(TAG, "fake system properties failed (getInt)", e);
                HookAudit.recordPine("Pine.SystemProperties.getInt", "ERROR", "install failed: " + e); noteInnerHookFailure("SystemProperties.getInt", e);
            }
            try {
                Pine.hook(systemProperties.getMethod(
                        "getLong", String.class, long.class),
                        typedSystemPropertyHook(1));
            } catch (Throwable e) {
                Slog.e(TAG, "fake system properties failed (getLong)", e);
                HookAudit.recordPine("Pine.SystemProperties.getLong", "ERROR", "install failed: " + e); noteInnerHookFailure("SystemProperties.getLong", e);
            }
            try {
                Pine.hook(systemProperties.getMethod(
                        "getBoolean", String.class, boolean.class),
                        typedSystemPropertyHook(2));
            } catch (Throwable e) {
                Slog.e(TAG, "fake system properties failed (getBoolean)", e);
                HookAudit.recordPine("Pine.SystemProperties.getBoolean", "ERROR", "install failed: " + e); noteInnerHookFailure("SystemProperties.getBoolean", e);
            }
        } catch (Throwable e) {
            Slog.e(TAG, "fake system properties failed", e);
            HookAudit.recordPine("Pine.SystemProperties", "ERROR", "install failed: " + e); noteInnerHookFailure("SystemProperties class", e);
        }
    }

    /**
     * Patch 113: one typed SystemProperties hook (kind 0 = getInt,
     * 1 = getLong, 2 = getBoolean). Consults the SAME covered-key
     * table as the get() hook — fakeSystemProperty(), i.e.
     * fakeOperatorProperty + fakeIdentityProperty, no new keys —
     * and parses the profile string value with the same rules
     * AOSP SystemProperties uses (Integer.parseInt /
     * Long.parseLong; boolean true for 1/y/yes/on/true, false for
     * 0/n/no/off/false).
     *
     * Key not covered (resolver returns null): beforeCall returns
     * without setResult, so Pine runs the original method once
     * with the caller's own default — fail-open, and no recursion
     * (this hook never calls SystemProperties itself; the
     * resolver reads VirtualUserSettings directly).
     *
     * Covered key whose profile value does not parse (including
     * the "" the get() hook answers when a covered getter has no
     * value): the caller's default is returned via setResult
     * instead of running the original. Running the original here
     * would hand back the REAL phone value whenever the real
     * value parses but the profile value does not (e.g. SDK int
     * for a model with no table row), contradicting get() and
     * the Patch 22 never-real rule; the default is also exactly
     * what AOSP getInt/getLong/getBoolean return for an
     * unparseable property value. Any other failure follows the
     * get() hook's rule: covered key -> caller's default, every
     * other key -> original.
     */
    private static MethodHook typedSystemPropertyHook(final int kind) {
        return new MethodHook() {
            @Override
            public void beforeCall(Pine.CallFrame callFrame) {
                try {
                    Object[] args = callFrame.args;
                    if (args == null || args.length < 2
                            || !(args[0] instanceof String)) {
                        return;
                    }
                    String key = (String) args[0];
                    String fake = fakeSystemProperty(key);
                    if (fake == null) {
                        // Not a covered key: original runs with
                        // the caller's default. No recording
                        // (hot path), same as the get() hook.
                        return;
                    }
                    String api;
                    if (kind == 0) {
                        api = "SystemProperties.getInt(gsm.*/ro.*)";
                        int def = args[1] instanceof Number
                                ? ((Number) args[1]).intValue() : 0;
                        try {
                            callFrame.setResult(Integer.valueOf(
                                    Integer.parseInt(fake)));
                        } catch (NumberFormatException e) {
                            callFrame.setResult(Integer.valueOf(def));
                        }
                    } else if (kind == 1) {
                        api = "SystemProperties.getLong(gsm.*/ro.*)";
                        long def = args[1] instanceof Number
                                ? ((Number) args[1]).longValue() : 0L;
                        try {
                            callFrame.setResult(Long.valueOf(
                                    Long.parseLong(fake)));
                        } catch (NumberFormatException e) {
                            callFrame.setResult(Long.valueOf(def));
                        }
                    } else {
                        api = "SystemProperties.getBoolean(gsm.*/ro.*)";
                        boolean def = args[1] instanceof Boolean
                                && ((Boolean) args[1]).booleanValue();
                        if ("1".equals(fake) || "y".equals(fake)
                                || "yes".equals(fake) || "on".equals(fake)
                                || "true".equals(fake)) {
                            callFrame.setResult(Boolean.TRUE);
                        } else if ("0".equals(fake) || "n".equals(fake)
                                || "no".equals(fake) || "off".equals(fake)
                                || "false".equals(fake)) {
                            callFrame.setResult(Boolean.FALSE);
                        } else {
                            callFrame.setResult(Boolean.valueOf(def));
                        }
                    }
                    HookAudit.recordPine(api, "PROFILE",
                            fake.length() > 48 ? fake.substring(0, 48) : fake);
                } catch (Throwable e) {
                    // Hot path — never break a property read, and
                    // never hand back a real covered value either:
                    // a covered key gets the caller's default,
                    // every other key falls through to the
                    // original (no setResult).
                    try {
                        Object[] args = callFrame.args;
                        // Patch207Fix1: deny-listed keys too
                        // (same exception leak as get above);
                        // a result already set stands.
                        if (args != null && args.length >= 2
                                && args[0] instanceof String
                                && callFrame.getResult() == null
                                && (isFakedPropertyKey(
                                        (String) args[0])
                                        || isDenyListedProperty(
                                                (String) args[0]))) {
                            Patch126Marker.mark(
                                    "Patch207Fix1"
                                            + ".PropExceptionTyped",
                                    "EMPTY", (String) args[0]);
                            if (kind == 0) {
                                callFrame.setResult(Integer.valueOf(
                                        args[1] instanceof Number
                                                ? ((Number) args[1]).intValue() : 0));
                            } else if (kind == 1) {
                                callFrame.setResult(Long.valueOf(
                                        args[1] instanceof Number
                                                ? ((Number) args[1]).longValue() : 0L));
                            } else {
                                callFrame.setResult(Boolean.valueOf(
                                        args[1] instanceof Boolean
                                                && ((Boolean) args[1]).booleanValue()));
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        };
    }

    /**
     * One of the fifteen ro.* identity keys this hook answers, or
     * false for every other system-property key (which must never
     * record). Patch 60: the five version/tags/type keys, ro.hardware
     * and ro.boot.serialno were added because the review proved the
     * property channel returned REAL host values for them while
     * Build.* and the fake build.prop said profile values
     * (Build.VERSION.RELEASE=13 vs ro.build.version.release=16 on
     * an Android 16 host) — a contradiction an SDK can read.
     * Deliberately NOT included: ro.product.board /
     * ro.product.cpu.abi (hardware data the framework and native
     * code rely on, and not per-phone identifiers on their own).
     */
    private static boolean isIdentityPropertyKey(String key) {
        return "ro.product.model".equals(key)
                || "ro.product.brand".equals(key)
                || "ro.product.device".equals(key)
                || "ro.product.manufacturer".equals(key)
                || "ro.build.fingerprint".equals(key)
                || "ro.serialno".equals(key)
                || "ro.build.id".equals(key)
                || "ro.product.name".equals(key)
                || "ro.build.version.release".equals(key)
                || "ro.build.version.sdk".equals(key)
                || "ro.build.version.incremental".equals(key)
                || "ro.build.tags".equals(key)
                || "ro.build.type".equals(key)
                || "ro.hardware".equals(key)
                || "ro.boot.serialno".equals(key)
                || isPatch110PropertyKey(key);
    }

    /**
     * Patch 110 item 6: partition / SoC / board / bootloader /
     * security-patch property keys. Pure string classification
     * (hot-path safe, no getter calls); fakeIdentityProperty
     * answers exactly this set plus the fifteen keys above.
     * Deliberately NOT included: ro.product.first_api_level
     * (framework compat decisions read it), ro.secure,
     * ro.debuggable, persist.* (unchanged rule).
     */
    private static boolean isPatch110PropertyKey(String key) {
        // Patch 116: membership in a set built ONCE at class load
        // (buildPatch110PropertyKeys below, same generation loops
        // and same exact-key list this method used to rebuild on
        // every call). Before this, every SystemProperties read
        // that reached here allocated two arrays and built and
        // compared ~90 concatenated strings — on the hot path of
        // every framework/Agora property read. The set contains
        // exactly the keys the old loops matched, so the result
        // for every key (including null) is unchanged; only the
        // per-call allocation is gone.
        return key != null && PATCH110_PROPERTY_KEYS.contains(key);
    }

    /** Patch 116: builds PATCH110_PROPERTY_KEYS (declared at the top of this class). */
    private static HashSet<String> buildPatch110PropertyKeys() {
        HashSet<String> keys = new HashSet<String>();
        // Partition product identity:
        // ro.product.<partition>.model|brand|device|manufacturer|name
        // and ro.<partition>.product.model|... (both shapes exist
        // across vendors/Android versions).
        String[] partitions = {"vendor", "odm", "system", "product",
                "system_ext"};
        String[] fields = {"model", "brand", "device", "manufacturer",
                "name"};
        for (int i = 0; i < partitions.length; i++) {
            for (int j = 0; j < fields.length; j++) {
                keys.add("ro.product." + partitions[i] + "."
                        + fields[j]);
                keys.add("ro." + partitions[i]
                        + ".product." + fields[j]);
                // Patch 125: attestation variants, base shape per
                // partition plus both partition shapes.
                keys.add("ro.product." + partitions[i] + "."
                        + fields[j] + "_for_attestation");
                keys.add("ro." + partitions[i]
                        + ".product." + fields[j] + "_for_attestation");
            }
            keys.add("ro." + partitions[i] + ".build.fingerprint");
            keys.add("ro." + partitions[i]
                    + ".build.version.release");
            keys.add("ro." + partitions[i]
                    + ".build.version.sdk");
            keys.add("ro." + partitions[i]
                    + ".build.version.incremental");
            keys.add("ro." + partitions[i]
                    + ".build.security_patch");
            keys.add("ro." + partitions[i] + ".build.id");
            keys.add("ro." + partitions[i] + ".build.tags");
            keys.add("ro." + partitions[i] + ".build.type");
        }
        // Patch 125: base attestation identity keys. These are
        // the keys key attestation and integrity readers check,
        // so they must report the same profile values as the
        // plain ro.product keys, never the real phone values.
        for (int j = 0; j < fields.length; j++) {
            keys.add("ro.product." + fields[j] + "_for_attestation");
        }
        // Patch 125: ro.build.product is the same product name
        // value as ro.product.name, a trivial safe mapping.
        // SKU keys are deliberately not added: there is no
        // profile SKU source, and inventing one could break
        // framework feature decisions.
        keys.add("ro.build.product");
        keys.add("ro.soc.model");
        keys.add("ro.soc.manufacturer");
        keys.add("ro.board.platform");
        keys.add("ro.product.board");
        keys.add("ro.bootloader");
        keys.add("ro.boot.hardware");
        keys.add("ro.build.version.security_patch");
        keys.add("ro.build.version.base_os");
        keys.add("ro.build.version.codename");
        keys.add("ro.build.version.all_codenames");
        keys.add("ro.build.version.release_or_codename");
        keys.add("ro.build.display.id");
        keys.add("ro.build.description");
        keys.add("ro.build.flavor");
        keys.add("ro.build.date.utc");
        keys.add("ro.product.cpu.abi");
        keys.add("ro.product.cpu.abilist");
        keys.add("ro.product.cpu.abilist32");
        keys.add("ro.product.cpu.abilist64");
        return keys;
    }

    /** True for any key this hook fakes (gsm.* operator keys or ro.* identity keys). */
    private static boolean isFakedPropertyKey(String key) {
        return isOperatorPropertyKey(key) || isIdentityPropertyKey(key)
                || isPatch126PropertyKey(key);
    }

    /**
     * Patch 126 items 1.10 and 1.16: timezone, locale and
     * baseband property keys. Pure string classification.
     */
    private static boolean isPatch126PropertyKey(String key) {
        return "persist.sys.timezone".equals(key)
                || "persist.sys.locale".equals(key)
                || "persist.sys.language".equals(key)
                || "persist.sys.country".equals(key)
                || "ro.product.locale".equals(key)
                || "ro.product.locale.language".equals(key)
                || "ro.product.locale.country".equals(key)
                || "gsm.version.baseband".equals(key)
                || "ro.baseband".equals(key);
    }

    /**
     * Patch 126 property values. Timezone and locale answer
     * only after captureDefaults ran, so an early framework
     * read keeps the real value instead of a guess; after
     * capture they agree with TimeZone.getDefault, ZoneId and
     * ICU by construction. Baseband is the seed derived
     * profile shape. Null passes through to the real value.
     */
    private static String fakePatch126Property(String key) {
        // Patch 127 hot path gate: this resolver now runs on
        // the Java get path too, so unrelated keys leave on
        // a prefix check instead of the equals chain.
        if (key == null
                || !(key.startsWith("persist.sys.")
                        || key.startsWith("ro.product.locale")
                        || "gsm.version.baseband".equals(key)
                        || "ro.baseband".equals(key))
                || !isPatch126PropertyKey(key)) {
            return null;
        }
        if ("ro.baseband".equals(key)) {
            // ro.baseband is the radio type, not a version:
            // gsm, cdma, lte or unknown. The profile SIM is
            // a GSM shape everywhere else, so gsm is the
            // consistent answer. The version string belongs
            // to gsm.version.baseband only.
            Patch126Marker.mark("Baseband.served", "FAKE",
                    "ro.baseband=gsm");
            return "gsm";
        }
        if ("gsm.version.baseband".equals(key)) {
            String baseband = Patch126Profile.basebandVersion();
            if (baseband != null) {
                Patch126Marker.mark("Baseband.served", "FAKE",
                        key);
            }
            return baseband;
        }
        // No capture gate: Patch126Profile answers only a
        // profile sourced or country derived value, and null
        // (host default stands, REAL marker) otherwise.
        if (!Patch126Profile.isCaptured()
                && Patch126Profile.timezoneId() == null
                && Patch126Profile.localeTag() == null) {
            Patch126Marker.mark("TimezoneProp.fallback", "REAL",
                    key + " no profile value");
            Patch127Marker.mark("SystemProp.fallback", "REAL",
                    key + " no profile value");
            return null;
        }
        String value;
        if ("persist.sys.timezone".equals(key)) {
            value = Patch126Profile.timezoneId();
        } else if ("persist.sys.language".equals(key)
                || "ro.product.locale.language".equals(key)) {
            value = Patch126Profile.language();
        } else if ("persist.sys.country".equals(key)
                || "ro.product.locale.country".equals(key)) {
            value = Patch126Profile.localeCountry();
        } else {
            value = Patch126Profile.localeTag();
        }
        if (value != null) {
            Patch126Marker.mark("TimezoneProp.served", "PROFILE",
                    key + "=" + value);
            Patch127Marker.mark("SystemProp.served", "PROFILE",
                    key + "=" + value);
        } else {
            // Captured profile has no value for this key:
            // the real value stands and is marked REAL,
            // never dressed as profile.
            Patch127Marker.mark("SystemProp.fallback", "REAL",
                    key + " no value for key");
        }
        return value;
    }

    /**
     * Patch 26: the native property hook's value lookup, called from C++
     * through NativeCore.getFakeSystemProperty. Returns the fake value
     * for one key, or null to pass through to the real value. This is
     * the SAME resolver the Pine hook above calls (fakeOperatorProperty
     * + fakeIdentityProperty), so a key reports the same per-user
     * VirtualUserSettings effective value whether a reader goes through
     * Java SystemProperties.get() or native __system_property_get().
     * Values are resolved lazily at call time: the native hooks are
     * installed in enableIO, before applyUserProfile populates the
     * holder, and an early read simply gets user-0's derived values —
     * exactly like the Pine hook installed before the profile loads.
     */
    // Patch209: hot path (startup property reads, Chamet/
    // Matemet packer). Static prefix table (no per-call array
    // allocation) + bounded result cache. Results are exactly
    // the pre-209 function's: same exemptions, same prefixes,
    // same exact keys; cache only memoizes that pure function.
    private static final String[] DENY_PREFIXES_209 = {
            "ro.product.", "ro.vendor.", "ro.odm.",
            "ro.system.", "ro.system_ext.", "ro.soc.",
            "ro.board.", "ro.boot.", "ro.build.", "gsm.",
            "persist.radio.", "persist.sys.usb", "net.hostname",
            "dhcp.", "wifi.", "ro.miui.", "ro.vivo.", "ro.oppo.",
            "ro.mediatek.", "ro.crypto.", "vendor.",
            "persist.vendor.", "persist.sys.locale"};
    private static final ConcurrentHashMap<String, Boolean>
            DENY_CACHE_209 = new ConcurrentHashMap<>();

    private static boolean isDenyListedProperty(String key) {
        if (key == null) {
            return false;
        }
        Boolean cached209 = DENY_CACHE_209.get(key);
        if (cached209 != null) {
            return cached209.booleanValue();
        }
        boolean result209 = isDenyListedPropertyUncached209(key);
        if (DENY_CACHE_209.size() > 512) {
            DENY_CACHE_209.clear();
        }
        DENY_CACHE_209.put(key, Boolean.valueOf(result209));
        return result209;
    }

    private static boolean isDenyListedPropertyUncached209(
            String key) {
        if (key.startsWith("ro.build.version.")
                || "ro.build.type".equals(key)
                || "ro.build.tags".equals(key)
                || "ro.product.first_api_level".equals(key)) {
            return false;
        }
        for (String prefix : DENY_PREFIXES_209) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        return "ro.hardware".equals(key)
                || "ro.serialno".equals(key)
                || "ro.bootloader".equals(key);
    }

    public static String fakeSystemProperty(String key) {
        if (key == null) {
            return null;
        }
        String fake = fakeOperatorProperty(key);
        if (fake != null) {
            return fake;
        }
        fake = fakePatch126Property(key);
        if (fake != null) {
            return fake;
        }
        fake = fakeIdentityProperty(key);
        if (fake != null) {
            return fake;
        }
        // Patch 151: identity prefixes deny-by-default —
        // unknown key under them answers empty, never real.
        // Functional version/type/tags exempt (resolver
        // normally answers them anyway).
        if (isDenyListedProperty(key)) {
            return "";
        }
        return null;
    }

    /**
     * The fake value for one ro.* identity key, or null to pass
     * through to the real value. Values come from
     * VirtualUserSettings' effective* getters (Patch 24 data
     * slice): the profile value when set, otherwise the per-user
     * derived table value — never the phone's real value, never
     * null. The null guard below is defensive only (the getters
     * never return null); if one ever did, "" is returned instead
     * of the real value. Cheap string-equals on the key first:
     * SystemProperties.get() is called often, and only these
     * fifteen keys are ever faked here.
     */
    private static String fakeIdentityProperty(String key) {
        // Patch 116: cheap prefix gate. Every key answered below
        // starts with "ro." (lcd_density, the fifteen identity
        // keys, and every Patch 110 key), so any other key —
        // persist.*, debug.*, vendor.* etc., the bulk of
        // framework reads — returns null here exactly as the
        // equals chain below returned null for it, without
        // walking the chain. Null key: same null as before.
        if (key == null || !key.startsWith("ro.")) {
            return null;
        }
        if ("ro.sf.lcd_density".equals(key)) {
            // Patch 111 item 4: only when a screen preset is set
            // (effectiveScreenDensityDpi non-null = preset set,
            // model panel wins — Patch 110 rule), matching the
            // density every display path reports. No preset =
            // null = pass through to the real value (the user's
            // System-default opt-out), never "".
            Integer dpi = VirtualUserSettings.effectiveScreenDensityDpi();
            return dpi == null ? null : String.valueOf(dpi.intValue());
        }
        String fake;
        if ("ro.product.model".equals(key)) {
            fake = VirtualUserSettings.effectiveModel();
        } else if ("ro.product.brand".equals(key)) {
            fake = VirtualUserSettings.effectiveBrand();
        } else if ("ro.product.device".equals(key)) {
            fake = VirtualUserSettings.effectiveDevice();
        } else if ("ro.product.manufacturer".equals(key)) {
            fake = VirtualUserSettings.effectiveManufacturer();
        } else if ("ro.build.fingerprint".equals(key)) {
            fake = VirtualUserSettings.effectiveFingerprint();
        } else if ("ro.serialno".equals(key)) {
            fake = VirtualUserSettings.effectiveSerial();
        } else if ("ro.build.id".equals(key)) {
            fake = VirtualUserSettings.effectiveBuildId();
        } else if ("ro.product.name".equals(key)) {
            fake = VirtualUserSettings.effectiveProductName();
        } else if ("ro.build.version.release".equals(key)) {
            // Patch 60: the profile Android version (same source as
            // Build.VERSION.RELEASE and the fake build.prop).
            fake = VirtualUserSettings.effectiveAndroidVersion();
        } else if ("ro.build.version.sdk".equals(key)) {
            // Patch 60: the profile SDK int (same source as
            // Build.VERSION.SDK_INT and the fake build.prop).
            Integer sdk = VirtualUserSettings.effectiveSdkInt();
            fake = sdk == null ? null : String.valueOf(sdk.intValue());
        } else if ("ro.build.version.incremental".equals(key)) {
            // Patch 60: same source as the fake build.prop.
            fake = VirtualUserSettings.effectiveIncremental();
        } else if ("ro.build.tags".equals(key)) {
            // Patch 60: parsed from the effective fingerprint's
            // ":type/tags" tail ("release-keys" fallback).
            fake = VirtualUserSettings.effectiveBuildTags();
        } else if ("ro.build.type".equals(key)) {
            // Patch 60: parsed from the effective fingerprint's
            // ":type/tags" tail ("user" fallback).
            fake = VirtualUserSettings.effectiveBuildType();
        } else if ("ro.hardware".equals(key)) {
            // Patch 60: Build.HARDWARE for the effective model
            // (table column 2); null for a model with no table row.
            fake = VirtualUserSettings.effectiveHardware();
        } else if ("ro.boot.serialno".equals(key)) {
            // Patch 60: the same fake serial as ro.serialno.
            fake = VirtualUserSettings.effectiveSerial();
        } else if (isPatch110PropertyKey(key)) {
            // Patch 110 item 6: partition/SoC/board/bootloader/
            // security-patch keys, all from the same effective*
            // sources as Build.* so no channel can contradict
            // another. Null (unknown model) becomes "" below,
            // never the real value.
            fake = patch110PropertyValue(key);
        } else {
            return null;
        }
        return fake == null ? "" : fake;
    }

    /** Value for one Patch 110 property key (see isPatch110PropertyKey). */
    private static String patch110PropertyValue(String key) {
        // Exact keys whose suffix would misroute below
        // (ro.soc.model ends with ".model" but is the SoC, not the
        // phone model; ro.soc.manufacturer likewise).
        if ("ro.soc.model".equals(key)) {
            return VirtualUserSettings.effectiveSocModel();
        }
        if ("ro.soc.manufacturer".equals(key)) {
            return VirtualUserSettings.effectiveSocManufacturer();
        }
        // Patch 125: attestation suffix resolves before the
        // plain field suffix checks below, because a key such
        // as ro.product.model_for_attestation does not end with
        // the plain suffix and would otherwise fall through to
        // the real value. The field part maps to the same
        // profile getter as the plain key.
        if (key.endsWith("_for_attestation")) {
            String base = key.substring(0,
                    key.length() - "_for_attestation".length());
            if (base.endsWith(".model")) {
                return VirtualUserSettings.effectiveModel();
            }
            if (base.endsWith(".brand")) {
                return VirtualUserSettings.effectiveBrand();
            }
            if (base.endsWith(".device")) {
                return VirtualUserSettings.effectiveDevice();
            }
            if (base.endsWith(".manufacturer")) {
                return VirtualUserSettings.effectiveManufacturer();
            }
            if (base.endsWith(".name")) {
                return VirtualUserSettings.effectiveProductName();
            }
            return null;
        }
        if ("ro.build.product".equals(key)) {
            return VirtualUserSettings.effectiveProductName();
        }
        // Partition product identity by field suffix.
        if (key.endsWith(".model")) {
            return VirtualUserSettings.effectiveModel();
        }
        if (key.endsWith(".brand")) {
            return VirtualUserSettings.effectiveBrand();
        }
        if (key.endsWith(".device")) {
            return VirtualUserSettings.effectiveDevice();
        }
        if (key.endsWith(".manufacturer")) {
            return VirtualUserSettings.effectiveManufacturer();
        }
        if (key.endsWith(".name")) {
            return VirtualUserSettings.effectiveProductName();
        }
        if (key.endsWith(".build.fingerprint")) {
            return VirtualUserSettings.effectiveFingerprint();
        }
        if (key.endsWith(".build.version.release")) {
            return VirtualUserSettings.effectiveAndroidVersion();
        }
        if (key.endsWith(".build.version.sdk")) {
            Integer sdk = VirtualUserSettings.effectiveSdkInt();
            return sdk == null ? null : String.valueOf(sdk.intValue());
        }
        if (key.endsWith(".build.version.incremental")) {
            return VirtualUserSettings.effectiveIncremental();
        }
        if (key.endsWith(".build.security_patch")
                || "ro.build.version.security_patch".equals(key)) {
            return VirtualUserSettings.effectiveSecurityPatch();
        }
        if (key.endsWith(".build.id")) {
            return VirtualUserSettings.effectiveBuildId();
        }
        if (key.endsWith(".build.tags")) {
            return VirtualUserSettings.effectiveBuildTags();
        }
        if (key.endsWith(".build.type")) {
            return VirtualUserSettings.effectiveBuildType();
        }
        if ("ro.board.platform".equals(key)
                || "ro.product.board".equals(key)) {
            return VirtualUserSettings.effectiveBoard();
        }
        if ("ro.bootloader".equals(key)) {
            return VirtualUserSettings.effectiveBootloader();
        }
        if ("ro.boot.hardware".equals(key)) {
            return VirtualUserSettings.effectiveHardware();
        }
        if ("ro.build.version.base_os".equals(key)) {
            return VirtualUserSettings.effectiveBaseOs();
        }
        if ("ro.build.version.codename".equals(key)
                || "ro.build.version.all_codenames".equals(key)) {
            return "REL";
        }
        if ("ro.build.version.release_or_codename".equals(key)) {
            // Patch 111 item 4: on a REL build this equals the
            // release (e.g. "14"), same source as
            // ro.build.version.release.
            return VirtualUserSettings.effectiveAndroidVersion();
        }
        if ("ro.build.display.id".equals(key)) {
            return VirtualUserSettings.effectiveDisplay();
        }
        if ("ro.build.description".equals(key)) {
            // "<product>-user <release> <buildId> <incremental> release-keys"
            String product = VirtualUserSettings.effectiveProductName();
            String release = VirtualUserSettings.effectiveAndroidVersion();
            String incremental = VirtualUserSettings.effectiveIncremental();
            if (product == null || release == null || incremental == null) {
                return null;
            }
            return product + "-user " + release + " "
                    + VirtualUserSettings.effectiveBuildId() + " "
                    + incremental + " release-keys";
        }
        if ("ro.build.flavor".equals(key)) {
            String product = VirtualUserSettings.effectiveProductName();
            return product == null ? null : product + "-user";
        }
        if ("ro.build.date.utc".equals(key)) {
            Long time = VirtualUserSettings.effectiveBuildTime();
            return time == null ? null
                    : String.valueOf(time.longValue() / 1000L);
        }
        if ("ro.product.cpu.abi".equals(key)) {
            return "arm64-v8a";
        }
        if ("ro.product.cpu.abilist".equals(key)) {
            return "arm64-v8a,armeabi-v7a,armeabi";
        }
        if ("ro.product.cpu.abilist32".equals(key)) {
            return "armeabi-v7a,armeabi";
        }
        if ("ro.product.cpu.abilist64".equals(key)) {
            return "arm64-v8a";
        }
        return null;
    }

    /**
     * One of the six gsm.* operator keys this hook answers, or false
     * for every other system-property key (which must never record).
     */
    private static boolean isOperatorPropertyKey(String key) {
        return "gsm.operator.numeric".equals(key)
                || "gsm.sim.operator.numeric".equals(key)
                || "gsm.operator.alpha".equals(key)
                || "gsm.sim.operator.alpha".equals(key)
                || "gsm.operator.iso-country".equals(key)
                || "gsm.sim.operator.iso-country".equals(key);
    }

    /**
     * The fake value for one system-property key, or null to pass
     * through to the real value. Cheap string-equals on the key
     * first: SystemProperties.get() is called often, and only
     * these six keys are ever faked here (the fifteen ro.* identity
     * keys are answered by fakeIdentityProperty, called next by
     * the hook when this returns null).
     *
     * Operator rule (Patch 22): a key NEVER passes through to the
     * real value — numeric keys get the effective operator code
     * (per-user derived when no profile exists), alpha keys get the
     * profile carrier name (or "" when none derives), and
     * iso-country keys get the profile country lower-cased (or ""
     * when none is set). Non-operator keys still return null here
     * (the caller passes those through untouched).
     */
    private static String fakeOperatorProperty(String key) {
        // Patch 116: cheap prefix gate, same rule as
        // fakeIdentityProperty — all six operator keys start
        // with "gsm.", every other key returned null below.
        if (key == null || !key.startsWith("gsm.")) {
            return null;
        }
        boolean numeric = "gsm.operator.numeric".equals(key)
                || "gsm.sim.operator.numeric".equals(key);
        boolean alpha = "gsm.operator.alpha".equals(key)
                || "gsm.sim.operator.alpha".equals(key);
        boolean country = "gsm.operator.iso-country".equals(key)
                || "gsm.sim.operator.iso-country".equals(key);
        if (!numeric && !alpha && !country) {
            return null;
        }
        // Patch 22: no early return for "no profile" — the numeric
        // key derives per-user from the IMSI and alpha / country keys
        // answer "" instead of the real carrier / country.
        if (alpha) {
            // Patch 22: the carrier name for the selected country;
            // "" as before when no country / no name derives.
            String name = VirtualUserSettings.operatorAlphaName();
            return name == null ? "" : name;
        }
        String countryCode = VirtualUserSettings.getCountryCode();
        if (country) {
            if (countryCode == null || countryCode.isEmpty()) {
                return "";
            }
            return countryCode.toLowerCase(Locale.US);
        }
        // numeric: the effective operator code — never null with a
        // profile per the shared contract, but "" (never the real
        // operator) if the helper ever returns null.
        String operatorCode = VirtualUserSettings.effectiveOperatorCode(
                countryCode, VirtualUserSettings.getImsi());
        return operatorCode == null ? "" : operatorCode;
    }

    /**
     * /sys paths that expose the hardware serial (Audit 8 §1:
     * "/sys/devices/.../serial"). The usb iSerial node and the
     * two soc serial_number nodes are the standard ones apps and
     * fingerprint libraries read; the devicetree serial-number
     * node exists on some devices. Each path is only redirected
     * when it actually exists on this phone (see
     * redirectSysSerial) — a redirect would otherwise conjure a
     * file the real phone does not have, which is itself a
     * fingerprint.
     */
    private static final String[] SYS_SERIAL_PATHS = {
            "/sys/class/android_usb/android0/iSerial",
            "/sys/devices/soc0/serial_number",
            "/sys/devices/system/soc/soc0/serial_number",
            "/sys/firmware/devicetree/base/serial-number"
    };

    /**
     * Fake files for the identity /proc and /sys paths Audit 8 §1
     * named (Patch 24): /proc/cpuinfo, /proc/version and the /sys
     * serial files. Same mechanism as BlackBoxLoader's /proc/net
     * tables (Patch 21): write a fake file under the virtual
     * user's own dir (BEnvironment.getUserDir) and point the real
     * path at it with IOCore.addRedirect, so a native open/read
     * of the path (through the GOT-hooked libc calls) sees the
     * fake. Contents are per-user fakes from VirtualUserSettings'
     * effective* getters, never real values.
     *
     * MUST run after applyUserProfile (i.e. after
     * onBeforeCreateApplication, where it is called from): the
     * contents are read from the effective* getters, which are
     * only populated once the profile is applied — read any
     * earlier and every user would get user-0's derived values.
     * It runs before makeApplication, so no clone code (including
     * native libs loaded from static initialisers) can read the
     * real files first. Best effort: any failure leaves that path
     * unredirected (real) and records an ERROR line; the clone
     * still starts. The .kt side (BlackBoxLoader) must NOT also
     * redirect these paths: IOCore.addRedirect is first-wins, so
     * a second redirect for the same path would silently no-op.
     */
    // Patch 129: early-installed subset flags. Set only when
    // the early install actually registered the redirect for
    // this user; the late fakeProcIdentityFiles then skips
    // exactly that subset (IOCore.addRedirect is first-wins,
    // and re-reading /proc/cpuinfo late would read the fake
    // file back). A failed or gated-out early install leaves
    // the flags false and the late path installs as before.
    private static volatile boolean sEarlyCpuinfoInstalled = false;
    private static volatile boolean sEarlyCpuFreqInstalled = false;
    private static volatile int sEarlyCpuUserId = -1;

    /**
     * Patch 129 early install: /proc/cpuinfo plus the cpufreq
     * files only, called right after IOCore.enableRedirect in
     * handleBindApplication. Runs only when the Patch 127
     * snapshot seeded the holder for this same user, so the
     * effective getters answer the profile values the late
     * install would serve; content generation and values are
     * the shared redirect methods below, unchanged. Any other
     * state (no snapshot, corrupt snapshot, holder for another
     * user) installs nothing here, marks the fallback REAL,
     * and the late fakeProcIdentityFiles path runs exactly as
     * before. Never throws into bind.
     */
    private void installEarlyCpuIdentityFiles() {
        int userId = getUserId();
        try {
            if (!VirtualUserSettings.isSnapshotSeeded()) {
                Patch129Marker.mark("EarlyCpu.fallback", "REAL",
                        "early=false snapshot not seeded user="
                                + userId + " late path stands");
                return;
            }
            if (VirtualUserSettings.getCurrentUserId() != userId) {
                Patch129Marker.mark("EarlyCpu.fallback", "REAL",
                        "early=false holder user="
                                + VirtualUserSettings.getCurrentUserId()
                                + " requested user=" + userId
                                + " late path stands");
                return;
            }
            sEarlyCpuUserId = userId;
            try {
                if (redirectProcCpuinfo(userId, true)) {
                    sEarlyCpuinfoInstalled = true;
                    Patch129Marker.mark("EarlyCpuinfo.served",
                            "PROFILE",
                            "early=true user=" + userId
                                    + " file=/proc/cpuinfo");
                } else {
                    Patch129Marker.mark("EarlyCpuinfo.fallback",
                            "REAL",
                            "early=true user=" + userId
                                    + " cpuinfo unreadable"
                                    + " late path stands");
                }
            } catch (Throwable e) {
                Slog.e(TAG, "early fake /proc/cpuinfo failed", e);
                Patch129Marker.mark("EarlyCpuinfo.fallback", "REAL",
                        "early=true user=" + userId + " "
                                + e.getClass().getSimpleName()
                                + " late path stands");
            }
            try {
                int files = redirectCpuFreqFiles(userId, true, false);
                if (files > 0) {
                    sEarlyCpuFreqInstalled = true;
                    Patch129Marker.mark("EarlyCpufreq.served",
                            "PROFILE",
                            "early=true user=" + userId
                                    + " files=" + files);
                } else {
                    Patch129Marker.mark("EarlyCpufreq.fallback",
                            "REAL",
                            "early=true user=" + userId
                                    + " files=0 late path stands");
                }
            } catch (Throwable e) {
                Slog.e(TAG, "early fake cpufreq files failed", e);
                Patch129Marker.mark("EarlyCpufreq.fallback", "REAL",
                        "early=true user=" + userId + " "
                                + e.getClass().getSimpleName()
                                + " late path stands");
            }
        } catch (Throwable e) {
            Patch129Marker.mark("EarlyCpu.fallback", "REAL",
                    "early=false user=" + userId + " "
                            + e.getClass().getSimpleName()
                            + " late path stands");
        } finally {
            // Audit fix: early notes must not contaminate the
            // next outer site (storage/Widevine/...); the late
            // fakeProcIdentityFiles re-notes what still skips.
            mInnerHookFailures.clear();
        }
    }

    private void fakeProcIdentityFiles() {
        // Step 5: drop any notes the early install left; the
        // late path below re-notes whatever still skips.
        mInnerHookFailures.clear();
        int userId = getUserId();
        // Patch 129: skip the subset the early install already
        // registered for this user (addRedirect first-wins).
        boolean earlyCpuinfo = sEarlyCpuinfoInstalled
                && sEarlyCpuUserId == userId;
        boolean earlyCpuFreq = sEarlyCpuFreqInstalled
                && sEarlyCpuUserId == userId;
        if (earlyCpuinfo) {
            Patch129Marker.mark("Cpuinfo.lateSkipped", "BY_DESIGN",
                    "early=true user=" + userId
                            + " already installed early");
        } else try {
            redirectProcCpuinfo(userId, false);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /proc/cpuinfo failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/proc/cpuinfo)", "ERROR", "install failed: " + e); noteInnerHookFailure("/proc/cpuinfo", e);
        }
        try {
            redirectProcVersion(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /proc/version failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/proc/version)", "ERROR", "install failed: " + e); noteInnerHookFailure("/proc/version", e);
        }
        // Patch 53: the remaining real/empty file surfaces from the
        // second-phone export — /proc/meminfo, /proc/net/tcp,
        // /system/build.prop and the /sys CPU freq + topology files.
        // Same fail-open shape as above: each method installs its
        // own redirect or records why it skipped, and a throw here
        // only costs that file, never the clone start.
        try {
            redirectProcMeminfo(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /proc/meminfo failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/proc/meminfo)", "ERROR", "install failed: " + e); noteInnerHookFailure("/proc/meminfo", e);
        }
        try {
            redirectProcNetTcp(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /proc/net/tcp failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/proc/net/tcp)", "ERROR", "install failed: " + e); noteInnerHookFailure("/proc/net/tcp", e);
        }
        try {
            redirectSystemBuildProp(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /system/build.prop failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/system/build.prop)", "ERROR", "install failed: " + e); noteInnerHookFailure("/system/build.prop", e);
        }
        try {
            // Patch 129: cpufreqOnly=false late; when the early
            // install registered the cpufreq subset, this call
            // installs only topology and the global files.
            redirectCpuFreqFiles(userId, false, earlyCpuFreq);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /sys CPU freq files failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/sys/devices/system/cpu/cpu*/cpufreq/*)", "ERROR", "install failed: " + e); noteInnerHookFailure("cpufreq files", e);
        }
        // Patch 126 items 1.15 and 1.16: partition build.prop
        // files and the kernel command line.
        try {
            redirectPartitionBuildProps(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake partition build.prop failed", e);
            Patch126Marker.mark("BuildProp.fallback", "REAL",
                    e.getClass().getSimpleName());
            noteInnerHookFailure("partition build.prop", e);
        }
        try {
            redirectProcCmdline(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /proc/cmdline failed", e);
            Patch126Marker.mark("Cmdline.fallback", "REAL",
                    e.getClass().getSimpleName());
            noteInnerHookFailure("/proc/cmdline", e);
        }
        // Patch 165 (compatibility audit): known-readable
        // /proc/sys keys and own-process /proc/self files.
        // Diagnostics proof: fopen /proc/sys/vm/max_map_count
        // -> ENOENT, /proc/self/statm and /proc/<pid>/status
        // sunk (access/fopen only "worked" via a created sink).
        // On a real phone all of these exist and are readable
        // by the owning app, so ENOENT breaks legitimate
        // readers (Chromium/V8/Dart memory sizing, process
        // state checks). Unknown /proc/sys keys still sink to
        // ENOENT; no arbitrary values are invented.
        try {
            redirectProcCompatFiles(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake proc compat files failed", e);
            HookAudit.recordPine(
                    "IOCore.addRedirect(/proc/sys+self)",
                    "ERROR", "install failed: " + e);
            noteInnerHookFailure("/proc/sys+self", e);
        }
        for (String sysPath : SYS_SERIAL_PATHS) {
            try {
                redirectSysSerial(userId, sysPath);
            } catch (Throwable e) {
                Slog.e(TAG, "fake " + sysPath + " failed", e);
                HookAudit.recordPine("IOCore.addRedirect(" + sysPath + ")", "ERROR", "install failed: " + e); noteInnerHookFailure(sysPath, e);
            }
        }
    }

    /**
     * Patch 165: /proc/sys known keys + own-process files.
     * Values are profile-consistent where the profile has a
     * value (kernel osrelease = effectiveKernelVersion, the
     * same token /proc/version serves; statm/status memory
     * from effectiveTotalRamMB, the same total /proc/meminfo
     * serves; uid = fake buid; pid = Process.myPid(), which
     * is what the app itself sees). max_map_count is the
     * Linux/Android default 65530 -- a kernel tuning value,
     * not a device identity, and the value Chromium-class
     * readers expect. Content is static per clone start
     * (like meminfo's fractions): existence, shape and
     * cross-file consistency are correct; live variation is
     * not claimed. Write attempts still land on the fake
     * file in the user dir, never on real /proc/sys.
     */
    private void redirectProcCompatFiles(int userId)
            throws Throwable {
        File userDir = BEnvironment.getUserDir(userId);
        File maxMap = new File(userDir,
                "fake_proc_sys_max_map_count");
        writeFakeFile(maxMap, "65530\n");
        IOCore.get().addRedirect("/proc/sys/vm/max_map_count",
                maxMap.getAbsolutePath());
        String kernel = VirtualUserSettings
                .effectiveKernelVersion();
        if (kernel != null && !kernel.isEmpty()) {
            File osrelease = new File(userDir,
                    "fake_proc_sys_osrelease");
            writeFakeFile(osrelease, kernel + "\n");
            IOCore.get().addRedirect(
                    "/proc/sys/kernel/osrelease",
                    osrelease.getAbsolutePath());
        }
        int totalMB = VirtualUserSettings
                .effectiveTotalRamMB();
        if (totalMB <= 0) {
            totalMB = 6144;
        }
        long totalPages = (long) totalMB * 256L;
        long residentPages = Math.min(totalPages / 8L,
                65536L);
        long sharedPages = residentPages / 4L;
        String statm = totalPages + " " + residentPages + " "
                + sharedPages + " 0 0 " + residentPages
                + " 0\n";
        int pid = android.os.Process.myPid();
        int uid = getBUid();
        String comm = getAppProcessName();
        if (comm == null || comm.isEmpty()) {
            comm = getAppPackageName();
        }
        if (comm == null || comm.isEmpty()) {
            comm = "app";
        }
        // Kernel comm is truncated to 15 visible chars.
        String comm15 = comm.length() > 15
                ? comm.substring(0, 15) : comm;
        int threads = Math.max(1, Thread.activeCount());
        String status = "Name:\t" + comm15 + "\n"
                + "Umask:\t0077\n"
                + "State:\tS (sleeping)\n"
                + "Tgid:\t" + pid + "\n"
                + "Ngid:\t0\n"
                + "Pid:\t" + pid + "\n"
                + "PPid:\t1\n"
                + "TracerPid:\t0\n"
                + "Uid:\t" + uid + "\t" + uid + "\t" + uid
                + "\t" + uid + "\n"
                + "Gid:\t" + uid + "\t" + uid + "\t" + uid
                + "\t" + uid + "\n"
                + "FDSize:\t256\n"
                + "Groups:\t\n"
                + "VmSize:\t" + (totalPages * 4L) + " kB\n"
                + "VmRSS:\t" + (residentPages * 4L) + " kB\n"
                + "Threads:\t" + threads + "\n"
                + "SigQ:\t0/25624\n"
                + "CapInh:\t0000000000000000\n"
                + "CapPrm:\t0000000000000000\n"
                + "CapEff:\t0000000000000000\n"
                + "CapBnd:\t00000000ffffffff\n"
                + "NoNewPrivs:\t0\n"
                + "Seccomp:\t2\n"
                + "Cpus_allowed_list:\t0-"
                + Math.max(0, Runtime.getRuntime()
                        .availableProcessors() - 1) + "\n";
        // /proc/<pid>/stat: 52 fields; parsers read pid, comm,
        // state, ppid, utime/stime, num_threads, starttime,
        // vsize, rss. Zeros for times are a fresh-process
        // shape, consistent with a just-started clone.
        StringBuilder stat = new StringBuilder();
        stat.append(pid).append(" (").append(comm15)
                .append(") S 1 ").append(pid).append(' ')
                .append(pid).append(" 0 -1 4194304 0 0 0 0 0 0 0 0")
                .append(" 20 0 ").append(threads)
                .append(" 0 0 ").append(totalPages * 4096L)
                .append(' ').append(residentPages);
        for (int i = 0; i < 28; i++) {
            stat.append(" 0");
        }
        stat.append("\n");
        String[][] files = {
                {"fake_proc_self_statm", statm, "statm"},
                {"fake_proc_self_status", status, "status"},
                {"fake_proc_self_stat", stat.toString(), "stat"},
        };
        for (String[] f : files) {
            File fakeFile = new File(userDir, f[0]);
            writeFakeFile(fakeFile, f[1]);
            IOCore.get().addRedirect("/proc/self/" + f[2],
                    fakeFile.getAbsolutePath());
            IOCore.get().addRedirect("/proc/" + pid + "/" + f[2],
                    fakeFile.getAbsolutePath());
        }
        HookAudit.recordPine(
                "IOCore.addRedirect(/proc/sys+self)", "PROFILE",
                "max_map_count=65530 osrelease="
                        + (kernel == null || kernel.isEmpty()
                                ? "skipped" : kernel)
                        + " statm/status/stat pid=" + pid);
    }

    /**
     * Patch 126 item 1.15: the partition build.prop files
     * beside /system/build.prop. Only a partition file that
     * exists on this phone is redirected, never conjured.
     * Content is the profile build.prop plus the partition
     * keys, all from the same effective getters the property
     * resolver answers, so file and property channels agree.
     */
    private void redirectPartitionBuildProps(int userId)
            throws Throwable {
        String fingerprint =
                VirtualUserSettings.effectiveFingerprint();
        if (fingerprint == null || fingerprint.isEmpty()) {
            Patch126Marker.mark("BuildProp.fallback", "REAL",
                    "no fingerprint"); noteInnerSkip("partition build.prop", "no fingerprint");
            return;
        }
        String[][] partitions = {
                {"/vendor/build.prop", "vendor"},
                {"/odm/build.prop", "odm"},
                {"/product/build.prop", "product"},
                {"/system_ext/build.prop", "system_ext"},
                {"/system/product/build.prop", "product"},
                {"/default.prop", "system"},
                {"/vendor/default.prop", "vendor"},
        };
        int installed = 0;
        for (String[] entry : partitions) {
            String realPath = entry[0];
            String partition = entry[1];
            try {
                if (!new File(realPath).exists()) {
                    continue;
                }
                StringBuilder out = new StringBuilder(
                        buildPropContent());
                appendBuildProp(out,
                        "ro.product." + partition + ".model",
                        VirtualUserSettings.effectiveModel());
                appendBuildProp(out,
                        "ro.product." + partition + ".brand",
                        VirtualUserSettings.effectiveBrand());
                appendBuildProp(out,
                        "ro.product." + partition + ".device",
                        VirtualUserSettings.effectiveDevice());
                appendBuildProp(out,
                        "ro.product." + partition
                                + ".manufacturer",
                        VirtualUserSettings
                                .effectiveManufacturer());
                appendBuildProp(out,
                        "ro.product." + partition + ".name",
                        VirtualUserSettings.effectiveProductName());
                appendBuildProp(out,
                        "ro." + partition + ".build.fingerprint",
                        fingerprint);
                appendBuildProp(out,
                        "ro." + partition + ".build.id",
                        VirtualUserSettings.effectiveBuildId());
                appendBuildProp(out,
                        "ro." + partition
                                + ".build.version.release",
                        VirtualUserSettings
                                .effectiveAndroidVersion());
                appendBuildProp(out,
                        "ro." + partition
                                + ".build.version.incremental",
                        VirtualUserSettings.effectiveIncremental());
                appendBuildProp(out,
                        "ro." + partition + ".build.tags",
                        VirtualUserSettings.effectiveBuildTags());
                appendBuildProp(out,
                        "ro." + partition + ".build.type",
                        VirtualUserSettings.effectiveBuildType());
                String name = "fake" + realPath.replace('/', '_');
                File fakeFile = new File(
                        BEnvironment.getUserDir(userId), name);
                writeFakeFile(fakeFile, out.toString());
                IOCore.get().addRedirect(realPath,
                        fakeFile.getAbsolutePath());
                installed++;
            } catch (Throwable ignored) {
                // One partition failure costs that file only.
            }
        }
        if (installed > 0) {
            Patch126Marker.mark("BuildProp.partition", "PROFILE",
                    "files=" + installed);
        } else {
            Patch126Marker.mark("BuildProp.fallback", "REAL",
                    "no partition build.prop exists");
        }
    }

    /**
     * Patch 126 item 1.16: /proc/cmdline carries the real
     * serial, bootloader and hardware in its androidboot
     * tokens. The real file is read before any redirect
     * exists for it, identity token values are replaced with
     * the profile values, SKU tokens are dropped, and every
     * other token stays verbatim. Patch 140: unreadable
     * installs a synthetic profile-only cmdline redirect
     * instead of leaving the channel to the denial.
     */
    private void redirectProcCmdline(int userId) throws Throwable {
        String real = readSmallFile(new File("/proc/cmdline"));
        if (real == null || real.trim().isEmpty()) {
            // Patch 140: /proc/cmdline is unreadable to apps on
            // modern Android (SELinux; phone proof 2026-12-30,
            // Android 15). Guest code runs with the same
            // credentials, so it cannot read the real file
            // either -- but instead of leaving the channel to
            // that denial (and failing the gate as an inner
            // skip), install a synthetic redirect carrying
            // only profile tokens. The channel is then closed
            // by construction, readable or not.
            StringBuilder synth = new StringBuilder();
            String synthSerial = VirtualUserSettings.effectiveSerial();
            String synthBootloader =
                    VirtualUserSettings.effectiveBootloader();
            String synthHardware =
                    VirtualUserSettings.effectiveHardware();
            if (synthSerial != null && !synthSerial.isEmpty()) {
                synth.append("androidboot.serialno=")
                        .append(synthSerial).append(' ');
            }
            if (synthBootloader != null && !synthBootloader.isEmpty()) {
                synth.append("androidboot.bootloader=")
                        .append(synthBootloader).append(' ');
            }
            if (synthHardware != null && !synthHardware.isEmpty()) {
                synth.append("androidboot.hardware=")
                        .append(synthHardware).append(' ');
            }
            synth.append('\n');
            File synthFile = new File(BEnvironment.getUserDir(userId),
                    "fake_proc_cmdline");
            writeFakeFile(synthFile, synth.toString());
            IOCore.get().addRedirect("/proc/cmdline",
                    synthFile.getAbsolutePath());
            Patch126Marker.mark("Cmdline.synthetic", "PROFILE",
                    "real unreadable; synthetic profile cmdline installed");
            return;
        }
        String serial = VirtualUserSettings.effectiveSerial();
        String bootloader =
                VirtualUserSettings.effectiveBootloader();
        String hardware = VirtualUserSettings.effectiveHardware();
        StringBuilder out = new StringBuilder(real.length());
        int scrubbed = 0;
        for (String token : real.trim().split("\\s+")) {
            if (token.isEmpty()) {
                continue;
            }
            String lower = token.toLowerCase(Locale.US);
            if (lower.contains("sku")) {
                scrubbed++;
                continue;
            }
            if ((lower.startsWith("androidboot.serialno=")
                    || lower.startsWith("serialno="))
                    && serial != null) {
                token = token.substring(0,
                        token.indexOf('=') + 1) + serial;
                scrubbed++;
            } else if (lower.startsWith("androidboot.bootloader=")
                    && bootloader != null) {
                token = token.substring(0,
                        token.indexOf('=') + 1) + bootloader;
                scrubbed++;
            } else if (lower.startsWith("androidboot.hardware=")
                    && hardware != null) {
                token = token.substring(0,
                        token.indexOf('=') + 1) + hardware;
                scrubbed++;
            }
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(token);
        }
        out.append('\n');
        File fakeFile = new File(BEnvironment.getUserDir(userId),
                "fake_proc_cmdline");
        writeFakeFile(fakeFile, out.toString());
        IOCore.get().addRedirect("/proc/cmdline",
                fakeFile.getAbsolutePath());
        if (scrubbed > 0) {
            Patch126Marker.mark("Cmdline.scrubbed", "PROFILE",
                    "tokens=" + scrubbed);
        } else {
            // Nothing was scrubbed: the redirect serves a
            // verbatim copy of the real cmdline, and the
            // marker says REAL instead of claiming PROFILE.
            Patch126Marker.mark("Cmdline.fallback", "REAL",
                    "tokens=0 verbatim copy");
        }
    }

    /**
     * /proc/cpuinfo: read the real file and rewrite only the
     * identity lines — Hardware (fake manufacturer + model),
     * Serial (the per-user fake serial) and Revision (4 hex chars
     * from the fake serial) — keeping every other line verbatim,
     * above all Features / CPU implementer / part / architecture:
     * native code uses those to pick NEON/crypto paths, so a
     * fully synthetic cpuinfo could misdetect the CPU and crash
     * or slow the app. If the real file cannot be read, no
     * redirect is installed (a wrong cpuinfo is worse than the
     * real one). Patch 60: Java IO does NOT bypass the native GOT
     * hooks — OsStub rewrites libcore Os path args through
     * IOCore.redirectPath(), so Java IO goes through the same
     * rule table as native. This read sees the real file only
     * because of install order: no rule matching /proc/cpuinfo
     * exists yet when this runs.
     */
    private boolean redirectProcCpuinfo(int userId, boolean early) throws Throwable {
        String real = readSmallFile(new File("/proc/cpuinfo"));
        if (real == null || real.isEmpty()) {
            // Patch 39: never return silently — Diagnostics must be
            // able to tell "redirect skipped" from "redirect installed".
            // BY_DESIGN is the file's existing skip source (see the
            // Xposed.Scope.skip line): the phone genuinely has no
            // readable cpuinfo, so conjuring a fake would be worse.
            HookAudit.recordPine("IOCore.addRedirect(/proc/cpuinfo)", "REAL",
                    "real /proc/cpuinfo unreadable or empty — no redirect installed"
                            + (early ? " early=true" : "")); noteInnerSkip("/proc/cpuinfo", "real unreadable or empty");
            return false;
        }
        String hardware = VirtualUserSettings.effectiveManufacturer()
                + " " + VirtualUserSettings.effectiveModel();
        String serial = VirtualUserSettings.effectiveSerial();
        if (serial == null) {
            serial = "";
        }
        String revision = serial.length() >= 4 ? serial.substring(0, 4) : "0000";
        StringBuilder out = new StringBuilder(real.length() + 64);
        for (String line : real.split("\n", -1)) {
            if (line.startsWith("Hardware")) {
                out.append("Hardware\t: ").append(hardware);
            } else if (line.startsWith("Serial")) {
                out.append("Serial\t\t: ").append(serial);
            } else if (line.startsWith("Revision")) {
                out.append("Revision\t: ").append(revision);
            } else {
                out.append(line);
            }
            out.append('\n');
        }
        File fakeFile = new File(BEnvironment.getUserDir(userId), "fake_proc_cpuinfo");
        writeFakeFile(fakeFile, out.toString());
        IOCore.get().addRedirect("/proc/cpuinfo", fakeFile.getAbsolutePath());
        HookAudit.recordPine("IOCore.addRedirect(/proc/cpuinfo)", "PROFILE",
                "Hardware=" + hardware + (early ? " early=true" : ""));
        return true;
    }

    /**
     * /proc/version: keep the real kernel version token (it is the
     * same for every phone of the same model/build, and native code
     * checks it for feature support), but replace the builder
     * identity after it — the "(user@host)" build string and the
     * build date — with neutral constants. If the real file cannot
     * be read or parsed, no redirect is installed.
     */
    private void redirectProcVersion(int userId) throws Throwable {
        String real = readSmallFile(new File("/proc/version"));
        if (real == null || real.isEmpty()) {
            // Patch 53: the second-phone export showed the real
            // file EACCES in the clone process, so the old rule
            // ("no redirect when unreadable") left the denial in
            // place — the denial itself is a detectable
            // inconsistency, since the file is world-readable on a
            // real phone. Fall back to the per-model kernel from
            // the CPU table instead of skipping; only when the
            // model has no table row is there nothing to serve
            // and the old skip stands (fail-open — the denial
            // remains, the clone still starts).
            String kernel = VirtualUserSettings.effectiveKernelVersion();
            if (kernel == null || kernel.isEmpty()) {
                // Patch 39: record the skip (see redirectProcCpuinfo).
                HookAudit.recordPine("IOCore.addRedirect(/proc/version)", "REAL",
                        "real /proc/version unreadable and no kernel for this model — no redirect installed"); noteInnerSkip("/proc/version", "unreadable, no kernel");
                return;
            }
            String fake = "Linux version " + kernel
                    + " (builder@buildhost) #1 SMP PREEMPT\n";
            File fakeFile = new File(BEnvironment.getUserDir(userId), "fake_proc_version");
            writeFakeFile(fakeFile, fake);
            IOCore.get().addRedirect("/proc/version", fakeFile.getAbsolutePath());
            HookAudit.recordPine("IOCore.addRedirect(/proc/version)", "PROFILE",
                    "Linux version " + kernel + " (table fallback — real file unreadable)");
            return;
        }
        String version = real.trim();
        if (!version.startsWith("Linux version ")) {
            // Patch 53: same table fallback as above — an
            // unparseable real file is no better than an
            // unreadable one.
            String kernel = VirtualUserSettings.effectiveKernelVersion();
            if (kernel == null || kernel.isEmpty()) {
                // Patch 39: record the skip (see redirectProcCpuinfo).
                HookAudit.recordPine("IOCore.addRedirect(/proc/version)", "REAL",
                        "unexpected /proc/version format (no 'Linux version ' prefix) and no kernel for this model — no redirect installed"); noteInnerSkip("/proc/version", "unexpected format, no kernel");
                return;
            }
            String fake = "Linux version " + kernel
                    + " (builder@buildhost) #1 SMP PREEMPT\n";
            File fakeFile = new File(BEnvironment.getUserDir(userId), "fake_proc_version");
            writeFakeFile(fakeFile, fake);
            IOCore.get().addRedirect("/proc/version", fakeFile.getAbsolutePath());
            HookAudit.recordPine("IOCore.addRedirect(/proc/version)", "PROFILE",
                    "Linux version " + kernel + " (table fallback — real format unexpected)");
            return;
        }
        String rest = version.substring("Linux version ".length());
        int space = rest.indexOf(' ');
        String kernel = space < 0 ? rest : rest.substring(0, space);
        String fake = "Linux version " + kernel
                + " (builder@buildhost) #1 SMP PREEMPT\n";
        File fakeFile = new File(BEnvironment.getUserDir(userId), "fake_proc_version");
        writeFakeFile(fakeFile, fake);
        IOCore.get().addRedirect("/proc/version", fakeFile.getAbsolutePath());
        HookAudit.recordPine("IOCore.addRedirect(/proc/version)", "PROFILE",
                "Linux version " + kernel);
    }

    /**
     * Patch 53: /proc/meminfo — the second-phone export showed
     * it fopened NATIVE-REAL (the host's RAM size, which does
     * not match the profile model's RAM). Total comes from the
     * CPU table (per-model RAM, same sourcing rule as the CPU
     * freqs); MemFree/MemAvailable and the rest are plausible
     * static fractions of it (a live kernel would vary them —
     * a static plausible value is still closer to the profile
     * than the host's real total). No table row for the model
     * means no redirect (fail-open — the real file stays).
     */
    private void redirectProcMeminfo(int userId) throws Throwable {
        int totalMB = VirtualUserSettings.effectiveTotalRamMB();
        if (totalMB <= 0) {
            // Audit fix: custom model gets a generic profile
            // RAM instead of leaving the real file / blocking.
            totalMB = 6144;
        }
        // 256 MB kept back for the kernel/firmware carve-out, so
        // the served total is the usable RAM, not the chip size.
        int totalKb = totalMB * 1024 - 262144;
        String content = meminfoContent(totalKb);
        File fakeFile = new File(BEnvironment.getUserDir(userId), "fake_proc_meminfo");
        writeFakeFile(fakeFile, content);
        IOCore.get().addRedirect("/proc/meminfo", fakeFile.getAbsolutePath());
        HookAudit.recordPine("IOCore.addRedirect(/proc/meminfo)", "PROFILE",
                "MemTotal=" + totalKb + " kB");
    }

    /** Patch 53: the generated /proc/meminfo for a total in kB (static plausible fractions). */
    private static String meminfoContent(int totalKb) {
        StringBuilder out = new StringBuilder(1024);
        appendMeminfo(out, "MemTotal", totalKb);
        appendMeminfo(out, "MemFree", totalKb / 4);
        appendMeminfo(out, "MemAvailable", totalKb * 45 / 100);
        appendMeminfo(out, "Buffers", totalKb / 32);
        appendMeminfo(out, "Cached", totalKb / 4);
        appendMeminfo(out, "SwapCached", 0);
        appendMeminfo(out, "Active", totalKb * 3 / 10);
        appendMeminfo(out, "Inactive", totalKb / 5);
        appendMeminfo(out, "Active(anon)", totalKb / 5);
        appendMeminfo(out, "Inactive(anon)", totalKb / 10);
        appendMeminfo(out, "Active(file)", totalKb / 10);
        appendMeminfo(out, "Inactive(file)", totalKb / 10);
        appendMeminfo(out, "Unevictable", 0);
        appendMeminfo(out, "Mlocked", 0);
        appendMeminfo(out, "SwapTotal", 0);
        appendMeminfo(out, "SwapFree", 0);
        appendMeminfo(out, "Dirty", totalKb / 512);
        appendMeminfo(out, "Writeback", 0);
        appendMeminfo(out, "AnonPages", totalKb / 5);
        appendMeminfo(out, "Mapped", totalKb / 16);
        appendMeminfo(out, "Shmem", totalKb / 64);
        appendMeminfo(out, "Slab", totalKb / 32);
        appendMeminfo(out, "SReclaimable", totalKb / 64);
        appendMeminfo(out, "SUnreclaim", totalKb / 64);
        appendMeminfo(out, "KernelStack", 8192);
        appendMeminfo(out, "PageTables", totalKb / 256);
        appendMeminfo(out, "CommitLimit", totalKb);
        appendMeminfo(out, "Committed_AS", totalKb / 2);
        out.append("VmallocTotal:   34359738367 kB\n");
        appendMeminfo(out, "VmallocUsed", 0);
        appendMeminfo(out, "VmallocChunk", 0);
        appendMeminfo(out, "HardwareCorrupted", 0);
        appendMeminfo(out, "AnonHugePages", 0);
        appendMeminfo(out, "CmaTotal", 0);
        appendMeminfo(out, "CmaFree", 0);
        return out.toString();
    }

    private static void appendMeminfo(StringBuilder out, String key, int kb) {
        out.append(key).append(':');
        for (int i = key.length(); i < 15; i++) {
            out.append(' ');
        }
        out.append(kb).append(" kB\n");
    }

    /**
     * Patch 53: /proc/net/tcp — the second-phone export showed
     * it access()ed EACCES in the clone process, so a direct
     * read fails where a real phone serves the table. The fake
     * is the same shape as BlackBoxLoader's /proc/net/arp +
     * route tables (Patch 21): one loopback listener plus one
     * ESTABLISHED connection whose local address is the profile
     * local IP and whose remote is the profile gateway :443.
     * No table row is needed — the local IP is per-user derived
     * when the profile has none — but a missing/empty IP means
     * no redirect (fail-open — the denial remains).
     */
    private void redirectProcNetTcp(int userId) throws Throwable {
        String localIp = VirtualUserSettings.effectiveLocalIp();
        if (localIp == null || localIp.isEmpty()) {
            HookAudit.recordPine("IOCore.addRedirect(/proc/net/tcp)", "REAL",
                    "no profile local IP — no redirect installed"); noteInnerSkip("/proc/net/tcp", "no profile local IP");
            return;
        }
        String gatewayIp = gatewayIpFor(localIp);
        int uid = 1000;
        try {
            uid = getBUid();
        } catch (Throwable ignored) {
            // Keep the 1000 fallback above.
        }
        String content = tcpContent(localIp, gatewayIp, uid);
        File fakeFile = new File(BEnvironment.getUserDir(userId), "fake_proc_net_tcp");
        writeFakeFile(fakeFile, content);
        IOCore.get().addRedirect("/proc/net/tcp", fakeFile.getAbsolutePath());
        HookAudit.recordPine("IOCore.addRedirect(/proc/net/tcp)", "PROFILE",
                "local=" + localIp);
    }

    /** Patch 53: the generated /proc/net/tcp (header + loopback listener + one ESTABLISHED entry). */
    private static String tcpContent(String localIp, String gatewayIp, int uid) {
        StringBuilder out = new StringBuilder(512);
        out.append("  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode\n");
        out.append("   0: 0100007F:0035 00000000:0000 0A 00000000:00000000 00:00000000 00000000     0        0 10001 1 0000000000000000 100 0 0 10 0\n");
        out.append("   1: ").append(ipv4ToProcHex(localIp)).append(":B394 ")
                .append(ipv4ToProcHex(gatewayIp)).append(":01BB 01 00000000:00000000 00:00000000 00000000 ")
                .append(uid).append("        0 10002 1 0000000000000000 100 0 0 10 0\n");
        return out.toString();
    }

    /** Patch 53: profile local IP with its last octet replaced by 1 (the gateway — same rule as BlackBoxLoader). */
    private static String gatewayIpFor(String localIp) {
        if (localIp == null) {
            return "192.168.1.1";
        }
        String[] parts = localIp.split("\\.");
        if (parts.length != 4) {
            return "192.168.1.1";
        }
        return parts[0] + "." + parts[1] + "." + parts[2] + ".1";
    }

    /** Patch 53: an IPv4 address as /proc/net stores it — little-endian hex, e.g. 192.168.1.1 -&gt; "0101A8C0". */
    private static String ipv4ToProcHex(String ip) {
        if (ip == null) {
            return "00000000";
        }
        String[] parts = ip.split("\\.");
        if (parts.length != 4) {
            return "00000000";
        }
        try {
            int[] octets = new int[4];
            for (int i = 0; i < 4; i++) {
                octets[i] = Integer.parseInt(parts[i]);
                if (octets[i] < 0 || octets[i] > 255) {
                    return "00000000";
                }
            }
            return String.format(Locale.US, "%02X%02X%02X%02X",
                    octets[3], octets[2], octets[1], octets[0]);
        } catch (Throwable ignored) {
            return "00000000";
        }
    }

    /**
     * Patch 53: /system/build.prop — the second-phone export
     * showed it access()ed EACCES in the clone process, while a
     * real phone serves it world-readable. The fake is built
     * only from the profile's own Build getters (fingerprint,
     * model, brand, device, manufacturer, product, release,
     * build id, incremental, type, tags, user, host, serial),
     * so it can never disagree with what Build.* and ro.*
     * already report. No fingerprint means no redirect
     * (fail-open — the denial remains).
     */
    private void redirectSystemBuildProp(int userId) throws Throwable {
        String fingerprint = VirtualUserSettings.effectiveFingerprint();
        if (fingerprint == null || fingerprint.isEmpty()) {
            HookAudit.recordPine("IOCore.addRedirect(/system/build.prop)", "REAL",
                    "no fingerprint for this profile — no redirect installed"); noteInnerSkip("/system/build.prop", "no fingerprint");
            return;
        }
        String content = buildPropContent();
        File fakeFile = new File(BEnvironment.getUserDir(userId), "fake_system_build_prop");
        writeFakeFile(fakeFile, content);
        IOCore.get().addRedirect("/system/build.prop", fakeFile.getAbsolutePath());
        HookAudit.recordPine("IOCore.addRedirect(/system/build.prop)", "PROFILE",
                "fingerprint=" + fingerprint);
    }

    /** Patch 53: the generated /system/build.prop, from the profile's effective* getters only. */
    private static String buildPropContent() {
        StringBuilder out = new StringBuilder(1024);
        out.append("# begin build properties\n");
        appendBuildProp(out, "ro.build.id", VirtualUserSettings.effectiveBuildId());
        appendBuildProp(out, "ro.build.display.id", VirtualUserSettings.effectiveDisplay());
        appendBuildProp(out, "ro.build.version.incremental", VirtualUserSettings.effectiveIncremental());
        Integer sdk = VirtualUserSettings.effectiveSdkInt();
        appendBuildProp(out, "ro.build.version.sdk", sdk == null ? null : String.valueOf(sdk.intValue()));
        appendBuildProp(out, "ro.build.version.release", VirtualUserSettings.effectiveAndroidVersion());
        out.append("ro.build.version.codename=REL\n");
        appendBuildProp(out, "ro.build.version.release_or_codename",
                VirtualUserSettings.effectiveAndroidVersion());
        // Patch 111 item 4: lcd_density only with a screen preset
        // (same rule as the property resolver above).
        Integer lcdDpi = VirtualUserSettings.effectiveScreenDensityDpi();
        if (lcdDpi != null) {
            appendBuildProp(out, "ro.sf.lcd_density",
                    String.valueOf(lcdDpi.intValue()));
        }
        appendBuildProp(out, "ro.build.type", VirtualUserSettings.effectiveBuildType());
        appendBuildProp(out, "ro.build.tags", VirtualUserSettings.effectiveBuildTags());
        appendBuildProp(out, "ro.build.fingerprint", VirtualUserSettings.effectiveFingerprint());
        appendBuildProp(out, "ro.product.brand", VirtualUserSettings.effectiveBrand());
        appendBuildProp(out, "ro.product.name", VirtualUserSettings.effectiveProductName());
        appendBuildProp(out, "ro.product.device", VirtualUserSettings.effectiveDevice());
        appendBuildProp(out, "ro.product.model", VirtualUserSettings.effectiveModel());
        appendBuildProp(out, "ro.product.manufacturer", VirtualUserSettings.effectiveManufacturer());
        appendBuildProp(out, "ro.build.user", VirtualUserSettings.effectiveBuildUser());
        appendBuildProp(out, "ro.build.host", VirtualUserSettings.effectiveBuildHost());
        appendBuildProp(out, "ro.serialno", VirtualUserSettings.effectiveSerial());
        return out.toString();
    }

    private static void appendBuildProp(StringBuilder out, String key, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        out.append(key).append('=').append(value).append('\n');
    }

    /**
     * Patch 53: /sys CPU freq + topology files — the second-phone
     * export showed scaling_cur_freq fopened NATIVE-REAL and
     * core_siblings opened NATIVE-REAL for cpu3..cpu7. Each real
     * path that exists on this phone is redirected at a
     * per-profile fake file (same pattern as the /sys serial
     * files above): scaling_cur_freq (a plausible mid value
     * between the table min and that CPU's max), cpuinfo_max_freq
     * / cpuinfo_min_freq (the table values), topology/
     * core_siblings (single-bit mask — ARM cores have no SMT
     * siblings, so each CPU is its own sibling set) and
     * topology/physical_package_id (0 — one package). A path
     * that does not exist on this phone is skipped, never
     * conjured; a model with no CPU table row gets no redirect
     * at all (fail-open — the real files stay). One summary
     * PROFILE line covers the group, so the HookAudit view is
     * not flooded with one line per file.
     * Patch 58: topology/core_siblings_list — Diagnostics #33
     * proved the app opens core_siblings_list, not core_siblings:
     * the native rule prefix-matches the core_siblings redirect
     * and targets fake_sys_cpuN_topology_core_siblings_list, a
     * file this loop never created, so every open failed ENOENT
     * (8x, user 1) while the Java self-check read the mask and
     * reported 01 PROFILE. The list file is now a 6th entry
     * (content = the CPU number alone — a no-SMT core's sibling
     * list is just itself), so the summary becomes files=48 for
     * 8 CPUs. P55's static claim that the native and Java paths
     * were "character-for-character the same string" was wrong —
     * it compared the mask file; the phone's redirectTarget lines
     * prove the _list suffix.
     * Patch 59: TWO passes. The P58 single-pass loop was poisoned:
     * when _list was checked, the mask file's redirect was already
     * installed, and the prefix rule sent the _list stat through
     * OsStub's libcore stat hook to the not-yet-created fake file
     * — exists() returned false, so _list was skipped (files=40
     * skipped=8, #34/#35) even though Termux proved the real file
     * exists on the phone. Pass 1 now checks every real path and
     * writes every fake file WITHOUT installing any redirect; pass
     * 2 installs all redirects for the files pass 1 proved on
     * disk. A genuinely absent real file is still skipped, never
     * conjured. Summary becomes files=48 for 8 CPUs when all
     * present.
     */
    // Patch 129: cpufreqOnly=true is the early subset (the
    // three cpufreq files per CPU, no topology, no globals).
    // skipCpufreq=true is the late call after a successful
    // early install (topology and globals only). Both false
    // is the original full install. Returns the number of
    // redirects this call registered.
    private int redirectCpuFreqFiles(int userId, boolean cpufreqOnly,
                                     boolean skipCpufreq) throws Throwable {
        int count = VirtualUserSettings.effectiveCpuCount();
        int minFreq = VirtualUserSettings.effectiveCpuMinFreqKHz();
        // Audit fix: custom model generic CPU shape instead
        // of real files / gate block.
        if (count <= 0) count = 8;
        if (minFreq < 0) minFreq = 300000;
        int installed = 0;
        int skipped = 0;
        int failed = 0;
        if (skipCpufreq) {
            Patch129Marker.mark("Cpufreq.lateSkipped", "BY_DESIGN",
                    "early=true user=" + userId
                            + " cpufreq already installed early"
                            + " topology and globals only");
        }
        // Patch 59: pass 1 — existence checks + fake-file writes
        // ONLY. No addRedirect call may happen here: a redirect
        // installed for one file can poison the exists() check of
        // a later file whose real path shares the same prefix (the
        // native rule and IOCore's TrieTree both prefix-match),
        // which is exactly how core_siblings_list was skipped in
        // P58. Files proved on disk go on the pending list.
        List<String[]> pending = new ArrayList<>();
        for (int cpu = 0; cpu < count; cpu++) {
            int maxFreq = VirtualUserSettings.effectiveCpuMaxFreqKHz(cpu);
            if (maxFreq < 0) maxFreq = 2000000;
            int curFreq = (maxFreq + minFreq) / 2;
            String[][] allFiles = {
                {"cpufreq/scaling_cur_freq", String.valueOf(curFreq) + "\n"},
                {"cpufreq/cpuinfo_max_freq", String.valueOf(maxFreq) + "\n"},
                {"cpufreq/cpuinfo_min_freq", String.valueOf(minFreq) + "\n"},
                {"topology/core_siblings", String.format(Locale.US, "%02x", 1 << cpu) + "\n"},
                {"topology/core_siblings_list", String.valueOf(cpu) + "\n"},
                {"topology/physical_package_id", "0\n"},
            };
            // Patch 129 subset selection: early takes entries
            // 0-2 (cpufreq), late-after-early takes 3-5
            // (topology), the full install takes all six.
            // Content strings above are unchanged.
            String[][] files;
            if (cpufreqOnly) {
                files = new String[][]{allFiles[0], allFiles[1], allFiles[2]};
            } else if (skipCpufreq) {
                files = new String[][]{allFiles[3], allFiles[4], allFiles[5]};
            } else {
                files = allFiles;
            }
            for (int i = 0; i < files.length; i++) {
                String realPath = "/sys/devices/system/cpu/cpu" + cpu + "/" + files[i][0];
                try {
                    if (!new File(realPath).exists()) {
                        skipped++;
                        continue;
                    }
                    String name = "fake_sys_cpu" + cpu + "_" + files[i][0].replace('/', '_');
                    File fakeFile = new File(BEnvironment.getUserDir(userId), name);
                    writeFakeFile(fakeFile, files[i][1]);
                    // Patch 54: a file counts as installed ONLY when
                    // it is verifiably on disk afterwards (exists +
                    // non-empty). Diagnostics #29 proved the old
                    // code could report success while the file was
                    // absent: topology/core_siblings opened
                    // NATIVE-ERROR ENOENT 16x (all 8 CPUs, users
                    // 1+2) while its four siblings from the same
                    // loop opened NATIVE-REDIRECTED in the same
                    // second — and the summary still said files=40
                    // skipped=0, because write+register never
                    // threw. The loop never checked the disk, so
                    // the absence was invisible to it. Retry the
                    // WRITE once — never an addRedirect here, or
                    // the retry would poison the next file's
                    // exists() check the same way pass 1 avoids.
                    if (!fakeFileOnDisk(fakeFile)) {
                        try {
                            writeFakeFile(fakeFile, files[i][1]);
                        } catch (Throwable ignored) {
                            // Falls through to the failed branch below.
                        }
                    }
                    if (fakeFileOnDisk(fakeFile)) {
                        pending.add(new String[]{realPath, fakeFile.getAbsolutePath()});
                    } else {
                        failed++;
                        HookAudit.recordPine("IOCore.addRedirect(" + realPath + ")", "ERROR",
                                "fake file missing after write+retry: " + fakeFile.getAbsolutePath());
                    }
                } catch (Throwable ignored) {
                    skipped++;
                }
            }
        }
        // Patch 112: global topology files (present/possible/
        // kernel_max) read NATIVE-REAL in audit #14. Same pass-1
        // rules: exists-check + write + verify, no addRedirect yet.
        // Content follows the persona CPU count (Pixel 7a: 0-7/0-7/7).
        String cpuRange = count == 1 ? "0" : "0-" + (count - 1);
        // Patch 129: global files stay late, never early.
        if (!cpufreqOnly) {
        String[][] globalFiles = {
            {"present", cpuRange + "\n"},
            {"possible", cpuRange + "\n"},
            {"kernel_max", String.valueOf(count - 1) + "\n"},
        };
        for (int i = 0; i < globalFiles.length; i++) {
            String realPath = "/sys/devices/system/cpu/" + globalFiles[i][0];
            try {
                if (!new File(realPath).exists()) {
                    skipped++;
                    continue;
                }
                File fakeFile = new File(BEnvironment.getUserDir(userId),
                        "fake_sys_cpu_" + globalFiles[i][0]);
                writeFakeFile(fakeFile, globalFiles[i][1]);
                if (!fakeFileOnDisk(fakeFile)) {
                    try {
                        writeFakeFile(fakeFile, globalFiles[i][1]);
                    } catch (Throwable ignored) {
                        // Falls through to the failed branch below.
                    }
                }
                if (fakeFileOnDisk(fakeFile)) {
                    pending.add(new String[]{realPath, fakeFile.getAbsolutePath()});
                } else {
                    failed++;
                    HookAudit.recordPine("IOCore.addRedirect(" + realPath + ")", "ERROR",
                            "fake file missing after write+retry: " + fakeFile.getAbsolutePath());
                }
            } catch (Throwable ignored) {
                skipped++;
            }
        }
        }
        // Patch 59: pass 2 — install every redirect pass 1 proved
        // on disk. installed counts only registered redirects.
        for (String[] entry : pending) {
            try {
                IOCore.get().addRedirect(entry[0], entry[1]);
                installed++;
            } catch (Throwable e) {
                failed++;
                HookAudit.recordPine("IOCore.addRedirect(" + entry[0] + ")", "ERROR",
                        "redirect install failed: " + e);
            }
        }
        HookAudit.recordPine("IOCore.addRedirect(/sys/devices/system/cpu/cpu*/cpufreq/*)", "PROFILE",
                "cpus=" + count + " files=" + installed + " skipped=" + skipped + " failed=" + failed
                        + (cpufreqOnly ? " early=true cpufreqOnly=true" : "")
                        + (skipCpufreq ? " early=true cpufreqSkipped=true" : ""));
        return installed;
    }

    /**
     * One /sys serial path: only redirected when the real path
     * exists on this phone (a redirect would otherwise conjure a
     * file the real phone does not have). Content is the per-user
     * fake serial — the same value ro.serialno reports — plus a
     * newline, like sysfs.
     */
    private void redirectSysSerial(int userId, String sysPath) throws Throwable {
        File real = new File(sysPath);
        if (!real.exists()) {
            // Patch 39: record the skip (see redirectProcCpuinfo).
            // This path simply does not exist on this phone — the
            // normal case for most of SYS_SERIAL_PATHS.
            HookAudit.recordPine("IOCore.addRedirect(" + sysPath + ")", "BY_DESIGN",
                    "path does not exist on this phone — no redirect installed");
            return;
        }
        String serial = VirtualUserSettings.effectiveSerial();
        if (serial == null) {
            serial = "";
        }
        String name = "fake_sys_" + sysPath.replace('/', '_');
        File fakeFile = new File(BEnvironment.getUserDir(userId), name);
        writeFakeFile(fakeFile, serial + "\n");
        IOCore.get().addRedirect(sysPath, fakeFile.getAbsolutePath());
        HookAudit.recordPine("IOCore.addRedirect(" + sysPath + ")", "PROFILE", serial);
    }

    /**
     * Reads a small proc/sys file as text, or null when it cannot
     * be read. Patch 60: Java IO does NOT bypass the native GOT
     * hooks — OsStub rewrites libcore Os path args through
     * IOCore.redirectPath(), so this goes through the same rule
     * table as native. Callers only see the real file because of
     * install order (no matching rule exists yet when they read).
     * Bounded at 64 KB: /proc files are a few KB; anything larger
     * is not a file this method should be rewriting.
     */
    private static String readSmallFile(File file) {
        BufferedReader reader = null;
        try {
            StringBuilder sb = new StringBuilder();
            reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), "UTF-8"));
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) != -1) {
                sb.append(buf, 0, n);
                if (sb.length() > 65536) {
                    return null;
                }
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * Patch 54: a fake file counts as installed only when it is
     * actually on disk (exists + non-empty). The check reads the
     * absolute fake path directly — no redirect key prefixes
     * that path, so the hooked exists() still stats the real
     * file (verified by walking the full redirect rule list
     * against it). Never throws.
     */
    private static boolean fakeFileOnDisk(File fakeFile) {
        try {
            return fakeFile != null && fakeFile.isFile() && fakeFile.length() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Writes a fake file under the user's dir (same pattern as
     * BlackBoxLoader's fake /proc/net files: parent mkdirs, then
     * plain write).
     */
    private static void writeFakeFile(File fakeFile, String content) throws Throwable {
        // Patch220Fix6: startup micro-opt, same result.
        try {
            if (fakeFile.isFile()
                    && content.equals(readSmallFile(fakeFile))) {
                return;
            }
        } catch (Throwable ignored220) {
        }
        File parent = fakeFile.getParentFile();
        if (parent != null && !parent.isDirectory()) {
            parent.mkdirs();
        }
        FileWriter writer = new FileWriter(fakeFile, false);
        try {
            writer.write(content);
        } finally {
            writer.close();
        }
    }

    public void loadXposed(Context context) {
        String vPackageName = getAppPackageName();
        String vProcessName = getAppProcessName();
        if (!TextUtils.isEmpty(vPackageName) && !TextUtils.isEmpty(vProcessName) && BXposedManager.get().isXPEnable()) {
            assert vPackageName != null;
            assert vProcessName != null;

            boolean isFirstApplication = vPackageName.equals(vProcessName);

            List<InstalledModule> installedModules = BXposedManager.get().getInstalledModules();
            for (InstalledModule installedModule : installedModules) {
                if (!installedModule.enable) {
                    // Patch 39 (HookHealth phase-2 wiring): one
                    // recordModule line per module, even when skipped.
                    HookHealth.recordModule(installedModule.packageName,
                            HookHealth.STATUS_SKIPPED, "module disabled");
                    continue;
                }
                // Patch 30: per-clone Xposed scope — the LSPosed
                // scope gate's equivalent. A module not scoped to
                // this user + clone is not loaded at all (its class
                // is never touched, so it hooks nothing), and the
                // skip is audit-logged as BY_DESIGN. Scope is empty
                // for every module on old configs, so unscoped
                // modules keep the old behaviour (load everywhere).
                // (Patch 44 removed the old C Lab default-deny
                // exception along with C Lab itself.)
                if (!BXposedManager.get().isModuleScoped(installedModule.packageName, getUserId(), vPackageName)) {
                    try {
                        HookAudit.recordPine("Xposed.Scope.skip", "BY_DESIGN",
                                installedModule.packageName + " user=" + getUserId() + " pkg=" + vPackageName);
                    } catch (Throwable ignored) {
                    }
                    // Patch 39 (HookHealth phase-2 wiring).
                    HookHealth.recordModule(installedModule.packageName,
                            HookHealth.STATUS_SKIPPED,
                            "not scoped to user " + getUserId() + ", pkg " + vPackageName);
                    continue;
                }
                try {
                    ApplicationInfo moduleApp = installedModule.getApplication();
                    File moduleFile = new File(moduleApp.sourceDir);
                    // ModuleClassLoader 默认只搜系统库路径；模块自带 .so（甚至从系统导入的
                    // 模块在安装时不解压 native 库）会让 System.loadLibrary 抛
                    // UnsatisfiedLinkError，入口类加载失败导致整个模块静默失效
                    File moduleLibDir = BEnvironment.getAppLibDir(installedModule.packageName);
                    String[] libs = moduleLibDir.list();
                    if (libs == null || libs.length == 0) {
                        try {
                            NativeUtils.copyNativeLib(moduleFile, moduleLibDir);
                        } catch (Throwable ignored) {
                        }
                    }
                    ModuleClassLoader moduleClassLoader = new ModuleClassLoader(moduleFile.getAbsolutePath(),
                            moduleLibDir.getAbsolutePath(), PineXposed.class.getClassLoader());
                    // 旧 API（de.robv）入口在 assets/xposed_init；新版 libxposed API 入口在
                    // META-INF/xposed/java_init.list，两套各读各的，避免对不存在的入口报错
                    if (moduleClassLoader.getResourceAsStream("assets/xposed_init") != null) {
                        PineXposed.loadOpenedModule(moduleFile.getAbsolutePath(), moduleClassLoader, false);
                    }
                    LibXposedLoader.loadModule(moduleFile.getAbsolutePath(), moduleClassLoader, moduleApp,
                            vPackageName, context.getApplicationInfo(), isFirstApplication,
                            context.getClassLoader(), vProcessName);
                    // Patch 39 (HookHealth phase-2 wiring): loadModule
                    // returned — the module is loaded for this user +
                    // clone (scoped: the check above already passed).
                    HookHealth.recordModule(installedModule.packageName,
                            HookHealth.STATUS_OK,
                            "loaded (scoped to user " + getUserId() + ", pkg " + vPackageName + ")");
                } catch (Throwable e) {
                    e.printStackTrace();
                    // Patch 39 (HookHealth phase-2 wiring).
                    String loadMessage = e.getMessage();
                    HookHealth.recordModule(installedModule.packageName,
                            HookHealth.STATUS_FAILED,
                            e.getClass().getSimpleName()
                                    + (loadMessage == null || loadMessage.length() == 0
                                            ? "" : ": " + loadMessage));
                }
            }
            // 模块 .so 在入口类初始化时加载，需要为它补打 IO 重定向
            try {
                NativeCore.rescanIOHook();
            } catch (Throwable ignored) {
                // Patch 95: খালি catch-এ লগ — IO হুক rescan ব্যর্থ হলে
                // নেটিভ লাইব্রেরির IO রিডাইরেক্ট নীরবে না-বসা থাকে।
                Slog.w(TAG, "loadXposed: rescanIOHook failed for " + vPackageName, ignored);
            }
            try {
                PineXposed.onPackageLoad(vPackageName, vProcessName, context.getApplicationInfo(), isFirstApplication, context.getClassLoader());
            } catch (Throwable ignored) {
                // Patch 95: খালি catch-এ লগ — Xposed কলব্যাক ব্যর্থ হলে
                // হুক নীরবে না-বসা অবস্থায় চলত।
                Slog.w(TAG, "loadXposed: PineXposed.onPackageLoad failed for " + vPackageName, ignored);
            }
            // Patch 39 (HookHealth phase-2 wiring): the static Xposed
            // key — loadXposed() ran to the end. Per-module results
            // are the xposed.module.* lines above. No keys are added
            // for rescanIOHook() or PineXposed.onPackageLoad (a rescan
            // / callback, not a new install).
            HookHealth.recordOk("xposed.loadXposed",
                    "loadXposed() returned (per-module results in xposed.module.* lines)");
        } else {
            // Patch 39 (HookHealth phase-2 wiring): Xposed not enabled
            // for this clone (or no package/process known yet) — no
            // module was attempted.
            HookHealth.recordSkipped("xposed.loadXposed",
                    "Xposed not enabled for this clone");
        }
        if (BlackBoxCore.get().isHideXposed()) {
            NativeCore.hideXposed();
        }
    }

    @Override
    public IBinder getActivityThread() {
        return BRActivityThread.get(BlackBoxCore.mainThread()).getApplicationThread();
    }

    @Override
    public void bindApplication() {
        if (!isInit()) {
            bindApplication(getAppPackageName(), getAppProcessName());
        }
    }

    @Override
    public void stopService(Intent intent) {
        AppServiceDispatcher.get().stopService(intent);
    }

    @Override
    public void restartJobService(String selfId) throws RemoteException {

    }

    @Override
    public IBinder acquireContentProviderClient(ProviderInfo providerInfo) throws RemoteException {
        if (!isInit()) {
            bindApplication(BActivityThread.getAppConfig().packageName, BActivityThread.getAppConfig().processName);
        }
        String[] split = providerInfo.authority.split(";");
        for (String auth : split) {
            ContentProviderClient contentProviderClient = BlackBoxCore.getContext()
                    .getContentResolver().acquireContentProviderClient(auth);
            IInterface iInterface = BRContentProviderClient.get(contentProviderClient).mContentProvider();
            if (iInterface == null)
                continue;
            // Patch164: real binder only for a binder call
            // from another process (the :black server) or
            // the guest's own provider. In-process direct
            // call by guest code gets the wrapper/null.
            int callingPid = android.os.Binder.getCallingPid();
            boolean serverCall = callingPid != 0
                    && callingPid != android.os.Process.myPid();
            String ownPkg = BActivityThread.getAppConfig()
                    .packageName;
            boolean ownProvider = providerInfo.packageName != null
                    && providerInfo.packageName.equals(ownPkg)
                    && providerInfo.authority != null
                    && (providerInfo.authority.equals(ownPkg)
                            || providerInfo.authority.startsWith(
                                    ownPkg + "."));
            if (serverCall) {
                // Verify caller is really the :black server.
                serverCall = false;
                try {
                    android.app.ActivityManager am =
                            (android.app.ActivityManager)
                                    BlackBoxCore.getContext()
                                            .getSystemService(
                                                    android.content.Context.ACTIVITY_SERVICE);
                    for (android.app.ActivityManager.RunningAppProcessInfo pi
                            : am.getRunningAppProcesses()) {
                        if (pi.pid == callingPid
                                && pi.processName != null
                                && pi.processName.equals(
                                        BlackBoxCore.getHostPkg()
                                                + ":black")) {
                            serverCall = true;
                            break;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            if (!serverCall && !ownProvider) {
                return iInterface.asBinder();
            }
            top.niunaijun.blackbox.fake.hook.ClassInvocationStub
                    .allowRealBinderOnce();
            try {
                return iInterface.asBinder();
            } finally {
                top.niunaijun.blackbox.fake.hook
                        .ClassInvocationStub
                        .clearRealBinderToken();
            }
        }
        return null;
    }

    @Override
    public IBinder peekService(Intent intent) {
        return AppServiceDispatcher.get().peekService(intent);
    }

    @Override
    public void finishActivity(final IBinder token) {
        mH.post(() -> {
            Map<IBinder, Object> activities = BRActivityThread.get(BlackBoxCore.mainThread()).mActivities();
            if (activities.isEmpty())
                return;
            Object clientRecord = activities.get(token);
            if (clientRecord == null)
                return;
            Activity activity = getActivityByToken(token);

            while (activity.getParent() != null) {
                activity = activity.getParent();
            }

            int resultCode = BRActivity.get(activity).mResultCode();
            Intent resultData = BRActivity.get(activity).mResultData();
            ActivityManagerCompat.finishActivity(token, resultCode, resultData);
            BRActivity.get(activity)._set_mFinished(true);
        });
    }

    @Override
    public void handleNewIntent(final IBinder token, final Intent intent) {
        mH.post(() -> {
            Intent newIntent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                newIntent = BRReferrerIntent.get()._new(intent, BlackBoxCore.getHostPkg());
            } else {
                newIntent = intent;
            }
            Object mainThread = BlackBoxCore.mainThread();
            if (BRActivityThread.get(BlackBoxCore.mainThread())._check_performNewIntents(null, null) != null) {
                BRActivityThread.get(mainThread).performNewIntents(
                        token,
                        Collections.singletonList(newIntent)
                );
            } else if (BRActivityThreadNMR1.get(mainThread)._check_performNewIntents(null, null, false) != null) {
                BRActivityThreadNMR1.get(mainThread).performNewIntents(
                        token,
                        Collections.singletonList(newIntent),
                        true);
            } else if (BRActivityThreadQ.get(mainThread)._check_handleNewIntent(null, null) != null) {
                BRActivityThreadQ.get(mainThread).handleNewIntent(token, Collections.singletonList(newIntent));
            }
        });
    }

    @Override
    public void scheduleReceiver(ReceiverData data) throws RemoteException {
        if (!isInit()) {
            bindApplication();
        }
        mH.post(() -> {
            BroadcastReceiver mReceiver = null;
            Intent intent = data.intent;
            ActivityInfo activityInfo = data.activityInfo;
            BroadcastReceiver.PendingResult pendingResult = data.data.build();

            try {
                Context baseContext = mInitialApplication.getBaseContext();
                ClassLoader classLoader = baseContext.getClassLoader();
                intent.setExtrasClassLoader(classLoader);

                mReceiver = (BroadcastReceiver) classLoader.loadClass(activityInfo.name).newInstance();
                BRBroadcastReceiver.get(mReceiver).setPendingResult(pendingResult);
                mReceiver.onReceive(baseContext, intent);
                BroadcastReceiver.PendingResult finish = BRBroadcastReceiver.get(mReceiver).getPendingResult();
                if (finish != null) {
                    finish.finish();
                }
                BlackBoxCore.getBActivityManager().finishBroadcast(data.data);
            } catch (Throwable throwable) {
                throwable.printStackTrace();
                Slog.e(TAG,
                        "Error receiving broadcast " + intent
                                + " in " + mReceiver);
            }
        });
    }

    public static Activity getActivityByToken(IBinder token) {
        Map<IBinder, Object> iBinderObjectMap =
                BRActivityThread.get(BlackBoxCore.mainThread()).mActivities();
        return BRActivityThreadActivityClientRecord.get(iBinderObjectMap.get(token)).activity();
    }

    private void onBeforeCreateApplication(String packageName, String processName, Context context) {
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.beforeCreateApplication(packageName, processName, context, BActivityThread.getUserId());
        }
    }

    private void onBeforeApplicationOnCreate(String packageName, String processName, Application application) {
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.beforeApplicationOnCreate(packageName, processName, application, BActivityThread.getUserId());
        }
    }

    private void onAfterApplicationOnCreate(String packageName, String processName, Application application) {
        // 应用一般在 attach/onCreate 里 System.loadLibrary 自己的 .so，
        // 新库的 GOT 需要重新打上 IO 重定向补丁
        try {
            NativeCore.rescanIOHook();
        } catch (Throwable ignored) {
            // Patch 95: খালি catch-এ লগ — rescan ব্যর্থ হলে নতুন .so-র
            // IO রিডাইরেক্ট নীরবে না-বসা থাকে।
            Slog.w(TAG, "onAfterApplicationOnCreate: rescanIOHook failed for " + packageName, ignored);
        }
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.afterApplicationOnCreate(packageName, processName, application, BActivityThread.getUserId());
        }
    }

    public static class AppBindData {
        String processName;
        ApplicationInfo appInfo;
        List<ProviderInfo> providers;
        Object info;
    }
}
