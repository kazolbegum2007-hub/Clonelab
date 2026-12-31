package top.niunaijun.blackbox.fake.hook;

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
            boolean guestProcess;
            try {
                guestProcess = top.niunaijun.blackbox.BlackBoxCore
                        .get().isBlackProcess();
            } catch (Throwable t) {
                guestProcess = true;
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
                if (guestProcess
                        && isIdentityProxy(getClass().getSimpleName())) {
                    Class<?> declaring = method.getDeclaringClass();
                    String declaringName = declaring == null
                            ? "" : declaring.getName();
                    if (!"java.lang.Object".equals(declaringName)
                            && !"android.os.IInterface".equals(declaringName)
                            && !"android.os.IBinder".equals(declaringName)) {
                        if (isGetterLike(method.getName())
                                && !isFunctionalGetter(method.getName())) {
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
                        if (!isFunctionalGetter(method.getName())
                                && !isLifecycleDelegate(method.getName())) {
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
                        && (isIdentityMethod(getClass().getSimpleName(), method.getName())
                        || (isIdentityProxy(getClass().getSimpleName())
                                && !isFunctionalGetter(method.getName())
                                && !isLifecycleDelegate(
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
    private static boolean isFunctionalGetter(String name) {
        return "hasSystemFeature".equals(name)
                || "getSystemAvailableFeatures".equals(name)
                || "getPermissionInfo".equals(name)
                || "getAllNetworks".equals(name)
                || "getActiveNetwork".equals(name)
                || "isActiveNetworkMetered".equals(name)
                || "isWifiEnabled".equals(name)
                || "getWifiState".equals(name)
                || "getDisplayIds".equals(name)
                // Patch 155 (Diagnostics #20 black screen):
                // framework launch plumbing, returns the
                // activity-client controller binder, no
                // identity. Blocking it nulls the controller
                // and ActivityClient.getDisplayId NPEs at
                // performLaunchActivity.
                || "getActivityClientController".equals(name)
                || "getSystemService".equals(name);
    }

    /**
     * Patch 148: lifecycle unknowns that may delegate, exact
     * names seen in Diagnostics. Patch 162: teardown PREFIXES
     * (unregister/remove/stop/cancel/close/release/detach/
     * abandon/finish) no longer delegate in the guest — an
     * unknown teardown-shaped method could be a renamed
     * identity method, and known teardown methods have their
     * own hooks (unregisterReceiver, stopService,
     * cancelNotificationWithTag, removeUpdates...). Unknown
     * teardown now gets the fail-closed empty answer (with
     * answerReceivers) in classification above.
     */
    private static boolean isLifecycleDelegate(String name) {
        // Patch 148 audit: functional unknowns with no
        // identity return (vibrate/wakelock/biometric/vpn
        // prepare/appwidget bind) delegate; identity-bearing
        // unknowns still block.
        if ("vibrate".equals(name)
                || "acquireWakeLock".equals(name)
                || "authenticate".equals(name)
                || "prepare".equals(name)
                || "bindAppWidgetId".equals(name)
                || "bindRemoteViewsService".equals(name)) {
            return true;
        }
        // Patch 157 (Diagnostics #22 lag): autofill client
        // registration carries a SyncResultReceiver the main
        // thread waits on; blocking it stalls every text
        // field focus ~5s. No identity return.
        if ("addServiceClient".equals(name)
                || "handleApplicationCrash".equals(name)
                || "serviceDoneExecuting".equals(name)
                || "publishContentProviders".equals(name)
                || "fixupAppDir".equals(name)
                || "reportStart".equals(name)
                || "serviceDone".equals(name)
                || "checkPermission".equals(name)
                || "checkUidPermission".equals(name)) {
            return true;
        }
        // Patch 162 audit: exact-name unregister counterparts
        // whose register hook delegates to the real service
        // (registerNetworkCallback/requestNetwork,
        // registerClientAsUser/registerRouter2). Blocking
        // these would strand the real registration and keep
        // real-value delivery alive; they return no identity.
        if ("unregisterNetworkCallback".equals(name)
                || "unregisterClient".equals(name)
                || "unregisterRouter2".equals(name)
                // Same shape, re-audit: register side delegates
                // to the real service, teardown has no hook.
                || "removeClient".equals(name)
                || "removeAccessibilityInteractionConnection"
                        .equals(name)
                || "finishSession".equals(name)
                || "cancelSession".equals(name)
                || "releaseVirtualDisplay".equals(name)
                || "cancelVibrate".equals(name)
                // Binder-level teardown names (framework
                // unregisterNetworkCallback calls
                // releaseNetworkRequest; grantUriPermission
                // delegates, revoke counterpart has no hook).
                || "releaseNetworkRequest".equals(name)
                || "revokeUriPermission".equals(name)
                || "revokeUriPermissionAsUser".equals(name)) {
            return true;
        }
        // Patch 162: no teardown-prefix delegation (see above).
        return false;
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
