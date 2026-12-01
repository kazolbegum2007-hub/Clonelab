package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.IBinder;
import android.telephony.TelephonyManager;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;

import black.android.os.BRServiceManager;
import black.com.android.internal.telephony.BRITelephonyStub;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.entity.location.BCell;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Md5Utils;

/**
 * Created by Milk on 4/2/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class ITelephonyManagerProxy extends BinderInvocationStub {
    public static final String TAG = "ITelephonyManagerProxy";

    public ITelephonyManagerProxy() {
        super(BRServiceManager.get().getService(Context.TELEPHONY_SERVICE));
    }

    @Override
    protected Object getWho() {
        IBinder telephony = BRServiceManager.get().getService(Context.TELEPHONY_SERVICE);
        return BRITelephonyStub.get().asInterface(telephony);
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.TELEPHONY_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    /**
     * The IMEI this clone reports: the virtual user's custom IMEI from
     * its profile when one is set, otherwise the long-standing fixed
     * fake value (an MD5 of the host package — never the real IMEI).
     */
    private static String deviceId() {
        String imei = VirtualUserSettings.getImei();
        if (imei != null && !imei.isEmpty()) {
            return imei;
        }
        return Md5Utils.md5(BlackBoxCore.getHostPkg());
    }

    /**
     * The operator code (MCC+MNC, e.g. "47001") this clone reports.
     * Follows the profile country when one is set (MCC table + "01"),
     * otherwise the first 5 digits of a custom IMSI, otherwise null —
     * the caller then falls back to the real operator, as before.
     * The real code leaks the country (470 = Bangladesh) and the
     * carrier, so a clone with a foreign profile country must not
     * report it.
     */
    private static String operatorCode() {
        String country = VirtualUserSettings.getCountryCode();
        if (country != null && !country.isEmpty()) {
            String mcc = mccForCountry(country.toUpperCase(Locale.US));
            if (mcc != null) {
                return mcc + "01";
            }
        }
        String imsi = VirtualUserSettings.getImsi();
        if (imsi != null && imsi.length() >= 5) {
            return imsi.substring(0, 5);
        }
        return null;
    }

    private static String mccForCountry(String country) {
        switch (country) {
            case "BD": return "470";
            case "IN": return "404";
            case "PK": return "410";
            case "FI": return "244";
            case "GB": return "234";
            case "US": return "310";
            case "DE": return "262";
            case "FR": return "208";
            case "ES": return "214";
            case "IT": return "222";
            case "NL": return "204";
            case "SE": return "240";
            case "NO": return "242";
            case "DK": return "238";
            case "RU": return "250";
            case "UA": return "255";
            case "TR": return "286";
            case "SA": return "420";
            case "AE": return "424";
            case "EG": return "602";
            case "NG": return "621";
            case "BR": return "724";
            case "MX": return "334";
            case "CA": return "302";
            case "AU": return "505";
            case "JP": return "440";
            case "KR": return "450";
            case "CN": return "460";
            case "ID": return "510";
            case "MY": return "502";
            case "TH": return "520";
            case "VN": return "452";
            case "PH": return "515";
            default: return null;
        }
    }

    /**
     * The SIM serial (ICCID) this clone reports: derived from the
     * profile IMSI when one is set, otherwise a fixed fake value —
     * never the real SIM serial. (On Android 10+ ordinary apps cannot
     * read the real serial anyway without a system permission; this
     * only removes the doubt.)
     */
    private static String simSerial() {
        String imsi = VirtualUserSettings.getImsi();
        if (imsi != null && imsi.length() >= 15) {
            return "89" + imsi.substring(0, 15) + "01";
        }
        return "8991000000000000000";
    }

    @ProxyMethod("getDeviceId")
    public static class GetDeviceId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
//                MethodParameterUtils.replaceFirstAppPkg(args);
//                return method.invoke(who, args);
            return deviceId();
        }
    }

    @ProxyMethod("getImeiForSlot")
    public static class getImeiForSlot extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
//                MethodParameterUtils.replaceFirstAppPkg(args);
//                return method.invoke(who, args);
            return deviceId();
        }
    }

    @ProxyMethod("getMeidForSlot")
    public static class GetMeidForSlot extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
//                MethodParameterUtils.replaceFirstAppPkg(args);
//                return method.invoke(who, args);
            // Per-user MEID from the profile when set, otherwise the
            // long-standing fixed fake value (never the real MEID).
            String meid = VirtualUserSettings.getMeid();
            if (meid != null && !meid.isEmpty()) {
                return meid;
            }
            return Md5Utils.md5(BlackBoxCore.getHostPkg());
        }
    }

    @ProxyMethod("isUserDataEnabled")
    public static class IsUserDataEnabled extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return true;
        }
    }


    @ProxyMethod("getLine1NumberForDisplay")
    public static class getLine1NumberForDisplay extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Per-user phone number from the profile when set, otherwise
            // no number (never the real number).
            String number = VirtualUserSettings.getPhoneNumber();
            if (number != null && !number.isEmpty()) {
                return number;
            }
            return null;
        }
    }

    @ProxyMethod("getSubscriberId")
    public static class GetSubscriberId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Per-user IMSI from the profile when set, otherwise the
            // long-standing fixed fake value (never the real IMSI).
            String imsi = VirtualUserSettings.getImsi();
            if (imsi != null && !imsi.isEmpty()) {
                return imsi;
            }
            return Md5Utils.md5(BlackBoxCore.getHostPkg());
        }
    }

    @ProxyMethod("getDeviceIdWithFeature")
    public static class GetDeviceIdWithFeature extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return deviceId();
        }
    }

    @ProxyMethod("getCellLocation")
    public static class GetCellLocation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Log.d(TAG, "getCellLocation");
            if (BLocationManager.isFakeLocationEnable()) {
                BCell cell = BLocationManager.get().getCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                if (cell != null) {
                    // TODO Transfer BCell to CdmaCellLocation/GsmCellLocation
                    return null;
                }
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getAllCellInfo")
    public static class GetAllCellInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                List<BCell> cell = BLocationManager.get().getAllCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                // TODO Transfer BCell to CdmaCellLocation/GsmCellLocation
                return cell;
            }
            try {
                return method.invoke(who, args);
            } catch (Throwable e) {
                return null;
            }
        }
    }

    // 用户在该虚拟用户里选了国家时，SIM / 网络国家码返回该国家；
    // 没选时走真实实现。Android 要求返回小写 ISO 国家码（如 "bd"）。
    // 两个名字都挂上：binder 层的方法名版本不同（带 / 不带 ForPhone），
    // 不存在的名字只是永远匹配不到，不会崩溃。
    @ProxyMethod("getSimCountryIso")
    public static class GetSimCountryIso extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String country = VirtualUserSettings.getCountryCode();
            if (country != null && !country.isEmpty()) {
                return country.toLowerCase(Locale.US);
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getSimCountryIsoForPhone")
    public static class GetSimCountryIsoForPhone extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String country = VirtualUserSettings.getCountryCode();
            if (country != null && !country.isEmpty()) {
                return country.toLowerCase(Locale.US);
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getNetworkCountryIso")
    public static class GetNetworkCountryIso extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String country = VirtualUserSettings.getCountryCode();
            if (country != null && !country.isEmpty()) {
                return country.toLowerCase(Locale.US);
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getNetworkCountryIsoForPhone")
    public static class GetNetworkCountryIsoForPhone extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String country = VirtualUserSettings.getCountryCode();
            if (country != null && !country.isEmpty()) {
                return country.toLowerCase(Locale.US);
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getNetworkOperator")
    public static class GetNetworkOperator extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String code = operatorCode();
            if (code != null) {
                return code;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getSimOperator")
    public static class GetSimOperator extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String code = operatorCode();
            if (code != null) {
                return code;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getSimOperatorName")
    public static class GetSimOperatorName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // The system knows no name for a faked operator code;
            // "" is what the platform returns for an unknown operator.
            if (operatorCode() != null) {
                return "";
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getNetworkOperatorName")
    public static class GetNetworkOperatorName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (operatorCode() != null) {
                return "";
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getSimSerialNumber")
    public static class GetSimSerialNumber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return simSerial();
        }
    }

    @ProxyMethod("getNetworkTypeForSubscriber")
    public static class GetNetworkTypeForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable e) {
                return 0;
            }
        }
    }

    @ProxyMethod("getNeighboringCellInfo")
    public static class GetNeighboringCellInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Log.d(TAG, "getNeighboringCellInfo");
            if (BLocationManager.isFakeLocationEnable()) {
                List<BCell> cell = BLocationManager.get().getNeighboringCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                // TODO Transfer BCell to CdmaCellLocation/GsmCellLocation
                return null;
            }
            return method.invoke(who, args);
        }
    }
}
