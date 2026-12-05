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
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
import java.util.Locale;
import java.util.Map;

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
import top.canyie.pine.callback.MethodReplacement;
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
import top.niunaijun.blackbox.fake.service.HCallbackProxy;
import top.niunaijun.blackbox.hotfix.HotfixManager;
import top.niunaijun.blackbox.xposed.LibXposedLoader;
import top.niunaijun.blackbox.utils.NativeUtils;
import top.niunaijun.blackbox.utils.Reflector;
import top.niunaijun.blackbox.utils.Slog;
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

    private static BActivityThread sBActivityThread;
    private AppBindData mBoundApplication;
    private Application mInitialApplication;
    private AppConfig mAppConfig;
    private final List<ProviderInfo> mProviders = new ArrayList<>();
    private final Handler mH = BlackBoxCore.get().getHandler();
    private static final Object mConfigLock = new Object();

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
        synchronized (mConfigLock) {
            if (this.mAppConfig != null && !this.mAppConfig.packageName.equals(appConfig.packageName)) {
                // 该进程已被attach
                throw new RuntimeException("reject init process: " + appConfig.processName + ", this process is : " + this.mAppConfig.processName);
            }
            this.mAppConfig = appConfig;
            IBinder iBinder = asBinder();
            try {
                iBinder.linkToDeath(new DeathRecipient() {
                    @Override
                    public void binderDied() {
                        synchronized (mConfigLock) {
                            try {
                                iBinder.linkToDeath(this, 0);
                            } catch (RemoteException ignored) {
                            }
                            mAppConfig = null;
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

    public synchronized void handleBindApplication(String packageName, String processName) {
        if (isInit())
            return;
        // Patch 39 (HookHealth phase-2 wiring): start of a clone start —
        // overwrite the per-user health file and re-seed every expected
        // key as SKIPPED, so a stale file from an older clone start
        // (including a process reuse) can never survive. begin() never
        // throws. Argument order is (userId, packageName).
        HookHealth.begin(getUserId(), packageName);
        try {
            CrashHandler.create();
        } catch (Throwable ignored) {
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

        VirtualRuntime.setupRuntime(processName, applicationInfo);

        BRVMRuntime.get(BRVMRuntime.get().getRuntime()).setTargetSdkVersion(applicationInfo.targetSdkVersion);
        if (BuildCompat.isS()) {
            BRCompatibility.get().setTargetSdkVersion(applicationInfo.targetSdkVersion);
        }

        NativeCore.init(Build.VERSION.SDK_INT);
        // 用户可对指定应用禁用 libc GOT hook（反作弊兼容开关），需在 enableIO 前设置
        NativeCore.enableLibcHook(!LibcHookConfig.isDisabled(getUserId(), packageName));
        // Unity 安装位置校验补丁：纯文件改写，与上面的 hook 开关无关，
        // 保证“清空所有 hook 痕迹”的应用也能正常启动 Unity 游戏
        try {
            NativeCore.patchUnityCompat(BEnvironment.getAppLibDir(packageName).getAbsolutePath());
        } catch (Throwable ignored) {
        }
        assert packageContext != null;
        IOCore.get().enableRedirect(packageContext);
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
                HookHealth.recordOk("fake.fakeStorageManagerStatus",
                        "returned (inner Pine failure, if any, is a HookAudit ERROR line)");
            } catch (Throwable e) {
                HookHealth.recordFailed("fake.fakeStorageManagerStatus", e);
            }
        }
        try {
            fakeWidevineDeviceId();
            HookHealth.recordOk("fake.fakeWidevineDeviceId",
                    "returned (covers the two MediaDrm Pine hooks inside; inner failure, if any, is a HookAudit ERROR line)");
        } catch (Throwable e) {
            HookHealth.recordFailed("fake.fakeWidevineDeviceId", e);
        }
        try {
            fakeWlanMac();
            HookHealth.recordOk("fake.fakeWlanMac",
                    "returned (covers the NetworkInterface Pine hooks inside; inner failure, if any, is a HookAudit ERROR line)");
        } catch (Throwable e) {
            HookHealth.recordFailed("fake.fakeWlanMac", e);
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
        try {
            fakeSystemProperties();
            HookHealth.recordOk("fake.fakeSystemProperties",
                    "returned (covers the SystemProperties.get Pine hooks; inner failure, if any, is a HookAudit ERROR line)");
        } catch (Throwable e) {
            HookHealth.recordFailed("fake.fakeSystemProperties", e);
        }
        // Patch 24 (Audit 8 §1): fake WebView User-Agent per user.
        // Must run after WebView.setDataDirectorySuffix above
        // (reading the real default UA initialises the provider)
        // and before any app code creates a WebView.
        // Patch 39 (HookHealth phase-2 wiring): install() is void and
        // its inner Pine hooks each try/catch internally, so OK here
        // means only "install() returned", not that every inner Pine
        // hook succeeded — the reason says so.
        try {
            WebViewUserAgentHook.install();
            HookHealth.recordOk("pine.WebViewUserAgentHook.install",
                    "install() returned");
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
            CameraCharacteristicsHook.install();
            HookHealth.recordOk("pine.CameraCharacteristicsHook.install",
                    "install() returned");
        } catch (Throwable e) {
            HookHealth.recordFailed("pine.CameraCharacteristicsHook.install", e);
        }
        try {
            MicrophoneCharacteristicsHook.install();
            HookHealth.recordOk("pine.MicrophoneCharacteristicsHook.install",
                    "install() returned");
        } catch (Throwable e) {
            HookHealth.recordFailed("pine.MicrophoneCharacteristicsHook.install", e);
        }
        // Patch 35: sensor inventory + values per user — hooks only;
        // no value is read at install time (the profile loads later,
        // in onBeforeCreateApplication) — values resolve at call time.
        // Patch 39 (HookHealth phase-2 wiring): same "install()
        // returned" limit as the camera/mic hooks above.
        try {
            SensorHook.install();
            HookHealth.recordOk("pine.SensorHook.install",
                    "install() returned");
        } catch (Throwable e) {
            HookHealth.recordFailed("pine.SensorHook.install", e);
        }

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
                for (Map.Entry<String, String> entry : buildResults.entrySet()) {
                    if ("REAL".equals(entry.getValue())) {
                        if (realFields.length() > 0) {
                            realFields.append(", ");
                        }
                        realFields.append(entry.getKey());
                        realCount++;
                    }
                }
                if (realCount == 0) {
                    HookHealth.recordOk("build.BuildFields.apply",
                            buildResults.size() + " fields, all PROFILE");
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
                HookHealth.recordOk("fake.fakeProcIdentityFiles",
                        "returned (per-file failure, if any, is a HookAudit ERROR line)");
            } catch (Throwable e) {
                HookHealth.recordFailed("fake.fakeProcIdentityFiles", e);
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
            }
            application = BRLoadedApk.get(loadedApk).makeApplication(false, null);
            mInitialApplication = application;
            BRActivityThread.get(BlackBoxCore.mainThread())._set_mInitialApplication(mInitialApplication);
            ContextCompat.fix((Context) BRActivityThread.get(BlackBoxCore.mainThread()).getSystemContext());
            ContextCompat.fix(mInitialApplication);
            installProviders(mInitialApplication, bindData.processName, bindData.providers);

            onBeforeApplicationOnCreate(packageName, processName, application);
            AppInstrumentation.get().callApplicationOnCreate(application);
            onAfterApplicationOnCreate(packageName, processName, application);

            HookManager.get().checkEnv(HCallbackProxy.class);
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
                        installProvider(BlackBoxCore.mainThread(), context, providerInfo, null);
                    }
                } catch (Throwable ignored) {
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
            HookAudit.recordPine("Pine.Environment.isExternalStorageManager", "ERROR", "install failed: " + e);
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
                            // Patch 27: same rule for the service
                            // certificate bytes.
                            byte[] fakeCert = VirtualUserSettings.effectiveServiceCertificate(
                                    getUserId(), VirtualUserSettings.getServiceCertificate());
                            callFrame.setResult(fakeCert);
                            HookAudit.recordPine("MediaDrm.getPropertyByteArray(serviceCertificate)",
                                    "PROFILE", "bytes(" + (fakeCert == null ? 0 : fakeCert.length) + ")");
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
                                    callFrame.setResult(VirtualUserSettings.effectiveServiceCertificate(
                                            getUserId(), VirtualUserSettings.getServiceCertificate()));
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
            HookAudit.recordPine("Pine.MediaDrm.getPropertyByteArray", "ERROR", "install failed: " + e);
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
                        }
                        // vendor / other string properties are not
                        // identifiers and pass through unchanged.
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
            HookAudit.recordPine("Pine.MediaDrm.getPropertyString", "ERROR", "install failed: " + e);
        }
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
                            }
                            // Helper returned null: pass through unchanged.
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
                            }
                        }
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "fake wlan MAC failed", e);
            HookAudit.recordPine("Pine.NetworkInterface.getHardwareAddress", "ERROR", "install failed: " + e);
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
            HookAudit.recordPine("Pine.NetworkInterface.getInetAddresses", "ERROR", "install failed: " + e);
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
     * The fix is a Pine MethodReplacement on the exact method the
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
            String gaid = derivePatch71Gaid();
            Object info = infoCtor.newInstance(gaid, Boolean.FALSE);
            Pine.hook(getId, MethodReplacement.returnConstant(info));
            HookHealth.recordOk("fake.GaidHook",
                    "Pine hook installed on AdvertisingIdClient.getAdvertisingIdInfo "
                            + "(returns per-user GAID gaid=" + gaid
                            + ", GMS never called)");
            LiveTrace.record("Patch71.Gaid", "BY_DESIGN",
                    "installed gaid=" + gaid, true, "ok");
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
                public void afterCall(Pine.CallFrame callFrame) {
                    logPatch55DnsLookup(callFrame, "Net.Dns.getAllByName", true);
                }
            });
            HookHealth.recordOk("net.Dns.getAllByName",
                    "Pine hook installed on InetAddress.getAllByName (log-only, hostname + resolved IPs)");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 55: cannot hook InetAddress.getAllByName", e);
            HookAudit.recordPine("Pine.InetAddress.getAllByName", "ERROR", "install failed: " + e);
            HookHealth.recordFailed("net.Dns.getAllByName", e);
        }
    }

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
     */
    private void installPatch55NetworkCallbackHooks() {
        Class<?> networkCallbackClass = null;
        try {
            networkCallbackClass = Class.forName("android.net.NetworkCallback");
        } catch (Throwable e) {
            // Patch 58: name the failing step — Diagnostics #33's
            // SKIPPED hid whether forName or getMethod failed.
            HookAudit.recordPine("Pine.ConnectivityManager.callbacks",
                    "ERROR", "Class.forName(android.net.NetworkCallback) failed: "
                    + e.getClass().getSimpleName());
            // Patch 59: probe WHY forName fails (proven 8x in #34
            // Chamet, 1x in #35 Machat — the class is public API and
            // exists at runtime on Android 15/16, so a
            // ClassNotFoundException here means the clone process's
            // classloader cannot see framework classes, or this
            // device's framework lacks the class). Log-only: the
            // classloader chain (class names only, no objects) and
            // a control forName of another framework class. If the
            // control also fails, the loader is the problem; if it
            // succeeds, only NetworkCallback is missing. The probe
            // never throws — it must not break the installer — and
            // the SKIPPED branch below is unchanged.
            try {
                StringBuilder chain = new StringBuilder();
                ClassLoader cl = BActivityThread.class.getClassLoader();
                while (cl != null) {
                    if (chain.length() > 0) {
                        chain.append(" <- ");
                    }
                    chain.append(cl.getClass().getName());
                    cl = cl.getParent();
                }
                String control;
                try {
                    Class.forName("android.net.ConnectivityManager");
                    control = "found";
                } catch (Throwable e2) {
                    control = "failed: " + e2.getClass().getSimpleName();
                }
                HookAudit.recordPine("Pine.ConnectivityManager.callbacks",
                        "ERROR", "Patch 59 probe: classloader chain: " + chain
                        + " | control forName(android.net.ConnectivityManager): " + control);
            } catch (Throwable ignored) {
                // Probe failure must never break the installer.
            }
            // stays null -> the existing SKIPPED branch below runs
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
            HookHealth.recordSkipped("net.ConnectivityManager.callbacks",
                    "no register*NetworkCallback overload found on this Android version");
        }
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
     * are deliberately NOT hooked: persist.sys.timezone / locale /
     * language / country are read truthfully by the framework for
     * boot and resources (CloneLab already sets the clone's
     * locale/timezone through the Java APIs), persist.sys.usb.config
     * and persist.service.adb.enable are debug state, not identity,
     * and no standard persist.* key carries a per-device identifier.
     * SystemProperties.getInt/getLong/getBoolean overloads are not
     * hooked either — the identity keys are strings, and only the
     * two get() overloads can return them.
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
                        String fake = fakeOperatorProperty(key);
                        String api = "SystemProperties.get(gsm.*)";
                        if (fake == null) {
                            fake = fakeIdentityProperty(key);
                            api = "SystemProperties.get(ro.*)";
                        }
                        if (fake != null) {
                            callFrame.setResult(fake);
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
                            if (args != null && args.length > 0
                                    && args[0] instanceof String
                                    && isFakedPropertyKey((String) args[0])) {
                                callFrame.setResult("");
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
                HookAudit.recordPine("Pine.SystemProperties.get", "ERROR", "install failed: " + e);
            }
            try {
                Pine.hook(getWithDefault, hook);
            } catch (Throwable e) {
                Slog.e(TAG, "fake system properties failed (get with default)", e);
                HookAudit.recordPine("Pine.SystemProperties.get-with-default", "ERROR", "install failed: " + e);
            }
        } catch (Throwable e) {
            Slog.e(TAG, "fake system properties failed", e);
            HookAudit.recordPine("Pine.SystemProperties", "ERROR", "install failed: " + e);
        }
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
                || "ro.boot.serialno".equals(key);
    }

    /** True for any key this hook fakes (gsm.* operator keys or ro.* identity keys). */
    private static boolean isFakedPropertyKey(String key) {
        return isOperatorPropertyKey(key) || isIdentityPropertyKey(key);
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
    public static String fakeSystemProperty(String key) {
        if (key == null) {
            return null;
        }
        String fake = fakeOperatorProperty(key);
        if (fake != null) {
            return fake;
        }
        return fakeIdentityProperty(key);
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
        } else {
            return null;
        }
        return fake == null ? "" : fake;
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
    private void fakeProcIdentityFiles() {
        int userId = getUserId();
        try {
            redirectProcCpuinfo(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /proc/cpuinfo failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/proc/cpuinfo)", "ERROR", "install failed: " + e);
        }
        try {
            redirectProcVersion(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /proc/version failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/proc/version)", "ERROR", "install failed: " + e);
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
            HookAudit.recordPine("IOCore.addRedirect(/proc/meminfo)", "ERROR", "install failed: " + e);
        }
        try {
            redirectProcNetTcp(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /proc/net/tcp failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/proc/net/tcp)", "ERROR", "install failed: " + e);
        }
        try {
            redirectSystemBuildProp(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /system/build.prop failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/system/build.prop)", "ERROR", "install failed: " + e);
        }
        try {
            redirectCpuFreqFiles(userId);
        } catch (Throwable e) {
            Slog.e(TAG, "fake /sys CPU freq files failed", e);
            HookAudit.recordPine("IOCore.addRedirect(/sys/devices/system/cpu/cpu*/cpufreq/*)", "ERROR", "install failed: " + e);
        }
        for (String sysPath : SYS_SERIAL_PATHS) {
            try {
                redirectSysSerial(userId, sysPath);
            } catch (Throwable e) {
                Slog.e(TAG, "fake " + sysPath + " failed", e);
                HookAudit.recordPine("IOCore.addRedirect(" + sysPath + ")", "ERROR", "install failed: " + e);
            }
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
    private void redirectProcCpuinfo(int userId) throws Throwable {
        String real = readSmallFile(new File("/proc/cpuinfo"));
        if (real == null || real.isEmpty()) {
            // Patch 39: never return silently — Diagnostics must be
            // able to tell "redirect skipped" from "redirect installed".
            // BY_DESIGN is the file's existing skip source (see the
            // Xposed.Scope.skip line): the phone genuinely has no
            // readable cpuinfo, so conjuring a fake would be worse.
            HookAudit.recordPine("IOCore.addRedirect(/proc/cpuinfo)", "BY_DESIGN",
                    "real /proc/cpuinfo unreadable or empty — no redirect installed");
            return;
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
                "Hardware=" + hardware);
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
                HookAudit.recordPine("IOCore.addRedirect(/proc/version)", "BY_DESIGN",
                        "real /proc/version unreadable and no kernel for this model — no redirect installed");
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
                HookAudit.recordPine("IOCore.addRedirect(/proc/version)", "BY_DESIGN",
                        "unexpected /proc/version format (no 'Linux version ' prefix) and no kernel for this model — no redirect installed");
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
            HookAudit.recordPine("IOCore.addRedirect(/proc/meminfo)", "BY_DESIGN",
                    "no RAM for this model — no redirect installed");
            return;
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
            HookAudit.recordPine("IOCore.addRedirect(/proc/net/tcp)", "BY_DESIGN",
                    "no profile local IP — no redirect installed");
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
            HookAudit.recordPine("IOCore.addRedirect(/system/build.prop)", "BY_DESIGN",
                    "no fingerprint for this profile — no redirect installed");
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
    private void redirectCpuFreqFiles(int userId) throws Throwable {
        int count = VirtualUserSettings.effectiveCpuCount();
        int minFreq = VirtualUserSettings.effectiveCpuMinFreqKHz();
        if (count <= 0 || minFreq < 0) {
            HookAudit.recordPine("IOCore.addRedirect(/sys/devices/system/cpu/cpu*/cpufreq/*)", "BY_DESIGN",
                    "no CPU table row for this model — no redirect installed");
            return;
        }
        int installed = 0;
        int skipped = 0;
        int failed = 0;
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
            if (maxFreq < 0) {
                skipped += 6;
                continue;
            }
            int curFreq = (maxFreq + minFreq) / 2;
            String[][] files = {
                {"cpufreq/scaling_cur_freq", String.valueOf(curFreq) + "\n"},
                {"cpufreq/cpuinfo_max_freq", String.valueOf(maxFreq) + "\n"},
                {"cpufreq/cpuinfo_min_freq", String.valueOf(minFreq) + "\n"},
                {"topology/core_siblings", String.format(Locale.US, "%02x", 1 << cpu) + "\n"},
                {"topology/core_siblings_list", String.valueOf(cpu) + "\n"},
                {"topology/physical_package_id", "0\n"},
            };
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
                "cpus=" + count + " files=" + installed + " skipped=" + skipped + " failed=" + failed);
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
        File parent = fakeFile.getParentFile();
        if (parent != null) {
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
            }
            try {
                PineXposed.onPackageLoad(vPackageName, vProcessName, context.getApplicationInfo(), isFirstApplication, context.getClassLoader());
            } catch (Throwable ignored) {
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
            return iInterface.asBinder();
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
