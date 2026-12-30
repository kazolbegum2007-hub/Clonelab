package top.niunaijun.blackbox.fake.hook;

import android.util.Log;

import java.util.HashMap;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookHealth;
import top.niunaijun.blackbox.fake.delegate.AppInstrumentation;
import top.niunaijun.blackbox.fake.service.HCallbackProxy;
import top.niunaijun.blackbox.fake.service.IAccessibilityManagerProxy;
import top.niunaijun.blackbox.fake.service.IAccountManagerProxy;
import top.niunaijun.blackbox.fake.service.IActivityClientProxy;
import top.niunaijun.blackbox.fake.service.IActivityManagerProxy;
import top.niunaijun.blackbox.fake.service.ILocaleManagerProxy;
import top.niunaijun.blackbox.fake.service.IActivityTaskManagerProxy;
import top.niunaijun.blackbox.fake.service.IAlarmManagerProxy;
import top.niunaijun.blackbox.fake.service.IAppOpsManagerProxy;
import top.niunaijun.blackbox.fake.service.IAppWidgetManagerProxy;
import top.niunaijun.blackbox.fake.service.IAutofillManagerProxy;
import top.niunaijun.blackbox.fake.service.IConnectivityManagerProxy;
import top.niunaijun.blackbox.fake.service.IContextHubServiceProxy;
import top.niunaijun.blackbox.fake.service.IDeviceIdentifiersPolicyProxy;
import top.niunaijun.blackbox.fake.service.IDevicePolicyManagerProxy;
import top.niunaijun.blackbox.fake.service.IDisplayManagerProxy;
import top.niunaijun.blackbox.fake.service.IFingerprintManagerProxy;
import top.niunaijun.blackbox.fake.service.IGraphicsStatsProxy;
import top.niunaijun.blackbox.fake.service.IJobServiceProxy;
import top.niunaijun.blackbox.fake.service.ILauncherAppsProxy;
import top.niunaijun.blackbox.fake.service.ILocationManagerProxy;
import top.niunaijun.blackbox.fake.service.IMediaRouterServiceProxy;
import top.niunaijun.blackbox.fake.service.IMediaSessionManagerProxy;
import top.niunaijun.blackbox.fake.service.INetworkManagementServiceProxy;
import top.niunaijun.blackbox.fake.service.INotificationManagerProxy;
import top.niunaijun.blackbox.fake.service.IPackageManagerProxy;
import top.niunaijun.blackbox.fake.service.IPermissionManagerProxy;
import top.niunaijun.blackbox.fake.service.IPersistentDataBlockServiceProxy;
import top.niunaijun.blackbox.fake.service.IBluetoothManagerProxy;
import top.niunaijun.blackbox.fake.service.IBluetoothProxy;
import top.niunaijun.blackbox.fake.service.IClipboardProxy;
import top.niunaijun.blackbox.fake.service.IPhoneSubInfoProxy;
import top.niunaijun.blackbox.fake.service.IPowerManagerProxy;
import top.niunaijun.blackbox.fake.service.IShortcutManagerProxy;
import top.niunaijun.blackbox.fake.service.ISubProxy;
import top.niunaijun.blackbox.fake.service.IStorageManagerProxy;
import top.niunaijun.blackbox.fake.service.IStorageStatsManagerProxy;
import top.niunaijun.blackbox.fake.service.ISystemUpdateProxy;
import top.niunaijun.blackbox.fake.service.ITelephonyManagerProxy;
import top.niunaijun.blackbox.fake.service.ITelephonyRegistryProxy;
import top.niunaijun.blackbox.fake.service.IUserManagerProxy;
import top.niunaijun.blackbox.fake.service.IVibratorServiceProxy;
import top.niunaijun.blackbox.fake.service.IVpnManagerProxy;
import top.niunaijun.blackbox.fake.service.IWifiManagerProxy;
import top.niunaijun.blackbox.fake.service.IWifiScannerProxy;
import top.niunaijun.blackbox.fake.service.IWindowManagerProxy;
import top.niunaijun.blackbox.fake.service.context.ContentServiceStub;
import top.niunaijun.blackbox.fake.service.context.RestrictionsManagerStub;
import top.niunaijun.blackbox.fake.service.libcore.OsStub;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;

/**
 * Created by Milk on 3/30/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class HookManager {
    public static final String TAG = "HookManager";

    private static final HookManager sHookManager = new HookManager();

    private final Map<Class<?>, IInjectHook> mInjectors = new HashMap<>();

    public static HookManager get() {
        return sHookManager;
    }

    public void init() {
        // Patch 39: start a hook-health file for this clone start.
        // At doAttachBaseContext time the package is usually still
        // unknown (AppConfig is set later, by initProcess), so
        // HookHealth.begin() with a null package only seeds in
        // memory — the file itself is written once the first record
        // can resolve the package (see HookHealth.tryAutoBeginLocked)
        // or the phase-2 begin() at the top of handleBindApplication.
        // Never throws: a health failure must not break hook setup.
        try {
            HookHealth.begin(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
        } catch (Throwable ignored) {
        }
        if (BlackBoxCore.get().isBlackProcess() || BlackBoxCore.get().isServerProcess()) {
            addInjector(new IDisplayManagerProxy());
            addInjector(new OsStub());
            addInjector(new IActivityManagerProxy());
            addInjector(new IPackageManagerProxy());
            addInjector(new ITelephonyManagerProxy());
            addInjector(new HCallbackProxy());
            addInjector(new IAppOpsManagerProxy());
            addInjector(new INotificationManagerProxy());
            addInjector(new IAlarmManagerProxy());
            addInjector(new IAppWidgetManagerProxy());
            addInjector(new ContentServiceStub());
            addInjector(new IWindowManagerProxy());
            addInjector(new IUserManagerProxy());
            addInjector(new RestrictionsManagerStub());
            addInjector(new IMediaSessionManagerProxy());
            addInjector(new ILocationManagerProxy());
            addInjector(new IStorageManagerProxy());
            addInjector(new ILauncherAppsProxy());
            addInjector(new IJobServiceProxy());
            addInjector(new IAccessibilityManagerProxy());
            addInjector(new ITelephonyRegistryProxy());
            addInjector(new IDevicePolicyManagerProxy());
            addInjector(new IAccountManagerProxy());
            addInjector(new IConnectivityManagerProxy());
            addInjector(new IPhoneSubInfoProxy());
            addInjector(new IMediaRouterServiceProxy());
            addInjector(new IPowerManagerProxy());
            addInjector(new IContextHubServiceProxy());
            addInjector(new IVibratorServiceProxy());
            addInjector(new IPersistentDataBlockServiceProxy());
            addInjector(AppInstrumentation.get());
            /*
            * It takes time to test and enhance the compatibility of WifiManager
            * (only tested in Android 10).
            * commented by BlackBoxing at 2022/03/08
            * */
            addInjector(new IWifiManagerProxy());
            addInjector(new IWifiScannerProxy());
            addInjector(new ISubProxy());
            addInjector(new IBluetoothManagerProxy());
            addInjector(new IBluetoothProxy());
            // Patch 21 (Audit 7 S5-D2): per-virtual-user in-memory clipboard.
            addInjector(new IClipboardProxy());
            // 12.0
            if (BuildCompat.isS()) {
                addInjector(new IActivityClientProxy(null));
                addInjector(new IVpnManagerProxy());
            } else {
                // Patch 39: a gated injector that is never added must
                // still appear in Hook health as SKIPPED, never absent.
                HookHealth.recordSkipped("proxy.IActivityClientProxy", "requires Android 12");
                HookHealth.recordSkipped("proxy.IVpnManagerProxy", "requires Android 12");
            }
            // 11.0
            if (BuildCompat.isR()) {
                addInjector(new IPermissionManagerProxy());
            } else {
                HookHealth.recordSkipped("proxy.IPermissionManagerProxy", "requires Android 11");
            }
            // 13.0
            if (BuildCompat.isTiramisu()) {
                addInjector(new ILocaleManagerProxy());
            } else {
                HookHealth.recordSkipped("proxy.ILocaleManagerProxy", "requires Android 13");
            }
            // 10.0
            if (BuildCompat.isQ()) {
                addInjector(new IActivityTaskManagerProxy());
            } else {
                HookHealth.recordSkipped("proxy.IActivityTaskManagerProxy", "requires Android 10");
            }
            // 9.0
            if (BuildCompat.isPie()) {
                addInjector(new ISystemUpdateProxy());
            } else {
                HookHealth.recordSkipped("proxy.ISystemUpdateProxy", "requires Android 9");
            }
            // 8.0
            if (BuildCompat.isOreo()) {
                addInjector(new IAutofillManagerProxy());
                addInjector(new IDeviceIdentifiersPolicyProxy());
                addInjector(new IStorageStatsManagerProxy());
            } else {
                HookHealth.recordSkipped("proxy.IAutofillManagerProxy", "requires Android 8.0");
                HookHealth.recordSkipped("proxy.IDeviceIdentifiersPolicyProxy", "requires Android 8.0");
                HookHealth.recordSkipped("proxy.IStorageStatsManagerProxy", "requires Android 8.0");
            }
            // 7.1
            if (BuildCompat.isN_MR1()) {
                addInjector(new IShortcutManagerProxy());
            } else {
                HookHealth.recordSkipped("proxy.IShortcutManagerProxy", "requires Android 7.1");
            }
            // 7.0
            if (BuildCompat.isN()) {
                addInjector(new INetworkManagementServiceProxy());
            } else {
                HookHealth.recordSkipped("proxy.INetworkManagementServiceProxy", "requires Android 7.0");
            }
            // 6.0
            if (BuildCompat.isM()) {
                addInjector(new IFingerprintManagerProxy());
                addInjector(new IGraphicsStatsProxy());
            } else {
                HookHealth.recordSkipped("proxy.IFingerprintManagerProxy", "requires Android 6.0");
                HookHealth.recordSkipped("proxy.IGraphicsStatsProxy", "requires Android 6.0");
            }
        }
        // Patch 39: in the host Main process no injector is added at
        // all (the branch above is false) — nothing is recorded, and
        // no health file is written. The host is not a clone; a
        // missing file means "no clone started yet", which is correct.
        injectAll();
    }

    public void checkEnv(Class<?> clazz) {
        IInjectHook iInjectHook = mInjectors.get(clazz);
        if (iInjectHook != null && iInjectHook.isBadEnv()) {
            Log.d(TAG, "checkEnv: " + clazz.getSimpleName() + " is bad env");
            try {
                iInjectHook.injectHook();
                // Patch 46: same SKIPPED-respecting guard as injectAll()
                // (see skippedByInjectHook()) — a re-inject that only
                // recorded SKIPPED must not be rewritten as OK.
                if (!skippedByInjectHook(iInjectHook)
                        && !HookHealth.failedKeys().contains(
                                "proxy." + iInjectHook.getClass().getSimpleName())) {
                    HookHealth.recordOk("proxy." + iInjectHook.getClass().getSimpleName(),
                            "re-injected (bad env) — injectHook() returned");
                }
            } catch (Throwable e) {
                HookHealth.recordFailed("proxy." + iInjectHook.getClass().getSimpleName(), e);
            }
        }
    }

    public void checkAll() {
        for (Class<?> aClass : mInjectors.keySet()) {
            IInjectHook iInjectHook = mInjectors.get(aClass);
            if (iInjectHook != null && iInjectHook.isBadEnv()) {
                Log.d(TAG, "checkEnv: " + aClass.getSimpleName() + " is bad env");
                try {
                    iInjectHook.injectHook();
                    // Patch 46: same SKIPPED-respecting guard as injectAll().
                    if (!skippedByInjectHook(iInjectHook)
                            && !HookHealth.failedKeys().contains(
                                    "proxy." + iInjectHook.getClass().getSimpleName())) {
                        HookHealth.recordOk("proxy." + iInjectHook.getClass().getSimpleName(),
                                "re-injected (bad env) — injectHook() returned");
                    }
                } catch (Throwable e) {
                    HookHealth.recordFailed("proxy." + iInjectHook.getClass().getSimpleName(), e);
                }
            }
        }
    }

    void addInjector(IInjectHook injectHook) {
        mInjectors.put(injectHook.getClass(), injectHook);
    }

    /**
     * Patch 46: did this injector just record SKIPPED from inside
     * injectHook() instead of registering a proxy? The only such
     * case in the repo is ClassInvocationStub's absent-service
     * null-guard (Worker 1): getWho() returns null, it records
     * SKIPPED ("service absent ... proxy not registered") and
     * returns normally. HookHealth has NO status-read API (verified:
     * only record/recordOk/recordSkipped/recordFailed/recordModule/
     * begin/healthFile are public; sResults is private with no
     * getter) and HookHealth.java is out of scope here, so the skip
     * is detected from the injector itself instead of reflecting
     * into HookHealth internals: the guard leaves mBase null, read
     * via getBase() (protected, same package — this class is in
     * top.niunaijun.blackbox.fake.hook, like ClassInvocationStub).
     * mBase == null after a normal return happens ONLY on that skip
     * path (injectHook() assigns mBase = getWho() first; a non-null
     * base always proceeds to proxy creation; nothing clears mBase
     * afterwards). Injectors that are not ClassInvocationStubs
     * (HCallbackProxy, AppInstrumentation, ContentServiceStub,
     * RestrictionsManagerStub) never record SKIPPED from injectHook(),
     * so they are unaffected. Fail-open: any surprise returns false, i.e.
     * the old recordOk behaviour.
     */
    private static boolean skippedByInjectHook(IInjectHook injectHook) {
        try {
            if (injectHook instanceof ClassInvocationStub) {
                return ((ClassInvocationStub) injectHook).getBase() == null;
            }
        } catch (Throwable ignored) {
            // Fail open: fall through to the old behaviour.
        }
        return false;
    }

    void injectAll() {
        for (IInjectHook value : mInjectors.values()) {
            // Patch 39: record the REGISTRATION result of every binder
            // proxy. A proxy has no install() — injectHook() IS its
            // install — so OK here means "proxy registered", FAILED
            // means the proxy never hooked anything (and therefore no
            // call of it can ever appear in Hook audit). The reason
            // says so on the line itself. HookHealth never throws.
            String key = "proxy." + value.getClass().getSimpleName();
            try {
                Slog.d(TAG, "hook: " + value);
                value.injectHook();
                // Patch 46: do NOT overwrite a SKIPPED recorded inside
                // injectHook() with OK — the proxy was never
                // registered, so OK would be a lie. A throw still
                // records FAILED below, exactly as before.
                // Patch 132: never overwrite a FAILED recorded
                // inside injectHook (annotation instantiation).
                if (!skippedByInjectHook(value)
                        && !HookHealth.failedKeys().contains(key)) {
                    HookHealth.recordOk(key,
                            "injectHook() returned (binder proxy registered; calls are audited in Hook audit)");
                }
            } catch (Throwable e) {
                Slog.d(TAG, "hook error: " + value);
                HookHealth.recordFailed(key, e);
            }
        }
    }
}
