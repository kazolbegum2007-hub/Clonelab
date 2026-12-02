package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.Build;
import android.os.IBinder;
import android.telephony.CellInfo;
import android.telephony.gsm.GsmCellLocation;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import black.android.os.BRServiceManager;
import black.android.telephony.BRCellIdentityGsm;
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
    // The MCC table and the rule live in VirtualUserSettings, so the
    // Diagnostics identity view reports exactly what this hook does.
    private static String operatorCode() {
        return VirtualUserSettings.effectiveOperatorCode(
                VirtualUserSettings.getCountryCode(),
                VirtualUserSettings.getImsi());
    }

    /**
     * The SIM serial (ICCID) this clone reports: derived from the
     * profile IMSI when one is set, otherwise a fixed fake value —
     * never the real SIM serial. (On Android 10+ ordinary apps cannot
     * read the real serial anyway without a system permission; this
     * only removes the doubt.)
     */
    // The rule lives in VirtualUserSettings, so the Diagnostics
    // identity view reports exactly what this hook does.
    private static String simSerial() {
        return VirtualUserSettings.effectiveSimSerial(VirtualUserSettings.getImsi());
    }

    /**
     * The cell identity getCellLocation reports while fake location is
     * on — never null, never the real cell. On API 29+ the binder
     * method returns android.telephony.CellIdentity, so a CellIdentityGsm
     * is built; before API 29 it returns a CellLocation, so a
     * GsmCellLocation is built instead. A null fake cell yields an
     * empty identity (every field UNAVAILABLE), which the caller can
     * still dereference safely.
     */
    private static Object fakeCellIdentity(BCell cell) {
        // API 29 is the release where ITelephony.getCellLocation
        // started returning CellIdentity; the literal is used because
        // this module compiles against SDK 28, which has no
        // Build.VERSION_CODES.Q.
        if (Build.VERSION.SDK_INT < 29) {
            GsmCellLocation location = new GsmCellLocation();
            if (cell != null) {
                location.setLacAndCid(cell.LAC, cell.CID);
            }
            return location;
        }
        // API 29+: android.telephony.CellIdentityGsm, built through the
        // mirror — black.android.telephony.CellIdentityGsm declares the
        // hidden no-arg constructor, which AOSP still ships (with
        // @UnsupportedAppUsage(maxTargetSdk = R), reachable at our
        // targetSdk 30). A bare _new() is the empty identity.
        android.telephony.CellIdentityGsm identity;
        try {
            identity = BRCellIdentityGsm.get()._new();
        } catch (Throwable e) {
            identity = fakeCellIdentityLegacy(cell);
        }
        if (identity == null) {
            // No construction path exists on this runtime; there is
            // nothing non-null to return. (Known last resort.)
            return null;
        }
        if (cell != null) {
            fillCellIdentity(identity, cell);
        }
        return identity;
    }

    /**
     * Fallback if the mirror no-arg constructor is gone on some
     * runtime: the old hidden (mcc, mnc, lac, cid) constructor, which
     * AOSP shipped up to API 29. Returns null when it does not exist.
     */
    private static android.telephony.CellIdentityGsm fakeCellIdentityLegacy(BCell cell) {
        try {
            int mcc = cell == null ? 0 : cell.MCC;
            int mnc = cell == null ? 0 : cell.MNC;
            int lac = cell == null ? 0 : cell.LAC;
            int cid = cell == null ? 0 : cell.CID;
            Constructor<android.telephony.CellIdentityGsm> ctor =
                    android.telephony.CellIdentityGsm.class.getConstructor(
                            int.class, int.class, int.class, int.class);
            return ctor.newInstance(mcc, mnc, lac, cid);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Fill a CellIdentityGsm from the stored fake cell. LAC/CID live on
     * CellIdentityGsm itself on every release, so the mirror setters
     * cover them. MCC/MNC are int fields on the subclass only before
     * API 29 (the layout the mirror declares); since API 29 the base
     * CellIdentity keeps them as the String fields mMccStr/mMncStr, so
     * the mirror setters are tried first and the String fields after.
     * Every single set is guarded — a missing field must not lose the
     * whole identity. Values of 0 mean "unset" (real LAC/CID/MCC/MNC
     * are all >= 1) and are left UNAVAILABLE.
     */
    private static void fillCellIdentity(android.telephony.CellIdentityGsm identity, BCell cell) {
        try {
            if (cell.LAC > 0) {
                BRCellIdentityGsm.get(identity)._set_mLac(cell.LAC);
            }
        } catch (Throwable ignored) {
        }
        try {
            if (cell.CID > 0) {
                BRCellIdentityGsm.get(identity)._set_mCid(cell.CID);
            }
        } catch (Throwable ignored) {
        }
        try {
            if (cell.MCC > 0) {
                BRCellIdentityGsm.get(identity)._set_mMcc(cell.MCC);
            }
        } catch (Throwable ignored) {
        }
        try {
            if (cell.MNC > 0) {
                BRCellIdentityGsm.get(identity)._set_mMnc(cell.MNC);
            }
        } catch (Throwable ignored) {
        }
        if (cell.MCC > 0) {
            setCellIdentityField(identity, "mMccStr", String.valueOf(cell.MCC));
        }
        if (cell.MNC > 0) {
            setCellIdentityField(identity, "mMncStr", String.valueOf(cell.MNC));
        }
    }

    /** Best-effort set of a (possibly inherited, possibly final) field. */
    private static void setCellIdentityField(Object identity, String name, String value) {
        try {
            Class<?> clazz = identity.getClass();
            while (clazz != null) {
                try {
                    Field field = clazz.getDeclaredField(name);
                    field.setAccessible(true);
                    field.set(identity, value);
                    return;
                } catch (NoSuchFieldException e) {
                    clazz = clazz.getSuperclass();
                }
            }
        } catch (Throwable ignored) {
        }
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
                // Fake is on: never return null — TelephonyManager
                // dereferences the result with no null check (caller
                // NPE on Android 16) — and never fall through to the
                // real cell.
                BCell cell = BLocationManager.get().getCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                return fakeCellIdentity(cell);
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getAllCellInfo")
    public static class GetAllCellInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                List<BCell> cells = BLocationManager.get().getAllCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                if (cells != null && !cells.isEmpty()) {
                    // The caller expects List<CellInfo>; returning the
                    // stored List<BCell> throws ClassCastException on
                    // first access. An empty list is a normal
                    // "no cells visible" answer.
                    return new ArrayList<CellInfo>();
                }
                return null;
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
