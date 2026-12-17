package top.niunaijun.blackbox.fake.service;

import java.lang.reflect.Method;

import black.android.telephony.BRTelephonyManager;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Created by BlackBox on 2022/2/26.
 */
public class IPhoneSubInfoProxy extends ClassInvocationStub {
    public static final String TAG = "IPhoneSubInfoProxy";

    public IPhoneSubInfoProxy() {
        if (BRTelephonyManager.get()._check_sServiceHandleCacheEnabled() != null) {
            BRTelephonyManager.get()._set_sServiceHandleCacheEnabled(true);
        }
        if (BRTelephonyManager.get()._check_getSubscriberInfoService() != null) {
            BRTelephonyManager.get().getSubscriberInfoService();
        }
    }

    @Override
    protected Object getWho() {
        return BRTelephonyManager.get().sIPhoneSubInfo();
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        BRTelephonyManager.get()._set_sIPhoneSubInfo(proxyInvocation);
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        MethodParameterUtils.replaceFirstAppPkg(args);
        return super.invoke(proxy, method, args);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    /**
     * The IMSI this clone reports (Patch 113): the SAME
     * VirtualUserSettings.effectiveImsi() rule Diagnostics displays
     * and the ITelephonyManagerProxy getSubscriberId hook uses —
     * the profile IMSI when one is set, otherwise the per-user
     * derived 15-digit IMSI (profile-country MCC + per-user digits
     * + valid Luhn). Before Patch 113 this returned the shared
     * 32-hex MD5 of the host package when no profile value was set:
     * identical for every virtual user, format-invalid as an IMSI,
     * and different from the value Diagnostics showed. Never the
     * real IMSI. Identity getter only — no telephony call path
     * reads this. If effectiveImsi() ever throws, the hook callers
     * below catch it and return "" (never the real value).
     */
    private static String subscriberId() {
        return VirtualUserSettings.effectiveImsi();
    }

    /**
     * The IMEI this clone reports (Patch 113): the SAME
     * VirtualUserSettings.effectiveImei() rule Diagnostics displays
     * and the ITelephonyManagerProxy getDeviceId/getImeiForSlot
     * hooks use — the profile IMEI when one is set, otherwise the
     * per-user derived 15-digit IMEI (valid Luhn). Before Patch 113
     * this returned the shared 32-hex MD5 of the host package when
     * no profile value was set: identical for every virtual user,
     * format-invalid as an IMEI, and different from the value
     * Diagnostics showed. Never the real IMEI. Identity getter
     * only — no telephony call path reads this. If
     * effectiveImei() ever throws, the hook callers below catch it
     * and return "" (never the real value).
     */
    private static String deviceId() {
        return VirtualUserSettings.effectiveImei();
    }

    /**
     * The MEID this clone reports (Patch 113): the SAME
     * VirtualUserSettings.effectiveMeid() rule Diagnostics displays
     * and the ITelephonyManagerProxy getMeidForSlot hook uses — the
     * profile MEID when one is set, otherwise the per-user derived
     * 14-hex MEID. Before Patch 113 this returned the shared 32-hex
     * MD5 of the host package when no profile value was set:
     * identical for every virtual user, format-invalid as a MEID,
     * and different from the value Diagnostics showed. Never the
     * real MEID. Identity getter only — no telephony call path
     * reads this. If effectiveMeid() ever throws, the hook callers
     * below catch it and return "" (never the real value).
     */
    private static String meid() {
        return VirtualUserSettings.effectiveMeid();
    }

    /**
     * The SIM serial (ICCID) this clone reports: derived from the
     * profile IMSI when one is set, otherwise a fixed fake value —
     * the same rule VirtualUserSettings.effectiveSimSerial applies in
     * the ITelephonyManagerProxy getSimSerialNumber hook. Never the
     * real SIM serial.
     */
    private static String simSerial() {
        return VirtualUserSettings.effectiveSimSerial(VirtualUserSettings.getImsi());
    }

    /**
     * The phone number this clone reports: the virtual user's number
     * from its profile when one is set, otherwise the per-user
     * derived number for the profile country — never the real
     * number. Same rule as the ITelephonyManagerProxy
     * getLine1NumberForDisplay hook.
     */
    private static String phoneNumber() {
        try {
            return VirtualUserSettings.effectiveLine1Number();
        } catch (Throwable ignored) {
            String number = VirtualUserSettings.getPhoneNumber();
            if (number != null && !number.isEmpty()) {
                return number;
            }
            return null;
        }
    }


    @ProxyMethod("getLine1NumberForSubscriber")
    public static class getLine1NumberForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 22: the profile / derived line-1 number, like
            // getMsisdnForSubscriber below — never the real number.
            // Patch 39: fail closed (ISubProxy style) — an exception
            // used to reach the dispatcher, which runs the REAL call.
            try {
                return phoneNumber();
            } catch (Throwable t) {
                Slog.w(TAG, "getLine1NumberForSubscriber failed; returning null", t);
                return null;
            }
        }
    }

    // Patch 19 (Audit 7 S2-D-04): TelephonyManager.getSubscriberId /
    // getSimSerialNumber route through IPhoneSubInfo, so the hooks of
    // the same names in ITelephonyManagerProxy never fire. These hooks
    // cover the live layer. The injection is unchanged: the proxy
    // replaces TelephonyManager.sIPhoneSubInfo, which is the field
    // every TelephonyManager call reads via getSubscriberInfoService().
    @ProxyMethod("getSubscriberIdForSubscriber")
    public static class GetSubscriberIdForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return subscriberId();
            } catch (Throwable t) {
                Slog.w(TAG, "getSubscriberIdForSubscriber failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getIccSerialNumberForSubscriber")
    public static class GetIccSerialNumberForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return simSerial();
            } catch (Throwable t) {
                Slog.w(TAG, "getIccSerialNumberForSubscriber failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getMsisdnForSubscriber")
    public static class GetMsisdnForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return phoneNumber();
            } catch (Throwable t) {
                Slog.w(TAG, "getMsisdnForSubscriber failed; returning null", t);
                return null;
            }
        }
    }

    @ProxyMethod("getDeviceIdForSubscriber")
    public static class GetDeviceIdForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return deviceId();
            } catch (Throwable t) {
                Slog.w(TAG, "getDeviceIdForSubscriber failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getImeiForSubscriber")
    public static class GetImeiForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return deviceId();
            } catch (Throwable t) {
                Slog.w(TAG, "getImeiForSubscriber failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getMeidForSubscriber")
    public static class GetMeidForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return meid();
            } catch (Throwable t) {
                Slog.w(TAG, "getMeidForSubscriber failed; returning empty", t);
                return "";
            }
        }
    }

    // Patch 39: the no-arg legacy variants of the same IPhoneSubInfo
    // methods. Only the *ForSubscriber variants were hooked, but the
    // no-arg names still exist on IPhoneSubInfo (AOSP) and a caller
    // reaching them would get the REAL value. Values come from the
    // same helpers as the *ForSubscriber variants. Modern
    // TelephonyManager routes via *ForSubscriber, so these are
    // belt-and-braces — but a leak through them is real. Names are
    // matched by string, so a name that does not exist on some
    // version simply never matches.
    // Voicemail: there is no *ForSubscriber voicemail hook in this
    // repo to mirror (and no voicemail helper) — the number and the
    // alpha tag are carrier-stored values with no profile fake, so
    // both return "" (empty = FAKE), never the real voicemail data.
    @ProxyMethod("getDeviceId")
    public static class GetDeviceId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return deviceId();
            } catch (Throwable t) {
                Slog.w(TAG, "getDeviceId failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getSubscriberId")
    public static class GetSubscriberId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return subscriberId();
            } catch (Throwable t) {
                Slog.w(TAG, "getSubscriberId failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getIccSerialNumber")
    public static class GetIccSerialNumber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return simSerial();
            } catch (Throwable t) {
                Slog.w(TAG, "getIccSerialNumber failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getLine1Number")
    public static class GetLine1Number extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return phoneNumber();
            } catch (Throwable t) {
                Slog.w(TAG, "getLine1Number failed; returning null", t);
                return null;
            }
        }
    }

    @ProxyMethod("getVoiceMailNumber")
    public static class GetVoiceMailNumber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return "";
        }
    }

    @ProxyMethod("getVoiceMailAlphaTag")
    public static class GetVoiceMailAlphaTag extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return "";
        }
    }

    // Patch 39: the *ForSubscriber voicemail variants (AOSP
    // IPhoneSubInfo — verified by web search: PhoneSubInfoController
    // getVoiceMailNumber delegates to getVoiceMailNumberForSubscriber,
    // and PhoneSubInfoProxy implements both
    // getVoiceMailNumberForSubscriber and
    // getVoiceMailAlphaTagForSubscriber). The no-arg hooks above do
    // not cover a caller reaching the subscriber variants (modern
    // TelephonyManager routes via *ForSubscriber). Same "" fake as
    // the no-arg hooks — the number and the alpha tag are
    // carrier-stored values with no profile fake, so "" (empty =
    // FAKE), never the real voicemail data. Names are matched by
    // string, so a name that does not exist on some version simply
    // never matches.
    @ProxyMethod("getVoiceMailNumberForSubscriber")
    public static class GetVoiceMailNumberForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return "";
            } catch (Throwable t) {
                Slog.w(TAG, "getVoiceMailNumberForSubscriber failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getVoiceMailAlphaTagForSubscriber")
    public static class GetVoiceMailAlphaTagForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return "";
            } catch (Throwable t) {
                Slog.w(TAG, "getVoiceMailAlphaTagForSubscriber failed; returning empty", t);
                return "";
            }
        }
    }
}
