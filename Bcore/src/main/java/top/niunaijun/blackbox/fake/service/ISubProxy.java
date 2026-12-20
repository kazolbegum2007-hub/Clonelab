package top.niunaijun.blackbox.fake.service;

import android.graphics.Bitmap;
import android.os.IBinder;
import android.telephony.SubscriptionInfo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;

/**
 * SubscriptionManager (Patch 17, Patch 22): the "isub" service.
 *
 * Patch 22: the clone now HAS one fake SIM (per-user subscription
 * id 1 + userId, slot 0, SIM_STATE_READY), built from the profile /
 * values — ICCID from effectiveSimSerial(), number from
 * effectiveLine1Number(), carrier name from operatorAlphaName(),
 * MCC/MNC from effectiveOperatorCode(), country from
 * effectiveCountryIso(). Before Patch 22 the clone reported no
 * subscriptions at all (-1 / empty / ABSENT everywhere), and that
 * identical emptiness was itself a fingerprint. Every value here is
 * per-country (from the selected country) and per-user (derived
 * from the userId), so two users in the same country still differ
 * and two users in different countries get different country values.
 * The phone's real carrier, MCC/MNC, country, number and ICCID
 * never leak through SubscriptionManager.
 *
 * SubscriptionInfo has NO public constructor in SDK 28, so the one
 * fake SubscriptionInfo is built ONLY via reflection (see
 * createFakeSubscriptionInfo): the 12-arg constructor first, then
 * the 13-arg form (API 23-28), then the longer 18-arg form. If ALL
 * fail, the list/info hooks return
 * the OLD empty behaviour (empty list / null) and log a warning —
 * never a crash, never the real value. The scalar id/state hooks
 * do not depend on that construction and return the fake values
 * directly; on any exception they fall back to the OLD values
 * (-1 / 0 / false / ABSENT), never to the real call.
 *
 * The Stub is reached by plain reflection: the ISub AIDL mirror
 * exists in android-mirror, but no BR accessor for it is used
 * anywhere in this codebase, so there is no generated name to rely
 * on. The real class name (com.android.internal.telephony.ISub$Stub)
 * is stable across Android versions.
 */
public class ISubProxy extends BinderInvocationStub {
    public static final String TAG = "ISubProxy";

    public ISubProxy() {
        super(BRServiceManager.get().getService("isub"));
    }

    @Override
    protected Object getWho() {
        try {
            IBinder binder = BRServiceManager.get().getService("isub");
            Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
            Method asInterface = stub.getMethod("asInterface", IBinder.class);
            Object who = asInterface.invoke(null, binder);
            if (who == null) {
                // Patch 21 (Audit 7 S4-D6/S2-D-09): log only — a null
                // getWho() silently disables the whole proxy.
                Slog.e(TAG, "getWho() returned null, ISubProxy disabled");
            }
            return who;
        } catch (Throwable e) {
            Slog.e(TAG, "getWho() failed, ISubProxy disabled", e);
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("isub");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    /**
     * The ONE fake SubscriptionInfo for this clone, built by
     * reflection only — SubscriptionInfo has no public constructor
     * in SDK 28 (the class itself is public API; its constructors
     * are hidden). Tries the 12-arg constructor first:
     * (int id, String iccId, int simSlotIndex, CharSequence
     * displayName, CharSequence carrierName, int nameSource, int
     * iconTint, String number, int roaming, int mcc, int mnc,
     * String countryIso), then the 13-arg form (same fields plus a
     * Bitmap icon, API 23-28), then the longer 18-arg form (same
     * fields plus a Bitmap icon, isEmbedded, cardId, isOpportunistic,
     * groupUuid, isGroupDisabled). Each is setAccessible(true)
     * before use. Returns null when NO constructor exists or
     * construction throws — the callers then return the OLD empty
     * behaviour (empty list / null) and a warning is logged. Never
     * throws, never returns a real SubscriptionInfo.
     *
     * Values: subscriptionId = fakeSubscriptionId() (1 + userId),
     * ICCID = effectiveSimSerial(),
     * number = effectiveLine1Number(), display/carrier name =
     * operatorAlphaName(), MCC/MNC parsed from
     * effectiveOperatorCode() (falling back to 1/1, i.e. 00101,
     * when no operator code derives — profile with no country, or
     * no profile at all — matching the derived IMSI's 001 MCC),
     * countryIso = effectiveCountryIso() ("" when null).
     * nameSource 0 is NAME_SOURCE_DEFAULT_SOURCE, iconTint 0,
     * roaming 0 (not roaming); the 18-arg form gets a null icon,
     * isEmbedded false, cardId 0, isOpportunistic false, a null
     * groupUuid and isGroupDisabled false.
     */
    private static Object createFakeSubscriptionInfo() {
        try {
            String iccId = VirtualUserSettings.effectiveSimSerial();
            String number = VirtualUserSettings.effectiveLine1Number();
            String carrier = VirtualUserSettings.operatorAlphaName();
            int mcc = 1;
            int mnc = 1;
            // Zero padded string forms, width preserved from
            // the operator code: an MNC of 01 must stay "01",
            // never "1", which the Builder rejects or stores
            // as a different operator.
            String mccString = "001";
            String mncString = "01";
            String code = VirtualUserSettings.effectiveOperatorCode();
            if (code != null && code.length() >= 5
                    && code.length() <= 6) {
                try {
                    int parsedMcc = Integer.parseInt(
                            code.substring(0, 3));
                    int parsedMnc = Integer.parseInt(
                            code.substring(3));
                    mcc = parsedMcc;
                    mnc = parsedMnc;
                    mccString = code.substring(0, 3);
                    mncString = code.substring(3);
                } catch (Throwable ignored) {
                    // Keep the 001/01 fallback above.
                }
            }
            if (carrier == null) {
                carrier = "";
            }
            if (iccId == null) {
                iccId = "";
            }
            if (number == null) {
                number = "";
            }
            String iso = VirtualUserSettings.effectiveCountryIso();
            if (iso == null) {
                iso = "";
            }
            // Patch 23: the subscription id is per-user (1 + userId),
            // never the old shared constant 1 — the id in the built
            // SubscriptionInfo must agree with what the scalar hooks
            // (getActiveSubIdList / getDefaultSubId / isActiveSubId)
            // report, or an app comparing the two sees a mismatch.
            int subId = VirtualUserSettings.fakeSubscriptionId();
            Class<?> clazz = SubscriptionInfo.class;
            // Patch 126 item 1.29: current Android builds
            // SubscriptionInfo through its Builder and the
            // old constructors are gone, which left the list
            // empty beside a READY SIM state. Builder first,
            // each setter best effort, constructors below as
            // the fallback. Any failure keeps the old empty
            // behaviour with a marker, never a crash and
            // never the real subscription.
            Object built = buildSubscriptionInfo(clazz, subId,
                    iccId, carrier, number, mcc, mnc,
                    mccString, mncString, iso);
            if (built != null && verifySubscriptionInfo(built,
                    subId, iccId, mccString, mncString, iso)) {
                Patch126Marker.mark("Subscription.served",
                        "PROFILE", "builder mcc=" + mccString
                                + " mnc=" + mncString);
                return built;
            }
            if (built != null) {
                Patch126Marker.mark("Subscription.fallback",
                        "EMPTY", "builder verify failed");
            }
            try {
                Constructor<?> ctor = clazz.getDeclaredConstructor(
                        int.class, String.class, int.class,
                        CharSequence.class, CharSequence.class,
                        int.class, int.class, String.class,
                        int.class, int.class, int.class, String.class);
                ctor.setAccessible(true);
                Object info = ctor.newInstance(subId, iccId, 0,
                        carrier, carrier, 0, 0, number, 0,
                        mcc, mnc, iso);
                return verifySubscriptionInfo(info, subId, iccId,
                        mccString, mncString, iso) ? info : null;
            } catch (NoSuchMethodException e) {
                // Fall through to the 13-arg form below.
            }
            try {
                Constructor<?> ctor = clazz.getDeclaredConstructor(
                        int.class, String.class, int.class,
                        CharSequence.class, CharSequence.class,
                        int.class, int.class, String.class,
                        int.class, Bitmap.class,
                        int.class, int.class, String.class);
                ctor.setAccessible(true);
                Object info = ctor.newInstance(subId, iccId, 0,
                        carrier, carrier, 0, 0, number, 0, null,
                        mcc, mnc, iso);
                return verifySubscriptionInfo(info, subId, iccId,
                        mccString, mncString, iso) ? info : null;
            } catch (NoSuchMethodException e) {
                // Fall through to the 18-arg form below.
            }
            try {
                Constructor<?> ctor = clazz.getDeclaredConstructor(
                        int.class, String.class, int.class,
                        CharSequence.class, CharSequence.class,
                        int.class, int.class, String.class,
                        int.class, Bitmap.class,
                        int.class, int.class, String.class,
                        boolean.class, int.class, boolean.class,
                        UUID.class, boolean.class);
                ctor.setAccessible(true);
                Object info = ctor.newInstance(subId, iccId, 0,
                        carrier, carrier, 0, 0, number, 0, null,
                        mcc, mnc, iso, false, 0, false, null,
                        false);
                return verifySubscriptionInfo(info, subId, iccId,
                        mccString, mncString, iso) ? info : null;
            } catch (NoSuchMethodException e) {
                Slog.w(TAG, "No SubscriptionInfo constructor found; "
                        + "returning empty subscription behaviour");
                return null;
            }
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to build fake SubscriptionInfo; "
                    + "returning empty subscription behaviour", t);
            return null;
        }
    }

    private static Object buildSubscriptionInfo(Class<?> clazz,
            int subId, String iccId, String carrier, String number,
            int mcc, int mnc, String mccString, String mncString,
            String iso) {
        try {
            Class<?> builderClass = Class.forName(
                    "android.telephony.SubscriptionInfo$Builder");
            Constructor<?> builderCtor = builderClass
                    .getDeclaredConstructor();
            builderCtor.setAccessible(true);
            Object builder = builderCtor.newInstance();
            // Required setters must land; a missing required
            // setter means the built record would carry
            // defaults (id -1, no operator) beside a READY
            // SIM state, so the build is abandoned and the
            // caller falls back to empty.
            boolean ok = true;
            ok &= callSetter(builder, "setId", int.class, subId);
            ok &= callSetter(builder, "setIccId", String.class,
                    iccId);
            ok &= callSetter(builder, "setSimSlotIndex",
                    int.class, 0);
            callSetter(builder, "setDisplayName",
                    CharSequence.class, carrier);
            callSetter(builder, "setCarrierName",
                    CharSequence.class, carrier);
            callSetter(builder, "setNameSource", int.class, 0);
            callSetter(builder, "setIconTint", int.class, 0);
            callSetter(builder, "setNumber", String.class,
                    number);
            callSetter(builder, "setDataRoaming", int.class, 0);
            boolean mccOk = callSetter(builder, "setMccString",
                    String.class, mccString)
                    | callSetter(builder, "setMcc", int.class,
                            mcc);
            boolean mncOk = callSetter(builder, "setMncString",
                    String.class, mncString)
                    | callSetter(builder, "setMnc", int.class,
                            mnc);
            ok &= mccOk && mncOk;
            ok &= callSetter(builder, "setCountryIso",
                    String.class, iso);
            callSetter(builder, "setEmbedded", boolean.class,
                    Boolean.FALSE);
            callSetter(builder, "setCardId", int.class, 0);
            callSetter(builder, "setOpportunistic",
                    boolean.class, Boolean.FALSE);
            if (!ok) {
                Patch126Marker.mark("Subscription.fallback",
                        "EMPTY", "builder required setter missing");
                return null;
            }
            Object info = builderClass.getMethod("build")
                    .invoke(builder);
            return info;
        } catch (Throwable e) {
            Patch126Marker.mark("Subscription.fallback", "EMPTY",
                    "builder " + e.getClass().getSimpleName());
            return null;
        }
    }

    private static boolean callSetter(Object builder, String name,
            Class<?> type, Object value) {
        try {
            Method setter = builder.getClass()
                    .getMethod(name, type);
            setter.setAccessible(true);
            setter.invoke(builder, value);
            return true;
        } catch (Throwable ignored) {
            // Setter absent or rejected on this Android
            // version.
            return false;
        }
    }

    /**
     * Verify the built record actually carries the profile
     * fields before it is served: subscription id, ICCID,
     * MCC and MNC string forms and country ISO, through
     * whichever getters this Android version exposes. A
     * record that fails is dropped and the caller answers
     * the empty shape, never a half default record and
     * never the real subscription.
     */
    private static boolean verifySubscriptionInfo(Object info,
            int subId, String iccId, String mccString,
            String mncString, String iso) {
        try {
            if (info == null) {
                return false;
            }
            Object id = callGetter(info, "getSubscriptionId");
            if (id instanceof Number
                    && ((Number) id).intValue() != subId) {
                return false;
            }
            Object builtIcc = callGetter(info, "getIccId");
            if (builtIcc instanceof String && iccId != null
                    && !iccId.isEmpty()
                    && !iccId.equals(builtIcc)) {
                return false;
            }
            Object builtMcc = callGetter(info, "getMccString");
            if (builtMcc instanceof String
                    && !mccString.equals(builtMcc)) {
                return false;
            }
            Object builtMnc = callGetter(info, "getMncString");
            if (builtMnc instanceof String
                    && !mncString.equals(builtMnc)) {
                return false;
            }
            if (!(builtMcc instanceof String)) {
                Object mccInt = callGetter(info, "getMcc");
                if (mccInt instanceof Number
                        && ((Number) mccInt).intValue()
                                != Integer.parseInt(mccString)) {
                    return false;
                }
            }
            if (!(builtMnc instanceof String)) {
                Object mncInt = callGetter(info, "getMnc");
                if (mncInt instanceof Number
                        && ((Number) mncInt).intValue()
                                != Integer.parseInt(mncString)) {
                    return false;
                }
            }
            Object builtIso = callGetter(info, "getCountryIso");
            if (builtIso instanceof String && iso != null
                    && !iso.equalsIgnoreCase((String) builtIso)) {
                return false;
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object callGetter(Object target, String name) {
        try {
            Method getter = target.getClass().getMethod(name);
            getter.setAccessible(true);
            return getter.invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** A list with the ONE fake SubscriptionInfo, or empty when it could not be built. */
    private static List<Object> fakeSubscriptionInfoList() {
        List<Object> list = new ArrayList<>();
        Object info = createFakeSubscriptionInfo();
        if (info != null) {
            list.add(info);
        }
        return list;
    }

    /** True when args[0] is the fake subscription id (1 + userId). */
    private static boolean isFakeSubId(Object[] args) {
        return args != null && args.length > 0
                && args[0] instanceof Integer
                && ((Integer) args[0]) == VirtualUserSettings.fakeSubscriptionId();
    }

    /** True when args[0] is the fake SIM slot index (0). */
    private static boolean isFakeSlot(Object[] args) {
        return args != null && args.length > 0
                && args[0] instanceof Integer
                && ((Integer) args[0]) == VirtualUserSettings.fakeSlotIndex();
    }

    @ProxyMethod("getActiveSubscriptionInfoList")
    public static class GetActiveSubscriptionInfoList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return fakeSubscriptionInfoList();
            } catch (Throwable t) {
                Slog.w(TAG, "getActiveSubscriptionInfoList failed; returning empty", t);
                return new ArrayList<>();
            }
        }
    }

    @ProxyMethod("getAllSubInfoList")
    public static class GetAllSubInfoList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return fakeSubscriptionInfoList();
            } catch (Throwable t) {
                Slog.w(TAG, "getAllSubInfoList failed; returning empty", t);
                return new ArrayList<>();
            }
        }
    }

    @ProxyMethod("getAccessibleSubscriptionInfoList")
    public static class GetAccessibleSubscriptionInfoList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return fakeSubscriptionInfoList();
            } catch (Throwable t) {
                Slog.w(TAG, "getAccessibleSubscriptionInfoList failed; returning empty", t);
                return new ArrayList<>();
            }
        }
    }

    @ProxyMethod("getActiveSubscriptionInfo")
    public static class GetActiveSubscriptionInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (!isFakeSubId(args)) {
                    return null;
                }
                return createFakeSubscriptionInfo();
            } catch (Throwable t) {
                Slog.w(TAG, "getActiveSubscriptionInfo failed; returning null", t);
                return null;
            }
        }
    }

    @ProxyMethod("getActiveSubscriptionInfoForSimSlotIndex")
    public static class GetActiveSubscriptionInfoForSimSlotIndex extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (!isFakeSlot(args)) {
                    return null;
                }
                return createFakeSubscriptionInfo();
            } catch (Throwable t) {
                Slog.w(TAG, "getActiveSubscriptionInfoForSimSlotIndex failed; returning null", t);
                return null;
            }
        }
    }

    @ProxyMethod("getActiveSubIdList")
    public static class GetActiveSubIdList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return new int[]{VirtualUserSettings.fakeSubscriptionId()};
            } catch (Throwable t) {
                Slog.w(TAG, "getActiveSubIdList failed; returning empty", t);
                return new int[0];
            }
        }
    }

    @ProxyMethod("getActiveSubInfoCount")
    public static class GetActiveSubInfoCount extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                // Patch 23: 1 is a COUNT (one fake SIM), not the
                // subscription id — it stays 1 while the id itself
                // is now per-user (1 + userId).
                return 1;
            } catch (Throwable t) {
                Slog.w(TAG, "getActiveSubInfoCount failed; returning 0", t);
                return 0;
            }
        }
    }

    @ProxyMethod("getActiveSubInfoCountMax")
    public static class GetActiveSubInfoCountMax extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // S2-D-08: a real device reports its SIM capacity (1–2)
            // even with no SIM, so 0 would itself be a giveaway.
            // 1 is a hardware capacity, not an identifier.
            return 1;
        }
    }

    // Patch 21: SubscriptionManager.getSubscriptionId(int slotIndex)
    // (public API since API 34, replacing deprecated
    // getSubscriptionIds) routes here. Patch 22: the clone has one
    // fake SIM, so the fake subscription id (1 + userId). Name verified
    // against the Android API reference / AOSP ISub; a wrong name
    // simply never matches and cannot crash, same caveat as Patch 19.
    @ProxyMethod("getSubscriptionId")
    public static class GetSubscriptionId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSubscriptionId();
            } catch (Throwable t) {
                Slog.w(TAG, "getSubscriptionId failed; returning -1", t);
                return -1;
            }
        }
    }

    @ProxyMethod("getDefaultSubId")
    public static class GetDefaultSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSubscriptionId();
            } catch (Throwable t) {
                Slog.w(TAG, "getDefaultSubId failed; returning -1", t);
                return -1;
            }
        }
    }

    @ProxyMethod("getDefaultDataSubId")
    public static class GetDefaultDataSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSubscriptionId();
            } catch (Throwable t) {
                Slog.w(TAG, "getDefaultDataSubId failed; returning -1", t);
                return -1;
            }
        }
    }

    @ProxyMethod("getDefaultSmsSubId")
    public static class GetDefaultSmsSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSubscriptionId();
            } catch (Throwable t) {
                Slog.w(TAG, "getDefaultSmsSubId failed; returning -1", t);
                return -1;
            }
        }
    }

    @ProxyMethod("getDefaultVoiceSubId")
    public static class GetDefaultVoiceSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSubscriptionId();
            } catch (Throwable t) {
                Slog.w(TAG, "getDefaultVoiceSubId failed; returning -1", t);
                return -1;
            }
        }
    }

    // Patch 19 (Audit 7 S2-D-05): the methods below returned the
    // phone's REAL subscription list / mapping / state through the
    // public SubscriptionManager API. Patch 22: a clone reports its
    // ONE fake subscription (see createFakeSubscriptionInfo), so the
    // real carrier, MCC/MNC, country, ICCID and number never leak
    // here either — and the identical-empty fingerprint is gone.
    @ProxyMethod("getAvailableSubscriptionInfoList")
    public static class GetAvailableSubscriptionInfoList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return fakeSubscriptionInfoList();
            } catch (Throwable t) {
                Slog.w(TAG, "getAvailableSubscriptionInfoList failed; returning empty", t);
                return new ArrayList<>();
            }
        }
    }

    @ProxyMethod("getActiveSubscriptionInfoForIccId")
    public static class GetActiveSubscriptionInfoForIccId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (args == null || args.length == 0
                        || !(args[0] instanceof String)) {
                    return null;
                }
                String iccId = VirtualUserSettings.effectiveSimSerial();
                if (!iccId.equals(args[0])) {
                    return null;
                }
                return createFakeSubscriptionInfo();
            } catch (Throwable t) {
                Slog.w(TAG, "getActiveSubscriptionInfoForIccId failed; returning null", t);
                return null;
            }
        }
    }

    @ProxyMethod("getSlotIndex")
    public static class GetSlotIndex extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSlotIndex();
            } catch (Throwable t) {
                Slog.w(TAG, "getSlotIndex failed; returning -1", t);
                return -1;
            }
        }
    }

    // NOTE: getSubId returns int[] (one sub id per slot), not int, so
    // it answers with the fake subscription id — returning -1 here
    // would throw at the call site.
    @ProxyMethod("getSubId")
    public static class GetSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return new int[]{VirtualUserSettings.fakeSubscriptionId()};
            } catch (Throwable t) {
                Slog.w(TAG, "getSubId failed; returning empty", t);
                return new int[0];
            }
        }
    }

    @ProxyMethod("getPhoneId")
    public static class GetPhoneId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakePhoneId();
            } catch (Throwable t) {
                Slog.w(TAG, "getPhoneId failed; returning -1", t);
                return -1;
            }
        }
    }

    @ProxyMethod("isActiveSubId")
    public static class IsActiveSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return isFakeSubId(args);
            } catch (Throwable t) {
                Slog.w(TAG, "isActiveSubId failed; returning false", t);
                return false;
            }
        }
    }

    @ProxyMethod("getSimStateForSubscriber")
    public static class GetSimStateForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSimState();
            } catch (Throwable t) {
                Slog.w(TAG, "getSimStateForSubscriber failed; returning ABSENT", t);
                return 1;
            }
        }
    }

    @ProxyMethod("getActiveDataSubscriptionId")
    public static class GetActiveDataSubscriptionId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSubscriptionId();
            } catch (Throwable t) {
                Slog.w(TAG, "getActiveDataSubscriptionId failed; returning -1", t);
                return -1;
            }
        }
    }

    @ProxyMethod("getOpportunisticSubscriptions")
    public static class GetOpportunisticSubscriptions extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ArrayList<>();
        }
    }

    // Per-user default variants (Audit 7: these bypass the -1 fakes
    // above on versions where they exist). A name that does not exist
    // on the device's ISub simply never matches, so these are inert
    // on older versions.
    @ProxyMethod("getDefaultSubIdAsUser")
    public static class GetDefaultSubIdAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSubscriptionId();
            } catch (Throwable t) {
                Slog.w(TAG, "getDefaultSubIdAsUser failed; returning -1", t);
                return -1;
            }
        }
    }

    @ProxyMethod("getDefaultDataSubIdAsUser")
    public static class GetDefaultDataSubIdAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSubscriptionId();
            } catch (Throwable t) {
                Slog.w(TAG, "getDefaultDataSubIdAsUser failed; returning -1", t);
                return -1;
            }
        }
    }

    @ProxyMethod("getDefaultSmsSubIdAsUser")
    public static class GetDefaultSmsSubIdAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSubscriptionId();
            } catch (Throwable t) {
                Slog.w(TAG, "getDefaultSmsSubIdAsUser failed; returning -1", t);
                return -1;
            }
        }
    }

    @ProxyMethod("getDefaultVoiceSubIdAsUser")
    public static class GetDefaultVoiceSubIdAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return VirtualUserSettings.fakeSubscriptionId();
            } catch (Throwable t) {
                Slog.w(TAG, "getDefaultVoiceSubIdAsUser failed; returning -1", t);
                return -1;
            }
        }
    }
}
