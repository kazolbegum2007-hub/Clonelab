package top.niunaijun.blackbox.app;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.net.DhcpInfo;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.util.Log;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Array;
import java.text.SimpleDateFormat;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import black.android.content.pm.BRParceledListSlice;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.GmsCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.utils.compat.ParceledListSliceCompat;

/**
 * Hook-audit recorder for CloneLab Patch 20 (Hook-audit Diagnostics).
 *
 * Central sink for the per-clone identity-API audit: Group B calls
 * {@link #record} from the binder-proxy dispatcher
 * (ClassInvocationStub — one place covers every proxy at once) and
 * Group B/C call {@link #recordPine} directly from the Pine hooks and
 * SystemProviderStub, which never pass through the dispatcher.
 *
 * What is written: one line per identity-API call, but de-duplicated —
 * a file line is written only the first time a
 * user|package|api|context key is seen (Patch 91: the queried-package
 * call context is part of the key, so different queried packages do
 * not swallow each other), or when the classification (source)
 * for that key CHANGES. Repeated identical calls only bump an
 * in-memory counter, so the log stays small and readable.
 *
 * Classification (source) values:
 * PROFILE — the returned value matches the profile fake for this user.
 * FAKE    — a fixed/empty fake (empty list, "", 0, -1, fixed constant).
 * REAL    — the real phone value leaked (or an unmatched hook fell through).
 * EMPTY   — the hook returned null.
 * BY_DESIGN — the value passes through on purpose (not an identifier).
 * ERROR   — the hook threw.
 *
 * The classifier table keys are the EXACT strings the dispatcher
 * matches: Method.getName() on the AIDL interface method, i.e. the
 * @ProxyMethod values in the proxy files (e.g. "getConnectionInfo",
 * lowercase g — the hook class is named GetConnectionInfo, but the
 * dispatcher never sees the class name).
 *
 * Never throws, never blocks: every public entry point is wrapped in
 * try/catch (Throwable) and returns silently when there is no context
 * or no filesDir. File format mirrors AppLogger: filesDir/diagnostics,
 * 2 MB max, rotate to hook-audit.log.1.
 *
 * Patch 46 (Live Trace): record / recordPine / recordFailedStat also
 * forward every event to LiveTrace.record — tracing ON means every
 * call is recorded there with no dedup, tracing OFF means the forward
 * is a cheap no-op. The dedup in this file is unchanged.
 */
public class HookAudit {

    public static final String FILE_NAME = "hook-audit.log";

    // Patch 137 step 1: one logcat line per process when the
    // audit file cannot be written (was fully silent).
    private static final java.util.concurrent.atomic.AtomicBoolean
            sWriteFailureLogged =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private static final String ROTATED_NAME = FILE_NAME + ".1";
    private static final long MAX_BYTES = 2 * 1024 * 1024L;
    // Patch 167: 48 truncated declaring-class + method names in
    // unknown-method markers (e.g. IWindowManager.getDefaultDi...),
    // so the exact blocked method could not be identified from a
    // diagnostics export. 160 matches the marker detail cap.
    private static final int PREVIEW_MAX = 160;

    private static final String HEADER =
            "# HookAudit — one line per first-seen / source-changed identity-API call.\n"
            + "# Columns: HH:MM:SS | user=<id> | pkg=<package> | api=<proxy>.<method> | source=<SOURCE> | value=<preview>\n"
            + "# Sources: PROFILE = matches the profile fake, FAKE = fixed/empty fake, REAL = real phone value leaked,\n"
            + "#          EMPTY = null result, BY_DESIGN = passes through or mixed by design, ERROR = hook threw,\n"
            + "#          UNVERIFIED = install only, no served value proven yet.";

    /** Method names the dispatcher matches (Method.getName() / @ProxyMethod values). */
    private static final Set<String> WATCHED = new HashSet<String>();

    /** Watched methods whose real value passes through by design (not an identifier). */
    private static final Set<String> BY_DESIGN = new HashSet<String>();

    static {
        // Telephony — ITelephonyManagerProxy (Audit 7 §2a).
        add("getDeviceId");
        add("getImeiForSlot");
        add("getMeidForSlot");
        add("getLine1NumberForDisplay");
        add("getSubscriberId");
        add("getDeviceIdWithFeature");
        add("getCellLocation");
        add("getAllCellInfo");
        add("getSimCountryIso");
        add("getSimCountryIsoForPhone");
        add("getNetworkCountryIso");
        add("getNetworkCountryIsoForPhone");
        add("getSimOperator");
        add("getNetworkOperator");
        add("getSimOperatorName");
        add("getNetworkOperatorName");
        add("getSimSerialNumber");
        add("getNeighboringCellInfo");
        add("getNetworkTypeForSubscriber");
        BY_DESIGN.add("getNetworkTypeForSubscriber");

        // IPhoneSubInfo — added in Patch 19 (IPhoneSubInfoProxy).
        // Patch 39: the no-arg legacy variants live here too;
        // getDeviceId / getSubscriberId were already watched above
        // (one table entry covers both proxies — the dispatcher
        // matches by method name only).
        add("getLine1NumberForSubscriber");
        add("getSubscriberIdForSubscriber");
        add("getIccSerialNumberForSubscriber");
        add("getMsisdnForSubscriber");
        add("getDeviceIdForSubscriber");
        add("getImeiForSubscriber");
        add("getMeidForSubscriber");
        add("getIccSerialNumber");
        add("getLine1Number");
        add("getVoiceMailNumber");
        add("getVoiceMailAlphaTag");
        // Patch 39: the *ForSubscriber voicemail variants (IPhoneSubInfoProxy).
        add("getVoiceMailNumberForSubscriber");
        add("getVoiceMailAlphaTagForSubscriber");

        // Device identifiers — IDeviceIdentifiersPolicyProxy (Patch 24).
        add("getSerialForPackage");

        // ISub — ISubProxy (incl. getAvailableSubscriptionInfoList, Patch 19).
        add("getActiveSubscriptionInfoList");
        add("getAllSubInfoList");
        add("getAccessibleSubscriptionInfoList");
        add("getActiveSubscriptionInfo");
        add("getActiveSubscriptionInfoForSimSlotIndex");
        add("getActiveSubIdList");
        add("getActiveSubInfoCount");
        add("getActiveSubInfoCountMax");
        add("getSubscriptionId");
        add("getDefaultSubId");
        add("getDefaultDataSubId");
        add("getDefaultSmsSubId");
        add("getDefaultVoiceSubId");
        add("getAvailableSubscriptionInfoList");
        add("getActiveSubscriptionInfoForIccId");
        add("getSlotIndex");
        add("getSubId");
        add("getPhoneId");
        add("isActiveSubId");
        add("getSimStateForSubscriber");
        add("getActiveDataSubscriptionId");
        add("getOpportunisticSubscriptions");
        add("getDefaultSubIdAsUser");
        add("getDefaultDataSubIdAsUser");
        add("getDefaultSmsSubIdAsUser");
        add("getDefaultVoiceSubIdAsUser");

        // Wi-Fi — IWifiManagerProxy. getDhcpInfo gained a hook in
        // Patch 21 (profile local IP / gateway / DNS, no longer the
        // real local IP); getSingleScanResults gained its hook in
        // Patch 39 (it used to live only on the dead wifiscanner
        // proxy); getFactoryMacAddresses and
        // getPrivilegedConnectedNetwork gained hooks / watching in
        // Patch 39 (the first leaked the real factory MACs, the
        // second returned null with no Diagnostics line).
        add("getConnectionInfo");
        add("getConfiguredNetworks");
        add("getPrivilegedConfiguredNetworks");
        add("getScanResults");
        add("getSingleScanResults");
        add("getDhcpInfo");
        add("getFactoryMacAddresses");
        add("getPrivilegedConnectedNetwork");

        // Connectivity — IConnectivityManagerProxy. getLinkProperties
        // is faked there (Patch 21: real link addresses rewritten to
        // the profile IP) but was invisible in Diagnostics; watched
        // since Patch 39.
        add("getLinkProperties");

        // Patch 93: register*NetworkCallback — watched so the
        // Binder proxy logs these calls with result/error (second
        // visibility channel: whether the real service accepts
        // Chromium's registration, alongside the Pine callback
        // hook in BActivityThread).
        add("registerNetworkCallback");
        add("registerDefaultNetworkCallback");
        add("unregisterNetworkCallback");

        // Bluetooth — IBluetoothProxy ("bluetooth" service) and
        // IBluetoothManagerProxy ("bluetooth_manager" service) share the
        // same method names, so one table entry covers both.
        add("getBondedDevices");
        add("getAddress");
        add("getName");
        // Patch 113: bonded-device name delivery —
        // BluetoothDevice.getName()/getAlias() delegate to these
        // IBluetooth methods, which IBluetoothProxy now answers
        // with the fake bonded name for the fake bonded address.
        add("getRemoteName");
        add("getRemoteAlias");
        add("getRemoteAliasWithAttribution");

        // Location — ILocationManagerProxy. getLastKnownLocation has no such
        // method on the modern ILocationManager AIDL (Audit 7: DEAD) but is
        // watched so a future AIDL / hook is covered.
        add("getLastLocation");
        add("getLastKnownLocation");
        add("getCurrentLocation");
        add("requestLocationUpdates");

        // PackageManager — IPackageManagerProxy.
        add("getInstallerPackageName");
        add("getInstallSourceInfo");
        add("getInstalledApplications");
        add("getInstalledPackages");
        add("getPackageInfo");
    }

    private static void add(String methodName) {
        WATCHED.add(methodName);
    }

    /** One entry per user|package|api key: first-seen time, call count, last source, last value. */
    private static final class DedupEntry {
        final long firstSeen;
        int count;
        String lastSource;
        String lastValue;

        DedupEntry(long firstSeen, String source, String value) {
            this.firstSeen = firstSeen;
            this.count = 1;
            this.lastSource = source;
            this.lastValue = value;
        }
    }

    private static final ConcurrentHashMap<String, DedupEntry> sSeen =
            new ConcurrentHashMap<String, DedupEntry>();

    /**
     * Patch 95: cap for the two unbounded dedup maps (sSeen,
     * sSeenFailedStats) — keys are per user|package|api|context (or
     * per failed path), so a long-lived guest process can grow them
     * without bound. Clearing only resets the dedup window: the next
     * call for a key writes one audit line again, as if first seen.
     * The count is in-memory only and never surfaced, so no
     * statistic is lost.
     */
    private static final int MAX_DEDUP_ENTRIES = 1000;

    /**
     * Per-call audit context, set by a hook just before it returns
     * (Patch 41). The dispatcher calls record() in finally right after
     * the hook, on the same thread — so a hook can attach the one thing
     * the classifier cannot see: WHAT was asked (queried package,
     * network, ...). Consumed (cleared) by the next record() call,
     * watched or not, so it can never attach to a later call.
     */
    private static final ThreadLocal<String> sCallContext = new ThreadLocal<String>();

    /**
     * Attach short per-call context to the audit line the dispatcher
     * is about to write for this call, e.g. "pkg=com.metokj.meto
     * flags=64" or "net=100 iface=wlan0". Call from the hook, just
     * before returning. Never throws.
     */
    public static void setCallContext(String context) {
        try {
            if (context == null) {
                sCallContext.remove();
            } else {
                sCallContext.set(context);
            }
        } catch (Throwable ignored) {
            // Never throw out of the audit path.
        }
    }

    private static String takeCallContext() {
        try {
            String context = sCallContext.get();
            sCallContext.remove();
            return context;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Patch 41 (OsStub diagnostics): one audit line per distinct path
     * whose stat() failed — first-seen per path per process. Only
     * failed stats are recorded, never successful ones, so this cannot
     * flood the log. Source EMPTY (the file is absent); the value is
     * the path the app asked for, plus " =&gt; redirected" when the IO
     * redirect rewrote it. Answers Diagnostics #20's question: which
     * file was Meto measuring (File.length() on a missing file) just
     * before the k2b email failure in #19. Never throws.
     */
    private static final ConcurrentHashMap<String, Boolean> sSeenFailedStats =
            new ConcurrentHashMap<String, Boolean>();

    public static void recordFailedStat(String path) {
        try {
            if (path == null || path.length() == 0) {
                return;
            }
            if (sSeenFailedStats.size() >= MAX_DEDUP_ENTRIES) {
                sSeenFailedStats.clear();
            }
            if (sSeenFailedStats.putIfAbsent(path, Boolean.TRUE) != null) {
                // Patch 46: the audit line stays first-seen, but the
                // live trace records every failed stat (sampled 1/sec
                // inside LiveTrace, so a stat flood cannot fill it).
                LiveTrace.record("OsStub.stat", "EMPTY", path, false, "stat failed");
                return;
            }
            // Patch 46: same trace forward for the first sight too.
            LiveTrace.record("OsStub.stat", "EMPTY", path, false, "stat failed");
            writeLine(currentUserId(), currentPackage(), "OsStub.stat", "EMPTY", path);
        } catch (Throwable ignored) {
            // Never throw out of the audit path.
        }
    }

    private HookAudit() {
    }

    /**
     * True iff methodName is in the classifier table. Group B calls this
     * from the dispatcher before recording, so unwatched methods cost
     * nothing.
     */
    public static boolean isWatched(String methodName) {
        if (methodName == null) {
            return false;
        }
        return WATCHED.contains(methodName);
    }

    /**
     * Classify + maybe write one audit event for a binder-proxy call.
     * Never throws, never blocks.
     *
     * @param proxy  proxy class simple name, e.g. "ITelephonyManagerProxy"
     * @param method dispatcher-matched method name, e.g. "getImeiForSlot"
     * @param matched true iff a MethodHook matched and ran for this call
     * @param result  the value returned to the caller (may be null)
     * @param error   the exception thrown by the hook/call, or null
     */
    public static void record(String proxy, String method, boolean matched, Object result, Throwable error) {
        try {
            // Patch 41: take the hook's per-call context FIRST, so a
            // context set for an unwatched method can never leak into
            // a later call on this thread.
            String context = takeCallContext();
            if (method == null || !isWatched(method)) {
                return;
            }
            String source = classify(method, matched, result, error, context);
            String api = (proxy == null ? "?" : proxy) + "." + method;
            String value = preview(method, result);
            if (context != null && context.length() > 0) {
                value = context + " | " + value;
            }
            // Patch 46: live trace gets EVERY call, no dedup (the
            // forward is a no-op while tracing is off). Traced first
            // so a dedup/file failure below can never swallow the line.
            LiveTrace.record(api, source, value, error == null, errorName(error));
            // Patch 91: thread the queried-package context through —
            // without it, a getPackageInfo EMPTY for a different
            // queried package is swallowed by an earlier same-source
            // line (the old key was user|calling-pkg|api only).
            maybeWrite(api, source, value, context);
        } catch (Throwable ignored) {
            // Never throw out of the audit path.
        }
    }

    /**
     * Direct recording for Pine hooks and SystemProviderStub (no
     * classification — the caller already knows the source). Never
     * throws, never blocks.
     *
     * @param api          full api id, e.g. "SystemProviderStub.android_id"
     *                     or "Pine.NetworkInterface.getHardwareAddress"
     * @param source       one of PROFILE / FAKE / REAL / EMPTY / ERROR
     * @param valuePreview short preview of the returned value (may be null)
     */
    // Final-audit inner honesty: wrapper install() methods
    // swallow inner Pine failures, so their HookHealth row
    // used to read OK ("install() returned") even when an
    // inner identity hook never installed and the real value
    // would be served. Every inner install failure notes
    // itself here; the install site snapshots the count
    // before/after and records FAILED when it grew, so the
    // launch gate blocks the clone.
    private static final java.util.concurrent.atomic.AtomicInteger
            sInstallFailureCount =
            new java.util.concurrent.atomic.AtomicInteger();

    public static void noteInstallFailure(String api) {
        sInstallFailureCount.incrementAndGet();
    }

    public static int installFailureCount() {
        return sInstallFailureCount.get();
    }

    public static void recordPine(String api, String source, String valuePreview) {
        try {
            if (api == null || source == null) {
                return;
            }
            if ("ERROR".equals(source) && valuePreview != null
                    && valuePreview.contains("install failed")) {
                noteInstallFailure(api);
            }
            // Patch 46: live trace gets EVERY call, no dedup — this is
            // also the path Worker 2's OsStub.open-shared.* lines take,
            // so shared-path opens are traced (subject to OsStub's own
            // per-path first-sight gate, which lives in OsStub.java).
            // Traced first so a dedup/file failure below can never
            // swallow the line.
            LiveTrace.record(api, source, valuePreview == null ? "null" : valuePreview,
                    !"ERROR".equals(source), "ERROR".equals(source) ? "hook threw" : "ok");
            // Patch 91: recordPine callers carry no call context —
            // pass null, so the dedup key is unchanged for them.
            maybeWrite(api, source, valuePreview == null ? "null" : valuePreview, null);
        } catch (Throwable ignored) {
            // Never throw out of the audit path.
        }
    }

    /** Short error identity for the trace reason column: class name only, never the message. */
    private static String errorName(Throwable error) {
        try {
            return error == null ? "ok" : error.getClass().getSimpleName();
        } catch (Throwable ignored) {
            return "?";
        }
    }

    /** Returns {@code new File(new File(ctx.getFilesDir(), "diagnostics"), FILE_NAME)}. */
    public static File auditFile(Context ctx) {
        return new File(new File(ctx.getFilesDir(), "diagnostics"), FILE_NAME);
    }

    // ------------------------------------------------------------------
    // Classification
    // ------------------------------------------------------------------

    private static String classify(String method, boolean matched, Object result, Throwable error, String context) {
        try {
            // 1. Hook threw.
            if (error != null) {
                return "ERROR";
            }
            // 2. Passes through by design.
            if (BY_DESIGN.contains(method)) {
                return "BY_DESIGN";
            }
            // 3. No hook matched — the real service answered.
            if (!matched) {
                return "REAL";
            }
            // 4. Null result.
            if (result == null) {
                return "EMPTY";
            }
            // 5. Empty / zero / sentinel fake.
            if (isEmptyFake(result)) {
                return "FAKE";
            }
            // 5b. "No SIM" is the fake answer for the SIM-state query
            // (TelephonyManager.SIM_STATE_ABSENT == 1, not 0/-1).
            if ("getSimStateForSubscriber".equals(method)
                    && result instanceof Number
                    && ((Number) result).intValue() == 1) {
                return "FAKE";
            }
            // 5c. "SIM ready" is the fake answer for the SIM-state
            // query once the Patch 22 fake SIM exists
            // (TelephonyManager.SIM_STATE_READY == 5): a matched hook
            // returning 5 means the fake SIM reported READY, so it is
            // the profile fake, not a leak. (1 == ABSENT stays FAKE
            // per 5b above.)
            if ("getSimStateForSubscriber".equals(method)
                    && result instanceof Number
                    && ((Number) result).intValue() == 5) {
                return "PROFILE";
            }
            // 5d. Patch 125: LinkProperties and DhcpInfo are
            // mixed by design, profile IP and gateway with real
            // DNS servers kept for working resolution. Calling
            // that PROFILE hid the real DNS, so a profile IP
            // match reads BY_DESIGN and anything else, a real
            // leak shape, reads REAL. The check reads fields
            // and the call context only, never the served
            // object getters, so classification cannot recurse
            // into the Patch 111 getter hooks.
            if ("getLinkProperties".equals(method)
                    || "getDhcpInfo".equals(method)) {
                return mixedNetworkMatchesProfile(method, result, context)
                        ? "BY_DESIGN" : "REAL";
            }
            // 6. Matches the expected profile fake for this method.
            if (matchesProfile(method, result)) {
                return "PROFILE";
            }
            // 7. Known fixed fake constant.
            if (isFixedFake(result)) {
                return "FAKE";
            }
            // 8. Anything else is the real value.
            return "REAL";
        } catch (Throwable ignored) {
            return "REAL";
        }
    }

    /** Empty list/array/set/map, "", 0, -1 or false. */
    private static boolean isEmptyFake(Object result) {
        if (result instanceof Collection) {
            return ((Collection<?>) result).isEmpty();
        }
        if (result instanceof Map) {
            return ((Map<?, ?>) result).isEmpty();
        }
        // ParceledListSlice is not a Collection — the empty-slice fakes
        // (getConfiguredNetworks, getScanResults) must still read FAKE.
        // (Patch 21 hotfix: reached through the mirror — the class is
        // hidden from the SDK 28 stubs.)
        if (ParceledListSliceCompat.isParceledListSlice(result)) {
            java.util.List<?> list = BRParceledListSlice.get(result).getList();
            return list == null || list.isEmpty();
        }
        if (result.getClass().isArray()) {
            return Array.getLength(result) == 0;
        }
        if (result instanceof CharSequence) {
            return ((CharSequence) result).length() == 0;
        }
        if (result instanceof Number) {
            long v = ((Number) result).longValue();
            return v == 0 || v == -1;
        }
        if (result instanceof Boolean) {
            return !((Boolean) result).booleanValue();
        }
        return false;
    }

    /** Result equals one of the known fixed fake constants. */
    private static boolean isFixedFake(Object result) {
        String s = safeString(result);
        if (s == null) {
            return false;
        }
        if (VirtualUserSettings.DEFAULT_FAKE_MAC.equalsIgnoreCase(s)
                || VirtualUserSettings.DEFAULT_FAKE_IP.equals(s)
                || "02:00:00:00:00:00".equalsIgnoreCase(s)
                || "BlackBox_Wifi".equals(s)
                || "Android".equals(s)) {
            return true;
        }
        // Patch 113: the shared md5(hostPkg) value is deliberately
        // NOT recognised as a fixed fake any more. It was the old
        // IPhoneSubInfoProxy fallback for unset IMEI/MEID/IMSI —
        // identical for every user and different from the per-user
        // derived values Diagnostics displays. Those hooks now use
        // effectiveImei()/effectiveMeid()/effectiveImsi(), so if
        // the shared MD5 ever appears again it is a regression and
        // must classify REAL (matchesProfile above already failed),
        // not hide as FAKE.
        return false;
    }

    /**
     * True iff the result equals the expected fake computed from the
     * profile holder for this method. getCellLocation / location
     * methods: non-null result while fake location is enabled means
     * the fake location was delivered.
     */
    private static boolean matchesProfile(String method, Object result) {
        try {
            String s = safeString(result);

            // Location: a non-null result while fake location is on is
            // the fake location (null was already classified EMPTY).
            if ("getCellLocation".equals(method)
                    || "getLastLocation".equals(method)
                    || "getLastKnownLocation".equals(method)
                    || "getCurrentLocation".equals(method)) {
                return BLocationManager.isFakeLocationEnable();
            }

            // WifiInfo: its toString carries SSID, MAC and IP — match
            // any of the expected profile values inside it.
            if ("getConnectionInfo".equals(method)) {
                if (s == null) {
                    return false;
                }
                String ssid = VirtualUserSettings.fakeSavedSsid();
                if (ssid != null && !ssid.isEmpty() && s.contains(ssid)) {
                    return true;
                }
                String mac = VirtualUserSettings.effectiveMacAddress();
                if (mac != null && !mac.isEmpty() && s.contains(mac)) {
                    return true;
                }
                if (s.contains(VirtualUserSettings.DEFAULT_FAKE_MAC)) {
                    return true;
                }
                String ip = VirtualUserSettings.effectiveLocalIp(VirtualUserSettings.getLocalIp());
                return s.contains(ip);
            }

            if (s == null) {
                return false;
            }

            // IMEI / device id — compare against the effective
            // (profile or per-user derived) value, not the raw stored
            // one: the derived IMEI would otherwise read REAL.
            if ("getDeviceId".equals(method)
                    || "getDeviceIdWithFeature".equals(method)
                    || "getImeiForSlot".equals(method)
                    || "getDeviceIdForSubscriber".equals(method)
                    || "getImeiForSubscriber".equals(method)) {
                return equalsAny(s, VirtualUserSettings.effectiveImei(),
                        VirtualUserSettings.effectiveMeid());
            }
            // MEID.
            if ("getMeidForSlot".equals(method)
                    || "getMeidForSubscriber".equals(method)) {
                return equalsAny(s, VirtualUserSettings.effectiveMeid());
            }
            // IMSI.
            if ("getSubscriberId".equals(method)
                    || "getSubscriberIdForSubscriber".equals(method)) {
                return equalsAny(s, VirtualUserSettings.effectiveImsi());
            }
            // Phone number / MSISDN.
            if ("getLine1NumberForDisplay".equals(method)
                    || "getLine1NumberForSubscriber".equals(method)
                    || "getLine1Number".equals(method)
                    || "getMsisdnForSubscriber".equals(method)) {
                return equalsAny(s, VirtualUserSettings.effectiveLine1Number()); // Patch 112: migrated/derived value
            }
            // SIM serial (ICCID) — derived from the profile IMSI.
            if ("getSimSerialNumber".equals(method)
                    || "getIccSerialNumberForSubscriber".equals(method)
                    || "getIccSerialNumber".equals(method)) {
                String expected = VirtualUserSettings.effectiveSimSerial(VirtualUserSettings.getImsi());
                return expected != null && expected.equals(s);
            }
            // Serial for package — the per-user fake serial
            // (effectiveSerial): profile override when set, else the
            // derived 12-hex value. Same value ro.serialno, the
            // /proc/cpuinfo Serial line and the /sys serial files
            // report, so the channels agree. A real leak reads REAL.
            if ("getSerialForPackage".equals(method)) {
                String expected = VirtualUserSettings.effectiveSerial();
                return expected != null && expected.equals(s);
            }
            // Patch 39 — installer: the hook returns the constant
            // "com.android.vending" (IPackageManagerProxy
            // GetInstallerPackageName). Anything else is the real
            // installer (or a host fall-through).
            if ("getInstallerPackageName".equals(method)) {
                return "com.android.vending".equals(s);
            }
            // Patch 39 — install source: InstallSourceInfo is absent
            // from the SDK 28 stubs, so read it only by reflection
            // (the proxy builds it the same way). Do NOT use
            // safeString/toString here — the value must come from
            // the getters. The hook verifies initiating == installing
            // == "com.android.vending" and originating == null; a
            // real-PMS fall-through returns the real installer.
            if ("getInstallSourceInfo".equals(method)) {
                try {
                    Class<?> clazz = Class.forName("android.content.pm.InstallSourceInfo");
                    String initiating = (String) clazz.getMethod("getInitiatingPackageName").invoke(result);
                    String installing = (String) clazz.getMethod("getInstallingPackageName").invoke(result);
                    return "com.android.vending".equals(initiating)
                            && "com.android.vending".equals(installing);
                } catch (Throwable ignored) {
                    return false;
                }
            }
            // Patch 39 — installed lists: the hooks return the
            // virtual PM's per-user list (BPackageManagerService
            // getInstalledApplications / getInstalledPackages), which
            // already hides the cloned GMS shim packages
            // (GmsCore.isGoogleAppOrService). PROFILE iff every entry
            // is a real virtual install for this user and none is a
            // Google app/service. The result is a ParceledListSlice
            // (unwrap with BRParceledListSlice, as resultContentString
            // does) — a plain List is accepted too, defensively.
            if ("getInstalledApplications".equals(method)
                    || "getInstalledPackages".equals(method)) {
                java.util.List<?> list = unwrapPmList(result);
                if (list == null || list.isEmpty()) {
                    return false;
                }
                int userId = BActivityThread.getUserId();
                for (Object e : list) {
                    String pkg = pmListPackageName(e);
                    if (pkg == null) {
                        return false;
                    }
                    if (GmsCore.isGoogleAppOrService(pkg)) {
                        return false;
                    }
                    if (BlackBoxCore.getBPackageManager().getPackageInfo(pkg, 0, userId) == null) {
                        return false;
                    }
                }
                return true;
            }
            // Patch 41 — Diagnostics #19: the SAME package
            // (com.metokj.meto) read PROFILE on one call and REAL on
            // the next. That is not a fall-through: the hook returns
            // the virtual record whenever the virtual lookup succeeds,
            // and it only falls through for host-visible packages
            // (meto is not one — AppSystemEnv's list has webview, not
            // meto). The cause is flag-dependent signatures:
            // PackageManagerCompat populates signatures ONLY when the
            // caller passed GET_SIGNATURES, while this check fetched
            // the expected record with flag 0 (signatures null) — so
            // a GET_SIGNATURES call mismatched on signatures and read
            // REAL. A null signatures array now means "not requested",
            // not "different": compare signatures only when BOTH sides
            // have them (version already matched above). This cannot
            // mask a real-PMS fall-through — a fall-through implies
            // the virtual lookup failed, i.e. expected == null above,
            // which still reads REAL.
            if ("getPackageInfo".equals(method)) {
                if (!(result instanceof PackageInfo)) {
                    return false;
                }
                PackageInfo info = (PackageInfo) result;
                try {
                    PackageInfo expected = BlackBoxCore.getBPackageManager()
                            .getPackageInfo(info.packageName, 0, BActivityThread.getUserId());
                    if (expected == null) {
                        // Patch 90: WebView's expected value is the REAL
                        // host record, NOT the fake — the hook is
                        // specified to return the host record for
                        // WebView (IPackageManagerProxy.GetPackageInfo).
                        // isFakePackageVersion CANNOT tell them apart:
                        // the fake's version is parsed from the real
                        // WebView UA, so the real record's versionName
                        // / versionCode equal the fake's and it would
                        // misread REAL as PROFILE. Distinguish on the
                        // load-bearing flag instead: the fake carries
                        // only FLAG_SYSTEM, the real host record carries
                        // FLAG_INSTALLED (WebViewFactory requires it).
                        // A WebView result without FLAG_INSTALLED is
                        // the fake shape and still reads PROFILE.
                        if (AppSystemEnv.isWebViewPackage(info.packageName)) {
                            return info.applicationInfo == null
                                    || (info.applicationInfo.flags & ApplicationInfo.FLAG_INSTALLED) == 0;
                        }
                        // Patch 53: the profile-faked system packages
                        // (Play Store / GMS) have no virtual
                        // record — the fake itself is the expected
                        // value, so an exact fake match reads PROFILE
                        // and anything else (e.g. a host fall-through)
                        // still reads REAL.
                        return FakeSystemPackages.isFakePackageVersion(info);
                    }
                    // Patch 91, Diagnostics #26: the #26 PROFILE label
                    // on the WebView query was a classifier artifact,
                    // not the P53 fake. When P90's pre-install creates
                    // a virtual WebView record, the version-compare
                    // branch below labels ANY version-matching record
                    // PROFILE and never reaches the FLAG_INSTALLED
                    // check (which only runs when no virtual record
                    // exists). A virtual record never carries
                    // FLAG_INSTALLED (generateApplicationInfo copies
                    // parsed-APK flags), so a WebView result WITH the
                    // flag is the REAL host record — return false
                    // (not PROFILE) before comparing versions. A
                    // WebView result without the flag still reads
                    // PROFILE via the version match below; the P53
                    // fake still reads PROFILE via the expected==null
                    // branch above.
                    if (AppSystemEnv.isWebViewPackage(info.packageName)
                            && info.applicationInfo != null
                            && (info.applicationInfo.flags & ApplicationInfo.FLAG_INSTALLED) != 0) {
                        return false;
                    }
                    if (!Objects.equals(info.versionName, expected.versionName)
                            || info.versionCode != expected.versionCode) {
                        return false;
                    }
                    if (info.signatures != null && expected.signatures != null) {
                        return sameSignatures(info.signatures, expected.signatures);
                    }
                    return true;
                } catch (Throwable ignored) {
                    return false;
                }
            }
            // Operator code (MCC+MNC) — derived from profile country / IMSI.
            if ("getSimOperator".equals(method)
                    || "getNetworkOperator".equals(method)) {
                String expected = VirtualUserSettings.effectiveOperatorCode(
                        VirtualUserSettings.getCountryCode(), VirtualUserSettings.getImsi());
                return expected != null && expected.equals(s);
            }
            // Country ISO — profile country, lower-cased by the hooks.
            if ("getSimCountryIso".equals(method)
                    || "getSimCountryIsoForPhone".equals(method)
                    || "getNetworkCountryIso".equals(method)
                    || "getNetworkCountryIsoForPhone".equals(method)) {
                String country = VirtualUserSettings.getCountryCode();
                return country != null && !country.isEmpty()
                        && country.toLowerCase(Locale.US).equals(s.toLowerCase(Locale.US));
            }
            // Bluetooth name — profile device name (else neutral "Android",
            // caught by the fixed-fake step).
            if ("getName".equals(method)) {
                String expected = VirtualUserSettings.effectiveDeviceName(VirtualUserSettings.getDeviceName());
                return expected != null && expected.equals(s);
            }
            // Patch 22 — DhcpInfo: its toString carries the dotted IP,
            // gateway and DNS, so match the profile local IP inside it
            // (mirror the getConnectionInfo case above). The gateway /
            // DNS are the profile IP with its last octet replaced by 1,
            // so the profile IP itself is what proves the fake.
            if ("getDhcpInfo".equals(method)) {
                // Patch 125: classified in classify step 5d by
                // field read. No toString check here, so the
                // served object getters are never invoked.
                return false;
            }
            // Patch 39 — LinkProperties: IConnectivityManagerProxy
            // rewrites the real link addresses to the profile IP, so
            // match the profile local IP inside its toString, same
            // rule as getDhcpInfo above. A real leak still reads REAL.
            if ("getLinkProperties".equals(method)) {
                // Patch 125: see getDhcpInfo above.
                return false;
            }
            // Patch 39 — factory MACs: getFactoryMacAddresses returns
            // a String[], whose plain toString is an opaque object
            // reference, so compare the ELEMENTS against the profile
            // MAC (or the fixed fake MAC). Any other address is a
            // real leak and must still read REAL.
            if ("getFactoryMacAddresses".equals(method)) {
                if (result != null && result.getClass().isArray()) {
                    String mac = VirtualUserSettings.effectiveMacAddress();
                    int n = Array.getLength(result);
                    for (int i = 0; i < n; i++) {
                        Object elem = Array.get(result, i);
                        if (elem instanceof String) {
                            String addr = (String) elem;
                            if ((mac != null && !mac.isEmpty() && mac.equalsIgnoreCase(addr))
                                    || VirtualUserSettings.DEFAULT_FAKE_MAC.equalsIgnoreCase(addr)) {
                                return true;
                            }
                        }
                    }
                }
                return false;
            }
            // Patch 22 — subscriptions: a list or a single
            // SubscriptionInfo. Compare content, never instanceof
            // alone: a hook-failure fallback to the real service
            // returns the real ICCID / operator, which must still
            // read REAL. The ICCID check is the reliable one (every
            // SubscriptionInfo carries it); the operator code is a
            // second check for lists whose toString prints it whole.
            if ("getActiveSubscriptionInfoList".equals(method)
                    || "getAllSubInfoList".equals(method)
                    || "getAccessibleSubscriptionInfoList".equals(method)
                    || "getAvailableSubscriptionInfoList".equals(method)
                    || "getActiveSubscriptionInfo".equals(method)
                    || "getActiveSubscriptionInfoForSimSlotIndex".equals(method)
                    || "getActiveSubscriptionInfoForIccId".equals(method)) {
                String content = resultContentString(result);
                String simSerial = VirtualUserSettings.effectiveSimSerial();
                if (simSerial != null && !simSerial.isEmpty() && content.contains(simSerial)) {
                    return true;
                }
                String op = VirtualUserSettings.effectiveOperatorCode();
                return op != null && !op.isEmpty() && content.contains(op);
            }
            // Patch 22 — Wi-Fi scan / saved networks: the result is a
            // list (or ParceledListSlice) of ScanResult /
            // WifiConfiguration, whose toString carries SSIDs and
            // BSSIDs. Match any fake scan SSID, any fake scan BSSID,
            // or the fake saved SSID. BSSID/MAC comparison is
            // case-insensitive (ScanResult prints upper-case BSSIDs,
            // the fakes are lower-case); SSIDs stay case-sensitive.
            if ("getScanResults".equals(method)
                    || "getSingleScanResults".equals(method)
                    || "getConfiguredNetworks".equals(method)
                    || "getPrivilegedConfiguredNetworks".equals(method)) {
                String content = resultContentString(result);
                if (content.isEmpty()) {
                    return false;
                }
                String saved = VirtualUserSettings.fakeSavedSsid();
                if (saved != null && !saved.isEmpty() && content.contains(saved)) {
                    return true;
                }
                java.util.List<String> scanSsids = VirtualUserSettings.fakeScanSsids();
                if (scanSsids != null) {
                    for (String ssid : scanSsids) {
                        if (ssid != null && !ssid.isEmpty() && content.contains(ssid)) {
                            return true;
                        }
                    }
                }
                for (int i = 0; i < 3; i++) {
                    String bssid = VirtualUserSettings.fakeScanBssid(i);
                    if (bssid != null && !bssid.isEmpty()
                            && containsIgnoreCase(content, bssid)) {
                        return true;
                    }
                }
                return false;
            }
            // Patch 113 — bonded Bluetooth name delivery: the
            // getRemoteName/getRemoteAlias hooks return
            // fakeBondedBtName() for the fake bonded address (null
            // for any other address, already classified EMPTY
            // before matchesProfile). The adapter getName case
            // above compares against the profile device name; a
            // bonded name there, or a device name here, is a
            // mismatch and must read REAL.
            if ("getRemoteName".equals(method)
                    || "getRemoteAlias".equals(method)
                    || "getRemoteAliasWithAttribution".equals(method)) {
                String expected = VirtualUserSettings.fakeBondedBtName();
                return expected != null && expected.equals(s);
            }
            // Patch 22 — bonded Bluetooth devices: the set's toString
            // carries the device addresses. Match the fake bonded
            // address (case-insensitive, as above).
            if ("getBondedDevices".equals(method)) {
                String content = resultContentString(result);
                String addr = VirtualUserSettings.fakeBondedBtAddress();
                return addr != null && !addr.isEmpty()
                        && containsIgnoreCase(content, addr);
            }
            // Patch 22 — operator name: the alpha name for the profile
            // country (or the stored override). An empty expected name
            // never matches — an empty result was already FAKE at
            // step 5, so reaching here with "" would be a real empty.
            if ("getSimOperatorName".equals(method)
                    || "getNetworkOperatorName".equals(method)) {
                String expected = VirtualUserSettings.operatorAlphaName();
                return expected != null && !expected.isEmpty() && expected.equals(s);
            }
            // Patch 23 — fake subscription id (Diagnostics #14): the
            // ISub hooks return VirtualUserSettings.fakeSubscriptionId()
            // and never call the real service, but these methods had no
            // matchesProfile case, so 1 fell through to REAL. Compare
            // against the live fake (per-user derived in Patch 23 —
            // never hard-code 1): any other id is a real leak and
            // must still read REAL. The result arrives boxed as a
            // Number; the string form is the fallback.
            if ("getDefaultSubId".equals(method)
                    || "getDefaultDataSubId".equals(method)
                    || "getDefaultSmsSubId".equals(method)
                    || "getDefaultVoiceSubId".equals(method)
                    || "getDefaultSubIdAsUser".equals(method)
                    || "getDefaultDataSubIdAsUser".equals(method)
                    || "getDefaultSmsSubIdAsUser".equals(method)
                    || "getDefaultVoiceSubIdAsUser".equals(method)
                    || "getActiveDataSubscriptionId".equals(method)
                    || "getSubscriptionId".equals(method)) {
                int fake = VirtualUserSettings.fakeSubscriptionId();
                if (result instanceof Number) {
                    return ((Number) result).intValue() == fake;
                }
                return String.valueOf(fake).equals(s);
            }
            // Patch 23 — fake subscription id list: getActiveSubIdList
            // and getSubId return int[]{fakeSubscriptionId()}. A plain
            // string compare cannot work — safeString on an int array
            // renders as an opaque object reference, not its contents
            // — so read the array with reflection (Array is already
            // imported for isEmptyFake). Length 1 with the fake id
            // inside is PROFILE; anything else is REAL.
            if ("getActiveSubIdList".equals(method)
                    || "getSubId".equals(method)) {
                if (result != null && result.getClass().isArray()
                        && Array.getLength(result) == 1) {
                    Object elem = Array.get(result, 0);
                    return elem instanceof Number
                            && ((Number) elem).intValue()
                                    == VirtualUserSettings.fakeSubscriptionId();
                }
                return false;
            }
            // Patch 23 — fake SIM count: getActiveSubInfoCount returns
            // 1 (one fake SIM) and getActiveSubInfoCountMax returns 1
            // unconditionally (ISubProxy: a real device reports its SIM
            // capacity even with no SIM, so 1 is the fixed fake, a
            // hardware capacity, not an identifier). Either returning
            // 1 is the fake; any other count is not.
            if ("getActiveSubInfoCount".equals(method)
                    || "getActiveSubInfoCountMax".equals(method)) {
                return result instanceof Number
                        && ((Number) result).intValue() == 1;
            }
            // Patch 23 — isActiveSubId is deliberately NOT classified
            // here: the result is a bare Boolean and the queried sub
            // id is not available to the classifier — record() /
            // classify() receive (proxy, method, matched, result,
            // error) only (ClassInvocationStub passes no args), and
            // the isFakeSubId helper lives in ISubProxy, not here.
            // Blanket-matching true as PROFILE would mask a real
            // service answering true for a real sub id, so true keeps
            // reading REAL and false keeps reading FAKE (step 5).
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * The result as a content string for list-shaped results: a
     * ParceledListSlice prints as an opaque object reference, so
     * unwrap it to its list first — the list's toString carries the
     * elements (SubscriptionInfo / ScanResult / WifiConfiguration),
     * which is what the Patch 22 cases compare against. Any other
     * result stringifies as usual.
     */
    private static String resultContentString(Object result) {
        try {
            if (ParceledListSliceCompat.isParceledListSlice(result)) {
                java.util.List<?> list = BRParceledListSlice.get(result).getList();
                return list == null ? "" : String.valueOf(list);
            }
        } catch (Throwable ignored) {
            // Fall through to the plain string form.
        }
        String s = safeString(result);
        return s == null ? "" : s;
    }

    /** Unwrap a PackageManager list result: ParceledListSlice or plain List. */
    private static java.util.List<?> unwrapPmList(Object result) {
        try {
            if (ParceledListSliceCompat.isParceledListSlice(result)) {
                return BRParceledListSlice.get(result).getList();
            }
        } catch (Throwable ignored) {
            // Fall through to the plain-List check.
        }
        if (result instanceof java.util.List) {
            return (java.util.List<?>) result;
        }
        return null;
    }

    /** packageName of one ApplicationInfo / PackageInfo list element. */
    private static String pmListPackageName(Object element) {
        try {
            if (element instanceof ApplicationInfo) {
                return ((ApplicationInfo) element).packageName;
            }
            if (element instanceof PackageInfo) {
                return ((PackageInfo) element).packageName;
            }
        } catch (Throwable ignored) {
            // Fall through to null.
        }
        return null;
    }

    /** Null-safe Signature[] equality by toCharsString set. */
    private static boolean sameSignatures(Signature[] a, Signature[] b) {
        if (a == null || b == null) {
            return a == b;
        }
        if (a.length != b.length) {
            return false;
        }
        java.util.Set<String> set = new java.util.HashSet<String>();
        for (Signature sig : a) {
            set.add(sig == null ? null : sig.toCharsString());
        }
        for (Signature sig : b) {
            if (!set.remove(sig == null ? null : sig.toCharsString())) {
                return false;
            }
        }
        return set.isEmpty();
    }

    private static boolean containsIgnoreCase(String haystack, String needle) {
        if (haystack == null || needle == null) {
            return false;
        }
        return haystack.toLowerCase(Locale.US).contains(needle.toLowerCase(Locale.US));
    }

    private static boolean equalsAny(String value, String... candidates) {
        if (value == null) {
            return false;
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isEmpty() && candidate.equals(value)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Value preview
    // ------------------------------------------------------------------

    /**
     * Patch 125: profile IP proof for the mixed network
     * objects, by field and context only. DhcpInfo fields are
     * public ints. LinkProperties link addresses are read from
     * the private field by reflection, and the call context IP
     * token is the fallback. No getter on the served object is
     * called, so the Patch 111 hooks cannot recurse here.
     */
    private static boolean mixedNetworkMatchesProfile(
            String method, Object result, String context) {
        try {
            String ip = VirtualUserSettings.effectiveLocalIp(
                    VirtualUserSettings.getLocalIp());
            if (ip == null || ip.isEmpty()) {
                return false;
            }
            if (context != null && context.contains("ip=" + ip)) {
                return true;
            }
            if ("getDhcpInfo".equals(method)
                    && result instanceof DhcpInfo) {
                return ((DhcpInfo) result).ipAddress == ipToInt(ip);
            }
            if ("getLinkProperties".equals(method)
                    && result instanceof LinkProperties) {
                java.lang.reflect.Field field = LinkProperties.class
                        .getDeclaredField("mLinkAddresses");
                field.setAccessible(true);
                Object addresses = field.get(result);
                if (addresses instanceof java.util.List) {
                    for (Object item : (java.util.List<?>) addresses) {
                        if (item instanceof LinkAddress
                                && ((LinkAddress) item).getAddress() != null
                                && ip.equals(((LinkAddress) item)
                                        .getAddress().getHostAddress())) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static int ipToInt(String ip) {
        try {
            String[] parts = ip.split("\\.");
            int value = 0;
            for (int i = 0; i < parts.length && i < 4; i++) {
                value |= (Integer.parseInt(parts[i]) & 0xFF) << (8 * i);
            }
            return value;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Stringify the result, truncated to 48 chars. */
    private static String preview(String method, Object result) {
        // Patch 125: never toString the mixed network objects.
        // Their toString can walk the same getters the hooks
        // scrub, which is recursion risk for a label only.
        if ("getLinkProperties".equals(method)) {
            return result == null ? "null"
                    : "LinkProperties(profile ip, dns real+gw by design)";
        }
        if ("getDhcpInfo".equals(method)) {
            return result == null ? "null"
                    : "DhcpInfo(profile ip, dns real+gw by design)";
        }
        try {
            if (result == null) {
                return "null";
            }
            if (result instanceof Collection) {
                int n = ((Collection<?>) result).size();
                return n == 0 ? "empty list" : "list(" + n + ")";
            }
            if (result instanceof Map) {
                int n = ((Map<?, ?>) result).size();
                return n == 0 ? "empty map" : "map(" + n + ")";
            }
            if (ParceledListSliceCompat.isParceledListSlice(result)) {
                java.util.List<?> list = BRParceledListSlice.get(result).getList();
                int n = list == null ? 0 : list.size();
                return n == 0 ? "empty list" : "list(" + n + ")";
            }
            if (result.getClass().isArray()) {
                int n = Array.getLength(result);
                return n == 0 ? "empty array" : "array(" + n + ")";
            }
            String s = safeString(result);
            if (s == null) {
                return "null";
            }
            if (s.length() > PREVIEW_MAX) {
                return s.substring(0, PREVIEW_MAX);
            }
            return s;
        } catch (Throwable ignored) {
            return "?";
        }
    }

    private static String safeString(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return String.valueOf(value);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Dedup + file write
    // ------------------------------------------------------------------

    /**
     * Write a line only when the key is first seen OR the source
     * CHANGED for that key. The count is updated in memory only.
     *
     * Patch 91: the key includes the queried-package call context
     * (e.g. "pkg=com.matchu.machat flags=0"), so a getPackageInfo
     * EMPTY for a different queried package is no longer swallowed
     * by an earlier same-source line. Repeated identical calls
     * (same queried package + same source) still dedup to one line;
     * a null context (recordPine callers) keeps the old key.
     */
    private static void maybeWrite(String api, String source, String value, String context) {
        String userId = currentUserId();
        String pkg = currentPackage();
        // Patch 125: profileLoaded is part of the dedup key, so
        // an early line written before the profile loaded can
        // never swallow the first loaded line for the same API,
        // and markers show both states in order.
        String key = userId + "|" + pkg + "|" + api
                + "|pl=" + VirtualUserSettings.isProfileLoaded()
                + "|snap=" + VirtualUserSettings.isSnapshotSeeded()
                + "|" + (context == null ? "" : context);

        DedupEntry entry = sSeen.get(key);
        if (entry == null) {
            if (sSeen.size() >= MAX_DEDUP_ENTRIES) {
                sSeen.clear();
            }
            DedupEntry fresh = new DedupEntry(System.currentTimeMillis(), source, value);
            DedupEntry existing = sSeen.putIfAbsent(key, fresh);
            if (existing == null) {
                // Patch252 audit: dedup commits only on
                // write success -- a failed first write
                // removes the entry so the next call
                // retries instead of being deduped away.
                if (!writeLine(userId, pkg, api, source, value)) {
                    synchronized (sSeen) {
                        if (sSeen.get(key) == fresh) {
                            sSeen.remove(key);
                        }
                    }
                }
                return;
            }
            entry = existing;
        }
        synchronized (entry) {
            entry.count++;
            boolean changed = changed240(entry, source, value, api);
            if (!changed) {
                entry.lastSource = source;
                entry.lastValue = value;
                return;
            }
            // Commit lastSource/lastValue only after the
            // line actually lands.
            if (writeLine(userId, pkg, api, source, value)) {
                entry.lastSource = source;
                entry.lastValue = value;
            }
        }
    }

    /**
     * Bumps the count; returns true iff the source changed since
     * last write. Patch240: login-state markers also write when
     * their value changes — dedup by source alone swallowed
     * "cookie arrived after first page-finish" (page=none stayed
     * the only exported line), which misled the Patch220-231
     * storage investigation. Narrow allowlist, no flood risk:
     * these fire once per page finish at most.
     */
    private static boolean updateEntry(DedupEntry entry, String source, String value) {
        return updateEntry240(entry, source, value, null);
    }

    private static boolean changed240(DedupEntry entry, String source,
                                          String value, String api) {
            boolean changed = !source.equals(entry.lastSource);
            if (!changed && api != null
                    && (api.equals("Patch223.CookieNames")
                            || api.equals("Patch223.LocalStorageKeys")
                            || api.startsWith("Patch240.CookieRecheck")
                            || api.startsWith("Patch243.")
                            // Patch246 audit: narrow list
                            // only (broad prefix flooded via
                            // DnsAnswer ms= values).
                            || api.equals(
                                    "Patch246.QuotaState")
                            || api.equals(
                                    "Patch246.QuotaQuarantine")
                            || api.equals(
                                    "Patch246.InterceptTiming")
                            || api.equals(
                                    "Patch246.InterceptEntry")
                            || api.equals(
                                    "Patch244.InterceptReturn")
                            || api.equals(
                                    "Patch244.ConsoleKey")
                            || api.equals("Patch247.Bridge")
                            || api.equals("Patch247.Auth")
                            || api.equals("Patch247.Resp")
                            || api.equals("Patch247.LsKeys")
                            || api.equals(
                                    "Patch247.Timeline")
                            || api.equals("Patch247.Store")
                            || api.equals("Patch247.Env")
                            || api.equals("Patch247.Req")
                            || api.equals("Patch247.Equal")
                            || api.equals("Patch247.Cookie")
                            || api.equals("Patch247.Native")
                            || api.equals(
                                    "Patch247.QuotaPath")
                            // Patch248: capped probe lines
                            // (<=3 runs/process, JS cap 120);
                            // value-change must not dedup
                            // stage=finish vs stage=late10.
                            || api.startsWith("Patch248.")
                            // Patch249: capped probe/JS lines
                            // (probe <=6, hydration <=12,
                            // JS emit <=80/page, console cap
                            // 160); stage/value changes must
                            // not dedup away.
                            || api.startsWith("Patch249.")
                            // Patch250: UA merge/mode lines
                            // must not dedup away.
                            || api.startsWith("Patch250.")
                            // Patch251: capped seq/eval/
                            // globals lines; order and
                            // stage changes must not
                            // dedup away.
                            || api.startsWith("Patch251.")
                            // Patch252: capped pigeon/
                            // channel/route/store lines;
                            // order and stage changes
                            // must not dedup away.
                            || api.startsWith("Patch252."))
                    && value != null
                    && !value.equals(entry.lastValue)) {
                changed = true;
            }
            return changed;
    }

    private static boolean updateEntry240(DedupEntry entry, String source,
                                          String value, String api) {
        synchronized (entry) {
            entry.count++;
            boolean changed = changed240(entry, source, value, api);
            entry.lastSource = source;
            entry.lastValue = value;
            return changed;
        }
    }

    private static String currentUserId() {
        try {
            return String.valueOf(BActivityThread.getUserId());
        } catch (Throwable ignored) {
            return "-";
        }
    }

    private static String currentPackage() {
        try {
            String pkg = BActivityThread.getAppPackageName();
            return pkg == null ? "-" : pkg;
        } catch (Throwable ignored) {
            return "-";
        }
    }

    /** One line: HH:MM:SS | user=<id> | pkg=<package> | api=<proxy>.<method> | source=<SOURCE> | value=<preview> */
    private static synchronized boolean writeLine(String userId, String pkg, String api, String source, String value) {
        Context ctx = null;
        try {
            ctx = BlackBoxCore.getContext();
        } catch (Throwable ignored) {
            return false;
        }
        if (ctx == null) {
            return false;
        }
        try {
            File dir = new File(ctx.getFilesDir(), "diagnostics");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File file = auditFile(ctx);
            boolean isNew = !file.exists();
            if (file.exists() && file.length() > MAX_BYTES) {
                File old = new File(dir, ROTATED_NAME);
                // Rotation failure must not fall through
                // to appending (plus a fresh header) to
                // the oversized file and reporting
                // success: return false so dedup state
                // is not committed and a later record
                // retries the rotation.
                if (old.exists() && !old.delete()) {
                    return false;
                }
                if (!file.renameTo(old)) {
                    return false;
                }
                isNew = true;
            }
            String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
            String line = time + " | user=" + userId + " | pkg=" + pkg
                    + " | api=" + api + " | source=" + source + " | value=" + value;
            BufferedWriter writer = null;
            try {
                writer = new BufferedWriter(new FileWriter(file, true));
                if (isNew) {
                    writer.write(HEADER);
                    writer.newLine();
                }
                writer.write(line);
                writer.newLine();
                writer.close();
                writer = null;
                return true;
            } finally {
                if (writer != null) {
                    try {
                        writer.close();
                    } catch (Throwable ignored) {
                        // Skip silently.
                    }
                }
            }
        } catch (Throwable ignored) {
            // Patch 137 step 1: never silent again -- one
            // logcat line per process, no flood.
            if (sWriteFailureLogged.compareAndSet(false, true)) {
                Log.w("HookAudit", "Patch137 audit file write"
                        + " failed: "
                        + ignored.getClass().getSimpleName());
            }
            return false;
        }
    }
}
