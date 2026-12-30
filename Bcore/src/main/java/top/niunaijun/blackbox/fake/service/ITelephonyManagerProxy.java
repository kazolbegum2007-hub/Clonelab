package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.Build;
import android.os.IBinder;
import android.telephony.CellInfo;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.gsm.GsmCellLocation;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import black.android.os.BRServiceManager;
import black.android.telephony.BRCellIdentityGsm;
import black.com.android.internal.telephony.BRITelephonyStub;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.entity.location.BCell;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch131Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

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
     * its profile when one is set, otherwise the per-user derived
     * 15-digit IMEI (valid Luhn) — never the real IMEI, never a value
     * shared with other users.
     */
    private static String deviceId() {
        return VirtualUserSettings.effectiveImei();
    }

    /**
     * The operator code (MCC+MNC, e.g. "47001") this clone reports.
     * Null ONLY when no profile exists (caller passes through to the
     * real operator); "" when a profile exists but no operator can be
     * derived (looks like no SIM); otherwise the derived code. The
     * real code leaks the country (470 = Bangladesh) and the carrier,
     * so a clone with a profile must not report it.
     */
    // The MCC table and the rule live in VirtualUserSettings, so the
    // Diagnostics identity view reports exactly what this hook does.
    private static String operatorCode() {
        return VirtualUserSettings.effectiveOperatorCode();
    }

    /**
     * The SIM serial (ICCID) this clone reports: derived from the
     * profile IMSI when one is set, otherwise from the per-user
     * derived IMSI — never the real SIM serial. (On Android 10+
     * ordinary apps cannot read the real serial anyway without a
     * system permission; this only removes the doubt.)
     */
    // The rule lives in VirtualUserSettings, so the Diagnostics
    // identity view reports exactly what this hook does.
    private static String simSerial() {
        return VirtualUserSettings.effectiveSimSerial();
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
        // API 29+: android.telephony.CellIdentityGsm, built by plain
        // reflection on the hidden no-arg constructor, which AOSP still
        // ships (with @UnsupportedAppUsage(maxTargetSdk = R), reachable
        // at our targetSdk 30). A bare construction is the empty
        // identity. (Patch 21 hotfix: the mirror call
        // BRCellIdentityGsm.get()._new() returns the MIRROR type
        // black.android.telephony.CellIdentityGsm, which cannot be
        // assigned to android.telephony.CellIdentityGsm — the same
        // constructor is invoked here directly, yielding the real
        // object. The mirror is still used below, only to set fields
        // on that real object.)
        android.telephony.CellIdentityGsm identity;
        try {
            Constructor<android.telephony.CellIdentityGsm> ctor =
                    android.telephony.CellIdentityGsm.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            identity = ctor.newInstance();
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
            // Patch 39: fail closed (ISubProxy style) — an exception
            // used to reach the dispatcher, which runs the REAL call
            // and leaks the real IMEI.
            try {
                return deviceId();
            } catch (Throwable t) {
                Log.w(TAG, "getDeviceId failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getImeiForSlot")
    public static class getImeiForSlot extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
//                MethodParameterUtils.replaceFirstAppPkg(args);
//                return method.invoke(who, args);
            try {
                return deviceId();
            } catch (Throwable t) {
                Log.w(TAG, "getImeiForSlot failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getMeidForSlot")
    public static class GetMeidForSlot extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
//                MethodParameterUtils.replaceFirstAppPkg(args);
//                return method.invoke(who, args);
            // Per-user MEID: the profile value when set, otherwise the
            // derived 14-hex MEID (never the real MEID).
            try {
                return VirtualUserSettings.effectiveMeid();
            } catch (Throwable t) {
                Log.w(TAG, "getMeidForSlot failed; returning empty", t);
                return "";
            }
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
            // Patch 22: the profile number when set, otherwise the
            // per-user derived number for the profile country (never
            // the real number, never null any more).
            try {
                return VirtualUserSettings.effectiveLine1Number();
            } catch (Throwable t) {
                String number = VirtualUserSettings.getPhoneNumber();
                if (number != null && !number.isEmpty()) {
                    return number;
                }
                return null;
            }
        }
    }

    @ProxyMethod("getSubscriberId")
    public static class GetSubscriberId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Per-user IMSI: the profile value when set, otherwise the
            // derived 15-digit IMSI (valid Luhn) — never the real IMSI.
            // Patch 39: fail closed — see getDeviceId above.
            try {
                return VirtualUserSettings.effectiveImsi();
            } catch (Throwable t) {
                Log.w(TAG, "getSubscriberId failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getDeviceIdWithFeature")
    public static class GetDeviceIdWithFeature extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 39: fail closed — same fail-open risk as
            // getDeviceId (same helper), though not in the audit list.
            try {
                return deviceId();
            } catch (Throwable t) {
                Log.w(TAG, "getDeviceIdWithFeature failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getCellLocation")
    public static class GetCellLocation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // Gate on (Patch 131 fail-closed gate, incl.
                // profile seed gap / unreadable pattern):
                // never fall through to the real cell, and
                // never throw — ClassInvocationStub would
                // retry the REAL call. Empty identity when no
                // fake cell is stored.
                try {
                    BCell cell = BLocationManager.get().getCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                    Object identity = fakeCellIdentity(cell);
                    Patch131Marker.mark("TelephonyCell.getCellLocation",
                            cell == null ? "FAKE" : "PROFILE",
                            "identity=" + (identity != null));
                    return identity;
                } catch (Throwable t) {
                    Patch131Marker.mark("TelephonyCell.getCellLocation.error",
                            "FAKE", t.getClass().getSimpleName());
                    try {
                        return fakeCellIdentity(null);
                    } catch (Throwable ignored) {
                        return null;
                    }
                }
            }
            Patch131Marker.mark("TelephonyCell.getCellLocation.delegate",
                    "REAL", "fake off, no profile seed gap");
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getAllCellInfo")
    public static class GetAllCellInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // Patch 131: always the empty list under the
                // gate (was null when no fake cells stored).
                // The caller expects List<CellInfo>; returning
                // the stored List<BCell> would throw
                // ClassCastException on first access, and an
                // empty list is the normal "no cells visible"
                // answer. Never throws into the real retry.
                Patch131Marker.mark("TelephonyCell.getAllCellInfo",
                        "FAKE", "empty list");
                return new ArrayList<CellInfo>();
            }
            try {
                return method.invoke(who, args);
            } catch (Throwable e) {
                return null;
            }
        }
    }

    // 用户在该虚拟用户里选了国家时，SIM / 网络国家码返回该国家；
    // 有 profile 但没选国家时返回 ""（看起来像没有 SIM），只有没有
    // profile 时才走真实实现。Android 要求返回小写 ISO 国家码（如 "bd"）。
    // 两个名字都挂上：binder 层的方法名版本不同（带 / 不带 ForPhone），
    // 不存在的名字只是永远匹配不到，不会崩溃。
    @ProxyMethod("getSimCountryIso")
    public static class GetSimCountryIso extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String iso = VirtualUserSettings.effectiveCountryIso();
            if (iso != null) {
                return iso;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getSimCountryIsoForPhone")
    public static class GetSimCountryIsoForPhone extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String iso = VirtualUserSettings.effectiveCountryIso();
            if (iso != null) {
                return iso;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getNetworkCountryIso")
    public static class GetNetworkCountryIso extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String iso = VirtualUserSettings.effectiveCountryIso();
            if (iso != null) {
                return iso;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getNetworkCountryIsoForPhone")
    public static class GetNetworkCountryIsoForPhone extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String iso = VirtualUserSettings.effectiveCountryIso();
            if (iso != null) {
                return iso;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getNetworkOperator")
    public static class GetNetworkOperator extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String code = operatorCode();
            if (code == null) {
                return method.invoke(who, args);
            }
            return code;
        }
    }

    @ProxyMethod("getSimOperator")
    public static class GetSimOperator extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String code = operatorCode();
            if (code == null) {
                return method.invoke(who, args);
            }
            return code;
        }
    }

    @ProxyMethod("getSimOperatorName")
    public static class GetSimOperatorName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 22: the profile carrier name for the selected
            // country ("" when no country / no name derives).
            // operatorCode() never returns null since the Patch 22
            // assembly change (no-profile derives from the IMSI),
            // so the null check below is dead defensive code — the
            // real name never passes through.
            if (operatorCode() == null) {
                return method.invoke(who, args);
            }
            String name = VirtualUserSettings.operatorAlphaName();
            return name == null ? "" : name;
        }
    }

    @ProxyMethod("getNetworkOperatorName")
    public static class GetNetworkOperatorName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 22: same rule as getSimOperatorName above.
            if (operatorCode() == null) {
                return method.invoke(who, args);
            }
            String name = VirtualUserSettings.operatorAlphaName();
            return name == null ? "" : name;
        }
    }

    @ProxyMethod("getSimSerialNumber")
    public static class GetSimSerialNumber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 39: fail closed — see getDeviceId above.
            try {
                return simSerial();
            } catch (Throwable t) {
                Log.w(TAG, "getSimSerialNumber failed; returning empty", t);
                return "";
            }
        }
    }

    @ProxyMethod("getNetworkTypeForSubscriber")
    public static class GetNetworkTypeForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 111 item 3: was a real passthrough — the real
            // radio type contradicted the one fake SIM. Same
            // getter as every other network-type path below.
            return VirtualUserSettings.effectiveDataNetworkType();
        }
    }

    // ------------------------------------------------------------------
    // Patch 111 item 3: telephony scalars consistent with ONE fake
    // SIM. Before this, phoneCount/activeModemCount reported the
    // real dual-SIM hardware, dataNetworkType/roaming/service
    // state/signal reported the real radio — all contradicting
    // the single fake subscription ISubProxy serves. Binder
    // method names follow ITelephony; a name absent on a version
    // simply never matches (same caveat as the hooks above).
    // Every hook is fail-closed to a plausible fake value, never
    // to the real radio state.
    // ------------------------------------------------------------------

    @ProxyMethod("getPhoneCount")
    public static class GetPhoneCount extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 1;
        }
    }

    @ProxyMethod("getActiveModemCount")
    public static class GetActiveModemCount extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 1;
        }
    }

    @ProxyMethod("getSimCount")
    public static class GetSimCount extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 1;
        }
    }

    @ProxyMethod("getDataNetworkType")
    public static class GetDataNetworkType extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return VirtualUserSettings.effectiveDataNetworkType();
        }
    }

    @ProxyMethod("getDataNetworkTypeForSubscriber")
    public static class GetDataNetworkTypeForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return VirtualUserSettings.effectiveDataNetworkType();
        }
    }

    @ProxyMethod("getVoiceNetworkTypeForSubscriber")
    public static class GetVoiceNetworkTypeForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return VirtualUserSettings.effectiveDataNetworkType();
        }
    }

    @ProxyMethod("getNetworkType")
    public static class GetNetworkType extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return VirtualUserSettings.effectiveDataNetworkType();
        }
    }

    @ProxyMethod("isNetworkRoaming")
    public static class IsNetworkRoaming extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return false;
        }
    }

    @ProxyMethod("isNetworkRoamingForSubscriber")
    public static class IsNetworkRoamingForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return false;
        }
    }

    @ProxyMethod("getDataState")
    public static class GetDataState extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // TelephonyManager.DATA_CONNECTED: the fake SIM is
            // READY with an LTE/NR data type, so data reads
            // connected. Informational only; real traffic routing
            // never consults this value.
            return 2;
        }
    }

    /**
     * Service state for the one fake SIM: in service, not roaming,
     * profile operator. The binder result is a fresh parcel copy,
     * so mutating it cannot affect the system. Fields are set by
     * reflection (setters are hidden and field layout changed
     * across versions); each set is independent and fail-open.
     * If the real call fails, a fresh ServiceState is scrubbed the
     * same way — never the real radio state.
     */
    private static ServiceState fakeServiceState(Object who,
            Method method, Object[] args) {
        ServiceState state = null;
        try {
            Object real = method.invoke(who, args);
            if (real instanceof ServiceState) {
                state = (ServiceState) real;
            }
        } catch (Throwable ignored) {
            // Fresh state below.
        }
        if (state == null) {
            try {
                state = new ServiceState();
            } catch (Throwable t) {
                return null;
            }
        }
        String operatorName = VirtualUserSettings.operatorAlphaName();
        String operatorCode = operatorCode();
        // Registration state: 0 = STATE_IN_SERVICE.
        setIntField(state, "mVoiceRegState", 0);
        setIntField(state, "mDataRegState", 0);
        setIntField(state, "mRegState", 0);
        setBooleanField(state, "mVoiceRoaming", false);
        setBooleanField(state, "mDataRoaming", false);
        setBooleanField(state, "mIsManualSelection", false);
        if (operatorName != null && !operatorName.isEmpty()) {
            setStringField(state, "mOperatorAlphaLong", operatorName);
            setStringField(state, "mOperatorAlphaShort", operatorName);
        }
        if (operatorCode != null && !operatorCode.isEmpty()) {
            setStringField(state, "mOperatorNumeric", operatorCode);
        }
        // Radio technology matches the data network type getter.
        int networkType = VirtualUserSettings.effectiveDataNetworkType();
        setIntField(state, "mRilVoiceRadioTechnology", networkType);
        setIntField(state, "mRilDataRadioTechnology", networkType);
        return state;
    }

    @ProxyMethod("getServiceStateForSubscriber")
    public static class GetServiceStateForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return fakeServiceState(who, method, args);
        }
    }

    @ProxyMethod("getServiceState")
    public static class GetServiceState extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return fakeServiceState(who, method, args);
        }
    }

    /**
     * Signal strength for the one fake SIM: a good LTE/NR signal
     * (level 3 of 4). Built fresh by reflection where the runtime
     * allows (CellSignalStrengthLte + SignalStrength(List));
     * otherwise the real parcel copy's legacy fields are set.
     * Fail-open to the real copy only if both paths fail.
     */
    private static SignalStrength fakeSignalStrength(Object who,
            Method method, Object[] args) {
        try {
            Class<?> lteClass = Class.forName(
                    "android.telephony.CellSignalStrengthLte");
            Constructor<?> lteCtor = lteClass.getDeclaredConstructor(
                    int.class, int.class, int.class, int.class,
                    int.class, int.class);
            lteCtor.setAccessible(true);
            // rssi -71, rsrp -95, rsrq -9, rssnr 12, cqi 10, ta 2:
            // a plausible good-signal LTE reading (level 3).
            Object lte = lteCtor.newInstance(-71, -95, -9, 12, 10, 2);
            List<Object> cells = new ArrayList<Object>();
            cells.add(lte);
            Constructor<SignalStrength> ctor = SignalStrength.class
                    .getDeclaredConstructor(List.class);
            ctor.setAccessible(true);
            return ctor.newInstance(cells);
        } catch (Throwable ignored) {
            // Fall through to mutating the real copy.
        }
        try {
            Object real = method.invoke(who, args);
            if (real instanceof SignalStrength) {
                SignalStrength strength = (SignalStrength) real;
                setIntField(strength, "mGsmSignalStrength", 18);
                setIntField(strength, "mGsmBitErrorRate", 0);
                setIntField(strength, "mLevel", 3);
                return strength;
            }
        } catch (Throwable ignored) {
            // Null below: no signal object is a normal answer.
        }
        return null;
    }

    @ProxyMethod("getSignalStrengthForSubscriber")
    public static class GetSignalStrengthForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return fakeSignalStrength(who, method, args);
        }
    }

    @ProxyMethod("getSignalStrength")
    public static class GetSignalStrength extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return fakeSignalStrength(who, method, args);
        }
    }

    // Reflection field setters: walk the class hierarchy, each
    // failure independent (field absent on this version = skip).
    private static void setIntField(Object target, String name, int value) {
        try {
            Field field = findField(target.getClass(), name);
            if (field != null) {
                field.setAccessible(true);
                field.setInt(target, value);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void setBooleanField(Object target, String name,
            boolean value) {
        try {
            Field field = findField(target.getClass(), name);
            if (field != null) {
                field.setAccessible(true);
                field.setBoolean(target, value);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void setStringField(Object target, String name,
            String value) {
        try {
            Field field = findField(target.getClass(), name);
            if (field != null) {
                field.setAccessible(true);
                field.set(target, value);
            }
        } catch (Throwable ignored) {
        }
    }

    private static Field findField(Class<?> clazz, String name) {
        Class<?> current = clazz;
        while (current != null) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    @ProxyMethod("getNeighboringCellInfo")
    public static class GetNeighboringCellInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // Patch 131: empty list under the gate, never
                // the real neighbouring cells, never a throw.
                Patch131Marker.mark("TelephonyCell.getNeighboringCellInfo",
                        "FAKE", "empty list");
                return new ArrayList<Object>();
            }
            return method.invoke(who, args);
        }
    }

    // Patch 131: TelephonyManager.requestCellInfoUpdate
    // reaches ITelephony.requestCellInfoUpdate with an
    // ICellInfoCallback; unhooked, the real service answered
    // onCellInfo(List<CellInfo>) with the real cells — the
    // callback twin of getAllCellInfo. Under the gate the
    // callback gets the empty list (resolved by reflection
    // on the callback object, no guessed AIDL shape) and
    // the real service is never asked. Gate off delegates.
    @ProxyMethod("requestCellInfoUpdate")
    public static class RequestCellInfoUpdate extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (!BLocationManager.isFakeLocationEnable()) {
                Patch131Marker.mark("TelephonyCell.requestCellInfoUpdate.delegate",
                        "REAL", "fake off, no profile seed gap");
                return method.invoke(who, args);
            }
            boolean delivered = false;
            try {
                if (args != null) {
                    for (Object arg : args) {
                        if (arg instanceof android.os.IInterface
                                || arg instanceof android.os.IBinder) {
                            Object target = arg;
                            for (Method m : target.getClass().getMethods()) {
                                if ("onCellInfo".equals(m.getName())
                                        && m.getParameterTypes().length == 1
                                        && List.class.isAssignableFrom(
                                                m.getParameterTypes()[0])) {
                                    try {
                                        m.setAccessible(true);
                                    } catch (Throwable ignored) {
                                    }
                                    m.invoke(target, Collections.emptyList());
                                    delivered = true;
                                    break;
                                }
                            }
                            break;
                        }
                    }
                }
            } catch (Throwable t) {
                Patch131Marker.mark("TelephonyCell.requestCellInfoUpdate.error",
                        "FAKE", t.getClass().getSimpleName());
            }
            Patch131Marker.mark("TelephonyCell.requestCellInfoUpdate",
                    "FAKE", "empty list delivered=" + delivered);
            Class<?> type = method.getReturnType();
            if (type == boolean.class) {
                return Boolean.FALSE;
            }
            if (type == int.class) {
                return Integer.valueOf(0);
            }
            if (type == long.class) {
                return Long.valueOf(0L);
            }
            return null;
        }
    }
}
