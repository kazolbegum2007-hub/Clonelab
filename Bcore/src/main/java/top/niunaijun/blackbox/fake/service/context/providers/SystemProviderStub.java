package top.niunaijun.blackbox.fake.service.context.providers;

import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.IInterface;

import java.lang.reflect.Method;

import black.android.content.BRAttributionSource;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

/**
 * Created by Milk on 4/8/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class SystemProviderStub extends ClassInvocationStub implements BContentProvider {
    private IInterface mBase;

    @Override
    public IInterface wrapper(IInterface contentProviderProxy, String appPkg) {
        mBase = contentProviderProxy;
        injectHook();
        return (IInterface) getProxyInvocation();
    }

    @Override
    protected Object getWho() {
        return mBase;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {

    }

    @Override
    protected void onBindMethod() {

    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if ("asBinder".equals(method.getName())) {
            return method.invoke(mBase, args);
        }
        // Per-user Android ID (Patch 6): when the current virtual user
        // has a custom Android ID in its profile, answer settings reads
        // for it with that value instead of the phone's real one. No
        // custom value set means the real Android ID, as before.
        // Settings.Secure reads arrive either as call("GET_secure",
        // "android_id") or as a query on content://settings/secure.
        Object androidIdResult = interceptAndroidId(method, args);
        if (androidIdResult != null) {
            return androidIdResult;
        }
        // Device name (Patch 17): Settings.Global.DEVICE_NAME is
        // usually the phone model ("iQOO I2302T"), so it is always
        // answered with the profile name, or the neutral "Android"
        // when none is set — never the phone's real name.
        Object deviceNameResult = interceptDeviceName(method, args);
        if (deviceNameResult != null) {
            return deviceNameResult;
        }
        if (args != null && args.length > 0) {
            Object arg = args[0];
            if (arg instanceof String) {
                args[0] = BlackBoxCore.getHostPkg();
            } else if (arg.getClass().getName().equals(BRAttributionSource.getRealClass().getName())) {
                ContextCompat.fixAttributionSourceState(arg, BlackBoxCore.getHostUid());
            }
        }
        return method.invoke(mBase, args);
    }

    /**
     * Returns a faked Android ID result when the call reads
     * Settings.Secure.ANDROID_ID and this user has a custom one,
     * otherwise null (forward to the real provider as before).
     *
     * The argument layout differs by Android version, so nothing here
     * assumes a fixed position: up to Android 10,
     * call(callingPkg, method, arg, extras); from Android 11,
     * call(callingPkg, attributionSource, method, arg, extras).
     * The old code checked args[1]/args[2], which on Android 11+ is
     * the AttributionSource and the method name — so the intercept
     * never fired and every clone got the phone's real Android ID.
     * The same holds for query(), whose selection args moved into a
     * Bundle ("android:query-arg-sql-selection-args") from Android 11.
     */
    private Object interceptAndroidId(Method method, Object[] args) {
        if (args == null) {
            return null;
        }
        // First find out whether this call even asks for android_id;
        // only then is a record written. (The old code returned
        // early when no profile value was set, before looking at
        // the call — so a genuine android_id read with no profile
        // value would never have been recorded as PASSTHROUGH.)
        boolean wantsAndroidId = wantsSetting(method, args,
                "GET_secure", "android_id");
        if (!wantsAndroidId) {
            return null;
        }
        // Patch 21 (S1-D1): always answer from the holder — the
        // stored value when set, otherwise the per-user derived
        // Android ID. A read with no stored value used to pass
        // through to the real Android ID; that leak is closed.
        String androidId = VirtualUserSettings.effectiveAndroidId();
        HookAudit.recordPine("Settings.Secure.android_id", "PROFILE", preview(androidId));
        if ("call".equals(method.getName())) {
            // SettingsProvider.call answers GET_* with a Bundle whose
            // "value" entry holds the setting.
            Bundle result = new Bundle();
            result.putString("value", androidId);
            return result;
        }
        MatrixCursor cursor = new MatrixCursor(
                new String[]{"_id", "name", "value"});
        cursor.addRow(new Object[]{0, "android_id", androidId});
        return cursor;
    }

    /**
     * Returns a faked device-name result when the call reads
     * Settings.Global.DEVICE_NAME, otherwise null. Unlike the
     * Android ID intercept, this one always answers: the value is
     * the profile name when set, else the neutral "Android" — the
     * phone's real name is never reported. Same position-independent
     * argument scan as interceptAndroidId: call() is
     * ("GET_global", "device_name") and query() carries
     * "device_name" in its selection args.
     */
    private Object interceptDeviceName(Method method, Object[] args) {
        if (args == null) {
            return null;
        }
        // As above, only a genuine DEVICE_NAME read is recorded.
        // This one never passes through: the value is always the
        // profile name, or the neutral "Android" when none is set.
        boolean wantsDeviceName = wantsSetting(method, args,
                "GET_global", "device_name");
        if (!wantsDeviceName) {
            return null;
        }
        String deviceName = VirtualUserSettings.effectiveDeviceName(
                VirtualUserSettings.getDeviceName());
        HookAudit.recordPine("Settings.Global.DEVICE_NAME", "PROFILE", preview(deviceName));
        if ("call".equals(method.getName())) {
            Bundle result = new Bundle();
            result.putString("value", deviceName);
            return result;
        }
        MatrixCursor cursor = new MatrixCursor(
                new String[]{"_id", "name", "value"});
        cursor.addRow(new Object[]{0, "device_name", deviceName});
        return cursor;
    }

    /**
     * Whether this call/query reads the given setting, with the
     * same position-independent argument scan the intercepts used
     * before: call() is (GET_*, name); query() carries the name in
     * its selection args and the "settings" authority. Other
     * methods never read a setting.
     */
    private static boolean wantsSetting(Method method, Object[] args,
                                        String getMethod, String name) {
        if ("call".equals(method.getName())) {
            for (int i = 0; i + 1 < args.length; i++) {
                if (getMethod.equals(args[i]) && name.equals(args[i + 1])) {
                    return true;
                }
            }
            return false;
        }
        if ("query".equals(method.getName())) {
            boolean isSettings = false;
            boolean wantsName = false;
            for (Object arg : args) {
                if (arg instanceof Uri) {
                    if ("settings".equals(((Uri) arg).getAuthority())) {
                        isSettings = true;
                    }
                }
                if (arg instanceof String[]) {
                    for (String value : (String[]) arg) {
                        if (name.equals(value)) {
                            wantsName = true;
                        }
                    }
                }
                if (arg instanceof Bundle) {
                    String[] selectionArgs = ((Bundle) arg).getStringArray(
                            "android:query-arg-sql-selection-args");
                    if (selectionArgs != null) {
                        for (String value : selectionArgs) {
                            if (name.equals(value)) {
                                wantsName = true;
                            }
                        }
                    }
                }
            }
            return isSettings && wantsName;
        }
        return false;
    }

    private static String preview(String value) {
        if (value == null) {
            return "-";
        }
        return value.length() > 48 ? value.substring(0, 48) : value;
    }
}
