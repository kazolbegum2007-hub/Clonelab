package top.niunaijun.blackbox.fake.service;

import java.lang.reflect.Method;

import black.android.telephony.BRTelephonyManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Md5Utils;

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
     * The IMSI this clone reports: the virtual user's custom IMSI from
     * its profile when one is set, otherwise the same fixed fake value
     * (MD5 of the host package) the ITelephonyManagerProxy
     * getSubscriberId hook uses — never the real IMSI.
     */
    private static String subscriberId() {
        String imsi = VirtualUserSettings.getImsi();
        if (imsi != null && !imsi.isEmpty()) {
            return imsi;
        }
        return Md5Utils.md5(BlackBoxCore.getHostPkg());
    }

    /**
     * The IMEI this clone reports: the virtual user's custom IMEI from
     * its profile when one is set, otherwise the same fixed fake value
     * (MD5 of the host package) the ITelephonyManagerProxy
     * getDeviceId hook uses — never the real IMEI.
     */
    private static String deviceId() {
        String imei = VirtualUserSettings.getImei();
        if (imei != null && !imei.isEmpty()) {
            return imei;
        }
        return Md5Utils.md5(BlackBoxCore.getHostPkg());
    }

    /**
     * The MEID this clone reports: the virtual user's custom MEID from
     * its profile when one is set, otherwise the same fixed fake value
     * (MD5 of the host package) the ITelephonyManagerProxy
     * getMeidForSlot hook uses — never the real MEID.
     */
    private static String meid() {
        String meid = VirtualUserSettings.getMeid();
        if (meid != null && !meid.isEmpty()) {
            return meid;
        }
        return Md5Utils.md5(BlackBoxCore.getHostPkg());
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
            return phoneNumber();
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
            return subscriberId();
        }
    }

    @ProxyMethod("getIccSerialNumberForSubscriber")
    public static class GetIccSerialNumberForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return simSerial();
        }
    }

    @ProxyMethod("getMsisdnForSubscriber")
    public static class GetMsisdnForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return phoneNumber();
        }
    }

    @ProxyMethod("getDeviceIdForSubscriber")
    public static class GetDeviceIdForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return deviceId();
        }
    }

    @ProxyMethod("getImeiForSubscriber")
    public static class GetImeiForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return deviceId();
        }
    }

    @ProxyMethod("getMeidForSubscriber")
    public static class GetMeidForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return meid();
        }
    }
}
