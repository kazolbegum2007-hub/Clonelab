package top.niunaijun.blackbox.fake.service;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import black.android.app.BRActivityThread;
import black.android.app.BRContextImpl;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.FakeSystemPackages;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.service.base.PkgMethodProxy;
import top.niunaijun.blackbox.fake.service.base.ValueMethodProxy;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Reflector;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.ParceledListSliceCompat;

/**
 * Created by Milk on 3/30/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IPackageManagerProxy extends BinderInvocationStub {
    public static final String TAG = "PackageManagerStub";

    public IPackageManagerProxy() {
        super(BRActivityThread.get().sPackageManager().asBinder());
    }

    @Override
    protected Object getWho() {
        return BRActivityThread.get().sPackageManager();
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        BRActivityThread.get()._set_sPackageManager(proxyInvocation);
        replaceSystemService("package");
        Object systemContext = BRActivityThread.get(BlackBoxCore.mainThread()).getSystemContext();
        PackageManager packageManager = BRContextImpl.get(systemContext).mPackageManager();
        if (packageManager != null) {
            try {
                Reflector.on("android.app.ApplicationPackageManager")
                        .field("mPM")
                        .set(packageManager, proxyInvocation);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    protected void onBindMethod() {
        super.onBindMethod();
        addMethodHook(new ValueMethodProxy("addOnPermissionsChangeListener", 0));
        addMethodHook(new ValueMethodProxy("removeOnPermissionsChangeListener", 0));
        addMethodHook(new PkgMethodProxy("shouldShowRequestPermissionRationale"));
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

    @ProxyMethod("resolveIntent")
    public static class ResolveIntent extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Intent intent = (Intent) args[0];
            String resolvedType = (String) args[1];
            int flags = MethodParameterUtils.toIntValue(args[2]);
            ResolveInfo resolveInfo = BlackBoxCore.getBPackageManager().resolveIntent(intent, resolvedType, flags, BActivityThread.getUserId());
            if (resolveInfo != null) {
                return resolveInfo;
            }
            // Patch 21 (Audit 7 S5-D5): fail closed. An unresolved intent
            // used to fall through to the real host PackageManager, which
            // disclosed host-installed apps (host GMS, the Advertising ID
            // service, Install Referrer) and let the clone reach them.
            // The host is now only consulted when the intent names a
            // package on the explicit isHostPackage allow-list (or a
            // system package — see below); anything else answers null,
            // the same as "no app can handle this".
            String targetPkg = getTargetPackage(intent);
            if (targetPkg != null && AppSystemEnv.isHostPackage(targetPkg)) {
                return method.invoke(who, args);
            }
            if (targetPkg != null && AppSystemEnv.isOpenPackage(targetPkg)) {
                // System package ("android", a WebView provider...): a
                // system component the clone may legitimately need.
                // Ambiguous case — left passing through (see report).
                return method.invoke(who, args);
            }
            if (targetPkg != null) {
                Slog.d(TAG, "S5-D5 deny resolveIntent (unresolved, not host): " + intent);
                return null;
            }
            // Fully implicit intent: no component and no setPackage(), so
            // no target package exists to check against the allow-list.
            // Ambiguous case — left passing through (see report).
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("resolveService")
    public static class ResolveService extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Intent intent = (Intent) args[0];
            String resolvedType = (String) args[1];
            int flags = MethodParameterUtils.toIntValue(args[2]);
            ResolveInfo resolveInfo = BlackBoxCore.getBPackageManager().resolveService(intent, flags, resolvedType, BActivityThread.getUserId());
            if (resolveInfo != null) {
                return resolveInfo;
            }
            // Patch 21 (Audit 7 S5-D5): fail closed, same rule as
            // resolveIntent above. This closes the resolveService door to
            // host GMS / Advertising ID / Install Referrer, which are
            // normally reached with an explicit setPackage() — so their
            // target package is known and the denial fires.
            String targetPkg = getTargetPackage(intent);
            if (targetPkg != null && AppSystemEnv.isHostPackage(targetPkg)) {
                return method.invoke(who, args);
            }
            if (targetPkg != null && AppSystemEnv.isOpenPackage(targetPkg)) {
                // System package: ambiguous case — left passing through
                // (see report).
                return method.invoke(who, args);
            }
            if (targetPkg != null) {
                Slog.d(TAG, "S5-D5 deny resolveService (unresolved, not host): " + intent);
                return null;
            }
            // Fully implicit intent: no target package to check.
            // Ambiguous case — left passing through (see report).
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("setComponentEnabledSetting")
    public static class SetComponentEnabledSetting extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    @ProxyMethod("getPackageInfo")
    public static class GetPackageInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String packageName = (String) args[0];
            int flag = MethodParameterUtils.toIntValue(args[1]);
            // Patch 41: the audit line for getPackageInfo could not say
            // WHICH package was queried (value was just
            // PackageInfo{...}) — attach pkg + flags; the dispatcher
            // consumes this in HookAudit.record(). flags is the raw
            // int (GET_SIGNATURES = 64, GET_META_DATA = 128) — the
            // flag explains PROFILE-vs-REAL flips (see HookAudit).
            HookAudit.setCallContext("pkg=" + packageName + " flags=" + flag);
//            if (ClientSystemEnv.isFakePackage(packageName)) {
//                packageName = BlackBoxCore.getHostPkg();
//            }
            PackageInfo packageInfo = BlackBoxCore.getBPackageManager().getPackageInfo(packageName, flag, BActivityThread.getUserId());
            if (packageInfo == null && flag != 0) {
                // Patch 54: flag-dependent miss — the virtual
                // record exists but this flag variant (e.g.
                // GET_SIGNATURES) does not resolve it, which is
                // how Diagnostics #29's own package read PROFILE
                // 7x / EMPTY 3x / REAL 1x in one audit. Retry
                // with flag 0 so the answer is the same virtual
                // record, not EMPTY/REAL. Signatures stay null
                // on the retried record (PackageManagerCompat
                // only populates them when requested) — the
                // caller asked for them and gets none, which is
                // still better than null (a crash) or the host's
                // real record.
                try {
                    packageInfo = BlackBoxCore.getBPackageManager().getPackageInfo(packageName, 0, BActivityThread.getUserId());
                } catch (Throwable ignored) {
                    // Fall through to the fakes below.
                }
            }
            if (packageInfo != null) {
                return packageInfo;
            }
            // Patch 53: the profile-implied system packages have no
            // virtual record — answer the profile fake instead of
            // leaking the host (WebView, which is host-visible below)
            // or answering EMPTY (vending/GMS, which are not). Only
            // the three names FakeSystemPackages knows can return
            // here; the calling app's own package is never one of
            // them, so its identity is never faked. Null falls
            // through to the old host-visible / null behaviour.
            PackageInfo fakeInfo = FakeSystemPackages.getFakePackageInfo(packageName);
            if (fakeInfo != null) {
                return fakeInfo;
            }
            if (AppSystemEnv.isHostVisiblePackage(packageName)) {
                return method.invoke(who, args);
            }
            // Patch 54: never EMPTY — the deterministic generic
            // fake (see FakeSystemPackages) answers every other
            // package, including the own package when even the
            // flag-0 virtual lookup misses. Only a null/empty
            // name still returns null (there is nothing to fake).
            if (packageName != null && !packageName.isEmpty()) {
                PackageInfo generic = FakeSystemPackages.getGenericFakePackageInfo(packageName);
                if (generic != null) {
                    return generic;
                }
            }
            return null;
        }
    }

    @ProxyMethod("getPackageUid")
    public static class GetPackageUid extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getProviderInfo")
    public static class GetProviderInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ComponentName componentName = (ComponentName) args[0];
            int flags = MethodParameterUtils.toIntValue(args[1]);
            ProviderInfo providerInfo = BlackBoxCore.getBPackageManager().getProviderInfo(componentName, flags, BActivityThread.getUserId());
            if (providerInfo != null)
                return providerInfo;
            if (AppSystemEnv.isHostVisiblePackage(componentName)) {
                return method.invoke(who, args);
            }
            return null;
        }
    }

    @ProxyMethod("getReceiverInfo")
    public static class GetReceiverInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ComponentName componentName = (ComponentName) args[0];
            int flags = MethodParameterUtils.toIntValue(args[1]);
            ActivityInfo receiverInfo = BlackBoxCore.getBPackageManager().getReceiverInfo(componentName, flags, BActivityThread.getUserId());
            if (receiverInfo != null)
                return receiverInfo;
            if (AppSystemEnv.isHostVisiblePackage(componentName)) {
                return method.invoke(who, args);
            }
            return null;
        }
    }

    @ProxyMethod("getActivityInfo")
    public static class GetActivityInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ComponentName componentName = (ComponentName) args[0];
            int flags = MethodParameterUtils.toIntValue(args[1]);
            ActivityInfo activityInfo = BlackBoxCore.getBPackageManager().getActivityInfo(componentName, flags, BActivityThread.getUserId());
            if (activityInfo != null)
                return activityInfo;
            if (AppSystemEnv.isHostVisiblePackage(componentName)) {
                return method.invoke(who, args);
            }
            return null;
        }
    }

    @ProxyMethod("getServiceInfo")
    public static class GetServiceInfo extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ComponentName componentName = (ComponentName) args[0];
            int flags = MethodParameterUtils.toIntValue(args[1]);
            ServiceInfo serviceInfo = BlackBoxCore.getBPackageManager().getServiceInfo(componentName, flags, BActivityThread.getUserId());
            if (serviceInfo != null)
                return serviceInfo;
            if (AppSystemEnv.isHostVisiblePackage(componentName)) {
                return method.invoke(who, args);
            }
            return null;
        }
    }

    @ProxyMethod("getInstalledApplications")
    public static class GetInstalledApplications extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int flags = MethodParameterUtils.toIntValue(args[0]);
            List<ApplicationInfo> installedApplications = BlackBoxCore.getBPackageManager().getInstalledApplications(flags, BActivityThread.getUserId());
            return ParceledListSliceCompat.create(installedApplications);
        }
    }

    @ProxyMethod("getInstalledPackages")
    public static class GetInstalledPackages extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int flags = MethodParameterUtils.toIntValue(args[0]);
            List<PackageInfo> installedPackages = BlackBoxCore.getBPackageManager().getInstalledPackages(flags, BActivityThread.getUserId());
            return ParceledListSliceCompat.create(installedPackages);
        }
    }

    @ProxyMethod("getApplicationInfo")
    public static class GetApplicationInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String packageName = (String) args[0];
            int flags = MethodParameterUtils.toIntValue(args[1]);
//            if (ClientSystemEnv.isFakePackage(packageName)) {
//                packageName = BlackBoxCore.getHostPkg();
//            }
            ApplicationInfo applicationInfo = BlackBoxCore.getBPackageManager().getApplicationInfo(packageName, flags, BActivityThread.getUserId());
            if (applicationInfo != null) {
                return applicationInfo;
            }
            if (AppSystemEnv.isHostVisiblePackage(packageName)) {
                return method.invoke(who, args);
            }
            return null;
        }
    }

    @ProxyMethod("queryContentProviders")
    public static class QueryContentProviders extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int flags = MethodParameterUtils.toIntValue(args[2]);
            List<ProviderInfo> providers = BlackBoxCore.getBPackageManager().
                    queryContentProviders(BActivityThread.getAppProcessName(), BActivityThread.getBUid(), flags, BActivityThread.getUserId());
            return ParceledListSliceCompat.create(providers);
        }
    }

    @ProxyMethod("queryIntentReceivers")
    public static class QueryBroadcastReceivers extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Intent intent = MethodParameterUtils.getFirstParam(args, Intent.class);
            String type = MethodParameterUtils.getFirstParam(args, String.class);
            // toIntValue returns 0 when the argument is missing or null,
            // so a null flags value can never be unboxed into the primitive
            // int below (that NPE crashed WhatsApp Business at startup).
            int flags = MethodParameterUtils.toIntValue(
                    MethodParameterUtils.getFirstParam(args, Number.class));
            List<ResolveInfo> resolves = BlackBoxCore.getBPackageManager().queryBroadcastReceivers(intent, flags, type, BActivityThread.getUserId());
            Slog.d(TAG, "queryIntentReceivers: " + resolves);

            // http://androidxref.com/7.0.0_r1/xref/frameworks/base/core/java/android/app/ApplicationPackageManager.java#872
            if (BuildCompat.isN()) {
                return ParceledListSliceCompat.create(resolves);
            }

            // http://androidxref.com/6.0.1_r10/xref/frameworks/base/core/java/android/app/ApplicationPackageManager.java#699
            return resolves;
        }
    }

    @ProxyMethod("resolveContentProvider")
    public static class ResolveContentProvider extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String authority = (String) args[0];
            int flags = MethodParameterUtils.toIntValue(args[1]);
            ProviderInfo providerInfo = BlackBoxCore.getBPackageManager().resolveContentProvider(authority, flags, BActivityThread.getUserId());
            if (providerInfo == null) {
                return method.invoke(who, args);
            }
            return providerInfo;
        }
    }

    @ProxyMethod("checkPermission")
    public static class CheckPermission extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // 虚拟包名在真实 PMS 中不存在，按宿主包名/uid 查询，
            // 否则 WebView 会认为应用无 INTERNET 权限而禁网（net::ERR_CACHE_MISS）
            MethodParameterUtils.replaceFirstAppPkg(args);
            MethodParameterUtils.replaceAppUid(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("checkUidPermission")
    public static class CheckUidPermission extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceAppUid(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("canRequestPackageInstalls")
    public static class CanRequestPackageInstalls extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getPackagesForUid")
    public static class GetPackagesForUid extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // 兼容 Android 14+：getPackagesForUid 在不同版本上参数形态不同，取第一个 Number 作为 uid
            int uid = MethodParameterUtils.getFirstNumberValue(args);
            if (uid == BlackBoxCore.getHostUid()) {
                uid = BActivityThread.getBUid();
            }
            String[] packagesForUid = BlackBoxCore.getBPackageManager().getPackagesForUid(uid);
            Slog.d(TAG, args[0] + " , " + BActivityThread.getAppProcessName() + " GetPackagesForUid: " + Arrays.toString(packagesForUid));
            return packagesForUid;
        }
    }

    @ProxyMethod("getInstallerPackageName")
    public static class GetInstallerPackageName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // fake google play
            return "com.android.vending";
        }
    }

    @ProxyMethod("getInstallSourceInfo")
    public static class GetInstallSourceInfo extends MethodHook {
        private static final String PLAY_STORE = "com.android.vending";

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 28 (Group 9-2): the modern install-source API
            // (API 30+, the one apps actually use now). InstallSourceInfo
            // does not exist in the SDK 28 stubs, so the value is built
            // by reflection only — never referenced directly. The three
            // package names must agree with getInstallerPackageName
            // above (all com.android.vending, originating null). The
            // hook is registered by method name (ClassInvocationStub
            // dispatches on method.getName()), so on runtimes below API
            // 30 — where IPackageManager has no such method — it simply
            // never fires.
            Object info = createInstallSourceInfo();
            if (info != null) {
                return info;
            }
            // Reflection failed (unexpected constructor shape, hidden-API
            // block, ...): fail open to the real PMS, like the other
            // fall-throughs in this proxy.
            try {
                return method.invoke(who, args);
            } catch (Throwable ignored) {
                return null;
            }
        }

        private static Object createInstallSourceInfo() {
            try {
                Class<?> clazz = Class.forName("android.content.pm.InstallSourceInfo");
                for (Constructor<?> ctor : clazz.getConstructors()) {
                    Object result = tryConstructor(clazz, ctor, false);
                    if (result != null) {
                        return result;
                    }
                    result = tryConstructor(clazz, ctor, true);
                    if (result != null) {
                        return result;
                    }
                }
            } catch (Throwable t) {
                Slog.e(TAG, "getInstallSourceInfo reflection failed", t);
            }
            return null;
        }

        // Builds one InstallSourceInfo from a constructor whose
        // parameters are the three package names (String) plus, on newer
        // releases, the initiating SigningInfo and/or (packageSource,
        // updateOwner). The AOSP constructor's String order differs
        // between releases (initiating/installing/originating), so the
        // null (originating) is tried in the last String slot first,
        // then in the middle slot; the result is only accepted when the
        // public getters read back (vending, vending, null). A
        // constructor with any other parameter shape (e.g. the Parcel
        // one) is skipped.
        private static Object tryConstructor(Class<?> clazz, Constructor<?> ctor, boolean nullInMiddle) {
            try {
                Class<?>[] types = ctor.getParameterTypes();
                int stringCount = 0;
                for (Class<?> type : types) {
                    if (type == String.class) {
                        stringCount++;
                    } else if (type == int.class
                            || "android.content.pm.SigningInfo".equals(type.getName())) {
                        // Fillable: 0 = PACKAGE_SOURCE_STORE, null SigningInfo.
                    } else {
                        return null;
                    }
                }
                if (stringCount != 3) {
                    return null;
                }
                Object[] ctorArgs = new Object[types.length];
                int stringIndex = 0;
                for (int i = 0; i < types.length; i++) {
                    if (types[i] == String.class) {
                        boolean isNullSlot = nullInMiddle ? stringIndex == 1 : stringIndex == 2;
                        ctorArgs[i] = isNullSlot ? null : PLAY_STORE;
                        stringIndex++;
                    } else if (types[i] == int.class) {
                        ctorArgs[i] = 0;
                    } else {
                        ctorArgs[i] = null;
                    }
                }
                Object result = ctor.newInstance(ctorArgs);
                return verifyInstallSourceInfo(clazz, result) ? result : null;
            } catch (Throwable ignored) {
                return null;
            }
        }

        private static boolean verifyInstallSourceInfo(Class<?> clazz, Object info) {
            try {
                String initiating = (String) clazz.getMethod("getInitiatingPackageName").invoke(info);
                String installing = (String) clazz.getMethod("getInstallingPackageName").invoke(info);
                String originating = (String) clazz.getMethod("getOriginatingPackageName").invoke(info);
                return PLAY_STORE.equals(initiating) && PLAY_STORE.equals(installing) && originating == null;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    @ProxyMethod("getSharedLibraries")
    public static class GetSharedLibraries extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // todo
            return ParceledListSliceCompat.create(new ArrayList<>());
        }
    }

    @ProxyMethod("getComponentEnabledSetting")
    public static class getComponentEnabledSetting extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
        }
    }
}
