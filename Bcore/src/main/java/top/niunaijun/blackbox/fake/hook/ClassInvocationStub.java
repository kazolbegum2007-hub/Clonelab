package top.niunaijun.blackbox.fake.hook;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;
import android.text.TextUtils;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.HookHealth;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Created by Milk on 3/30/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public abstract class ClassInvocationStub implements InvocationHandler, IInjectHook {
    public static final String TAG = ClassInvocationStub.class.getSimpleName();

    private final Map<String, MethodHook> mMethodHookMap = new HashMap<>();
    private Object mBase;
    private Object mProxyInvocation;
    private boolean onlyProxy;
    // Patch 163 step 1: cached guest-safe binder handed out by
    // asBinder() in the guest process instead of the real
    // service binder (see guestSafeBinderOrReal).
    private volatile IBinder mGuestSafeBinder;

    protected abstract Object getWho();

    protected abstract void inject(Object baseInvocation, Object proxyInvocation);

    protected void onBindMethod() {

    }

    protected Object getProxyInvocation() {
        return mProxyInvocation;
    }

    protected Object getBase() {
        return mBase;
    }

    protected void onlyProxy(boolean o) {
        onlyProxy = o;
    }

    @Override
    public void injectHook() {
        mBase = getWho();
        if (mBase == null) {
            // Patch 46: getWho() returns null when the system service
            // this proxy wraps does not exist on this device — e.g.
            // IBluetoothProxy (no "bluetooth" service),
            // ISystemUpdateProxy (no "system_update" service) and
            // IContextHubServiceProxy (no "contexthub" service) on the
            // Diagnostics #21 phone. That is a missing service, not a
            // broken hook, so there is nothing to proxy: return early
            // instead of NPE-ing on mBase.getClass() below (the NPE
            // used to be caught by HookManager.injectAll and recorded
            // as FAILED, hiding the real reason). Recorded as SKIPPED
            // in Hook health via the existing record API — the proxy
            // was never attempted because its service is absent.
            // NOTE: HookManager.injectAll() records OK when
            // injectHook() returns normally, so it overwrites this
            // SKIPPED with OK unless it is taught to respect an
            // already-recorded SKIPPED — that half lives outside
            // this file (see the Patch 46 handoff). The SKIPPED record
            // here is the correct half; the injectAll half still needs
            // that fix for the final line to stay SKIPPED.
            Slog.e(TAG, "getWho() returned null for " + getClass().getSimpleName()
                    + ", service absent on this device; proxy skipped");
            try {
                HookHealth.recordSkipped("proxy." + getClass().getSimpleName(),
                        "service absent on this device (getWho() returned null); proxy not registered");
            } catch (Throwable ignored) {
                // Never throw out of the health path.
            }
            return;
        }
        mProxyInvocation = Proxy.newProxyInstance(mBase.getClass().getClassLoader(), MethodParameterUtils.getAllInterface(mBase.getClass()), this);
        if (!onlyProxy) {
            inject(mBase, mProxyInvocation);
        }

        onBindMethod();
        Class<?>[] declaredClasses = this.getClass().getDeclaredClasses();
        for (Class<?> declaredClass : declaredClasses) {
            initAnnotation(declaredClass);
        }
        ScanClass scanClass = this.getClass().getAnnotation(ScanClass.class);
        if (scanClass != null) {
            for (Class<?> aClass : scanClass.value()) {
                for (Class<?> declaredClass : aClass.getDeclaredClasses()) {
                    initAnnotation(declaredClass);
                }
            }
        }
    }

    protected void initAnnotation(Class<?> clazz) {
        ProxyMethod proxyMethod = clazz.getAnnotation(ProxyMethod.class);
        if (proxyMethod != null) {
            final String name = proxyMethod.value();
            if (!TextUtils.isEmpty(name)) {
                try {
                    addMethodHook(name, (MethodHook) clazz.newInstance());
                } catch (Throwable t) {
                    t.printStackTrace();
                    // Patch 132: a hook class that cannot be
                    // instantiated is a FAILED proxy, not a silent
                    // pass — the launch gate must see it.
                    HookHealth.recordFailed(
                            "proxy." + getClass().getSimpleName(), t);
                }
            }
        }
        ProxyMethods proxyMethods = clazz.getAnnotation(ProxyMethods.class);
        if (proxyMethods != null) {
            String[] value = proxyMethods.value();
            for (String name : value) {
                try {
                    addMethodHook(name, (MethodHook) clazz.newInstance());
                } catch (Throwable t) {
                    t.printStackTrace();
                    HookHealth.recordFailed(
                            "proxy." + getClass().getSimpleName(), t);
                }
            }
        }
    }

    protected void addMethodHook(MethodHook methodHook) {
        mMethodHookMap.put(methodHook.getMethodName(), methodHook);
    }

    protected void addMethodHook(String name, MethodHook methodHook) {
        mMethodHookMap.put(name, methodHook);
    }

    // Patch 163 step 1 (leak audit 1.1): asBinder() on a guest
    // proxy used to fall through classification (Object/
    // IInterface/IBinder declaring classes were exempt) and
    // return the REAL service binder. Guest code could then
    // raw-transact() every method, bypassing all hooks, and
    // the real value would already be out before any log.
    // Rule from the user: if a real value could go out, block
    // BEFORE it goes. So in the guest process asBinder()
    // returns a wrapper binder whose queryLocalInterface()
    // hands back this sanitized proxy (Stub.asInterface keeps
    // working through invoke()) and whose transact() refuses.
    // The :black server and host main process are trusted and
    // depend on real answers (Patch 161/162 lesson), so they
    // keep the real binder. One internal exception:
    // BActivityThread.acquireContentProviderClient must return
    // a transactable binder to the server for a guest-hosted
    // provider; a ThreadLocal token around that single line
    // (no guest code inside the window) keeps the real
    // binder there only.
    protected boolean isGuestProcessForBinder() {
        try {
            // Patch 163 audit B2: mProcessType is null until
            // init sets it, and isBlackProcess() then returns
            // false -- "unknown" must not mean trusted. Guest
            // unless positively main or server.
            top.niunaijun.blackbox.BlackBoxCore core =
                    top.niunaijun.blackbox.BlackBoxCore.get();
            return !(core.isMainProcess()
                    || core.isServerProcess());
        } catch (Throwable t) {
            // Cannot tell: fail closed, treat as guest.
            return true;
        }
    }

    // Patch 163 audit B1: the internal provider-acquire
    // exception is a ThreadLocal token set by
    // BActivityThread around the single asBinder() line it
    // must return transactable to the server. No guest code
    // runs inside that window. (A stack scan was too broad:
    // bindApplication/provider onCreate run guest code under
    // the acquireContentProviderClient frame.)
    private static final ThreadLocal<Boolean>
            sRealBinderToken = new ThreadLocal<>();

    /** First caller Class object outside skip prefixes,
     * via StackWalker RETAIN_CLASS_REFERENCE; null on
     * failure (doubt = untrusted). */
    public static Class<?> firstCallerClass(
            String... skipPrefixes) {
        try {
            Class<?> walkerClass =
                    Class.forName("java.lang.StackWalker");
            Class<?> optionClass = Class.forName(
                    "java.lang.StackWalker$Option");
            Object retain = Enum.valueOf(
                    (Class<Enum>) optionClass,
                    "RETAIN_CLASS_REFERENCE");
            java.util.Set<Object> options =
                    java.util.Collections.singleton(retain);
            Object walker = walkerClass.getMethod(
                    "getInstance", java.util.Set.class)
                    .invoke(null, options);
            Object stream = walkerClass.getMethod("walk",
                    java.util.function.Function.class).invoke(
                    walker,
                    (java.util.function.Function<Object, Object>)
                            frames -> {
                        java.util.Iterator<?> it =
                                ((java.util.stream.Stream<?>)
                                        frames).iterator();
                        while (it.hasNext()) {
                            Object frame = it.next();
                            try {
                                Class<?> dc = (Class<?>) frame
                                        .getClass().getMethod(
                                                "getDeclaringClass")
                                        .invoke(frame);
                                String cn = dc.getName();
                                boolean skip = false;
                                for (String pre : skipPrefixes) {
                                    if (cn.startsWith(pre)) {
                                        skip = true;
                                        break;
                                    }
                                }
                                if (!skip) {
                                    return dc;
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                        return null;
                    });
            return (Class<?>) stream;
        } catch (Throwable ignored) {
            // Audit fix: StackWalker is API 26+. On older
            // Android fall back to Thread.getStackTrace
            // name lookup; the class is then resolved in
            // the host loader, so a guest shadow class
            // still cannot pass the loader check at the
            // call site. Newer Android never takes this
            // path (StackWalker present), so name-based
            // trust is confined to old releases.
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                return null;
            }
            try {
                for (StackTraceElement e : Thread
                        .currentThread().getStackTrace()) {
                    String cn = e.getClassName();
                    boolean skip = cn.equals(
                            Thread.class.getName());
                    for (String pre : skipPrefixes) {
                        if (cn.startsWith(pre)) {
                            skip = true;
                            break;
                        }
                    }
                    if (!skip) {
                        return Class.forName(cn, false,
                                ClassInvocationStub.class
                                        .getClassLoader());
                    }
                }
            } catch (Throwable ignored2) {
            }
            return null;
        }
    }

    public static void allowRealBinderOnce() {
        // Patch164: only the real BActivityThread class
        // (host classloader) may arm the token; a guest
        // shadow class with the same name cannot.
        Class<?> caller = firstCallerClass(
                "top.niunaijun.blackbox.fake.hook.ClassInvocationStub",
                "java.lang.reflect.", "jdk.internal.reflect.");
        if (caller != null
                && caller.getName().equals(
                        "top.niunaijun.blackbox.app.BActivityThread")
                && caller.getClassLoader()
                        == ClassInvocationStub.class
                                .getClassLoader()) {
            sRealBinderToken.set(Boolean.TRUE);
        }
    }

    public static void clearRealBinderToken() {
        sRealBinderToken.remove();
    }



    protected Object guestSafeBinderOrReal(Object proxy,
            Method method, Object[] args) throws Throwable {
        if (!isGuestProcessForBinder()
                || Boolean.TRUE.equals(sRealBinderToken.get())) {
            return method.invoke(mBase, args);
        }
        Patch132Marker.mark("Patch163AsBinderBlocked", "FAKE",
                getClass().getSimpleName() + ".asBinder");
        if (this instanceof IBinder) {
            // BinderInvocationStub already is the wrapper in
            // ServiceManager.sCache: queryLocalInterface
            // returns the proxy, transact refuses, dump is
            // blocked. Handing out `this` is safe.
            return this;
        }
        if (mGuestSafeBinder == null) {
          synchronized (this) {
            if (mGuestSafeBinder == null) {
            final Object proxyRef = proxy;
            String descriptor = null;
            try {
                if (mBase instanceof IInterface) {
                    IBinder real = ((IInterface) mBase).asBinder();
                    if (real != null) {
                        // Interface name only; the guest already
                        // holds the proxy implementing it.
                        descriptor = real.getInterfaceDescriptor();
                    }
                }
            } catch (Throwable ignored) {
            }
            final String descriptorRef = descriptor;
            mGuestSafeBinder = new Binder() {
                @Override
                public IInterface queryLocalInterface(
                        String requestedDescriptor) {
                    if (descriptorRef != null
                            && requestedDescriptor != null
                            && !descriptorRef.equals(
                                    requestedDescriptor)) {
                        return null;
                    }
                    return proxyRef instanceof IInterface
                            ? (IInterface) proxyRef : null;
                }

                @Override
                public String getInterfaceDescriptor() {
                    return descriptorRef;
                }

                @Override
                protected boolean onTransact(int code, Parcel data,
                        Parcel reply, int flags)
                        throws RemoteException {
                    // Patch266: name the stub and interface
                    // (anonymous getClass() had an empty name).
                    String iface = descriptorRef == null
                            || descriptorRef.length() == 0
                            ? "unknown" : descriptorRef;
                    String stubName = ClassInvocationStub.this
                            .getClass().getSimpleName();
                    Patch132Marker.mark(
                            "Patch163BinderTransactBlocked", "FAKE",
                            stubName + " code=" + code + " if=" + iface);
                    Patch126Marker.mark(
                            "Patch266.Binder." + iface + "." + code,
                            "FAKE", "stub=" + stubName);
                    return false;
                }
            };
            }
          }
        }
        return mGuestSafeBinder;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        MethodHook methodHook = mMethodHookMap.get(method.getName());
        boolean matched = (methodHook != null);
        Object result = null;
        Throwable error = null;
        try {
            // Patch 162: fail-closed branches below run only in
            // the guest process. The :black server is the host's
            // own trusted process (hooks disabled by design,
            // MethodHook.isEnable()=isBlackProcess) and depends
            // on real answers: getVolumeList (empty answer made
            // the server external root fall back internal while
            // the guest used /storage/emulated, so user delete
            // missed external data), getRunningAppProcesses
            // (empty list made getUsingBPidL always return slot
            // 0, so a second process could land on a running
            // :p0), getRecentTasks (empty answer made
            // synchronizeTasks wipe all virtual tasks). Guest
            // behaviour is unchanged. If the process cannot be
            // determined, fail closed (treat as guest).
            // Patch 163 audit B2: unknown process type is
            // guest (fail closed), not trusted.
            boolean guestProcess = isGuestProcessForBinder();
            // Patch 163 step 1: plumbing methods are answered
            // locally in the guest process, before any
            // classification or hook. asBinder must never hand
            // out the real binder (raw transact bypass);
            // toString/equals/hashCode must not reach the real
            // object (its toString can carry real state).
            if (guestProcess) {
                String plumbing = method.getName();
                if ("asBinder".equals(plumbing)) {
                    return guestSafeBinderOrReal(proxy, method, args);
                }
                if ("toString".equals(plumbing)
                        && (args == null || args.length == 0)) {
                    return "CloneLabProxy{"
                            + getClass().getSimpleName() + "}";
                }
                if ("hashCode".equals(plumbing)
                        && (args == null || args.length == 0)) {
                    return System.identityHashCode(proxy);
                }
                if ("equals".equals(plumbing) && args != null
                        && args.length == 1) {
                    return proxy == args[0];
                }
            }
            if (methodHook == null || !methodHook.isEnable()) {
                // Patch 132: an identity getter with no hook
                // instance (instantiation failed, renamed, or
                // disabled) must not reach the real service.
                // Patch 162: guest process only (see above).
                if (guestProcess
                        && isIdentityMethod(getClass().getSimpleName(), method.getName())) {
                    Patch132Marker.mark("IdentityFailClosed", "FAKE",
                            getClass().getSimpleName() + "." + method.getName()
                                    + " no-hook");
                    answerReceivers(args);
                    result = emptyValue(method.getReturnType());
                    return result;
                }
                // Patch 137 step 3: unknown-method classification
                // on identity proxies (was Patch 136 log-only).
                // Getter-like unknown methods (get/is/has/query/
                // list/find/read/peek) are identity-bearing by
                // shape: fail closed with an empty answer of the
                // right return type, never the real service.
                // Lifecycle/action methods still delegate --
                // publishContentProviders is the documented case:
                // it publishes the slot process's own providers
                // to AMS during bind; blocking it breaks guest
                // provider lifecycle and it returns no identity
                // value to the caller. Other non-getter unknowns
                // delegate with a REAL marker (residual, listed
                // in NOT_DONE) rather than blind-blocking calls
                // launch/call may depend on. Object/IInterface/
                // IBinder plumbing is not identity surface.
                // Patch 161: unknown-method classification must
                // NOT run for a known-but-disabled hook outside
                // the guest process. MethodHook.isEnable() is
                // isBlackProcess(), so in the :black server
                // process every hook is disabled by design and
                // must delegate to the real service (the server
                // is the host's own trusted process; it replaces
                // sPackageManager with this proxy and depends on
                // getPackageInfo/getApplicationInfo/startService
                // answers). Patch 160 classified those disabled
                // known methods as unknown and blocked them,
                // which broke the server and therefore the host
                // UI that binds to it. In the guest process a
                // disabled hook still goes through classification
                // (fail-closed).
                // Patch 162: classification is guest-only also
                // when methodHook == null. In the server an
                // unknown getter (getRecentTasks) was emptied
                // and synchronizeTasks wiped the virtual tasks;
                // the trusted server delegates unknowns too.
                // Patch 163 step 5: excluded lifecycle proxies
                // also fail closed on unknown getters; known
                // bind/window hooks are unaffected (methodHook
                // present path above).
                if (guestProcess
                        && (isIdentityProxy(getClass().getSimpleName())
                                || "IActivityClientProxy".equals(
                                        getClass().getSimpleName())
                                || "IWindowSessionProxy".equals(
                                        getClass().getSimpleName())
                                || "IJobServiceProxy".equals(
                                        getClass().getSimpleName()))) {
                    Class<?> declaring = method.getDeclaringClass();
                    String declaringName = declaring == null
                            ? "" : declaring.getName();
                    if (!"java.lang.Object".equals(declaringName)
                            && !"android.os.IInterface".equals(declaringName)
                            && !"android.os.IBinder".equals(declaringName)) {
                        // Patch207Fix15: queryMotorInfo is
                        // vibrator-motor hardware identity; it
                        // answers empty even if a future edit
                        // re-adds it to the delegate lists
                        // (Patch203 removed the delegate, this
                        // pins the empty answer).
                        if ("queryMotorInfo".equals(method.getName())) {
                            Patch132Marker.mark(
                                    "Patch207Fix15.DelegateEmpty",
                                    "EMPTY",
                                    getClass().getSimpleName()
                                            + ".queryMotorInfo");
                            answerReceivers(args);
                            return emptyValue(method.getReturnType());
                        }
                        if (isGetterLike(method.getName())
                                && !isFunctionalGetter(getClass().getSimpleName(), method.getName())
                                && !isProfileBrandMethod(method.getName())) {
                            Patch132Marker.mark(
                                    "Patch137UnknownGetterFailClosed",
                                    "FAKE",
                                    declaringName + "."
                                            + method.getName());
                            answerReceivers(args);
                            return emptyValue(method.getReturnType());
                        }
                        // Patch 148: unknown non-getter on an
                        // identity proxy no longer delegates by
                        // default. Register/callback unknowns can
                        // deliver real values later, and a renamed
                        // identity method must not reach the real
                        // service. Only documented exact-name
                        // lifecycle delegates pass (Diagnostics
                        // evidence: publishContentProviders,
                        // fixupAppDir, reportStart, serviceDone).
                        // Patch 162: teardown prefixes block too.
                        boolean excludedLifecycle =
                                "IActivityClientProxy".equals(
                                        getClass().getSimpleName())
                                || "IWindowSessionProxy".equals(
                                        getClass().getSimpleName())
                                || "IJobServiceProxy".equals(
                                        getClass().getSimpleName());
                        if (!excludedLifecycle
                                && !isFunctionalGetter(getClass().getSimpleName(), method.getName())
                                && !isLifecycleDelegate(getClass().getSimpleName(), method.getName())
                                && !isProfileBrandMethod(method.getName())) {
                            Patch132Marker.mark(
                                    "Patch148UnknownMethodBlocked",
                                    "FAKE",
                                    declaringName + "."
                                            + method.getName());
                            // Patch 158: a blocked call carrying
                            // a ResultReceiver must still answer
                            // it, or the caller (often main
                            // thread, SyncResultReceiver) parks
                            // until timeout — Diagnostics #22/23
                            // autofill lag. Empty result, no
                            // identity value.
                            answerReceivers(args);
                            return emptyValue(method.getReturnType());
                        }
                        Patch132Marker.mark("Patch136UnknownMethod", "REAL",
                                declaringName + "." + method.getName());
                        // Patch207Fix15: every delegate pass
                        // carries a distinct marker naming the
                        // proxy, method and delegate kind, so
                        // a diagnostics log proves exactly
                        // which real answers still delegate.
                        // Remaining delegates are functional /
                        // lifecycle / profile-brand only; the
                        // identity-shaped queryMotorInfo is
                        // emptied above, and
                        // getActivityClientController stays a
                        // delegate (Patch204 launch plumbing).
                        String delegateKind207 =
                                isFunctionalGetter(
                                        getClass().getSimpleName(),
                                        method.getName())
                                        ? "functional"
                                        : isLifecycleDelegate(
                                                getClass()
                                                        .getSimpleName(),
                                                method.getName())
                                                ? "lifecycle"
                                                : "brand-or-lifecycle-proxy";
                        Patch132Marker.mark(
                                "Patch207Fix15.Delegate", "REAL",
                                getClass().getSimpleName() + "."
                                        + method.getName() + " "
                                        + delegateKind207);
                    }
                }
                try {
                    result = method.invoke(mBase, args);
                    return result;
                } catch (Throwable e) {
                    // Patch 21 (Audit 7 S4-D9): e.getCause() can be
                    // null, and throwing it then NPEs, masking the
                    // real error. Throw the original exception when
                    // there is no cause.
                    throw (e.getCause() != null ? e.getCause() : e);
                }
            }

            try {
                result = methodHook.beforeHook(mBase, method, args);
                if (result != null) {
                    return result;
                }
                result = methodHook.hook(mBase, method, args);
                result = methodHook.afterHook(result);
                return result;
            } catch (Throwable hookError) {
                // Patch 21 (Audit 7 S4-D9): a failing hook used to
                // escape to the app uncaught and crash it. Log loudly
                // and fall back to the real call instead, so the app
                // keeps running (with the real value, which the hook
                // audit below will classify as a REAL return).
                // Patch 132: identity getters fail CLOSED. A hook
                // exception on an identity method must not fall
                // back to the real call — that is exactly the
                // sudden real-value moment. Return an empty/null
                // answer of the right shape instead and mark it.
                // Patch 162: in the guest, ANY hook failure on an
                // identity proxy fails closed except documented
                // functional getters and exact-name lifecycle
                // delegates. Previously a non-identity non-getter
                // (resolveIntent, resolveService, start*) fell
                // through to the real service with real answers.
                // Non-identity framework plumbing proxies
                // (HCallback/IActivityClient/IWindowSession/
                // IJobService) keep the real-call fallback.
                if (guestProcess
                        && ((isGetterLike(method.getName())
                                && !isFunctionalGetter(
                                        getClass().getSimpleName(),
                                        method.getName())
                                && !"checkPermission".equals(
                                        method.getName())
                                && !"checkUidPermission".equals(
                                        method.getName()))
                        || isIdentityMethod(getClass().getSimpleName(), method.getName())
                        || (isIdentityProxy(getClass().getSimpleName())
                                && !isFunctionalGetter(getClass().getSimpleName(), method.getName())
                                && !isLifecycleDelegate(getClass().getSimpleName(),
                                        method.getName())))) {
                    Slog.e(TAG, "Patch132 identity hook failed for "
                            + method.getName()
                            + ", returning empty (fail-closed)", hookError);
                    Patch132Marker.mark("IdentityFailClosed", "FAKE",
                            getClass().getSimpleName() + "." + method.getName());
                    answerReceivers(args);
                    result = emptyValue(method.getReturnType());
                    return result;
                }
                Slog.e(TAG, "Hook failed for " + method.getName()
                        + ", falling back to real call", hookError);
                try {
                    result = method.invoke(mBase, args);
                    return result;
                } catch (Throwable e) {
                    throw (e.getCause() != null ? e.getCause() : e);
                }
            }
        } catch (Throwable t) {
            error = t;
            throw t;
        } finally {
            try {
                if (HookAudit.isWatched(method.getName())) {
                    HookAudit.record(this.getClass().getSimpleName(), method.getName(), matched, result, error);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    // Patch 132: identity getter methods per proxy class. Only
    // read-only identity answers are listed; anything functional
    // (startActivity, checkPermission, resolve*, getPackageInfo,
    // connect paths) is deliberately absent so its failure still
    // falls back to the real call and the app keeps working.
    private static final HashSet<String> IDENTITY_METHODS = new HashSet<String>();

    // Patch 136 step 12: proxy classes carrying at least one
    // identity method above. Derived from IDENTITY_METHODS at the
    // end of the static block below, never maintained as a second
    // hand-written list, so the two cannot drift apart.
    private static final HashSet<String> IDENTITY_PROXIES = new HashSet<String>();

    static {
        String[] telephony = {
                "getDeviceId", "getDeviceIdWithFeature", "getImeiForSlot",
                "getMeidForSlot", "getSubscriberId", "getLine1NumberForDisplay",
                "getSimSerialNumber", "getSimCountryIso", "getSimCountryIsoForPhone",
                "getNetworkCountryIso", "getNetworkCountryIsoForPhone",
                "getNetworkOperator", "getSimOperator", "getSimOperatorName",
                "getNetworkOperatorName", "getCellLocation", "getAllCellInfo",
                "getNeighboringCellInfo", "getServiceState",
                "getServiceStateForSubscriber", "getSignalStrength",
                "getSignalStrengthForSubscriber",
        };
        for (String m : telephony) {
            IDENTITY_METHODS.add("ITelephonyManagerProxy." + m);
            IDENTITY_METHODS.add("IPhoneSubInfoProxy." + m);
        }
        String[] pm = {
                "getInstalledApplications", "getInstalledPackages",
                "getPackagesForUid", "getInstallerPackageName",
                "getInstallSourceInfo", "queryIntentActivities",
                "queryIntentServices", "queryIntentReceivers",
                "queryIntentContentProviders", "queryContentProviders",
        };
        for (String m : pm) {
            IDENTITY_METHODS.add("IPackageManagerProxy." + m);
        }
        String[] wifi = {
                "getConnectionInfo", "getScanResults", "getConfiguredNetworks",
                "getPrivilegedConfiguredNetworks",
        };
        for (String m : wifi) {
            IDENTITY_METHODS.add("IWifiManagerProxy." + m);
        }
        String[] conn = {
                "getLinkProperties", "getNetworkCapabilities",
                "getActiveNetworkInfo", "getNetworkInfo",
        };
        for (String m : conn) {
            IDENTITY_METHODS.add("IConnectivityManagerProxy." + m);
        }
        String[] loc = {"getLastLocation", "getCurrentLocation"};
        for (String m : loc) {
            IDENTITY_METHODS.add("ILocationManagerProxy." + m);
        }
        String[] acct = {
                "getAccounts", "getAccountsAsUser", "getAccountsByType",
                "getAccountsByTypeAsUser", "getCurrentSyncs",
                "getCurrentSyncsAsUser", "getSyncAdapterTypes",
        };
        for (String m : acct) {
            IDENTITY_METHODS.add("IAccountManagerProxy." + m);
        }
        String[] sub = {
                "getActiveSubscriptionInfoList", "getActiveSubscriptionInfo",
                "getDefaultSubscriptionId", "getDefaultVoiceSubscriptionId",
                "getDefaultDataSubscriptionId", "getDefaultSmsSubscriptionId",
        };
        for (String m : sub) {
            IDENTITY_METHODS.add("ISubProxy." + m);
        }
        String[] bt = {"getBondedDevices", "getAddress", "getName"};
        for (String m : bt) {
            IDENTITY_METHODS.add("IBluetoothProxy." + m);
            IDENTITY_METHODS.add("IBluetoothManagerProxy." + m);
        }

        String[] phoneSub = {
                "getLine1NumberForSubscriber", "getSubscriberIdForSubscriber",
                "getIccSerialNumberForSubscriber", "getMsisdnForSubscriber",
                "getDeviceIdForSubscriber", "getImeiForSubscriber",
                "getMeidForSubscriber", "getIccSerialNumber", "getLine1Number",
                "getVoiceMailNumber", "getVoiceMailAlphaTag",
                "getVoiceMailNumberForSubscriber", "getVoiceMailAlphaTagForSubscriber",
        };
        for (String m : phoneSub) {
            IDENTITY_METHODS.add("IPhoneSubInfoProxy." + m);
        }
        String[] subActual = {
                "getAllSubInfoList", "getAccessibleSubscriptionInfoList",
                "getActiveSubscriptionInfoForSimSlotIndex", "getActiveSubIdList",
                "getSubscriptionId", "getDefaultSubId", "getDefaultDataSubId",
                "getDefaultSmsSubId", "getDefaultVoiceSubId",
                "getAvailableSubscriptionInfoList", "getActiveSubscriptionInfoForIccId",
                "getSlotIndex", "getSubId", "getPhoneId",
        };
        for (String m : subActual) {
            IDENTITY_METHODS.add("ISubProxy." + m);
        }
        String[] wifiActual = {
                "getSingleScanResults", "getFactoryMacAddresses", "getDhcpInfo",
                "getPrivilegedConnectedNetwork",
        };
        for (String m : wifiActual) {
            IDENTITY_METHODS.add("IWifiManagerProxy." + m);
        }
        IDENTITY_METHODS.add("IConnectivityManagerProxy.getAllNetworkInfo");
        String[] acctActual = {
                "getAccountsForPackage", "getAccountsByTypeForPackage",
                "getAccountByTypeAndFeatures", "getAccountsByFeatures",
                "getAuthenticatorTypes",
        };
        for (String m : acctActual) {
            IDENTITY_METHODS.add("IAccountManagerProxy." + m);
        }
        String[] btActual = {"getRemoteName", "getRemoteAlias", "getRemoteAliasWithAttribution"};
        for (String m : btActual) {
            IDENTITY_METHODS.add("IBluetoothProxy." + m);
        }

        String[] extra = {
                "IDeviceIdentifiersPolicyProxy.getSerialForPackage",
                "IAccountManagerProxy.getPassword",
                "IAccountManagerProxy.peekAuthToken",
                "IAccountManagerProxy.getAuthToken",
                "IAccountManagerProxy.getUserData",
                "IAccountManagerProxy.getAccountsAndVisibilityForPackage",
                "IAccountManagerProxy.getPackagesAndVisibilityForAccount",
                "IAccountManagerProxy.getAccountVisibility",
                "IDisplayManagerProxy.getDisplayInfo",
                "ILocaleManagerProxy.getSystemLocales",
                "IUserManagerProxy.getUsers",
                "IUserManagerProxy.getProfileParent",
                "IStorageManagerProxy.getVolumeList",
                "IClipboardProxy.getPrimaryClip",
                "ContentServiceStub.getCurrentSyncs",
                "ContentServiceStub.getCurrentSyncsAsUser",
                "ContentServiceStub.getSyncAdapterTypes",
                "ContentServiceStub.getSyncAdapterTypesAsUser",
                "IActivityManagerProxy.getRunningAppProcesses",
                "IActivityManagerProxy.getServices",
                "ISubProxy.getActiveDataSubscriptionId",
                "ISubProxy.getOpportunisticSubscriptions",
                "ISubProxy.getSimStateForSubscriber",
                "ISubProxy.isActiveSubId",
        };
        for (String m : extra) {
            IDENTITY_METHODS.add(m);
        }
        String[] telExtra = {
                "getNetworkType", "getNetworkTypeForSubscriber",
                "getDataNetworkType", "getDataNetworkTypeForSubscriber",
                "getVoiceNetworkTypeForSubscriber", "isNetworkRoaming",
                "isNetworkRoamingForSubscriber", "getDataState",
                "getPhoneCount", "getSimCount", "getActiveModemCount",
        };
        for (String m : telExtra) {
            IDENTITY_METHODS.add("ITelephonyManagerProxy." + m);
        }
        IDENTITY_METHODS.add("ILauncherAppsProxy.getActivityList");
        IDENTITY_METHODS.add("ILauncherAppsProxy.getProfiles");
        IDENTITY_METHODS.add("IAccessibilityManagerProxy.getInstalledAccessibilityServiceList");
        IDENTITY_METHODS.add("IAccessibilityManagerProxy.getEnabledAccessibilityServiceList");

        // Patch 136 step 12: derive the identity-proxy set from
        // the method list itself (prefix before the first dot).
        for (String entry : IDENTITY_METHODS) {
            int dot = entry.indexOf('.');
            if (dot > 0) {
                IDENTITY_PROXIES.add(entry.substring(0, dot));
            }
        }
    }

    private static boolean isIdentityMethod(String proxyClass, String methodName) {
        return IDENTITY_METHODS.contains(proxyClass + "." + methodName);
    }

    private static boolean isIdentityProxy(String proxyClass) {
        // Patch 148 audit: deny-by-default on every binder
        // proxy, not only those with listed identity methods
        // (IWifiScannerProxy had no hooks at all and delegated
        // unknowns to the real service). Framework lifecycle
        // stubs whose unknowns are bind/window plumbing are
        // excluded; their known methods still hook.
        if ("HCallbackProxy".equals(proxyClass)
                || "IActivityClientProxy".equals(proxyClass)
                || "IWindowSessionProxy".equals(proxyClass)
                || "IJobServiceProxy".equals(proxyClass)) {
            return false;
        }
        if (proxyClass == null) {
            return false;
        }
        // Patch 148 audit: identity stubs not named *Proxy.
        if ("ContentServiceStub".equals(proxyClass)
                || "RestrictionsManagerStub".equals(proxyClass)) {
            return true;
        }
        return proxyClass.endsWith("Proxy");
    }

    /**
     * Patch 137 step 3 audit fix: functional getters with no
     * hook that launch/call/network depend on and that carry
     * no identity value -- delegate (REAL marker still fires).
     * hasSystemFeature/getSystemAvailableFeatures are
     * profile-filtered by the Pine afterCall hook on top of
     * the real answer, so the original must run.
     */
    // Patch 163 step 5: delegates bound to (proxy, method).
    // A name-only delegate let a renamed identity method on
    // another proxy pass by matching a functional name.
    private static final HashSet<String> FUNCTIONAL_DELEGATES =
            new HashSet<String>();
    private static final HashSet<String> LIFECYCLE_DELEGATES =
            new HashSet<String>();
    static {
        String[][] functional = {
                {"IPackageManagerProxy", "hasSystemFeature"},
                {"IPackageManagerProxy", "getSystemAvailableFeatures"},
                {"IPackageManagerProxy", "getPermissionInfo"},
                {"IConnectivityManagerProxy", "getAllNetworks"},
                {"IConnectivityManagerProxy", "getActiveNetwork"},
                {"IDisplayManagerProxy", "getDisplayIds"},
                // Patch 165: pure functional state, no identity
                // value; fail-closed 0.0 froze animations in
                // clones (diagnostics: getCurrentAnimatorScale
                // unknown-getter blocked).
                // Patch 166: functional state with no identity
                // value, diagnostics-proven unknown-getter
                // blocked in clones. hasNavigationBar is layout
                // state; getNotificationDelegate's package arg
                // is rewritten to the host package by
                // INotificationManagerProxy.invoke before this
                // runs, so it answers the clone's own delegate;
                // getVibratorIds is hardware presence only;
                // getProfileType answers the primary user type.
                {"INotificationManagerProxy",
                        "getNotificationDelegate"},
                {"IUserManagerProxy", "getProfileType"},
                // Patch 167: rotation is live functional state,
                // not a profile value and not identity.
                {"IWindowManagerProxy", "getDefaultDisplayRotation"},
                {"IWindowManagerProxy", "getRotation"},
                // Patch 170: window insets are live layout state
                // (status/nav bar, keyboard); an empty InsetsState
                // breaks layout and keyboard handling. Functional
                // delegate, not a profile value.
                // Patch 172 (diagnostics __11 full names):
                // functional state, no identity value.
                {"IActivityManagerProxy", "getTaskForActivity"},
                {"IActivityClientProxy", "getTaskForActivity"},
                {"IActivityClientProxy", "getDisplayId"},
                {"IAccessibilityManagerProxy", "getFocusColor"},
                {"IAccessibilityManagerProxy",
                        "getFocusStrokeWidth"},
                // Patch204: audit BUG - removing this launch
                // plumbing delegate returns null controller
                // and risks activity-launch NPE. Restored.
                {"IActivityManagerProxy",
                        "getActivityClientController"},
                {"IActivityTaskManagerProxy",
                        "getActivityClientController"},
        };
        for (String[] e : functional) {
            FUNCTIONAL_DELEGATES.add(e[0] + "." + e[1]);
        }
        String[][] lifecycle = {
                {"IVibratorServiceProxy", "vibrate"},
                {"IVibratorServiceProxy", "cancelVibrate"},
                // Patch220Fix3: haptic feedback lifecycle
                {"IVibratorServiceProxy",
                        "performHapticFeedback"},
                {"IPowerManagerProxy", "acquireWakeLock"},
                {"IFingerprintManagerProxy", "authenticate"},
                {"IVpnManagerProxy", "prepare"},
                {"IAppWidgetManagerProxy", "bindAppWidgetId"},
                {"IAppWidgetManagerProxy", "bindRemoteViewsService"},
                {"IAutofillManagerProxy", "addServiceClient"},
                {"IAutofillManagerProxy", "finishSession"},
                {"IAutofillManagerProxy", "cancelSession"},
                {"IActivityManagerProxy", "handleApplicationCrash"},
                {"IActivityManagerProxy", "serviceDoneExecuting"},
                {"IActivityManagerProxy", "publishContentProviders"},
                {"IActivityManagerProxy", "fixupAppDir"},
                {"IActivityManagerProxy", "reportStart"},
                {"IActivityManagerProxy", "serviceDone"},
                {"IActivityManagerProxy", "checkPermission"},
                {"IActivityManagerProxy", "checkUidPermission"},
                {"IActivityTaskManagerProxy", "handleApplicationCrash"},
                {"IActivityTaskManagerProxy", "serviceDoneExecuting"},
                {"IActivityTaskManagerProxy", "publishContentProviders"},
                {"IActivityTaskManagerProxy", "reportStart"},
                {"IActivityTaskManagerProxy", "serviceDone"},
                {"IConnectivityManagerProxy", "unregisterNetworkCallback"},
                {"IConnectivityManagerProxy", "releaseNetworkRequest"},
                {"IWifiManagerProxy", "unregisterClient"},
                {"IWifiManagerProxy", "removeClient"},
                {"IMediaRouterServiceProxy", "unregisterRouter2"},
                {"IAccessibilityManagerProxy",
                        "removeAccessibilityInteractionConnection"},
                {"IDisplayManagerProxy", "releaseVirtualDisplay"},
                {"IActivityManagerProxy", "revokeUriPermission"},
                {"IActivityManagerProxy", "revokeUriPermissionAsUser"},
                {"IStorageManagerProxy", "fixupAppDir"},
                {"IPackageManagerProxy", "checkPermission"},
                {"IPackageManagerProxy", "checkUidPermission"},
                {"IPermissionManagerProxy", "checkPermission"},
                {"IPermissionManagerProxy", "checkUidPermission"},
                {"IActivityManagerProxy", "removeContentProvider"},
                {"INotificationManagerProxy", "setNotificationDelegate"},
                {"IPackageManagerProxy", "notifyPackageUse"},
                // Patch 166: framework bookkeeping notifications
                // with no identity return value, diagnostics-
                // proven blocked (refContentProvider 50x in one
                // Mako start). Blocking them only desyncs AMS/
                // WMS bookkeeping from the guest's real window
                // and provider lifecycle.
                {"IActivityManagerProxy", "refContentProvider"},
                {"IActivityManagerProxy", "addPackageDependency"},
                {"IWindowManagerProxy", "informActivityCreated"},
                // Patch 170: framework bookkeeping, no identity
                // return (diagnostics __9/__10 remaining blocked).
                {"IPackageManagerProxy", "notifyDexLoad"},
                {"IActivityManagerProxy", "setRenderThread"},
                // Patch 172: framework bookkeeping / teardown /
                // client registration, no identity return.
                {"IActivityManagerProxy",
                        "reportStartInfoViewTimestamps"},
                {"IActivityManagerProxy",
                        "setProcessStateSummary"},
                {"IWindowManagerProxy",
                        "attachWindowContextToDisplayArea"},
                {"IAutofillManagerProxy", "addClient"},
                {"IDisplayManagerProxy",
                        "registerCallbackWithEventMask"},
                {"ContentServiceStub",
                        "unregisterContentObserver"},
                // Patch 173 (diagnostics __12): bookkeeping.
                {"IActivityTaskManagerProxy",
                        "reportAssistContextExtras"},
                {"IAutofillManagerProxy", "updateSession"},
        };
        for (String[] e : lifecycle) {
            LIFECYCLE_DELEGATES.add(e[0] + "." + e[1]);
        }
    }

    private static boolean isFunctionalGetter(String proxyClass,
            String name) {
        return FUNCTIONAL_DELEGATES.contains(proxyClass + "." + name);
    }

    private static boolean isLifecycleDelegate(String proxyClass,
            String name) {
        return LIFECYCLE_DELEGATES.contains(proxyClass + "." + name);
    }

    // Patch 168: brand-feature gate. The phone is part of the
    // profile, so a brand-specific framework method must answer
    // only when the PROFILE phone is that brand: a Vivo method
    // on a Samsung profile gets the empty/false a real Samsung
    // gives (the method does not exist there), and on a Vivo
    // profile it delegates -- the method only exists on the
    // proxy interface when the host framework defines it, so a
    // matching-brand delegate is the real brand answer. Brand
    // is read at call time from the current profile, never
    // cached, so changing the profile phone changes the gate.
    // Patch 169: sub-brands map to their framework family, both
    // ways. The profile table's Redmi Note 12 row reports brand
    // "Xiaomi", so a redmi/poco-named method must answer on that
    // profile (and a miui method on a custom "Redmi" brand);
    // likewise iQOO is Vivo's framework and Pixel is Google's.
    private static final String[][] BRAND_METHOD_TOKENS = {
            {"vivo", "vivo"}, {"iqoo", "vivo"},
            {"samsung", "samsung"}, {"knox", "samsung"},
            {"xiaomi", "xiaomi"}, {"miui", "xiaomi"},
            {"redmi", "xiaomi"}, {"poco", "xiaomi"},
            {"oppo", "oppo"}, {"coloros", "oppo"},
            {"oneplus", "oneplus"}, {"oxygenos", "oneplus"},
            {"realme", "realme"},
            {"huawei", "huawei"}, {"emui", "huawei"},
            {"honor", "honor"},
            {"motorola", "motorola"},
            {"pixel", "google"},
            {"nothing", "nothing"},
            {"infinix", "infinix"}, {"tecno", "tecno"},
            {"itel", "itel"},
    };

    /** Brand token in a method name, or null if brand-neutral. */
    private static String methodBrand(String name) {
        if (name == null) {
            return null;
        }
        // Patch202Fix4: token must be a whole camelCase
        // segment (getVivoX, setKnoxY), not any substring
        // (e.g. "pixel" inside an unrelated word). Brand
        // delegate only for segment-shaped brand methods.
        String[] segments202 = name
                .replaceAll("([a-z0-9])([A-Z])", "$1 $2")
                .replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2")
                .toLowerCase(java.util.Locale.US)
                .split("[^a-z0-9]+");
        // Patch204: audit found OnePlus/ColorOS/OxygenOS
        // split into two segments; also match consecutive
        // segment concatenations.
        java.util.List<String> joined204 =
                new java.util.ArrayList<String>();
        for (int i = 0; i < segments202.length; i++) {
            joined204.add(segments202[i]);
            if (i + 1 < segments202.length) {
                joined204.add(segments202[i]
                        + segments202[i + 1]);
            }
        }
        for (String[] e : BRAND_METHOD_TOKENS) {
            for (String segment202 : joined204) {
                if (segment202.equals(e[0])
                        && !name.toLowerCase(
                                java.util.Locale.US)
                                .contains("pixeldensity")) {
                    Patch132Marker.mark(
                            "Patch202Fix4.BrandMethod",
                            "BY_DESIGN", name);
                    return e[1];
                }
            }
        }
        return null;
    }

    /**
     * True when the method is brand-specific AND the current
     * profile phone is that brand, so it may delegate. A
     * brand-specific method for another brand stays fail-closed
     * empty, exactly as on a real phone of the profile brand.
     */
    private static boolean isProfileBrandMethod(String name) {
        String brand = methodBrand(name);
        if (brand == null) {
            return false;
        }
        try {
            String profile = VirtualUserSettings.effectiveBrand();
            return profile != null
                    && brand.equals(normalizeBrandFamily(profile));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Profile brand -> framework family (Patch 169). */
    private static String normalizeBrandFamily(String profile) {
        String p = profile.trim().toLowerCase(java.util.Locale.US);
        if ("redmi".equals(p) || "poco".equals(p)) {
            return "xiaomi";
        }
        if ("iqoo".equals(p)) {
            return "vivo";
        }
        if ("pixel".equals(p)) {
            return "google";
        }
        return p;
    }

    /** Patch 148 audit: callback-register shaped names; a
     *  hook failure here must not register with the real
     *  service (real values would arrive via callback). */
    private static boolean isCallbackRegister(String name) {
        return name.startsWith("register")
                || name.startsWith("request")
                || name.startsWith("listen")
                || name.startsWith("subscribe")
                || name.contains("LocationUpdates")
                || name.contains("Callback");
    }

    private static void answerReceivers(Object[] args) {
        if (args == null) {
            return;
        }
        for (Object arg : args) {
            if (arg == null) {
                continue;
            }
            if (arg instanceof android.os.ResultReceiver) {
                try {
                    ((android.os.ResultReceiver) arg).send(0, new android.os.Bundle());
                } catch (Throwable ignored) {
                }
                continue;
            }
            // Patch 159 (Diagnostics #24): vivo framework
            // passes the IResultReceiver binder, not the
            // ResultReceiver object — instanceof missed it
            // and the main thread parked to timeout. Answer
            // a binder arg exposing send(int, Bundle)
            // reflectively with an empty result.
            // Patch 161: only IInterface args can be that
            // binder; String/Integer/etc. args used to throw
            // NoSuchMethodException and write a misleading
            // ReceiverAnswerFailed marker on every blocked
            // call. No send method = not a receiver, skip
            // silently; only a real send failure is marked.
            if (!(arg instanceof android.os.IInterface)) {
                continue;
            }
            try {
                java.lang.reflect.Method send = arg.getClass()
                        .getMethod("send", int.class,
                                android.os.Bundle.class);
                send.setAccessible(true);
                send.invoke(arg, 0, new android.os.Bundle());
                Patch132Marker.mark("Patch159ReceiverAnswered", "FAKE",
                        arg.getClass().getName());
            } catch (NoSuchMethodException notReceiver) {
                continue;
            } catch (Throwable ignored) {
                Patch132Marker.mark("Patch159ReceiverAnswerFailed",
                        "ERROR", arg.getClass().getName());
            }
        }
    }

    /** Patch 137 step 3: getter-shaped method name. */
    private static boolean isGetterLike(String name) {
        return name.startsWith("get") || name.startsWith("is")
                || name.startsWith("has") || name.startsWith("query")
                || name.startsWith("list") || name.startsWith("find")
                || name.startsWith("read") || name.startsWith("peek");
    }

    /** Empty answer of the right shape; never the real value. */
    private static Object emptyValue(Class<?> type) {
        if (type == null || type == Void.TYPE) {
            return null;
        }
        if (type == String.class) {
            return "";
        }
        if (type == Boolean.TYPE || type == Boolean.class) {
            return Boolean.FALSE;
        }
        if (type == Integer.TYPE || type == Integer.class) {
            return Integer.valueOf(0);
        }
        if (type == Long.TYPE || type == Long.class) {
            return Long.valueOf(0L);
        }
        if (type == Short.TYPE || type == Short.class) {
            return Short.valueOf((short) 0);
        }
        if (type == Byte.TYPE || type == Byte.class) {
            return Byte.valueOf((byte) 0);
        }
        if (type == Float.TYPE || type == Float.class) {
            return Float.valueOf(0f);
        }
        if (type == Double.TYPE || type == Double.class) {
            return Double.valueOf(0d);
        }
        if (List.class.isAssignableFrom(type)) {
            return new ArrayList<Object>();
        }
        if (java.util.Set.class.isAssignableFrom(type)) {
            return new HashSet<Object>();
        }
        if (Map.class.isAssignableFrom(type)) {
            return new HashMap<Object, Object>();
        }
        // Patch 165: Bundle-returning AIDL getters are
        // non-null on Android (empty Bundle when nothing to
        // report); null here NPEs callers that read keys.
        if ("android.os.Bundle".equals(type.getName())) {
            return new android.os.Bundle();
        }
        if ("android.content.pm.ParceledListSlice".equals(type.getName())) {
            try {
                return top.niunaijun.blackbox.utils.compat.ParceledListSliceCompat
                        .create(new ArrayList<Object>());
            } catch (Throwable ignored) {
            }
        }
        // Telephony state objects: an empty instance is safer
        // than null for callers that dereference immediately.
        try {
            if ("android.telephony.ServiceState".equals(type.getName())
                    || "android.telephony.SignalStrength".equals(type.getName())
                    || "android.telephony.CellLocation".equals(type.getName())) {
                java.lang.reflect.Constructor<?> c = type.getDeclaredConstructor();
                c.setAccessible(true);
                return c.newInstance();
            }
        } catch (Throwable ignored) {
        }
        if (type.isArray()) {
            return java.lang.reflect.Array.newInstance(type.getComponentType(), 0);
        }
        return null;
    }
}
