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

import java.io.File;
import java.lang.reflect.Method;
import java.security.Security;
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
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.entity.am.ReceiverData;
import top.niunaijun.blackbox.entity.pm.InstalledModule;
import top.niunaijun.blackbox.fake.delegate.AppInstrumentation;
import top.niunaijun.blackbox.fake.delegate.ContentProviderDelegate;
import top.niunaijun.blackbox.fake.frameworks.BXposedManager;
import top.niunaijun.blackbox.fake.hook.HookManager;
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
        try {
            CrashHandler.create();
        } catch (Throwable ignored) {
        }

        PackageInfo packageInfo = BlackBoxCore.getBPackageManager().getPackageInfo(packageName, PackageManager.GET_PROVIDERS, BActivityThread.getUserId());
        ApplicationInfo applicationInfo = packageInfo.applicationInfo;
        if (packageInfo.providers == null) {
            packageInfo.providers = new ProviderInfo[]{};
        }
        mProviders.addAll(Arrays.asList(packageInfo.providers));

        Object boundApplication = BRActivityThread.get(BlackBoxCore.mainThread()).mBoundApplication();

        Context packageContext = createPackageContext(applicationInfo);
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
        fakeStorageManagerStatus();
        fakeWidevineDeviceId();
        fakeWlanMac();
        fakeOperatorProperties();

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
            // 业务类尚未加载，把补丁 dex 前插到应用类加载器的 dexElements 头部
            if (packageContext != null) {
                HotfixManager.inject(packageContext.getClassLoader(), packageName, BActivityThread.getUserId());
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
                        if (args != null && args.length > 0
                                && android.media.MediaDrm.PROPERTY_DEVICE_UNIQUE_ID.equals(args[0])) {
                            byte[] fakeId = fakeWidevineId();
                            callFrame.setResult(fakeId);
                            HookAudit.recordPine("MediaDrm.getPropertyByteArray(PROPERTY_DEVICE_UNIQUE_ID)",
                                    "PROFILE", "bytes(" + (fakeId == null ? 0 : fakeId.length) + ")");
                        }
                    } catch (Throwable e) {
                        // S4-D5: never fall through to the real hardware
                        // ID — log, and return the derived fake bytes
                        // (16 zero bytes if even that fails).
                        Slog.e(TAG, "fakeWidevineDeviceId failed", e);
                        try {
                            Object[] args = callFrame.args;
                            if (args != null && args.length > 0
                                    && android.media.MediaDrm.PROPERTY_DEVICE_UNIQUE_ID.equals(args[0])) {
                                try {
                                    callFrame.setResult(fakeWidevineId());
                                } catch (Throwable ignored) {
                                    callFrame.setResult(new byte[16]);
                                }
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
                            // S6-G-10: systemId is the device provisioning
                            // ID — fake it with the same 32-hex derivation
                            // the byte-array hook uses, rendered as hex.
                            // vendor / securityLevel are not identifiers
                            // and pass through unchanged.
                            String fakeId = VirtualUserSettings.effectiveWidevineHex(
                                    getUserId(), VirtualUserSettings.getWidevineId());
                            callFrame.setResult(fakeId);
                            HookAudit.recordPine("MediaDrm.getPropertyString(systemId)",
                                    "PROFILE", fakeId);
                        }
                    } catch (Throwable e) {
                        // S4-D5: same rule as the byte-array hook — log,
                        // and return the derived fake hex, never the real
                        // provisioning ID.
                        Slog.e(TAG, "fakeWidevineDeviceId(getPropertyString) failed", e);
                        try {
                            Object[] args = callFrame.args;
                            if (args != null && args.length > 0
                                    && "systemId".equals(args[0])) {
                                try {
                                    callFrame.setResult(VirtualUserSettings.effectiveWidevineHex(
                                            getUserId(), VirtualUserSettings.getWidevineId()));
                                } catch (Throwable ignored) {
                                    callFrame.setResult("00000000000000000000000000000000");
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
                            if (VirtualUserSettings.effectiveMacAddressBytesForInterface(name) != null) {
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
                        if (name != null && isMacFakedInterface(name)) {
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
     */
    private void fakeOperatorProperties() {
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
                        String fake = fakeOperatorProperty((String) args[0]);
                        if (fake != null) {
                            callFrame.setResult(fake);
                            HookAudit.recordPine("SystemProperties.get(gsm.*)", "PROFILE",
                                    fake.length() > 48 ? fake.substring(0, 48) : fake);
                        } else if (isOperatorPropertyKey((String) args[0])) {
                            // Matching gsm.* key, but there is no profile:
                            // the real value is returned.
                            HookAudit.recordPine("SystemProperties.get(gsm.*)",
                                    "PASSTHROUGH", "-");
                        }
                        // Non-operator keys: no recording (hot path).
                    } catch (Throwable e) {
                        // Hot path — never break a system-property read.
                        // But never hand back the real operator/country
                        // either (Patch 22: also with no profile):
                        // answer "" for a matching key instead.
                        try {
                            Object[] args = callFrame.args;
                            if (args != null && args.length > 0
                                    && args[0] instanceof String
                                    && isOperatorPropertyKey((String) args[0])) {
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
                Slog.e(TAG, "fake operator properties failed (get)", e);
                HookAudit.recordPine("Pine.SystemProperties.get", "ERROR", "install failed: " + e);
            }
            try {
                Pine.hook(getWithDefault, hook);
            } catch (Throwable e) {
                Slog.e(TAG, "fake operator properties failed (get with default)", e);
                HookAudit.recordPine("Pine.SystemProperties.get-with-default", "ERROR", "install failed: " + e);
            }
        } catch (Throwable e) {
            Slog.e(TAG, "fake operator properties failed", e);
            HookAudit.recordPine("Pine.SystemProperties", "ERROR", "install failed: " + e);
        }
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
     * these six keys are ever faked.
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
                } catch (Throwable e) {
                    e.printStackTrace();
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
