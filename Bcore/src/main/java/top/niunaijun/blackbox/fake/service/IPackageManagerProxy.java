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
import black.android.content.pm.BRParceledListSlice;
import black.android.app.BRContextImpl;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.FakeSystemPackages;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.Patch122PathHide;
import top.niunaijun.blackbox.core.GmsCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch124ChromiumPackageHook;
import top.niunaijun.blackbox.fake.hook.Patch125Marker;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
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
        // Patch 126 item 1.39: narrow host deny hooks for the
        // package manager methods that had no hook and could
        // name host user apps or the host package itself.
        String[] patch126Deny = new String[]{
                "isPackageAvailable", "getPackageGids",
                "checkSignatures", "getNameForUid",
                "getPackagesHoldingPermissions",
                "getPersistentApplications",
                "queryInstrumentation", "getPackageInstaller",
                "getApplicationEnabledSetting",
        };
        for (String name : patch126Deny) {
            addMethodHook(name, new Patch126PmDenyHook(name));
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

    /**
     * Patch 91, Diagnostics #26: is the caller on this thread Chromium
     * initializing WebView (AwContents init)? Chromium's ApkInfo asks
     * PackageManager for the EMBEDDING app's own package with flags 0
     * (PackageUtils.getPackageInfo(appInstalledPackageName, 0)) and
     * dereferences the result unconditionally — a null there is a
     * guaranteed FATAL (NPE on getLongVersionCode()). The stack scan
     * is best-effort: any error defaults to false, so the host-package
     * deny below still stands for every non-Chromium caller.
     */
    private static boolean isChromiumInitCaller() {
        try {
            StackTraceElement[] stack = Thread.currentThread().getStackTrace();
            if (stack == null) {
                return false;
            }
            for (StackTraceElement element : stack) {
                String className = element.getClassName();
                if (className != null && className.startsWith("org.chromium.")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // Default to false: the deny stands.
        }
        return false;
    }

    /**
     * Patch 124 (item A): Chromium host-package query answered
     * with the GUEST record. ApkInfo only reads versionCode from
     * this record and dereferences it unconditionally, so the
     * answer must never be null: guest virtual record first,
     * real host record as fallback, null only if both fail
     * (caller then falls through to the normal chain, whose
     * virtual host branch answers the real host record).
     */
    private static PackageInfo chromiumGuestPackageInfo(int flag) {
        try {
            String guest = Patch124ChromiumPackageHook.safeGuestPackage();
            if (guest == null || guest.isEmpty()
                    || guest.equals(BlackBoxCore.getHostPkg())) {
                return null;
            }
            PackageInfo info = BlackBoxCore.getBPackageManager()
                    .getPackageInfo(guest, flag, BActivityThread.getUserId());
            if (info == null && flag != 0) {
                info = BlackBoxCore.getBPackageManager()
                        .getPackageInfo(guest, 0, BActivityThread.getUserId());
            }
            if (info != null) {
                Patch122PathHide.hidePackageInfo(info);
                Patch124ChromiumPackageHook.mark(
                        "guest-record-served-packageinfo", guest,
                        "chromium-host-query");
            } else {
                Patch124ChromiumPackageHook.mark(
                        "guest-record-missing-packageinfo", guest,
                        "fallback-guest-record-null");
            }
            return info;
        } catch (Throwable e) {
            Patch124ChromiumPackageHook.mark(
                    "guest-record-error-packageinfo",
                    Patch124ChromiumPackageHook.safeGuestPackage(),
                    "fallback-" + e.getClass().getSimpleName());
            return null;
        }
    }

    private static android.content.pm.ApplicationInfo chromiumGuestApplicationInfo(int flags) {
        try {
            String guest = Patch124ChromiumPackageHook.safeGuestPackage();
            if (guest == null || guest.isEmpty()
                    || guest.equals(BlackBoxCore.getHostPkg())) {
                return null;
            }
            android.content.pm.ApplicationInfo info = BlackBoxCore
                    .getBPackageManager().getApplicationInfo(
                            guest, flags, BActivityThread.getUserId());
            if (info == null && flags != 0) {
                info = BlackBoxCore.getBPackageManager()
                        .getApplicationInfo(guest, 0,
                                BActivityThread.getUserId());
            }
            if (info != null) {
                Patch122PathHide.hideInPlace(info);
                Patch124ChromiumPackageHook.mark(
                        "guest-record-served-applicationinfo", guest,
                        "chromium-host-query");
            } else {
                Patch124ChromiumPackageHook.mark(
                        "guest-record-missing-applicationinfo", guest,
                        "fallback-guest-record-null");
            }
            return info;
        } catch (Throwable e) {
            Patch124ChromiumPackageHook.mark(
                    "guest-record-error-applicationinfo",
                    Patch124ChromiumPackageHook.safeGuestPackage(),
                    "fallback-" + e.getClass().getSimpleName());
            return null;
        }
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
                // Patch 122: hide host name in own-package paths.
                Patch122PathHide.hideResolveInfo(resolveInfo);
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
            // Patch 126 item 1.17: fully implicit intent. The
            // host answer is kept only when it is a virtual
            // package, an allow listed package or a system
            // handler, the same rule the Patch 125 implicit
            // query merge uses. A host user app as the default
            // handler answers null instead of naming it.
            return patch126FilterResolve(method, who, args,
                    "resolveIntent");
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
                Patch122PathHide.hideResolveInfo(resolveInfo);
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
            // Patch 126 item 1.17: same implicit rule as
            // resolveIntent above.
            return patch126FilterResolve(method, who, args,
                    "resolveService");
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
            // Patch 91: context FIRST — before the host-package deny
            // below, so the queried package + flags are recorded on
            // EVERY path (deny, exemption, null). Diagnostics #26's
            // null lines named no package because the deny returned
            // before the old setCallContext call site.
            HookAudit.setCallContext("pkg=" + packageName + " flags=" + flag);
            // Patch 72 (R25): the host package is NOT in the virtual
            // installed list — the service's host-pkg branch would
            // answer the REAL host record here (real version, uid,
            // sourceDir), and the clone can learn the host package
            // name from its own process name (hostPkg + ":p" + bPid).
            // A clone asking about the host package gets null ("not
            // installed"), exactly like any other non-virtual
            // package. The service branch itself stays untouched:
            // host-side callers (CloneLab UI) depend on it, and this
            // proxy only runs in clone processes. Slog, not
            // recordPine: a probe is rare, and it matches the S5-D5
            // deny precedent in this file.
            // Patch 91, Diagnostics #26 — Chromium carve-out: Chromium
            // ApkInfo self-queries its embedding package during
            // AwContents init; a null here is a guaranteed FATAL,
            // while the host package name is already visible to the
            // clone via its own process name. Only a stack containing
            // an org.chromium.* frame skips the deny; every other
            // caller still gets null. The fall-through below consults
            // the virtual PM, whose host branch returns the REAL host
            // record (BPackageManagerService.getPackageInfo).
            // Patch 109 (OnePlus Nord CE 2 Lite, Android 14): the deny
            // now applies only AFTER the clone bind completes
            // (isInit). Before that, the only caller asking about the
            // host package is the FRAMEWORK itself during stub-process
            // bind — ActivityThread.handleBindApplication's preload-
            // fonts step queries getApplicationInfo(hostPkg,
            // GET_META_DATA) through this proxy and dereferences
            // info.metaData with NO null check, so the R25 null was a
            // guaranteed FATAL on OxygenOS Android 14 (every clone
            // launch died in :p0 bind, App info/Close dialog, clone
            // never started). Pre-bind there is no clone app to hide
            // the host from, so the query is answered directly from
            // the real PM (same method.invoke pattern as the Patch 90
            // WebView exemption below — no binder round-trip to the
            // :black server during framework bind). Once bind
            // completes (mBoundApplication set, before clone
            // providers/Application run) the deny is exactly as
            // before — clone-runtime hiding unchanged on every
            // Android version.
            // Patch 124 (item A): Chromium asking about the host
            // package gets the GUEST record (version/label of the
            // embedding guest, as on a real phone); fallback is
            // the real host record — never null (ApkInfo NPE).
            if (BlackBoxCore.getHostPkg().equals(packageName)
                    && isChromiumInitCaller()) {
                PackageInfo guestInfo = chromiumGuestPackageInfo(flag);
                if (guestInfo != null) {
                    return guestInfo;
                }
                try {
                    Object real = method.invoke(who, args);
                    if (real != null) {
                        Patch124ChromiumPackageHook.mark(
                                "fallback-host-record-served",
                                Patch124ChromiumPackageHook.safeGuestPackage(),
                                "fallback-guest-record-unavailable");
                        return real;
                    }
                } catch (Throwable e) {
                    Patch124ChromiumPackageHook.mark(
                            "fallback-host-invoke-failed",
                            Patch124ChromiumPackageHook.safeGuestPackage(),
                            "fallback-" + e.getClass().getSimpleName());
                    // Fall through to the normal chain below.
                }
            }
            if (BlackBoxCore.getHostPkg().equals(packageName) && !isChromiumInitCaller()) {
                if (!BActivityThread.currentActivityThread().isInit()) {
                    try {
                        Object real = method.invoke(who, args);
                        if (real != null) {
                            return real;
                        }
                    } catch (Throwable ignored) {
                        // Fall through to the normal chain below.
                    }
                } else {
                    Slog.d(TAG, "R25 deny getPackageInfo (host package): " + packageName);
                    return null;
                }
            }
            // Patch 90 (PRIMARY FIX — Diagnostics #25): WebView provider
            // packages NEVER get a virtual or fake record. Patch 89
            // meant the real install to make this hook return the real
            // record, but the install went to phantom user -1, so the
            // virtual lookup returned null and the P53 fake below
            // answered instead (v124.0.6562.72, fictional sourceDir,
            // no FLAG_INSTALLED / signatures / metaData) — and
            // WebViewFactory threw MissingWebViewPackageException.
            // A factory-level hook cannot conjure a loadable provider
            // from that fake; the ONLY correct answer is the REAL host
            // record, which the host-visible fall-through already
            // returns (webview is host-visible, AppSystemEnv).
            // So: exempt every WebView package (isWebViewPackage —
            // all 10 provider + Trichrome names) up front, before
            // the virtual-PM consult. If the host has no such
            // provider (variant absent), invoke returns null and the
            // chain below runs — with the P53 / common fakes still
            // skipped for WebView, so the answer is null ("not
            // installed"), never a fake.
            if (AppSystemEnv.isWebViewPackage(packageName)) {
                try {
                    Object real = method.invoke(who, args);
                    if (real != null) {
                        return real;
                    }
                } catch (Throwable ignored) {
                    // Fall through to the normal chain below.
                }
            }
            // Patch 41: the audit line for getPackageInfo could not say
            // WHICH package was queried (value was just
            // PackageInfo{...}) — attach pkg + flags; the dispatcher
            // consumes this in HookAudit.record(). flags is the raw
            // int (GET_SIGNATURES = 64, GET_META_DATA = 128) — the
            // flag explains PROFILE-vs-REAL flips (see HookAudit).
            // Patch 91: the setCallContext call itself moved to the
            // TOP of this hook (before the host-package deny) — this
            // comment stays where the context is consumed, below.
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
                // Patch 122: caller-owned binder copy; rewrite
                // own-package storage paths (redirect-backed).
                Patch122PathHide.hidePackageInfo(packageInfo);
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
            // Patch 90: WebView is EXEMPT from this fake (second layer
            // under the top-of-hook exemption above, for the path
            // where the host call returned null) — the fake is what
            // broke WebViewFactory in Diagnostics #25.
            PackageInfo fakeInfo = null;
            if (!AppSystemEnv.isWebViewPackage(packageName)) {
                fakeInfo = FakeSystemPackages.getFakePackageInfo(packageName);
            }
            if (fakeInfo != null) {
                // Patch 126: Play Store and Play services
                // signature copy. A guest asking with
                // GET_SIGNATURES or GET_SIGNING_CERTIFICATES
                // gets the real Google signing certificate
                // copied from the host record into the fake
                // record. The host record itself, with its
                // real version and paths, is never returned.
                // Any failure leaves the fake record without
                // signatures and marks the fallback; a wrong
                // invented signature is never served.
                if (FakeSystemPackages.isSignatureCopyPackage(
                        packageName)
                        && (flag & (PackageManager.GET_SIGNATURES
                                | 0x08000000)) != 0) {
                    boolean applied = false;
                    if (FakeSystemPackages
                            .hasCachedHostSignatures(packageName)) {
                        applied = FakeSystemPackages
                                .applyHostSignatures(fakeInfo, null);
                    }
                    if (!applied) {
                        try {
                            Object[] realArgs = args.clone();
                            // Preserve the flags arg type: int
                            // before Android 14, long after.
                            // An Integer in a long slot makes
                            // Method.invoke throw and the copy
                            // silently never happens.
                            int wantFlags = flag
                                    | PackageManager.GET_SIGNATURES
                                    | 0x08000000;
                            realArgs[1] = args[1] instanceof Long
                                    ? (Object) Long.valueOf(wantFlags)
                                    : (Object) Integer.valueOf(
                                            wantFlags);
                            Object real = method.invoke(who, realArgs);
                            if (real instanceof PackageInfo) {
                                applied = FakeSystemPackages
                                        .applyHostSignatures(fakeInfo,
                                                (PackageInfo) real);
                            }
                        } catch (Throwable e) {
                            Patch126Marker.mark(
                                    "PlaySignature.fallback", "EMPTY",
                                    packageName + " "
                                            + e.getClass()
                                                    .getSimpleName());
                        }
                    }
                    // BY_DESIGN, not PROFILE: the served
                    // certificate is the real Google signing
                    // certificate copied from the host record,
                    // exactly what a real phone reports for
                    // Play Store and Play services.
                    Patch126Marker.mark(
                            applied ? "PlaySignature.served"
                                    : "PlaySignature.fallback",
                            applied ? "BY_DESIGN" : "EMPTY",
                            packageName + " flags=" + flag);
                }
                Patch122PathHide.hidePackageInfo(fakeInfo);
                return fakeInfo;
            }
            if (AppSystemEnv.isHostVisiblePackage(packageName)) {
                return method.invoke(who, args);
            }
            // Patch 73: P54's unconditional generic fake is now
            // list-gated — only a package on this user's
            // common-packages list gets a fake record here (see
            // FakeSystemPackages.getCommonFakePackageInfo). An
            // unlisted package answers null again ("not installed"),
            // as in P72 R25: faking EVERY package made "is X
            // installed?" always true, which is itself a tell.
            // P53 fakes were already returned above and take
            // precedence where they overlap (all three P53 names
            // are in the list, but their P53 record wins).
            // Patch 90: WebView is EXEMPT from the generic fake too —
            // com.google.android.webview IS on the common-packages
            // list, so without this guard it would get a hash fake
            // here once the P53 fake is skipped above.
            if (packageName != null && !packageName.isEmpty()
                    && !AppSystemEnv.isWebViewPackage(packageName)) {
                PackageInfo common = FakeSystemPackages.getCommonFakePackageInfo(packageName);
                if (common != null) {
                    Patch122PathHide.hidePackageInfo(common);
                    return common;
                }
            }
            // Patch 91, Diagnostics #26 — last-resort safety net:
            // Chromium ApkInfo also self-queries the VIRTUAL
            // embedding app's own package (e.g. com.matchu.machat)
            // with flags 0. The virtual lookup above should have
            // answered it; if it missed, ask the host PM directly
            // for the caller's own package. The host returns its
            // record only if the same app is also installed on the
            // host — otherwise still null, but now the audit line
            // names the package (context is set at the top).
            if (packageName != null && packageName.equals(BActivityThread.getAppPackageName())) {
                try {
                    Object own = method.invoke(who, args);
                    if (own != null) {
                        return own;
                    }
                } catch (Throwable ignored) {
                    // Fall through to null.
                }
            }
            return null;
        }
    }

    @ProxyMethod("getPackageUid")
    public static class GetPackageUid extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 72 (R25): NEVER consult the host PackageManager
            // here. The old code replaced the queried name with the
            // host package and invoked the host PM unconditionally,
            // so getPackageUid() returned the REAL host UID for any
            // package — including the clone's own package and any
            // package installed on the phone but not in the virtual
            // list. Answer from the virtual list only: the virtual
            // appId for a package installed in this virtual user, -1
            // otherwise. -1 is the not-found signal
            // ApplicationPackageManager turns into
            // NameNotFoundException (its uid < 0 check), so no
            // exception has to cross the Pine proxy. The isInstalled()
            // gate is what excludes the host package and the P53/P54
            // fakes (neither is in mPackages); the uid > 0 check is
            // belt-and-braces for a virtual record with a degenerate
            // uid (real virtual appIds are always >= 10000, fake
            // records carry uid 0). The appId (not the full per-user
            // UID) is returned deliberately: it is the value
            // Process.myUid() reports in the clone (R28 cache) and
            // the value ApplicationInfo.uid carries, so the three
            // agree for every user; the full-UID form would disagree
            // with ApplicationInfo.uid for user > 0.
            if (args == null || args.length == 0 || !(args[0] instanceof String)) {
                return -1;
            }
            String packageName = (String) args[0];
            int userId = BActivityThread.getUserId();
            if (packageName != null && BlackBoxCore.get().isInstalled(packageName, userId)) {
                PackageInfo packageInfo = BlackBoxCore.getBPackageManager().getPackageInfo(packageName, 0, userId);
                if (packageInfo != null && packageInfo.applicationInfo != null
                        && packageInfo.applicationInfo.uid > 0) {
                    return packageInfo.applicationInfo.uid;
                }
            }
            // Patch 73: a listed common package gets a deterministic
            // fake appId — the same value its fake PackageInfo's
            // ApplicationInfo carries (FakeSystemPackages
            // .fakeUidForPackage) — so getPackageUid agrees with
            // getPackageInfo instead of answering -1 for a package
            // the clone is told is installed. Unlisted packages
            // still answer -1, as in P72. The host package is not
            // in the list, so the host guard above is preserved.
            if (packageName != null && FakeSystemPackages.isCommonPackage(packageName)) {
                return FakeSystemPackages.fakeUidForPackage(packageName);
            }
            return -1;
        }
    }

    @ProxyMethod("getProviderInfo")
    public static class GetProviderInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ComponentName componentName = (ComponentName) args[0];
            int flags = MethodParameterUtils.toIntValue(args[1]);
            ProviderInfo providerInfo = BlackBoxCore.getBPackageManager().getProviderInfo(componentName, flags, BActivityThread.getUserId());
            if (providerInfo != null) {
                Patch122PathHide.hideComponentInfo(providerInfo);
                return providerInfo;
            }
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
            if (receiverInfo != null) {
                Patch122PathHide.hideComponentInfo(receiverInfo);
                return receiverInfo;
            }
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
            if (activityInfo != null) {
                Patch122PathHide.hideComponentInfo(activityInfo);
                return activityInfo;
            }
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
            if (serviceInfo != null) {
                Patch122PathHide.hideComponentInfo(serviceInfo);
                return serviceInfo;
            }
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
            // Patch 122: own-package entry only (helper enforces).
            Patch122PathHide.hideApplicationList(installedApplications);
            return ParceledListSliceCompat.create(installedApplications);
        }
    }

    @ProxyMethod("getInstalledPackages")
    public static class GetInstalledPackages extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int flags = MethodParameterUtils.toIntValue(args[0]);
            List<PackageInfo> installedPackages = BlackBoxCore.getBPackageManager().getInstalledPackages(flags, BActivityThread.getUserId());
            Patch122PathHide.hidePackageList(installedPackages);
            return ParceledListSliceCompat.create(installedPackages);
        }
    }

    @ProxyMethod("getApplicationInfo")
    public static class GetApplicationInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String packageName = (String) args[0];
            int flags = MethodParameterUtils.toIntValue(args[1]);
            // Patch 91: context at the TOP (this hook never set one) —
            // same reason as GetPackageInfo: the audit line must name
            // the queried package on every path, including the deny.
            HookAudit.setCallContext("pkg=" + packageName + " flags=" + flags);
//            if (ClientSystemEnv.isFakePackage(packageName)) {
//                packageName = BlackBoxCore.getHostPkg();
//            }
            // Patch 91, Diagnostics #26: the SAME top exemption as
            // GetPackageInfo — WebView / Trichrome packages never get
            // a virtual or fake record here either; the framework
            // loads the real WebView APK through this record
            // (sourceDir / nativeLibraryDir), so only the REAL host
            // record is load-bearing. Null/throw falls through to
            // the normal chain below.
            if (AppSystemEnv.isWebViewPackage(packageName)) {
                try {
                    Object real = method.invoke(who, args);
                    if (real != null) {
                        return real;
                    }
                } catch (Throwable ignored) {
                    // Fall through to the normal chain below.
                }
            }
            // Patch 72 (R25): host-package guard, same reason as
            // GetPackageInfo (change 1b) — the service's host-pkg
            // branch would answer the REAL host ApplicationInfo.
            // Patch 91, Diagnostics #26 — Chromium carve-out: same
            // as GetPackageInfo; Chromium's AwContents init queries
            // the embedding package, and a null ApplicationInfo
            // there breaks WebView init the same way.
            // Patch 109 (OnePlus Nord CE 2 Lite, Android 14): same
            // isInit gate as GetPackageInfo above — THIS is the query
            // that crashed: framework preload-fonts in
            // handleBindApplication calls getApplicationInfo(hostPkg,
            // GET_META_DATA) before the clone bind, and reads
            // info.metaData without a null check. Pre-bind the query
            // is answered directly from the real PM; after bind the
            // deny stands exactly as before.
            // Patch 124 (item A): same guest-record answer as
            // GetPackageInfo, host record fallback, never null.
            if (BlackBoxCore.getHostPkg().equals(packageName)
                    && isChromiumInitCaller()) {
                android.content.pm.ApplicationInfo guestInfo =
                        chromiumGuestApplicationInfo(flags);
                if (guestInfo != null) {
                    return guestInfo;
                }
                try {
                    Object real = method.invoke(who, args);
                    if (real != null) {
                        Patch124ChromiumPackageHook.mark(
                                "fallback-host-record-served",
                                Patch124ChromiumPackageHook.safeGuestPackage(),
                                "fallback-guest-record-unavailable");
                        return real;
                    }
                } catch (Throwable e) {
                    Patch124ChromiumPackageHook.mark(
                            "fallback-host-invoke-failed",
                            Patch124ChromiumPackageHook.safeGuestPackage(),
                            "fallback-" + e.getClass().getSimpleName());
                    // Fall through to the normal chain below.
                }
            }
            if (BlackBoxCore.getHostPkg().equals(packageName) && !isChromiumInitCaller()) {
                if (!BActivityThread.currentActivityThread().isInit()) {
                    try {
                        Object real = method.invoke(who, args);
                        if (real != null) {
                            return real;
                        }
                    } catch (Throwable ignored) {
                        // Fall through to the normal chain below.
                    }
                } else {
                    Slog.d(TAG, "R25 deny getApplicationInfo (host package): " + packageName);
                    return null;
                }
            }
            ApplicationInfo applicationInfo = BlackBoxCore.getBPackageManager().getApplicationInfo(packageName, flags, BActivityThread.getUserId());
            if (applicationInfo != null) {
                Patch122PathHide.hideInPlace(applicationInfo);
                return applicationInfo;
            }
            // Patch 72 (R25): mirror the GetPackageInfo P53 fake for
            // the profile-implied system packages, so
            // getApplicationInfo agrees with getPackageInfo instead
            // of leaking the host record — EXCEPT WebView: the
            // framework loads the real WebView APK through this
            // record (sourceDir / nativeLibraryDir), and the fake's
            // fictional sourceDir would break WebView. WebView
            // therefore keeps the host-visible fall-through below
            // (documented exception). Patch 73 extends the same
            // agreement to the common-packages list (see below):
            // P72's "no generic fake here" (a fictional sourceDir
            // is load-bearing) is outweighed by the inconsistency
            // of getPackageInfo saying "installed" while
            // getApplicationInfo says null — and a query result is
            // only data: the framework loads an app's code from
            // the PM record of the app being launched, never from
            // a record a caller queried about another package.
            // Patch 90: the WebView exception now covers ALL WebView /
            // Trichrome packages (isWebViewPackage), not just
            // com.google.android.webview — the same fictional-sourceDir
            // reason applies to every provider variant, and the
            // generic fake below must not reach them either.
            PackageInfo fakeInfo = FakeSystemPackages.getFakePackageInfo(packageName);
            if (fakeInfo != null && fakeInfo.applicationInfo != null
                    && !AppSystemEnv.isWebViewPackage(packageName)) {
                Patch122PathHide.hideInPlace(fakeInfo.applicationInfo);
                return fakeInfo.applicationInfo;
            }
            // Patch 73: a listed common package gets the generic
            // fake's ApplicationInfo, so getApplicationInfo agrees
            // with getPackageInfo (which fakes it). WebView keeps
            // the P72 exception above — the framework loads the
            // real WebView APK through this record, so it still
            // falls through to the host below. Query-only: the
            // fake sourceDir is fictional and the package is not
            // launchable from it; returning the record only answers
            // "installed?" queries.
            if (packageName != null
                    && !AppSystemEnv.isWebViewPackage(packageName)) {
                PackageInfo common = FakeSystemPackages.getCommonFakePackageInfo(packageName);
                if (common != null && common.applicationInfo != null) {
                    Patch122PathHide.hideInPlace(common.applicationInfo);
                    return common.applicationInfo;
                }
            }
            if (AppSystemEnv.isHostVisiblePackage(packageName)) {
                return method.invoke(who, args);
            }
            // Patch 91, Diagnostics #26 — last-resort safety net,
            // same as GetPackageInfo: the caller's own package
            // (virtual embedding app) gets one direct host-PM ask
            // before answering null.
            if (packageName != null && packageName.equals(BActivityThread.getAppPackageName())) {
                try {
                    Object own = method.invoke(who, args);
                    if (own != null) {
                        return own;
                    }
                } catch (Throwable ignored) {
                    // Fall through to null.
                }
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
            if (providers != null) {
                for (ProviderInfo provider : providers) {
                    Patch122PathHide.hideComponentInfo(provider);
                }
            }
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
            if (resolves != null) {
                for (ResolveInfo resolve : resolves) {
                    Patch122PathHide.hideResolveInfo(resolve);
                }
            }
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
            // Patch 72 (R25): NEVER fall through to the host PM.
            // The old code returned a REAL host ProviderInfo for
            // ANY authority the virtual resolver did not know,
            // disclosing host-installed providers to the clone.
            // Null is the framework's own "no such provider"
            // answer; callers already handle it.
            if (providerInfo == null) {
                return null;
            }
            Patch122PathHide.hideComponentInfo(providerInfo);
            return providerInfo;
        }
    }

    // Patch202Fix5: direct AIDL feature queries get the
    // same profile filter as the Pine PackageManager path.
    @ProxyMethod("hasSystemFeature")
    public static class HasSystemFeature202 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method,
                Object[] args) throws Throwable {
            if (args != null && args.length > 0
                    && args[0] instanceof String) {
                Boolean override202 = top.niunaijun.blackbox
                        .app.VirtualUserSettings
                        .systemFeatureOverride(
                                (String) args[0]);
                if (override202 != null) {
                    Patch126Marker.mark(
                            "Patch202Fix5.Feature",
                            "PROFILE", (String) args[0]);
                    return override202;
                }
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getSystemAvailableFeatures")
    public static class GetSystemAvailableFeatures202
            extends MethodHook {
        @Override
        protected Object hook(Object who, Method method,
                Object[] args) throws Throwable {
            Object result202 = method.invoke(who, args);
            if (result202 instanceof
                    android.content.pm.FeatureInfo[]) {
                java.util.List<android.content.pm.FeatureInfo>
                        kept202 = new java.util.ArrayList<
                                android.content.pm.FeatureInfo>();
                // Patch207Fix5: track kept names so profile
                // features the host lacks can be added below;
                // hasSystemFeature already answers TRUE for
                // them, so omitting them made has/list
                // disagree (mirror Patch110 rebuildFeatureList).
                java.util.Set<String> present207 =
                        new java.util.HashSet<String>();
                for (android.content.pm.FeatureInfo fi202
                        : (android.content.pm.FeatureInfo[])
                                result202) {
                    Boolean override202 = fi202 == null
                            ? null
                            : top.niunaijun.blackbox.app
                                    .VirtualUserSettings
                                    .systemFeatureOverride(
                                            fi202.name);
                    if (fi202 != null
                            && !Boolean.FALSE.equals(override202)) {
                        kept202.add(fi202);
                        if (fi202.name != null) {
                            present207.add(fi202.name);
                        }
                    }
                }
                int added207 = 0;
                for (String name207 : top.niunaijun.blackbox
                        .app.VirtualUserSettings
                        .discriminatingFeatures()) {
                    Boolean override207 = top.niunaijun
                            .blackbox.app.VirtualUserSettings
                            .systemFeatureOverride(name207);
                    if (Boolean.TRUE.equals(override207)
                            && !present207.contains(name207)) {
                        android.content.pm.FeatureInfo
                                addedInfo207 =
                                new android.content.pm
                                        .FeatureInfo();
                        addedInfo207.name = name207;
                        addedInfo207.reqGlEsVersion = 0;
                        kept202.add(addedInfo207);
                        present207.add(name207);
                        added207++;
                    }
                }
                Patch126Marker.mark("Patch202Fix5.FeatureList",
                        "PROFILE", "kept=" + kept202.size());
                Patch126Marker.mark(
                        "Patch207Fix5.FeatureListAdd",
                        added207 > 0 ? "PROFILE" : "BY_DESIGN",
                        "added=" + added207
                                + " kept=" + kept202.size());
                return kept202.toArray(
                        new android.content.pm.FeatureInfo[0]);
            }
            return result202;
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

    // ------------------------------------------------------------------
    // Patch 126 items 1.17 and 1.39: implicit resolve filter and
    // narrow package manager host deny.
    // ------------------------------------------------------------------

    private static Object patch126FilterResolve(Method method,
            Object who, Object[] args, String kind) throws Throwable {
        Object result;
        try {
            result = method.invoke(who, args);
        } catch (Throwable e) {
            Patch126Marker.mark("Resolve.fallback", "EMPTY",
                    kind + " " + e.getClass().getSimpleName());
            return null;
        }
        if (!(result instanceof ResolveInfo)) {
            return result;
        }
        ResolveInfo info = (ResolveInfo) result;
        String pkg = patch125ResolvePackage(info);
        ApplicationInfo appInfo = patch125ResolveAppInfo(info);
        boolean system = appInfo != null && (appInfo.flags
                & (ApplicationInfo.FLAG_SYSTEM
                        | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        if (pkg != null && (patch125IsVirtual(pkg)
                || patch125AllowHost(pkg) || system)
                && !pkg.equals(BlackBoxCore.getHostPkg())) {
            Patch122PathHide.hideResolveInfo(info);
            Patch126Marker.mark("Resolve.served", "BY_DESIGN",
                    kind + " pkg=" + pkg + " system=" + system);
            return info;
        }
        // The real default handler is a host user app (the
        // common case: a user installed default browser).
        // Answering null breaks link opening, so fall back to
        // the first virtual or system handler for the same
        // intent, the Patch 125 query merge rule. Only when
        // no such handler exists does the answer stay null.
        ResolveInfo fallback = patch126SystemResolveFallback(
                method, who, args, kind);
        if (fallback != null) {
            Patch122PathHide.hideResolveInfo(fallback);
            Patch126Marker.mark("Resolve.fallback", "BY_DESIGN",
                    kind + " system handler "
                            + patch125ResolvePackage(fallback));
            return fallback;
        }
        Patch126Marker.mark("Resolve.deny", "EMPTY",
                kind + " host user handler hidden");
        return null;
    }

    private static ResolveInfo patch126SystemResolveFallback(
            Method method, Object who, Object[] args, String kind) {
        try {
            Intent intent = args != null && args.length > 0
                    && args[0] instanceof Intent
                    ? (Intent) args[0] : null;
            if (intent == null) {
                return null;
            }
            boolean service = "resolveService".equals(kind);
            String resolvedType = args.length > 1
                    && args[1] instanceof String
                    ? (String) args[1] : null;
            int flags = args.length > 2
                    ? MethodParameterUtils.toIntValue(args[2]) : 0;
            // Virtual handlers first.
            List<ResolveInfo> virtual = patch125VirtualList(
                    service ? 1 : 0, intent, flags, resolvedType);
            for (ResolveInfo info : virtual) {
                String pkg = patch125ResolvePackage(info);
                if (pkg != null
                        && !pkg.equals(BlackBoxCore.getHostPkg())) {
                    return info;
                }
            }
            // Then host SYSTEM handlers only, through the
            // matching query method with the same arg shape.
            String queryName = service
                    ? "queryIntentServices"
                    : "queryIntentActivities";
            Method query = null;
            for (Method candidate : who.getClass().getMethods()) {
                if (queryName.equals(candidate.getName())
                        && candidate.getParameterTypes().length
                                == args.length) {
                    query = candidate;
                    break;
                }
            }
            if (query == null) {
                return null;
            }
            Object result = query.invoke(who, args);
            List<?> list = null;
            if (result instanceof List) {
                list = (List<?>) result;
            } else if (result != null && ParceledListSliceCompat
                    .isParceledListSlice(result)) {
                list = BRParceledListSlice.get(result).getList();
            }
            if (list == null) {
                return null;
            }
            ResolveInfo firstSystem = null;
            for (Object item : list) {
                if (!(item instanceof ResolveInfo)) {
                    continue;
                }
                ResolveInfo info = (ResolveInfo) item;
                String pkg = patch125ResolvePackage(info);
                ApplicationInfo appInfo =
                        patch125ResolveAppInfo(info);
                boolean system = appInfo != null && (appInfo.flags
                        & (ApplicationInfo.FLAG_SYSTEM
                                | ApplicationInfo
                                        .FLAG_UPDATED_SYSTEM_APP)) != 0;
                if (pkg == null
                        || pkg.equals(BlackBoxCore.getHostPkg())
                        || (!system && !patch125AllowHost(pkg))) {
                    continue;
                }
                // Prefer a browser shaped system handler for
                // view intents when one is present.
                if (pkg.contains("browser")
                        || pkg.equals("com.android.chrome")
                        || pkg.equals(
                                "com.google.android.apps.chrome")) {
                    return info;
                }
                if (firstSystem == null) {
                    firstSystem = info;
                }
            }
            return firstSystem;
        } catch (Throwable e) {
            Patch126Marker.mark("Resolve.fallback", "EMPTY",
                    kind + " system fallback "
                            + e.getClass().getSimpleName());
            return null;
        }
    }

    private static boolean patch126PackageVisible(String pkg) {
        if (pkg == null || pkg.equals(BlackBoxCore.getHostPkg())) {
            return false;
        }
        return patch125IsVirtual(pkg) || patch125AllowHost(pkg)
                || FakeSystemPackages.isCommonPackage(pkg)
                || FakeSystemPackages.getFakePackageInfo(pkg) != null;
    }

    /**
     * One narrow deny hook, dispatched by method name. Every
     * answer is the not installed or empty shape the real
     * package manager uses, never a throw into the guest.
     * Pre bind calls pass through for the same bind safety
     * reason as the Patch 125 query hooks.
     */
    public static class Patch126PmDenyHook extends MethodHook {
        private final String mName;

        Patch126PmDenyHook(String name) {
            mName = name;
        }

        @Override
        protected String getMethodName() {
            return mName;
        }

        @Override
        protected Object hook(Object who, Method method,
                Object[] args) throws Throwable {
            if (!patch125IsInit()) {
                return method.invoke(who, args);
            }
            try {
                if ("isPackageAvailable".equals(mName)) {
                    String pkg = args != null && args.length > 0
                            && args[0] instanceof String
                            ? (String) args[0] : null;
                    boolean visible = patch126PackageVisible(pkg);
                    // A real system package is available on a
                    // real phone even when it is not on the
                    // fake or allow lists. Host user apps stay
                    // unavailable.
                    boolean system = !visible
                            && patch126IsSystemPackage(who, pkg);
                    Patch126Marker.mark("PmDeny.served",
                            visible ? "PROFILE"
                                    : system ? "BY_DESIGN" : "EMPTY",
                            "isPackageAvailable " + pkg);
                    return Boolean.valueOf(visible || system);
                }
                if ("getPackageGids".equals(mName)) {
                    String pkg = args != null && args.length > 0
                            && args[0] instanceof String
                            ? (String) args[0] : null;
                    if (!patch126PackageVisible(pkg)) {
                        Patch126Marker.mark("PmDeny.deny", "EMPTY",
                                "getPackageGids " + pkg);
                        return new int[0];
                    }
                    return method.invoke(who, args);
                }
                if ("checkSignatures".equals(mName)) {
                    String first = args != null && args.length > 0
                            && args[0] instanceof String
                            ? (String) args[0] : null;
                    String second = args != null && args.length > 1
                            && args[1] instanceof String
                            ? (String) args[1] : null;
                    return Integer.valueOf(patch126CheckSignatures(
                            method, who, args, first, second));
                }
                if ("getNameForUid".equals(mName)) {
                    // Own uid answers the guest package name.
                    // The real service maps the host uid to the
                    // host package, and the virtual uid to
                    // nothing; both are wrong for the caller
                    // itself.
                    int uid = args != null && args.length > 0
                            ? MethodParameterUtils.toIntValue(
                                    args[0]) : -1;
                    String own = BActivityThread
                            .getAppPackageName();
                    if (own != null && (uid
                                    == BActivityThread.getBUid()
                            || uid == BlackBoxCore.getHostUid())) {
                        Patch126Marker.mark("PmDeny.served",
                                "PROFILE", "getNameForUid own");
                        return own;
                    }
                    Object result = method.invoke(who, args);
                    if (result instanceof String) {
                        String name = (String) result;
                        String pkg = name;
                        int colon = pkg.indexOf(':');
                        if (colon > 0) {
                            pkg = pkg.substring(0, colon);
                        }
                        if (pkg.equals(BlackBoxCore.getHostPkg())
                                || (!patch126PackageVisible(pkg)
                                        && pkg.contains(".")
                                        && !pkg.startsWith("android.")
                                        && !pkg.startsWith(
                                                "com.android."))) {
                            Patch126Marker.mark("PmDeny.deny",
                                    "EMPTY", "getNameForUid hidden");
                            return null;
                        }
                    }
                    return result;
                }
                if ("getApplicationEnabledSetting".equals(mName)) {
                    String pkg = args != null && args.length > 0
                            && args[0] instanceof String
                            ? (String) args[0] : null;
                    if (!patch126PackageVisible(pkg)
                            && !patch126IsSystemPackage(who, pkg)) {
                        Patch126Marker.mark("PmDeny.deny", "EMPTY",
                                "enabled setting " + pkg);
                        return Integer.valueOf(PackageManager
                                .COMPONENT_ENABLED_STATE_DISABLED);
                    }
                    if (patch125IsVirtual(pkg)
                            || FakeSystemPackages
                                    .getFakePackageInfo(pkg) != null
                            || FakeSystemPackages
                                    .isCommonPackage(pkg)) {
                        // Own and virtual packages are enabled;
                        // the real service does not know them
                        // and throws for unknown packages.
                        Patch126Marker.mark("PmDeny.served",
                                "PROFILE",
                                "enabled setting virtual " + pkg);
                        return Integer.valueOf(PackageManager
                                .COMPONENT_ENABLED_STATE_ENABLED);
                    }
                    try {
                        return method.invoke(who, args);
                    } catch (Throwable e) {
                        Patch126Marker.mark("PmDeny.fallback",
                                "PROFILE",
                                "enabled setting " + pkg + " "
                                        + e.getClass()
                                                .getSimpleName());
                        return Integer.valueOf(PackageManager
                                .COMPONENT_ENABLED_STATE_ENABLED);
                    }
                }
                if ("getPackagesHoldingPermissions".equals(mName)
                        || "getPersistentApplications".equals(mName)
                        || "queryInstrumentation".equals(mName)) {
                    return patch126FilterPackageList(
                            method, who, args, mName);
                }
                if ("getPackageInstaller".equals(mName)) {
                    Object installer = patch126EmptyPackageInstaller(
                            method);
                    Patch126Marker.mark(
                            installer != null
                                    ? "PmDeny.served"
                                    : "PmDeny.fallback",
                            installer != null ? "EMPTY" : "REAL",
                            "package installer sessions empty");
                    if (installer != null) {
                        return installer;
                    }
                    return method.invoke(who, args);
                }
            } catch (Throwable e) {
                Patch126Marker.mark("PmDeny.fallback", "EMPTY",
                        mName + " " + e.getClass().getSimpleName());
                return patch126DenyDefault(method);
            }
            return method.invoke(who, args);
        }
    }

    // PackageManager signature result constants. The old
    // hook returned -3 labelled NO_MATCH; -3 is in fact
    // SIGNATURE_SECOND_NOT_SIGNED and NO_MATCH is -4.
    private static final int SIG_MATCH = 0;
    private static final int SIG_NEITHER_SIGNED = -1;
    private static final int SIG_FIRST_NOT_SIGNED = -2;
    private static final int SIG_SECOND_NOT_SIGNED = -3;
    private static final int SIG_NO_MATCH = -4;
    private static final int SIG_UNKNOWN_PACKAGE = -5;

    /**
     * checkSignatures with honest constants. A host or
     * hidden package is SIGNATURE_UNKNOWN_PACKAGE. Two real
     * packages (vending against GMS included) take the real
     * comparison. A virtual package is compared by signature
     * set: the virtual record signature against the other
     * side, where vending and GMS use the host real signature
     * (the same certificate the fake record now carries), so
     * a Google signed guest matches and any other guest
     * answers NO_MATCH, as on a real phone.
     */
    private static int patch126CheckSignatures(Method method,
            Object who, Object[] args, String first, String second) {
        try {
            if (first == null || second == null
                    || BlackBoxCore.getHostPkg().equals(first)
                    || BlackBoxCore.getHostPkg().equals(second)
                    || (!patch126PackageVisible(first)
                            && !patch126IsSystemPackage(who, first))
                    || (!patch126PackageVisible(second)
                            && !patch126IsSystemPackage(
                                    who, second))) {
                Patch126Marker.mark("PmDeny.deny", "EMPTY",
                        "checkSignatures unknown package");
                return SIG_UNKNOWN_PACKAGE;
            }
            boolean firstVirtual = patch125IsVirtual(first);
            boolean secondVirtual = patch125IsVirtual(second);
            if (!firstVirtual && !secondVirtual) {
                Object real = method.invoke(who, args);
                int value = real instanceof Number
                        ? ((Number) real).intValue()
                        : SIG_UNKNOWN_PACKAGE;
                Patch126Marker.mark("PmDeny.served", "BY_DESIGN",
                        "checkSignatures real pair=" + value);
                return value;
            }
            java.util.Set<String> firstSigs =
                    patch126SignatureSet(who, first, firstVirtual);
            java.util.Set<String> secondSigs =
                    patch126SignatureSet(who, second, secondVirtual);
            if (firstSigs == null || secondSigs == null) {
                Patch126Marker.mark("PmDeny.fallback", "EMPTY",
                        "checkSignatures signature unavailable");
                return SIG_UNKNOWN_PACKAGE;
            }
            int value;
            if (firstSigs.isEmpty() && secondSigs.isEmpty()) {
                value = SIG_NEITHER_SIGNED;
            } else if (firstSigs.isEmpty()) {
                value = SIG_FIRST_NOT_SIGNED;
            } else if (secondSigs.isEmpty()) {
                value = SIG_SECOND_NOT_SIGNED;
            } else if (firstSigs.equals(secondSigs)) {
                value = SIG_MATCH;
            } else {
                value = SIG_NO_MATCH;
            }
            Patch126Marker.mark("PmDeny.served", "PROFILE",
                    "checkSignatures virtual pair=" + value);
            return value;
        } catch (Throwable e) {
            Patch126Marker.mark("PmDeny.fallback", "EMPTY",
                    "checkSignatures "
                            + e.getClass().getSimpleName());
            return SIG_UNKNOWN_PACKAGE;
        }
    }

    /**
     * Signature set as hex strings, or null when no record
     * could be read. Virtual packages read the virtual
     * record; vending and GMS read the host real record (the
     * fake record signature copy is the fallback); other
     * visible packages read the fake record when it carries
     * signatures, else the host real record for system and
     * allow listed packages only.
     */
    private static java.util.Set<String> patch126SignatureSet(
            Object who, String pkg, boolean virtual) {
        try {
            PackageInfo info = null;
            if (virtual) {
                info = BlackBoxCore.getBPackageManager()
                        .getPackageInfo(pkg,
                                PackageManager.GET_SIGNATURES,
                                BActivityThread.getUserId());
                if (info != null && (info.signatures == null
                        || info.signatures.length == 0)) {
                    PackageInfo retry = BlackBoxCore
                            .getBPackageManager().getPackageInfo(
                                    pkg,
                                    PackageManager.GET_SIGNATURES
                                            | 0x08000000,
                                    BActivityThread.getUserId());
                    if (retry != null) {
                        info = retry;
                    }
                }
            } else if (FakeSystemPackages
                    .isSignatureCopyPackage(pkg)) {
                info = patch126HostPackageInfo(who, pkg);
                if (info == null || info.signatures == null
                        || info.signatures.length == 0) {
                    PackageInfo fake = FakeSystemPackages
                            .getFakePackageInfo(pkg);
                    if (fake != null) {
                        FakeSystemPackages.applyHostSignatures(
                                fake, info);
                        info = fake;
                    }
                }
            } else {
                PackageInfo fake = FakeSystemPackages
                        .getFakePackageInfo(pkg);
                if (fake != null && fake.signatures != null
                        && fake.signatures.length > 0) {
                    info = fake;
                } else if (patch125AllowHost(pkg)
                        || patch126IsSystemPackage(who, pkg)) {
                    info = patch126HostPackageInfo(who, pkg);
                } else if (fake != null) {
                    info = fake;
                }
            }
            if (info == null) {
                return null;
            }
            java.util.Set<String> out =
                    new java.util.HashSet<String>();
            if (info.signatures != null) {
                for (android.content.pm.Signature sig
                        : info.signatures) {
                    if (sig != null) {
                        out.add(sig.toCharsString());
                    }
                }
            }
            if (out.isEmpty()) {
                // SigningInfo only record: read the current
                // signers reflectively (compile SDK 28 shape
                // differs across versions).
                try {
                    Object signingInfo = PackageInfo.class
                            .getField("signingInfo").get(info);
                    if (signingInfo != null) {
                        Object signers = signingInfo.getClass()
                                .getMethod(
                                        "getApkContentsSigners")
                                .invoke(signingInfo);
                        if (signers instanceof
                                android.content.pm.Signature[]) {
                            for (android.content.pm.Signature sig
                                    : (android.content.pm
                                            .Signature[]) signers) {
                                if (sig != null) {
                                    out.add(sig.toCharsString());
                                }
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Host real PackageInfo with signatures, via the real PM. */
    private static PackageInfo patch126HostPackageInfo(
            Object who, String pkg) {
        try {
            int flags = PackageManager.GET_SIGNATURES
                    | 0x08000000;
            for (Method candidate : who.getClass().getMethods()) {
                if (!"getPackageInfo".equals(candidate.getName())
                        || candidate.getParameterTypes().length
                                != 3) {
                    continue;
                }
                Class<?>[] types = candidate.getParameterTypes();
                if (types[0] != String.class) {
                    continue;
                }
                Object flagArg = types[1] == long.class
                        ? (Object) Long.valueOf(flags)
                        : (Object) Integer.valueOf(flags);
                Object result = candidate.invoke(who, pkg,
                        flagArg, Integer.valueOf(
                                BlackBoxCore.getHostUserId()));
                if (result instanceof PackageInfo) {
                    return (PackageInfo) result;
                }
                return null;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** True when the host record for pkg is a system app. */
    private static boolean patch126IsSystemPackage(Object who,
            String pkg) {
        try {
            if (pkg == null
                    || pkg.equals(BlackBoxCore.getHostPkg())) {
                return false;
            }
            for (Method candidate : who.getClass().getMethods()) {
                if (!"getApplicationInfo".equals(
                        candidate.getName())
                        || candidate.getParameterTypes().length
                                != 3) {
                    continue;
                }
                Class<?>[] types = candidate.getParameterTypes();
                if (types[0] != String.class) {
                    continue;
                }
                Object flagArg = types[1] == long.class
                        ? (Object) Long.valueOf(0L)
                        : (Object) Integer.valueOf(0);
                Object result = candidate.invoke(who, pkg,
                        flagArg, Integer.valueOf(
                                BlackBoxCore.getHostUserId()));
                if (result instanceof ApplicationInfo) {
                    int flags = ((ApplicationInfo) result).flags;
                    return (flags
                            & (ApplicationInfo.FLAG_SYSTEM
                                    | ApplicationInfo
                                            .FLAG_UPDATED_SYSTEM_APP))
                            != 0;
                }
                return false;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static Object patch126DenyDefault(Method method) {
        Class<?> type = method == null ? null : method.getReturnType();
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == int.class) {
            return Integer.valueOf(-1);
        }
        if (type == int[].class) {
            return new int[0];
        }
        if (type != null && List.class.isAssignableFrom(type)) {
            return new ArrayList<Object>();
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Object patch126FilterPackageList(Method method,
            Object who, Object[] args, String kind) {
        List<Object> kept = new ArrayList<Object>();
        int hidden = 0;
        try {
            Object result = method.invoke(who, args);
            List<?> list = null;
            if (result instanceof List) {
                list = (List<?>) result;
            } else if (result != null && ParceledListSliceCompat
                    .isParceledListSlice(result)) {
                list = BRParceledListSlice.get(result).getList();
            }
            if (list != null) {
                for (Object item : list) {
                    String pkg = null;
                    boolean system = false;
                    if (item instanceof PackageInfo) {
                        PackageInfo info = (PackageInfo) item;
                        pkg = info.packageName;
                        system = info.applicationInfo != null
                                && (info.applicationInfo.flags
                                        & (ApplicationInfo.FLAG_SYSTEM
                                                | ApplicationInfo
                                                        .FLAG_UPDATED_SYSTEM_APP)) != 0;
                    } else if (item instanceof ApplicationInfo) {
                        ApplicationInfo info = (ApplicationInfo) item;
                        pkg = info.packageName;
                        system = (info.flags
                                & (ApplicationInfo.FLAG_SYSTEM
                                        | ApplicationInfo
                                                .FLAG_UPDATED_SYSTEM_APP)) != 0;
                    } else if (item != null) {
                        // InstrumentationInfo and friends carry a
                        // packageName field.
                        try {
                            Object value = item.getClass()
                                    .getField("packageName").get(item);
                            if (value instanceof String) {
                                pkg = (String) value;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    if (pkg != null
                            && (patch126PackageVisible(pkg) || system)
                            && !pkg.equals(BlackBoxCore.getHostPkg())) {
                        kept.add(item);
                    } else {
                        hidden++;
                    }
                }
            }
        } catch (Throwable e) {
            Patch126Marker.mark("PmDeny.fallback", "EMPTY",
                    kind + " " + e.getClass().getSimpleName());
        }
        Patch126Marker.mark("PmDeny.served", "PROFILE",
                kind + " kept=" + kept.size() + " hidden=" + hidden);
        if (method != null && List.class.isAssignableFrom(
                method.getReturnType())) {
            return kept;
        }
        // Type safe: a slice return never receives the raw
        // list (that is a ClassCastException in the caller).
        // A wrap failure answers an empty slice, and only a
        // total slice failure falls back to the list.
        try {
            Object slice = ParceledListSliceCompat.create(
                    (List) kept);
            if (slice != null && (method == null
                    || method.getReturnType().isInstance(slice))) {
                return slice;
            }
        } catch (Throwable ignored) {
        }
        Patch126Marker.mark("PmDeny.fallback", "EMPTY",
                kind + " slice wrap failed, empty slice");
        try {
            Object empty = ParceledListSliceCompat.create(
                    new ArrayList<Object>());
            if (empty != null) {
                return empty;
            }
        } catch (Throwable ignored) {
        }
        return kept;
    }

    /**
     * An IPackageInstaller proxy with no sessions. Installing
     * through the guest package manager would install on the
     * host, so create and abandon answer the failure shape and
     * every session list is empty.
     */
    private static Object patch126EmptyPackageInstaller(
            Method method) {
        try {
            Class<?> iface = method.getReturnType();
            if (iface == null || !iface.isInterface()) {
                iface = Class.forName(
                        "android.content.pm.IPackageInstaller");
            }
            final Class<?> installerIface = iface;
            return java.lang.reflect.Proxy.newProxyInstance(
                    installerIface.getClassLoader(),
                    new Class<?>[]{installerIface},
                    new java.lang.reflect.InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy,
                                Method called, Object[] callArgs) {
                            String name = called.getName();
                            Class<?> type = called.getReturnType();
                            Patch126Marker.mark("PmDeny.installer",
                                    "EMPTY", name);
                            if ("asBinder".equals(name)) {
                                return new android.os.Binder();
                            }
                            // Installing from the guest would
                            // install on the host, so session
                            // creation and opening fail with
                            // the proper runtime failure shape
                            // instead of a -1 session id or a
                            // null session the caller then
                            // dereferences. Session lists stay
                            // empty below.
                            if ("createSession".equals(name)
                                    || "openSession".equals(name)) {
                                throw new SecurityException(
                                        "PackageInstaller is not"
                                                + " available");
                            }
                            if (type == int.class) {
                                return Integer.valueOf(-1);
                            }
                            if (type == long.class) {
                                return Long.valueOf(-1L);
                            }
                            if (type == boolean.class) {
                                return Boolean.FALSE;
                            }
                            if (List.class.isAssignableFrom(type)) {
                                return new ArrayList<Object>();
                            }
                            if (type.getName().contains(
                                    "ParceledListSlice")) {
                                Object slice = ParceledListSliceCompat
                                        .create(new ArrayList<Object>());
                                if (slice != null) {
                                    return slice;
                                }
                            }
                            if (type.isArray()) {
                                return java.lang.reflect.Array
                                        .newInstance(
                                                type.getComponentType(),
                                                0);
                            }
                            return null;
                        }
                    });
        } catch (Throwable e) {
            Patch126Marker.mark("PmDeny.fallback", "REAL",
                    "installer proxy "
                            + e.getClass().getSimpleName());
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Patch 125 item A: queryIntentActivities, queryIntentServices
    // and queryIntentContentProviders.
    //
    // Before this patch none of the three had a proxy hook, so a
    // clone query fell through to the real host PackageManager
    // and listed every app installed on the phone. The rules now:
    // pre bind passes through untouched, because framework bind
    // itself queries and there is no guest code to hide from yet.
    // An explicit target answers from the virtual list when the
    // target is a clone, from the host only when the target is
    // on the existing allow list (host pass through packages,
    // open system packages, WebView providers and GMS ish
    // packages), and an empty list otherwise, which also hides
    // the host package itself. A MAIN LAUNCHER implicit query
    // answers virtual only, so the launcher list is the clone
    // list. Any other implicit query merges the virtual list
    // with host SYSTEM handlers only, so browser, dialer,
    // documents and share targets keep working while user apps
    // stay hidden. The answer is never null.
    //
    // The asBinder change considered for this item is NOT done:
    // swapping the binder identity risks parcel and death
    // recipient mismatches for no proven gain.
    // ------------------------------------------------------------------

    private static boolean patch125IsInit() {
        try {
            return BActivityThread.currentActivityThread().isInit();
        } catch (Throwable e) {
            Patch125Marker.mark("Query.isInitFail", "REAL",
                    e.getClass().getSimpleName()
                            + " pass through for bind safety");
            return false;
        }
    }

    private static String patch125TargetPackage(Intent intent) {
        String target = getTargetPackage(intent);
        if (target == null && intent != null
                && intent.getSelector() != null) {
            target = getTargetPackage(intent.getSelector());
        }
        return target;
    }

    private static boolean patch125IsVirtual(String pkg) {
        try {
            if (pkg != null && pkg.equals(
                    Patch124ChromiumPackageHook.safeGuestPackage())) {
                return true;
            }
            return pkg != null && BlackBoxCore.get().isInstalled(
                    pkg, BActivityThread.getUserId());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean patch125AllowHost(String pkg) {
        try {
            if (pkg == null || pkg.equals(BlackBoxCore.getHostPkg())) {
                return false;
            }
            return AppSystemEnv.isHostPackage(pkg)
                    || AppSystemEnv.isOpenPackage(pkg)
                    || AppSystemEnv.isWebViewPackage(pkg)
                    || GmsCore.isGoogleAppOrService(pkg);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String patch125ResolvePackage(ResolveInfo info) {
        try {
            if (info == null) {
                return null;
            }
            if (info.activityInfo != null) {
                return info.activityInfo.packageName;
            }
            if (info.serviceInfo != null) {
                return info.serviceInfo.packageName;
            }
            if (info.providerInfo != null) {
                return info.providerInfo.packageName;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String patch125ResolveKey(ResolveInfo info) {
        try {
            String pkg = patch125ResolvePackage(info);
            String name = null;
            if (info.activityInfo != null) {
                name = info.activityInfo.name;
            } else if (info.serviceInfo != null) {
                name = info.serviceInfo.name;
            } else if (info.providerInfo != null) {
                name = info.providerInfo.name;
            }
            return pkg + "/" + name;
        } catch (Throwable ignored) {
            return String.valueOf(info);
        }
    }

    private static ApplicationInfo patch125ResolveAppInfo(
            ResolveInfo info) {
        try {
            if (info.activityInfo != null) {
                return info.activityInfo.applicationInfo;
            }
            if (info.serviceInfo != null) {
                return info.serviceInfo.applicationInfo;
            }
            if (info.providerInfo != null) {
                return info.providerInfo.applicationInfo;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static List<ResolveInfo> patch125VirtualList(
            int kind, Intent intent, int flags, String resolvedType) {
        try {
            List<ResolveInfo> result;
            int userId = BActivityThread.getUserId();
            if (kind == 1) {
                result = BlackBoxCore.getBPackageManager()
                        .queryIntentServices(intent, flags, userId);
            } else if (kind == 2) {
                result = BlackBoxCore.getBPackageManager()
                        .queryIntentContentProviders(
                                intent, flags, resolvedType, userId);
            } else {
                result = BlackBoxCore.getBPackageManager()
                        .queryIntentActivities(
                                intent, flags, resolvedType, userId);
            }
            return result == null
                    ? new ArrayList<ResolveInfo>() : result;
        } catch (Throwable e) {
            Patch125Marker.mark("Query.virtualFail", "EMPTY",
                    "kind=" + kind + " " + e.getClass().getSimpleName());
            return new ArrayList<ResolveInfo>();
        }
    }

    @SuppressWarnings("unchecked")
    private static List<ResolveInfo> patch125HostList(
            Object who, Method method, Object[] args) {
        try {
            Object result = method.invoke(who, args);
            if (result instanceof List) {
                return (List<ResolveInfo>) result;
            }
            if (result != null
                    && ParceledListSliceCompat.isParceledListSlice(result)) {
                List<?> list = BRParceledListSlice.get(result).getList();
                List<ResolveInfo> out = new ArrayList<ResolveInfo>();
                if (list != null) {
                    for (Object item : list) {
                        if (item instanceof ResolveInfo) {
                            out.add((ResolveInfo) item);
                        }
                    }
                }
                return out;
            }
        } catch (Throwable e) {
            Patch125Marker.mark("Query.hostFail", "EMPTY",
                    method.getName() + " "
                            + e.getClass().getSimpleName());
        }
        return new ArrayList<ResolveInfo>();
    }

    private static Object patch125Wrap(
            Method method, List<ResolveInfo> list) {
        List<ResolveInfo> safe = list == null
                ? new ArrayList<ResolveInfo>() : list;
        for (ResolveInfo info : safe) {
            try {
                Patch122PathHide.hideResolveInfo(info);
            } catch (Throwable ignored) {
            }
        }
        try {
            if (method != null && List.class.isAssignableFrom(
                    method.getReturnType())) {
                return safe;
            }
            return ParceledListSliceCompat.create(safe);
        } catch (Throwable e) {
            Patch125Marker.mark("Query.wrapFail", "EMPTY",
                    e.getClass().getSimpleName());
            try {
                return ParceledListSliceCompat.create(
                        new ArrayList<ResolveInfo>());
            } catch (Throwable ignored) {
                return new ArrayList<ResolveInfo>();
            }
        }
    }

    private static Object patch125Query(
            Object who, Method method, Object[] args, int kind) {
        String kindName = kind == 1 ? "services"
                : kind == 2 ? "providers" : "activities";
        try {
            Intent intent = null;
            String resolvedType = null;
            int flags = 0;
            boolean flagsSeen = false;
            if (args != null) {
                for (Object arg : args) {
                    if (intent == null && arg instanceof Intent) {
                        intent = (Intent) arg;
                    } else if (resolvedType == null
                            && arg instanceof String) {
                        resolvedType = (String) arg;
                    } else if (!flagsSeen && arg instanceof Number) {
                        flags = ((Number) arg).intValue();
                        flagsSeen = true;
                    }
                }
            }
            if (intent == null) {
                return patch125Wrap(method, new ArrayList<ResolveInfo>());
            }
            if (!patch125IsInit()) {
                // Pre bind pass through, exactly as before.
                try {
                    Object real = method.invoke(who, args);
                    Patch125Marker.mark("Query.preBind", "REAL",
                            kindName);
                    return real == null
                            ? patch125Wrap(method,
                                    new ArrayList<ResolveInfo>())
                            : real;
                } catch (Throwable e) {
                    Patch125Marker.mark("Query.preBindFail", "EMPTY",
                            kindName + " "
                                    + e.getClass().getSimpleName());
                    return patch125Wrap(method,
                            new ArrayList<ResolveInfo>());
                }
            }
            String target = patch125TargetPackage(intent);
            if (target != null) {
                if (patch125IsVirtual(target)) {
                    List<ResolveInfo> virtual = patch125VirtualList(
                            kind, intent, flags, resolvedType);
                    List<ResolveInfo> out = new ArrayList<ResolveInfo>();
                    for (ResolveInfo info : virtual) {
                        if (target.equals(patch125ResolvePackage(info))) {
                            out.add(info);
                        }
                    }
                    Patch125Marker.mark("Query.explicitVirtual",
                            "PROFILE", kindName + " target=" + target
                                    + " n=" + out.size());
                    return patch125Wrap(method, out);
                }
                if (patch125AllowHost(target)) {
                    List<ResolveInfo> host =
                            patch125HostList(who, method, args);
                    List<ResolveInfo> out = new ArrayList<ResolveInfo>();
                    for (ResolveInfo info : host) {
                        if (target.equals(patch125ResolvePackage(info))) {
                            out.add(info);
                        }
                    }
                    Patch125Marker.mark("Query.explicitHostAllow",
                            "BY_DESIGN", kindName + " target=" + target
                                    + " n=" + out.size());
                    return patch125Wrap(method, out);
                }
                Patch125Marker.mark("Query.explicitDeny", "FAKE",
                        kindName + " target=" + target);
                return patch125Wrap(method, new ArrayList<ResolveInfo>());
            }
            Intent effective = intent.getSelector() != null
                    ? intent.getSelector() : intent;
            boolean mainLauncher = Intent.ACTION_MAIN.equals(
                    effective.getAction())
                    && effective.hasCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> virtual = patch125VirtualList(
                    kind, intent, flags, resolvedType);
            if (mainLauncher) {
                Patch125Marker.mark("Query.mainLauncherVirtual",
                        "PROFILE", kindName + " n=" + virtual.size());
                return patch125Wrap(method, virtual);
            }
            List<ResolveInfo> out = new ArrayList<ResolveInfo>(virtual);
            java.util.HashSet<String> seen =
                    new java.util.HashSet<String>();
            for (ResolveInfo info : virtual) {
                seen.add(patch125ResolveKey(info));
            }
            int hostAdded = 0;
            int hostHidden = 0;
            for (ResolveInfo info : patch125HostList(who, method, args)) {
                String pkg = patch125ResolvePackage(info);
                ApplicationInfo appInfo = patch125ResolveAppInfo(info);
                boolean system = appInfo != null && (appInfo.flags
                        & (ApplicationInfo.FLAG_SYSTEM
                                | ApplicationInfo
                                        .FLAG_UPDATED_SYSTEM_APP)) != 0;
                if (!system || pkg == null
                        || pkg.equals(BlackBoxCore.getHostPkg())
                        || GmsCore.isGoogleAppOrService(pkg)
                        || seen.contains(patch125ResolveKey(info))) {
                    hostHidden++;
                    continue;
                }
                seen.add(patch125ResolveKey(info));
                out.add(info);
                hostAdded++;
            }
            Patch125Marker.mark("Query.implicitMerge", "BY_DESIGN",
                    kindName + " virtual=" + virtual.size()
                            + " hostSystem=" + hostAdded
                            + " hostHidden=" + hostHidden);
            return patch125Wrap(method, out);
        } catch (Throwable e) {
            // Never throw to the dispatcher, whose fallback would
            // run the real host query and list user apps.
            Patch125Marker.mark("Query.failClosed", "EMPTY",
                    kindName + " " + e.getClass().getSimpleName());
            return patch125Wrap(method, new ArrayList<ResolveInfo>());
        }
    }

    @ProxyMethod("queryIntentActivities")
    public static class QueryIntentActivities extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args)
                throws Throwable {
            return patch125Query(who, method, args, 0);
        }
    }

    @ProxyMethod("queryIntentServices")
    public static class QueryIntentServices extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args)
                throws Throwable {
            return patch125Query(who, method, args, 1);
        }
    }

    @ProxyMethod("queryIntentContentProviders")
    public static class QueryIntentContentProviders extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args)
                throws Throwable {
            return patch125Query(who, method, args, 2);
        }
    }

    // Patch 125: raw transact guard, this proxy only. A caller
    // that takes the package binder from ServiceManager and
    // transacts a queryIntent code directly bypasses the method
    // hooks above. Post bind such a call answers an empty
    // ParceledListSlice. Transaction codes are read by
    // reflection from the stub class, never hard coded, because
    // they move between Android releases. An unknown code, a
    // pre bind call and any failure in building the empty reply
    // fall through to the real binder, with a marker.
    private static volatile int[] sPatch125QueryCodes;

    private static int[] patch125QueryCodes() {
        int[] codes = sPatch125QueryCodes;
        if (codes != null) {
            return codes;
        }
        synchronized (IPackageManagerProxy.class) {
            if (sPatch125QueryCodes != null) {
                return sPatch125QueryCodes;
            }
            String[] names = new String[]{
                    "TRANSACTION_queryIntentActivities",
                    "TRANSACTION_queryIntentServices",
                    "TRANSACTION_queryIntentContentProviders",
                    "TRANSACTION_queryIntentReceivers",
            };
            int[] found = new int[names.length];
            for (int i = 0; i < names.length; i++) {
                found[i] = -1;
                try {
                    Class<?> stub = Class.forName(
                            "android.content.pm.IPackageManager$Stub");
                    java.lang.reflect.Field field =
                            stub.getDeclaredField(names[i]);
                    field.setAccessible(true);
                    found[i] = field.getInt(null);
                } catch (Throwable e) {
                    Patch125Marker.mark("Query.transactCodeSkip",
                            "REAL", names[i] + " "
                                    + e.getClass().getSimpleName());
                }
            }
            sPatch125QueryCodes = found;
            return found;
        }
    }

    @Override
    public boolean transact(int code, android.os.Parcel data,
            android.os.Parcel reply, int flags)
            throws android.os.RemoteException {
        boolean isQuery = false;
        try {
            for (int queryCode : patch125QueryCodes()) {
                if (queryCode >= 0 && queryCode == code) {
                    isQuery = true;
                    break;
                }
            }
        } catch (Throwable ignored) {
            isQuery = false;
        }
        if (!isQuery || !patch125IsInit()) {
            return super.transact(code, data, reply, flags);
        }
        try {
            Object slice = ParceledListSliceCompat.create(
                    new ArrayList<ResolveInfo>());
            if (slice == null) {
                throw new IllegalStateException("empty slice null");
            }
            if (reply != null) {
                reply.writeNoException();
                // AIDL reply shape for a ParceledListSlice return:
                // exception header, then a presence int (1 = a
                // slice follows), then the slice itself. Without
                // the int the caller reads the slice header as
                // the presence flag and misparses the reply.
                reply.writeInt(1);
                Method write = slice.getClass().getDeclaredMethod(
                        "writeToParcel", android.os.Parcel.class,
                        int.class);
                write.setAccessible(true);
                write.invoke(slice, reply, 0);
            }
            Patch125Marker.mark("Query.rawTransactDeny", "FAKE",
                    "code=" + code);
            return true;
        } catch (Throwable e) {
            try {
                if (reply != null) {
                    reply.setDataSize(0);
                    reply.setDataPosition(0);
                }
            } catch (Throwable ignored) {
            }
            Patch125Marker.mark("Query.rawTransactFailOpen", "REAL",
                    "code=" + code + " "
                            + e.getClass().getSimpleName());
            return super.transact(code, data, reply, flags);
        }
    }
}
