package top.niunaijun.blackbox.fake.service;

import android.Manifest;
import android.app.ActivityManager;
import android.app.IServiceConnection;
import android.content.ComponentName;
import android.content.IIntentReceiver;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.os.IBinder;
import android.os.IInterface;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import black.android.app.BRActivityManagerNative;
import black.android.app.BRActivityManagerOreo;
import black.android.app.BRLoadedApkReceiverDispatcher;
import black.android.app.BRLoadedApkReceiverDispatcherInnerReceiver;
import black.android.content.BRContentProviderNative;
import black.android.content.pm.BRUserInfo;
import black.android.util.BRSingleton;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.core.GmsCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.entity.am.RunningAppProcessInfo;
import top.niunaijun.blackbox.entity.am.RunningServiceInfo;
import top.niunaijun.blackbox.fake.delegate.ContentProviderDelegate;
import top.niunaijun.blackbox.fake.delegate.InnerReceiverDelegate;
import top.niunaijun.blackbox.fake.delegate.ServiceConnectionDelegate;
import top.niunaijun.blackbox.fake.frameworks.BActivityManager;
import top.niunaijun.blackbox.fake.frameworks.BPackageManager;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch125BatteryRamHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ScanClass;
import top.niunaijun.blackbox.fake.service.base.PkgMethodProxy;
import top.niunaijun.blackbox.fake.service.context.providers.ContentProviderStub;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.proxy.record.ProxyBroadcastRecord;
import top.niunaijun.blackbox.proxy.record.ProxyPendingRecord;
import top.niunaijun.blackbox.utils.ComponentUtils;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Reflector;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.WebViewRendererSlots;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.ParceledListSliceCompat;
import top.niunaijun.blackbox.utils.compat.TaskDescriptionCompat;

import static android.content.pm.PackageManager.GET_META_DATA;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;

/**
 * Created by Milk on 3/30/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
@ScanClass(ActivityManagerCommonProxy.class)
public class IActivityManagerProxy extends ClassInvocationStub {
    public static final String TAG = "ActivityManagerStub";

    // Patch 100 (F5): binders whose bind went through the host
    // pass-through path (real AMS, no delegate ever created) — so an
    // unbind with no delegate is EXPECTED for them and must not warn.
    // Weak keys: a dead binder drops out on its own, the set never grows.
    private static final Set<IBinder> sHostPassThroughBinders =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<IBinder, Boolean>()));

    // Patch 102 (item 5, guest half): the once-per-process guard
    // for logRendererResolverStateOnce() below — set BEFORE the
    // probe runs, so a concurrent second renderer bind cannot
    // start a second 40-call probe.
    private static volatile boolean sRendererResolverStateLogged;

    // Patch 100 (F1): one-line identity for a ServiceConnection in
    // bind/unbind logs — class + identity hash, never toString()
    // (a connection's toString could run app code).
    private static String connDesc(IServiceConnection connection) {
        if (connection == null) {
            return "null";
        }
        return connection.getClass().getName() + "@"
                + Integer.toHexString(System.identityHashCode(connection));
    }

    // Patch 100 (F1): flags arg (args[5]) as hex, or "?" when the
    // args do not carry a numeric flags value on this Android version.
    private static String flagsHex(Object[] args) {
        if (args != null && args.length > 5 && args[5] instanceof Number) {
            return Long.toHexString(((Number) args[5]).longValue());
        }
        return "?";
    }

    // Patch 101 (Fix 1): WebView renderer-service class prefix — the
    // same prefix WebViewRendererSlots uses (its SERVICE_PREFIX is
    // private, so it is repeated here rather than reached for).
    private static final String WEBVIEW_RENDERER_SERVICE_PREFIX =
            "org.chromium.content.app.SandboxedProcessService";

    // Patch 101 (Fix 1): true when the bind target is a WebView
    // renderer service (SandboxedProcessService0..39). Only these
    // binds get the non-stub guard below — every other open-package
    // pass-through keeps exactly the old behaviour (see the hook).
    private static boolean isWebViewRendererService(Intent intent) {
        if (intent == null || intent.getComponent() == null) {
            return false;
        }
        String className = intent.getComponent().getClassName();
        return className != null && className.startsWith(WEBVIEW_RENDERER_SERVICE_PREFIX);
    }

    // Patch 101 (Fix 1): true when the intent names a host stub
    // (ProxyService$PN in the host package) — the only thing the
    // real AMS may ever be handed. ActiveServices.bindService
    // returns the INPUT intent unchanged when virtual resolution
    // fails, so a non-stub package name here means "no virtual
    // bind happened", not "here is a stub".
    private static boolean isHostStubIntent(Intent intent) {
        if (intent == null || intent.getComponent() == null) {
            return false;
        }
        return BlackBoxCore.getHostPkg().equals(intent.getComponent().getPackageName());
    }

    // Patch 101 (Fix 1, repair): the effective target AFTER
    // resolution. An implicit intent that resolves to a renderer
    // service gets its component set from resolveInfo AFTER the
    // guard below (the setComponent call inside the proxyIntent
    // != null branch), so the explicit-component check alone
    // would miss it and the old AMS path would still run. The
    // resolved service name closes that hole: same prefix, same
    // narrow scope, no new behaviour for any other target.
    // resolveInfo.serviceInfo is non-null here — the hook nulls
    // resolveInfo when serviceInfo is null, just above — the
    // extra null checks are belt-and-braces only.
    private static boolean resolvesToWebViewRendererService(ResolveInfo resolveInfo) {
        return resolveInfo != null && resolveInfo.serviceInfo != null
                && resolveInfo.serviceInfo.name != null
                && resolveInfo.serviceInfo.name.startsWith(WEBVIEW_RENDERER_SERVICE_PREFIX);
    }

    // Patch 102 (item 5, guest half): log the virtual resolver
    // state for WebView renderer services once per process, on the
    // first renderer bind this process attempts. The :black-side
    // "Patch101 webview services" line is only visible in a full
    // logcat that catches a :black start; this line fires in the
    // GUEST process (Mako/vcam — this hook runs there, see the
    // Patch100 BindService lines in mylog #5/#7), so a mylog taken
    // while the app runs proves the synthetic registration worked
    // (40/40) — or shows exactly which indices are still missing
    // — without any :black start in the window. Once per process
    // (40 getServiceInfo calls, each one binder IPC to :black,
    // only on the first renderer bind); best effort — a failure
    // here must never change the bind outcome.
    private static void logRendererResolverStateOnce(int userId) {
        if (sRendererResolverStateLogged) {
            return;
        }
        sRendererResolverStateLogged = true;
        try {
            int present = 0;
            StringBuilder missing = new StringBuilder();
            for (int i = 0; i < 40; i++) {
                boolean has = BlackBoxCore.getBPackageManager().getServiceInfo(
                        new ComponentName("com.google.android.webview",
                                "org.chromium.content.app.SandboxedProcessService" + i),
                        0, userId) != null;
                if (has) {
                    present++;
                } else {
                    if (missing.length() > 0) {
                        missing.append(",");
                    }
                    missing.append(i);
                }
            }
            Log.d(TAG, "Patch102 BindService: renderer resolver state: "
                    + present + "/40 (missing=" + (missing.length() == 0 ? "none" : missing.toString()) + ")");
        } catch (Throwable ignored) {
            // Diagnostic only — the bind proceeds exactly as before.
        }
    }

    @Override
    protected Object getWho() {
        Object iActivityManager = null;
        if (BuildCompat.isOreo()) {
            iActivityManager = BRActivityManagerOreo.get().IActivityManagerSingleton();
        } else if (BuildCompat.isL()) {
            iActivityManager = BRActivityManagerNative.get().gDefault();
        }
        return BRSingleton.get(iActivityManager).get();
    }

    @Override
    protected void inject(Object base, Object proxy) {
        Object iActivityManager = null;
        if (BuildCompat.isOreo()) {
            iActivityManager = BRActivityManagerOreo.get().IActivityManagerSingleton();
        } else if (BuildCompat.isL()) {
            iActivityManager = BRActivityManagerNative.get().gDefault();
        }
        BRSingleton.get(iActivityManager)._set_mInstance(proxy);
    }

    @Override
    public boolean isBadEnv() {
        return getProxyInvocation() != getWho();
    }

    @Override
    protected void onBindMethod() {
        super.onBindMethod();
        addMethodHook(new PkgMethodProxy("getAppStartMode"));
        addMethodHook(new PkgMethodProxy("setAppLockedVerifying"));
        addMethodHook(new PkgMethodProxy("reportJunkFromApp"));
    }

    // AuditFix ISO-03: a virtual provider was acquirable by any
    // other clone app in the same virtual user; exported and
    // read/write permissions were never checked, and the shared
    // host UID made provider-side enforceCallingPermission pass.
    // Allow own package, exported providers with no permission,
    // and exported permission-protected providers only when the
    // caller package at least requests every named permission
    // in the virtual package manager. Residual: the virtual PM
    // never populates requestedPermissionsFlags granted bits
    // (PackageManagerCompat leaves them zero), so requested is
    // not proof of granted and signature-level permissions are
    // not certificate-checked here.
    private static boolean providerAcquireAllowed(
            ProviderInfo info, String auth) {
        String caller = BActivityThread.getAppPackageName();
        if (info.packageName != null
                && info.packageName.equals(caller)) {
            return true;
        }
        // URI-grant providers (FileProvider) are normally
        // exported=false; blocking them breaks file sharing.
        if (info.grantUriPermissions) {
            return true;
        }
        if (!info.exported) {
            Patch126Marker.mark("ProviderAcquire.blocked",
                    "EMPTY", auth + " caller=" + caller
                            + " owner=" + info.packageName
                            + " exported=false");
            return false;
        }
        // Phase 10 repair: android:permission may surface only
        // as the hidden ProviderInfo.permission field, not split
        // into read/write. compileSdk 28 has no such public
        // field, so read it by reflection (build error fix).
        String basePermission = null;
        try {
            Object value = ProviderInfo.class
                    .getField("permission").get(info);
            if (value instanceof String) {
                basePermission = (String) value;
            }
        } catch (Throwable ignored) {
        }
        String readPermission = info.readPermission != null
                ? info.readPermission : basePermission;
        String writePermission = info.writePermission != null
                ? info.writePermission : basePermission;
        if (readPermission == null && writePermission == null) {
            // Re-audit: <path-permission> alone still protects.
            if (info.pathPermissions != null
                    && info.pathPermissions.length > 0) {
                Patch126Marker.mark("ProviderAcquire.blocked",
                        "EMPTY", auth + " caller=" + caller
                                + " owner=" + info.packageName
                                + " pathPermission");
                return false;
            }
            return true;
        }
        try {
            PackageInfo callerInfo = BlackBoxCore
                    .getBPackageManager().getPackageInfo(caller,
                            PackageManager.GET_PERMISSIONS,
                            BActivityThread.getUserId());
            String[] requested = callerInfo == null ? null
                    : callerInfo.requestedPermissions;
            boolean readOk = readPermission == null
                    || requestsPermission(requested,
                            readPermission);
            boolean writeOk = writePermission == null
                    || requestsPermission(requested,
                            writePermission);
            if (readOk && writeOk) {
                return true;
            }
        } catch (Throwable ignored) {
            // Deny below.
        }
        Patch126Marker.mark("ProviderAcquire.blocked", "EMPTY",
                auth + " caller=" + caller + " owner="
                        + info.packageName + " permission");
        return false;
    }

    private static boolean requestsPermission(
            String[] requested, String permission) {
        if (requested == null) {
            return false;
        }
        for (String item : requested) {
            if (permission.equals(item)) {
                return true;
            }
        }
        return false;
    }

    @ProxyMethod("getContentProvider")
    public static class GetContentProvider extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Exception {
            int authIndex = getAuthIndex();
            Object auth = args[authIndex];
            Object content = null;

            if (auth instanceof String) {
                if (ProxyManifest.isProxy((String) auth)) {
                    return method.invoke(who, args);
                }

                if (BuildCompat.isQ()) {
                    args[1] = BlackBoxCore.getHostPkg();
                }

                // Patch266: Google clone apps may acquire the CLONE's
                // own gservices provider. The wrapping stub answers
                // every GSF operation with profile/empty data, so
                // neither real provider is ever queried.
                if ("com.google.android.gsf.gservices".equals(auth)
                        && GmsCore.isGoogleAppOrService(
                                BActivityThread.getAppPackageName())) {
                    Object served = acquireCloneGservices(who, method,
                            args, authIndex, (String) auth);
                    if (served != null) {
                        return served;
                    }
                }
                if (ContentProviderStub.isIdentityAuthority((String) auth)) {
                    // Patch136 audit fix: GAID/OAID/GSF provider
                    // never acquired, host pass-through included;
                    // call() on it handed back the host id.
                    Patch126Marker.mark("GaidPaths.blocked", "EMPTY",
                            auth + " getContentProvider denied");
                    return null;
                }
                if (auth.equals("settings") || auth.equals("media") || auth.equals("downloads") || auth.equals("telephony") || auth.equals("com.android.providers.media.documents") || auth.equals("com.android.externalstorage.documents") || auth.equals("com.android.providers.downloads.documents")) {
                    content = method.invoke(who, args);
                    ContentProviderDelegate.update(content, (String) auth);
                    return content;
                } else {
                    Log.d(TAG, "hook getContentProvider: " + auth);

                    ProviderInfo providerInfo = BlackBoxCore.getBPackageManager().resolveContentProvider((String) auth, GET_META_DATA, BActivityThread.getUserId());
                    // 宿主直通：目标 Provider 属于直通应用时，交给真实系统，
                    // 由 guest 直接拿到宿主应用的 provider（容器内没有它的实例）。
                    if (providerInfo != null && AppSystemEnv.isHostPackage(providerInfo.packageName)) {
                        Log.d(TAG, "HostPassThrough provider: " + auth);
                        return method.invoke(who, args);
                    }
                    if (providerInfo == null) {
//                        Log.d(TAG, "hook system: " + auth);
//                        Object invoke = method.invoke(who, args);
//                        if (invoke != null) {
//                            Object provider = Reflector.with(invoke)
//                                    .field("provider")
//                                    .get();
//                            if (provider != null && !(provider instanceof Proxy)) {
//                                Reflector.with(invoke)
//                                        .field("provider")
//                                        .set(new SettingsProviderStub().wrapper((IInterface) provider, BlackBoxCore.getHostPkg()));
//                            }
//                        }
                        return null;
                    }

                    // AuditFix ISO-03: exported/permission check
                    // before initProcess/acquire (see helper).
                    if (!providerAcquireAllowed(providerInfo,
                            (String) auth)) {
                        return null;
                    }
                    Log.d(TAG, "hook app: " + auth);
                    IBinder providerBinder = null;
                    if (BActivityThread.getAppPid() != -1) {
                        AppConfig appConfig = BlackBoxCore.getBActivityManager().initProcess(providerInfo.packageName, providerInfo.processName, BActivityThread.getUserId());
                        if (appConfig.bpid != BActivityThread.getAppPid()) {
                            providerBinder = BlackBoxCore.getBActivityManager().acquireContentProviderClient(providerInfo);
                        }
                        args[authIndex] = ProxyManifest.getProxyAuthorities(appConfig.bpid);
                        args[getUserIndex()] = BlackBoxCore.getHostUserId();
                    }
                    if (providerBinder == null)
                        return null;

                    content = method.invoke(who, args);
                    Reflector.with(content)
                            .field("info")
                            .set(providerInfo);
                    // Patch 83: pass the CALLER's own virtual uid
                    // (BActivityThread.getBUid() — this process) so the
                    // stub fixes the call's AttributionSource uid to
                    // the actual caller, matching what the
                    // provider-side hook resolves per call
                    // (NativeCore.getCallingUid -> getBUidByPid).
                    // Patch 82 passed the provider process's
                    // callingBUid (the starter's uid) instead — in
                    // the normal pattern the provider saw itself
                    // (10002) instead of Mako (10001) and vcam's
                    // enforceCaller denied the query (#13).
                    Reflector.with(content)
                            .field("provider")
                            .set(new ContentProviderStub().wrapper(BRContentProviderNative.get().asInterface(providerBinder), BActivityThread.getAppPackageName(), BActivityThread.getBUid(), (String) auth));
                }

                return content;
            }
            return method.invoke(who, args);
        }

        /** Patch266: virtual gservices only; null keeps the old denial. */
        private Object acquireCloneGservices(Object who, Method method,
                Object[] args, int authIndex, String auth) {
            Object originalAuth = args[authIndex];
            Object originalUser = args[getUserIndex()];
            String fail;
            try {
                ProviderInfo info = BlackBoxCore.getBPackageManager()
                        .resolveContentProvider(auth, GET_META_DATA,
                                BActivityThread.getUserId());
                if (info == null) {
                    fail = "not installed in clone";
                } else if (AppSystemEnv.isHostPackage(info.packageName)) {
                    fail = "host pass-through refused";
                } else if (!providerAcquireAllowed(info, auth)) {
                    fail = "permission";
                } else if (BActivityThread.getAppPid() == -1) {
                    fail = "no app pid";
                } else {
                    AppConfig appConfig = BlackBoxCore.getBActivityManager()
                            .initProcess(info.packageName, info.processName,
                                    BActivityThread.getUserId());
                    IBinder binder = null;
                    if (appConfig != null
                            && appConfig.bpid != BActivityThread.getAppPid()) {
                        binder = BlackBoxCore.getBActivityManager()
                                .acquireContentProviderClient(info);
                    }
                    if (binder == null) {
                        fail = "virtual binder null";
                    } else {
                        args[authIndex] = ProxyManifest.getProxyAuthorities(appConfig.bpid);
                        args[getUserIndex()] = BlackBoxCore.getHostUserId();
                        Object content = method.invoke(who, args);
                        if (content == null) {
                            fail = "proxy holder null";
                        } else {
                            Reflector.with(content).field("info").set(info);
                            Reflector.with(content).field("provider")
                                    .set(new ContentProviderStub().wrapper(
                                            BRContentProviderNative.get().asInterface(binder),
                                            BActivityThread.getAppPackageName(),
                                            BActivityThread.getBUid(), auth));
                            Patch126Marker.mark("Patch266.GservicesServed",
                                    "BY_DESIGN", "clone provider, caller="
                                            + BActivityThread.getAppPackageName());
                            return content;
                        }
                    }
                }
            } catch (Throwable e) {
                fail = String.valueOf(e);
            }
            args[authIndex] = originalAuth;
            args[getUserIndex()] = originalUser;
            Patch126Marker.mark("Patch266.GservicesFail", "EMPTY", fail);
            return null;
        }

        private int getAuthIndex() {
            // 10.0
            if (BuildCompat.isQ()) {
                return 2;
            } else {
                return 1;
            }
        }

        private int getUserIndex() {
            return getAuthIndex() + 1;
        }
    }

    /**
     * Patch 126 item 1.38: getContentProviderExternal had no
     * hook, so a guest could acquire host providers the
     * getContentProvider path already denies, contacts,
     * calendar, SMS and call log included. The same allow
     * list as getContentProvider applies: settings, media,
     * telephony and the documents providers pass, virtual
     * providers take the initProcess plus proxy authority
     * plus ContentProviderStub path, everything else answers
     * null. Image
     * picking goes through the documents and media
     * authorities, which stay open.
     */
    @ProxyMethod("getContentProviderExternal")
    public static class GetContentProviderExternal extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Exception {
            String auth = null;
            int authIndex = -1;
            if (args != null) {
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof String) {
                        auth = (String) args[i];
                        authIndex = i;
                        break;
                    }
                }
            }
            if (auth == null) {
                return method.invoke(who, args);
            }
                // Patch163: sensitive provider acquire passes;
                // stub guard serves empty, null crashed callers.
            if (ContentProviderStub.isIdentityAuthority(auth)) {
                Patch126Marker.mark("GaidPaths.blocked", "EMPTY",
                        auth + " getContentProviderExternal denied");
                return null;
            }
            if (ProxyManifest.isProxy(auth)
                    || auth.equals("settings") || auth.equals("media")
                    || auth.equals("downloads")
                    || auth.equals("telephony")
                    || auth.equals("com.android.providers.media.documents")
                    || auth.equals("com.android.externalstorage.documents")
                    || auth.equals("com.android.providers.downloads.documents")) {
                Patch126Marker.mark("ProviderExternal.served",
                        "BY_DESIGN", auth);
                Object content = method.invoke(who, args);
                ContentProviderDelegate.update(content, auth);
                return content;
            }
            ProviderInfo providerInfo = null;
            try {
                providerInfo = BlackBoxCore
                        .getBPackageManager().resolveContentProvider(
                                auth, GET_META_DATA,
                                BActivityThread.getUserId());
            } catch (Throwable ignored) {
                // Deny below.
            }
            if (providerInfo != null
                    && AppSystemEnv.isHostPackage(
                            providerInfo.packageName)) {
                Patch126Marker.mark("ProviderExternal.served",
                        "BY_DESIGN", auth + " host pass through");
                return method.invoke(who, args);
            }
            if (providerInfo != null) {
                // AuditFix ISO-03: same exported/permission
                // check as getContentProvider.
                if (!providerAcquireAllowed(providerInfo, auth)) {
                    return null;
                }
                // Audit fix (B2): a virtual provider must take
                // the same path as GetContentProvider above:
                // initProcess for the provider package, acquire
                // its client binder, ask the real AMS only for
                // the proxy authority, then wrap the binder in
                // ContentProviderStub and stamp the virtual
                // ProviderInfo. Calling the real AMS with the
                // virtual authority directly (the old code)
                // could never resolve inside the container and
                // leaked the query to the host provider table.
                try {
                    IBinder providerBinder = null;
                    if (BActivityThread.getAppPid() != -1) {
                        AppConfig appConfig = BlackBoxCore
                                .getBActivityManager().initProcess(
                                        providerInfo.packageName,
                                        providerInfo.processName,
                                        BActivityThread.getUserId());
                        if (appConfig != null
                                && appConfig.bpid
                                        != BActivityThread
                                                .getAppPid()) {
                            providerBinder = BlackBoxCore
                                    .getBActivityManager()
                                    .acquireContentProviderClient(
                                            providerInfo);
                        }
                        if (providerBinder != null) {
                            args[authIndex] = ProxyManifest
                                    .getProxyAuthorities(
                                            appConfig.bpid);
                            int userIndex = authIndex + 1;
                            if (userIndex < args.length
                                    && args[userIndex]
                                            instanceof Number) {
                                args[userIndex] = Integer.valueOf(
                                        BlackBoxCore
                                                .getHostUserId());
                            }
                        }
                    }
                    if (providerBinder == null) {
                        Patch126Marker.mark(
                                "ProviderExternal.fallback",
                                "EMPTY",
                                auth + " virtual binder null");
                        return null;
                    }
                    Object content = method.invoke(who, args);
                    if (content == null) {
                        Patch126Marker.mark(
                                "ProviderExternal.fallback",
                                "EMPTY",
                                auth + " proxy holder null");
                        return null;
                    }
                    Reflector.with(content)
                            .field("info")
                            .set(providerInfo);
                    Reflector.with(content)
                            .field("provider")
                            .set(new ContentProviderStub().wrapper(
                                    BRContentProviderNative.get()
                                            .asInterface(
                                                    providerBinder),
                                    BActivityThread
                                            .getAppPackageName(),
                                    BActivityThread.getBUid(),
                                    auth));
                    Patch126Marker.mark("ProviderExternal.served",
                            "PROFILE", auth + " virtual wrapped");
                    return content;
                } catch (Throwable e) {
                    Patch126Marker.mark("ProviderExternal.fallback",
                            "EMPTY", auth + " virtual "
                                    + e.getClass().getSimpleName());
                    return null;
                }
            }
            // Contacts, calendar, SMS, call log and every other
            // authority the virtual package manager cannot
            // resolve stay denied, exactly as getContentProvider.
            Patch126Marker.mark("ProviderExternal.deny", "EMPTY",
                    auth);
            return null;
        }
    }

    /**
     * Patch 21 (Audit 7 S5-D5): the package an intent names, if it names
     * one — an explicit component first, else setPackage(). Null for a
     * fully implicit intent, whose target cannot be checked against the
     * isHostPackage allow-list.
     */
    private static String getTargetPackage(Intent intent) {
        if (intent == null) {
            return null;
        }
        ComponentName componentName = intent.getComponent();
        if (componentName != null) {
            return componentName.getPackageName();
        }
        return intent.getPackage();
    }

    @ProxyMethod("startService")
    public static class StartService extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Intent intent = (Intent) args[1];
            String resolvedType = (String) args[2];
            ResolveInfo resolveInfo = BlackBoxCore.getBPackageManager().resolveService(intent, 0, resolvedType, BActivityThread.getUserId());
            // Patch 60 (review R6): a ResolveInfo with a null
            // serviceInfo (package not installed for this user, or
            // hidden) is treated exactly like an unresolved service
            // — fail closed below, never dereference serviceInfo.
            if (resolveInfo != null && resolveInfo.serviceInfo == null) {
                resolveInfo = null;
            }
            // 宿主直通：直通应用的 Service 不在容器内虚拟化，直接交给真实系统
            if (resolveInfo != null && AppSystemEnv.isHostPackage(resolveInfo.serviceInfo.packageName)) {
                Log.d(TAG, "HostPassThrough startService: " + intent);
                return method.invoke(who, args);
            }
            if (resolveInfo == null) {
                // Patch 21 (Audit 7 S5-D5): fail closed. An unresolved
                // service used to fall through to the real host system,
                // which let a clone start host services (host GMS, the
                // Advertising ID service, Install Referrer) that no
                // virtual user should reach. Now the host is only reached
                // when the intent names a package on the explicit
                // isHostPackage allow-list (or a system package — see
                // below); anything else fails with null, the same answer
                // the framework gives for a service that does not exist.
                String targetPkg = getTargetPackage(intent);
                if (targetPkg != null && AppSystemEnv.isHostPackage(targetPkg)) {
                    Log.d(TAG, "HostPassThrough startService (unresolved): " + intent);
                    return method.invoke(who, args);
                }
                if (targetPkg != null && AppSystemEnv.isOpenPackage(targetPkg)) {
                    // System package ("android", a WebView provider...):
                    // a system service the clone may legitimately need.
                    // Ambiguous case — left passing through (see report).
                    return method.invoke(who, args);
                }
                if (targetPkg != null) {
                    Log.d(TAG, "S5-D5 deny startService (unresolved, not host): " + intent);
                    return null;
                }
                // Fully implicit intent: no component and no setPackage(),
                // so no target package exists to check against the
                // allow-list. Ambiguous case — left passing through (see
                // report). (The framework itself rejects implicit
                // startService calls before they reach AMS, so this
                // branch is near-unreachable in practice.)
                return method.invoke(who, args);
            }

            int requireForegroundIndex = getRequireForeground();
            boolean requireForeground = false;
            if (requireForegroundIndex != -1) {
                requireForeground = (boolean) args[requireForegroundIndex];
            }
            return BlackBoxCore.getBActivityManager().startService(intent, resolvedType, requireForeground, BActivityThread.getUserId());
        }

        public int getRequireForeground() {
            if (BuildCompat.isOreo()) {
                return 3;
            }
            return -1;
        }
    }

    @ProxyMethod("stopService")
    public static class StopService extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Intent intent = (Intent) args[1];
            String resolvedType = (String) args[2];
            return BlackBoxCore.getBActivityManager().stopService(intent, resolvedType, BActivityThread.getUserId());
        }
    }

    @ProxyMethod("stopServiceToken")
    public static class StopServiceToken extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ComponentName componentName = (ComponentName) args[0];
            IBinder token = (IBinder) args[1];
            BlackBoxCore.getBActivityManager().stopServiceToken(componentName, token, BActivityThread.getUserId());
            return true;
        }
    }

    @ProxyMethod("bindService")
    public static class BindService extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 92, Diagnostics #27: Chromium binds its renderer with
            // bindIsolatedService, which ORs Context.BIND_EXTERNAL_SERVICE
            // (0x80000000, hidden) into the flags arg (args[5]). The real AMS
            // derives isBindExternal from that bit and rejects any target not
            // declared android:externalService — our ProxyService$PN stubs
            // never are, and must not be (AMS would run the stub as a real
            // isolated process, where it cannot reach the :black server and
            // onBind would return null). Strip the bit so the bind proceeds
            // as an ordinary virtual service bind into :pN. The renderer
            // then runs non-isolated in :pN (same UID as the guest).
            // args[5] is Integer on older AIDL (int flags) and Long on
            // API 31+ (long flags) — preserve the original boxed type so
            // the reflective invoke matches the interface method.
            if (args != null && args.length > 5 && args[5] instanceof Number) {
                long flags = ((Number) args[5]).longValue();
                long stripped = flags & ~0x80000000L; // Context.BIND_EXTERNAL_SERVICE
                if (stripped != flags) {
                    args[5] = (args[5] instanceof Long) ? stripped : (int) stripped;
                    Log.d(TAG, "Patch92: stripped BIND_EXTERNAL_SERVICE from bindService flags");
                }
            }
            Intent intent = (Intent) args[2];
            String resolvedType = (String) args[3];
            IServiceConnection connection = (IServiceConnection) args[4];

            // WebView 渲染进程槽位：provider 声明了一池 SandboxedProcessService0..N，
            // Chromium 在每个进程内都从 0 号开始挑，于是容器里多个 guest 进程会撞在同一个
            // 服务实例上，第二个 guest 的渲染进程永远起不来（cr_ChildProcessService 报
            // "Service is already bound by pid X"）。这里按 guest 进程加偏移，各占一段。
            Intent remapped = WebViewRendererSlots.remapIntent(intent);
            if (remapped != null) {
                args[2] = remapped;
                intent = remapped;
            }

            int userId = intent.getIntExtra("_B_|_UserId", -1);
            userId = userId == -1 ? BActivityThread.getUserId() : userId;
            ResolveInfo resolveInfo = BlackBoxCore.getBPackageManager().resolveService(intent, 0, resolvedType, userId);
            // Patch 60 (review R6): a ResolveInfo with a null
            // serviceInfo (package not installed for this user, or
            // hidden) is treated exactly like an unresolved service
            // — never dereference serviceInfo below.
            if (resolveInfo != null && resolveInfo.serviceInfo == null) {
                resolveInfo = null;
            }
            // 宿主直通：直通应用的 Service 绑定请求直接交给真实系统，
            // 否则 guest 会绑定到容器里的副本（或什么都不发生）。
            if (resolveInfo != null && AppSystemEnv.isHostPackage(resolveInfo.serviceInfo.packageName)) {
                Log.d(TAG, "HostPassThrough bindService: " + intent);
                if (connection != null) {
                    // Patch 100 (F5): remember this binder so the
                    // unbind hook knows a missing delegate is expected
                    // here, not a failed bind.
                    sHostPassThroughBinders.add(connection.asBinder());
                }
                return method.invoke(who, args);
            }
            if (resolveInfo != null || AppSystemEnv.isOpenPackage(intent.getComponent())) {
                // Patch 102 (item 5, guest half): once per process,
                // log the resolver state for renderer binds — the
                // guest-visible proof the synthetic registration
                // worked. Runs before the virtual bind; the probe
                // reads the resolver, it never changes it.
                if (isWebViewRendererService(intent)
                        || resolvesToWebViewRendererService(resolveInfo)) {
                    logRendererResolverStateOnce(userId);
                }
                Intent proxyIntent = BlackBoxCore.getBActivityManager().bindService(intent,
                        connection == null ? null : connection.asBinder(),
                        resolvedType,
                        userId);
                // Patch 100 (F1): one line per virtual bind — intent,
                // flags, connection identity, whether a delegate
                // already exists for it, and whether the virtual bind
                // produced a proxy intent. Read together with the F3
                // forgetServiceDispatcher lines, this is what proves
                // (or refutes) the double-unbind-after-failed-bind
                // theory on the phone. Diagnostic only: no behaviour
                // change in this block beyond the logging.
                Log.d(TAG, "Patch100 BindService: intent=" + intent
                        + " flags=0x" + flagsHex(args)
                        + " conn=" + connDesc(connection)
                        + " delegate=" + (connection == null ? "null-conn"
                                : (ServiceConnectionDelegate.getDelegate(connection.asBinder()) != null ? "hit" : "none"))
                        + " proxyIntent=" + (proxyIntent == null ? "null" : proxyIntent.getComponent()));
                // Patch 101 (Fix 1): verify the virtual bind actually
                // produced a host stub BEFORE the real AMS is invoked.
                // ActiveServices.bindService returns the INPUT intent
                // unchanged when virtual resolution fails (mylog #4:
                // SandboxedProcessService4/5 resolve to null, so
                // proxyIntent came back as the ORIGINAL Chromium
                // intent), and the old code trusted it as a stub and
                // handed it to the real AMS — which rejects a plain
                // (non-external) bind to an externalService=true
                // service (AOSP 16 throws SecurityException
                // "BIND_EXTERNAL_SERVICE required …"; this vivo ROM
                // answers 0). A non-stub proxyIntent for a WebView
                // renderer service therefore fails closed HERE, with
                // a distinct log line, and the real AMS is never
                // called. Scope is deliberately narrow: only
                // SandboxedProcessService* targets are guarded.
                // Genuine open-system-package pass-through (e.g.
                // package "android") is untouched — for those, a
                // non-stub proxyIntent still takes the old path
                // below. The real unblock for the renderer bind is
                // Fix 2 (the virtual resolver must know Service4/5
                // so a stub is produced at all); this guard only
                // stops the invalid AMS call. Patch 101 repair:
                // the target check also covers the RESOLVED service
                // name, so an implicit intent that resolves to a
                // renderer service (its component is set from
                // resolveInfo after this guard) is guarded too.
                boolean nonStubRendererBind = proxyIntent != null
                        && (isWebViewRendererService(intent)
                                || resolvesToWebViewRendererService(resolveInfo))
                        && !isHostStubIntent(proxyIntent);
                if (nonStubRendererBind) {
                    Log.w(TAG, "Patch101 BindService: virtual bind returned NON-STUB intent for " + intent
                            + " (proxyIntent=" + proxyIntent.getComponent()
                            + ") — real AMS NOT called; fail-closed return 0");
                }
                if (proxyIntent != null && !nonStubRendererBind) {
                    if (connection != null) {
                        if (intent.getComponent() == null && resolveInfo != null) {
                            intent.setComponent(new ComponentName(resolveInfo.serviceInfo.packageName, resolveInfo.serviceInfo.name));
                        }
                        // Patch 100 (F2): the delegate is created ONLY
                        // for a bind that actually produced a proxy
                        // intent. A failed virtual bind (proxyIntent
                        // null) used to create a delegate anyway
                        // (createProxy ran before this check), so a
                        // failed bind still registered a delegate that
                        // a later unbind would find and swap in.
                        IServiceConnection proxy = ServiceConnectionDelegate.createProxy(connection, intent);
                        args[4] = proxy;
                        // Patch 100 (F2): the old mConnection swap is
                        // DELETED (was here). It wrote a
                        // ServiceConnectionDelegate (an
                        // IServiceConnection.Stub, NOT a
                        // ServiceConnection) into
                        // ServiceDispatcher.mConnection (declared
                        // ServiceConnection): if it ever landed, the
                        // first connected() delivery would throw
                        // NoSuchMethodError on the main thread. It was
                        // masked only because onBind always returned
                        // null before any connected() could be
                        // delivered. The delegate already forwards
                        // connected() to the original InnerConnection,
                        // which delivers through the dispatcher's own
                        // untouched mConnection — no replacement write
                        // is needed or safe.
                    }
                    args[2] = proxyIntent;
                    Object amsResult = method.invoke(who, args);
                    Log.d(TAG, "Patch100 BindService: AMS returned " + amsResult + " for " + intent);
                    return amsResult;
                }
            }
            // Patch 21 (Audit 7 S5-D5): verified fail-closed, no change
            // needed here. When virtual resolution returns null (and the
            // target is neither a host package nor an open system
            // package) this returns 0 ("bind failed") instead of invoking
            // the real host AMS. The only method.invoke() above runs with
            // the virtual proxy intent, never the original one.
            // Patch 101 (Fix 1 correction): that last sentence was
            // FALSE for WebView renderer binds — ActiveServices
            // .bindService returns the input intent on resolution
            // failure, so method.invoke() DID run with the original
            // Chromium intent (mylog #4, AMS returned 0). The
            // nonStubRendererBind guard above is what makes it true
            // for renderer binds now; non-renderer open-package
            // pass-through still invokes with the original intent,
            // as before, by design.
            // Patch 100 (F1/F6): the fail-closed return 0 is KEPT
            // (correct answer for an unresolvable service; F3 makes it
            // safe) — but it is now logged with the intent, so the
            // phone log shows exactly which bind failed.
            Log.w(TAG, "Patch100 BindService: fail-closed return 0 (no virtual bind) for " + intent
                    + " conn=" + connDesc(connection));
            return 0;
        }

        @Override
        protected boolean isEnable() {
            return BlackBoxCore.get().isBlackProcess() || BlackBoxCore.get().isServerProcess();
        }
    }

    // 10.0
    @ProxyMethod("bindIsolatedService")
    public static class BindIsolatedService extends BindService {
        @Override
        protected Object beforeHook(Object who, Method method, Object[] args) throws Throwable {
            // instanceName
            args[6] = null;
            return super.beforeHook(who, method, args);
        }
    }

    // Android 16：ContextImpl 改调 bindServiceInstance（原 bindIsolatedService）。
    // 未 hook 时虚拟服务 Intent 会透传给真实 AMS 被拒（返回 -1），
    // ContextImpl 转成 SecurityException: Not allowed to bind to service
    @ProxyMethod("bindServiceInstance")
    public static class BindServiceInstance extends BindService {
        @Override
        protected Object beforeHook(Object who, Method method, Object[] args) throws Throwable {
            // instanceName
            args[6] = null;
            return super.beforeHook(who, method, args);
        }
    }

    @ProxyMethod("unbindService")
    public static class UnbindService extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IServiceConnection iServiceConnection = (IServiceConnection) args[0];
            if (iServiceConnection == null) {
                return method.invoke(who, args);
            }
            BlackBoxCore.getBActivityManager().unbindService(iServiceConnection.asBinder(), BActivityThread.getUserId());
            ServiceConnectionDelegate delegate = ServiceConnectionDelegate.getDelegate(iServiceConnection.asBinder());
            if (delegate != null) {
                args[0] = delegate;
            } else if (!sHostPassThroughBinders.contains(iServiceConnection.asBinder())) {
                // Patch 100 (F5): no delegate for a bind that did NOT
                // go through the host pass-through path — the bind
                // either failed closed (return 0, F1 line above) or
                // never went through this proxy. Logged, not silently
                // passed through: this is the fingerprint of the
                // double-unbind-after-failed-bind path. The real AMS
                // unbind below still runs with the original connection.
                Slog.w(TAG, "Patch100 UnbindService: no delegate for conn=" + connDesc(iServiceConnection)
                        + " (not a host-passthrough bind — bind may have failed closed or never went through the proxy)");
            }
            return method.invoke(who, args);
        }

        @Override
        protected boolean isEnable() {
            // Patch 100 (F4): same gate as BindService
            // (isBlackProcess() || isServerProcess()). Before this,
            // UnbindService used the default (black process only), so
            // in :black binds were proxied but unbinds passed through
            // with the original InnerConnection while real AMS held
            // the delegate — the virtual ConnectedServiceRecord leaked.
            return BlackBoxCore.get().isBlackProcess() || BlackBoxCore.get().isServerProcess();
        }
    }

    @ProxyMethod("getRunningAppProcesses")
    public static class GetRunningAppProcesses extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            RunningAppProcessInfo runningAppProcesses = BActivityManager.get().getRunningAppProcesses(BActivityThread.getAppPackageName(), BActivityThread.getUserId());
            if (runningAppProcesses == null) {
                return new ArrayList<>();
            }
            return runningAppProcesses.mAppProcessInfoList;
        }
    }

    @ProxyMethod("getServices")
    public static class GetServices extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            RunningServiceInfo runningServices = BActivityManager.get().getRunningServices(BActivityThread.getAppPackageName(), BActivityThread.getUserId());
            if (runningServices == null) {
                return new ArrayList<>();
            }
            return runningServices.mRunningServiceInfoList;
        }
    }

    @ProxyMethod("getIntentSender")
    public static class GetIntentSender extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int type = (int) args[0];
            Intent[] intents = (Intent[]) args[getIntentsIndex(args)];
            MethodParameterUtils.replaceFirstAppPkg(args);

            // Patch263: remember what the shadow hides.
            Intent activityTarget = null;
            for (int i = 0; i < intents.length; i++) {
                Intent intent = intents[i];
                switch (type) {
                    case ActivityManagerCompat.INTENT_SENDER_ACTIVITY:
                        Intent shadow = new Intent();
                        shadow.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.getProxyPendingActivity(BActivityThread.getAppPid())));
                        ProxyPendingRecord.saveStub(shadow, intent, BActivityThread.getUserId());
                        activityTarget = intent;
                        intents[i] = shadow;
                        break;
                }
            }
            IInterface invoke = (IInterface) method.invoke(who, args);
            if (invoke != null) {
                String[] packagesForUid = BPackageManager.get().getPackagesForUid(BActivityThread.getCallingBUid());
                if (packagesForUid.length < 1) {
                    packagesForUid = new String[]{BlackBoxCore.getHostPkg()};
                }
                BlackBoxCore.getBActivityManager().getIntentSender(invoke.asBinder(), packagesForUid[0], BActivityThread.getCallingBUid());
                if (activityTarget != null) {
                    BlackBoxCore.getBActivityManager()
                            .setIntentSenderTarget(invoke.asBinder(), activityTarget);
                }
            }
            return invoke;
        }

        private int getIntentsIndex(Object[] args) {
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Intent[]) {
                    return i;
                }
            }
            if (BuildCompat.isR()) {
                return 6;
            } else {
                return 5;
            }
        }
    }

    @ProxyMethod("getPackageForIntentSender")
    public static class getPackageForIntentSender extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IInterface invoke = (IInterface) args[0];
            return BlackBoxCore.getBActivityManager().getPackageForIntentSender(invoke.asBinder());
        }
    }

    @ProxyMethod("getUidForIntentSender")
    public static class getUidForIntentSender extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IInterface invoke = (IInterface) args[0];
            return BlackBoxCore.getBActivityManager().getUidForIntentSender(invoke.asBinder());
        }
    }

    // AuditFix GMS-PI: Android 14+ PendingIntent creator
    // reads go through getInfoForIntentSender, which was
    // not proxied: real AMS returns null for virtual
    // tokens and PendingIntent NPEs (log __6 GMS crash).
    // Answer from the recorded virtual creator; never
    // null, never host identity.
    @ProxyMethod("getInfoForIntentSender")
    public static class getInfoForIntentSender extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IInterface invoke = (IInterface) args[0];
            String pkg = BlackBoxCore.getBActivityManager()
                    .getPackageForIntentSender(invoke.asBinder());
            int uid = BlackBoxCore.getBActivityManager()
                    .getUidForIntentSender(invoke.asBinder());
            if (pkg == null) {
                pkg = top.niunaijun.blackbox.app.BActivityThread
                        .getAppPackageName();
            }
            if (uid < 0) {
                uid = top.niunaijun.blackbox.app.BActivityThread
                        .getFakeUid();
            }
            Class<?> infoClass = Class.forName(
                    "android.app.ActivityManager$PendingIntentInfo");
            java.lang.reflect.Constructor<?> ctor = infoClass
                    .getDeclaredConstructor(String.class, int.class,
                            boolean.class, int.class);
            ctor.setAccessible(true);
            return ctor.newInstance(pkg, Integer.valueOf(uid),
                    Boolean.TRUE, Integer.valueOf(2));
        }
    }

    @ProxyMethod("getIntentSenderWithSourceToken")
    public static class GetIntentSenderWithSourceToken extends GetIntentSender {
    }

    @ProxyMethod("getIntentSenderWithFeature")
    public static class GetIntentSenderWithFeature extends GetIntentSender {
    }

    @ProxyMethod("broadcastIntentWithFeature")
    public static class BroadcastIntentWithFeature extends BroadcastIntent {
    }

    @ProxyMethod("broadcastIntent")
    public static class BroadcastIntent extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int intentIndex = getIntentIndex(args);
            Intent intent = (Intent) args[intentIndex];
            String resolvedType = (String) args[intentIndex + 1];
            Intent proxyIntent = BlackBoxCore.getBActivityManager().sendBroadcast(intent, resolvedType, BActivityThread.getUserId());
            if (proxyIntent != null) {
                proxyIntent.setExtrasClassLoader(BActivityThread.getAppClassLoader());
                ProxyBroadcastRecord.saveStub(proxyIntent, intent, BActivityThread.getUserId());
                args[intentIndex] = proxyIntent;
            }
            // ignore permission
            for (int i = 0; i < args.length; i++) {
                Object o = args[i];
                if (o instanceof String[]) {
                    args[i] = null;
                }
            }
            return method.invoke(who, args);
        }

        int getIntentIndex(Object[] args) {
            for (int i = 0; i < args.length; i++) {
                Object arg = args[i];
                if (arg instanceof Intent) {
                    return i;
                }
            }
            return 1;
        }
    }

    @ProxyMethod("unregisterReceiver")
    public static class unregisterReceiver extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("finishReceiver")
    public static class finishReceiver extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("publishService")
    public static class PublishService extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("peekService")
    public static class PeekService extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceLastAppPkg(args);
            Intent intent = (Intent) args[0];
            String resolvedType = (String) args[1];
            IBinder peek = BlackBoxCore.getBActivityManager().peekService(intent, resolvedType, BActivityThread.getUserId());
            return peek;
        }
    }

    // todo
    @ProxyMethod("sendIntentSender")
    public static class SendIntentSender extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    // android 10
    @ProxyMethod("registerReceiverWithFeature")
    public static class RegisterReceiverWithFeature extends RegisterReceiver {
    }

    @ProxyMethod("registerReceiver")
    public static class RegisterReceiver extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            int receiverIndex = getReceiverIndex();
            if (args[receiverIndex] != null) {
                IIntentReceiver intentReceiver = (IIntentReceiver) args[receiverIndex];
                IIntentReceiver proxy = InnerReceiverDelegate.createProxy(intentReceiver);

                WeakReference<?> weakReference = BRLoadedApkReceiverDispatcherInnerReceiver.get(intentReceiver).mDispatcher();
                if (weakReference != null) {
                    BRLoadedApkReceiverDispatcher.get(weakReference.get())._set_mIIntentReceiver(proxy);
                }

                args[receiverIndex] = proxy;
            }
            // Patch 130/131: previously the receiver permission was
            // nulled, letting any app broadcast into clones. Patch
            // 130 kept any android.*/com.android.* permission, but
            // normal/dangerous ones (INTERNET, BLUETOOTH_CONNECT,
            // ...) are holdable by any sender. Keep the original
            // ONLY if it is a protected system/GMS permission;
            // gate missing/custom/normal/dangerous/unknown behind
            // the host signature permission (own UID + system).
            // Bounds-checked: a short args array must not crash
            // registerReceiver, and if the slot is absent we leave
            // the call untouched rather than guess.
            int permIndex = getPermissionIndex();
            if (permIndex >= 0 && permIndex < args.length) {
                Object permObj = args[permIndex];
                String perm = permObj instanceof String ? (String) permObj : null;
                String gatePerm = ComponentUtils.resolveReceiverPermission(
                        BlackBoxCore.getContext(), perm, BlackBoxCore.getHostPkg());
                if (perm != null && !perm.equals(gatePerm)) {
                    Slog.d(TAG, "Patch131 dynamic receiver permission gated: " + perm);
                }
                args[permIndex] = gatePerm;
            }
            Object result = method.invoke(who, args);
            // Patch 125: the sticky intent returned at register
            // time is how most apps read battery state. Scrub a
            // copy here; live deliveries are scrubbed in
            // InnerReceiverDelegate. Non battery sticky intents
            // return unchanged.
            if (result instanceof Intent) {
                return Patch125BatteryRamHook.scrubBatteryIntent(
                        (Intent) result);
            }
            return result;
        }

        public int getReceiverIndex() {
            if (BuildCompat.isS()) {
                return 4;
            } else if (BuildCompat.isR()) {
                return 3;
            }
            return 2;
        }

        public int getPermissionIndex() {
            if (BuildCompat.isS()) {
                return 6;
            } else if (BuildCompat.isR()) {
                return 5;
            }
            return 4;
        }
    }

    @ProxyMethod("grantUriPermission")
    public static class GrantUriPermission extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceLastUid(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("setServiceForeground")
    public static class setServiceForeground extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
//            if (args[0] instanceof ComponentName) {
//                args[0] = new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.getProxyService(BActivityThread.getAppPid()));
//            }
//            return method.invoke(who, args);
            return 0;
        }
    }

    @ProxyMethod("getHistoricalProcessExitReasons")
    public static class getHistoricalProcessExitReasons extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return ParceledListSliceCompat.create(new ArrayList<>());
        }
    }

    // Patch 166: IActivityManager.getMemoryInfo fills the out
    // MemoryInfo. The public ActivityManager.getMemoryInfo is
    // profile-faked by Patch125, but a direct AIDL caller hit
    // the unknown-getter fail-closed and got an untouched
    // (zero) MemoryInfo. Fill the same profile values here;
    // never delegate, the real answer is the host's RAM.
    @ProxyMethod("getMemoryInfo")
    public static class getMemoryInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0
                    && args[0] instanceof ActivityManager.MemoryInfo) {
                ActivityManager.MemoryInfo info =
                        (ActivityManager.MemoryInfo) args[0];
                int totalMb = VirtualUserSettings.effectiveTotalRamMB();
                if (totalMb > 0) {
                    long fakeTotal =
                            ((long) totalMb * 1024L - 262144L) * 1024L;
                    if (fakeTotal > 0) {
                        info.totalMem = fakeTotal;
                        info.availMem = (long) (fakeTotal * 0.45d);
                        info.threshold = fakeTotal / 16L;
                        info.lowMemory = false;
                    }
                }
            }
            return null;
        }
    }

    // Patch 172: getMyMemoryState fills the out
    // RunningAppProcessInfo with the clone's own identity
    // (guest package, own pid, fake uid, foreground), never
    // the host process the real service would report.
    @ProxyMethod("getMyMemoryState")
    public static class getMyMemoryState extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0
                    && args[0] instanceof ActivityManager
                            .RunningAppProcessInfo) {
                ActivityManager.RunningAppProcessInfo info =
                        (ActivityManager.RunningAppProcessInfo) args[0];
                String pkg = BActivityThread.getAppPackageName();
                info.pid = android.os.Process.myPid();
                info.uid = BActivityThread.getBUid();
                info.processName = pkg;
                info.pkgList = pkg == null
                        ? new String[0] : new String[]{pkg};
                info.importance = ActivityManager
                        .RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
                info.importanceReasonCode = ActivityManager
                        .RunningAppProcessInfo.REASON_UNKNOWN;
                info.lru = 0;
            }
            return null;
        }
    }

    @ProxyMethod("getCurrentUser")
    public static class getCurrentUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object blackBox = BRUserInfo.get()._new(BActivityThread.getUserId(), "BlackBox", BRUserInfo.get().FLAG_PRIMARY());
            return blackBox;
        }
    }

    @ProxyMethod("checkPermission")
    public static class checkPermission extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceAppUid(args);
            String permission = (String) args[0];
            if (permission.equals(Manifest.permission.ACCOUNT_MANAGER)
                    || permission.equals(Manifest.permission.SEND_SMS)) {
                return PackageManager.PERMISSION_GRANTED;
            }
            return method.invoke(who, args);
        }
    }

    /**
     * Android 16 起 checkSelfPermission 走 ActivityManager.checkPermissionForDevice，
     * 与旧 checkPermission 同样需要把虚拟 uid 映射为宿主 uid，
     * 否则 WebView 判定应用无 INTERNET 权限而禁网（net::ERR_CACHE_MISS）。
     */
    @ProxyMethod("checkPermissionForDevice")
    public static class checkPermissionForDevice extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceAppUid(args);
            // Patch265: same ACCOUNT_MANAGER grant as checkPermission above.
            // Newer Android asks here instead, so a guest authenticator
            // refused addAccount and never answered (black screen).
            if (args != null && args.length > 0
                    && Manifest.permission.ACCOUNT_MANAGER.equals(args[0])) {
                android.util.Log.e("Patch265", "Patch265.AccountPermission granted");
                return PackageManager.PERMISSION_GRANTED;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("checkUriPermission")
    public static class checkUriPermission extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return PERMISSION_GRANTED;
        }
    }

    // for < Android 10
    @ProxyMethod("setTaskDescription")
    public static class SetTaskDescription extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ActivityManager.TaskDescription td = (ActivityManager.TaskDescription) args[1];
            args[1] = TaskDescriptionCompat.fix(td);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("setRequestedOrientation")
    public static class setRequestedOrientation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable e) {
                e.printStackTrace();
            }
            return 0;
        }
    }

    @ProxyMethod("registerUidObserver")
    public static class registerUidObserver extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    @ProxyMethod("unregisterUidObserver")
    public static class unregisterUidObserver extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    @ProxyMethod("updateConfiguration")
    public static class updateConfiguration extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }
}
